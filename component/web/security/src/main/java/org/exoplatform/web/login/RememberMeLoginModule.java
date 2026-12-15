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
package org.exoplatform.web.login;

import javax.security.auth.login.LoginException;
import jakarta.servlet.http.HttpServletRequest;

import org.exoplatform.container.component.ComponentRequestLifecycle;
import org.exoplatform.container.component.RequestLifeCycle;
import org.exoplatform.services.cache.CacheService;
import org.exoplatform.services.log.ExoLogger;
import org.exoplatform.services.log.Log;
import org.exoplatform.services.organization.OrganizationService;
import org.exoplatform.services.organization.User;
import org.exoplatform.services.organization.UserStatus;
import org.exoplatform.services.security.Authenticator;
import org.exoplatform.services.security.UsernameCredential;
import org.exoplatform.services.security.j2ee.TomcatLoginModule;
import org.exoplatform.web.UserSessionGuard;
import org.exoplatform.web.security.security.CookieTokenService;
import org.gatein.sso.agent.tomcat.ServletAccess;

import io.meeds.portal.security.util.SignInTimeUtils;

/**
 * Supplies the identity of the user a valid remember-me token belongs to. The
 * sign-in counts from the time the token was issued: a token issued before a
 * revocation of its user's sessions (SessionRevocationService) supplies no
 * identity, as an invalid one, and a token issued after it supplies the
 * identity and records its issue time on the request, which the guard of the
 * sessions ({@link UserSessionGuard}) reads. A token found no more counts as
 * issued the oldest. An issue time, an account or a revocation that cannot be
 * read supplies no identity either.
 */
public class RememberMeLoginModule extends TomcatLoginModule {

  private static final Log log = ExoLogger.getLogger(RememberMeLoginModule.class);

  @Override
  public boolean login() throws LoginException {
    try {
      HttpServletRequest servletRequest = ServletAccess.getRequest();
      if (servletRequest == null) {
        LOG.warn("HttpServletRequest is null. RemembermeLoginModule will be ignored.");
        return false;
      }
      String token = LoginUtils.getRememberMeTokenCookie(servletRequest);

      if (token != null) {
        CookieTokenService tokenservice = getContainer().getComponentInstanceOfType(CookieTokenService.class);
        String username = tokenservice.validateToken(token, false);
        if (username != null) {
          supplyIdentity(servletRequest, tokenservice, token, username);

        } else {
          log.debug("Rememberme cookie is not valid. RemembermeLoginModule will be ignored.");

        }

      } else {
        log.debug("No username has been committed. RemembermeLoginModule will be ignored.");
      }

      return true;
    } catch (final Exception e) {
      throw new LoginException(e.getMessage());
    }
  }

  @Override
  public boolean commit() throws LoginException {
    if (identity != null) {
      super.commit();
    }
    return true;
  }

  /**
   * Supplies the identity of the token's user to the login chain, and records
   * the issue time of the token on the request, unless the token was issued
   * before a revocation of its user's sessions or its issue time, its user's
   * account or the revocation cannot be read: the chain then gets no identity.
   */
  private void supplyIdentity(HttpServletRequest servletRequest,
                              CookieTokenService tokenservice,
                              String token,
                              String username) throws Exception {
    Authenticator authenticator = getContainer().getComponentInstanceOfType(Authenticator.class);
    if (authenticator == null) {
      throw new LoginException("No Authenticator component found, check your configuration");
    }
    String storedUsername;
    long signInTime;
    try {
      Long issueTime = tokenservice.getIssueTime(token);
      signInTime = issueTime == null ? 0 : issueTime;
      storedUsername = getStoredUsername(username);
      CacheService cacheService = getContainer().getComponentInstanceOfType(CacheService.class);
      if (UserSessionGuard.isSignInRevoked(storedUsername, signInTime, cacheService)) {
        log.debug("Rememberme token issued before a revocation of its user's sessions. RemembermeLoginModule will be ignored.");
        return;
      }
    } catch (Exception e) {
      log.warn("Cannot read the issue time, the account or the revocation of a rememberme token."
               + " RemembermeLoginModule will be ignored.", e);
      return;
    }
    identity = authenticator.createIdentity(username);
    sharedState.put("javax.security.auth.login.name", username);
    sharedState.put("exo.security.identity", identity);
    subject.getPublicCredentials().add(new UsernameCredential(username));
    SignInTimeUtils.recordSignIn(servletRequest, storedUsername, signInTime);
  }

  /**
   * @return the login as the account stores it: the token holds the login as
   *         it was typed when the token was issued. The token's own login when
   *         no account is found.
   * @throws Exception when the account cannot be read
   */
  private String getStoredUsername(String username) throws Exception {
    OrganizationService organizationService = getContainer().getComponentInstanceOfType(OrganizationService.class);
    boolean begun = organizationService instanceof ComponentRequestLifecycle;
    if (begun) {
      RequestLifeCycle.begin((ComponentRequestLifecycle) organizationService);
    }
    try {
      User user = organizationService.getUserHandler().findUserByName(username, UserStatus.ANY);
      return user == null ? username : user.getUserName();
    } finally {
      if (begun) {
        RequestLifeCycle.end();
      }
    }
  }
}
