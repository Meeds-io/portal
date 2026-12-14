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
package org.exoplatform.web.login;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.HashMap;
import java.util.Map;

import javax.security.auth.Subject;

import org.gatein.sso.agent.tomcat.ServletAccess;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.MockedStatic;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpSession;

import org.exoplatform.container.ExoContainer;
import org.exoplatform.container.ExoContainerContext;
import org.exoplatform.services.cache.CacheService;
import org.exoplatform.services.cache.ExoCache;
import org.exoplatform.services.cache.concurrent.ConcurrentFIFOExoCache;
import org.exoplatform.services.organization.OrganizationService;
import org.exoplatform.services.organization.UserHandler;
import org.exoplatform.services.organization.UserStatus;
import org.exoplatform.services.organization.idm.UserImpl;
import org.exoplatform.services.security.Authenticator;
import org.exoplatform.services.security.Identity;
import org.exoplatform.web.security.security.CookieTokenService;

import io.meeds.portal.security.util.SignInTimeUtils;
import io.meeds.web.security.model.SessionRevocation;
import io.meeds.web.security.storage.SessionRevocationStorage;

import jakarta.servlet.http.Cookie;

/**
 * Pins what the remember-me login module supplies to the login chain: the
 * identity of the token's user, with the token's issue time recorded on the
 * request, unless the token was issued before a revocation of its user's
 * sessions or something it depends on cannot be read
 */
@ExtendWith(MockitoExtension.class)
class RememberMeLoginModuleTest {

  private static final String                 USERNAME = "john";

  private static final String                 TOKEN    = "rememberme-token";

  @Mock
  private ExoContainer                        container;

  @Mock
  private CookieTokenService                  cookieTokenService;

  @Mock
  private Authenticator                       authenticator;

  @Mock
  private OrganizationService                 organizationService;

  @Mock
  private UserHandler                         userHandler;

  @Mock
  private CacheService                        cacheService;

  private ExoCache<String, SessionRevocation> usersCache;

  private MockedStatic<ServletAccess>         servletAccess;

  private MockHttpServletRequest              request;

  private Map<String, Object>                 sharedState;

  private Subject                             subject;

  private RememberMeLoginModule               module;

  @BeforeEach
  void setUp() throws Exception {
    ExoContainerContext.setCurrentContainer(container);
    usersCache = new ConcurrentFIFOExoCache<>(SessionRevocationStorage.USERS_CACHE_NAME, 10);
    lenient().when(cacheService.getCacheInstance(SessionRevocationStorage.USERS_CACHE_NAME)).thenReturn((ExoCache) usersCache); // NOSONAR
    lenient().when(container.getComponentInstanceOfType(CookieTokenService.class)).thenReturn(cookieTokenService);
    lenient().when(container.getComponentInstanceOfType(Authenticator.class)).thenReturn(authenticator);
    lenient().when(container.getComponentInstanceOfType(OrganizationService.class)).thenReturn(organizationService);
    lenient().when(container.getComponentInstanceOfType(CacheService.class)).thenReturn(cacheService);
    lenient().when(organizationService.getUserHandler()).thenReturn(userHandler);
    lenient().when(userHandler.findUserByName(USERNAME, UserStatus.ANY)).thenReturn(new UserImpl(USERNAME));
    lenient().when(cookieTokenService.validateToken(TOKEN, false)).thenReturn(USERNAME);
    lenient().when(authenticator.createIdentity(USERNAME)).thenReturn(new Identity(USERNAME));
    request = new MockHttpServletRequest();
    request.setCookies(new Cookie(LoginUtils.COOKIE_NAME, TOKEN));
    servletAccess = mockStatic(ServletAccess.class);
    servletAccess.when(ServletAccess::getRequest).thenReturn(request);
    sharedState = new HashMap<>();
    subject = new Subject();
    module = new RememberMeLoginModule();
    module.initialize(subject, null, sharedState, new HashMap<>());
  }

  @AfterEach
  void tearDown() {
    servletAccess.close();
    ExoContainerContext.setCurrentContainer(null);
  }

  /**
   * A token issued before a revocation of its user's sessions supplies no
   * identity, as an invalid token: nothing is shared with the chain and no
   * session is opened or written
   */
  @Test
  void aTokenIssuedBeforeARevocationSuppliesNoIdentity() throws Exception {
    holdRevocation(USERNAME, 10_000L);
    when(cookieTokenService.getIssueTime(TOKEN)).thenReturn(9_999L);

    assertTrue(module.login());

    assertNoIdentity();
  }

  /**
   * ... whichever case of its login the token holds: the revocation is read
   * under the login as the account stores it
   */
  @Test
  void aTokenOfALoginInAnotherCaseIssuedBeforeARevocationSuppliesNoIdentity() throws Exception {
    holdRevocation(USERNAME, 10_000L);
    when(cookieTokenService.validateToken(TOKEN, false)).thenReturn("JOHN");
    when(cookieTokenService.getIssueTime(TOKEN)).thenReturn(9_999L);
    when(userHandler.findUserByName("JOHN", UserStatus.ANY)).thenReturn(new UserImpl(USERNAME));

    assertTrue(module.login());

    assertNoIdentity();
  }

  /**
   * A token found no more counts as the oldest
   */
  @Test
  void aTokenFoundNoMoreSuppliesNoIdentityWhileARevocationIsHeld() throws Exception {
    holdRevocation(USERNAME, 10_000L);
    when(cookieTokenService.getIssueTime(TOKEN)).thenReturn(null);

    assertTrue(module.login());

    assertNoIdentity();
  }

  @Test
  void aTokenFoundNoMoreSuppliesItsIdentityWithTheOldestTimeWhenNoRevocationIsHeld() throws Exception {
    when(cookieTokenService.getIssueTime(TOKEN)).thenReturn(null);

    assertTrue(module.login());

    assertIdentitySupplied(0L);
  }

  /**
   * A token issued after a revocation supplies the identity of its user and
   * records its issue time on the request, which is what the guard of the
   * sessions then reads
   */
  @Test
  void aTokenIssuedAfterARevocationSuppliesItsIdentityAndRecordsItsIssueTime() throws Exception {
    holdRevocation(USERNAME, 10_000L);
    when(cookieTokenService.getIssueTime(TOKEN)).thenReturn(10_001L);

    assertTrue(module.login());

    assertIdentitySupplied(10_001L);
  }

  /**
   * ... and one issued at the very time of it supplies none
   */
  @Test
  void aTokenIssuedAtTheTimeOfARevocationSuppliesNoIdentity() throws Exception {
    holdRevocation(USERNAME, 10_000L);
    when(cookieTokenService.getIssueTime(TOKEN)).thenReturn(10_000L);

    assertTrue(module.login());

    assertNoIdentity();
  }

  @Test
  void aTokenOfAnotherUserRevocationSuppliesItsIdentity() throws Exception {
    holdRevocation("mary", 10_000L);
    when(cookieTokenService.getIssueTime(TOKEN)).thenReturn(1_000L);

    assertTrue(module.login());

    assertIdentitySupplied(1_000L);
  }

  /**
   * The issue time is recorded under the login as the account stores it,
   * while the identity is the one of the login the token holds
   */
  @Test
  void aTokenOfALoginInAnotherCaseRecordsItsIssueTimeUnderTheStoredLogin() throws Exception {
    holdRevocation(USERNAME, 10_000L);
    when(cookieTokenService.validateToken(TOKEN, false)).thenReturn("JOHN");
    when(cookieTokenService.getIssueTime(TOKEN)).thenReturn(10_001L);
    when(userHandler.findUserByName("JOHN", UserStatus.ANY)).thenReturn(new UserImpl(USERNAME));
    Identity identity = new Identity("JOHN");
    when(authenticator.createIdentity("JOHN")).thenReturn(identity);

    assertTrue(module.login());

    assertSame(identity, sharedState.get("exo.security.identity"));
    assertEquals(10_001L, SignInTimeUtils.getSignInTime((MockHttpSession) request.getSession(false), USERNAME));
  }

  /**
   * An issue time, an account or a revocation that cannot be read says
   * nothing about the token: no identity is supplied, whether a revocation is
   * held or not
   */
  @Test
  void aTokenWhoseIssueTimeCannotBeReadSuppliesNoIdentity() throws Exception {
    when(cookieTokenService.getIssueTime(TOKEN)).thenThrow(new IllegalStateException("token store down"));

    assertTrue(module.login());

    assertNoIdentity();
  }

  @Test
  void aTokenWhoseAccountCannotBeReadSuppliesNoIdentity() throws Exception {
    when(cookieTokenService.getIssueTime(TOKEN)).thenReturn(1_000L);
    when(userHandler.findUserByName(USERNAME, UserStatus.ANY)).thenThrow(new IllegalStateException("IDM down"));

    assertTrue(module.login());

    assertNoIdentity();
  }

  @Test
  void aTokenWhoseRevocationCannotBeReadSuppliesNoIdentity() throws Exception {
    when(cookieTokenService.getIssueTime(TOKEN)).thenReturn(1_000L);
    when(cacheService.getCacheInstance(SessionRevocationStorage.USERS_CACHE_NAME)).thenThrow(new IllegalStateException("cache down"));

    assertTrue(module.login());

    assertNoIdentity();
  }

  @Test
  void anInvalidTokenSuppliesNoIdentity() throws Exception {
    when(cookieTokenService.validateToken(TOKEN, false)).thenReturn(null);

    assertTrue(module.login());

    assertNoIdentity();
    verify(cookieTokenService, never()).getIssueTime(any());
  }

  private void holdRevocation(String login, long changedAt) {
    usersCache.put(login, new SessionRevocation(changedAt, null));
  }

  /**
   * Nothing is shared with the chain, and no session is opened for the request
   */
  private void assertNoIdentity() throws Exception {
    assertFalse(sharedState.containsKey("exo.security.identity"));
    assertFalse(sharedState.containsKey("javax.security.auth.login.name"));
    assertTrue(subject.getPublicCredentials().isEmpty());
    verify(authenticator, never()).createIdentity(any());
    assertNull(request.getSession(false));
  }

  private void assertIdentitySupplied(long signInTime) {
    assertNotNull(sharedState.get("exo.security.identity"));
    assertEquals(USERNAME, sharedState.get("javax.security.auth.login.name"));
    assertEquals(1, subject.getPublicCredentials().size());
    assertEquals(signInTime, SignInTimeUtils.getSignInTime((MockHttpSession) request.getSession(false), USERNAME));
  }

}
