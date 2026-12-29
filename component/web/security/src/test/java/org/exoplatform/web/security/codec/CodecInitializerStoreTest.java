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
package org.exoplatform.web.security.codec;

import static org.junit.Assert.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.nullable;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.withSettings;

import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

import jakarta.persistence.EntityManager;

import org.mockito.AdditionalAnswers;

import org.exoplatform.commons.api.event.EventManager;
import org.exoplatform.commons.api.settings.SettingService;
import org.exoplatform.commons.api.settings.SettingValue;
import org.exoplatform.commons.api.settings.data.Context;
import org.exoplatform.commons.api.settings.data.Scope;
import org.exoplatform.commons.event.impl.EventManagerImpl;
import org.exoplatform.commons.persistence.impl.EntityManagerService;
import org.exoplatform.component.test.AbstractKernelTest;
import org.exoplatform.component.test.ConfigurationUnit;
import org.exoplatform.component.test.ConfiguredBy;
import org.exoplatform.component.test.ContainerScope;
import org.exoplatform.container.ExoContainerContext;
import org.exoplatform.container.component.RequestLifeCycle;
import org.exoplatform.container.xml.InitParams;
import org.exoplatform.container.xml.ValueParam;
import org.exoplatform.services.cache.CacheService;
import org.exoplatform.settings.cache.CacheSettingServiceImpl;
import org.exoplatform.settings.jpa.JPASettingServiceImpl;
import org.exoplatform.settings.jpa.SettingContextDAO;
import org.exoplatform.settings.jpa.SettingScopeDAO;
import org.exoplatform.settings.jpa.SettingsDAO;

/**
 * The check value of the codec key in the settings store of a running kernel:
 * the platform's settings service (its cache over its JPA service) on its JPA
 * DAOs and on HSQLDB, with the unique key on a setting. A node is a codec
 * initializer: two of them share one store.
 */
@ConfiguredBy({
    @ConfigurationUnit(scope = ContainerScope.PORTAL, path = "conf/exo.portal.component.security-configuration-local.xml"),
    @ConfigurationUnit(scope = ContainerScope.PORTAL, path = "conf/exo.portal.component.settings-configuration-local.xml"),
})
public class CodecInitializerStoreTest extends AbstractKernelTest {

  private static final Scope  SCOPE     = Scope.GLOBAL.id("CodecInitializer");

  private static final String KEY       = "CodecKeyInitialized";

  private static final String OWN_KEY   = "/codec/codeckey.txt";

  private static final String OTHER_KEY = "/codeckey_change.txt";

  private SettingService      settingService;

  @Override
  protected void setUp() throws Exception {
    begin();
    settingService = getContainer().getComponentInstanceOfType(SettingService.class);
    assertTrue("the settings are not stored in the database",
               getContainer().getComponentInstanceOfType(SettingsDAO.class) instanceof org.exoplatform.settings.jpa.dao.SettingsDAO);
    removeStored();
  }

  @Override
  protected void tearDown() throws Exception {
    removeStored();
    end();
  }

  public void testTwoNodesWithTheSameKeyStartingTogetherBothStart() throws Exception {
    CountDownLatch bothFoundNone = new CountDownLatch(2);
    ExecutorService nodes = Executors.newFixedThreadPool(2);
    try {
      Future<Void> first = nodes.submit(start(node(storeWaitingForBothToFindNone(bothFoundNone), OWN_KEY)));
      Future<Void> second = nodes.submit(start(node(storeWaitingForBothToFindNone(bothFoundNone), OWN_KEY)));

      first.get(60, TimeUnit.SECONDS);
      second.get(60, TimeUnit.SECONDS);

      assertEquals(checkValue(OWN_KEY), storedValue());
      assertEquals(1, storedRows());
    } finally {
      nodes.shutdownNow();
    }
  }

  public void testOneOfTwoNodesWithOtherKeysStartingTogetherIsStopped() throws Exception {
    CountDownLatch bothFoundNone = new CountDownLatch(2);
    ExecutorService nodes = Executors.newFixedThreadPool(2);
    try {
      Future<Void> own = nodes.submit(start(node(storeWaitingForBothToFindNone(bothFoundNone), OWN_KEY)));
      Future<Void> other = nodes.submit(start(node(storeWaitingForBothToFindNone(bothFoundNone), OTHER_KEY)));

      Throwable ownFailure = failureOf(own);
      Throwable otherFailure = failureOf(other);

      assertTrue("one node starts and one is stopped", (ownFailure == null) != (otherFailure == null));
      Throwable failure = ownFailure == null ? otherFailure : ownFailure;
      assertTrue(failure.toString(), failure instanceof CodecKeyChangedException);
      assertEquals(checkValue(ownFailure == null ? OWN_KEY : OTHER_KEY), storedValue());
      assertEquals(1, storedRows());
    } finally {
      nodes.shutdownNow();
    }
  }

  public void testANodeWithAnotherKeyStartingLateIsStoppedAndKeepsTheStoredValue() throws Exception {
    start(node(settingService, OWN_KEY)).call();
    String stored = storedValue();
    // the late node read the store before the first one stored
    SettingService lateStore = mock(SettingService.class, AdditionalAnswers.delegatesTo(settingService));
    doReturn(null).doAnswer(AdditionalAnswers.delegatesTo(settingService)).when(lateStore).getFromStore(any(), any(), any());

    assertThrows(CodecKeyChangedException.class, () -> node(lateStore, OTHER_KEY).start());

    assertEquals(stored, storedValue());
    assertEquals(1, storedRows());
  }

  public void testAFailedReadStopsTheStartAndWritesNothing() throws Exception {
    SettingsDAO dao = getContainer().getComponentInstanceOfType(SettingsDAO.class);
    SettingsDAO failingDao = mock(SettingsDAO.class, withSettings().defaultAnswer(AdditionalAnswers.delegatesTo(dao)));
    doThrow(new IllegalStateException("database down")).doAnswer(AdditionalAnswers.delegatesTo(dao))
                                                       .when(failingDao)
                                                       .getSettingByContextAndScopeAndKey(nullable(String.class),
                                                                                          nullable(String.class),
                                                                                          nullable(String.class),
                                                                                          nullable(String.class),
                                                                                          nullable(String.class));
    CodecInitializer node = node(settingServiceOn(failingDao), OWN_KEY);

    assertThrows(IllegalStateException.class, () -> node.start());

    assertNull(storedValue());
  }

  public void testAValueThatCanNeitherBeStoredNorFoundStopsTheStart() throws Exception {
    SettingsDAO dao = getContainer().getComponentInstanceOfType(SettingsDAO.class);
    SettingsDAO failingDao = mock(SettingsDAO.class, withSettings().defaultAnswer(AdditionalAnswers.delegatesTo(dao)));
    doThrow(new IllegalStateException("database read-only")).when(failingDao).create(any());
    CodecInitializer node = node(settingServiceOn(failingDao), OWN_KEY);

    assertThrows(IllegalStateException.class, () -> node.start());

    assertNull(storedValue());
  }

  public void testAStoredValueWithNoContentStopsTheStartAndStays() throws Exception {
    start(node(settingService, OWN_KEY)).call();
    EntityManager entityManager = getContainer().getComponentInstanceOfType(EntityManagerService.class).getEntityManager();
    entityManager.getTransaction().begin();
    entityManager.createNativeQuery("UPDATE STG_SETTINGS SET VALUE = NULL WHERE NAME = '" + KEY + "'").executeUpdate();
    entityManager.getTransaction().commit();
    entityManager.clear();
    assertEquals("", storedValue());

    assertThrows(CodecKeyChangedException.class, () -> start(node(settingService, OWN_KEY)).call());

    assertEquals("", storedValue());
    assertEquals(1, storedRows());
  }

  /** The start of a node, as the container runs it: in a request lifecycle. */
  private Callable<Void> start(CodecInitializer node) {
    return () -> {
      ExoContainerContext.setCurrentContainer(getContainer());
      RequestLifeCycle.begin(getContainer());
      try {
        node.start();
      } finally {
        RequestLifeCycle.end();
      }
      return null;
    };
  }

  private Throwable failureOf(Future<Void> start) throws Exception {
    try {
      start.get(60, TimeUnit.SECONDS);
      return null;
    } catch (java.util.concurrent.ExecutionException e) {
      return e.getCause();
    }
  }

  /**
   * A node's store whose first read returns only once both nodes have read:
   * both find no value before either stores one.
   */
  private SettingService storeWaitingForBothToFindNone(CountDownLatch bothFoundNone) {
    SettingService store = mock(SettingService.class, AdditionalAnswers.delegatesTo(settingService));
    AtomicBoolean firstRead = new AtomicBoolean(true);
    doAnswer(invocation -> {
      SettingValue<?> value = settingService.getFromStore(Context.GLOBAL, SCOPE, KEY);
      if (firstRead.getAndSet(false)) {
        assertNull(value);
        bothFoundNone.countDown();
        assertTrue(bothFoundNone.await(30, TimeUnit.SECONDS));
      }
      return value;
    }).when(store).getFromStore(any(), any(), any());
    return store;
  }

  /** A settings service of its own, on the given data access object. */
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

  private CodecInitializer node(SettingService store, String keyPath) {
    InitParams initParams = new InitParams();
    ValueParam confDir = new ValueParam();
    confDir.setName(CodecInitializer.CONF_DIR_PARAM);
    confDir.setValue(getContainer().getComponentInstanceOfType(CodecInitializer.class).getConfDir());
    initParams.addParam(confDir);
    ValueParam codecFile = new ValueParam();
    codecFile.setName(CodecInitializer.CODECKEY_RELATIVE_PATH_PARAM);
    codecFile.setValue(keyPath);
    initParams.addParam(codecFile);
    return new CodecInitializer(store, initParams);
  }

  private String checkValue(String keyPath) throws Exception {
    return node(settingService, keyPath).getCodec().encode(KEY);
  }

  private String storedValue() {
    SettingValue<?> value = settingService.getFromStore(Context.GLOBAL, SCOPE, KEY);
    return value == null ? null : (String) value.getValue();
  }

  private long storedRows() {
    return getContainer().getComponentInstanceOfType(SettingsDAO.class)
                         .findAll()
                         .stream()
                         .filter(setting -> KEY.equals(setting.getName()))
                         .count();
  }

  private void removeStored() {
    settingService.remove(Context.GLOBAL, SCOPE, KEY);
  }

}
