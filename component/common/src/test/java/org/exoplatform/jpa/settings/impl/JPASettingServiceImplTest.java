/**
 * This file is part of the Meeds project (https://meeds.io/).
 *
 * Copyright (C) 2020 - 2025 Meeds Association contact@meeds.io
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
package org.exoplatform.jpa.settings.impl;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.nullable;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.mockito.Mockito.withSettings;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.concurrent.BrokenBarrierException;
import java.util.concurrent.Callable;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

import jakarta.persistence.EntityManager;
import jakarta.persistence.LockModeType;

import org.hibernate.Session;
import org.hibernate.stat.Statistics;
import org.mockito.AdditionalAnswers;

import org.exoplatform.commons.api.event.EventManager;
import org.exoplatform.commons.api.settings.SettingValue;
import org.exoplatform.commons.api.settings.data.Context;
import org.exoplatform.commons.api.settings.data.Scope;
import org.exoplatform.commons.event.impl.EventManagerImpl;
import org.exoplatform.commons.persistence.impl.EntityManagerService;
import org.exoplatform.component.test.ConfigurationUnit;
import org.exoplatform.component.test.ConfiguredBy;
import org.exoplatform.component.test.ContainerScope;
import org.exoplatform.container.ExoContainerContext;
import org.exoplatform.jpa.BaseTest;
import org.exoplatform.services.cache.CacheService;
import org.exoplatform.services.cache.concurrent.ConcurrentFIFOExoCache;
import org.exoplatform.services.security.ConversationState;
import org.exoplatform.services.security.Identity;
import org.exoplatform.settings.cache.CacheSettingServiceImpl;
import org.exoplatform.settings.jpa.JPASettingServiceImpl;
import org.exoplatform.settings.jpa.SettingContextDAO;
import org.exoplatform.settings.jpa.SettingScopeDAO;
import org.exoplatform.settings.jpa.SettingsDAO;
import org.exoplatform.settings.jpa.entity.SettingsEntity;

/**
 * Test just for the implementation service Created by The eXo Platform SAS
 * Author : eXoPlatform exo@exoplatform.com Nov 12, 2012
 */
@ConfiguredBy({
  @ConfigurationUnit(scope = ContainerScope.ROOT, path = "conf/configuration.xml"),
  @ConfigurationUnit(scope = ContainerScope.PORTAL, path = "conf/portal/configuration.xml"),
  @ConfigurationUnit(scope = ContainerScope.PORTAL, path = "conf/exo.portal.component.settings-configuration-local.xml")
})
public class JPASettingServiceImplTest extends BaseTest {

  protected JPASettingServiceImpl settingService;
  protected SettingContextDAO contextDAO;
  protected SettingScopeDAO scopeDAO;
  protected SettingsDAO settingsDAO;

  @Override
  public void setUp() {
    super.setUp();
    settingService = getService(JPASettingServiceImpl.class);
    contextDAO = getService(SettingContextDAO.class);
    scopeDAO = getService(SettingScopeDAO.class);
    settingsDAO = getService(SettingsDAO.class);

    settingsDAO.deleteAll();
    contextDAO.deleteAll();
    scopeDAO.deleteAll();

    ConversationState c = new ConversationState(new Identity("root"));
    ConversationState.setCurrent(c);
  }

  @Override
  protected void tearDown() {
    settingsDAO.deleteAll();
    contextDAO.deleteAll();
    scopeDAO.deleteAll();
  }

  public void testUserSimple() {

    // String
    settingService.set(Context.USER.id("foo"), Scope.SPACE, "a", SettingValue.create("b"));
    assertEquals("b", settingService.get(Context.USER.id("foo"), Scope.SPACE, "a").getValue());

    // Long type
    settingService.set(Context.USER,
                       Scope.SPACE.id("name"),
                       "a",
                       SettingValue.create(new Long(789)));
    Object value = Long.parseLong(settingService.get(Context.USER, Scope.SPACE.id("name"), "a").getValue().toString());
    assertEquals(value, new Long(789));

    // Double
    settingService.set(Context.USER.id("foo"),
                       Scope.SPACE.id("name"),
                       "a",
                       SettingValue.create(new Double(4.5)));
    value = Double.parseDouble(settingService.get(Context.USER.id("foo"), Scope.SPACE.id("name"), "a").getValue().toString());
    assertEquals(value, new Double(4.5));

    // Boolean
    settingService.set(Context.USER.id("foo"),
                       Scope.SPACE.id("name"),
                       "a",
                       SettingValue.create(true));
    value = Boolean.parseBoolean(settingService.get(Context.USER.id("foo"), Scope.SPACE.id("name"), "a").getValue().toString());
    assertEquals(value, true);
  }

  public void testGlobalSimple() {
    settingService.set(Context.GLOBAL, Scope.SPACE, "a", SettingValue.create("b"));
    assertEquals("b", settingService.get(Context.GLOBAL, Scope.SPACE, "a").getValue());
  }

  public void testUserNamed() {
    settingService.set(Context.USER.id("foo"),
                       Scope.SPACE.id("name"),
                       "a",
                       SettingValue.create("b"));
    assertEquals("b", settingService.get(Context.USER.id("foo"), Scope.SPACE.id("name"), "a")
                                    .getValue());
  }

  public void testGlobalNamed() {
    settingService.set(Context.GLOBAL, Scope.SPACE.id("name"), "a", SettingValue.create("b"));
    assertEquals("b", settingService.get(Context.GLOBAL, Scope.SPACE.id("name"), "a").getValue());
  }

  public void testRemoveSimple() {
    settingService.set(Context.USER.id("foo"), Scope.SPACE, "a", SettingValue.create("b"));
    assertEquals("b", settingService.get(Context.USER.id("foo"), Scope.SPACE, "a").getValue());

    settingService.remove(Context.USER.id("foo"), Scope.SPACE, "a");
    assertNull(settingService.get(Context.USER.id("foo"), Scope.SPACE, "a"));

    // remove simple
    settingService.set(Context.GLOBAL, Scope.PAGE.id("name"), "x", SettingValue.create("y"));
    assertEquals("y", settingService.get(Context.GLOBAL, Scope.PAGE.id("name"), "x").getValue());
    settingService.remove(Context.GLOBAL, Scope.PAGE.id("name"), "x");
    // SettingValue sv = settingService.get(Context.GLOBAL, Scope.PAGE, "x");
    assertNull(settingService.get(Context.GLOBAL, Scope.PAGE.id("name"), "x"));
  }

  public void testRemovePage() {
    // remove multi
    settingService.set(Context.GLOBAL, Scope.PAGE.id("name1"), "x1", SettingValue.create("y1"));
    settingService.set(Context.GLOBAL, Scope.PAGE.id("name1"), "x2", SettingValue.create("y2"));
    assertEquals(settingService.get(Context.GLOBAL, Scope.PAGE.id("name1"), "x1").getValue(), "y1");
    assertEquals(settingService.get(Context.GLOBAL, Scope.PAGE.id("name1"), "x2").getValue(), "y2");

    settingService.remove(Context.GLOBAL, Scope.PAGE.id("name1"));
    assertNull(settingService.get(Context.GLOBAL, Scope.PAGE.id("name1"), "x1"));
    assertNull(settingService.get(Context.GLOBAL, Scope.PAGE.id("name1"), "x2"));
  }

  public void testRemoveUser() {

    // the current userId get by session.getUserID()
    settingService.set(Context.USER, Scope.PORTAL.id("name1"), "x1", SettingValue.create("y1"));
    settingService.set(Context.USER, Scope.PORTAL.id("name2"), "x2", SettingValue.create("y2"));
    settingService.set(Context.USER, Scope.PAGE.id("name3"), "x3", SettingValue.create("y3"));
    settingService.set(Context.USER, Scope.PAGE.id("name4"), "x4", SettingValue.create("y4"));

    // verify
    assertEquals(settingService.get(Context.USER, Scope.PORTAL.id("name1"), "x1").getValue(), "y1");
    assertEquals(settingService.get(Context.USER, Scope.PORTAL.id("name2"), "x2").getValue(), "y2");
    assertEquals(settingService.get(Context.USER, Scope.PAGE.id("name3"), "x3").getValue(), "y3");
    assertEquals(settingService.get(Context.USER, Scope.PAGE.id("name4"), "x4").getValue(), "y4");

    // remove all
    settingService.remove(Context.USER);

    // verify again
    assertNull(settingService.get(Context.USER, Scope.PORTAL.id("name1"), "x1"));
    assertNull(settingService.get(Context.USER, Scope.PORTAL.id("name2"), "x2"));
    assertNull(settingService.get(Context.USER, Scope.PAGE.id("name3"), "x3"));
    assertNull(settingService.get(Context.USER, Scope.PAGE.id("name4"), "x4"));

  }

  public void testCountSettingsByNameAndValueAndScope() {
    settingService.set(Context.USER.id("user1"), Scope.PAGE.id("name1"), "x1", SettingValue.create("y1"));
    settingService.set(Context.USER.id("user1"), Scope.PAGE.id("name1"), "x1", SettingValue.create("y2"));
    settingService.set(Context.USER.id("user2"), Scope.PAGE.id("name2"), "x1", SettingValue.create("y2"));
    settingService.set(Context.USER.id("user2"), Scope.PAGE.id("name2"), "x2", SettingValue.create("y2"));
    settingService.set(Context.USER.id("user3"), Scope.PORTAL.id("name1"), "x1", SettingValue.create("y1"));
    settingService.set(Context.GLOBAL, Scope.PAGE.id("name1"), "x1", SettingValue.create("y1"));

    // verify
    assertEquals(1, settingService.countSettingsByNameAndValueAndScope(Scope.PAGE.id("name2"), "x1", "y1"), 1);
    assertEquals(1, settingService.countSettingsByNameAndValueAndScope(Scope.PAGE.id("name1"), "x1", "y2"), 1);
    assertEquals(1, settingService.countSettingsByNameAndValueAndScope(Scope.PAGE.id("name2"), "x1", "y3"), 1);
    assertEquals(1, settingService.countSettingsByNameAndValueAndScope(Scope.PAGE.id("name2"), "x2", "x2"), 1);
  }

  public void testGetContextsByTypeAndScopeAndSettingName() {
    settingService.set(Context.USER.id("user1"), Scope.PAGE.id("name1"), "x1", SettingValue.create("y1"));
    settingService.set(Context.USER.id("user1"), Scope.PAGE.id("name1"), "x1", SettingValue.create("y2"));
    settingService.set(Context.USER.id("user2"), Scope.PAGE.id("name2"), "x1", SettingValue.create("y2"));
    settingService.set(Context.USER.id("user2"), Scope.PAGE.id("name2"), "x2", SettingValue.create("y2"));
    settingService.set(Context.USER.id("user3"), Scope.PORTAL.id("name1"), "x1", SettingValue.create("y1"));
    settingService.set(Context.GLOBAL, Scope.PAGE.id("name1"), "x1", SettingValue.create("y1"));

    // verify
    assertEquals(1, settingService.getContextsByTypeAndScopeAndSettingName(Context.USER.getName(), Scope.PAGE.getName(), "name2", "x1", 0 , 10).size());
    assertEquals(1, settingService.getContextsByTypeAndScopeAndSettingName(Context.USER.getName(), Scope.PAGE.getName(), "name1", "x1", 0 , 10).size());
    assertEquals(1, settingService.getContextsByTypeAndScopeAndSettingName(Context.USER.getName(), Scope.PAGE.getName(), "name2", "x2", 0 , 10).size());
  }

  public void testGetSettingsByContext() {
    settingService.set(Context.USER.id("user1"), Scope.PAGE.id("name1"), "x1", SettingValue.create("y1"));
    settingService.set(Context.USER.id("user1"), Scope.PAGE.id("name1"), "x2", SettingValue.create("y2"));
    settingService.set(Context.USER.id("user2"), Scope.PAGE.id("name2"), "x1", SettingValue.create("y2"));
    settingService.set(Context.USER.id("user2"), Scope.PAGE.id("name2"), "x2", SettingValue.create("y2"));
    settingService.set(Context.USER.id("user3"), Scope.PORTAL.id("name1"), "x1", SettingValue.create("y1"));
    settingService.set(Context.GLOBAL, Scope.PAGE.id("name1"), "x1", SettingValue.create("y1"));

    // verify
    assertEquals(1, settingService.getSettingsByContext(Context.USER.id("user1")).size());
    assertEquals(2, settingService.getSettingsByContext(Context.USER.id("user1")).get(Scope.PAGE.id("name1")).size());
    assertEquals(1, settingService.getSettingsByContext(Context.USER.id("user2")).size());
    assertEquals(2, settingService.getSettingsByContext(Context.USER.id("user2")).get(Scope.PAGE.id("name2")).size());
    assertEquals(1, settingService.getSettingsByContext(Context.USER.id("user3")).size());
    assertEquals(1, settingService.getSettingsByContext(Context.GLOBAL).size());
    assertEquals(0, settingService.getSettingsByContext(Context.GLOBAL.id("user1")).size());
  }

  public void testGetEmptyContextsByScopeAndContextType() {
    settingService.set(Context.USER.id("user1"), Scope.PAGE.id("name1"), "x1", SettingValue.create("y1"));
    settingService.set(Context.USER.id("user1"), Scope.PAGE.id("name1"), "x2", SettingValue.create("y2"));
    settingService.set(Context.USER.id("user2"), Scope.PAGE.id("name1"), "x1", SettingValue.create("y2"));
    settingService.set(Context.USER.id("user2"), Scope.PAGE.id("name2"), "x2", SettingValue.create("y2"));
    settingService.set(Context.USER.id("user3"), Scope.PORTAL.id("name1"), "x1", SettingValue.create("y1"));
    settingService.set(Context.GLOBAL, Scope.PAGE.id("name1"), "x1", SettingValue.create("y1"));

    // verify
    assertEquals(3, settingService.getEmptyContextsByTypeAndScopeAndSettingName(Context.USER.getName(), Scope.PORTAL.getName(), null, "x1", 0, 10).size());
    assertEquals(2, settingService.getEmptyContextsByTypeAndScopeAndSettingName(Context.USER.getName(), Scope.PORTAL.getName(), "name1", "x1", 0, 10).size());
    assertEquals(1, settingService.getEmptyContextsByTypeAndScopeAndSettingName(Context.USER.getName(), Scope.PAGE.getName(), "name1", "x1", 0, 10).size());
    assertEquals(2, settingService.getEmptyContextsByTypeAndScopeAndSettingName(Context.USER.getName(), Scope.PAGE.getName(), "name2", "x2", 0, 10).size());
  }

  public void testSetIfAbsentStoresOnlyTheFirstValue() {
    assertTrue(settingService.setIfAbsent(Context.GLOBAL, Scope.GLOBAL, "once", SettingValue.create("first")));
    assertFalse(settingService.setIfAbsent(Context.GLOBAL, Scope.GLOBAL, "once", SettingValue.create("second")));

    assertEquals("first", settingService.get(Context.GLOBAL, Scope.GLOBAL, "once").getValue());
    assertTrue(settingService.setIfAbsent(Context.GLOBAL, Scope.GLOBAL, "another", SettingValue.create("x")));
    assertEquals("x", settingService.get(Context.GLOBAL, Scope.GLOBAL, "another").getValue());
  }

  /**
   * A call whose insert the database refuses, as the key is already stored,
   * answers that a value is stored, and the stored value is the first one.
   */
  @SuppressWarnings({ "unchecked", "rawtypes" })
  public void testSetIfAbsentAnswersStoredWhenTheDatabaseRefusesTheInsert() {
    assertTrue(settingService.setIfAbsent(Context.GLOBAL, Scope.GLOBAL, "once", SettingValue.create("first")));
    SettingsDAO staleReadDao = mock(SettingsDAO.class, withSettings().defaultAnswer(AdditionalAnswers.delegatesTo(settingsDAO)));
    doReturn(null).doAnswer(AdditionalAnswers.delegatesTo(settingsDAO))
                  .when(staleReadDao)
                  .getSettingByContextAndScopeAndKey(nullable(String.class),
                                                     nullable(String.class),
                                                     nullable(String.class),
                                                     nullable(String.class),
                                                     nullable(String.class));
    JPASettingServiceImpl staleReadService = new JPASettingServiceImpl(staleReadDao,
                                                                        contextDAO,
                                                                        scopeDAO,
                                                                        (EventManagerImpl) getService(EventManager.class),
                                                                        null);

    assertFalse(staleReadService.setIfAbsent(Context.GLOBAL, Scope.GLOBAL, "once", SettingValue.create("second")));

    assertEquals("first", settingService.get(Context.GLOBAL, Scope.GLOBAL, "once").getValue());
    assertEquals(1, settingsDAO.findAll().stream().filter(s -> "once".equals(s.getName())).count());
  }

  /**
   * A failure of the insert that is not a refusal by a stored key reaches the
   * caller, which has no value stored.
   */
  @SuppressWarnings({ "unchecked", "rawtypes" })
  public void testSetIfAbsentFailsWhenTheValueCanNotBeStored() {
    SettingsDAO failingDao = mock(SettingsDAO.class, withSettings().defaultAnswer(AdditionalAnswers.delegatesTo(settingsDAO)));
    doAnswer(i -> {
      throw new IllegalStateException("database failure");
    }).when(failingDao).create(any(SettingsEntity.class));
    JPASettingServiceImpl failingService = new JPASettingServiceImpl(failingDao,
                                                                      contextDAO,
                                                                      scopeDAO,
                                                                      (EventManagerImpl) getService(EventManager.class),
                                                                      null);

    try {
      failingService.setIfAbsent(Context.GLOBAL, Scope.GLOBAL, "once", SettingValue.create("first"));
      fail("A value that can not be stored must be reported");
    } catch (RuntimeException e) {
      // expected
    }

    assertNull(settingService.get(Context.GLOBAL, Scope.GLOBAL, "once"));
  }

  /**
   * The database refuses the insert while the transaction is still open, as
   * some engines do at the statement: the refused call answers that a value is
   * stored all the same, and only the first value is stored. The refusal is
   * raised at the flush of the persistence context, and the stored value is
   * read back after the rollback with the same entity manager.
   */
  @SuppressWarnings({ "unchecked", "rawtypes" })
  public void testSetIfAbsentAnswersStoredWhenTheDatabaseRefusesTheInsertInsideTheTransaction() {
    assertTrue(settingService.setIfAbsent(Context.GLOBAL, Scope.GLOBAL, "once", SettingValue.create("first")));
    EntityManager entityManager = getService(EntityManagerService.class).getEntityManager();
    SettingsDAO flushingDao = mock(SettingsDAO.class, withSettings().defaultAnswer(AdditionalAnswers.delegatesTo(settingsDAO)));
    doReturn(null).doAnswer(AdditionalAnswers.delegatesTo(settingsDAO))
                  .when(flushingDao)
                  .getSettingByContextAndScopeAndKey(nullable(String.class),
                                                     nullable(String.class),
                                                     nullable(String.class),
                                                     nullable(String.class),
                                                     nullable(String.class));
    doAnswer(i -> {
      Object created = settingsDAO.create(i.getArgument(0));
      entityManager.flush();
      return created;
    }).when(flushingDao).create(any(SettingsEntity.class));
    JPASettingServiceImpl flushingService = new JPASettingServiceImpl(flushingDao,
                                                                       contextDAO,
                                                                       scopeDAO,
                                                                       (EventManagerImpl) getService(EventManager.class),
                                                                       null);

    assertFalse(flushingService.setIfAbsent(Context.GLOBAL, Scope.GLOBAL, "once", SettingValue.create("second")));

    assertEquals("first", settingService.get(Context.GLOBAL, Scope.GLOBAL, "once").getValue());
    assertEquals(1, settingsDAO.findAll().stream().filter(s -> "once".equals(s.getName())).count());
  }

  /**
   * With the context and the scope rows existing, a key is stored once: the
   * call that stores it answers true, the other is told that a value is
   * stored.
   */
  public void testSetIfAbsentStoresOneOfTwoConcurrentCalls() throws Exception {
    // The context and scope rows exist, as on a platform that has stored a global setting
    settingService.set(Context.GLOBAL, Scope.GLOBAL, "existing", SettingValue.create("x"));

    assertEquals(1, countStoredByTwoConcurrentCalls(settingService, "once"));

    assertEquals(1, settingsDAO.findAll().stream().filter(s -> "once".equals(s.getName())).count());
    assertNotNull(settingService.get(Context.GLOBAL, Scope.GLOBAL, "once"));
  }

  /**
   * Pins that the scope row of the key is committed before the key is
   * inserted, with a context that has a row and a scope that has none: the key
   * is inserted under the scope row that is committed, and a single key is
   * stored.
   */
  @SuppressWarnings({ "unchecked", "rawtypes" })
  public void testSetIfAbsentStoresOneOfTwoConcurrentCallsWhenTheScopeHasNoRow() throws Exception {
    // The context row exists, as on a platform that has stored a setting of another scope
    settingService.set(Context.GLOBAL, Scope.APPLICATION.id("other"), "existing", SettingValue.create("x"));
    assertNull(scopeDAO.getScopeByTypeAndName(Scope.GLOBAL.getName(), null));
    CyclicBarrier meeting = new CyclicBarrier(2);
    Set<Thread> met = ConcurrentHashMap.newKeySet();
    SettingScopeDAO racingScopeDao = mock(SettingScopeDAO.class, withSettings().defaultAnswer(AdditionalAnswers.delegatesTo(scopeDAO)));
    doAnswer(i -> {
      Object found = scopeDAO.getScopeByTypeAndName(i.getArgument(0), i.getArgument(1));
      meetWhenAbsent(found, meeting, met);
      return found;
    }).when(racingScopeDao).getScopeByTypeAndName(nullable(String.class), nullable(String.class));
    JPASettingServiceImpl racingService = new JPASettingServiceImpl(settingsDAO,
                                                                     contextDAO,
                                                                     racingScopeDao,
                                                                     (EventManagerImpl) getService(EventManager.class),
                                                                     null);

    assertEquals(1, countStoredByTwoConcurrentCalls(racingService, "once"));

    assertEquals(1, settingsDAO.findAll().stream().filter(s -> "once".equals(s.getName())).count());
    assertNotNull(settingService.get(Context.GLOBAL, Scope.GLOBAL, "once"));
  }

  /**
   * Pins that the creation of a context that already has a row is repeated and
   * finds it, with neither the context nor the scope having a row at first: the
   * key is then stored once.
   */
  @SuppressWarnings({ "unchecked", "rawtypes" })
  public void testSetIfAbsentStoresOneOfTwoConcurrentCallsWhenTheContextHasNoRow() throws Exception {
    assertNull(contextDAO.getContextByTypeAndName(Context.GLOBAL.getName(), Context.GLOBAL.getId()));
    CyclicBarrier meeting = new CyclicBarrier(2);
    Set<Thread> met = ConcurrentHashMap.newKeySet();
    SettingContextDAO racingContextDao = mock(SettingContextDAO.class,
                                              withSettings().defaultAnswer(AdditionalAnswers.delegatesTo(contextDAO)));
    doAnswer(i -> {
      Object found = contextDAO.getContextByTypeAndName(i.getArgument(0), i.getArgument(1));
      meetWhenAbsent(found, meeting, met);
      return found;
    }).when(racingContextDao).getContextByTypeAndName(nullable(String.class), nullable(String.class));
    JPASettingServiceImpl racingService = new JPASettingServiceImpl(settingsDAO,
                                                                     racingContextDao,
                                                                     scopeDAO,
                                                                     (EventManagerImpl) getService(EventManager.class),
                                                                     null);

    assertEquals(1, countStoredByTwoConcurrentCalls(racingService, "once"));

    assertEquals(1, settingsDAO.findAll().stream().filter(s -> "once".equals(s.getName())).count());
    assertNotNull(settingService.get(Context.GLOBAL, Scope.GLOBAL, "once"));
  }

  /**
   * No unique key protects the scopes of a null name from being created twice:
   * the one that is read is always the one of the lowest identifier.
   */
  public void testTheScopeOfANullNameIsTheOneOfTheLowestIdentifier() {
    EntityManager entityManager = getService(EntityManagerService.class).getEntityManager();
    entityManager.getTransaction().begin();
    try {
      for (long id : new long[] { 9000L, 8000L, 8500L }) {
        entityManager.createNativeQuery("INSERT INTO STG_SCOPES (SCOPE_ID, NAME, TYPE) VALUES (:id, NULL, :type)")
                     .setParameter("id", id)
                     .setParameter("type", Scope.GLOBAL.getName())
                     .executeUpdate();
      }
      entityManager.getTransaction().commit();
    } finally {
      if (entityManager.getTransaction().isActive()) {
        entityManager.getTransaction().rollback();
      }
    }

    assertEquals(Long.valueOf(8000L), scopeDAO.getScopeByTypeAndName(Scope.GLOBAL.getName(), null).getId());
  }

  /**
   * A transaction that is active on the thread would hold the refusal of the
   * database until it ends, out of reach of the call: the call fails and
   * stores nothing.
   */
  public void testSetIfAbsentFailsInsideAnActiveTransaction() {
    EntityManager entityManager = getService(EntityManagerService.class).getEntityManager();
    entityManager.getTransaction().begin();
    try {
      settingService.setIfAbsent(Context.GLOBAL, Scope.GLOBAL, "once", SettingValue.create("first"));
      fail("A value can't be stored only when absent inside an active transaction");
    } catch (IllegalStateException e) {
      // expected
    } finally {
      if (entityManager.getTransaction().isActive()) {
        entityManager.getTransaction().rollback();
      }
    }

    assertNull(settingService.get(Context.GLOBAL, Scope.GLOBAL, "once"));
  }

  public void testReplaceStoresOnlyOverTheExpectedValue() {
    settingService.set(Context.GLOBAL, Scope.GLOBAL, "key", SettingValue.create("first"));

    assertTrue(replace(settingService, "key", "first", "second"));
    assertFalse(replace(settingService, "key", "first", "third"));

    assertEquals("second", stored("key"));
  }

  /**
   * A key with no value is stored by setIfAbsent only, never by a replacement.
   */
  public void testReplaceStoresNothingForAKeyWithNoValue() {
    settingService.set(Context.GLOBAL, Scope.GLOBAL, "other", SettingValue.create("first"));

    assertFalse(replace(settingService, "absent", "first", "second"));
    assertFalse(replace(settingService, "absent", "", "second"));

    assertNull(settingService.get(Context.GLOBAL, Scope.GLOBAL, "absent"));
    assertEquals("first", stored("other"));
  }

  public void testReplaceTakesAnEmptyStoredValue() {
    settingService.set(Context.GLOBAL, Scope.GLOBAL, "key", SettingValue.create(""));

    assertTrue(replace(settingService, "key", "", "mine"));

    assertEquals("mine", stored("key"));
  }

  /**
   * A row that holds no value reads as an empty text, like one that holds an
   * empty one, and unlike a key with no row. No conditional write stores over
   * it.
   */
  public void testARowWithNoValueReadsAsAnEmptyText() {
    settingService.set(Context.GLOBAL, Scope.GLOBAL, "noValue", SettingValue.create("first"));
    settingService.set(Context.GLOBAL, Scope.GLOBAL, "emptyValue", SettingValue.create(""));
    removeStoredValue("noValue");
    CacheSettingServiceImpl node = cachedSettingService();

    for (String key : new String[] { "noValue", "emptyValue" }) {
      assertEquals("", stored(key));
      assertEquals("", node.get(Context.GLOBAL, Scope.GLOBAL, key).getValue());
      assertEquals("", node.getFromStore(Context.GLOBAL, Scope.GLOBAL, key).getValue());
    }
    assertNull(settingService.get(Context.GLOBAL, Scope.GLOBAL, "noRow"));
    assertNull(node.get(Context.GLOBAL, Scope.GLOBAL, "noRow"));
    assertNull(node.getFromStore(Context.GLOBAL, Scope.GLOBAL, "noRow"));

    assertFalse(replace(settingService, "noValue", "", "second"));
    assertFalse(settingService.setIfAbsent(Context.GLOBAL, Scope.GLOBAL, "noValue", SettingValue.create("second")));
    assertEquals("", stored("noValue"));
  }

  /**
   * A database may compare text ignoring the case: a stored value that
   * differs by its case only is not the expected one.
   */
  @SuppressWarnings({ "unchecked", "rawtypes" })
  public void testReplaceComparesTheStoredTextCaseSensitively() {
    SettingsEntity storedSetting = new SettingsEntity().setValue("Value");
    SettingsDAO ignoringCaseDao = mock(SettingsDAO.class);
    when(ignoringCaseDao.getSettingByContextAndScopeAndKey(nullable(String.class),
                                                           nullable(String.class),
                                                           nullable(String.class),
                                                           nullable(String.class),
                                                           nullable(String.class))).thenReturn(storedSetting);
    when(ignoringCaseDao.reload(storedSetting)).thenReturn(storedSetting);
    when(ignoringCaseDao.replaceValue(any(SettingsEntity.class), anyString(), anyString())).thenReturn(true);
    JPASettingServiceImpl service = new JPASettingServiceImpl(ignoringCaseDao,
                                                               contextDAO,
                                                               scopeDAO,
                                                               (EventManagerImpl) getService(EventManager.class),
                                                               null);

    assertFalse(replace(service, "key", "value", "other"));
    verify(ignoringCaseDao, never()).replaceValue(any(SettingsEntity.class), anyString(), anyString());
    assertTrue(replace(service, "key", "Value", "other"));
  }

  /**
   * Both calls find the setting before either of them locks its row: one
   * update of the row only applies.
   */
  @SuppressWarnings({ "unchecked", "rawtypes" })
  public void testReplaceStoresOneOfTwoConcurrentCallsExpectingTheSameValue() throws Exception {
    settingService.set(Context.GLOBAL, Scope.GLOBAL, "key", SettingValue.create("first"));
    CyclicBarrier meeting = new CyclicBarrier(2);
    SettingsDAO racingDao = mock(SettingsDAO.class, withSettings().defaultAnswer(AdditionalAnswers.delegatesTo(settingsDAO)));
    doAnswer(i -> {
      meeting.await(10, TimeUnit.SECONDS);
      return settingsDAO.reload(i.getArgument(0));
    }).when(racingDao).reload(any(SettingsEntity.class));
    JPASettingServiceImpl racingService = new JPASettingServiceImpl(racingDao,
                                                                     contextDAO,
                                                                     scopeDAO,
                                                                     (EventManagerImpl) getService(EventManager.class),
                                                                     null);
    ExecutorService executor = Executors.newFixedThreadPool(2);
    try {
      List<Future<Boolean>> results = new ArrayList<>();
      for (String value : new String[] { "a", "b" }) {
        Callable<Boolean> call = () -> {
          ExoContainerContext.setCurrentContainer(getContainer());
          return replace(racingService, "key", "first", value);
        };
        results.add(executor.submit(call));
      }
      boolean first = results.get(0).get(30, TimeUnit.SECONDS);
      boolean second = results.get(1).get(30, TimeUnit.SECONDS);

      assertTrue(first ^ second);
      assertEquals(first ? "a" : "b", stored("key"));
    } finally {
      executor.shutdownNow();
    }
  }

  /**
   * A database may compare text ignoring the case, accents and trailing spaces,
   * as MySQL does: a call that looks the setting up while another one replaces
   * its value by one that only such a difference tells apart is refused.
   */
  public void testReplaceHoldsTheRowFromItsComparisonToItsUpdate() throws Exception {
    assertSecondReplaceIsRefused("case", "Node");
    assertSecondReplaceIsRefused("accent", "n\u00f2de");
    assertSecondReplaceIsRefused("space", "node ");
  }

  /**
   * The value that replace compares is read from a locked row, by one statement,
   * so that no other transaction writes or deletes it between the read and the
   * update.
   */
  public void testTheReadBeforeAReplaceLocksTheRow() {
    settingService.set(Context.GLOBAL, Scope.GLOBAL, "key", SettingValue.create("first"));
    EntityManager entityManager = getService(EntityManagerService.class).getEntityManager();
    entityManager.getTransaction().begin();
    try {
      SettingsEntity setting = settingsDAO.getSettingByContextAndScopeAndKey(Context.GLOBAL.getName(),
                                                                             Context.GLOBAL.getId(),
                                                                             Scope.GLOBAL.getName(),
                                                                             Scope.GLOBAL.getId(),
                                                                             "key");

      Statistics statistics = entityManager.unwrap(Session.class).getSessionFactory().getStatistics();
      boolean enabled = statistics.isStatisticsEnabled();
      statistics.setStatisticsEnabled(true);
      long statements = statistics.getPrepareStatementCount();
      SettingsEntity locked = settingsDAO.reload(setting);
      statements = statistics.getPrepareStatementCount() - statements;
      statistics.setStatisticsEnabled(enabled);

      assertEquals(1, statements);
      assertEquals(LockModeType.PESSIMISTIC_WRITE, entityManager.getLockMode(locked));
    } finally {
      entityManager.getTransaction().rollback();
    }
  }

  /**
   * A request that holds the setting, as it stored it, reads the value that
   * another node stored since, and fills the cache of its node with that value.
   */
  public void testAReadAnswersWhatIsStoredRatherThanWhatTheRequestHolds() throws Exception {
    CacheSettingServiceImpl node = cachedSettingService();
    settingService.set(Context.GLOBAL, Scope.GLOBAL, "key", SettingValue.create("first"));
    assertEquals("first", stored("key"));
    storeFromAnotherNode("key", "second");

    assertEquals("second", stored("key"));
    assertEquals("second", node.get(Context.GLOBAL, Scope.GLOBAL, "key").getValue());
  }

  /**
   * The same for a setting of a named scope.
   */
  public void testAReadOfANamedScopeAnswersWhatIsStoredRatherThanWhatTheRequestHolds() throws Exception {
    Scope scope = Scope.APPLICATION.id("named");
    settingService.set(Context.GLOBAL, scope, "key", SettingValue.create("first"));
    storeFromAnotherNode(scope, "key", "second");

    assertEquals("second", settingService.get(Context.GLOBAL, scope, "key").getValue());
    assertNull(settingService.get(Context.GLOBAL, Scope.APPLICATION.id("other"), "key"));
  }

  /**
   * A transaction reads the value it has stored and not committed yet.
   */
  public void testATransactionReadsTheValueItHasNotCommittedYet() {
    settingService.set(Context.GLOBAL, Scope.GLOBAL, "key", SettingValue.create("first"));
    EntityManager entityManager = getService(EntityManagerService.class).getEntityManager();
    entityManager.getTransaction().begin();
    try {
      settingService.set(Context.GLOBAL, Scope.GLOBAL, "key", SettingValue.create("second"));

      assertEquals("second", stored("key"));
    } finally {
      entityManager.getTransaction().rollback();
    }

    assertEquals("first", stored("key"));
  }

  /**
   * The request that read the setting before reads the new value after the
   * replacement, and can store the former one again.
   */
  public void testReplaceIsSeenByTheNextReadOfTheRequest() {
    settingService.set(Context.GLOBAL, Scope.GLOBAL, "key", SettingValue.create("first"));
    assertEquals("first", stored("key"));

    assertTrue(replace(settingService, "key", "first", "second"));

    assertEquals("second", stored("key"));
    assertEquals("second", settingService.getFromStore(Context.GLOBAL, Scope.GLOBAL, "key").getValue());

    settingService.set(Context.GLOBAL, Scope.GLOBAL, "key", SettingValue.create("first"));
    assertEquals("first", stored("key"));
  }

  /**
   * A value that another node stored after this request read the setting is
   * the one that the replacement compares.
   */
  public void testReplaceComparesWhatIsStoredRatherThanWhatTheRequestRead() throws Exception {
    settingService.set(Context.GLOBAL, Scope.GLOBAL, "key", SettingValue.create("first"));
    assertEquals("first", stored("key"));
    storeFromAnotherNode("key", "second");

    assertTrue(replace(settingService, "key", "second", "third"));

    assertEquals("third", stored("key"));
  }

  /**
   * The request that stored a value stores it again over the one that another
   * node stored since, which it has read.
   */
  public void testSetStoresTheValueTheRequestStoredBeforeOverTheOneStoredSince() throws Exception {
    settingService.set(Context.GLOBAL, Scope.GLOBAL, "key", SettingValue.create("first"));
    storeFromAnotherNode("key", "second");
    assertEquals("second", stored("key"));

    settingService.set(Context.GLOBAL, Scope.GLOBAL, "key", SettingValue.create("first"));

    assertEquals("first", stored("key"));
  }

  /**
   * The request that read the settings of a scope reads the value it stores
   * afterwards.
   */
  public void testARequestReadsTheValueItSetsOverTheOneItRead() {
    settingService.set(Context.GLOBAL, Scope.GLOBAL, "key", SettingValue.create("first"));
    assertEquals("first", readFromScope("key"));

    settingService.set(Context.GLOBAL, Scope.GLOBAL, "key", SettingValue.create("second"));

    assertEquals("second", readFromScope("key"));
  }

  /**
   * A transaction that sets a value several times keeps the last one, for a
   * setting that has a row as for a new one.
   */
  public void testATransactionKeepsTheLastValueItSets() {
    settingService.set(Context.GLOBAL, Scope.GLOBAL, "key", SettingValue.create("first"));
    EntityManager entityManager = getService(EntityManagerService.class).getEntityManager();
    entityManager.getTransaction().begin();
    try {
      for (String key : new String[] { "key", "new" }) {
        settingService.set(Context.GLOBAL, Scope.GLOBAL, key, SettingValue.create("second"));
        settingService.set(Context.GLOBAL, Scope.GLOBAL, key, SettingValue.create("first"));
      }
      entityManager.getTransaction().commit();
    } finally {
      if (entityManager.getTransaction().isActive()) {
        entityManager.getTransaction().rollback();
      }
    }

    assertEquals("first", stored("key"));
    assertEquals("first", stored("new"));
  }

  /**
   * After a refused replacement, the request that read the former value reads
   * the one that another node stored, and can store the former one again.
   */
  public void testRefusedReplaceIsFollowedByAReadOfWhatIsStored() throws Exception {
    settingService.set(Context.GLOBAL, Scope.GLOBAL, "key", SettingValue.create("first"));
    assertEquals("first", stored("key"));
    storeFromAnotherNode("key", "second");

    assertFalse(replace(settingService, "key", "first", "third"));

    assertEquals("second", settingService.getFromStore(Context.GLOBAL, Scope.GLOBAL, "key").getValue());
    assertEquals("second", stored("key"));

    settingService.set(Context.GLOBAL, Scope.GLOBAL, "key", SettingValue.create("first"));
    assertEquals("first", stored("key"));
  }

  public void testReplaceFailsInsideAnActiveTransaction() {
    settingService.set(Context.GLOBAL, Scope.GLOBAL, "key", SettingValue.create("first"));
    EntityManager entityManager = getService(EntityManagerService.class).getEntityManager();
    entityManager.getTransaction().begin();
    try {
      replace(settingService, "key", "first", "second");
      fail("A value can't be replaced inside an active transaction");
    } catch (IllegalStateException e) {
      // expected
    } finally {
      if (entityManager.getTransaction().isActive()) {
        entityManager.getTransaction().rollback();
      }
    }

    assertEquals("first", stored("key"));
  }

  /**
   * Another node holds the former value in its cache, which it has not been told
   * to drop: its replacement is decided by the store, is refused, and drops the
   * cached value.
   */
  public void testReplaceDropsTheCachedValueOfTheCallingNodeWhetherItReplacesOrNot() {
    CacheSettingServiceImpl node = cachedSettingService();
    CacheSettingServiceImpl otherNode = cachedSettingService();
    settingService.set(Context.GLOBAL, Scope.GLOBAL, "key", SettingValue.create("first"));
    assertEquals("first", node.get(Context.GLOBAL, Scope.GLOBAL, "key").getValue());
    assertEquals("first", otherNode.get(Context.GLOBAL, Scope.GLOBAL, "key").getValue());

    assertTrue(node.replace(Context.GLOBAL,
                            Scope.GLOBAL,
                            "key",
                            SettingValue.create("first"),
                            SettingValue.create("second")));
    assertEquals("second", node.get(Context.GLOBAL, Scope.GLOBAL, "key").getValue());
    assertEquals("first", otherNode.get(Context.GLOBAL, Scope.GLOBAL, "key").getValue());

    assertFalse(otherNode.replace(Context.GLOBAL,
                                  Scope.GLOBAL,
                                  "key",
                                  SettingValue.create("first"),
                                  SettingValue.create("third")));
    assertEquals("second", otherNode.get(Context.GLOBAL, Scope.GLOBAL, "key").getValue());
  }

  private void storeFromAnotherNode(String key, String value) throws Exception {
    storeFromAnotherNode(Scope.GLOBAL, key, value);
  }

  private void storeFromAnotherNode(Scope scope, String key, String value) throws Exception {
    ExecutorService otherNode = Executors.newSingleThreadExecutor();
    try {
      otherNode.submit(() -> {
        ExoContainerContext.setCurrentContainer(getContainer());
        settingService.set(Context.GLOBAL, scope, key, SettingValue.create(value));
      }).get(30, TimeUnit.SECONDS);
    } finally {
      otherNode.shutdownNow();
    }
  }

  private void removeStoredValue(String key) {
    EntityManager entityManager = getService(EntityManagerService.class).getEntityManager();
    entityManager.getTransaction().begin();
    try {
      assertEquals(1,
                   entityManager.createNativeQuery("UPDATE STG_SETTINGS SET VALUE = NULL WHERE NAME = :name")
                                .setParameter("name", key)
                                .executeUpdate());
      entityManager.getTransaction().commit();
    } finally {
      if (entityManager.getTransaction().isActive()) {
        entityManager.getTransaction().rollback();
      }
    }
  }

  private CacheSettingServiceImpl cachedSettingService() {
    CacheService cacheService = mock(CacheService.class);
    when(cacheService.getCacheInstance(anyString())).thenReturn(new ConcurrentFIFOExoCache<>("commons.SettingService", 10));
    return new CacheSettingServiceImpl(settingService, cacheService);
  }

  /**
   * Two calls expect "node": the first one waits, its row read, while the
   * second one looks the setting up. A second call that reads the row before
   * the first one commits writes after it.
   */
  private void assertSecondReplaceIsRefused(String key, String replacement) throws Exception {
    settingService.set(Context.GLOBAL, Scope.GLOBAL, key, SettingValue.create("node"));
    CountDownLatch firstHasCompared = new CountDownLatch(1);
    CountDownLatch secondHasRead = new CountDownLatch(1);
    CountDownLatch firstHasReplaced = new CountDownLatch(1);
    SettingsDAO firstDao = mock(SettingsDAO.class, withSettings().defaultAnswer(AdditionalAnswers.delegatesTo(settingsDAO)));
    doAnswer(i -> {
      firstHasCompared.countDown();
      // the second call reads the row now, unless the first one holds it
      secondHasRead.await(2, TimeUnit.SECONDS);
      return settingsDAO.replaceValue(i.getArgument(0), i.getArgument(1), i.getArgument(2));
    }).when(firstDao).replaceValue(any(SettingsEntity.class), anyString(), anyString());
    SettingsDAO secondDao = mock(SettingsDAO.class, withSettings().defaultAnswer(AdditionalAnswers.delegatesTo(settingsDAO)));
    doAnswer(i -> {
      SettingsEntity found = settingsDAO.reload(i.getArgument(0));
      secondHasRead.countDown();
      return found;
    }).when(secondDao).reload(any(SettingsEntity.class));
    doAnswer(i -> {
      firstHasReplaced.await(10, TimeUnit.SECONDS);
      return settingsDAO.replaceValue(i.getArgument(0), i.getArgument(1), i.getArgument(2));
    }).when(secondDao).replaceValue(any(SettingsEntity.class), anyString(), anyString());
    JPASettingServiceImpl firstService = serviceOn(firstDao);
    JPASettingServiceImpl secondService = serviceOn(secondDao);

    ExecutorService executor = Executors.newFixedThreadPool(2);
    try {
      Future<Boolean> first = executor.submit(() -> {
        ExoContainerContext.setCurrentContainer(getContainer());
        try {
          return replace(firstService, key, "node", replacement);
        } finally {
          firstHasReplaced.countDown();
        }
      });
      assertTrue(firstHasCompared.await(10, TimeUnit.SECONDS));
      Future<Boolean> second = executor.submit(() -> {
        ExoContainerContext.setCurrentContainer(getContainer());
        return replace(secondService, key, "node", "other");
      });

      assertTrue(first.get(30, TimeUnit.SECONDS));
      assertFalse(second.get(30, TimeUnit.SECONDS));
      assertEquals(replacement, stored(key));
    } finally {
      executor.shutdownNow();
    }
  }

  @SuppressWarnings({ "unchecked", "rawtypes" })
  private JPASettingServiceImpl serviceOn(SettingsDAO dao) {
    return new JPASettingServiceImpl(dao,
                                     contextDAO,
                                     scopeDAO,
                                     (EventManagerImpl) getService(EventManager.class),
                                     null);
  }

  private boolean replace(JPASettingServiceImpl service, String key, String expected, String value) {
    return service.replace(Context.GLOBAL, Scope.GLOBAL, key, SettingValue.create(expected), SettingValue.create(value));
  }

  private Object readFromScope(String key) {
    return settingService.getSettingsByContextAndScope(Context.GLOBAL.getName(),
                                                       Context.GLOBAL.getId(),
                                                       Scope.GLOBAL.getName(),
                                                       Scope.GLOBAL.getId())
                         .get(key)
                         .getValue();
  }

  private String stored(String key) {
    return (String) settingService.get(Context.GLOBAL, Scope.GLOBAL, key).getValue();
  }

  private int countStoredByTwoConcurrentCalls(JPASettingServiceImpl service, String key) throws Exception {
    ExecutorService executor = Executors.newFixedThreadPool(2);
    try {
      CountDownLatch start = new CountDownLatch(1);
      List<Future<Boolean>> results = new ArrayList<>();
      for (String value : new String[] { "a", "b" }) {
        Callable<Boolean> call = () -> {
          ExoContainerContext.setCurrentContainer(getContainer());
          assertTrue(start.await(10, TimeUnit.SECONDS));
          return service.setIfAbsent(Context.GLOBAL, Scope.GLOBAL, key, SettingValue.create(value));
        };
        results.add(executor.submit(call));
      }
      start.countDown();

      int stored = 0;
      for (Future<Boolean> result : results) {
        if (result.get(30, TimeUnit.SECONDS)) {
          stored++;
        }
      }
      return stored;
    } finally {
      executor.shutdownNow();
    }
  }

  /**
   * Holds the first read of a row that is absent until the other call has read
   * its own, so that both go on to create it.
   */
  private void meetWhenAbsent(Object found, CyclicBarrier meeting, Set<Thread> met) {
    if (found == null && met.add(Thread.currentThread())) {
      try {
        meeting.await(10, TimeUnit.SECONDS);
      } catch (InterruptedException e) {
        Thread.currentThread().interrupt();
      } catch (BrokenBarrierException | TimeoutException e) {
        throw new IllegalStateException("The other call did not read the absent row", e);
      }
    }
  }

}
