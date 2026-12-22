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
package org.exoplatform.account.setup.web;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.mockito.Mockito.withSettings;

import java.nio.file.FileSystems;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermissions;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

import org.junit.After;
import org.junit.Assume;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.InOrder;
import org.mockito.Mock;
import org.mockito.junit.MockitoJUnitRunner;
import org.slf4j.LoggerFactory;

import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;

import org.exoplatform.account.setup.constant.SetupState;
import org.exoplatform.account.setup.exception.AccountSetupFailedException;
import org.exoplatform.commons.api.settings.SettingService;
import org.exoplatform.commons.api.settings.SettingValue;
import org.exoplatform.commons.api.settings.data.Context;
import org.exoplatform.commons.api.settings.data.Scope;
import org.exoplatform.commons.utils.PropertyManager;
import org.exoplatform.container.component.ComponentRequestLifecycle;
import org.exoplatform.services.organization.Group;
import org.exoplatform.services.organization.GroupHandler;
import org.exoplatform.services.organization.MembershipHandler;
import org.exoplatform.services.organization.MembershipType;
import org.exoplatform.services.organization.MembershipTypeHandler;
import org.exoplatform.services.organization.OrganizationService;
import org.exoplatform.services.organization.User;
import org.exoplatform.services.organization.UserHandler;
import org.exoplatform.services.organization.idm.UserImpl;

@RunWith(MockitoJUnitRunner.class)
public class AccountSetupServiceTest {

  @Mock
  private SettingService      settingService;

  @Mock
  private OrganizationService organizationService;

  @After
  public void resetBootstrapProperties() {
    for (String property : new String[] { AccountSetupService.ROOT_PASSWORD_PROPERTY,
        AccountSetupService.ROOT_PASSWORD_FILE_PROPERTY, AccountSetupService.ROOT_PASSWORD_RANDOM_PROPERTY,
        AccountSetupService.ROOT_PASSWORD_OUTPUT_PROPERTY, AccountSetupService.DATA_DIR_PROPERTY,
        AccountSetupService.LEGACY_DATA_DIR_PROPERTY }) {
      PropertyManager.setProperty(property, "");
    }
  }

  @Test
  public void shouldNotSkipAccountSetupWhenNothingSet() {
    // Given
    PropertyManager.setProperty(AccountSetupService.ACCOUNT_SETUP_SKIP_PROPERTY, "");
    PropertyManager.setProperty(PropertyManager.DEVELOPING, "");
    when(settingService.getOrThrow(any(Context.class), any(Scope.class), eq(AccountSetupService.ACCOUNT_SETUP_NODE))).thenReturn(null);

    AccountSetupService accountSetupService = new AccountSetupService(settingService, organizationService);

    // When
    boolean mustSkip = accountSetupService.mustSkipAccountSetup();

    // Then
    assertFalse(mustSkip);
  }

  @Test
  public void shouldSkipAccountSetupWhenPropertyIsSet() {
    // Given
    PropertyManager.setProperty(AccountSetupService.ACCOUNT_SETUP_SKIP_PROPERTY, "true");

    AccountSetupService accountSetupService = new AccountSetupService(settingService, organizationService);

    // When
    boolean mustSkip = accountSetupService.mustSkipAccountSetup();

    // Then
    assertTrue(mustSkip);

    PropertyManager.setProperty(AccountSetupService.ACCOUNT_SETUP_SKIP_PROPERTY, "");
  }

  @Test
  public void shouldSkipAccountSetupWhenAlreadyDoneOrSkipped() {
    // Given
    when(settingService.getOrThrow(any(Context.class),
                                   any(Scope.class),
                                   eq(AccountSetupService.ACCOUNT_SETUP_NODE))).thenReturn(new SettingValue("true"));

    AccountSetupService accountSetupService = new AccountSetupService(settingService, organizationService);

    // When
    boolean mustSkip = accountSetupService.mustSkipAccountSetup();

    // Then
    assertTrue(mustSkip);
  }

  @Test
  public void shouldSkipAccountSetupWhenDevelopingModeIsSet() {
    // Given
    PropertyManager.setProperty(PropertyManager.DEVELOPING, "true");

    AccountSetupService accountSetupService = new AccountSetupService(settingService, organizationService);

    // When
    boolean mustSkip = accountSetupService.mustSkipAccountSetup();

    // Then
    assertTrue(mustSkip);

    PropertyManager.setProperty(PropertyManager.DEVELOPING, "");
  }

  @Test
  public void shouldSkipAccountSetupWhenSkipSetup() {
    // Given
    AccountSetupService accountSetupService = new AccountSetupService(settingService, organizationService);

    // When
    boolean mustSkipBefore = accountSetupService.mustSkipAccountSetup();
    accountSetupService.setSkipSetup(true);
    boolean mustSkipAfter = accountSetupService.mustSkipAccountSetup();

    // Then
    assertFalse(mustSkipBefore);
    assertTrue(mustSkipAfter);
  }

  /**
   * The first-start setup creates the first administrator through the
   * organization service directly, outside every REST endpoint guarded by
   * the one-time-password confirmation: a new platform always gets an
   * administrator with a real mailbox, without any code.
   */
  @Test
  public void shouldCreateFirstAdministratorOutsideTheConfirmationGuard() throws Exception {
    OrganizationService orgService = mock(OrganizationService.class,
                                          withSettings().extraInterfaces(ComponentRequestLifecycle.class));
    UserHandler userHandler = mock(UserHandler.class);
    GroupHandler groupHandler = mock(GroupHandler.class);
    MembershipHandler membershipHandler = mock(MembershipHandler.class);
    MembershipTypeHandler membershipTypeHandler = mock(MembershipTypeHandler.class);
    when(orgService.getUserHandler()).thenReturn(userHandler);
    when(orgService.getGroupHandler()).thenReturn(groupHandler);
    when(orgService.getMembershipHandler()).thenReturn(membershipHandler);
    when(orgService.getMembershipTypeHandler()).thenReturn(membershipTypeHandler);
    when(userHandler.findUserByName("root")).thenReturn(new UserImpl("root"));
    UserImpl admin = new UserImpl("admin");
    when(userHandler.createUserInstance("admin")).thenReturn(admin);
    Group administrators = mock(Group.class);
    when(groupHandler.findGroupById("/platform/administrators")).thenReturn(administrators);
    MembershipType anyType = mock(MembershipType.class);
    when(membershipTypeHandler.findMembershipType("*")).thenReturn(anyType);

    when(settingService.setIfAbsent(any(Context.class),
                                    any(Scope.class),
                                    eq(AccountSetupService.ACCOUNT_SETUP_NODE),
                                    any(SettingValue.class))).thenReturn(true);

    AccountSetupService accountSetupService = new AccountSetupService(settingService, orgService);
    assertTrue(accountSetupService.createAccount("admin", "Admin", "Admin", "admin@example.com", "password1", "rootPassword"));

    verify(userHandler).createUser(admin, true);
    verify(membershipHandler).linkMembership(admin, administrators, anyType, true);
    assertEquals("admin@example.com", ((User) admin).getEmail());
    assertTrue(accountSetupService.mustSkipAccountSetup());
  }

  @Test
  public void shouldNotSkipAccountSetupOnInitialInstall() {
    PropertyManager.setProperty(AccountSetupService.ACCOUNT_SETUP_SKIP_PROPERTY, "");
    PropertyManager.setProperty(PropertyManager.DEVELOPING, "");
    when(settingService.getOrThrow(any(Context.class), any(Scope.class), eq(AccountSetupService.ACCOUNT_SETUP_NODE))).thenReturn(null);
    AccountSetupService accountSetupService = new AccountSetupService(settingService, organizationService);

    assertFalse(accountSetupService.mustSkipAccountSetup());
    assertTrue(accountSetupService.isAccountSetupAllowed());
  }

  @Test
  public void shouldSkipAccountSetupWhenTheStateCanNotBeRead() {
    PropertyManager.setProperty(AccountSetupService.ACCOUNT_SETUP_SKIP_PROPERTY, "");
    PropertyManager.setProperty(PropertyManager.DEVELOPING, "");
    when(settingService.getOrThrow(any(Context.class),
                                   any(Scope.class),
                                   eq(AccountSetupService.ACCOUNT_SETUP_NODE))).thenThrow(new IllegalStateException("read failed"));
    when(settingService.getFromStore(any(Context.class),
                                     any(Scope.class),
                                     eq(AccountSetupService.ACCOUNT_SETUP_NODE))).thenThrow(new IllegalStateException("read failed"));
    AccountSetupService accountSetupService = new AccountSetupService(settingService, organizationService);

    assertTrue(accountSetupService.mustSkipAccountSetup());
    assertFalse(accountSetupService.isAccountSetupAllowed());
    assertEquals(SetupState.UNKNOWN, accountSetupService.getStoredSetupState());
  }

  @Test
  public void shouldLetALaterSuccessfulReadDecideAfterAFailedOne() {
    PropertyManager.setProperty(AccountSetupService.ACCOUNT_SETUP_SKIP_PROPERTY, "");
    PropertyManager.setProperty(PropertyManager.DEVELOPING, "");
    when(settingService.getOrThrow(any(Context.class),
                                   any(Scope.class),
                                   eq(AccountSetupService.ACCOUNT_SETUP_NODE))).thenThrow(new IllegalStateException("read failed"))
                                                                                 .thenReturn(null)
                                                                                 .thenReturn(new SettingValue("true"));
    AccountSetupService accountSetupService = new AccountSetupService(settingService, organizationService);

    assertTrue(accountSetupService.mustSkipAccountSetup());
    assertFalse(accountSetupService.mustSkipAccountSetup());
    assertTrue(accountSetupService.mustSkipAccountSetup());
    // Once done, the answer is kept
    assertTrue(accountSetupService.mustSkipAccountSetup());
    verify(settingService, times(3)).getOrThrow(any(Context.class),
                                                any(Scope.class),
                                                eq(AccountSetupService.ACCOUNT_SETUP_NODE));
  }

  @Test
  public void shouldRefuseTheAccountCreationOnceTheSetupIsDone() {
    PropertyManager.setProperty(AccountSetupService.ACCOUNT_SETUP_SKIP_PROPERTY, "");
    PropertyManager.setProperty(PropertyManager.DEVELOPING, "");
    when(settingService.getFromStore(any(Context.class),
                                   any(Scope.class),
                                   eq(AccountSetupService.ACCOUNT_SETUP_NODE))).thenReturn(new SettingValue("true"));

    AccountSetupService accountSetupService = new AccountSetupService(settingService, organizationService);
    boolean created = accountSetupService.createAccount("admin", "Admin", "Admin", "admin@example.com", "password1", "rootPassword");

    assertFalse(created);
    verify(organizationService, never()).getUserHandler();
    verifyNothingRecorded();
  }

  @Test
  public void shouldRefuseTheAccountCreationWhenTheStateCanNotBeRead() {
    PropertyManager.setProperty(AccountSetupService.ACCOUNT_SETUP_SKIP_PROPERTY, "");
    PropertyManager.setProperty(PropertyManager.DEVELOPING, "");
    when(settingService.getFromStore(any(Context.class),
                                   any(Scope.class),
                                   eq(AccountSetupService.ACCOUNT_SETUP_NODE))).thenThrow(new IllegalStateException("read failed"));

    AccountSetupService accountSetupService = new AccountSetupService(settingService, organizationService);
    boolean created = accountSetupService.createAccount("admin", "Admin", "Admin", "admin@example.com", "password1", "rootPassword");

    assertFalse(created);
    verify(organizationService, never()).getUserHandler();
    verifyNothingRecorded();
  }

  @Test
  public void shouldRefuseTheAccountCreationWhenOnlyTheCacheSaysNotDone() {
    PropertyManager.setProperty(AccountSetupService.ACCOUNT_SETUP_SKIP_PROPERTY, "");
    PropertyManager.setProperty(PropertyManager.DEVELOPING, "");
    when(settingService.getOrThrow(any(Context.class),
                                   any(Scope.class),
                                   eq(AccountSetupService.ACCOUNT_SETUP_NODE))).thenReturn(null);
    when(settingService.getFromStore(any(Context.class),
                                     any(Scope.class),
                                     eq(AccountSetupService.ACCOUNT_SETUP_NODE))).thenReturn(new SettingValue("true"));

    AccountSetupService accountSetupService = new AccountSetupService(settingService, organizationService);

    assertFalse(accountSetupService.mustSkipAccountSetup());
    assertFalse(accountSetupService.createAccount("admin", "Admin", "Admin", "admin@example.com", "password1", "rootPassword"));
    verify(organizationService, never()).getUserHandler();
  }

  @Test
  public void shouldRememberTheSetupStateReadFromTheStoreWhenTheCacheSaysNotDone() {
    PropertyManager.setProperty(AccountSetupService.ACCOUNT_SETUP_SKIP_PROPERTY, "");
    PropertyManager.setProperty(PropertyManager.DEVELOPING, "");
    when(settingService.getOrThrow(any(Context.class),
                                   any(Scope.class),
                                   eq(AccountSetupService.ACCOUNT_SETUP_NODE))).thenReturn(null);
    when(settingService.getFromStore(any(Context.class),
                                     any(Scope.class),
                                     eq(AccountSetupService.ACCOUNT_SETUP_NODE))).thenReturn(new SettingValue("true"));

    AccountSetupService accountSetupService = new AccountSetupService(settingService, organizationService);

    assertFalse(accountSetupService.mustSkipAccountSetup());
    assertFalse(accountSetupService.isAccountSetupAllowed());
    assertTrue(accountSetupService.mustSkipAccountSetup());
  }

  @Test
  public void shouldCreateTheFirstAdministratorOnlyOnceWhenSubmittedTwiceAtTheSameTime() throws Exception {
    PropertyManager.setProperty(AccountSetupService.ACCOUNT_SETUP_SKIP_PROPERTY, "");
    PropertyManager.setProperty(PropertyManager.DEVELOPING, "");
    AtomicBoolean stored = new AtomicBoolean(false);
    stubStore(stored);
    UserHandler userHandler = mock(UserHandler.class);
    OrganizationService orgService = mockOrganizationService(userHandler);
    CountDownLatch release = new CountDownLatch(1);
    CountDownLatch reached = new CountDownLatch(1);
    AtomicInteger created = new AtomicInteger();
    doAnswer(i -> {
      created.incrementAndGet();
      reached.countDown();
      assertTrue(release.await(10, TimeUnit.SECONDS));
      return null;
    }).when(userHandler).createUser(any(User.class), eq(true));

    AccountSetupService accountSetupService = new AccountSetupService(settingService, orgService);
    AtomicInteger accepted = new AtomicInteger();
    Runnable submit = () -> {
      if (accountSetupService.createAccount("admin", "Admin", "Admin", "admin@example.com", "password1", "rootPassword")) {
        accepted.incrementAndGet();
      }
    };
    Thread first = new Thread(submit);
    first.start();
    assertTrue(reached.await(10, TimeUnit.SECONDS));
    Thread second = new Thread(submit);
    second.start();
    second.join(10000);
    release.countDown();
    first.join(10000);

    assertFalse(first.isAlive() || second.isAlive());
    assertEquals(1, accepted.get());
    assertEquals(1, created.get());
  }

  /**
   * With a store that records the setup once, whichever node asks, the setup
   * of one node runs and the other is refused, with the root password and the
   * accounts unchanged.
   */
  @Test
  public void shouldRunOnlyOneOfTwoSetupsSubmittedAtTheSameTimeOnTwoNodes() throws Exception {
    PropertyManager.setProperty(AccountSetupService.ACCOUNT_SETUP_SKIP_PROPERTY, "");
    PropertyManager.setProperty(PropertyManager.DEVELOPING, "");
    AtomicBoolean stored = new AtomicBoolean(false);
    CyclicBarrier bothRead = new CyclicBarrier(2);
    when(settingService.getFromStore(any(Context.class),
                                     any(Scope.class),
                                     eq(AccountSetupService.ACCOUNT_SETUP_NODE))).thenAnswer(i -> {
                                       boolean done = stored.get();
                                       bothRead.await(10, TimeUnit.SECONDS);
                                       return done ? new SettingValue("true") : null;
                                     });
    when(settingService.setIfAbsent(any(Context.class),
                                    any(Scope.class),
                                    eq(AccountSetupService.ACCOUNT_SETUP_NODE),
                                    any(SettingValue.class))).thenAnswer(i -> stored.compareAndSet(false, true));
    UserHandler userHandler = mock(UserHandler.class);
    OrganizationService orgService = mockOrganizationService(userHandler);
    AccountSetupService firstNode = new AccountSetupService(settingService, orgService);
    AccountSetupService secondNode = new AccountSetupService(settingService, orgService);

    ExecutorService executor = Executors.newFixedThreadPool(2);
    try {
      Future<Boolean> first = executor.submit(() -> firstNode.createAccount("admin1",
                                                                            "Admin",
                                                                            "One",
                                                                            "admin1@example.com",
                                                                            "password1",
                                                                            "rootPassword1"));
      Future<Boolean> second = executor.submit(() -> secondNode.createAccount("admin2",
                                                                              "Admin",
                                                                              "Two",
                                                                              "admin2@example.com",
                                                                              "password2",
                                                                              "rootPassword2"));
      boolean firstRan = first.get(20, TimeUnit.SECONDS);
      boolean secondRan = second.get(20, TimeUnit.SECONDS);

      assertTrue(firstRan ^ secondRan);
    } finally {
      executor.shutdownNow();
    }
    verify(userHandler, times(1)).createUser(any(User.class), eq(true));
    verify(userHandler, times(1)).saveUser(any(User.class), eq(false));
    assertTrue(firstNode.mustSkipAccountSetup());
    assertTrue(secondNode.mustSkipAccountSetup());
  }

  @Test
  public void shouldRecordTheSetupBeforeTouchingAnyAccount() throws Exception {
    PropertyManager.setProperty(AccountSetupService.ACCOUNT_SETUP_SKIP_PROPERTY, "");
    PropertyManager.setProperty(PropertyManager.DEVELOPING, "");
    stubStore(new AtomicBoolean(false));
    UserHandler userHandler = mock(UserHandler.class);
    OrganizationService orgService = mockOrganizationService(userHandler);

    AccountSetupService accountSetupService = new AccountSetupService(settingService, orgService);
    assertTrue(accountSetupService.createAccount("admin", "Admin", "Admin", "admin@example.com", "password1", "rootPassword"));

    InOrder order = inOrder(settingService, userHandler);
    order.verify(settingService).setIfAbsent(any(Context.class),
                                             any(Scope.class),
                                             eq(AccountSetupService.ACCOUNT_SETUP_NODE),
                                             any(SettingValue.class));
    order.verify(userHandler).saveUser(any(User.class), eq(false));
    order.verify(userHandler).createUser(any(User.class), eq(true));
  }

  @Test
  public void shouldRefuseTheAccountCreationWhenAnotherSetupIsRecordedFirst() throws Exception {
    PropertyManager.setProperty(AccountSetupService.ACCOUNT_SETUP_SKIP_PROPERTY, "");
    PropertyManager.setProperty(PropertyManager.DEVELOPING, "");
    when(settingService.getFromStore(any(Context.class),
                                     any(Scope.class),
                                     eq(AccountSetupService.ACCOUNT_SETUP_NODE))).thenReturn(null);
    when(settingService.setIfAbsent(any(Context.class),
                                    any(Scope.class),
                                    eq(AccountSetupService.ACCOUNT_SETUP_NODE),
                                    any(SettingValue.class))).thenReturn(false);

    UserHandler userHandler = mock(UserHandler.class);
    OrganizationService orgService = mockOrganizationService(userHandler);
    AccountSetupService accountSetupService = new AccountSetupService(settingService, orgService);

    assertFalse(accountSetupService.createAccount("admin", "Admin", "Admin", "admin@example.com", "password1", "rootPassword"));
    verify(userHandler, never()).saveUser(any(User.class), eq(false));
    verify(userHandler, never()).createUser(any(User.class), eq(true));
    assertTrue(accountSetupService.mustSkipAccountSetup());
  }

  /**
   * The save of the done state fails: the setup is reported as failed before
   * any account is touched, and this node does not remember it as done, so
   * that it keeps answering what the store says.
   */
  @Test
  public void shouldReportTheSetupAsFailedWhenTheDoneStateCanNotBeStored() throws Exception {
    PropertyManager.setProperty(AccountSetupService.ACCOUNT_SETUP_SKIP_PROPERTY, "");
    PropertyManager.setProperty(PropertyManager.DEVELOPING, "");
    when(settingService.getFromStore(any(Context.class),
                                     any(Scope.class),
                                     eq(AccountSetupService.ACCOUNT_SETUP_NODE))).thenReturn(null);
    when(settingService.setIfAbsent(any(Context.class),
                                    any(Scope.class),
                                    eq(AccountSetupService.ACCOUNT_SETUP_NODE),
                                    any(SettingValue.class))).thenThrow(new IllegalStateException("save failed"));

    UserHandler userHandler = mock(UserHandler.class);
    OrganizationService orgService = mockOrganizationService(userHandler);
    AccountSetupService accountSetupService = new AccountSetupService(settingService, orgService);

    AccountSetupFailedException failure = assertThrows(AccountSetupFailedException.class,
                                                       () -> accountSetupService.createAccount("admin",
                                                                                               "Admin",
                                                                                               "Admin",
                                                                                               "admin@example.com",
                                                                                               "password1",
                                                                                               "rootPassword"));
    assertNotNull(failure.getCause());
    verify(userHandler, never()).saveUser(any(User.class), eq(false));
    verify(userHandler, never()).createUser(any(User.class), eq(true));
    assertFalse(accountSetupService.mustSkipAccountSetup());
    assertTrue(accountSetupService.isAccountSetupAllowed());
  }

  @Test
  public void shouldNotRememberTheSkipWhenTheSetupCanNotBeRecorded() {
    PropertyManager.setProperty(AccountSetupService.ACCOUNT_SETUP_SKIP_PROPERTY, "");
    PropertyManager.setProperty(PropertyManager.DEVELOPING, "");
    when(settingService.setIfAbsent(any(Context.class),
                                    any(Scope.class),
                                    eq(AccountSetupService.ACCOUNT_SETUP_NODE),
                                    any(SettingValue.class))).thenThrow(new IllegalStateException("save failed"));
    AccountSetupService accountSetupService = new AccountSetupService(settingService, organizationService);

    assertThrows(AccountSetupFailedException.class, () -> accountSetupService.setSkipSetup(true));

    assertFalse(accountSetupService.mustSkipAccountSetup());
  }

  @Test
  public void shouldRememberTheSkipOnceTheSetupIsRecorded() {
    PropertyManager.setProperty(AccountSetupService.ACCOUNT_SETUP_SKIP_PROPERTY, "");
    PropertyManager.setProperty(PropertyManager.DEVELOPING, "");
    when(settingService.setIfAbsent(any(Context.class),
                                    any(Scope.class),
                                    eq(AccountSetupService.ACCOUNT_SETUP_NODE),
                                    any(SettingValue.class))).thenReturn(true);
    AccountSetupService accountSetupService = new AccountSetupService(settingService, organizationService);

    accountSetupService.setSkipSetup(true);

    assertTrue(accountSetupService.mustSkipAccountSetup());
  }

  /**
   * A step that fails once the done state is stored is reported, and the setup
   * is not offered again: an administrator completes the accounts.
   */
  @Test
  public void shouldReportAFailedStepOnceTheSetupIsRecorded() throws Exception {
    PropertyManager.setProperty(AccountSetupService.ACCOUNT_SETUP_SKIP_PROPERTY, "");
    PropertyManager.setProperty(PropertyManager.DEVELOPING, "");
    stubStore(new AtomicBoolean(false));
    UserHandler userHandler = mock(UserHandler.class);
    OrganizationService orgService = mockOrganizationService(userHandler);
    doThrow(new IllegalStateException("create failed")).when(userHandler).createUser(any(User.class), eq(true));

    AccountSetupService accountSetupService = new AccountSetupService(settingService, orgService);

    assertThrows(AccountSetupFailedException.class,
                 () -> accountSetupService.createAccount("admin", "Admin", "Admin", "admin@example.com", "password1", "rootPassword"));
    verify(settingService).setIfAbsent(any(Context.class),
                                       any(Scope.class),
                                       eq(AccountSetupService.ACCOUNT_SETUP_NODE),
                                       any(SettingValue.class));
    assertTrue(accountSetupService.mustSkipAccountSetup());
    assertFalse(accountSetupService.isAccountSetupAllowed());
  }

  /**
   * A store shared by the nodes: the read answers what is stored, and the
   * record is stored once, which the unique key of the setting gives where its
   * scope has a row.
   */
  private void stubStore(AtomicBoolean stored) {
    when(settingService.getFromStore(any(Context.class),
                                     any(Scope.class),
                                     eq(AccountSetupService.ACCOUNT_SETUP_NODE))).thenAnswer(i -> stored.get() ? new SettingValue("true")
                                                                                                               : null);
    when(settingService.setIfAbsent(any(Context.class),
                                    any(Scope.class),
                                    eq(AccountSetupService.ACCOUNT_SETUP_NODE),
                                    any(SettingValue.class))).thenAnswer(i -> stored.compareAndSet(false, true));
  }

  private OrganizationService mockOrganizationService(UserHandler userHandler) throws Exception {
    OrganizationService orgService = mock(OrganizationService.class,
                                          withSettings().extraInterfaces(ComponentRequestLifecycle.class));
    lenient().when(orgService.getUserHandler()).thenReturn(userHandler);
    lenient().when(orgService.getGroupHandler()).thenReturn(mock(GroupHandler.class));
    lenient().when(orgService.getMembershipHandler()).thenReturn(mock(MembershipHandler.class));
    lenient().when(orgService.getMembershipTypeHandler()).thenReturn(mock(MembershipTypeHandler.class));
    lenient().when(userHandler.findUserByName("root")).thenReturn(new UserImpl("root"));
    lenient().when(userHandler.authenticate(any(String.class), any(String.class))).thenReturn(true);
    lenient().when(userHandler.createUserInstance(any(String.class))).thenAnswer(i -> new UserImpl(i.getArgument(0)));
    return orgService;
  }

  // ---- Root password bootstrap ----

  private void verifyNothingRecorded() {
    verify(settingService, never()).setIfAbsent(any(Context.class),
                                                any(Scope.class),
                                                any(String.class),
                                                any(SettingValue.class));
  }

  private AccountSetupService firstStart(AtomicBoolean stored, OrganizationService orgService) {
    PropertyManager.setProperty(AccountSetupService.ACCOUNT_SETUP_SKIP_PROPERTY, "");
    PropertyManager.setProperty(PropertyManager.DEVELOPING, "");
    stubStore(stored);
    return new AccountSetupService(settingService, orgService);
  }

  @Test
  public void shouldBootstrapRootPasswordFromFileAfterRecordingTheSetup() throws Exception {
    Path file = Files.createTempFile("root-password", ".txt");
    try {
      Files.writeString(file, "S3cret-pass\r\n\n");
      PropertyManager.setProperty(AccountSetupService.ROOT_PASSWORD_FILE_PROPERTY, file.toString());
      UserHandler userHandler = mock(UserHandler.class);
      User root = new UserImpl("root");
      OrganizationService orgService = mockOrganizationService(userHandler);
      when(userHandler.findUserByName("root")).thenReturn(root);
      AccountSetupService service = firstStart(new AtomicBoolean(false), orgService);

      assertTrue(service.bootstrapRootPassword());

      assertEquals("S3cret-pass", root.getPassword());
      InOrder order = inOrder(settingService, userHandler);
      order.verify(settingService).setIfAbsent(any(Context.class),
                                               any(Scope.class),
                                               eq(AccountSetupService.ACCOUNT_SETUP_NODE),
                                               any(SettingValue.class));
      order.verify(userHandler).saveUser(root, false);
      verify(settingService, never()).set(any(Context.class),
                                          any(Scope.class),
                                          eq(AccountSetupService.ROOT_PASSWORD_CHANGE_NODE),
                                          any(SettingValue.class));
      assertTrue(service.mustSkipAccountSetup());
      assertFalse(service.bootstrapRootPassword());
    } finally {
      Files.deleteIfExists(file);
    }
  }

  @Test
  public void shouldBootstrapRootPasswordFromProperty() throws Exception {
    PropertyManager.setProperty(AccountSetupService.ROOT_PASSWORD_PROPERTY, "Prop-pass1");
    UserHandler userHandler = mock(UserHandler.class);
    User root = new UserImpl("root");
    OrganizationService orgService = mockOrganizationService(userHandler);
    when(userHandler.findUserByName("root")).thenReturn(root);

    assertTrue(firstStart(new AtomicBoolean(false), orgService).bootstrapRootPassword());

    assertEquals("Prop-pass1", root.getPassword());
  }

  @Test
  public void shouldDoNothingWithoutBootstrapConfiguration() throws Exception {
    UserHandler userHandler = mock(UserHandler.class);
    AccountSetupService service = firstStart(new AtomicBoolean(false), mockOrganizationService(userHandler));

    assertFalse(service.isRootPasswordBootstrapConfigured());
    assertFalse(service.bootstrapRootPassword());

    verifyNothingRecorded();
    verify(userHandler, never()).saveUser(any(User.class), any(Boolean.class));
  }

  @Test
  public void shouldIgnoreBlankConfiguredRootPassword() throws Exception {
    PropertyManager.setProperty(AccountSetupService.ROOT_PASSWORD_PROPERTY, "   ");
    UserHandler userHandler = mock(UserHandler.class);
    AccountSetupService service = firstStart(new AtomicBoolean(false), mockOrganizationService(userHandler));

    assertFalse(service.isRootPasswordBootstrapConfigured());
    assertFalse(service.bootstrapRootPassword());
    verify(userHandler, never()).saveUser(any(User.class), any(Boolean.class));
  }

  @Test
  public void shouldNotBootstrapWhenTheSetupIsAlreadyDone() throws Exception {
    PropertyManager.setProperty(AccountSetupService.ROOT_PASSWORD_PROPERTY, "Prop-pass1");
    UserHandler userHandler = mock(UserHandler.class);
    AccountSetupService service = firstStart(new AtomicBoolean(true), mockOrganizationService(userHandler));
    when(settingService.getOrThrow(any(Context.class),
                                   any(Scope.class),
                                   eq(AccountSetupService.ACCOUNT_SETUP_NODE))).thenReturn(new SettingValue("true"));

    assertFalse(service.bootstrapRootPassword());

    verifyNothingRecorded();
    verify(userHandler, never()).saveUser(any(User.class), any(Boolean.class));
  }

  @Test
  public void shouldNotReplacePasswordWhenAnotherNodeRecordedTheSetupFirst() throws Exception {
    assumePosixFileSystem();
    Path dir = Files.createTempDirectory("root-pwd");
    Path file = dir.resolve("root-password");
    try {
      PropertyManager.setProperty(AccountSetupService.ROOT_PASSWORD_RANDOM_PROPERTY, "true");
      PropertyManager.setProperty(AccountSetupService.ROOT_PASSWORD_OUTPUT_PROPERTY, file.toString());
      UserHandler userHandler = mock(UserHandler.class);
      AccountSetupService service = firstStart(new AtomicBoolean(false), mockOrganizationService(userHandler));
      when(settingService.setIfAbsent(any(Context.class),
                                      any(Scope.class),
                                      eq(AccountSetupService.ACCOUNT_SETUP_NODE),
                                      any(SettingValue.class))).thenReturn(false);

      assertFalse(service.bootstrapRootPassword());

      verify(userHandler, never()).saveUser(any(User.class), any(Boolean.class));
      assertFalse(Files.exists(file));
    } finally {
      Files.deleteIfExists(file);
      Files.deleteIfExists(dir);
    }
  }

  @Test
  public void shouldGenerateRandomRootPasswordIntoOwnerOnlyFile() throws Exception {
    assumePosixFileSystem();
    Path dir = Files.createTempDirectory("root-pwd");
    Path file = dir.resolve("root-password");
    try {
      PropertyManager.setProperty(AccountSetupService.ROOT_PASSWORD_RANDOM_PROPERTY, "true");
      PropertyManager.setProperty(AccountSetupService.ROOT_PASSWORD_OUTPUT_PROPERTY, file.toString());
      UserHandler userHandler = mock(UserHandler.class);
      User root = new UserImpl("root");
      OrganizationService orgService = mockOrganizationService(userHandler);
      when(userHandler.findUserByName("root")).thenReturn(root);

      assertTrue(firstStart(new AtomicBoolean(false), orgService).bootstrapRootPassword());

      String written = Files.readString(file).trim();
      assertEquals(24, written.length());
      assertEquals(written, root.getPassword());
      assertEquals(PosixFilePermissions.fromString("rw-------"),
                   Files.getPosixFilePermissions(file));
      verify(settingService).set(eq(Context.GLOBAL),
                                 eq(Scope.GLOBAL),
                                 eq(AccountSetupService.ROOT_PASSWORD_CHANGE_NODE),
                                 any(SettingValue.class));
    } finally {
      Files.deleteIfExists(file);
      Files.deleteIfExists(dir);
    }
  }

  @Test
  public void shouldWriteGeneratedPasswordToWellKnownLocationUnderDataDirOrItsLegacyName() throws Exception {
    assumePosixFileSystem();
    for (String property : new String[] { AccountSetupService.DATA_DIR_PROPERTY,
        AccountSetupService.LEGACY_DATA_DIR_PROPERTY }) {
      Path dataDir = Files.createTempDirectory("data");
      Path file = dataDir.resolve(AccountSetupService.ROOT_PASSWORD_DEFAULT_PATH);
      try {
        PropertyManager.setProperty(AccountSetupService.ROOT_PASSWORD_RANDOM_PROPERTY, "true");
        PropertyManager.setProperty(property, dataDir.toString());
        UserHandler userHandler = mock(UserHandler.class);
        User root = new UserImpl("root");
        OrganizationService orgService = mockOrganizationService(userHandler);
        when(userHandler.findUserByName("root")).thenReturn(root);

        assertTrue(firstStart(new AtomicBoolean(false), orgService).bootstrapRootPassword());
        assertEquals(Files.readString(file).trim(), root.getPassword());
      } finally {
        PropertyManager.setProperty(property, "");
        Files.deleteIfExists(file);
        Files.deleteIfExists(file.getParent());
        Files.deleteIfExists(dataDir);
      }
    }
  }

  @Test
  public void shouldKeepTheSetupScreenWhenNoLocationIsKnownForTheGeneratedPassword() throws Exception {
    assumePosixFileSystem();
    PropertyManager.setProperty(AccountSetupService.ROOT_PASSWORD_RANDOM_PROPERTY, "true");
    UserHandler userHandler = mock(UserHandler.class);
    AccountSetupService service = firstStart(new AtomicBoolean(false), mockOrganizationService(userHandler));

    assertFalse(service.bootstrapRootPassword());

    verify(userHandler, never()).saveUser(any(User.class), any(Boolean.class));
    assertFalse(service.mustSkipAccountSetup());
  }

  @Test
  public void shouldNotOverwriteAnExistingPasswordFile() throws Exception {
    assumePosixFileSystem();
    Path dir = Files.createTempDirectory("root-pwd");
    Path file = dir.resolve("root-password");
    try {
      Files.writeString(file, "leftover");
      PropertyManager.setProperty(AccountSetupService.ROOT_PASSWORD_RANDOM_PROPERTY, "true");
      PropertyManager.setProperty(AccountSetupService.ROOT_PASSWORD_OUTPUT_PROPERTY, file.toString());
      UserHandler userHandler = mock(UserHandler.class);
      AccountSetupService service = firstStart(new AtomicBoolean(false), mockOrganizationService(userHandler));

      assertFalse(service.bootstrapRootPassword());

      assertEquals("leftover", Files.readString(file));
      verifyNothingRecorded();
      assertFalse(service.mustSkipAccountSetup());
    } finally {
      Files.deleteIfExists(file);
      Files.deleteIfExists(dir);
    }
  }

  @Test
  public void shouldForgetTheSetupAndRemoveTheFileWhenRootCanNotBeUpdated() throws Exception {
    assumePosixFileSystem();
    Path dir = Files.createTempDirectory("root-pwd");
    Path file = dir.resolve("root-password");
    try {
      PropertyManager.setProperty(AccountSetupService.ROOT_PASSWORD_RANDOM_PROPERTY, "true");
      PropertyManager.setProperty(AccountSetupService.ROOT_PASSWORD_OUTPUT_PROPERTY, file.toString());
      UserHandler userHandler = mock(UserHandler.class);
      OrganizationService orgService = mockOrganizationService(userHandler);
      when(userHandler.findUserByName("root")).thenReturn(null);
      AccountSetupService service = firstStart(new AtomicBoolean(false), orgService);

      assertFalse(service.bootstrapRootPassword());

      assertFalse(Files.exists(file));
      verify(settingService).remove(Context.GLOBAL, Scope.GLOBAL, AccountSetupService.ACCOUNT_SETUP_NODE);
      verify(settingService).remove(Context.GLOBAL, Scope.GLOBAL, AccountSetupService.ROOT_PASSWORD_CHANGE_NODE);
      assertFalse(service.mustSkipAccountSetup());
    } finally {
      Files.deleteIfExists(file);
      Files.deleteIfExists(dir);
    }
  }

  @Test
  public void shouldKeepTheGeneratedFileAndTheSetupOnceThePasswordIsStored() throws Exception {
    assumePosixFileSystem();
    Path dir = Files.createTempDirectory("root-pwd");
    Path file = dir.resolve("root-password");
    try {
      PropertyManager.setProperty(AccountSetupService.ROOT_PASSWORD_RANDOM_PROPERTY, "true");
      PropertyManager.setProperty(AccountSetupService.ROOT_PASSWORD_OUTPUT_PROPERTY, file.toString());
      UserHandler userHandler = mock(UserHandler.class);
      User root = new UserImpl("root");
      OrganizationService orgService = mockOrganizationService(userHandler);
      when(userHandler.findUserByName("root")).thenReturn(root);
      AccountSetupService service = firstStart(new AtomicBoolean(false), orgService);

      assertTrue(service.bootstrapRootPassword());

      assertTrue(Files.exists(file));
      verify(settingService, never()).remove(Context.GLOBAL, Scope.GLOBAL, AccountSetupService.ACCOUNT_SETUP_NODE);
    } finally {
      Files.deleteIfExists(file);
      Files.deleteIfExists(dir);
    }
  }

  @Test
  public void shouldRequireRootPasswordChangeUntilItIsChangedAndRemoveTheFile() throws Exception {
    Path dir = Files.createTempDirectory("root-pwd");
    Path file = dir.resolve("root-password");
    Files.writeString(file, "generated");
    try {
      PropertyManager.setProperty(AccountSetupService.ROOT_PASSWORD_OUTPUT_PROPERTY, file.toString());
      when(settingService.getOrThrow(any(Context.class), any(Scope.class), eq(AccountSetupService.ROOT_PASSWORD_CHANGE_NODE)))
          .thenReturn(new SettingValue("true"));
      AccountSetupService service = new AccountSetupService(settingService,
                                                            mockOrganizationService(mock(UserHandler.class)));

      assertTrue(service.isRootPasswordChangeRequired());
      service.rootPasswordChanged("new-password");

      verify(settingService).remove(Context.GLOBAL, Scope.GLOBAL, AccountSetupService.ROOT_PASSWORD_CHANGE_NODE);
      assertFalse(Files.exists(file));
    } finally {
      Files.deleteIfExists(file);
      Files.deleteIfExists(dir);
    }
  }

  @Test
  public void shouldKeepRequiringRootPasswordChangeWhenTheRequirementCanNotBeRead() {
    when(settingService.getOrThrow(any(Context.class), any(Scope.class), eq(AccountSetupService.ROOT_PASSWORD_CHANGE_NODE)))
        .thenReturn(new SettingValue("true"))
        .thenThrow(new IllegalStateException("store down"));
    AccountSetupService service = new AccountSetupService(settingService, organizationService);

    assertTrue(service.isRootPasswordChangeRequired());
    assertTrue("a failed read must not lift the requirement", service.isRootPasswordChangeRequired());
  }

  @Test
  public void shouldNotRequireRootPasswordChangeWhenNoValueIsKnownAndTheReadFails() {
    when(settingService.getOrThrow(any(Context.class), any(Scope.class), eq(AccountSetupService.ROOT_PASSWORD_CHANGE_NODE)))
        .thenThrow(new IllegalStateException("store down"));
    AccountSetupService service = new AccountSetupService(settingService, organizationService);

    assertFalse(service.isRootPasswordChangeRequired());
    service.rootPasswordChanged("new-password");

    verify(settingService, never()).remove(any(Context.class), any(Scope.class), any(String.class));
  }

  @Test
  public void shouldNotRequireRootPasswordChangeByDefault() {
    AccountSetupService service = new AccountSetupService(settingService, organizationService);

    assertFalse(service.isRootPasswordChangeRequired());
    service.rootPasswordChanged("new-password");

    verify(settingService, never()).remove(any(Context.class), any(Scope.class), any(String.class));
  }

  @Test
  public void shouldKeepTheSetupScreenWhenThePasswordFileIsMissingOrTooLarge() throws Exception {
    Path dir = Files.createTempDirectory("root-pwd");
    Path big = dir.resolve("big");
    try {
      UserHandler userHandler = mock(UserHandler.class);
      OrganizationService orgService = mockOrganizationService(userHandler);

      PropertyManager.setProperty(AccountSetupService.ROOT_PASSWORD_FILE_PROPERTY, dir.resolve("missing").toString());
      assertFalse(firstStart(new AtomicBoolean(false), orgService).bootstrapRootPassword());

      Files.writeString(big, "x".repeat(2048));
      PropertyManager.setProperty(AccountSetupService.ROOT_PASSWORD_FILE_PROPERTY, big.toString());
      assertFalse(firstStart(new AtomicBoolean(false), orgService).bootstrapRootPassword());

      verifyNothingRecorded();
      verify(userHandler, never()).saveUser(any(User.class), any(Boolean.class));
    } finally {
      Files.deleteIfExists(big);
      Files.deleteIfExists(dir);
    }
  }

  @Test
  public void shouldStillRemoveTheFileWhenTheRecordedSetupCanNotBeForgotten() throws Exception {
    assumePosixFileSystem();
    Path dir = Files.createTempDirectory("root-pwd");
    Path file = dir.resolve("root-password");
    try {
      PropertyManager.setProperty(AccountSetupService.ROOT_PASSWORD_RANDOM_PROPERTY, "true");
      PropertyManager.setProperty(AccountSetupService.ROOT_PASSWORD_OUTPUT_PROPERTY, file.toString());
      UserHandler userHandler = mock(UserHandler.class);
      OrganizationService orgService = mockOrganizationService(userHandler);
      when(userHandler.findUserByName("root")).thenReturn(null);
      AccountSetupService service = firstStart(new AtomicBoolean(false), orgService);
      doThrow(new IllegalStateException("store down")).when(settingService)
                                                      .remove(Context.GLOBAL,
                                                              Scope.GLOBAL,
                                                              AccountSetupService.ACCOUNT_SETUP_NODE);

      assertFalse(service.bootstrapRootPassword());

      assertFalse(Files.exists(file));
    } finally {
      Files.deleteIfExists(file);
      Files.deleteIfExists(dir);
    }
  }

  @Test
  public void shouldClearTheRequirementEvenWhenTheGeneratedFileLocationIsUnknown() throws Exception {
    when(settingService.getOrThrow(any(Context.class), any(Scope.class), eq(AccountSetupService.ROOT_PASSWORD_CHANGE_NODE)))
        .thenReturn(new SettingValue("true"));

    new AccountSetupService(settingService, mockOrganizationService(mock(UserHandler.class))).rootPasswordChanged("new-password");

    verify(settingService).remove(Context.GLOBAL, Scope.GLOBAL, AccountSetupService.ROOT_PASSWORD_CHANGE_NODE);
  }

  @Test
  public void shouldAttemptTheBootstrapOnlyOncePerStart() throws Exception {
    PropertyManager.setProperty(AccountSetupService.ROOT_PASSWORD_PROPERTY, "Prop-pass1");
    UserHandler userHandler = mock(UserHandler.class);
    OrganizationService orgService = mockOrganizationService(userHandler);
    when(userHandler.findUserByName("root")).thenReturn(null);
    AccountSetupService service = firstStart(new AtomicBoolean(false), orgService);

    assertFalse(service.bootstrapRootPassword());
    assertFalse(service.bootstrapRootPassword());
    assertFalse(service.bootstrapRootPassword());

    verify(settingService, times(1)).setIfAbsent(any(Context.class),
                                                 any(Scope.class),
                                                 eq(AccountSetupService.ACCOUNT_SETUP_NODE),
                                                 any(SettingValue.class));
  }

  @Test
  public void shouldNotGenerateARandomPasswordWhenTheConfiguredPasswordFileIsEmpty() throws Exception {
    Path dir = Files.createTempDirectory("root-pwd");
    Path file = Files.createFile(dir.resolve("empty"));
    Path generated = dir.resolve("generated");
    try {
      PropertyManager.setProperty(AccountSetupService.ROOT_PASSWORD_FILE_PROPERTY, file.toString());
      PropertyManager.setProperty(AccountSetupService.ROOT_PASSWORD_RANDOM_PROPERTY, "true");
      // A random password could be written, so that only the empty file stops it
      PropertyManager.setProperty(AccountSetupService.ROOT_PASSWORD_OUTPUT_PROPERTY, generated.toString());
      UserHandler userHandler = mock(UserHandler.class);
      AccountSetupService service = firstStart(new AtomicBoolean(false), mockOrganizationService(userHandler));

      assertFalse(service.bootstrapRootPassword());

      assertFalse(Files.exists(generated));
      verifyNothingRecorded();
      verify(userHandler, never()).saveUser(any(User.class), any(Boolean.class));
    } finally {
      Files.deleteIfExists(generated);
      Files.deleteIfExists(file);
      Files.deleteIfExists(dir);
    }
  }

  @Test
  public void shouldForgetTheSetupEvenWhenTheRequirementCanNotBeRemovedDuringTheRollback() throws Exception {
    assumePosixFileSystem();
    Path dir = Files.createTempDirectory("root-pwd");
    Path file = dir.resolve("root-password");
    try {
      PropertyManager.setProperty(AccountSetupService.ROOT_PASSWORD_RANDOM_PROPERTY, "true");
      PropertyManager.setProperty(AccountSetupService.ROOT_PASSWORD_OUTPUT_PROPERTY, file.toString());
      UserHandler userHandler = mock(UserHandler.class);
      OrganizationService orgService = mockOrganizationService(userHandler);
      when(userHandler.findUserByName("root")).thenReturn(null);
      AccountSetupService service = firstStart(new AtomicBoolean(false), orgService);
      doThrow(new IllegalStateException("store down")).when(settingService)
                                                      .remove(Context.GLOBAL,
                                                              Scope.GLOBAL,
                                                              AccountSetupService.ROOT_PASSWORD_CHANGE_NODE);

      assertFalse(service.bootstrapRootPassword());

      verify(settingService).remove(Context.GLOBAL, Scope.GLOBAL, AccountSetupService.ACCOUNT_SETUP_NODE);
      assertFalse(service.mustSkipAccountSetup());
      assertFalse(Files.exists(file));
    } finally {
      Files.deleteIfExists(file);
      Files.deleteIfExists(dir);
    }
  }

  @Test
  public void shouldRefuseAGeneratedPasswordFileInADirectoryWritableByOtherUsers() throws Exception {
    assumePosixFileSystem();
    Path dir = Files.createTempDirectory("root-pwd");
    Files.setPosixFilePermissions(dir, PosixFilePermissions.fromString("rwxrwxrwx"));
    Path file = dir.resolve("root-password");
    try {
      PropertyManager.setProperty(AccountSetupService.ROOT_PASSWORD_RANDOM_PROPERTY, "true");
      PropertyManager.setProperty(AccountSetupService.ROOT_PASSWORD_OUTPUT_PROPERTY, file.toString());
      UserHandler userHandler = mock(UserHandler.class);
      AccountSetupService service = firstStart(new AtomicBoolean(false), mockOrganizationService(userHandler));

      assertFalse(service.bootstrapRootPassword());

      assertFalse(Files.exists(file));
      verify(userHandler, never()).saveUser(any(User.class), any(Boolean.class));
    } finally {
      Files.deleteIfExists(file);
      Files.deleteIfExists(dir);
    }
  }

  @Test
  public void shouldKeepTheRequirementAndTheFileWhenTheStoredPasswordIsNotTheNewOne() throws Exception {
    Path dir = Files.createTempDirectory("root-pwd");
    Path file = dir.resolve("root-password");
    Files.writeString(file, "generated");
    try {
      PropertyManager.setProperty(AccountSetupService.ROOT_PASSWORD_OUTPUT_PROPERTY, file.toString());
      when(settingService.getOrThrow(any(Context.class), any(Scope.class), eq(AccountSetupService.ROOT_PASSWORD_CHANGE_NODE)))
          .thenReturn(new SettingValue("true"));
      UserHandler userHandler = mock(UserHandler.class);
      AccountSetupService service = new AccountSetupService(settingService, mockOrganizationService(userHandler));
      // The change was not committed: root still has the old password
      when(userHandler.authenticate("root", "new-password")).thenReturn(false);

      service.rootPasswordChanged("new-password");

      verify(settingService, never()).remove(any(Context.class), any(Scope.class), any(String.class));
      assertTrue(Files.exists(file));
    } finally {
      Files.deleteIfExists(file);
      Files.deleteIfExists(dir);
    }
  }

  @Test
  public void shouldRollBackWhenTheStoredPasswordIsNotTheOneJustSet() throws Exception {
    assumePosixFileSystem();
    Path dir = Files.createTempDirectory("root-pwd");
    Path file = dir.resolve("root-password");
    try {
      PropertyManager.setProperty(AccountSetupService.ROOT_PASSWORD_RANDOM_PROPERTY, "true");
      PropertyManager.setProperty(AccountSetupService.ROOT_PASSWORD_OUTPUT_PROPERTY, file.toString());
      UserHandler userHandler = mock(UserHandler.class);
      OrganizationService orgService = mockOrganizationService(userHandler);
      AccountSetupService service = firstStart(new AtomicBoolean(false), orgService);
      // The commit of the request failed and was only logged
      when(userHandler.authenticate(any(String.class), any(String.class))).thenReturn(false);

      assertFalse(service.bootstrapRootPassword());

      verify(settingService).remove(Context.GLOBAL, Scope.GLOBAL, AccountSetupService.ACCOUNT_SETUP_NODE);
      verify(settingService).remove(Context.GLOBAL, Scope.GLOBAL, AccountSetupService.ROOT_PASSWORD_CHANGE_NODE);
      assertFalse(service.mustSkipAccountSetup());
      assertFalse(Files.exists(file));
    } finally {
      Files.deleteIfExists(file);
      Files.deleteIfExists(dir);
    }
  }

  @Test
  public void shouldNotApplyTheConfiguredPasswordWhenTheSetupIsSkippedByConfiguration() throws Exception {
    PropertyManager.setProperty(AccountSetupService.ROOT_PASSWORD_PROPERTY, "Prop-pass1");
    UserHandler userHandler = mock(UserHandler.class);
    AccountSetupService service = firstStart(new AtomicBoolean(false), mockOrganizationService(userHandler));
    PropertyManager.setProperty(AccountSetupService.ACCOUNT_SETUP_SKIP_PROPERTY, "true");

    Logger logger = (Logger) LoggerFactory.getLogger(AccountSetup.class);
    ListAppender<ILoggingEvent> appender = new ListAppender<>();
    appender.start();
    logger.addAppender(appender);
    try {
      assertFalse(service.bootstrapRootPassword());
      assertFalse(service.bootstrapRootPassword());
    } finally {
      logger.detachAppender(appender);
    }

    verify(userHandler, never()).saveUser(any(User.class), any(Boolean.class));
    verifyNothingRecorded();
    // The operator is told once, instead of believing root has the password
    assertEquals(1, appender.list.stream().filter(e -> e.getFormattedMessage().contains("skips the account setup")).count());
  }

  @Test(timeout = 20000)
  public void shouldMakeARequestArrivingDuringTheBootstrapWaitForItsOutcome() throws Exception {
    PropertyManager.setProperty(AccountSetupService.ROOT_PASSWORD_PROPERTY, "Prop-pass1");
    UserHandler userHandler = mock(UserHandler.class);
    OrganizationService orgService = mockOrganizationService(userHandler);
    when(userHandler.findUserByName("root")).thenReturn(new UserImpl("root"));
    AtomicBoolean stored = new AtomicBoolean(false);
    AccountSetupService service = firstStart(stored, orgService);
    CountDownLatch inSave = new CountDownLatch(1);
    CountDownLatch release = new CountDownLatch(1);
    // The first request is held before the setup is recorded
    when(settingService.setIfAbsent(any(Context.class),
                                    any(Scope.class),
                                    eq(AccountSetupService.ACCOUNT_SETUP_NODE),
                                    any(SettingValue.class))).thenAnswer(i -> {
                                      inSave.countDown();
                                      release.await();
                                      return stored.compareAndSet(false, true);
                                    });
    ExecutorService pool = Executors.newFixedThreadPool(2);
    try {
      Future<Boolean> first = pool.submit(service::bootstrapRootPassword);
      assertTrue(inSave.await(10, TimeUnit.SECONDS));
      Future<Boolean> second = pool.submit(service::bootstrapRootPassword);

      // The second request has to wait for the first, not to leave at once
      assertThrows("the second request did not wait for the bootstrap",
                   TimeoutException.class,
                   () -> second.get(500, TimeUnit.MILLISECONDS));
      release.countDown();

      assertTrue(first.get(10, TimeUnit.SECONDS));
      assertFalse(second.get(10, TimeUnit.SECONDS));
      assertTrue(service.mustSkipAccountSetup());
    } finally {
      release.countDown();
      pool.shutdownNow();
    }
  }

  @Test
  public void shouldNotApplyTheConfiguredPasswordInDevelopingMode() throws Exception {
    PropertyManager.setProperty(AccountSetupService.ROOT_PASSWORD_PROPERTY, "Prop-pass1");
    UserHandler userHandler = mock(UserHandler.class);
    AccountSetupService service = firstStart(new AtomicBoolean(false), mockOrganizationService(userHandler));
    PropertyManager.setProperty(PropertyManager.DEVELOPING, "true");
    Logger logger = (Logger) LoggerFactory.getLogger(AccountSetup.class);
    ListAppender<ILoggingEvent> appender = new ListAppender<>();
    appender.start();
    logger.addAppender(appender);
    try {
      assertFalse(service.bootstrapRootPassword());
    } finally {
      logger.detachAppender(appender);
    }

    verify(userHandler, never()).saveUser(any(User.class), any(Boolean.class));
    verifyNothingRecorded();
    assertEquals(1, appender.list.stream().filter(e -> e.getFormattedMessage().contains("skips the account setup")).count());
  }

  @Test
  public void shouldCommitTheEnclosingRequestBetweenTheSaveAndTheRead() throws Exception {
    PropertyManager.setProperty(AccountSetupService.ROOT_PASSWORD_PROPERTY, "Prop-pass1");
    List<String> steps = new ArrayList<>();
    UserHandler userHandler = mock(UserHandler.class);
    OrganizationService orgService = mockOrganizationService(userHandler);
    doAnswer(i -> steps.add("save")).when(userHandler).saveUser(any(User.class), any(Boolean.class));
    when(userHandler.authenticate(any(String.class), any(String.class))).thenAnswer(i -> steps.add("read"));
    stubStore(new AtomicBoolean(false));
    AccountSetupService service = new AccountSetupService(settingService, orgService) {
      @Override
      protected void restartTransaction() {
        steps.add("commit");
      }
    };
    PropertyManager.setProperty(AccountSetupService.ACCOUNT_SETUP_SKIP_PROPERTY, "");
    PropertyManager.setProperty(PropertyManager.DEVELOPING, "");

    assertTrue(service.bootstrapRootPassword());

    // The password read after the commit is the stored one, not the one of
    // the open transaction
    assertEquals(List.of("save", "commit", "read"), steps);
  }

  @Test
  public void shouldCommitTheEnclosingRequestBeforeCheckingTheNewPasswordOfRoot() throws Exception {
    List<String> steps = new ArrayList<>();
    when(settingService.getOrThrow(any(Context.class), any(Scope.class), eq(AccountSetupService.ROOT_PASSWORD_CHANGE_NODE)))
        .thenReturn(new SettingValue("true"));
    UserHandler userHandler = mock(UserHandler.class);
    OrganizationService orgService = mockOrganizationService(userHandler);
    when(userHandler.authenticate(any(String.class), any(String.class))).thenAnswer(i -> steps.add("read"));
    AccountSetupService service = new AccountSetupService(settingService, orgService) {
      @Override
      protected void restartTransaction() {
        steps.add("commit");
      }
    };

    service.rootPasswordChanged("new-password");

    assertEquals(List.of("commit", "read"), steps);
  }

  // Random mode refuses a file system that can not restrict its file to its owner
  private static void assumePosixFileSystem() {
    Assume.assumeTrue(FileSystems.getDefault().supportedFileAttributeViews().contains("posix"));
  }
}
