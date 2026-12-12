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

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.MockedStatic;
import org.mockito.junit.jupiter.MockitoExtension;

import org.gatein.wci.ServletContainer;
import org.gatein.wci.ServletContainerFactory;
import org.gatein.wci.authentication.AuthenticationException;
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
import org.exoplatform.services.security.ConversationRegistry;
import org.exoplatform.services.security.ConversationState;
import org.exoplatform.services.security.Identity;
import org.exoplatform.web.CacheUserProfileFilter;
import org.exoplatform.web.UserSessionGuard;
import org.exoplatform.web.security.security.CookieTokenService;

import jakarta.servlet.FilterChain;
import jakarta.servlet.FilterConfig;
import jakarta.servlet.ServletContext;
import jakarta.servlet.http.Cookie;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

import io.meeds.portal.security.util.SignInTimeUtils;
import io.meeds.web.security.model.SessionRevocation;
import io.meeds.web.security.storage.SessionRevocationStorage;

/**
 * First harness for the legacy portal remember-me filter, which had none. It
 * pins the semantics this filter shares with its Spring counterpart
 * {@code io.meeds.spring.web.security.PortalRememberMeFilter}: the rememberme
 * cookie is written at path "/" and is therefore the *same* cookie on both
 * paths, so neither deletes it but for a token issued before its user's
 * sessions were revoked (and, in this filter only, a disabled user, which the
 * shipped chain marks), and keeps it when a read or a login fails for a reason
 * that may be transient — the token was validated moments before, and a
 * rejected JAAS login arrives here as a WCI {@link AuthenticationException}
 * wrapping the container's own failure.
 */
@ExtendWith(MockitoExtension.class)
class RememberMeFilterTest {

  private static final String              USERNAME = "john";

  private static final String              TOKEN    = "rememberme-token";

  @Mock
  private ExoContainer                     container;

  @Mock
  private CookieTokenService               cookieTokenService;

  @Mock
  private ServletContainer                 servletContainer;

  @Mock
  private OrganizationService              organizationService;

  @Mock
  private UserHandler                      userHandler;

  @Mock
  private FilterConfig                     filterConfig;

  @Mock
  private ServletContext                   servletContext;

  @Mock
  private CacheService                     cacheService;

  @Mock
  private HttpServletRequest               request;

  @Mock
  private HttpServletResponse              response;

  @Mock
  private FilterChain                       chain;

  private MockedStatic<ServletContainerFactory> servletContainerFactory;

  private RememberMeFilter                 filter;

  private ExoCache<String, SessionRevocation> usersCache;

  @BeforeEach
  void setUp() throws Exception {
    ExoContainerContext.setCurrentContainer(container);
    lenient().when(filterConfig.getServletContext()).thenReturn(servletContext);
    lenient().when(servletContext.getServletContextName()).thenReturn("portal");
    lenient().when(filterConfig.getInitParameter("ignoredPaths")).thenReturn("/ignored");
    lenient().when(container.getComponentInstanceOfType(CookieTokenService.class)).thenReturn(cookieTokenService);
    // No revocation is held until a test stores one
    usersCache = new ConcurrentFIFOExoCache<>(SessionRevocationStorage.USERS_CACHE_NAME, 10);
    lenient().when(cacheService.getCacheInstance(SessionRevocationStorage.USERS_CACHE_NAME)).thenReturn((ExoCache) usersCache); // NOSONAR
    lenient().when(container.getComponentInstanceOfType(CacheService.class)).thenReturn(cacheService);
    lenient().when(request.getRemoteUser()).thenReturn(null);
    lenient().when(request.getServletPath()).thenReturn("/intranet");
    lenient().when(request.getCookies()).thenReturn(new Cookie[] { new Cookie(LoginUtils.COOKIE_NAME, TOKEN) });
    lenient().when(cookieTokenService.validateToken(TOKEN, false)).thenReturn(USERNAME);
    lenient().when(container.getComponentInstanceOfType(OrganizationService.class)).thenReturn(organizationService);
    lenient().when(organizationService.getUserHandler()).thenReturn(userHandler);
    lenient().when(userHandler.findUserByName(USERNAME, UserStatus.ANY)).thenReturn(new UserImpl(USERNAME));
    // A container request always has a session to give
    lenient().when(request.getSession()).thenReturn(new MockHttpSession());
    servletContainerFactory = mockStatic(ServletContainerFactory.class);
    servletContainerFactory.when(ServletContainerFactory::getServletContainer).thenReturn(servletContainer);
    filter = new RememberMeFilter();
    filter.init(filterConfig);
  }

  @AfterEach
  void tearDown() {
    servletContainerFactory.close();
    ExoContainerContext.setCurrentContainer(null);
  }

  @Test
  void unmarkedRejectionKeepsTheTokenCookie() throws Exception {
    // A rejection the chain did not mark is indistinguishable from an outage,
    // so the token survives it.
    doThrow(new AuthenticationException("rejected")).when(servletContainer).login(any(), any(), any());

    filter.doFilter(request, response, chain);

    verify(response, never()).addCookie(any());
    verify(chain).doFilter(request, response);
  }

  @Test
  void disabledUserRejectionClearsTheTokenCookie() throws Exception {
    // The one permanent rejection this chain marks: FilterDisabledLoginModule
    // sets the attribute before throwing, so the browser must stop re-running
    // the whole JAAS chain on every request until the cookie expires.
    doThrow(new AuthenticationException("disabled")).when(servletContainer).login(any(), any(), any());
    when(request.getAttribute(FilterDisabledLoginModule.DISABLED_USER_NAME)).thenReturn(USERNAME);

    filter.doFilter(request, response, chain);

    verify(response).addCookie(argThat(RememberMeFilterTest::isTheClearedCookie));
    verify(chain).doFilter(request, response);
  }

  @Test
  void internalFailureKeepsTheTokenCookie() throws Exception {
    doThrow(new IllegalStateException("IDM unreachable")).when(servletContainer).login(any(), any(), any());

    filter.doFilter(request, response, chain);

    verify(response, never()).addCookie(any());
    verify(chain).doFilter(request, response);
  }

  @Test
  void validTokenIsSubmittedToTheContainerOnce() throws Exception {
    filter.doFilter(request, response, chain);

    verify(servletContainer).login(any(), any(), any());
    verify(response, never()).addCookie(any());
    verify(chain).doFilter(request, response);
  }

  @Test
  void invalidTokenIsNeverSubmittedToTheContainer() throws Exception {
    when(cookieTokenService.validateToken(TOKEN, false)).thenReturn(null);

    filter.doFilter(request, response, chain);

    verify(servletContainer, never()).login(any(), any(), any());
    verify(response, never()).addCookie(any());
    verify(chain).doFilter(request, response);
  }

  @Test
  void alreadyAuthenticatedRequestIsLeftUntouched() throws Exception {
    when(request.getRemoteUser()).thenReturn(USERNAME);

    filter.doFilter(request, response, chain);

    verify(cookieTokenService, never()).validateToken(any(), any(Boolean.class));
    verify(servletContainer, never()).login(any(), any(), any());
    verify(chain).doFilter(request, response);
  }

  @Test
  void ignoredPathSkipsTheTokenEntirely() throws Exception {
    when(request.getServletPath()).thenReturn("/ignored/health");

    filter.doFilter(request, response, chain);

    verify(cookieTokenService, never()).validateToken(any(), any(Boolean.class));
    verify(servletContainer, never()).login(any(), any(), any());
    verify(chain).doFilter(request, response);
  }

  /**
   * A remember-me sign-in counts from the time its token was issued, not from
   * the sign-in itself
   */
  @Test
  void aSignInRecordsTheIssueTimeOfItsToken() throws Exception {
    MockHttpSession session = new MockHttpSession();
    when(request.getSession()).thenReturn(session);
    when(cookieTokenService.getIssueTime(TOKEN)).thenReturn(1_000L);

    filter.doFilter(request, response, chain);

    assertEquals(1_000L, SignInTimeUtils.getSignInTime(session, USERNAME));
    verify(chain).doFilter(request, response);
  }

  /**
   * A token found no more, deleted meanwhile as by a revocation, counts as the
   * oldest
   */
  @Test
  void aTokenFoundNoMoreCountsAsTheOldest() throws Exception {
    MockHttpSession session = new MockHttpSession();
    when(request.getSession()).thenReturn(session);
    when(cookieTokenService.getIssueTime(TOKEN)).thenReturn(null);

    filter.doFilter(request, response, chain);

    assertEquals(0L, SignInTimeUtils.getSignInTime(session, USERNAME));
  }

  /**
   * A token whose issue time cannot be read says nothing about the token: it
   * signs nobody in, its cookie is kept and the request goes on anonymously
   */
  @Test
  void aTokenWhoseIssueTimeCannotBeReadSignsNobodyInAndKeepsItsCookie() throws Exception {
    when(cookieTokenService.getIssueTime(TOKEN)).thenThrow(new IllegalStateException("token store down"));

    filter.doFilter(request, response, chain);

    verify(servletContainer, never()).login(any(), any(), any());
    verify(request, never()).getSession();
    verify(response, never()).addCookie(any());
    verify(chain).doFilter(request, response);
  }

  /**
   * ... and so does an account that cannot be read, rather than a sign-in
   * under the login the token holds
   */
  @Test
  void anAccountThatCannotBeReadSignsNobodyInAndKeepsTheCookie() throws Exception {
    when(userHandler.findUserByName(USERNAME, UserStatus.ANY)).thenThrow(new IllegalStateException("IDM down"));

    filter.doFilter(request, response, chain);

    verify(servletContainer, never()).login(any(), any(), any());
    verify(request, never()).getSession();
    verify(response, never()).addCookie(any());
    verify(chain).doFilter(request, response);
  }

  /**
   * A token issued before its user's sessions were revoked signs nobody in: it
   * is refused before any login with the container, its cookie is cleared and
   * the request goes on anonymously
   */
  @Test
  void aTokenIssuedBeforeTheChangeIsRefusedBeforeTheContainerLogin() throws Exception {
    long changedAt = System.currentTimeMillis();
    revokeSessionsAt(changedAt);
    when(cookieTokenService.getIssueTime(TOKEN)).thenReturn(changedAt - 1);

    filter.doFilter(request, response, chain);

    verifyRefusedBeforeTheContainerLogin();
  }

  /**
   * A token found no more counts as the oldest: while a revocation is held for
   * its user it is refused before any login, as a token issued before it
   */
  @Test
  void aTokenFoundNoMoreIsRefusedBeforeTheContainerLoginWhileARevocationIsHeld() throws Exception {
    revokeSessionsAt(System.currentTimeMillis());
    when(cookieTokenService.getIssueTime(TOKEN)).thenReturn(null);

    filter.doFilter(request, response, chain);

    verifyRefusedBeforeTheContainerLogin();
  }

  /**
   * A revocation that cannot be read says nothing about the token: it signs
   * nobody in, its cookie is kept and the request goes on anonymously
   */
  @Test
  @SuppressWarnings("unchecked")
  void aRevocationThatCannotBeReadSignsNobodyInAndKeepsTheCookie() throws Exception {
    long changedAt = System.currentTimeMillis();
    ExoCache<String, SessionRevocation> unreadableCache = mock(ExoCache.class);
    when(unreadableCache.get(USERNAME)).thenThrow(new IllegalStateException("cache down"));
    when(cacheService.getCacheInstance(SessionRevocationStorage.USERS_CACHE_NAME)).thenReturn((ExoCache) unreadableCache); // NOSONAR
    when(cookieTokenService.getIssueTime(TOKEN)).thenReturn(changedAt - 1);

    filter.doFilter(request, response, chain);

    verify(servletContainer, never()).login(any(), any(), any());
    verify(request, never()).getSession();
    verify(response, never()).addCookie(any());
    verify(chain).doFilter(request, response);
  }

  /**
   * A token issued after its user's sessions were revoked, used while the
   * revocation is held, signs its user in and opens a session that is served
   */
  @Test
  void aTokenIssuedAfterTheChangeOpensASessionThatIsServed() throws Exception {
    long changedAt = System.currentTimeMillis() - 1000;
    revokeSessionsAt(changedAt);
    MockHttpSession session = signInWithATokenIssuedAt(changedAt + 1);
    ConversationRegistry conversationRegistry = mock(ConversationRegistry.class);

    verify(servletContainer).login(any(), any(), any());
    verify(response, never()).addCookie(any());
    assertFalse(UserSessionGuard.endRevokedSession(request,
                                                   response,
                                                   new ConversationState(new Identity(USERNAME)),
                                                   conversationRegistry,
                                                   cacheService));

    assertFalse(session.isInvalid());
  }

  /**
   * A token holding the login in another case than the account stores it,
   * issued before the change, is refused before any login with the container:
   * the revocation is looked up under the login as the account stores it
   */
  @Test
  void aTokenOfALoginInAnotherCaseIssuedBeforeTheChangeIsRefusedBeforeTheContainerLogin() throws Exception {
    long changedAt = System.currentTimeMillis();
    revokeSessionsAt(changedAt);
    when(cookieTokenService.validateToken(TOKEN, false)).thenReturn("JOHN");
    when(userHandler.findUserByName("JOHN", UserStatus.ANY)).thenReturn(new UserImpl(USERNAME));
    when(cookieTokenService.getIssueTime(TOKEN)).thenReturn(changedAt - 1);

    filter.doFilter(request, response, chain);

    verifyRefusedBeforeTheContainerLogin();
  }

  /**
   * A revocation stored after the filter checked the token, while the sign-in
   * runs, ends the session that sign-in opens at its next request, though the
   * session is newer than the revocation: the session records the token's issue
   * time, under the login as the account stores it, whatever case the token
   * holds it in
   */
  @Test
  void aRevocationStoredWhileTheSignInRunsEndsTheSessionItOpensUnderTheStoredLogin() throws Exception {
    long changedAt = System.currentTimeMillis();
    MockHttpSession session = new MockHttpSession();
    when(request.getSession()).thenReturn(session);
    when(request.getSession(false)).thenReturn(session);
    when(cookieTokenService.validateToken(TOKEN, false)).thenReturn("JOHN");
    when(userHandler.findUserByName("JOHN", UserStatus.ANY)).thenReturn(new UserImpl(USERNAME));
    when(cookieTokenService.getIssueTime(TOKEN)).thenReturn(changedAt - 1);
    doAnswer(invocation -> {
      revokeSessionsAt(changedAt);
      return null;
    }).when(servletContainer).login(any(), any(), any());

    filter.doFilter(request, response, chain);

    verify(servletContainer).login(any(), any(), any());
    verify(response, never()).addCookie(any());
    assertTrue(session.getCreationTime() >= changedAt);
    assertEquals(changedAt - 1, SignInTimeUtils.getSignInTime(session, USERNAME));
    ConversationState state = new ConversationState(new Identity("JOHN"));
    state.setAttribute(CacheUserProfileFilter.USER_PROFILE, new UserImpl(USERNAME));
    assertTrue(UserSessionGuard.endRevokedSession(request,
                                                  response,
                                                  state,
                                                  mock(ConversationRegistry.class),
                                                  cacheService));
    assertTrue(session.isInvalid());
  }

  /**
   * A token whose account is not found records its issue time under the login
   * the token holds
   */
  @Test
  void aSignInWhoseAccountIsNotFoundIsRecordedUnderTheLoginOfItsToken() throws Exception {
    MockHttpSession session = new MockHttpSession();
    when(request.getSession()).thenReturn(session);
    when(cookieTokenService.getIssueTime(TOKEN)).thenReturn(1_000L);
    when(userHandler.findUserByName(USERNAME, UserStatus.ANY)).thenReturn(null);

    filter.doFilter(request, response, chain);

    assertEquals(1_000L, SignInTimeUtils.getSignInTime(session, USERNAME));
  }

  private void revokeSessionsAt(long changedAt) {
    usersCache.put(USERNAME, new SessionRevocation(changedAt, null));
  }

  private void verifyRefusedBeforeTheContainerLogin() throws Exception {
    verify(servletContainer, never()).login(any(), any(), any());
    verify(request, never()).getSession();
    verify(response).addCookie(argThat(RememberMeFilterTest::isTheClearedCookie));
    verify(chain).doFilter(request, response);
  }

  private static boolean isTheClearedCookie(Cookie cookie) {
    return LoginUtils.COOKIE_NAME.equals(cookie.getName())
           && cookie.getMaxAge() == 0
           && "".equals(cookie.getValue())
           && "/".equals(cookie.getPath());
  }

  private MockHttpSession signInWithATokenIssuedAt(long issueTime) throws Exception {
    MockHttpSession session = new MockHttpSession();
    when(request.getSession()).thenReturn(session);
    when(request.getSession(false)).thenReturn(session);
    when(cookieTokenService.getIssueTime(TOKEN)).thenReturn(issueTime);
    filter.doFilter(request, response, chain);
    return session;
  }

}
