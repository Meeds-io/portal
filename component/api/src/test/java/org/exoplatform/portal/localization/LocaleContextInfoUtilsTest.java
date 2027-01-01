/**
 * This file is part of the Meeds project (https://meeds.io/).
 *
 * Copyright (C) 2026 Meeds Association contact@meeds.io
 *
 * This program is free software; you can redistribute it and/or
 * modify it under the terms of the GNU Lesser General Public
 * License as published by the Free Software Foundation; either
 * version 3 of the License, or (at your option) any later version.
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE. See the GNU
 * Lesser General Public License for more details.
 *
 * You should have received a copy of the GNU Lesser General Public License
 * along with this program; if not, write to the Free Software Foundation,
 * Inc., 51 Franklin Street, Fifth Floor, Boston, MA 02110-1301, USA.
 */
package org.exoplatform.portal.localization;

import java.lang.reflect.Field;
import java.lang.reflect.Proxy;
import java.util.AbstractCollection;
import java.util.Collection;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

import org.exoplatform.container.ExoContainer;
import org.exoplatform.container.ExoContainerContext;
import org.exoplatform.services.resources.LocaleConfig;
import org.exoplatform.services.resources.LocaleConfigService;

import junit.framework.TestCase;

public class LocaleContextInfoUtilsTest extends TestCase {

  private static final List<Locale> LOCALES = List.of(Locale.ENGLISH, Locale.FRENCH, Locale.GERMAN);

  private ExoContainer              previousContainer;

  @Override
  protected void setUp() throws Exception {
    previousContainer = ExoContainerContext.getCurrentContainerIfPresent();
    setSupportedLocales(new HashSet<>());
  }

  @Override
  protected void tearDown() throws Exception {
    ExoContainerContext.setCurrentContainer(previousContainer);
    setSupportedLocales(new HashSet<>());
  }

  public void testTheSupportedLocalesAreReadOnce() {
    int[] reads = new int[1];
    setLocales(() -> {
      reads[0]++;
      return LOCALES.iterator();
    });

    assertEquals(Set.copyOf(LOCALES), LocaleContextInfoUtils.getSupportedLocales());
    assertEquals(Set.copyOf(LOCALES), LocaleContextInfoUtils.getSupportedLocales());
    assertEquals(1, reads[0]);
  }

  /**
   * A request that comes while another one is building the set gets a complete
   * set, never the locales added so far
   */
  public void testARequestDuringTheFirstReadGetsEveryLocale() {
    AtomicReference<Set<Locale>> seenMeanwhile = new AtomicReference<>();
    boolean[] first = { true };
    setLocales(() -> {
      if (!first[0]) {
        return LOCALES.iterator();
      }
      first[0] = false;
      Iterator<Locale> locales = LOCALES.iterator();
      ExoContainer container = ExoContainerContext.getCurrentContainer();
      return new Iterator<>() {
        private int read;

        @Override
        public boolean hasNext() {
          return locales.hasNext();
        }

        @Override
        public Locale next() {
          if (++read == 2) { // One locale is already added
            seenMeanwhile.set(readInAnotherThread(container));
          }
          return locales.next();
        }
      };
    });

    Set<Locale> locales = LocaleContextInfoUtils.getSupportedLocales();
    assertEquals(Set.copyOf(LOCALES), seenMeanwhile.get());
    assertEquals(Set.copyOf(LOCALES), locales);
    assertEquals(Set.copyOf(LOCALES), LocaleContextInfoUtils.getSupportedLocales());
  }

  private static Set<Locale> readInAnotherThread(ExoContainer container) {
    return CompletableFuture.supplyAsync(() -> {
      ExoContainerContext.setCurrentContainer(container);
      try {
        return Set.copyOf(LocaleContextInfoUtils.getSupportedLocales());
      } finally {
        ExoContainerContext.setCurrentContainer(null);
      }
    }).orTimeout(30, TimeUnit.SECONDS).join();
  }

  private static void setLocales(Iterable<Locale> locales) {
    Collection<LocaleConfig> configs = new AbstractCollection<>() {
      @Override
      public Iterator<LocaleConfig> iterator() {
        Iterator<Locale> iterator = locales.iterator();
        return new Iterator<>() {
          @Override
          public boolean hasNext() {
            return iterator.hasNext();
          }

          @Override
          public LocaleConfig next() {
            Locale locale = iterator.next();
            return proxy(LocaleConfig.class, "getLocale", locale);
          }
        };
      }

      @Override
      public int size() {
        return LOCALES.size();
      }
    };
    ExoContainer container = new ExoContainer();
    container.registerComponentInstance(LocaleConfigService.class,
                                        proxy(LocaleConfigService.class, "getLocalConfigs", configs));
    ExoContainerContext.setCurrentContainer(container);
  }

  private static <T> T proxy(Class<T> type, String method, Object result) {
    return type.cast(Proxy.newProxyInstance(type.getClassLoader(), new Class<?>[] { type }, (proxy, called, args) -> {
      if (called.getName().equals(method)) {
        return result;
      }
      return switch (called.getName()) {
      case "hashCode" -> System.identityHashCode(proxy);
      case "equals" -> proxy == args[0];
      case "toString" -> type.getSimpleName();
      default -> throw new UnsupportedOperationException(called.getName());
      };
    }));
  }

  private static void setSupportedLocales(Set<Locale> locales) throws ReflectiveOperationException {
    Field field = LocaleContextInfoUtils.class.getDeclaredField("sharedLocales");
    field.setAccessible(true); // NOSONAR
    field.set(null, locales);
  }

}
