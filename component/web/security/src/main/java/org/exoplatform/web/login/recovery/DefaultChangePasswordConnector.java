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
package org.exoplatform.web.login.recovery;

import org.exoplatform.account.setup.web.AccountSetupService;
import org.exoplatform.container.PortalContainer;
import org.exoplatform.container.xml.InitParams;
import org.exoplatform.services.log.ExoLogger;
import org.exoplatform.services.log.Log;
import org.exoplatform.services.organization.OrganizationService;
import org.exoplatform.services.organization.User;
import org.exoplatform.services.organization.UserStatus;
import org.exoplatform.web.security.security.CookieTokenService;

public class DefaultChangePasswordConnector extends ChangePasswordConnector {
  
  private OrganizationService organizationService;

  private CookieTokenService  cookieTokenService;

  public final static String LOG_SERVICE_NAME = "changePassword";
  
  protected static Log log = ExoLogger.getLogger(DefaultChangePasswordConnector.class);
  
  public DefaultChangePasswordConnector(InitParams initParams,
                                        OrganizationService organizationService,
                                        CookieTokenService cookieTokenService) {
    this.organizationService=organizationService;
    this.cookieTokenService = cookieTokenService;

  }
  
  /**
   * @return the allowChangeExternalPassword
   */
  @Override
  public boolean isAllowChangeExternalPassword() {
    return false;
  }
  
  @Override
  public void changePassword(final String username, final String password) throws Exception {
    User user = organizationService.getUserHandler().findUserByName(username, UserStatus.ANY);
    
    if (user.isInternalStore()) {
      changeInternalPassword(user, password);
    } else {
      throw new Exception("Change password in external store in not allowed");
    }
  }
  
  /**
   * Saves the new password, then deletes the user's remember-me tokens and
   * onboarding links. A throw means nothing was stored: once the password is
   * saved, a deletion that fails is logged and does not fail the change, nor
   * stop the other deletion.
   */
  private void changeInternalPassword(User user, String password) throws Exception {
    long startTime = System.currentTimeMillis();
    boolean isRoot = AccountSetupService.ROOT_USER_NAME.equals(user.getUserName());
    AccountSetupService accountSetupService = isRoot ? getAccountSetupService() : null;
    if (accountSetupService != null && accountSetupService.isRootPasswordChangeRequired()
        && accountSetupService.isRootPassword(password)) {
      // The generated password typed again would end the requirement
      throw new IllegalArgumentException("The new password must differ from the current one");
    }
    user.setPassword(password);
    organizationService.getUserHandler().saveUser(user, true);
    deleteTokens(user.getUserName(), "");
    // a pending onboarding link would set the password again
    deleteTokens(user.getUserName(), CookieTokenService.ONBOARD_TOKEN);
    if (isRoot) {
      // The password is changed whichever the way (recovery, REST, account
      // service): a failure here must not report it as failed
      try {
        // Links sent to root by the forced change would reset it again
        cookieTokenService.deleteTokensByUsernameAndType(user.getUserName(), CookieTokenService.FORGOT_PASSWORD_TOKEN);
      } catch (Exception e) {
        log.warn("Can not delete the reset links of root", e);
      }
      try {
        if (accountSetupService != null) {
          accountSetupService.rootPasswordChanged(password);
        }
      } catch (Exception e) {
        log.warn("Can not clear the root password change requirement", e);
      }
    }
    long totalTime = System.currentTimeMillis() - startTime;

    log.info("service={} operation={} parameters=\"user:{}\" status=ok duration_ms={}",
             LOG_SERVICE_NAME, "changeInternalPassword", user.getUserName(), totalTime);
  }

  private void deleteTokens(String username, String tokenType) {
    try {
      cookieTokenService.deleteTokensByUsernameAndType(username, tokenType);
    } catch (Exception e) {
      log.warn("The tokens of type '{}' of user {} could not be deleted after its password change", tokenType, username, e);
    }
  }

  protected AccountSetupService getAccountSetupService() {
    PortalContainer container = PortalContainer.getInstance();
    return container == null ? null : container.getComponentInstanceOfType(AccountSetupService.class);
  }
}
