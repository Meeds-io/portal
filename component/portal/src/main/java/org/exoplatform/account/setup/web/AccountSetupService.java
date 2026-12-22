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

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.channels.SeekableByteChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.FileSystems;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardOpenOption;
import java.nio.file.attribute.FileAttribute;
import java.nio.file.attribute.PosixFilePermission;
import java.nio.file.attribute.PosixFilePermissions;
import java.security.SecureRandom;
import java.util.EnumSet;
import java.util.Set;

import org.exoplatform.account.setup.constant.SetupState;
import org.exoplatform.account.setup.exception.AccountSetupFailedException;
import org.exoplatform.commons.api.settings.SettingService;
import org.exoplatform.commons.api.settings.SettingValue;
import org.exoplatform.commons.api.settings.data.Context;
import org.exoplatform.commons.api.settings.data.Scope;
import org.exoplatform.commons.utils.PropertyManager;
import org.exoplatform.container.component.ComponentRequestLifecycle;
import org.exoplatform.container.component.RequestLifeCycle;
import org.exoplatform.services.log.ExoLogger;
import org.exoplatform.services.log.Log;
import org.exoplatform.services.organization.Group;
import org.exoplatform.services.organization.MembershipType;
import org.exoplatform.services.organization.MembershipTypeHandler;
import org.exoplatform.services.organization.OrganizationService;
import org.exoplatform.services.organization.User;
import org.exoplatform.services.organization.UserHandler;

public class AccountSetupService {

  private static final Log    LOG                             = ExoLogger.getLogger(AccountSetup.class);

  public final static String  ACCOUNT_SETUP_NODE              = "accountSetup";

  public final static String  ACCOUNT_SETUP_SKIP_PROPERTY     = "accountsetup.skip";

  /**
   * Password given to the root account at the first start, so that the
   * platform is usable without the setup screen. Prefer the _FILE variant:
   * a value passed as a property can show in process listings.
   */
  public static final String  ROOT_PASSWORD_PROPERTY           = "accountsetup.root.password";

  /**
   * Path of a file whose content is the root password (e.g. a mounted
   * secret).
   */
  public static final String  ROOT_PASSWORD_FILE_PROPERTY      = "accountsetup.root.password.file";

  /**
   * When true and no root password is configured, a random one is generated
   * at the first start and written to the file named by
   * {@link #ROOT_PASSWORD_OUTPUT_PROPERTY}. It is never logged.
   */
  public static final String  ROOT_PASSWORD_RANDOM_PROPERTY    = "accountsetup.root.password.random";

  /**
   * File receiving the generated password (created with owner-only access,
   * must not exist). Defaults to the well-known location
   * {@code <exo.data.dir>/bootstrap/root-password} ({@code gatein.data.dir}
   * when {@code exo.data.dir} is not set).
   */
  public static final String  ROOT_PASSWORD_OUTPUT_PROPERTY    = "accountsetup.root.password.output";

  public static final String  DATA_DIR_PROPERTY                = "exo.data.dir";

  public static final String  LEGACY_DATA_DIR_PROPERTY         = "gatein.data.dir";

  public static final String  ROOT_PASSWORD_DEFAULT_PATH       = "bootstrap/root-password";

  /** Set while the root password is a generated one that must be replaced. */
  public static final String  ROOT_PASSWORD_CHANGE_NODE        = "accountSetup.rootPasswordChangeRequired";

  public static final String  ROOT_USER_NAME                   = "root";

  private static final int    ROOT_PASSWORD_FILE_MAX_BYTES     = 1024;

  private static final int    RANDOM_PASSWORD_LENGTH           = 24;

  private static final String RANDOM_PASSWORD_ALPHABET         =
                                                       "ABCDEFGHJKLMNPQRSTUVWXYZabcdefghijkmnopqrstuvwxyz23456789-_";

  private static final SecureRandom SECURE_RANDOM              = new SecureRandom();

  private static final String ADMIN_FIRST_NAME                = ROOT_USER_NAME;

  private final static String PLATFORM_USERS_GROUP            = "/platform/administrators";

  private final static String PLATFORM_WEB_CONTRIBUTORS_GROUP = "/platform/web-contributors";

  private final static String PLATFORM_DEVELOPERS_GROUP       = "/developers";

  private final static String PLATFORM_PLATFORM_USERS_GROUP   = "/platform/users";

  private final static String MEMBERSHIP_TYPE_MANAGER         = "*";

  private SettingService      settingService;

  private OrganizationService organizationService;

  private volatile Boolean    skipSetup                       = null;

  private volatile boolean    bootstrapAttempted              = false;

  // Kept through a store failure: a failed read must not lift the requirement
  private volatile Boolean    rootPasswordChangeRequired      = null;

  public AccountSetupService(SettingService settingService, OrganizationService organizationService) {
    this.settingService = settingService;
    this.organizationService = organizationService;
  }

  /**
   * Records that the setup is done, for every node of the cluster. This node
   * remembers it only once the store holds it.
   *
   * @param skipSetup true to record the setup as done, false to forget this
   *          node's remembered answer
   * @throws AccountSetupFailedException when the done state could not be
   *           stored: the platform is then still not set up
   */
  public void setSkipSetup(boolean skipSetup) {
    if (skipSetup) {
      recordSetupDone();
    } else {
      this.skipSetup = false;
    }
  }

  public boolean mustSkipAccountSetup() {
    if (Boolean.TRUE.equals(skipSetup)) {
      return true;
    }
    // An uncertain answer counts as "done": no setup screen is offered
    return readSetupState(false) != SetupState.NOT_DONE;
  }

  /**
   * @return true when a read of the stored state, never of a cache,
   *         positively says that the setup is not done
   */
  public boolean isAccountSetupAllowed() {
    return getStoredSetupState() == SetupState.NOT_DONE;
  }

  /**
   * @return the setup state: NOT_DONE and UNKNOWN only from a read of the
   *         store, never of a cache; DONE also from {@code accountsetup.skip},
   *         developing mode, or this node's remembered flag, set by an earlier
   *         read that said the setup was done or by
   *         {@link #setSkipSetup(boolean)}
   */
  public SetupState getStoredSetupState() {
    return readSetupState(true);
  }

  /**
   * Creates the first administrator only when the stored state says that the
   * setup is not done. The setup is recorded as done in the store before any
   * account is touched, and that record is the guard: the store keeps it for
   * every node of the cluster, and a submission whose record is refused, as the
   * setup is already recorded, is refused with nothing changed. The store
   * refuses it with the unique key of the settings, which protects the record
   * once the global scope has a row in the database
   * ({@link SettingService#setIfAbsent}). A submission that finds the setup
   * done, or its state unknown, is refused the same way, and one whose done
   * state could not be stored fails before any account is touched. Once the done state is stored, a failure of a step is
   * reported, and the setup is not offered again: an administrator completes
   * the accounts.
   *
   * @return true when the setup ran, false when the request was refused and
   *         nothing has been changed
   * @throws AccountSetupFailedException when the done state could not be
   *           stored (nothing has been changed), or when a step failed once it
   *           was stored
   */
  public boolean createAccount(String userNameAccount,
                               String firstNameAccount,
                               String lastNameAccount,
                               String emailAccount,
                               String userPasswordAccount,
                               String adminPassword) {
    if (!isAccountSetupAllowed()) {
      LOG.warn("Account setup refused: the platform is already set up or its state is unknown");
      return false;
    }
    if (!recordSetupDone()) {
      LOG.warn("Account setup refused: another setup is already recorded");
      return false;
    }
    MembershipTypeHandler membershipTypeHandler = organizationService.getMembershipTypeHandler();
    UserHandler userHandler = organizationService.getUserHandler();

    boolean failed = false;
    RequestLifeCycle.begin((ComponentRequestLifecycle) organizationService);
    try {
      // Set password for admin user
      try {
        User adminUser = userHandler.findUserByName(ADMIN_FIRST_NAME);
        adminUser.setPassword(adminPassword);
        organizationService.getUserHandler().saveUser(adminUser, false);
      } catch (Exception e) {
        LOG.error("Can not set password to the created user", e);
        failed = true;
      }

      // Create user account
      User user = userHandler.createUserInstance(userNameAccount);
      user.setPassword(userPasswordAccount);
      user.setFirstName(firstNameAccount);
      user.setLastName(lastNameAccount);
      user.setEmail(emailAccount);

      try {
        userHandler.createUser(user, true);
      } catch (Exception e) {
        LOG.error("Can not create User", e);
        failed = true;
      }

      MembershipType membershipType;
      // Assign the membership "*:/platform/users" to the created user
      try {
        Group group = organizationService.getGroupHandler().findGroupById(PLATFORM_PLATFORM_USERS_GROUP);
        membershipType = membershipTypeHandler.findMembershipType(MEMBERSHIP_TYPE_MANAGER);
        organizationService.getMembershipHandler().linkMembership(user, group, membershipType, true);
      } catch (Exception e) {
        LOG.error("Can not assign *:/platform/users membership to the created user", e);
        failed = true;
      }

      // Assign the membership "*:/platform/administrators" to the created user
      try {
        Group group = organizationService.getGroupHandler().findGroupById(PLATFORM_USERS_GROUP);
        if (group != null) {
          membershipType = membershipTypeHandler.findMembershipType(MEMBERSHIP_TYPE_MANAGER);
          organizationService.getMembershipHandler().linkMembership(user, group, membershipType, true);
        }
      } catch (Exception e) {
        LOG.error("Can not assign *:/platform/administrators membership to the created user", e);
        failed = true;
      }

      // Assign the membership "*:/platform/web-contributors" to the created
      // user
      try {
        Group group = organizationService.getGroupHandler().findGroupById(PLATFORM_WEB_CONTRIBUTORS_GROUP);
        if (group != null) {
          membershipType = membershipTypeHandler.findMembershipType(MEMBERSHIP_TYPE_MANAGER);
          organizationService.getMembershipHandler().linkMembership(user, group, membershipType, true);
        }
      } catch (Exception e) {
        LOG.error("Can not assign *:/platform/web-contributors membership to the created user", e);
        failed = true;
      }

      if (failed) {
        LOG.error("The account setup failed after it was recorded as done: the platform is not offered a new setup,"
            + " an administrator has to complete its accounts");
        throw new AccountSetupFailedException("The account setup failed after it was recorded as done");
      }
      return true;
    } finally {
      RequestLifeCycle.end();
    }
  }

  /**
   * First start without the setup screen: when a root password is configured
   * (or a random one asked) and the stored state says that the setup was never
   * done, records the setup as done, which is the guard shared by every node,
   * then sets the password of the root account. Nothing is done on later
   * starts, as the setup is then recorded, so the password of an existing
   * instance is never overwritten, except for an instance that always ran with
   * accountsetup.skip=true or in developing mode, whose setup is never stored. When the root account can not be updated,
   * the record is removed, so that the setup screen stays available. Known
   * limit: the record is visible to the other nodes before the password is
   * applied, and a node that read it keeps its answer "done" even if this
   * rollback removes it; the platform is then set up with the previous
   * password of root until that node restarts. The generated file exists on
   * the node that bootstrapped only: remove it there if the password is
   * changed from another node. A process that dies between the record and the
   * save of the password leaves the setup recorded and root unchanged.
   *
   * @return true when the setup was done by this call
   */
  public boolean bootstrapRootPassword() {
    // Cheap exits first: this is called for every request
    if (bootstrapAttempted || Boolean.TRUE.equals(skipSetup) || !isRootPasswordBootstrapConfigured()) {
      return false;
    }
    return attemptBootstrap();
  }

  private synchronized boolean attemptBootstrap() {
    if (bootstrapAttempted) {
      return false;
    }
    if (isSkippedByConfiguration()) {
      bootstrapAttempted = true;
      LOG.warn("The root password is configured for the bootstrap but {} or the developing mode skips the account setup:"
          + " nothing is applied, root keeps its current password", ACCOUNT_SETUP_SKIP_PROPERTY);
      return false;
    }
    if (mustSkipAccountSetup() || !isAccountSetupAllowed()) {
      return false;
    }
    try {
      return bootstrap();
    } finally {
      // One attempt per start, ended here and not started: a request that
      // arrives before the setup is recorded waits on the monitor, instead of
      // being shown the setup screen. A failure is logged once, and the setup
      // screen stays available, instead of every request retrying
      bootstrapAttempted = true;
    }
  }

  private static boolean isSkippedByConfiguration() {
    return "true".equals(PropertyManager.getProperty(ACCOUNT_SETUP_SKIP_PROPERTY)) || PropertyManager.isDevelopping();
  }

  private boolean bootstrap() {
    String password;
    try {
      password = readRootPassword();
    } catch (IOException | IllegalArgumentException e) {
      // Do not echo the value, only the reason; the setup screen stays
      // available
      LOG.error("Can not read the root password to bootstrap the platform: {}: {}", e.getClass().getSimpleName(),
          e.getMessage());
      return false;
    }
    Path generatedFile = null;
    if (password == null) {
      if (!Boolean.parseBoolean(PropertyManager.getProperty(ROOT_PASSWORD_RANDOM_PROPERTY))) {
        return false;
      }
      try {
        password = generatePassword();
        generatedFile = writeGeneratedPassword(password);
      } catch (IOException | RuntimeException e) {
        LOG.error("Can not store the generated root password, the account setup screen stays available: {}", e.getMessage());
        return false;
      }
    }
    boolean recorded = false;
    boolean applied = false;
    try {
      if (!recordSetupDone()) {
        // Another node did the setup meanwhile: never replace its password
        return false;
      }
      recorded = true;
      if (generatedFile != null) {
        // A generated password is only meant for the first login
        settingService.set(Context.GLOBAL, Scope.GLOBAL, ROOT_PASSWORD_CHANGE_NODE, SettingValue.create("true"));
        rootPasswordChangeRequired = true;
      }
      RequestLifeCycle.begin((ComponentRequestLifecycle) organizationService);
      try {
        UserHandler userHandler = organizationService.getUserHandler();
        User rootUser = userHandler.findUserByName(ADMIN_FIRST_NAME);
        if (rootUser == null) {
          throw new IllegalStateException("user " + ADMIN_FIRST_NAME + " not found");
        }
        rootUser.setPassword(password);
        userHandler.saveUser(rootUser, false);
      } finally {
        RequestLifeCycle.end();
      }
      // The request lifecycle enclosing this call commits after it returns, and
      // a failed commit is only logged: end it now, then prove that the
      // stored password is the new one
      restartTransaction();
      if (!isRootPassword(password)) {
        throw new IllegalStateException("the password of " + ADMIN_FIRST_NAME + " was not stored");
      }
      applied = true;
      if (generatedFile == null) {
        LOG.info("First start: password of user {} set from the configuration, account setup skipped", ADMIN_FIRST_NAME);
      } else {
        LOG.info("First start: random password of user {} written to {}, account setup skipped", ADMIN_FIRST_NAME, generatedFile);
      }
      return true;
    } catch (Exception e) {
      LOG.error("Can not bootstrap the root password, the account setup screen stays available: {}", e.getMessage());
      LOG.debug("Root password bootstrap failure", e);
      return false;
    } finally {
      if (!applied) {
        rollbackBootstrap(recorded, generatedFile);
      }
    }
  }

  /**
   * @return true when the first start can set the root password without the
   *         setup screen, see {@link #bootstrapRootPassword()}
   */
  public boolean isRootPasswordBootstrapConfigured() {
    return isNotBlank(PropertyManager.getProperty(ROOT_PASSWORD_FILE_PROPERTY))
        || isNotBlank(PropertyManager.getProperty(ROOT_PASSWORD_PROPERTY))
        || Boolean.parseBoolean(PropertyManager.getProperty(ROOT_PASSWORD_RANDOM_PROPERTY));
  }

  /**
   * @return true while the root password is a generated one that its owner
   *         must replace, see {@link #ROOT_PASSWORD_RANDOM_PROPERTY}
   */
  public boolean isRootPasswordChangeRequired() {
    try {
      SettingValue<?> value = settingService.getOrThrow(Context.GLOBAL, Scope.GLOBAL, ROOT_PASSWORD_CHANGE_NODE);
      boolean required = value != null && "true".equals(String.valueOf(value.getValue()));
      rootPasswordChangeRequired = required;
      return required;
    } catch (Exception e) {
      LOG.warn("Can not read whether the root password must be changed, the last value known is kept: {}", e.getMessage());
      return Boolean.TRUE.equals(rootPasswordChangeRequired);
    }
  }

  /**
   * Ends the request lifecycles enclosing the caller, which commits what was
   * written so far, and opens them again.
   */
  protected void restartTransaction() {
    RequestLifeCycle.restartTransaction();
  }

  /**
   * @param password a password to check
   * @return true when it is the stored password of root, read after the
   *         transaction of the request that wrote it has ended
   * @throws Exception when root can not be read
   */
  public boolean isRootPassword(String password) throws Exception {
    RequestLifeCycle.begin((ComponentRequestLifecycle) organizationService);
    try {
      return organizationService.getUserHandler().authenticate(ADMIN_FIRST_NAME, password);
    } finally {
      RequestLifeCycle.end();
    }
  }

  /**
   * To call once the root password has been changed by its owner: the
   * requirement ends, and the generated file is removed, only when the stored
   * password is the new one. Otherwise the requirement stays.
   *
   * @param newPassword the password root has been given
   */
  public void rootPasswordChanged(String newPassword) {
    if (!isRootPasswordChangeRequired()) {
      return;
    }
    try {
      restartTransaction();
      if (!isRootPassword(newPassword)) {
        LOG.warn("The password of {} is not the one just set: the change requirement stays", ADMIN_FIRST_NAME);
        return;
      }
    } catch (Exception e) {
      LOG.warn("Can not check the new password of {}, the change requirement stays: {}", ADMIN_FIRST_NAME, e.getMessage());
      return;
    }
    settingService.remove(Context.GLOBAL, Scope.GLOBAL, ROOT_PASSWORD_CHANGE_NODE);
    rootPasswordChangeRequired = false;
    try {
      Files.deleteIfExists(getGeneratedPasswordFile());
    } catch (IOException | RuntimeException e) {
      LOG.warn("Can not remove the file of the generated root password: {}", e.getMessage());
    }
  }

  /**
   * The password was not saved: forget the done state this call recorded and
   * remove the file holding a password that was never applied.
   */
  private void rollbackBootstrap(boolean recorded, Path generatedFile) {
    if (recorded) {
      // The record first: it is what hides the setup screen. Each removal is
      // independent, so that a failing one does not keep the other from running
      try {
        settingService.remove(Context.GLOBAL, Scope.GLOBAL, ACCOUNT_SETUP_NODE);
        skipSetup = false;
      } catch (Exception e) {
        LOG.error("Can not forget the account setup recorded by the failed root password bootstrap, the setup stays"
            + " recorded as done and root keeps its previous password: {}", e.getMessage());
      }
      try {
        settingService.remove(Context.GLOBAL, Scope.GLOBAL, ROOT_PASSWORD_CHANGE_NODE);
        rootPasswordChangeRequired = false;
      } catch (Exception e) {
        LOG.error("Can not forget the root password change requirement of the failed bootstrap: {}", e.getMessage());
      }
    }
    if (generatedFile != null) {
      try {
        Files.deleteIfExists(generatedFile);
      } catch (IOException e) {
        LOG.warn("Can not remove {}, it holds a password that was not applied: {}", generatedFile, e.getMessage());
      }
    }
  }

  private static boolean isNotBlank(String value) {
    return value != null && !value.isBlank();
  }

  private String readRootPassword() throws IOException {
    String filePath = PropertyManager.getProperty(ROOT_PASSWORD_FILE_PROPERTY);
    String password;
    if (isNotBlank(filePath)) {
      Path file = Paths.get(filePath.trim());
      if (Files.size(file) > ROOT_PASSWORD_FILE_MAX_BYTES) {
        throw new IllegalArgumentException("password file is larger than " + ROOT_PASSWORD_FILE_MAX_BYTES + " bytes");
      }
      password = stripTrailingLineBreaks(new String(Files.readAllBytes(file), StandardCharsets.UTF_8));
    } else {
      password = PropertyManager.getProperty(ROOT_PASSWORD_PROPERTY);
    }
    if (password == null || password.isBlank()) {
      if (isNotBlank(filePath)) {
        // The operator chose a file: neither a silent skip nor a random password
        throw new IllegalArgumentException("password file is empty");
      }
      return null;
    }
    return password;
  }

  private static String stripTrailingLineBreaks(String value) {
    int end = value.length();
    while (end > 0 && (value.charAt(end - 1) == '\n' || value.charAt(end - 1) == '\r')) {
      end--;
    }
    return value.substring(0, end);
  }

  private String generatePassword() {
    StringBuilder password = new StringBuilder(RANDOM_PASSWORD_LENGTH);
    for (int i = 0; i < RANDOM_PASSWORD_LENGTH; i++) {
      password.append(RANDOM_PASSWORD_ALPHABET.charAt(SECURE_RANDOM.nextInt(RANDOM_PASSWORD_ALPHABET.length())));
    }
    return password.toString();
  }

  private Path getGeneratedPasswordFile() {
    String output = PropertyManager.getProperty(ROOT_PASSWORD_OUTPUT_PROPERTY);
    if (isNotBlank(output)) {
      return Paths.get(output.trim());
    }
    String dataDir = PropertyManager.getProperty(DATA_DIR_PROPERTY);
    if (!isNotBlank(dataDir)) {
      dataDir = PropertyManager.getProperty(LEGACY_DATA_DIR_PROPERTY);
    }
    if (!isNotBlank(dataDir)) {
      throw new IllegalStateException("none of " + ROOT_PASSWORD_OUTPUT_PROPERTY + ", " + DATA_DIR_PROPERTY + " and "
          + LEGACY_DATA_DIR_PROPERTY + " is set");
    }
    return Paths.get(dataDir.trim(), ROOT_PASSWORD_DEFAULT_PATH);
  }

  private Path writeGeneratedPassword(String password) throws IOException {
    if (!FileSystems.getDefault().supportedFileAttributeViews().contains("posix")) {
      throw new IOException("a random root password needs a POSIX file system to restrict its file to its owner, use "
          + ROOT_PASSWORD_FILE_PROPERTY + " instead");
    }
    Path file = getGeneratedPasswordFile();
    Path parent = file.toAbsolutePath().getParent();
    if (!Files.isDirectory(parent)) {
      Files.createDirectories(parent, PosixFilePermissions.asFileAttribute(PosixFilePermissions.fromString("rwx------")));
    }
    Set<PosixFilePermission> parentPermissions = Files.getPosixFilePermissions(parent);
    if (parentPermissions.contains(PosixFilePermission.GROUP_WRITE)
        || parentPermissions.contains(PosixFilePermission.OTHERS_WRITE)) {
      // Another user could replace the file after its creation
      throw new IOException("the directory " + parent + " is writable by other users, the password file would not be safe");
    }
    // One atomic call: creates the file for its owner only, never overwrites
    // an existing file or follows a link, and writes through the same channel
    Set<StandardOpenOption> options = EnumSet.of(StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE);
    Set<PosixFilePermission> ownerReadWrite = PosixFilePermissions.fromString("rw-------");
    FileAttribute<Set<PosixFilePermission>> ownerOnly = PosixFilePermissions.asFileAttribute(ownerReadWrite);
    try (SeekableByteChannel channel = Files.newByteChannel(file, options, ownerOnly)) {
      channel.write(ByteBuffer.wrap((password + "\n").getBytes(StandardCharsets.UTF_8)));
    } catch (FileAlreadyExistsException e) {
      throw new IOException("the file " + file + " already exists, remove it to generate a new password", e);
    } catch (IOException | RuntimeException e) {
      // An empty file left behind would refuse every later attempt
      Files.deleteIfExists(file);
      throw e;
    }
    return file;
  }

  /**
   * Records that the setup is done in the store, which keeps it for every node
   * of the cluster. This node remembers it only once the store holds it,
   * whether this call or another one stored it.
   *
   * @return true when this call stored the done state, false when the store
   *         held it already
   * @throws AccountSetupFailedException when the store could not be written,
   *           and holds no done state
   */
  private boolean recordSetupDone() {
    boolean stored;
    try {
      stored = settingService.setIfAbsent(Context.GLOBAL, Scope.GLOBAL, ACCOUNT_SETUP_NODE, SettingValue.create("true"));
    } catch (Exception e) {
      LOG.error("The account setup state could not be recorded: the platform is still not set up", e);
      throw new AccountSetupFailedException("The account setup state could not be recorded", e);
    }
    skipSetup = true;
    return stored;
  }

  /**
   * @param fromStore true to read the stored state, false to allow a cached
   *          read
   * @return DONE when the setup is done or skipped, NOT_DONE when it
   *         positively is not, UNKNOWN when this can't be told (the read
   *         failed)
   */
  private SetupState readSetupState(boolean fromStore) {
    String propertySetupSkip = PropertyManager.getProperty(ACCOUNT_SETUP_SKIP_PROPERTY);
    if (propertySetupSkip == null) {
      LOG.debug("Property accountsetup.skip not found in configuration.properties");
      propertySetupSkip = "false";
    }
    if (propertySetupSkip.equals("true") || PropertyManager.isDevelopping() || Boolean.TRUE.equals(skipSetup)) {
      return SetupState.DONE;
    }
    try {
      SettingValue<?> node = fromStore ? settingService.getFromStore(Context.GLOBAL, Scope.GLOBAL, ACCOUNT_SETUP_NODE)
                                       : settingService.getOrThrow(Context.GLOBAL, Scope.GLOBAL, ACCOUNT_SETUP_NODE);
      if (node == null) {
        return SetupState.NOT_DONE;
      }
      // Every read that says "set up", cached or stored, is remembered
      skipSetup = true;
      return SetupState.DONE;
    } catch (Exception e) {
      LOG.warn("Can not read the account setup state: {}", e.getMessage());
      LOG.debug("Account setup state read failure", e);
      return SetupState.UNKNOWN;
    }
  }
}
