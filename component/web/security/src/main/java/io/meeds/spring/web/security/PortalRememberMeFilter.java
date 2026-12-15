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
package io.meeds.spring.web.security;

import java.io.IOException;

import org.springframework.security.authentication.AnonymousAuthenticationToken;
import org.springframework.security.authentication.AuthenticationProvider;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.authentication.preauth.PreAuthenticatedAuthenticationToken;
import org.springframework.security.web.context.DelegatingSecurityContextRepository;
import org.springframework.security.web.context.HttpSessionSecurityContextRepository;
import org.springframework.security.web.context.RequestAttributeSecurityContextRepository;
import org.springframework.security.web.context.SecurityContextRepository;

import org.exoplatform.container.ExoContainer;
import org.exoplatform.container.ExoContainerContext;
import org.exoplatform.container.component.ComponentRequestLifecycle;
import org.exoplatform.container.component.RequestLifeCycle;
import org.exoplatform.container.web.AbstractFilter;
import org.exoplatform.services.cache.CacheService;
import org.exoplatform.services.log.ExoLogger;
import org.exoplatform.services.log.Log;
import org.exoplatform.services.organization.OrganizationService;
import org.exoplatform.services.organization.User;
import org.exoplatform.services.organization.UserStatus;
import org.exoplatform.services.security.Authenticator;
import org.exoplatform.services.security.ConversationRegistry;
import org.exoplatform.services.security.ConversationState;
import org.exoplatform.services.security.Identity;
import org.exoplatform.services.security.IdentityRegistry;
import org.exoplatform.services.security.web.HttpSessionStateKey;
import org.exoplatform.web.UserSessionGuard;
import org.exoplatform.web.login.LoginUtils;
import org.exoplatform.web.security.security.CookieTokenService;

import io.meeds.portal.security.util.SignInTimeUtils;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.ServletRequest;
import jakarta.servlet.ServletResponse;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

/**
 * A Web filter to authenticate user Identity using 'rememberme' cookie if
 * present.<br>
 * The cookie token is validated by {@link CookieTokenService}; a valid token is
 * a <b>pre-authentication</b>: the user is authenticated on the Spring Security
 * side with a {@link PreAuthenticatedAuthenticationToken} and the resulting
 * {@link SecurityContext} is saved in the HTTP session, so that the following
 * requests of the same session are authenticated without re-reading the
 * cookie. No password login is attempted through the Servlet API: on a Spring
 * WAR, {@link HttpServletRequest#login(String, String)} is intercepted by
 * Spring Security and routed to the {@code AuthenticationManager} as a
 * {@code UsernamePasswordAuthenticationToken}, which
 * {@link PortalAuthenticationManager} deliberately does not support.<br>
 * This filter runs after {@link PortalIdentityFilter}, whose guard
 * ({@link UserSessionGuard}) checks the requests already signed in: the
 * request that signs in with a token is checked here, before the user is
 * authenticated. A token issued before a revocation of its user's sessions
 * (SessionRevocationService) signs nobody in, and its cookie is deleted.<br>
 * No other case deletes the remember-me cookie: the token store is the source
 * of truth for a token's validity, and a failure reaching this filter says
 * nothing about the token — it is internal, or the user was removed since the
 * token was issued.<br>
 * Note: added to be included in class packages scan for Spring
 */
public class PortalRememberMeFilter extends AbstractFilter {

  private static final Log                LOG = ExoLogger.getLogger(PortalRememberMeFilter.class);

  private ConversationRegistry            conversationRegistry;

  private IdentityRegistry                identityRegistry;

  private CacheService                    cacheService;

  private Authenticator                   authenticator;

  private final AuthenticationProvider    authenticationProvider;

  private final SecurityContextRepository securityContextRepository;

  public PortalRememberMeFilter(AuthenticationProvider authenticationProvider) {
    // Writes the default HttpSessionSecurityContextRepository
    // SPRING_SECURITY_CONTEXT_KEY session attribute, which the chain's
    // SecurityContextHolderFilter reads on the next requests of the session
    // (the chain's own repository is the delegating one built by
    // SessionManagementConfigurer.init, same key)
    this(authenticationProvider,
         new DelegatingSecurityContextRepository(new RequestAttributeSecurityContextRepository(),
                                                 new HttpSessionSecurityContextRepository()));
  }

  PortalRememberMeFilter(AuthenticationProvider authenticationProvider,
                         SecurityContextRepository securityContextRepository) {
    this.authenticationProvider = authenticationProvider;
    this.securityContextRepository = securityContextRepository;
  }

  public void doFilter(ServletRequest req, ServletResponse resp, FilterChain chain) throws IOException, ServletException {
    HttpServletRequest request = (HttpServletRequest) req;
    HttpServletResponse response = (HttpServletResponse) resp;
    if (request.getRemoteUser() == null) {
      login(request, response);
    }
    chain.doFilter(req, resp);
  }

  private void login(HttpServletRequest request, HttpServletResponse response) {
    ExoContainer currentContainer = ExoContainerContext.getCurrentContainerIfPresent();
    ExoContainer container = getContainer();
    ExoContainerContext.setCurrentContainer(container);
    try {
      String token = LoginUtils.getRememberMeTokenCookie(request);
      String username = getRememberMeTokenUser(token);
      if (username != null) {
        try {
          // The sign-in counts from the token's issue time, the oldest one
          // when the token is found no more: a token issued before a
          // revocation of its user's sessions opens no session that is served.
          // An issue time or an account that cannot be read signs nobody in
          // and keeps the cookie, as the catch below does
          Long issueTime = getCookieTokenService().getIssueTime(token);
          long signInTime = issueTime == null ? 0 : issueTime;
          String storedUsername = getStoredUsername(container, username);
          if (UserSessionGuard.isSignInRevoked(storedUsername, signInTime, getCacheService(container))) {
            // The identity filter and its guard run before this filter, so
            // the request that signs in is checked here. The token is
            // rejected for good, which tells it from a transient failure
            LoginUtils.clearRememberMeCookie(request, response);
            return;
          }
          Authentication authentication = authenticate(request, response, username);
          if (authentication != null) {
            SignInTimeUtils.recordSignIn(request, storedUsername, signInTime);
            Identity identity = getIdentity(container, username);
            if (identity != null) {
              ConversationState state = new ConversationState(identity);
              getConversationRegistry(container).register(new HttpSessionStateKey(request.getSession()),
                                                          state);
              ConversationState.setCurrent(state);
            }
          }
        } catch (Exception e) {
          // Keep the cookie and the stored token. A failure here is never a
          // statement about the token: an unusable one yields no username at
          // all (AbstractTokenService.validateToken logs and returns null on
          // any store failure), and what does reach this catch is an internal
          // failure (an issue time or an account that cannot be read included)
          // or a user removed since the token was issued — a disabled or
          // non-member user comes back as an anonymous authentication
          // instead. So a transient IDM or database failure must not cost the
          // user their remember-me token, which deleting the cookie here did.
          LOG.warn("Error while authenticating user {} with its rememberme token, the token is kept", username, e);
        }
      }
    } finally {
      ExoContainerContext.setCurrentContainer(currentContainer);
    }
  }

  /**
   * Authenticates the user whose rememberme token was already validated, as a
   * pre-authenticated principal, and saves the resulting
   * {@link SecurityContext} in the current thread and in the HTTP session.
   * 
   * @param request {@link HttpServletRequest}
   * @param response {@link HttpServletResponse}
   * @param username validated token owner
   * @return the fully authenticated {@link Authentication}, or null when the
   *         provider did not authenticate the user (disabled user, user not
   *         member of a platform group...)
   */
  private Authentication authenticate(HttpServletRequest request, HttpServletResponse response, String username) {
    Authentication authentication = authenticationProvider.authenticate(new PreAuthenticatedAuthenticationToken(username,
                                                                                                                ""));
    if (authentication == null
        || !authentication.isAuthenticated()
        || authentication instanceof AnonymousAuthenticationToken) {
      return null;
    }
    SecurityContext context = SecurityContextHolder.createEmptyContext();
    context.setAuthentication(authentication);
    SecurityContextHolder.setContext(context);
    securityContextRepository.saveContext(context, request, response);
    return authentication;
  }

  /**
   * @return the login as the account stores it, read once per sign-in: the
   *         token holds the login as it was typed when the token was issued.
   *         The token's own login when no account is found.
   * @throws Exception when the account cannot be read
   */
  private String getStoredUsername(ExoContainer container, String username) throws Exception {
    OrganizationService organizationService = container.getComponentInstanceOfType(OrganizationService.class);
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

  private String getRememberMeTokenUser(String token) {
    return token == null ? null : getCookieTokenService().validateToken(token, false);
  }

  private CookieTokenService getCookieTokenService() {
    return getContainer().getComponentInstanceOfType(CookieTokenService.class);
  }

  private Identity getIdentity(ExoContainer container, String userId) {
    Identity identity = getIdentityRegistry(container).getIdentity(userId);
    if (identity == null) {
      try {
        identity = getAuthenticator(container).createIdentity(userId);
        identityRegistry.register(identity);
      } catch (Exception e) {
        LOG.warn("Unable restore identity of user {}", userId, e);
      }
    }
    return identity;
  }

  private IdentityRegistry getIdentityRegistry(ExoContainer container) {
    if (identityRegistry == null) {
      identityRegistry = container.getComponentInstanceOfType(IdentityRegistry.class);
    }
    return identityRegistry;
  }

  private CacheService getCacheService(ExoContainer container) {
    if (cacheService == null) {
      cacheService = container.getComponentInstanceOfType(CacheService.class);
    }
    return cacheService;
  }

  private ConversationRegistry getConversationRegistry(ExoContainer container) {
    if (conversationRegistry == null) {
      conversationRegistry = container.getComponentInstanceOfType(ConversationRegistry.class);
    }
    return conversationRegistry;
  }

  private Authenticator getAuthenticator(ExoContainer container) {
    if (authenticator == null) {
      authenticator = container.getComponentInstanceOfType(Authenticator.class);
    }
    return authenticator;
  }

}
