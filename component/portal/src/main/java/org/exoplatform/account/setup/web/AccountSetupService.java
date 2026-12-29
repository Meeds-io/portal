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

  private final static String ADMIN_FIRST_NAME                = "root";

  private final static String PLATFORM_USERS_GROUP            = "/platform/administrators";

  private final static String PLATFORM_WEB_CONTRIBUTORS_GROUP = "/platform/web-contributors";

  private final static String PLATFORM_DEVELOPERS_GROUP       = "/developers";

  private final static String PLATFORM_PLATFORM_USERS_GROUP   = "/platform/users";

  private final static String MEMBERSHIP_TYPE_MANAGER         = "*";

  private SettingService      settingService;

  private OrganizationService organizationService;

  private volatile Boolean    skipSetup                       = null;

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
