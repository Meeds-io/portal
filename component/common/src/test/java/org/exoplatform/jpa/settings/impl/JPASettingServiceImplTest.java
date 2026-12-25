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
import static org.mockito.ArgumentMatchers.nullable;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mock;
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
import org.exoplatform.services.security.ConversationState;
import org.exoplatform.services.security.Identity;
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

  public void testUpdateChangesTheStoredValueAlone() {
    Context user = Context.USER.id("foo");
    settingService.set(user, Scope.GLOBAL, "list", SettingValue.create("a,b"));
    settingService.set(user, Scope.GLOBAL, "other", SettingValue.create("a,b"));

    assertEquals("a,b,c", settingService.update(user, Scope.GLOBAL, "list", value -> value + ",c").getValue());

    assertEquals("a,b,c", settingService.get(user, Scope.GLOBAL, "list").getValue());
    assertEquals("a,b", settingService.get(user, Scope.GLOBAL, "other").getValue());
  }

  public void testUpdateStoresTheFirstValueOfAKey() {
    Context user = Context.USER.id("foo");
    List<String> read = new ArrayList<>();

    settingService.update(user, Scope.APPLICATION.id("app"), "list", value -> {
      read.add(value);
      return "";
    });

    assertEquals(1, read.size());
    assertNull(read.get(0));
    assertEquals("", settingService.get(user, Scope.APPLICATION.id("app"), "list").getValue());
  }

  /**
   * The request may have read the setting before another call changed it: the
   * change is made from the value stored once the row is locked, not from the
   * one the EntityManager of the request holds.
   */
  public void testUpdateReadsTheStoredValueAndNotTheOneTheRequestHolds() {
    settingService.set(Context.GLOBAL, Scope.GLOBAL, "list", SettingValue.create("a"));
    SettingsEntity held = settingsDAO.getSettingByContextAndScopeAndKey(Context.GLOBAL.getName(),
                                                                        Context.GLOBAL.getId(),
                                                                        Scope.GLOBAL.getName(),
                                                                        null,
                                                                        "list");
    EntityManager entityManager = getService(EntityManagerService.class).getEntityManager();
    entityManager.getTransaction().begin();
    entityManager.createNativeQuery("UPDATE STG_SETTINGS SET VALUE = 'a,b' WHERE NAME = 'list'").executeUpdate();
    entityManager.getTransaction().commit();
    assertEquals("a", held.getValue());

    assertEquals("a,b,c", settingService.update(Context.GLOBAL, Scope.GLOBAL, "list", value -> value + ",c").getValue());
  }

  /**
   * Of two first values, the database refuses one: its change is made again
   * from the value the other stored.
   */
  @SuppressWarnings({ "unchecked", "rawtypes" })
  public void testUpdateStartsAgainWhenTheDatabaseRefusesTheFirstValue() {
    settingService.set(Context.GLOBAL, Scope.GLOBAL, "list", SettingValue.create("a"));
    SettingsDAO staleReadDao = mock(SettingsDAO.class, withSettings().defaultAnswer(AdditionalAnswers.delegatesTo(settingsDAO)));
    doReturn(null).doAnswer(AdditionalAnswers.delegatesTo(settingsDAO))
                  .when(staleReadDao)
                  .getSettingForUpdate(nullable(String.class),
                                       nullable(String.class),
                                       nullable(String.class),
                                       nullable(String.class),
                                       nullable(String.class));
    JPASettingServiceImpl staleReadService = new JPASettingServiceImpl(staleReadDao,
                                                                        contextDAO,
                                                                        scopeDAO,
                                                                        (EventManagerImpl) getService(EventManager.class),
                                                                        null);

    assertEquals("a,b",
                 staleReadService.update(Context.GLOBAL, Scope.GLOBAL, "list", value -> value == null ? "b" : value + ",b")
                                 .getValue());

    assertEquals("a,b", settingService.get(Context.GLOBAL, Scope.GLOBAL, "list").getValue());
    assertEquals(1, settingsDAO.findAll().stream().filter(s -> "list".equals(s.getName())).count());
  }

  public void testUpdateFailsAtOnceWhenTheChangeFails() {
    settingService.set(Context.GLOBAL, Scope.GLOBAL, "list", SettingValue.create("a"));
    List<String> read = new ArrayList<>();

    try {
      settingService.update(Context.GLOBAL, Scope.GLOBAL, "list", value -> {
        read.add(value);
        throw new IllegalStateException("change failure");
      });
      fail("A change that fails must be reported");
    } catch (IllegalStateException e) {
      assertEquals("change failure", e.getMessage());
    }
    try {
      settingService.update(Context.GLOBAL, Scope.GLOBAL, "list", value -> null);
      fail("A change can't store no value");
    } catch (IllegalArgumentException e) {
      // expected
    }

    assertEquals(1, read.size());
    assertEquals("a", settingService.get(Context.GLOBAL, Scope.GLOBAL, "list").getValue());
  }

  /** Unlike a save, whose failure is only logged */
  @SuppressWarnings({ "unchecked", "rawtypes" })
  public void testUpdateFailsWhenTheValueCanNotBeStored() {
    settingService.set(Context.GLOBAL, Scope.GLOBAL, "list", SettingValue.create("a"));
    SettingsDAO failingDao = mock(SettingsDAO.class, withSettings().defaultAnswer(AdditionalAnswers.delegatesTo(settingsDAO)));
    doAnswer(i -> {
      throw new IllegalStateException("database failure");
    }).when(failingDao).update(any(SettingsEntity.class));
    JPASettingServiceImpl failingService = new JPASettingServiceImpl(failingDao,
                                                                      contextDAO,
                                                                      scopeDAO,
                                                                      (EventManagerImpl) getService(EventManager.class),
                                                                      null);

    try {
      failingService.update(Context.GLOBAL, Scope.GLOBAL, "list", value -> "b");
      fail("A value that can not be stored must be reported");
    } catch (IllegalStateException e) {
      assertEquals("database failure", e.getMessage());
    }

    assertEquals("a", settingService.get(Context.GLOBAL, Scope.GLOBAL, "list").getValue());
  }

  public void testUpdateFailsInsideAnActiveTransaction() {
    settingService.set(Context.GLOBAL, Scope.GLOBAL, "list", SettingValue.create("a"));
    EntityManager entityManager = getService(EntityManagerService.class).getEntityManager();
    entityManager.getTransaction().begin();
    try {
      settingService.update(Context.GLOBAL, Scope.GLOBAL, "list", value -> "b");
      fail("A setting can't be changed under its lock inside an active transaction");
    } catch (IllegalStateException e) {
      // expected
    } finally {
      if (entityManager.getTransaction().isActive()) {
        entityManager.getTransaction().rollback();
      }
    }

    assertEquals("a", settingService.get(Context.GLOBAL, Scope.GLOBAL, "list").getValue());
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
