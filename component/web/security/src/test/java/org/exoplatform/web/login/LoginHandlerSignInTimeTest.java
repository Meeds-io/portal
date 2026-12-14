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

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.lang.reflect.Field;
import java.util.HashMap;
import java.util.Map;

import org.gatein.wci.ServletContainer;
import org.gatein.wci.ServletContainerFactory;
import org.gatein.wci.authentication.AuthenticationException;
import org.gatein.wci.security.Credentials;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.mockito.MockedStatic;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.mock.web.MockHttpSession;

import jakarta.servlet.ServletContext;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

import org.exoplatform.container.PortalContainer;
import org.exoplatform.services.cache.CacheService;
import org.exoplatform.services.cache.ExoCache;
import org.exoplatform.services.cache.concurrent.ConcurrentFIFOExoCache;
import org.exoplatform.container.xml.InitParams;
import org.exoplatform.container.xml.ObjectParameter;
import org.exoplatform.container.xml.ValuesParam;
import org.exoplatform.services.listener.ListenerService;
import org.exoplatform.services.organization.OrganizationService;
import org.exoplatform.services.organization.User;
import org.exoplatform.services.organization.UserHandler;
import org.exoplatform.services.security.ConversationRegistry;
import org.exoplatform.services.security.ConversationState;
import org.exoplatform.services.security.Identity;
import org.exoplatform.web.CacheUserProfileFilter;
import org.exoplatform.web.ControllerContext;
import org.exoplatform.web.UserSessionGuard;
import org.exoplatform.web.login.recovery.PasswordRecoveryService;
import org.exoplatform.web.security.AuthenticationRegistry;
import org.exoplatform.web.security.hash.NoSaltedHashService;
import org.exoplatform.web.security.security.AbstractTokenService;
import org.exoplatform.web.security.security.CookieTokenService;
import org.exoplatform.web.security.sso.SSOHelper;

import io.meeds.portal.security.service.SecuritySettingService;
import io.meeds.portal.security.util.SignInTimeUtils;
import io.meeds.web.security.model.SessionRevocation;
import io.meeds.web.security.model.TokenData;
import io.meeds.web.security.storage.PortalTokenStorage;
import io.meeds.web.security.storage.SessionRevocationStorage;

/**
 * A password sign-in records its time on the session it signs in, the session
 * the request had before, and only that: an attribute stored while the
 * session was anonymous is still there once signed in.
 */
public class LoginHandlerSignInTimeTest {

  private static final String                ANONYMOUS_ATTRIBUTE = "addon.anonymousState";

  private MockedStatic<ServletContainerFactory> servletContainerFactory;

  private MockedStatic<AbstractTokenService>  tokenService;

  private ServletContainer                    servletContainer;

  private MockHttpServletRequest              request;

  private MockHttpServletResponse             response;

  private MockHttpSession                     session;

  private LoginHandler                        loginHandler;

  private ControllerContext                   context;

  private UserHandler                         userHandler;

  private User                                user;

  private CookieTokenService                  cookieTokenService;

  @Before
  public void setUp() throws Exception {
    servletContainer = mock(ServletContainer.class);
    servletContainerFactory = mockStatic(ServletContainerFactory.class);
    servletContainerFactory.when(ServletContainerFactory::getServletContainer).thenReturn(servletContainer);
    tokenService = mockStatic(AbstractTokenService.class);
    cookieTokenService = mock(CookieTokenService.class);
    tokenService.when(() -> AbstractTokenService.getInstance(CookieTokenService.class)).thenReturn(cookieTokenService);

    userHandler = mock(UserHandler.class);
    user = mock(User.class);
    when(user.getUserName()).thenReturn("john");
    when(userHandler.findUserByName("john")).thenReturn(user);
    OrganizationService organizationService = mock(OrganizationService.class);
    when(organizationService.getUserHandler()).thenReturn(userHandler);
    loginHandler = new LoginHandler(mock(PortalContainer.class),
                                    organizationService,
                                    mock(PasswordRecoveryService.class),
                                    mock(AuthenticationRegistry.class),
                                    null,
                                    null,
                                    mock(SecuritySettingService.class),
                                    null,
                                    mock(ListenerService.class),
                                    null,
                                    mock(SSOHelper.class),
                                    null);
    ServletContext servletContext = mock(ServletContext.class);
    when(servletContext.getContextPath()).thenReturn("/portal");
    Field servletContextField = LoginHandler.class.getDeclaredField("servletContext");
    servletContextField.setAccessible(true);
    servletContextField.set(loginHandler, servletContext);
    Field loginJspPathField = LoginHandler.class.getDeclaredField("loginJspPath");
    loginJspPathField.setAccessible(true);
    loginJspPathField.set(loginHandler, "/login.jsp");

    request = new MockHttpServletRequest("POST", "/portal/login");
    request.setContextPath("/portal");
    request.setParameter("username", "john");
    request.setParameter("password", "secret");
    session = new MockHttpSession();
    session.setAttribute(ANONYMOUS_ATTRIBUTE, "kept");
    request.setSession(session);
    response = new MockHttpServletResponse();
    context = mock(ControllerContext.class);
    when(context.getRequest()).thenReturn(request);
    when(context.getResponse()).thenReturn(response);
  }

  @After
  public void tearDown() {
    servletContainerFactory.close();
    tokenService.close();
  }

  /**
   * The sign-in time is taken before the container login: a revocation made
   * while the login runs ends the session
   */
  @Test
  public void testASignInRecordsItsTimeAndKeepsTheAnonymousSessionAttributes() throws Exception {
    String anonymousSessionId = session.getId();
    long[] loginStartedAt = new long[1];
    doAnswer(invocation -> {
      loginStartedAt[0] = System.currentTimeMillis();
      Thread.sleep(5);
      // The container signs the request in and gives its session a new id
      request.setRemoteUser("john");
      request.changeSessionId();
      return null;
    }).when(servletContainer).login(any(HttpServletRequest.class), any(HttpServletResponse.class), any(Credentials.class));

    long before = System.currentTimeMillis();
    loginHandler.execute(context);

    assertSame(session, request.getSession(false));
    assertFalse(session.isInvalid());
    assertFalse(anonymousSessionId.equals(session.getId()));
    assertEquals("kept", session.getAttribute(ANONYMOUS_ATTRIBUTE));
    Long signInTime = SignInTimeUtils.getSignInTime(session, "john");
    assertTrue(signInTime != null && signInTime >= before && signInTime <= loginStartedAt[0]);
    assertEquals("/portal", response.getRedirectedUrl());
  }

  /**
   * A login typed in another case than the account stores it, kept as typed
   * by a login that is case sensitive, records the sign-in under the stored
   * login: the guard serves the session signed in after the change
   */
  @Test
  public void testASignInTypedInAnotherCaseIsRecordedUnderTheStoredLoginAndServed() throws Exception {
    long changedAt = System.currentTimeMillis() - 1;
    when(userHandler.findUserByName("JOHN")).thenReturn(user);
    request.setParameter("username", "JOHN");
    // The session was opened by an earlier, anonymous request
    session.setNew(false);
    doAnswer(invocation -> {
      request.setRemoteUser("JOHN");
      return null;
    }).when(servletContainer).login(any(HttpServletRequest.class), any(HttpServletResponse.class), any(Credentials.class));

    loginHandler.execute(context);

    Long signInTime = SignInTimeUtils.getSignInTime(session, "john");
    assertTrue(signInTime != null && signInTime > changedAt);
    assertNull(SignInTimeUtils.getSignInTime(session, "JOHN"));
    ConversationState state = new ConversationState(new Identity("JOHN"));
    state.setAttribute(CacheUserProfileFilter.USER_PROFILE, user);
    assertFalse(UserSessionGuard.endRevokedSession(request,
                                                   response,
                                                   state,
                                                   mock(ConversationRegistry.class),
                                                   revokedAt("john", changedAt)));
    assertFalse(session.isInvalid());
  }

  /**
   * The remember-me token of a sign-in typed in another case than the account
   * stores it is issued under the stored login
   */
  @Test
  public void testTheRememberMeTokenOfASignInTypedInAnotherCaseIsIssuedUnderTheStoredLogin() throws Exception {
    when(userHandler.findUserByName("JOHN")).thenReturn(user);
    when(cookieTokenService.createToken(eq("john"), anyLong())).thenReturn("token");
    request.setParameter("username", "JOHN");
    request.setParameter(LoginUtils.COOKIE_NAME, "true");

    loginHandler.execute(context);

    verify(cookieTokenService).createToken(eq("john"), anyLong());
    assertEquals("token", response.getCookie(LoginUtils.COOKIE_NAME).getValue());
  }

  /**
   * The remember-me token of a sign-in is issued at the time the sign-in
   * started, as its session records it: a revocation of the user's sessions
   * stored while the container logs the user in, which deletes the tokens the
   * user held then, is after the token's issue time, so that every remember-me
   * check refuses it, whenever the token is created
   */
  @Test
  public void testTheRememberMeTokenOfASignInDuringARevocationIsRefusedByTheRememberMeCheck() throws Exception {
    CookieTokenService realTokenService = realCookieTokenService();
    tokenService.when(() -> AbstractTokenService.getInstance(CookieTokenService.class)).thenReturn(realTokenService);
    ExoCache<String, SessionRevocation> usersCache = new ConcurrentFIFOExoCache<>(SessionRevocationStorage.USERS_CACHE_NAME, 10);
    CacheService cacheService = mock(CacheService.class);
    when(cacheService.getCacheInstance(SessionRevocationStorage.USERS_CACHE_NAME)).thenReturn((ExoCache) usersCache); // NOSONAR
    request.setParameter(LoginUtils.COOKIE_NAME, "true");
    long[] revokedAt = new long[1];
    doAnswer(invocation -> {
      Thread.sleep(5);
      // The sessions of the user end while its login runs, and, the token
      // being created once the login returns, after the revocation
      revokedAt[0] = System.currentTimeMillis();
      usersCache.put("john", new SessionRevocation(revokedAt[0], null));
      Thread.sleep(5);
      request.setRemoteUser("john");
      return null;
    }).when(servletContainer).login(any(HttpServletRequest.class), any(HttpServletResponse.class), any(Credentials.class));

    loginHandler.execute(context);

    String token = response.getCookie(LoginUtils.COOKIE_NAME).getValue();
    Long issueTime = realTokenService.getIssueTime(token);
    assertEquals(SignInTimeUtils.getSignInTime(session, "john"), issueTime);
    assertTrue(issueTime < revokedAt[0]);
    assertTrue(UserSessionGuard.isSignInRevoked("john", issueTime, cacheService));
  }

  @Test
  public void testAFailedSignInRecordsNothing() throws Exception {
    doThrow(new AuthenticationException(new ServletException("login failed"))).when(servletContainer)
                                                                              .login(any(HttpServletRequest.class),
                                                                                     any(HttpServletResponse.class),
                                                                                     any(Credentials.class));

    loginHandler.execute(context);

    assertNull(SignInTimeUtils.getSignInTime(session, "john"));
    assertEquals("kept", session.getAttribute(ANONYMOUS_ATTRIBUTE));
  }

  /**
   * A token service on a store that keeps the tokens in memory, with the
   * validity of the tokens of the platform's tests
   */
  private CookieTokenService realCookieTokenService() throws Exception {
    Map<String, TokenData> tokens = new HashMap<>();
    PortalTokenStorage tokenStore = mock(PortalTokenStorage.class);
    doAnswer(invocation -> {
      TokenData data = invocation.getArgument(0);
      tokens.put(data.getTokenId(), data);
      return null;
    }).when(tokenStore).createToken(any(TokenData.class));
    when(tokenStore.getToken(anyString())).thenAnswer(invocation -> tokens.get(invocation.<String> getArgument(0)));
    InitParams initParams = new InitParams();
    ValuesParam configuration = new ValuesParam();
    configuration.setName("service.configuration");
    configuration.getValues().add("cookie-token");
    configuration.getValues().add("2");
    configuration.getValues().add("SECOND");
    initParams.addParameter(configuration);
    ObjectParameter hashService = new ObjectParameter();
    hashService.setName(CookieTokenService.HASH_SERVICE_INIT_PARAM);
    hashService.setObject(new NoSaltedHashService());
    initParams.addParameter(hashService);
    return new CookieTokenService(initParams, tokenStore);
  }

  private CacheService revokedAt(String username, long changedAt) {
    ExoCache<String, SessionRevocation> usersCache = new ConcurrentFIFOExoCache<>(SessionRevocationStorage.USERS_CACHE_NAME, 10);
    usersCache.put(username, new SessionRevocation(changedAt, null));
    CacheService cacheService = mock(CacheService.class);
    when(cacheService.getCacheInstance(SessionRevocationStorage.USERS_CACHE_NAME)).thenReturn((ExoCache) usersCache); // NOSONAR
    return cacheService;
  }

}
