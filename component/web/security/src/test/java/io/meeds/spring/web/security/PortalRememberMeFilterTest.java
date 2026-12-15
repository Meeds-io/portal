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

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.List;

import org.gatein.wci.ServletContainer;
import org.gatein.wci.ServletContainerFactory;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.MockedStatic;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.authentication.AnonymousAuthenticationToken;
import org.springframework.security.authentication.AuthenticationProvider;
import org.springframework.security.authentication.AuthenticationServiceException;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.authentication.preauth.PreAuthenticatedAuthenticationToken;
import org.springframework.security.web.context.HttpSessionSecurityContextRepository;
import org.springframework.security.web.context.SecurityContextRepository;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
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
import org.exoplatform.services.security.IdentityConstants;
import org.exoplatform.services.security.IdentityRegistry;
import org.exoplatform.services.security.jaas.UserPrincipal;
import org.exoplatform.services.security.web.HttpSessionStateKey;
import org.exoplatform.web.UserSessionGuard;
import org.exoplatform.web.login.LoginUtils;
import org.exoplatform.web.security.security.CookieTokenService;

import io.meeds.portal.security.model.SignInTime;
import io.meeds.portal.security.util.SignInTimeUtils;
import io.meeds.web.security.model.SessionRevocation;
import io.meeds.web.security.storage.SessionRevocationStorage;

import jakarta.servlet.FilterChain;
import jakarta.servlet.http.Cookie;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.http.HttpSession;

/**
 * Pins the rememberme flow of a Spring WAR: a validated token authenticates the
 * user as a pre-authenticated principal on the Spring Security side, without
 * any {@link HttpServletRequest#login(String, String)} call (which Spring
 * Security routes to the AuthenticationManager as a
 * UsernamePasswordAuthenticationToken nobody supports since Spring Boot 4.1).
 */
@ExtendWith(MockitoExtension.class)
class PortalRememberMeFilterTest {

  private static final String       USERNAME = "john";

  private static final String       TOKEN    = "rememberme-token";

  @Mock
  private AuthenticationProvider    authenticationProvider;

  @Mock
  private SecurityContextRepository securityContextRepository;

  @Mock
  private HttpServletRequest        request;

  @Mock
  private HttpServletResponse       response;

  @Mock
  private HttpSession               session;

  @Mock
  private FilterChain               chain;

  @Mock
  private ExoContainer              container;

  @Mock
  private CookieTokenService        cookieTokenService;

  @Mock
  private IdentityRegistry          identityRegistry;

  @Mock
  private ConversationRegistry      conversationRegistry;

  @Mock
  private OrganizationService       organizationService;

  @Mock
  private UserHandler               userHandler;

  @Mock
  private CacheService              cacheService;

  private ExoCache<String, SessionRevocation> usersCache;

  private PortalRememberMeFilter    filter;

  @BeforeEach
  void setUp() throws Exception {
    filter = new PortalRememberMeFilter(authenticationProvider, securityContextRepository);
    ExoContainerContext.setCurrentContainer(container);
    lenient().when(container.getComponentInstanceOfType(CookieTokenService.class)).thenReturn(cookieTokenService);
    lenient().when(container.getComponentInstanceOfType(IdentityRegistry.class)).thenReturn(identityRegistry);
    lenient().when(container.getComponentInstanceOfType(ConversationRegistry.class)).thenReturn(conversationRegistry);
    usersCache = new ConcurrentFIFOExoCache<>(SessionRevocationStorage.USERS_CACHE_NAME, 10);
    lenient().when(cacheService.getCacheInstance(SessionRevocationStorage.USERS_CACHE_NAME)).thenReturn((ExoCache) usersCache); // NOSONAR
    lenient().when(container.getComponentInstanceOfType(CacheService.class)).thenReturn(cacheService);
    lenient().when(request.getContextPath()).thenReturn("/portal");
    lenient().when(request.getRemoteUser()).thenReturn(null);
    lenient().when(request.getCookies()).thenReturn(new Cookie[] { new Cookie(LoginUtils.COOKIE_NAME, TOKEN) });
    lenient().when(request.getSession()).thenReturn(session);
    lenient().when(session.getId()).thenReturn("session-id");
    lenient().when(cookieTokenService.validateToken(TOKEN, false)).thenReturn(USERNAME);
    lenient().when(identityRegistry.getIdentity(USERNAME)).thenReturn(new Identity(USERNAME));
    lenient().when(container.getComponentInstanceOfType(OrganizationService.class)).thenReturn(organizationService);
    lenient().when(organizationService.getUserHandler()).thenReturn(userHandler);
    lenient().when(userHandler.findUserByName(USERNAME, UserStatus.ANY)).thenReturn(new UserImpl(USERNAME));
  }

  @AfterEach
  void tearDown() {
    SecurityContextHolder.clearContext();
    ConversationState.setCurrent(null);
    ExoContainerContext.setCurrentContainer(null);
  }

  @Test
  void validTokenAuthenticatesUserAsPreAuthenticatedPrincipalAndSavesContext() throws Exception {
    Authentication authenticated = authenticatedUser();
    when(authenticationProvider.authenticate(any())).thenReturn(authenticated);

    filter.doFilter(request, response, chain);

    ArgumentCaptor<Authentication> requested = ArgumentCaptor.forClass(Authentication.class);
    verify(authenticationProvider).authenticate(requested.capture());
    assertEquals(PreAuthenticatedAuthenticationToken.class, requested.getValue().getClass());
    assertEquals(USERNAME, requested.getValue().getPrincipal());
    assertFalse(requested.getValue().isAuthenticated());

    assertSame(authenticated, SecurityContextHolder.getContext().getAuthentication());
    ArgumentCaptor<SecurityContext> saved = ArgumentCaptor.forClass(SecurityContext.class);
    verify(securityContextRepository).saveContext(saved.capture(), any(HttpServletRequest.class), any(HttpServletResponse.class));
    assertSame(authenticated, saved.getValue().getAuthentication());

    verify(conversationRegistry).register(any(HttpSessionStateKey.class), any(ConversationState.class));
    assertNotNull(ConversationState.getCurrent());
    assertEquals(USERNAME, ConversationState.getCurrent().getIdentity().getUserId());

    verify(request, never()).login(any(), any());
    verify(response, never()).addCookie(any());
    verify(chain).doFilter(request, response);
  }

  @Test
  void savedContextIsReadBackFromHttpSessionOnNextRequest() throws Exception {
    // Public constructor: the real session-backed repository, executed
    Authentication authenticated = authenticatedUser();
    when(authenticationProvider.authenticate(any())).thenReturn(authenticated);
    PortalRememberMeFilter realRepositoryFilter = new PortalRememberMeFilter(authenticationProvider);
    MockHttpSession httpSession = new MockHttpSession();
    MockHttpServletRequest firstRequest = new MockHttpServletRequest();
    firstRequest.setSession(httpSession);
    firstRequest.setCookies(new Cookie(LoginUtils.COOKIE_NAME, TOKEN));

    realRepositoryFilter.doFilter(firstRequest, new MockHttpServletResponse(), chain);

    Object attribute = httpSession.getAttribute(HttpSessionSecurityContextRepository.SPRING_SECURITY_CONTEXT_KEY);
    assertNotNull(attribute);
    assertSame(authenticated, ((SecurityContext) attribute).getAuthentication());

    MockHttpServletRequest secondRequest = new MockHttpServletRequest();
    secondRequest.setSession(httpSession);
    Authentication readBack = new HttpSessionSecurityContextRepository().loadDeferredContext(secondRequest)
                                                                        .get()
                                                                        .getAuthentication();
    assertSame(authenticated, readBack);
  }

  @Test
  void anonymousResultLeavesRequestUnauthenticatedAndKeepsToken() throws Exception {
    when(authenticationProvider.authenticate(any())).thenReturn(anonymous());

    filter.doFilter(request, response, chain);

    assertNull(SecurityContextHolder.getContext().getAuthentication());
    verify(securityContextRepository, never()).saveContext(any(), any(), any());
    verify(conversationRegistry, never()).register(any(), any());
    assertNull(ConversationState.getCurrent());
    verify(response, never()).addCookie(any());
    verify(chain).doFilter(request, response);
  }

  @Test
  void providerFailureKeepsTokenCookieAndContinuesChain() throws Exception {
    // A failure here is always internal: PortalAuthenticationManager wraps any
    // IDM or database error into an AuthenticationServiceException (pinned by
    // PortalAuthenticationManagerTest), while an unusable token yields no
    // username at all and a user who must not be authenticated comes back
    // anonymous. So a transient failure must leave the cookie alone — deleting
    // it used to log the user out of "remember me" for good.
    when(authenticationProvider.authenticate(any())).thenThrow(new AuthenticationServiceException("failure"));

    filter.doFilter(request, response, chain);

    assertNull(SecurityContextHolder.getContext().getAuthentication());
    verify(securityContextRepository, never()).saveContext(any(), any(), any());
    verify(response, never()).addCookie(any());
    verify(chain).doFilter(request, response);
  }

  @Test
  void invalidTokenIsNotAuthenticated() throws Exception {
    when(cookieTokenService.validateToken(TOKEN, false)).thenReturn(null);

    filter.doFilter(request, response, chain);

    verify(authenticationProvider, never()).authenticate(any());
    verify(response, never()).addCookie(any());
    verify(chain).doFilter(request, response);
  }

  @Test
  void requestWithoutCookieIsNotAuthenticated() throws Exception {
    when(request.getCookies()).thenReturn(null);

    filter.doFilter(request, response, chain);

    verify(cookieTokenService, never()).validateToken(any(), any(Boolean.class));
    verify(authenticationProvider, never()).authenticate(any());
    verify(chain).doFilter(request, response);
  }

  @Test
  void alreadyAuthenticatedRequestIsLeftUntouched() throws Exception {
    when(request.getRemoteUser()).thenReturn(USERNAME);

    filter.doFilter(request, response, chain);

    verify(cookieTokenService, never()).validateToken(any(), any(Boolean.class));
    verify(authenticationProvider, never()).authenticate(any());
    verify(chain).doFilter(request, response);
  }

  /**
   * A remember-me sign-in counts from the time its token was issued, not from
   * the sign-in itself; the oldest time when the token is found no more
   */
  @Test
  void aSignInRecordsTheIssueTimeOfItsToken() throws Exception {
    when(authenticationProvider.authenticate(any())).thenReturn(authenticatedUser());
    when(cookieTokenService.getIssueTime(TOKEN)).thenReturn(1_000L);

    filter.doFilter(request, response, chain);

    verify(session).setAttribute(SignInTimeUtils.SIGN_IN_TIME_ATTRIBUTE, new SignInTime(USERNAME, 1_000L));
    verify(session, never()).invalidate();
  }

  @Test
  void aTokenFoundNoMoreCountsAsTheOldest() throws Exception {
    when(authenticationProvider.authenticate(any())).thenReturn(authenticatedUser());
    when(cookieTokenService.getIssueTime(TOKEN)).thenReturn(null);

    filter.doFilter(request, response, chain);

    verify(session).setAttribute(SignInTimeUtils.SIGN_IN_TIME_ATTRIBUTE, new SignInTime(USERNAME, 0L));
  }

  @Test
  void anAnonymousResultRecordsNoSignIn() throws Exception {
    when(authenticationProvider.authenticate(any())).thenReturn(anonymous());

    filter.doFilter(request, response, chain);

    verify(session, never()).setAttribute(eq(SignInTimeUtils.SIGN_IN_TIME_ATTRIBUTE), any());
    verify(session, never()).removeAttribute(anyString());
  }

  /**
   * A token issued before a revocation of its user's sessions signs nobody in:
   * the request stays anonymous, no session is created, nothing is saved or
   * recorded, and the cookie is deleted at the path it was written at
   */
  @Test
  void aTokenIssuedBeforeARevocationSignsItsUserInNoMore() throws Exception {
    holdRevocation(USERNAME, 10_000L);
    when(cookieTokenService.getIssueTime(TOKEN)).thenReturn(9_999L);

    filter.doFilter(request, response, chain);

    assertNotSignedIn();
    assertRememberMeCookieDeleted();
    verify(chain).doFilter(request, response);
  }

  /**
   * ... whichever case of its login the token holds: the revocation is read
   * under the login as the account stores it
   */
  @Test
  void aTokenOfALoginInAnotherCaseIssuedBeforeARevocationSignsItsUserInNoMore() throws Exception {
    holdRevocation(USERNAME, 10_000L);
    when(cookieTokenService.validateToken(TOKEN, false)).thenReturn("JOHN");
    when(cookieTokenService.getIssueTime(TOKEN)).thenReturn(9_999L);
    when(userHandler.findUserByName("JOHN", UserStatus.ANY)).thenReturn(new UserImpl(USERNAME));

    filter.doFilter(request, response, chain);

    assertNotSignedIn();
    assertRememberMeCookieDeleted();
    verify(chain).doFilter(request, response);
  }

  /**
   * ... and so does a token found no more, which counts as the oldest
   */
  @Test
  void aTokenFoundNoMoreSignsItsUserInNoMoreWhileARevocationIsHeld() throws Exception {
    holdRevocation(USERNAME, 10_000L);
    when(cookieTokenService.getIssueTime(TOKEN)).thenReturn(null);

    filter.doFilter(request, response, chain);

    assertNotSignedIn();
    assertRememberMeCookieDeleted();
  }

  /**
   * An issue time that cannot be read says nothing about the token: nobody is
   * signed in, the cookie stays and the request goes on anonymously, whether
   * a revocation is held or not
   */
  @Test
  void aTokenWhoseIssueTimeCannotBeReadSignsNobodyInAndKeepsItsCookieWhileARevocationIsHeld() throws Exception {
    holdRevocation(USERNAME, 10_000L);
    when(cookieTokenService.getIssueTime(TOKEN)).thenThrow(new IllegalStateException("token store down"));

    filter.doFilter(request, response, chain);

    assertNotSignedIn();
    verify(response, never()).addCookie(any());
    verify(chain).doFilter(request, response);
  }

  @Test
  void aTokenWhoseIssueTimeCannotBeReadSignsNobodyInAndKeepsItsCookie() throws Exception {
    when(cookieTokenService.getIssueTime(TOKEN)).thenThrow(new IllegalStateException("token store down"));

    filter.doFilter(request, response, chain);

    assertNotSignedIn();
    verify(response, never()).addCookie(any());
    verify(chain).doFilter(request, response);
  }

  /**
   * An account that cannot be read says nothing about the token either: the
   * sign-in is not recorded under the login the token holds, nobody is signed
   * in and the cookie stays
   */
  @Test
  void anAccountThatCannotBeReadSignsNobodyInAndKeepsTheCookieWhileARevocationIsHeld() throws Exception {
    holdRevocation(USERNAME, 10_000L);
    when(cookieTokenService.getIssueTime(TOKEN)).thenReturn(9_999L);
    when(userHandler.findUserByName(USERNAME, UserStatus.ANY)).thenThrow(new IllegalStateException("IDM down"));

    filter.doFilter(request, response, chain);

    assertNotSignedIn();
    verify(response, never()).addCookie(any());
    verify(chain).doFilter(request, response);
  }

  @Test
  void anAccountThatCannotBeReadSignsNobodyInAndKeepsTheCookie() throws Exception {
    when(cookieTokenService.getIssueTime(TOKEN)).thenReturn(1_000L);
    when(userHandler.findUserByName(USERNAME, UserStatus.ANY)).thenThrow(new IllegalStateException("IDM down"));

    filter.doFilter(request, response, chain);

    assertNotSignedIn();
    verify(response, never()).addCookie(any());
    verify(chain).doFilter(request, response);
  }

  /**
   * A token issued after the revocation signs its user in
   */
  @Test
  void aTokenIssuedAfterARevocationSignsItsUserIn() throws Exception {
    holdRevocation(USERNAME, 10_000L);
    when(cookieTokenService.getIssueTime(TOKEN)).thenReturn(10_001L);
    when(authenticationProvider.authenticate(any())).thenReturn(authenticatedUser());

    filter.doFilter(request, response, chain);

    assertSignedIn(10_001L);
    verify(response, never()).addCookie(any());
    verify(chain).doFilter(request, response);
  }

  /**
   * ... and one issued at the very time of it signs nobody in: its cookie is
   * cleared
   */
  @Test
  void aTokenIssuedAtTheTimeOfARevocationSignsItsUserInNoMore() throws Exception {
    holdRevocation(USERNAME, 10_000L);
    when(cookieTokenService.getIssueTime(TOKEN)).thenReturn(10_000L);

    filter.doFilter(request, response, chain);

    assertNotSignedIn();
    assertRememberMeCookieDeleted();
    verify(chain).doFilter(request, response);
  }

  /**
   * A revocation of another user's sessions does not count for this one
   */
  @Test
  void aRevocationOfAnotherUserDoesNotRefuseAToken() throws Exception {
    holdRevocation("mary", 10_000L);
    when(cookieTokenService.getIssueTime(TOKEN)).thenReturn(1_000L);
    when(authenticationProvider.authenticate(any())).thenReturn(authenticatedUser());

    filter.doFilter(request, response, chain);

    assertSignedIn(1_000L);
    verify(response, never()).addCookie(any());
  }

  /**
   * A revocation that cannot be read says nothing about the token: nobody is
   * signed in, and the cookie stays
   */
  @Test
  void aRevocationThatCannotBeReadSignsNobodyInAndKeepsTheToken() throws Exception {
    when(cookieTokenService.getIssueTime(TOKEN)).thenReturn(1_000L);
    when(cacheService.getCacheInstance(SessionRevocationStorage.USERS_CACHE_NAME)).thenThrow(new IllegalStateException("cache down"));

    filter.doFilter(request, response, chain);

    assertNotSignedIn();
    verify(response, never()).addCookie(any());
    verify(chain).doFilter(request, response);
  }

  /**
   * A session a token opened keeps the token's issue time, which is what the
   * guard of the identity filter reads at the session's next requests: a
   * revocation made at the time of the sign-in or after it ends it, one made
   * before does not
   */
  @Test
  void aSessionOpenedByATokenIsEndedByARevocationMadeAfterItsSignIn() throws Exception {
    when(authenticationProvider.authenticate(any())).thenReturn(authenticatedUser());
    when(cookieTokenService.getIssueTime(TOKEN)).thenReturn(10_000L);
    MockHttpSession httpSession = new MockHttpSession();
    MockHttpServletRequest httpRequest = new MockHttpServletRequest();
    httpRequest.setSession(httpSession);
    httpRequest.setCookies(new Cookie(LoginUtils.COOKIE_NAME, TOKEN));

    filter.doFilter(httpRequest, new MockHttpServletResponse(), chain);

    assertEquals(10_000L, SignInTimeUtils.getSignInTime(httpSession, USERNAME));
    httpRequest.setRemoteUser(USERNAME);
    try (MockedStatic<ServletContainerFactory> servletContainerFactory = mockStatic(ServletContainerFactory.class)) {
      servletContainerFactory.when(ServletContainerFactory::getServletContainer).thenReturn(mock(ServletContainer.class));
      holdRevocation(USERNAME, 9_999L);
      assertFalse(UserSessionGuard.isSignInRevoked(httpRequest, USERNAME, cacheService));
      holdRevocation(USERNAME, 10_000L);
      assertTrue(UserSessionGuard.isSignInRevoked(httpRequest, USERNAME, cacheService));
      holdRevocation(USERNAME, 10_001L);
      assertTrue(UserSessionGuard.isSignInRevoked(httpRequest, USERNAME, cacheService));
    }
  }

  /**
   * A token whose account is not found records its issue time under the login
   * the token holds
   */
  @Test
  void aSignInWhoseAccountIsNotFoundIsRecordedUnderTheLoginOfItsToken() throws Exception {
    when(authenticationProvider.authenticate(any())).thenReturn(authenticatedUser());
    when(cookieTokenService.getIssueTime(TOKEN)).thenReturn(1_000L);
    when(userHandler.findUserByName(USERNAME, UserStatus.ANY)).thenReturn(null);

    filter.doFilter(request, response, chain);

    verify(session).setAttribute(SignInTimeUtils.SIGN_IN_TIME_ATTRIBUTE, new SignInTime(USERNAME, 1_000L));
  }

  private void holdRevocation(String login, long changedAt) {
    usersCache.put(login, new SessionRevocation(changedAt, null));
  }

  /**
   * Nobody is signed in: the request stays anonymous, no session is created,
   * nothing is saved or recorded
   */
  private void assertNotSignedIn() throws Exception {
    verify(authenticationProvider, never()).authenticate(any());
    verify(securityContextRepository, never()).saveContext(any(), any(), any());
    verify(conversationRegistry, never()).register(any(), any());
    verify(request, never()).getSession();
    verify(session, never()).setAttribute(anyString(), any());
    assertNull(SecurityContextHolder.getContext().getAuthentication());
    assertNull(ConversationState.getCurrent());
  }

  private void assertSignedIn(long signInTime) throws Exception {
    assertNotNull(SecurityContextHolder.getContext().getAuthentication());
    verify(securityContextRepository).saveContext(any(), any(HttpServletRequest.class), any(HttpServletResponse.class));
    verify(session).setAttribute(SignInTimeUtils.SIGN_IN_TIME_ATTRIBUTE, new SignInTime(USERNAME, signInTime));
    assertNotNull(ConversationState.getCurrent());
  }

  private void assertRememberMeCookieDeleted() {
    ArgumentCaptor<Cookie> cookie = ArgumentCaptor.forClass(Cookie.class);
    verify(response).addCookie(cookie.capture());
    assertEquals(LoginUtils.COOKIE_NAME, cookie.getValue().getName());
    assertEquals(0, cookie.getValue().getMaxAge());
    // The path it was written at, whatever the context path of the webapp
    assertEquals("/", cookie.getValue().getPath());
  }

  private Authentication authenticatedUser() {
    List<GrantedAuthority> authorities = List.of(new SimpleGrantedAuthority("users"));
    return new PreAuthenticatedAuthenticationToken(new UserPrincipal(USERNAME), USERNAME, authorities);
  }

  private Authentication anonymous() {
    return new AnonymousAuthenticationToken(IdentityConstants.ANONIM,
                                            IdentityConstants.ANONIM,
                                            List.of(new SimpleGrantedAuthority("guests")));
  }

}
