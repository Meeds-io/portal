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
package org.exoplatform.services.organization;

import static java.util.concurrent.TimeUnit.SECONDS;

import java.lang.reflect.Field;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.FutureTask;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

import org.hibernate.Session;
import org.hibernate.SessionFactory;
import org.hibernate.Transaction;
import org.hibernate.stat.Statistics;
import org.picketlink.idm.api.IdentitySession;
import org.picketlink.idm.api.PersistenceManager;
import org.picketlink.idm.impl.model.hibernate.HibernateIdentityObject;

import org.exoplatform.component.test.AbstractKernelTest;
import org.exoplatform.component.test.ConfigurationUnit;
import org.exoplatform.component.test.ConfiguredBy;
import org.exoplatform.component.test.ContainerScope;
import org.exoplatform.container.ExoContainerContext;
import org.exoplatform.container.component.RequestLifeCycle;
import org.exoplatform.services.cache.CacheService;
import org.exoplatform.services.cache.ExoCache;
import org.exoplatform.services.organization.cache.OrganizationCacheHandler;
import org.exoplatform.services.organization.idm.IdmHibernateService;
import org.exoplatform.services.organization.idm.PicketLinkIDMOrganizationServiceImpl;
import org.exoplatform.services.organization.idm.PicketLinkIDMService;
import org.exoplatform.services.organization.idm.UserImpl;
import org.exoplatform.services.organization.idm.cache.CacheableUserHandlerImpl;
import org.exoplatform.services.organization.idm.cache.UserNameMatch;

/**
 * What the user handler keeps about a name that is not a stored login, when the
 * stores fold names, and how the store looks a name up.
 */
@ConfiguredBy({
  @ConfigurationUnit(scope = ContainerScope.ROOT, path = "conf/configuration.xml"),
  @ConfigurationUnit(scope = ContainerScope.PORTAL, path = "org/exoplatform/services/organization/TestOrganization-configuration.xml"),
})
public class TestUserNameCache extends AbstractKernelTest {// NOSONAR

  private static final String EXACT_LOOKUP         = "AND o.name = :name";

  private static final String IGNORING_CASE_LOOKUP = "lower(o.name) = :name";

  private OrganizationService organizationService;                             // NOSONAR

  private final List<String>  createdUserNames     = new ArrayList<>();

  private String              suffix;

  @Override
  protected void setUp() throws Exception {
    organizationService = getContainer().getComponentInstanceOfType(OrganizationService.class);
    begin();
    suffix = UUID.randomUUID().toString();
    userCache().clearCache();
    userNameCache().clearCache();
  }

  @Override
  protected void tearDown() throws Exception {
    statistics().setStatisticsEnabled(false);
    for (String userName : createdUserNames) {
      organizationService.getUserHandler().removeUser(userName, false);
    }
    end();
  }

  public void testANameNobodyHasIsReadOnceUntilAnAccountTakesIt() throws Exception {
    String userName = "Jane.Doe-" + suffix;
    UserHandler userHandler = organizationService.getUserHandler();

    assertTrue("The first read reaches the store",
               statementsOf(() -> userHandler.findUserByName(userName, UserStatus.ANY)) > 0);
    assertEquals(new UserNameMatch(userName, null), userNameCache().get(folded(userName)));
    assertEquals("A second read of a name nobody has reaches the store",
                 0,
                 statementsOf(() -> userHandler.findUserByName(userName, UserStatus.ANY)));
    assertNull(userHandler.findUserByName(userName, UserStatus.ANY));

    String storedName = createUser(userName.toLowerCase(Locale.ROOT));

    for (String spelling : List.of(userName, storedName, userName.toUpperCase(Locale.ROOT))) {
      User user = userHandler.findUserByName(spelling, UserStatus.ANY);
      assertNotNull("Read under " + spelling, user);
      assertEquals(storedName, user.getUserName());
    }
  }

  public void testALoginInAnotherCaseIsReadOnceAndKeptUnderItsStoredName() throws Exception {
    String storedName = createUser("John.Doe-" + suffix);
    String typedName = storedName.toUpperCase(Locale.ROOT);
    UserHandler userHandler = organizationService.getUserHandler();

    assertEquals(storedName, userHandler.findUserByName(typedName, UserStatus.ANY).getUserName());

    assertEquals("A second read of the spelling reaches the store",
                 0,
                 statementsOf(() -> userHandler.findUserByName(typedName, UserStatus.ANY)));
    assertEquals("A read of the stored name reaches the store",
                 0,
                 statementsOf(() -> userHandler.findUserByName(storedName, UserStatus.ANY)));
    assertNotNull(userCache().get(storedName));
    assertNull("The account is kept under another name than its stored one", userCache().get(typedName));
    assertEquals(new UserNameMatch(typedName, storedName), userNameCache().get(folded(typedName)));

    // The entry of the account is gone: it is read again by its stored name
    userCache().remove(storedName);
    List<Long> lookups = lookupsOf(() -> userHandler.findUserByName(typedName, UserStatus.ANY));
    assertTrue("The account is read by its stored name", lookups.get(0) > 0);
    assertEquals("The stored name is looked up exactly", 0L, lookups.get(1).longValue());
    assertNotNull(userCache().get(storedName));
  }

  public void testTwoAccountsThatDifferByCaseAreEachFoundByTheirOwnName() throws Exception {
    String upperFirst = createUser("John-" + suffix);
    String lower = "john-" + suffix;
    insertUser(lower);
    String typed = upperFirst.toUpperCase(Locale.ROOT);
    UserHandler userHandler = organizationService.getUserHandler();

    assertNull("Two accounts match the name in another case", userHandler.findUserByName(typed, UserStatus.ANY));
    assertEquals(new UserNameMatch(typed, null), userNameCache().get(folded(typed)));
    assertEquals(lower, userHandler.findUserByName(lower, UserStatus.ANY).getUserName());
    assertEquals(upperFirst, userHandler.findUserByName(upperFirst, UserStatus.ANY).getUserName());
    assertNull(userHandler.findUserByName(typed, UserStatus.ANY));

    userCache().clearCache();
    userNameCache().clearCache();
    assertEquals(upperFirst, userHandler.findUserByName(upperFirst, UserStatus.ANY).getUserName());
    assertEquals(lower, userHandler.findUserByName(lower, UserStatus.ANY).getUserName());
    restartTransaction();
    assertNull(userHandler.findUserByName(typed, UserStatus.ANY));
    assertEquals(new UserNameMatch(typed, null), userNameCache().get(folded(typed)));
    assertEquals(lower, userHandler.findUserByName(lower, UserStatus.ANY).getUserName());

    userHandler.removeUser(lower, false);
    restartTransaction();

    assertEquals("Only one account matches now", upperFirst, userHandler.findUserByName(typed, UserStatus.ANY).getUserName());
  }

  public void testADisabledAccountReadAsEnabledIsNeverKeptAsNobody() throws Exception {
    String storedName = createUser("Disabled.User-" + suffix);
    String typedName = storedName.toUpperCase(Locale.ROOT);
    UserHandler userHandler = organizationService.getUserHandler();
    userHandler.setEnabled(storedName, false, false);
    restartTransaction();

    assertNull(userHandler.findUserByName(typedName, UserStatus.ENABLED));
    User user = userHandler.findUserByName(typedName, UserStatus.ANY);
    assertNotNull("A disabled account is kept as nobody", user);
    assertFalse(user.isEnabled());
    assertNull(userHandler.findUserByName(typedName, UserStatus.ENABLED));

    userHandler.setEnabled(storedName, true, false);
    restartTransaction();

    assertTrue(userHandler.findUserByName(typedName, UserStatus.ENABLED).isEnabled());
  }

  public void testAnAccountTheStoreMatchesUnderAnotherNameIsKeptNowhere() throws Exception {
    // Some engines match more than the case, as a trailing space on MySQL
    String storedName = "Padded.User-" + suffix;
    String askedName = storedName + " ";
    CacheableUserHandlerImpl userHandler = newHandler(new UserImpl(storedName));

    assertEquals(storedName, userHandler.findUserByName(askedName, UserStatus.ANY).getUserName());

    assertNull(userCache().get(storedName));
    assertNull(userCache().get(askedName));
    assertNull(userNameCache().get(folded(askedName)));
  }

  public void testALoadInFlightIsNotKeptOnceAnAccountTakesTheName() throws Exception {
    String userName = "New.User-" + suffix;
    String typedName = userName.toUpperCase(Locale.ROOT);
    CountDownLatch reading = new CountDownLatch(1);
    CountDownLatch release = new CountDownLatch(1);
    CacheableUserHandlerImpl userHandler = heldHandler(null, reading, release);

    User loaded = loadWhile(userHandler, typedName, reading, release, () -> createUser(userHandler, userName));

    assertNull(loaded);
    assertNull(userNameCache().get(folded(typedName)));
    assertEquals(userName,
                 organizationService.getUserHandler().findUserByName(typedName, UserStatus.ANY).getUserName());
  }

  public void testALoadInFlightIsNotKeptOnceTheAccountIsWritten() throws Exception {
    String storedName = createUser("Written.User-" + suffix);
    String typedName = storedName.toUpperCase(Locale.ROOT);
    User stale = organizationService.getUserHandler().findUserByName(storedName, UserStatus.ANY);
    userCache().remove(storedName);
    CountDownLatch reading = new CountDownLatch(1);
    CountDownLatch release = new CountDownLatch(1);
    CacheableUserHandlerImpl userHandler = heldHandler(stale, reading, release);

    User loaded = loadWhile(userHandler, typedName, reading, release,
                            () -> userHandler.setEnabled(storedName.toUpperCase(Locale.ROOT), false, false));

    assertEquals(storedName, loaded.getUserName());
    assertNull(userCache().get(storedName));
    assertNull(userNameCache().get(folded(storedName)));
    assertFalse(organizationService.getUserHandler().findUserByName(typedName, UserStatus.ANY).isEnabled());
  }

  public void testALoadInFlightIsNotKeptOnceTheAccountIsRemoved() throws Exception {
    String storedName = createUser("Removed.User-" + suffix);
    String typedName = storedName.toUpperCase(Locale.ROOT);
    User stale = organizationService.getUserHandler().findUserByName(storedName, UserStatus.ANY);
    userCache().remove(storedName);
    CountDownLatch reading = new CountDownLatch(1);
    CountDownLatch release = new CountDownLatch(1);
    CacheableUserHandlerImpl userHandler = heldHandler(stale, reading, release);

    loadWhile(userHandler, typedName, reading, release, () -> userHandler.removeUser(storedName, false));

    assertNull(userCache().get(storedName));
    assertNull(userNameCache().get(folded(storedName)));
    assertNull(organizationService.getUserHandler().findUserByName(typedName, UserStatus.ANY));
  }

  public void testALoadInFlightIsNotKeptOnceTheCachesAreCleared() throws Exception {
    String userName = "Cleared.Away-" + suffix;
    CountDownLatch reading = new CountDownLatch(1);
    CountDownLatch release = new CountDownLatch(1);
    CacheableUserHandlerImpl userHandler = heldHandler(null, reading, release);

    loadWhile(userHandler, userName, reading, release, () -> {
      userHandler.clearCache();
      return null;
    });

    assertNull(userNameCache().get(folded(userName)));
  }

  public void testAReaderOfAnotherSpellingDoesNotTakeTheAnswerOfTheLoadItJoined() throws Exception {
    String upperFirst = createUser("John-" + suffix);
    String lower = "john-" + suffix;
    insertUser(lower);
    String typed = upperFirst.toUpperCase(Locale.ROOT);
    CountDownLatch reading = new CountDownLatch(1);
    CountDownLatch release = new CountDownLatch(1);
    // The held load is of a name two accounts match: it finds nobody
    CacheableUserHandlerImpl userHandler = heldHandler(null, reading, release);
    ExecutorService executor = Executors.newFixedThreadPool(2);
    try {
      Future<User> first = executor.submit(() -> readInItsOwnRequest(userHandler, typed, new AtomicReference<>()));
      assertTrue(reading.await(10, SECONDS));
      AtomicReference<Thread> joiner = new AtomicReference<>();
      Future<User> second = executor.submit(() -> readInItsOwnRequest(userHandler, lower, joiner));
      awaitParked(joiner, second);

      release.countDown();

      assertNull(first.get(10, SECONDS));
      User joined = second.get(10, SECONDS);
      assertNotNull("The reader took the answer made for another spelling", joined);
      assertEquals(lower, joined.getUserName());
      assertNull("What a reader of another spelling read is kept nowhere", userCache().get(lower));
      assertEquals(new UserNameMatch(typed, null), userNameCache().get(folded(typed)));
    } finally {
      release.countDown();
      executor.shutdownNow();
    }
  }

  public void testClearingAnAccountUnderAnotherSpellingForgetsWhatIsKeptAboutIt() throws Exception {
    CacheableUserHandlerImpl userHandler = (CacheableUserHandlerImpl) organizationService.getUserHandler();
    String storedName = createUser("Cleared.User-" + suffix);
    String typedName = storedName.toUpperCase(Locale.ROOT);
    String foldedName = folded(storedName);
    assertNotNull(userHandler.findUserByName(typedName, UserStatus.ANY));
    assertNotNull(userCache().get(storedName));
    assertNotNull(userNameCache().get(foldedName));

    userHandler.clearCache(foldedName);

    assertNull(userCache().get(storedName));
    assertNull(userNameCache().get(foldedName));

    // A name nobody has, taken by a writer that bypasses the handler
    String userName = "Bypassed.User-" + suffix;
    restartTransaction();
    assertNull(userHandler.findUserByName(userName, UserStatus.ANY));
    insertUser(userName);
    assertNull("Nothing told the handler", userHandler.findUserByName(userName, UserStatus.ANY));

    userHandler.clearCache(userName.toUpperCase(Locale.ROOT));

    assertEquals(userName, userHandler.findUserByName(userName, UserStatus.ANY).getUserName());

    restartTransaction();
    userHandler.findUserByName("Nobody-" + suffix, UserStatus.ANY);
    assertNotNull(userNameCache().get(folded("Nobody-" + suffix)));
    userHandler.clearCache();
    assertNull(userNameCache().get(folded("Nobody-" + suffix)));
  }

  public void testALoadEndingWhileAnAccountIsClearedUnderAnotherSpellingIsNotKept() throws Exception {
    String storedName = createUser("Ending.Load-" + suffix);
    String typedName = storedName.toUpperCase(Locale.ROOT);
    User stale = organizationService.getUserHandler().findUserByName(storedName, UserStatus.ANY);
    userCache().remove(storedName);
    userNameCache().put(folded(storedName), new UserNameMatch(typedName, storedName));
    CountDownLatch reading = new CountDownLatch(1);
    CountDownLatch release = new CountDownLatch(1);
    CacheableUserHandlerImpl userHandler = heldHandler(stale, reading, release);
    ExecutorService executor = Executors.newSingleThreadExecutor();
    try {
      Future<User> load = executor.submit(() -> readInItsOwnRequest(userHandler, storedName, new AtomicReference<>()));
      assertTrue(reading.await(10, SECONDS));
      // The load ends as soon as the stored name is removed from portal.User
      ExoCache<String, User> userCache = userCache();
      Field userCacheField = CacheableUserHandlerImpl.class.getDeclaredField("userCache");
      userCacheField.setAccessible(true);
      userCacheField.set(userHandler,
                         Proxy.newProxyInstance(getClass().getClassLoader(),
                                                new Class<?>[] { ExoCache.class },
                                                (proxy, method, args) -> {
                                                  Object result = method.invoke(userCache, args);
                                                  if (method.getName().equals("remove") && storedName.equals(args[0])) {
                                                    release.countDown();
                                                    load.get(10, SECONDS);
                                                  }
                                                  return result;
                                                }));

      userHandler.clearCache(typedName);

      load.get(10, SECONDS);
      assertNull(userCache.get(storedName));
    } finally {
      release.countDown();
      executor.shutdownNow();
    }
  }

  public void testRemovingUnderAnotherSpellingAnAccountTheStoreNoLongerHoldsForgetsIt() throws Exception {
    String storedName = createUser("Gone.User-" + suffix);
    String typedName = storedName.toUpperCase(Locale.ROOT);
    UserHandler userHandler = organizationService.getUserHandler();
    assertNotNull(userHandler.findUserByName(typedName, UserStatus.ANY));
    assertNotNull(userCache().get(storedName));

    // Removed by a writer that bypasses the handler
    PersistenceManager persistenceManager = idmService().getIdentitySession().getPersistenceManager();
    persistenceManager.removeUser(persistenceManager.findUser(storedName), true);
    restartTransaction();
    userHandler.removeUser(typedName, false);

    assertNull(userCache().get(storedName));
  }

  public void testANameNoAccountCanHaveIsNotKept() throws Exception {
    // A store double that finds nobody, and starts no transaction
    CacheableUserHandlerImpl userHandler = newHandler(null);
    String longest = "a".repeat(255);

    for (String userName : List.of("a".repeat(256), "Padded-" + suffix + " ", " Padded-" + suffix)) {
      assertNull(userHandler.findUserByName(userName, UserStatus.ANY));
    }
    assertEquals(0, userNameCache().getCacheSize());

    assertNull(userHandler.findUserByName(longest, UserStatus.ANY));
    assertEquals(new UserNameMatch(longest, null), userNameCache().get(folded(longest)));
  }

  public void testNobodyReadInATransactionThatHadStartedIsNotKept() throws Exception {
    String firstName = "First.Read-" + suffix;
    String userName = "Later.Read-" + suffix;
    UserHandler userHandler = organizationService.getUserHandler();

    // This read of the store starts the transaction of the thread
    assertNull(userHandler.findUserByName(firstName, UserStatus.ANY));
    assertNotNull(userNameCache().get(folded(firstName)));

    assertNull(userHandler.findUserByName(userName, UserStatus.ANY));
    assertNull(userNameCache().get(folded(userName)));

    restartTransaction();

    assertNull(userHandler.findUserByName(userName, UserStatus.ANY));
    assertEquals(new UserNameMatch(userName, null), userNameCache().get(folded(userName)));
  }

  public void testNobodyPutBackBeforeTheCommitOfACreationIsNotKept() throws Exception {
    String userName = "Committed.User-" + suffix;
    createUser((CacheableUserHandlerImpl) organizationService.getUserHandler(), userName);
    // Another thread or node reads the name before the commit
    userNameCache().put(folded(userName), new UserNameMatch(userName, null));
    restartTransaction();

    assertNull(userNameCache().get(folded(userName)));
  }

  public void testTheStoreLooksTheExactNameUpBeforeTheNameInAnyCase() throws Exception {
    String storedName = createUser("Looked.Up-" + suffix);

    assertEquals("Exact name",
                 List.of(1L, 0L),
                 lookupsOf(() -> findInStore(storedName)));
    assertEquals("Another case",
                 List.of(1L, 1L),
                 lookupsOf(() -> findInStore(storedName.toUpperCase(Locale.ROOT))));
    assertEquals("Nobody",
                 List.of(1L, 1L),
                 lookupsOf(() -> findInStore("nobody-" + suffix)));
    assertEquals(storedName, findInStore(storedName.toUpperCase(Locale.ROOT)));
  }

  private String createUser(String userName) throws Exception {
    createUser((CacheableUserHandlerImpl) organizationService.getUserHandler(), userName);
    restartTransaction();
    return userName;
  }

  private Void createUser(CacheableUserHandlerImpl userHandler, String userName) throws Exception {
    User user = userHandler.createUserInstance(userName);
    user.setFirstName("First Name");
    user.setLastName("Last Name");
    user.setEmail(userName + "@test.com");
    userHandler.createUser(user, false);
    createdUserNames.add(userName);
    return null;
  }

  /**
   * A second account whose login differs by case only from an account the store
   * holds, which the handler refuses to create
   */
  private void insertUser(String userName) {
    try (Session session = sessionFactory().openSession()) {
      HibernateIdentityObject any = session.createQuery("FROM HibernateIdentityObject o WHERE o.identityType.name = 'USER'",
                                                        HibernateIdentityObject.class)
                                           .setMaxResults(1)
                                           .uniqueResult();
      Transaction transaction = session.beginTransaction();
      session.persist(new HibernateIdentityObject(userName, any.getIdentityType(), any.getRealm()));
      transaction.commit();
    }
    createdUserNames.add(userName);
  }

  private String findInStore(String userName) throws Exception {
    org.picketlink.idm.api.User user = idmService().getIdentitySession().getPersistenceManager().findUser(userName);
    return user == null ? null : user.getId();
  }

  private long statementsOf(Callable<?> read) throws Exception {
    Statistics statistics = statistics();
    statistics.clear();
    read.call();
    return statistics.getPrepareStatementCount();
  }

  /**
   * @param  read what to run
   * @return      the lookups of an identity it runs: by the exact name, then by
   *              the name in any case
   */
  private List<Long> lookupsOf(Callable<?> read) throws Exception {
    Statistics statistics = statistics();
    statistics.clear();
    read.call();
    return List.of(executions(statistics, EXACT_LOOKUP), executions(statistics, IGNORING_CASE_LOOKUP));
  }

  private long executions(Statistics statistics, String condition) {
    return Arrays.stream(statistics.getQueries())
                 .filter(query -> query.startsWith("SELECT o FROM HibernateIdentityObject o") && query.contains(condition))
                 .mapToLong(query -> statistics.getQueryStatistics(query).getExecutionCount())
                 .sum();
  }

  private Statistics statistics() {
    Statistics statistics = sessionFactory().getStatistics();
    statistics.setStatisticsEnabled(true);
    return statistics;
  }

  /**
   * A handler whose reads of the store answer the account given, as built by
   * the organization service otherwise
   */
  private CacheableUserHandlerImpl newHandler(User answer) {
    return new CacheableUserHandlerImpl(cacheHandler(), service(), idmService(), userNameCache()) {
      @Override
      public User getPopulatedUser(String userName, IdentitySession session, UserStatus userStatus) {
        return answer;
      }
    };
  }

  /**
   * A handler whose first read of the store made on another thread waits for
   * the release, then answers what the store held before the writes run
   * meanwhile
   */
  private CacheableUserHandlerImpl heldHandler(User answer, CountDownLatch reading, CountDownLatch release) {
    Thread writer = Thread.currentThread();
    AtomicBoolean held = new AtomicBoolean();
    return new CacheableUserHandlerImpl(cacheHandler(), service(), idmService(), userNameCache()) {
      @Override
      public User getPopulatedUser(String userName, IdentitySession session, UserStatus userStatus) throws Exception {
        if (Thread.currentThread() != writer && held.compareAndSet(false, true)) {
          reading.countDown();
          assertTrue(release.await(10, SECONDS));
          return answer;
        }
        return super.getPopulatedUser(userName, session, userStatus);
      }
    };
  }

  /** Runs the write while a load of the name waits in the store on another thread */
  private User loadWhile(CacheableUserHandlerImpl userHandler,
                         String userName,
                         CountDownLatch reading,
                         CountDownLatch release,
                         Callable<?> write) throws Exception {
    ExecutorService executor = Executors.newSingleThreadExecutor();
    try {
      Future<User> load = executor.submit(() -> readInItsOwnRequest(userHandler, userName, new AtomicReference<>()));
      assertTrue(reading.await(10, SECONDS));
      write.call();
      release.countDown();
      return load.get(10, SECONDS);
    } finally {
      release.countDown();
      executor.shutdownNow();
    }
  }

  private User readInItsOwnRequest(CacheableUserHandlerImpl userHandler,
                                   String userName,
                                   AtomicReference<Thread> reader) throws Exception {
    ExoContainerContext.setCurrentContainer(getContainer());
    RequestLifeCycle.begin(getContainer());
    try {
      reader.set(Thread.currentThread());
      return userHandler.findUserByName(userName, UserStatus.ANY);
    } finally {
      RequestLifeCycle.end();
    }
  }

  /** Waits until the reader waits for the answer of the load it joined */
  private void awaitParked(AtomicReference<Thread> reader, Future<?> read) {
    long deadline = System.nanoTime() + SECONDS.toNanos(10);
    while (!isAwaitingALoad(reader.get())) {
      assertFalse("The read ended without joining the load", read.isDone());
      assertTrue("The read never joined the load", System.nanoTime() < deadline);
      Thread.onSpinWait();
    }
  }

  private boolean isAwaitingALoad(Thread thread) {
    return thread != null
           && thread.getState() == Thread.State.WAITING
           && Arrays.stream(thread.getStackTrace())
                    .anyMatch(frame -> FutureTask.class.getName().equals(frame.getClassName())
                                       && "get".equals(frame.getMethodName()));
  }

  private String folded(String userName) {
    return userName.toLowerCase(Locale.getDefault());
  }

  private ExoCache<String, UserNameMatch> userNameCache() {
    return getContainer().getComponentInstanceOfType(CacheService.class).getCacheInstance("portal.UserName");
  }

  private ExoCache<String, User> userCache() {
    return cacheHandler().getUserCache();
  }

  private OrganizationCacheHandler cacheHandler() {
    return getContainer().getComponentInstanceOfType(OrganizationCacheHandler.class);
  }

  private PicketLinkIDMOrganizationServiceImpl service() {
    return getContainer().getComponentInstanceOfType(PicketLinkIDMOrganizationServiceImpl.class);
  }

  private PicketLinkIDMService idmService() {
    return getContainer().getComponentInstanceOfType(PicketLinkIDMService.class);
  }

  private SessionFactory sessionFactory() {
    return getContainer().getComponentInstanceOfType(IdmHibernateService.class).getSessionFactory();
  }
}
