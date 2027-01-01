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
package io.meeds.web.security.service;

import static io.meeds.web.security.service.AttemptCountServiceTest.countServiceOn;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.nullable;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.withSettings;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import org.mockito.AdditionalAnswers;

import org.exoplatform.commons.api.event.EventManager;
import org.exoplatform.commons.api.settings.SettingService;
import org.exoplatform.commons.api.settings.SettingValue;
import org.exoplatform.commons.api.settings.data.Context;
import org.exoplatform.commons.api.settings.data.Scope;
import org.exoplatform.commons.event.impl.EventManagerImpl;
import org.exoplatform.component.test.AbstractKernelTest;
import org.exoplatform.component.test.ConfigurationUnit;
import org.exoplatform.component.test.ConfiguredBy;
import org.exoplatform.component.test.ContainerScope;
import org.exoplatform.container.ExoContainerContext;
import org.exoplatform.container.component.RequestLifeCycle;
import org.exoplatform.services.cache.CacheService;
import org.exoplatform.settings.cache.CacheSettingServiceImpl;
import org.exoplatform.settings.jpa.JPASettingServiceImpl;
import org.exoplatform.settings.jpa.SettingContextDAO;
import org.exoplatform.settings.jpa.SettingScopeDAO;
import org.exoplatform.settings.jpa.SettingsDAO;
import org.exoplatform.settings.jpa.entity.SettingsEntity;

/**
 * The counts in the settings store of a running kernel: the platform's settings
 * service (its cache over its JPA service) on its JPA DAOs and on HSQLDB, with
 * the unique key on a setting. Two count services share the one store.
 */
@ConfiguredBy({
    @ConfigurationUnit(scope = ContainerScope.PORTAL, path = "conf/exo.portal.component.security-configuration-local.xml"),
    @ConfigurationUnit(scope = ContainerScope.PORTAL, path = "conf/exo.portal.component.settings-configuration-local.xml"),
})
public class AttemptCountServiceStoreTest extends AbstractKernelTest {

  private static final String NAME    = "otp";

  private static final String USER    = "john";

  private static final Scope  SCOPE   = Scope.APPLICATION.id("attemptCount.otp");

  private static final int    ALLOWED = 5;

  private SettingService      settingService;

  private SettingsDAO         settingsDAO;

  @Override
  protected void setUp() throws Exception {
    begin();
    settingService = getContainer().getComponentInstanceOfType(SettingService.class);
    settingsDAO = getContainer().getComponentInstanceOfType(SettingsDAO.class);
    assertTrue("the settings are not stored in the database",
               settingsDAO instanceof org.exoplatform.settings.jpa.dao.SettingsDAO);
    removeStored();
  }

  @Override
  protected void tearDown() throws Exception {
    removeStored();
    end();
  }

  public void testTheSixthAttemptIsRefusedByTwoServicesOnOneStore() {
    AttemptCountService first = countServiceOn(settingService, ALLOWED);
    AttemptCountService second = countServiceOn(settingServiceOn(settingsDAO), ALLOWED);

    for (int attempt = 0; attempt < ALLOWED; attempt++) {
      assertTrue((attempt % 2 == 0 ? first : second).countAttempt(USER, NAME));
    }

    assertFalse(first.countAttempt(USER, NAME));
    assertFalse(second.countAttempt(USER, NAME));
    assertTrue(storedValue(), storedValue().endsWith(":" + ALLOWED));
    List<SettingsEntity> rows = storedRows();
    assertEquals(1, rows.size());
    assertEquals(Context.GLOBAL.getName(), rows.get(0).getContext().getType());
  }

  public void testAttemptsAtTheSameTimeAreEachCounted() throws Exception {
    int attempts = 8;
    SettingService meeting = storeReadByAllBeforeAnyWrites(attempts);
    ExecutorService callers = Executors.newFixedThreadPool(attempts);
    try {
      List<Future<Boolean>> results = new ArrayList<>();
      for (int i = 0; i < attempts; i++) {
        results.add(callers.submit(() -> {
          ExoContainerContext.setCurrentContainer(getContainer());
          RequestLifeCycle.begin(getContainer());
          try {
            return countServiceOn(meeting, ALLOWED).countAttempt(USER, NAME);
          } finally {
            RequestLifeCycle.end();
          }
        }));
      }

      int allowed = 0;
      for (Future<Boolean> result : results) {
        if (result.get(60, TimeUnit.SECONDS)) {
          allowed++;
        }
      }
      assertEquals(ALLOWED, allowed);
    } finally {
      callers.shutdownNow();
    }
    assertTrue(storedValue(), storedValue().endsWith(":" + ALLOWED));
    assertEquals(1, storedRows().size());
  }

  public void testAStoredCountPastItsWindowStartsAgainAndAResetRemovesIt() {
    settingService.set(Context.GLOBAL, SCOPE, USER, SettingValue.create((System.currentTimeMillis() - 1000) + ":" + ALLOWED));
    AttemptCountService service = countServiceOn(settingService, ALLOWED);

    assertTrue(service.countAttempt(USER, NAME));
    assertTrue(storedValue(), storedValue().endsWith(":1"));

    service.resetAttempts(USER, NAME);

    assertNull(storedValue());
    assertEquals(0, storedRows().size());
  }

  public void testAStoreThatFailsRefusesTheAttempt() {
    SettingsDAO unreadable = delegating(settingsDAO);
    doThrow(new IllegalStateException("database down")).when(unreadable)
                                                       .getStoredValues(nullable(String.class),
                                                                        nullable(String.class),
                                                                        nullable(String.class),
                                                                        nullable(String.class),
                                                                        nullable(String.class));
    assertFalse(countServiceOn(settingServiceOn(unreadable), ALLOWED).countAttempt(USER, NAME));
    assertEquals(0, storedRows().size());

    SettingsDAO readOnly = delegating(settingsDAO);
    doThrow(new IllegalStateException("database read-only")).when(readOnly).create(any());
    assertFalse(countServiceOn(settingServiceOn(readOnly), ALLOWED).countAttempt(USER, NAME));
    assertEquals(0, storedRows().size());
  }

  private static SettingsDAO delegating(SettingsDAO dao) {
    return mock(SettingsDAO.class, withSettings().defaultAnswer(AdditionalAnswers.delegatesTo(dao)));
  }

  /**
   * The store, the first read of each thread returning only once all have read
   */
  private SettingService storeReadByAllBeforeAnyWrites(int readers) {
    CyclicBarrier allRead = new CyclicBarrier(readers);
    Map<Thread, Boolean> read = new ConcurrentHashMap<>();
    SettingService meeting = mock(SettingService.class, AdditionalAnswers.delegatesTo(settingService));
    doAnswer(invocation -> {
      SettingValue<?> stored = settingService.getFromStore(invocation.getArgument(0),
                                                           invocation.getArgument(1),
                                                           invocation.getArgument(2));
      if (read.putIfAbsent(Thread.currentThread(), true) == null) {
        allRead.await(30, TimeUnit.SECONDS);
      }
      return stored;
    }).when(meeting).getFromStore(any(), any(), any());
    return meeting;
  }

  /** Another settings service of the platform, on the given DAO. */
  @SuppressWarnings({ "unchecked", "rawtypes" })
  private SettingService settingServiceOn(SettingsDAO dao) {
    JPASettingServiceImpl jpaService =
                                     new JPASettingServiceImpl(dao,
                                                               getContainer().getComponentInstanceOfType(SettingContextDAO.class),
                                                               getContainer().getComponentInstanceOfType(SettingScopeDAO.class),
                                                               (EventManagerImpl) getContainer().getComponentInstanceOfType(EventManager.class),
                                                               null);
    return new CacheSettingServiceImpl(jpaService, getContainer().getComponentInstanceOfType(CacheService.class));
  }

  private String storedValue() {
    SettingValue<?> value = settingService.getFromStore(Context.GLOBAL, SCOPE, USER);
    return value == null ? null : (String) value.getValue();
  }

  private List<SettingsEntity> storedRows() {
    return settingsDAO.findAll()
                      .stream()
                      .filter(setting -> USER.equals(setting.getName())
                          && SCOPE.getId().equals(setting.getScope().getName()))
                      .toList();
  }

  private void removeStored() {
    settingService.remove(Context.GLOBAL, SCOPE, USER);
  }

}
