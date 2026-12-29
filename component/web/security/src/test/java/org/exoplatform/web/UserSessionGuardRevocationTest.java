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
package org.exoplatform.web;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.nullable;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.util.ArrayList;
import java.util.List;

import org.gatein.wci.ServletContainer;
import org.gatein.wci.ServletContainerFactory;
import org.gatein.wci.ServletContainerVisitor;
import org.gatein.wci.WebApp;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.MockedStatic;

import jakarta.servlet.http.Cookie;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.http.HttpSession;

import org.exoplatform.container.PortalContainer;
import org.exoplatform.services.cache.CacheService;
import org.exoplatform.services.cache.ExoCache;
import org.exoplatform.services.cache.concurrent.ConcurrentFIFOExoCache;
import org.exoplatform.services.organization.User;
import org.exoplatform.services.security.ConversationRegistry;
import org.exoplatform.services.security.ConversationState;
import org.exoplatform.services.security.Identity;
import org.exoplatform.services.security.IdentityConstants;
import org.exoplatform.services.security.StateKey;

import io.meeds.portal.security.model.SignInTime;
import io.meeds.portal.security.util.SignInTimeUtils;
import io.meeds.web.security.model.SessionRevocation;
import io.meeds.web.security.model.SingleSignOnSignIn;
import io.meeds.web.security.storage.SessionRevocationStorage;

/**
 * A session signed in before its user's sessions were revoked is ended at its
 * next request, unless it is the kept one; a session signed in after is
 * served, and keeps its attributes. A sign-in time counts only for the user it
 * was recorded for. The sign-in time is the latest one recorded for the user
 * on the browser's sessions, one per webapp; else the one its single sign-on
 * remembers; else, for a request the container signed in without a single
 * sign-on, the current time. Any other time is unknown, and counts as before
 * the revocation.
 */
public class UserSessionGuardRevocationTest {

  private static final String                   SESSION_ID          = "session";

  private static final String                   SINGLE_SIGN_ON      = "sso-cookie-value";

  private static final String                   SINGLE_SIGN_ON_HASH = SessionRevocationStorage.hashSingleSignOnId(SINGLE_SIGN_ON);

  private static final long                     CHANGED_AT          = 1_000_000L;

  private HttpServletRequest                    request;

  private HttpServletResponse                   response;

  private HttpSession                           session;

  private ConversationRegistry                  conversationRegistry;

  private CacheService                          cacheService;

  private ExoCache<String, SessionRevocation>   usersCache;

  private ExoCache<String, SingleSignOnSignIn>  singleSignOnsCache;

  private ServletContainer                      servletContainer;

  private List<WebApp>                          webApps;

  private MockedStatic<PortalContainer>         portalContainer;

  private MockedStatic<ServletContainerFactory> servletContainerFactory;

  @Before
  public void setUp() {
    request = mock(HttpServletRequest.class);
    response = mock(HttpServletResponse.class);
    session = mock(HttpSession.class);
    when(session.getId()).thenReturn(SESSION_ID);
    when(request.getSession(false)).thenReturn(session);
    when(request.getContextPath()).thenReturn("/portal");
    when(request.getMethod()).thenReturn("GET");
    when(request.getRemoteUser()).thenReturn("john");
    portalContainer = mockStatic(PortalContainer.class);
    portalContainer.when(PortalContainer::getCurrentPortalContainerName).thenReturn("portal");
    portalContainer.when(PortalContainer::getCurrentRestContextName).thenReturn("rest");
    conversationRegistry = mock(ConversationRegistry.class);
    usersCache = new ConcurrentFIFOExoCache<>(SessionRevocationStorage.USERS_CACHE_NAME, 100);
    singleSignOnsCache = spy(new ConcurrentFIFOExoCache<String, SingleSignOnSignIn>(SessionRevocationStorage.SINGLE_SIGN_ONS_CACHE_NAME,
                                                                                    100));
    cacheService = mock(CacheService.class);
    when(cacheService.getCacheInstance(SessionRevocationStorage.USERS_CACHE_NAME)).thenReturn((ExoCache) usersCache); // NOSONAR
    when(cacheService.getCacheInstance(SessionRevocationStorage.SINGLE_SIGN_ONS_CACHE_NAME)).thenReturn((ExoCache) singleSignOnsCache); // NOSONAR
    webApps = new ArrayList<>();
    servletContainer = mock(ServletContainer.class);
    doAnswer(invocation -> {
      ServletContainerVisitor visitor = invocation.getArgument(0);
      webApps.forEach(visitor::accept);
      return null;
    }).when(servletContainer).visit(any(ServletContainerVisitor.class));
    servletContainerFactory = mockStatic(ServletContainerFactory.class);
    servletContainerFactory.when(ServletContainerFactory::getServletContainer).thenReturn(servletContainer);
  }

  @After
  public void tearDown() {
    portalContainer.close();
    servletContainerFactory.close();
  }

  /**
   * A user with no revocation is served at the cost of the cache read and one
   * attribute read: no session is visited, a recorded time is not written
   * again
   */
  @Test
  public void testAUserWithNoRevocationIsServedWithoutVisiting() throws Exception {
    onWebApp(session, CHANGED_AT - 1000);

    assertFalse(check(new ConversationState(new Identity("john"))));

    verify(servletContainer, never()).visit(any(ServletContainerVisitor.class));
    assertServed(session);
    assertNoTimeRecorded(session);
  }

  /**
   * The kept session, the one that made the change, is served whatever its
   * time
   */
  @Test
  public void testTheKeptSessionIsServed() throws Exception {
    revoke(SessionRevocationStorage.hashSessionId(SESSION_ID));
    onWebApp(session, CHANGED_AT - 1000);

    assertFalse(check(new ConversationState(new Identity("john"))));

    verify(servletContainer, never()).visit(any(ServletContainerVisitor.class));
    assertServed(session);
  }

  /**
   * A session signed in before the change is ended and the page navigation
   * redirected to the portal root
   */
  @Test
  public void testASessionSignedInBeforeTheChangeIsRefused() throws Exception {
    revoke(SessionRevocationStorage.hashSessionId("another-session"));
    onWebApp(session, CHANGED_AT - 1);

    assertTrue(check(new ConversationState(new Identity("john"))));

    assertEnded();
    verify(response).sendRedirect("/portal/");
  }

  /**
   * A session signed in after the change is served, whenever it was created:
   * the container keeps the session a sign-in starts from. Its own time
   * decides: no other session is read
   */
  @Test
  public void testASessionSignedInAfterTheChangeIsServed() throws Exception {
    revoke(null);
    onWebApp(session, CHANGED_AT + 1000);

    assertFalse(check(new ConversationState(new Identity("john"))));

    verify(servletContainer, never()).visit(any(ServletContainerVisitor.class));
    assertServed(session);
    assertNoTimeRecorded(session);
  }

  /**
   * ... and so is the session of a single sign-on, which then remembers its
   * time, still with no other session read
   */
  @Test
  public void testASessionOfASingleSignOnSignedInAfterTheChangeIsServedWithoutReadingTheOthers() throws Exception {
    revoke(null);
    singleSignOn();
    onWebApp(session, CHANGED_AT + 1000);

    assertFalse(check(new ConversationState(new Identity("john"))));

    verify(servletContainer, never()).visit(any(ServletContainerVisitor.class));
    assertServed(session);
    assertRemembered("john", CHANGED_AT + 1000);
  }

  /**
   * A session signed in at the time of the change is refused: only a session
   * signed in after it is served
   */
  @Test
  public void testASessionSignedInAtTheChangeIsRefused() throws Exception {
    revoke(null);
    onWebApp(session, CHANGED_AT);

    assertTrue(check(new ConversationState(new Identity("john"))));

    assertEnded();
    verify(response).sendRedirect("/portal/");
  }

  /**
   * The sign-in time recorded on the session of another webapp, the portal's,
   * counts for the session of this webapp, which records none and records
   * that one
   */
  @Test
  public void testASignInTimeOnAnotherWebappSessionIsUsed() throws Exception {
    revoke(null);
    onWebApp(session, null);
    HttpSession portalSession = onWebApp(mock(HttpSession.class), CHANGED_AT + 500);

    assertFalse(check(new ConversationState(new Identity("john"))));

    assertServed(session);
    assertServed(portalSession);
    verify(session).setAttribute(SignInTimeUtils.SIGN_IN_TIME_ATTRIBUTE, new SignInTime("john", CHANGED_AT + 500));
    assertNoTimeRecorded(portalSession);
  }

  /**
   * ... so that the next request of the session is served on its own time,
   * with no session of the browser visited
   */
  @Test
  public void testTheNextRequestOfASessionServedOnAnotherWebappSessionTimeVisitsNothing() throws Exception {
    revoke(null);
    onWebApp(session, null);
    onWebApp(mock(HttpSession.class), CHANGED_AT + 500);
    assertFalse(check(new ConversationState(new Identity("john"))));
    verify(servletContainer).visit(any(ServletContainerVisitor.class));
    // What the session recorded is what it holds at its next request
    ArgumentCaptor<Object> recorded = ArgumentCaptor.forClass(Object.class);
    verify(session).setAttribute(eq(SignInTimeUtils.SIGN_IN_TIME_ATTRIBUTE), recorded.capture());
    when(session.getAttribute(SignInTimeUtils.SIGN_IN_TIME_ATTRIBUTE)).thenReturn(recorded.getValue());
    clearInvocations(servletContainer);

    assertFalse(check(new ConversationState(new Identity("john"))));

    verify(servletContainer, never()).visit(any(ServletContainerVisitor.class));
    assertServed(session);
  }

  /**
   * A time found on another webapp's session before the change is not recorded:
   * the request is refused
   */
  @Test
  public void testASignInTimeBeforeTheChangeOnAnotherWebappSessionIsNotRecorded() throws Exception {
    revoke(null);
    onWebApp(session, null);
    onWebApp(mock(HttpSession.class), CHANGED_AT - 1);

    assertTrue(check(new ConversationState(new Identity("john"))));

    assertNoTimeRecorded(session);
  }

  /**
   * ... and so is a time found on another webapp's session at the time of the
   * change
   */
  @Test
  public void testASignInTimeAtTheChangeOnAnotherWebappSessionIsRefusedAndNotRecorded() throws Exception {
    revoke(null);
    onWebApp(session, null);
    onWebApp(mock(HttpSession.class), CHANGED_AT);

    assertTrue(check(new ConversationState(new Identity("john"))));

    assertEnded();
    assertNoTimeRecorded(session);
  }

  /**
   * A session another webapp creates for a browser signed in from a single
   * sign-on takes the time its portal session holds: served when it is after
   * the change, the single sign-on then remembering it
   */
  @Test
  public void testANewSessionInAnotherWebappUsesThePortalSessionTime() throws Exception {
    revoke(null);
    singleSignOn();
    when(session.isNew()).thenReturn(true);
    onWebApp(session, null);
    onWebApp(mock(HttpSession.class), CHANGED_AT + 500);

    assertFalse(check(new ConversationState(new Identity("john"))));

    assertServed(session);
    verify(session).setAttribute(SignInTimeUtils.SIGN_IN_TIME_ATTRIBUTE, new SignInTime("john", CHANGED_AT + 500));
    assertRemembered("john", CHANGED_AT + 500);
  }

  /**
   * ... and refused when the portal session's time is before the change
   */
  @Test
  public void testANewSessionInAnotherWebappIsRefusedByAnEarlierPortalSessionTime() throws Exception {
    revoke(null);
    singleSignOn();
    when(session.isNew()).thenReturn(true);
    onWebApp(session, null);
    onWebApp(mock(HttpSession.class), CHANGED_AT - 500);

    assertTrue(check(new ConversationState(new Identity("john"))));

    assertEnded();
  }

  /**
   * When several of the browser's sessions record a sign-in time, the latest
   * counts
   */
  @Test
  public void testTheLatestSignInTimeCounts() throws Exception {
    revoke(null);
    onWebApp(session, CHANGED_AT - 2000);
    onWebApp(mock(HttpSession.class), CHANGED_AT + 2000);

    assertFalse(check(new ConversationState(new Identity("john"))));

    verify(servletContainer).visit(any(ServletContainerVisitor.class));
    assertServed(session);
  }

  /**
   * A session created for a browser signed in from a single sign-on whose own
   * sign-in is not known, with no time recorded on any of the browser's
   * sessions, has an unknown sign-in time: refused while a revocation is held,
   * and given no time
   */
  @Test
  public void testANewSessionSignedInFromAnUnknownSingleSignOnIsRefusedWhileARevocationIsHeld() throws Exception {
    revoke(null);
    singleSignOn();
    when(session.isNew()).thenReturn(true);
    onWebApp(session, null);

    assertTrue(check(new ConversationState(new Identity("john"))));

    assertEnded();
    assertNoTimeRecorded(session);
  }

  /**
   * A session with no revocation held gets the current time and is served; a
   * later revocation then refuses it
   */
  @Test
  public void testANewSessionGetsTheCurrentTimeAndALaterRevocationRefusesIt() throws Exception {
    singleSignOn();
    when(session.isNew()).thenReturn(true);
    onWebApp(session, null);

    long before = System.currentTimeMillis();
    assertFalse(check(new ConversationState(new Identity("john"))));

    long recorded = assertTimeRecorded(session, before);
    assertServed(session);

    when(session.isNew()).thenReturn(false);
    when(session.getAttribute(SignInTimeUtils.SIGN_IN_TIME_ATTRIBUTE)).thenReturn(new SignInTime("john", recorded));
    usersCache.put("john", new SessionRevocation(recorded + 1, null));

    assertTrue(check(new ConversationState(new Identity("john"))));
    assertEnded();
  }

  /**
   * A session with no time, signed in from a single sign-on remembered as
   * signed in before the change, is refused
   */
  @Test
  public void testASessionWithNoTimeOfASingleSignOnSignedInBeforeTheChangeIsRefused() throws Exception {
    revoke(null);
    singleSignOn();
    remember("john", CHANGED_AT - 1000);
    onWebApp(session, null);

    assertTrue(check(new ConversationState(new Identity("john"))));

    assertEnded();
  }

  /**
   * A remembered single sign-on that gives the time of a session with no
   * time, while a revocation is held, is stored again when it was stored more
   * than the refresh time ago
   */
  @Test
  public void testARememberedSingleSignOnUsedWhileARevocationIsHeldIsStoredAgain() throws Exception {
    revoke(null);
    singleSignOn();
    long before = System.currentTimeMillis();
    remember("john", CHANGED_AT + 1000, before - SessionRevocationStorage.SINGLE_SIGN_ON_REFRESH_TIME - 1);
    onWebApp(session, null);

    assertFalse(check(new ConversationState(new Identity("john"))));

    ArgumentCaptor<SingleSignOnSignIn> stored = ArgumentCaptor.forClass(SingleSignOnSignIn.class);
    verify(singleSignOnsCache).put(eq(SINGLE_SIGN_ON_HASH), stored.capture());
    assertEquals(CHANGED_AT + 1000, stored.getValue().time());
    assertTrue(stored.getValue().storedAt() >= before);
    verify(session).setAttribute(SignInTimeUtils.SIGN_IN_TIME_ATTRIBUTE, new SignInTime("john", CHANGED_AT + 1000));
  }

  /**
   * ... and so is the same session when the single sign-on's sign-in is not
   * remembered
   */
  @Test
  public void testASessionWithNoTimeOfASingleSignOnNotRememberedIsRefused() throws Exception {
    revoke(null);
    singleSignOn();
    onWebApp(session, null);

    assertTrue(check(new ConversationState(new Identity("john"))));

    assertEnded();
    assertNoTimeRecorded(session);
  }

  /**
   * A session of another webapp, new, signed in from a single sign-on
   * remembered as signed in after the change, is served and records the
   * remembered time
   */
  @Test
  public void testANewSessionOfARememberedSingleSignOnSignedInAfterTheChangeIsServed() throws Exception {
    revoke(null);
    singleSignOn();
    remember("john", CHANGED_AT + 1);
    when(session.isNew()).thenReturn(true);
    onWebApp(session, null);

    assertFalse(check(new ConversationState(new Identity("john"))));

    assertServed(session);
    verify(session).setAttribute(SignInTimeUtils.SIGN_IN_TIME_ATTRIBUTE, new SignInTime("john", CHANGED_AT + 1));
  }

  /**
   * ... and refused when the single sign-on is remembered as signed in at the
   * time of the change
   */
  @Test
  public void testASessionOfARememberedSingleSignOnSignedInAtTheChangeIsRefused() throws Exception {
    revoke(null);
    singleSignOn();
    remember("john", CHANGED_AT);
    when(session.isNew()).thenReturn(true);
    onWebApp(session, null);

    assertTrue(check(new ConversationState(new Identity("john"))));

    assertEnded();
  }

  /**
   * A single sign-on remembered for another user tells nothing of this one's
   */
  @Test
  public void testASingleSignOnRememberedForAnotherUserIsUnknown() throws Exception {
    revoke(null);
    singleSignOn();
    remember("mary", CHANGED_AT + 1000);
    onWebApp(session, null);

    assertTrue(check(new ConversationState(new Identity("john"))));

    assertEnded();
  }

  /**
   * A sign-in time recorded for another user does not count for this one:
   * refused, and the single sign-on remembers nothing from it
   */
  @Test
  public void testTheSessionOfAnotherUserDoesNotCountForThisOne() throws Exception {
    revoke(null);
    singleSignOn();
    onWebApp(session, "mary", CHANGED_AT + 1000);

    assertTrue(check(new ConversationState(new Identity("john"))));

    assertEnded();
    verify(singleSignOnsCache, never()).put(anyString(), any());
  }

  /**
   * A request the container signs in with a new session and no single sign-on
   * is served while a revocation is held and its session gets the current
   * time; the single sign-on the sign-in starts then remembers it
   */
  @Test
  public void testASignInMadeByTheRequestIsServedAndItsSingleSignOnRemembersIt() throws Exception {
    revoke(null);
    when(session.isNew()).thenReturn(true);
    onWebApp(session, null);

    long before = System.currentTimeMillis();
    assertFalse(check(new ConversationState(new Identity("john"))));

    long recorded = assertTimeRecorded(session, before);
    assertServed(session);

    when(session.isNew()).thenReturn(false);
    when(session.getAttribute(SignInTimeUtils.SIGN_IN_TIME_ATTRIBUTE)).thenReturn(new SignInTime("john", recorded));
    singleSignOn();
    assertFalse(check(new ConversationState(new Identity("john"))));

    assertServed(session);
    assertRemembered("john", recorded);
  }

  /**
   * A sign-in the container makes without a single sign-on counts from that
   * request: served while a revocation is held, whatever the session, which
   * records the current time
   */
  @Test
  public void testASignInTheContainerMakesWithoutASingleSignOnCountsFromThatRequest() throws Exception {
    revoke(null);
    onWebApp(session, null);

    long before = System.currentTimeMillis();
    assertFalse(check(new ConversationState(new Identity("john"))));

    assertTimeRecorded(session, before);
    assertServed(session);
  }

  /**
   * ... and refused when the clock is not past the change: the guard reads the
   * clock itself, with no seam to fix it, so a revocation is held at the
   * clock's current millisecond and the request retried until the sign-in is
   * dated in that very millisecond. Each attempt is refused when its time is
   * at or before the change, served when after it
   */
  @Test
  public void testASignInTheContainerMakesInTheMillisecondOfTheChangeIsRefused() throws Exception {
    boolean atTheChange = false;
    for (int attempt = 0; attempt < 100_000 && !atTheChange; attempt++) {
      clearInvocations(session);
      long changedAt = System.currentTimeMillis();
      usersCache.put("john", new SessionRevocation(changedAt, null));

      boolean revoked = UserSessionGuard.isSignInRevoked(request, "john", cacheService);

      long signInTime = assertTimeRecorded(session, changedAt);
      assertEquals(signInTime <= changedAt, revoked);
      atTheChange = signInTime == changedAt;
    }
    assertTrue("The guard never read the clock in the millisecond of the change", atTheChange);
  }

  /**
   * ... and so is one made before a change another node dated with its clock,
   * which is ahead of this node's
   */
  @Test
  public void testASignInTheContainerMakesBeforeTheChangeOfANodeAheadIsRefused() throws Exception {
    usersCache.put("john", new SessionRevocation(System.currentTimeMillis() + 60_000L, null));
    onWebApp(session, null);

    assertTrue(check(new ConversationState(new Identity("john"))));

    assertEnded();
  }

  /**
   * An identity provider's answer posted from the same site joins the session
   * its request opened, not new, under the id the sign-in gives it, with no
   * single sign-on and no time: signed in now, served while a revocation is
   * held, and records the current time
   */
  @Test
  public void testASameSiteIdentityProviderSignInOnTheSessionItsRequestOpenedIsServed() throws Exception {
    revoke(null);
    when(session.isNew()).thenReturn(false);
    when(request.getRequestedSessionId()).thenReturn("session-before-the-sign-in");
    onWebApp(session, null);

    long before = System.currentTimeMillis();
    assertFalse(check(new ConversationState(new Identity("john"))));

    assertTimeRecorded(session, before);
    assertServed(session);
    verify(singleSignOnsCache, never()).put(anyString(), any());
  }

  /**
   * An HTTP Basic request still carrying the cookie of a single sign-on the
   * container could not resolve signs itself in: the cookie counts as absent,
   * the request is served as signed in now while a revocation is held, and no
   * single sign-on is read or remembered
   */
  @Test
  public void testABasicRequestWithAnUnresolvedSingleSignOnCookieIsServedAsSignedInNow() throws Exception {
    revoke(null);
    unresolvedSingleSignOn();
    when(session.isNew()).thenReturn(true);
    onWebApp(session, null);
    when(request.getAuthType()).thenReturn(HttpServletRequest.BASIC_AUTH);
    when(request.getHeader("Authorization")).thenReturn("Basic am9objpzZWNyZXQ=");

    long before = System.currentTimeMillis();
    assertFalse(check(new ConversationState(new Identity("john"))));

    assertTimeRecorded(session, before);
    assertServed(session);
    assertNothingRememberedUnderAnUnresolvedCookie();
  }

  /**
   * A request the container signs in, carrying the cookie of a single sign-on
   * it could not resolve, counts from that request as well
   */
  @Test
  public void testASessionWithAnUnresolvedSingleSignOnCookieIsServedAsSignedInNow() throws Exception {
    revoke(null);
    unresolvedSingleSignOn();
    onWebApp(session, null);

    long before = System.currentTimeMillis();
    assertFalse(check(new ConversationState(new Identity("john"))));

    assertTimeRecorded(session, before);
    assertServed(session);
    assertNothingRememberedUnderAnUnresolvedCookie();
  }

  /**
   * With no revocation held, the cookie of a single sign-on the container
   * could not resolve is not remembered either
   */
  @Test
  public void testAnUnresolvedSingleSignOnCookieIsNeverRemembered() throws Exception {
    unresolvedSingleSignOn();
    onWebApp(session, CHANGED_AT + 1000);

    assertFalse(check(new ConversationState(new Identity("john"))));

    verify(servletContainer, never()).visit(any(ServletContainerVisitor.class));
    assertNothingRememberedUnderAnUnresolvedCookie();
  }

  /**
   * An HTTP Basic request signed in from a single sign-on remembered as signed
   * in before the change is refused, whatever credentials it sends
   */
  @Test
  public void testABasicRequestOfASingleSignOnSignedInBeforeTheChangeIsRefused() throws Exception {
    revoke(null);
    singleSignOn();
    remember("john", CHANGED_AT - 1000);
    withoutLocalSession(null);
    when(request.getAuthType()).thenReturn(HttpServletRequest.BASIC_AUTH);
    when(request.getHeader("Authorization")).thenReturn("Basic am9objpib2d1cw==");

    assertTrue(check(new ConversationState(new Identity("john"))));

    assertSignInEndedWithoutLocalSession();
  }

  /**
   * An HTTP Basic request with no single sign-on and no session signed itself
   * in: served, with no session created and nothing recorded
   */
  @Test
  public void testABasicRequestWithoutSingleSignOnNorSessionIsServed() throws Exception {
    revoke(null);
    withoutLocalSession(null);
    when(request.getAuthType()).thenReturn(HttpServletRequest.BASIC_AUTH);
    when(request.getHeader("Authorization")).thenReturn("Basic am9objpzZWNyZXQ=");

    assertFalse(check(new ConversationState(new Identity("john"))));

    verify(request, never()).getSession();
    verify(request, never()).getSession(true);
    verify(request, never()).logout();
    verify(singleSignOnsCache, never()).put(anyString(), any());
  }

  /**
   * With no revocation held, a single sign-on with nothing remembered reads
   * the browser's sessions and remembers the time of its user
   */
  @Test
  public void testASingleSignOnIsRememberedWithNoRevocationHeld() throws Exception {
    singleSignOn();
    onWebApp(session, CHANGED_AT + 1000);

    assertFalse(check(new ConversationState(new Identity("john"))));

    verify(servletContainer).visit(any(ServletContainerVisitor.class));
    assertRemembered("john", CHANGED_AT + 1000);
    verify(singleSignOnsCache).put(eq(SINGLE_SIGN_ON_HASH), any());
    verify(singleSignOnsCache, never()).put(eq(SINGLE_SIGN_ON), any());
  }

  /**
   * With no revocation held, a single sign-on remembered as early as the
   * request's session costs one cache read: no session is visited, nothing is
   * stored
   */
  @Test
  public void testARememberedSingleSignOnIsNotReadAgainWithNoRevocationHeld() throws Exception {
    singleSignOn();
    remember("john", CHANGED_AT);
    onWebApp(session, CHANGED_AT + 1000);

    assertFalse(check(new ConversationState(new Identity("john"))));

    verify(servletContainer, never()).visit(any(ServletContainerVisitor.class));
    verify(singleSignOnsCache, never()).put(anyString(), any());
    assertRemembered("john", CHANGED_AT);
  }

  /**
   * With no revocation held, a single sign-on used more than the refresh time
   * after it was stored is stored again, unchanged, still with no session
   * visited
   */
  @Test
  public void testASingleSignOnUsedLongAfterItWasStoredIsStoredAgain() throws Exception {
    singleSignOn();
    long before = System.currentTimeMillis();
    remember("john", CHANGED_AT, before - SessionRevocationStorage.SINGLE_SIGN_ON_REFRESH_TIME - 1);
    onWebApp(session, CHANGED_AT + 1000);

    assertFalse(check(new ConversationState(new Identity("john"))));

    verify(servletContainer, never()).visit(any(ServletContainerVisitor.class));
    ArgumentCaptor<SingleSignOnSignIn> stored = ArgumentCaptor.forClass(SingleSignOnSignIn.class);
    verify(singleSignOnsCache).put(eq(SINGLE_SIGN_ON_HASH), stored.capture());
    assertEquals("john", stored.getValue().login());
    assertEquals(CHANGED_AT, stored.getValue().time());
    assertTrue(stored.getValue().storedAt() >= before);
  }

  /**
   * With no revocation held, a session with no time of a browser whose single
   * sign-on is remembered records the remembered time, not the current one
   */
  @Test
  public void testWithNoRevocationASessionWithNoTimeRecordsTheRememberedTime() throws Exception {
    singleSignOn();
    remember("john", CHANGED_AT);
    when(session.isNew()).thenReturn(true);
    onWebApp(session, null);

    assertFalse(check(new ConversationState(new Identity("john"))));

    verify(servletContainer, never()).visit(any(ServletContainerVisitor.class));
    verify(session).setAttribute(SignInTimeUtils.SIGN_IN_TIME_ATTRIBUTE, new SignInTime("john", CHANGED_AT));
    assertServed(session);
  }

  /**
   * ... and an earlier time of the request's session replaces the one
   * remembered, still with no session visited
   */
  @Test
  public void testAnEarlierTimeOfTheRequestSessionIsRemembered() throws Exception {
    singleSignOn();
    remember("john", CHANGED_AT);
    onWebApp(session, CHANGED_AT - 1000);

    assertFalse(check(new ConversationState(new Identity("john"))));

    verify(servletContainer, never()).visit(any(ServletContainerVisitor.class));
    assertRemembered("john", CHANGED_AT - 1000);
  }

  /**
   * While a revocation is held, the time the decision reads is remembered when
   * earlier than the one remembered, and the earlier one stays otherwise
   */
  @Test
  public void testTheEarliestTimeIsRememberedWhileARevocationIsHeld() throws Exception {
    revoke(null);
    singleSignOn();
    remember("john", CHANGED_AT + 1000);
    onWebApp(session, CHANGED_AT + 2000);

    assertFalse(check(new ConversationState(new Identity("john"))));
    verify(singleSignOnsCache, never()).put(anyString(), any());
    assertRemembered("john", CHANGED_AT + 1000);

    remember("john", CHANGED_AT + 3000);
    assertFalse(check(new ConversationState(new Identity("john"))));
    assertRemembered("john", CHANGED_AT + 2000);
  }

  /**
   * A recorded time is never written again, a revocation held or not
   */
  @Test
  public void testARecordedTimeIsNeverOverwritten() throws Exception {
    onWebApp(session, CHANGED_AT + 1000);
    assertFalse(check(new ConversationState(new Identity("john"))));

    revoke(SessionRevocationStorage.hashSessionId(SESSION_ID));
    assertFalse(check(new ConversationState(new Identity("john"))));

    revoke(null);
    assertFalse(check(new ConversationState(new Identity("john"))));

    assertNoTimeRecorded(session);
  }

  /**
   * A request with no session of this webapp takes the time of the session
   * its requested id names in another webapp: served when it is after the
   * change
   */
  @Test
  public void testARequestWithoutSessionIsServedByTheTimeOfTheSessionItsIdNames() throws Exception {
    revoke(null);
    withoutLocalSession(SESSION_ID);
    HttpSession portalSession = onWebApp(mock(HttpSession.class), CHANGED_AT + 500);

    assertFalse(check(new ConversationState(new Identity("john"))));

    assertServed(portalSession);
    assertNoTimeRecorded(portalSession);
  }

  /**
   * ... and refused when that time is before the change
   */
  @Test
  public void testARequestWithoutSessionIsRefusedByTheTimeOfTheSessionItsIdNames() throws Exception {
    revoke(null);
    withoutLocalSession(SESSION_ID);
    onWebApp(mock(HttpSession.class), CHANGED_AT - 500);

    assertTrue(check(new ConversationState(new Identity("john"))));

    assertSignInEndedWithoutLocalSession();
  }

  /**
   * A request with no session of this webapp, signed in from a single sign-on
   * whose sign-in is not known, its requested id naming sessions that hold no
   * time, has an unknown sign-in time
   */
  @Test
  public void testARequestWithoutSessionOfAnUnknownSingleSignOnIsRefused() throws Exception {
    revoke(null);
    singleSignOn();
    withoutLocalSession(SESSION_ID);
    HttpSession portalSession = onWebApp(mock(HttpSession.class), null);

    assertTrue(check(new ConversationState(new Identity("john"))));

    assertSignInEndedWithoutLocalSession();
    assertNoTimeRecorded(portalSession);
  }

  /**
   * A request with neither a session nor a requested id, signed in from a
   * single sign-on whose sign-in is not known: refused while a revocation is
   * held, served otherwise
   */
  @Test
  public void testARequestWithoutSessionNorRequestedIdOfAnUnknownSingleSignOnIsRefusedWhileARevocationIsHeld() throws Exception {
    singleSignOn();
    withoutLocalSession(null);

    assertFalse(check(new ConversationState(new Identity("john"))));
    verify(request, never()).logout();

    revoke(null);
    assertTrue(check(new ConversationState(new Identity("john"))));
    assertSignInEndedWithoutLocalSession();
  }

  /**
   * A request with no session of this webapp whose requested id is the kept
   * one is served while a session of that id is alive in another webapp
   */
  @Test
  public void testTheKeptSessionOfARequestWithoutSessionIsServedWhileASessionOfThatIdIsAliveInAnotherWebapp() throws Exception {
    revoke(SessionRevocationStorage.hashSessionId(SESSION_ID));
    singleSignOn();
    withoutLocalSession(SESSION_ID);
    HttpSession siblingSession = onWebApp(mock(HttpSession.class), null);

    assertFalse(check(new ConversationState(new Identity("john"))));

    verify(request, never()).logout();
    assertServed(siblingSession);
  }

  /**
   * ... and is refused once no session of that id is alive anywhere on the
   * node, its browser holding a single sign-on signed in before the change
   */
  @Test
  public void testTheKeptIdOfARequestWithoutSessionIsRefusedOnceNoSessionOfThatIdIsAlive() throws Exception {
    revoke(SessionRevocationStorage.hashSessionId(SESSION_ID));
    singleSignOn();
    remember("john", CHANGED_AT - 1000);
    withoutLocalSession(SESSION_ID);

    assertTrue(check(new ConversationState(new Identity("john"))));

    assertSignInEndedWithoutLocalSession();
  }

  /**
   * A session of that id that was invalidated, or is past its maximum inactive
   * interval, is not alive; one within it is
   */
  @Test
  public void testTheKeptIdOfARequestWithoutSessionIsRefusedWhenTheSessionOfThatIdWasInvalidated() throws Exception {
    revoke(SessionRevocationStorage.hashSessionId(SESSION_ID));
    singleSignOn();
    remember("john", CHANGED_AT - 1000);
    withoutLocalSession(SESSION_ID);
    HttpSession invalidated = mock(HttpSession.class);
    when(invalidated.getLastAccessedTime()).thenThrow(new IllegalStateException("invalidated"));
    onWebApp(invalidated, null);

    assertTrue(check(new ConversationState(new Identity("john"))));

    assertSignInEndedWithoutLocalSession();
  }

  @Test
  public void testTheKeptIdOfARequestWithoutSessionIsRefusedWhenTheSessionOfThatIdIsPastItsMaximumInactiveInterval() throws Exception {
    revoke(SessionRevocationStorage.hashSessionId(SESSION_ID));
    singleSignOn();
    remember("john", CHANGED_AT - 1000);
    withoutLocalSession(SESSION_ID);
    HttpSession idle = mock(HttpSession.class);
    when(idle.getMaxInactiveInterval()).thenReturn(60);
    when(idle.getLastAccessedTime()).thenReturn(System.currentTimeMillis() - 120_000L);
    onWebApp(idle, null);

    assertTrue(check(new ConversationState(new Identity("john"))));

    assertSignInEndedWithoutLocalSession();
  }

  @Test
  public void testTheKeptIdOfARequestWithoutSessionIsServedWhileTheSessionOfThatIdIsWithinItsMaximumInactiveInterval() throws Exception {
    revoke(SessionRevocationStorage.hashSessionId(SESSION_ID));
    singleSignOn();
    withoutLocalSession(SESSION_ID);
    HttpSession active = mock(HttpSession.class);
    when(active.getMaxInactiveInterval()).thenReturn(60);
    when(active.getLastAccessedTime()).thenReturn(System.currentTimeMillis() - 10_000L);
    onWebApp(active, null);

    assertFalse(check(new ConversationState(new Identity("john"))));

    verify(request, never()).logout();
  }

  /**
   * No lookup is made for a request with no session when no revocation is
   * held, nor when the id it requests is not the kept one
   */
  @Test
  public void testARequestWithoutSessionLooksUpNoSessionUnlessItsRequestedIdIsTheKeptOne() throws Exception {
    withoutLocalSession(SESSION_ID);
    assertFalse(check(new ConversationState(new Identity("john"))));
    verify(servletContainer, never()).visit(any(ServletContainerVisitor.class));

    revoke(SessionRevocationStorage.hashSessionId("another-session"));
    onWebApp(mock(HttpSession.class), null);
    check(new ConversationState(new Identity("john")));
    // The one visit is the read of the browser's sessions, not a lookup of a kept session
    verify(servletContainer).visit(any(ServletContainerVisitor.class));
  }

  /**
   * A session invalidated while the browser's sessions are read is skipped
   */
  @Test
  public void testASessionInvalidatedMeanwhileIsSkipped() throws Exception {
    revoke(null);
    HttpSession invalidated = mock(HttpSession.class);
    when(invalidated.getAttribute(anyString())).thenThrow(new IllegalStateException("invalidated"));
    WebApp webApp = mock(WebApp.class);
    when(webApp.getHttpSession(SESSION_ID)).thenReturn(invalidated);
    webApps.add(webApp);
    onWebApp(session, CHANGED_AT + 1000);

    assertFalse(check(new ConversationState(new Identity("john"))));
  }

  /**
   * The revocation is read under the login as stored, the one of the user the
   * conversation was checked against, which the identity may spell otherwise
   */
  @Test
  public void testTheRevocationIsReadUnderTheStoredLogin() throws Exception {
    revoke(null);
    onWebApp(session, CHANGED_AT - 1000);
    User user = mock(User.class);
    when(user.getUserName()).thenReturn("john");
    ConversationState state = new ConversationState(new Identity("John"));
    state.setAttribute(CacheUserProfileFilter.USER_PROFILE, user);

    assertTrue(check(state));
  }

  /**
   * An anonymous request is not checked
   */
  @Test
  public void testAnAnonymousRequestIsNotChecked() throws Exception {
    revoke(null);
    onWebApp(session, CHANGED_AT - 1000);

    assertFalse(check(new ConversationState(new Identity(IdentityConstants.ANONIM))));
    assertFalse(check(null));

    verify(servletContainer, never()).visit(any(ServletContainerVisitor.class));
    verify(session, never()).invalidate();
    assertNoTimeRecorded(session);
  }

  /**
   * The decision writes no response, so that a caller answers as it needs
   */
  @Test
  public void testTheDecisionWritesNoResponse() throws Exception {
    revoke(null);
    onWebApp(session, CHANGED_AT - 1000);

    assertTrue(UserSessionGuard.isSignInRevoked(request, "john", cacheService));

    verifyNoInteractions(response);
    verify(session, never()).invalidate();
  }

  /**
   * Ending a sign-in invalidates the request's session, when it has one, and
   * logs the request out, writing no response
   */
  @Test
  public void testEndSignInEndsTheSessionAndTheSignIn() throws Exception {
    UserSessionGuard.endSignIn(request, response, conversationRegistry);

    verify(conversationRegistry).unregister(any(StateKey.class), eq(false));
    verify(session).invalidate();
    verify(request).logout();
    verifyNoInteractions(response);

    when(request.getSession(false)).thenReturn(null);
    UserSessionGuard.endSignIn(request, response, conversationRegistry);
    verify(request, org.mockito.Mockito.times(2)).logout();
  }

  /**
   * The sign-in ends through the container's logout, which invalidates the
   * session of every webapp: each holds its own, signed in, and would answer
   * the next request of its webapp as the revoked user
   */
  @Test
  public void testEndSignInLogsOutTheSessionsOfEveryWebapp() throws Exception {
    // The container's logout ended the request's own session already
    doThrow(new IllegalStateException("Session already invalidated")).when(session).invalidate();

    UserSessionGuard.endSignIn(request, response, conversationRegistry);

    verify(servletContainer).logout(request, response);
    verify(conversationRegistry).unregister(any(StateKey.class), eq(false));
    verify(request).logout();
    verifyNoInteractions(response);
  }

  /**
   * A request the container did not sign in has no sign-in to log out, which
   * the container's logout refuses; its session still ends
   */
  @Test
  public void testEndSignInWithNoRemoteUserEndsOnlyTheSession() {
    when(request.getRemoteUser()).thenReturn(null);

    UserSessionGuard.endSignIn(request, response, conversationRegistry);

    verify(servletContainer, never()).logout(any(), any());
    verify(session).invalidate();
  }

  /**
   * A failure of the container's logout does not keep the session of the
   * request from ending: pins the catch of the failure, the container logout
   * being no part of the old behaviour
   */
  @Test
  public void testEndSignInEndsTheSessionWhenTheContainerLogoutFails() throws Exception {
    doThrow(new IllegalArgumentException("Class loader switch failed")).when(servletContainer).logout(request, response);

    UserSessionGuard.endSignIn(request, response, conversationRegistry);

    verify(conversationRegistry).unregister(any(StateKey.class), eq(false));
    verify(session).invalidate();
    verify(request).logout();
  }

  /**
   * An error of the container's logout, such as a class that a webapp's
   * class loader cannot load, still ends the session and the sign-in of the
   * request, before it reaches the caller
   */
  @Test
  public void testEndSignInEndsTheSessionWhenTheContainerLogoutFailsWithAnError() throws Exception {
    doThrow(new NoClassDefFoundError("webapp class")).when(servletContainer).logout(request, response);

    assertThrows(NoClassDefFoundError.class, () -> UserSessionGuard.endSignIn(request, response, conversationRegistry));

    verify(session).invalidate();
    verify(request).logout();
  }

  /**
   * The container's logout logs the request out: logging it out again would
   * make the container open a new session and a new single sign-on, so the
   * sessions of the other webapps end and the request is logged out once
   */
  @Test
  public void testEndSignInDoesNotLogTheRequestOutTwice() throws Exception {
    HttpSession otherWebApp = mock(HttpSession.class);
    doAnswer(invocation -> {
      // What the container does: ends the session of every webapp, then
      // logs the request out
      otherWebApp.invalidate();
      session.invalidate();
      when(request.getRemoteUser()).thenReturn(null);
      return null;
    }).when(servletContainer).logout(request, response);

    UserSessionGuard.endSignIn(request, response, conversationRegistry);

    verify(otherWebApp).invalidate();
    verify(request, never()).logout();
  }

  /**
   * The method with no response hands none to the container's logout
   */
  @Test
  public void testEndSignInWithNoResponseLogsOutWithNone() {
    UserSessionGuard.endSignIn(request, conversationRegistry);

    verify(servletContainer).logout(request, null);
    verify(session).invalidate();
  }

  /**
   * A request refused at the same time ended the sessions of every webapp:
   * the request's own session, ended meanwhile, is a sign-in ended, so
   * refused, and no error reaches the filter
   */
  @Test
  public void testASessionEndedMeanwhileIsRefused() throws Exception {
    revoke(null);
    when(request.getMethod()).thenReturn("POST");
    when(session.getAttribute(SignInTimeUtils.SIGN_IN_TIME_ATTRIBUTE)).thenThrow(new IllegalStateException("Session invalidated"));

    assertTrue(check(new ConversationState(new Identity("john"))));

    verify(response).sendError(HttpServletResponse.SC_UNAUTHORIZED);
  }

  /**
   * The decision itself keeps its meaning: it reports the error, and does not
   * answer that a revocation is held
   */
  @Test(expected = IllegalStateException.class)
  public void testASessionEndedMeanwhileIsNotARevocationHeld() {
    revoke(null);
    when(session.getAttribute(SignInTimeUtils.SIGN_IN_TIME_ATTRIBUTE)).thenThrow(new IllegalStateException("Session invalidated"));

    UserSessionGuard.isSignInRevoked(request, "john", cacheService);
  }

  /**
   * A revoked session met by a request ends through the container logout,
   * given the response of the request, and the request is refused
   */
  @Test
  public void testARevokedSessionEndsInEveryWebappAndTheRequestIsRefused() throws Exception {
    revoke(null);
    onWebApp(session, CHANGED_AT - 1);
    when(request.getMethod()).thenReturn("POST");

    assertTrue(check(new ConversationState(new Identity("john"))));

    verify(servletContainer).logout(request, response);
    verify(session).invalidate();
    verify(request).logout();
    verify(response).sendError(HttpServletResponse.SC_UNAUTHORIZED);
  }

  /**
   * The kept session gets the current time when it has none, as any session
   * at its first signed-in request
   */
  @Test
  public void testTheKeptSessionWithNoTimeGetsTheCurrentTime() throws Exception {
    revoke(SessionRevocationStorage.hashSessionId(SESSION_ID));
    when(session.isNew()).thenReturn(true);
    onWebApp(session, null);

    long before = System.currentTimeMillis();
    assertFalse(check(new ConversationState(new Identity("john"))));

    assertTimeRecorded(session, before);
    assertServed(session);
  }

  /**
   * The request's own session gives its time when the container finds none
   * of the browser's sessions
   */
  @Test
  public void testTheRequestSessionTimeCountsWhenTheContainerFindsNone() throws Exception {
    revoke(null);
    when(session.isNew()).thenReturn(true);
    when(session.getAttribute(SignInTimeUtils.SIGN_IN_TIME_ATTRIBUTE)).thenReturn(new SignInTime("john", CHANGED_AT + 1000));

    assertFalse(check(new ConversationState(new Identity("john"))));

    assertServed(session);
  }

  /**
   * A new session of a request the container did not sign in, its conversation
   * being set by the webapp, holds no time of the user: unknown, refused while
   * a revocation is held
   */
  @Test
  public void testANewSessionOfARequestTheContainerDidNotSignInIsRefusedWhileARevocationIsHeld() throws Exception {
    revoke(null);
    when(request.getRemoteUser()).thenReturn(null);
    when(session.isNew()).thenReturn(true);
    onWebApp(session, null);

    assertTrue(check(new ConversationState(new Identity("john"))));

    assertEnded(false);
  }

  /**
   * A sign-in made at a known time, which no session records yet, counts as
   * made before a held revocation when it is earlier than it or at its time,
   * and not when it is later
   */
  @Test
  public void testASignInAtAKnownTimeIsRevokedWhenAtOrBeforeTheHeldRevocation() throws Exception {
    revoke(null);

    assertTrue(UserSessionGuard.isSignInRevoked("john", CHANGED_AT - 1, cacheService));
    assertTrue(UserSessionGuard.isSignInRevoked("john", CHANGED_AT, cacheService));
    assertFalse(UserSessionGuard.isSignInRevoked("john", CHANGED_AT + 1, cacheService));
  }

  /**
   * ... with no revocation held for the user, or one held for another user,
   * it is not
   */
  @Test
  public void testASignInAtAKnownTimeIsNotRevokedWithNoRevocationHeldForItsUser() throws Exception {
    assertFalse(UserSessionGuard.isSignInRevoked("john", 0, cacheService));

    usersCache.put("mary", new SessionRevocation(CHANGED_AT, null));
    assertFalse(UserSessionGuard.isSignInRevoked("john", 0, cacheService));
    assertTrue(UserSessionGuard.isSignInRevoked("mary", 0, cacheService));
  }

  /**
   * The decision reads the revocation only: no session of the browser is
   * visited and no single sign-on is read or remembered
   */
  @Test
  public void testTheDecisionOnASignInAtAKnownTimeReadsNothingElse() throws Exception {
    revoke(null);

    assertTrue(UserSessionGuard.isSignInRevoked("john", CHANGED_AT - 1, cacheService));

    verify(servletContainer, never()).visit(any(ServletContainerVisitor.class));
    verify(singleSignOnsCache, never()).get(any());
    verify(singleSignOnsCache, never()).put(anyString(), any());
    verifyNoInteractions(request, response);
  }

  private boolean check(ConversationState state) throws Exception {
    return UserSessionGuard.endRevokedSession(request, response, state, conversationRegistry, cacheService);
  }

  private void revoke(String keptSessionHash) {
    usersCache.put("john", new SessionRevocation(CHANGED_AT, keptSessionHash));
  }

  private void singleSignOn() {
    when(request.getCookies()).thenReturn(new Cookie[] { new Cookie("other", "value"),
        new Cookie(UserSessionGuard.SINGLE_SIGN_ON_COOKIE, SINGLE_SIGN_ON) });
  }

  private void remember(String login, long signInTime) {
    remember(login, signInTime, System.currentTimeMillis());
  }

  private void remember(String login, long signInTime, long storedAt) {
    singleSignOnsCache.put(SINGLE_SIGN_ON_HASH, new SingleSignOnSignIn(login, signInTime, storedAt));
    clearInvocations(singleSignOnsCache);
  }

  /**
   * Makes the request carry a single sign-on cookie the container could not
   * resolve, as its valve rewrites it
   */
  private void unresolvedSingleSignOn() {
    when(request.getCookies()).thenReturn(new Cookie[] {
        new Cookie(UserSessionGuard.SINGLE_SIGN_ON_COOKIE, UserSessionGuard.UNRESOLVED_SINGLE_SIGN_ON) });
  }

  private void assertRemembered(String login, long signInTime) {
    SingleSignOnSignIn remembered = singleSignOnsCache.get(SINGLE_SIGN_ON_HASH);
    assertEquals(login, remembered == null ? null : remembered.login());
    assertEquals(signInTime, remembered.time());
  }

  private void assertNothingRememberedUnderAnUnresolvedCookie() {
    String unresolvedHash = SessionRevocationStorage.hashSingleSignOnId(UserSessionGuard.UNRESOLVED_SINGLE_SIGN_ON);
    verify(singleSignOnsCache, never()).get(unresolvedHash);
    verify(singleSignOnsCache, never()).put(eq(unresolvedHash), any());
    verify(singleSignOnsCache, never()).put(anyString(), any());
  }

  private void withoutLocalSession(String requestedSessionId) {
    when(request.getSession(false)).thenReturn(null);
    when(request.getRequestedSessionId()).thenReturn(requestedSessionId);
  }

  /**
   * Makes the session the browser's session of one more webapp, holding the
   * sign-in time of john given, or none
   */
  private HttpSession onWebApp(HttpSession webAppSession, Long signInTime) {
    return onWebApp(webAppSession, "john", signInTime);
  }

  private HttpSession onWebApp(HttpSession webAppSession, String login, Long signInTime) {
    when(webAppSession.getAttribute(SignInTimeUtils.SIGN_IN_TIME_ATTRIBUTE)).thenReturn(signInTime == null ? null
                                                                                                             : new SignInTime(login,
                                                                                                                              signInTime));
    WebApp webApp = mock(WebApp.class);
    when(webApp.getHttpSession(SESSION_ID)).thenReturn(webAppSession);
    webApps.add(webApp);
    return webAppSession;
  }

  private void assertEnded() throws Exception {
    assertEnded(true);
  }

  /**
   * @param loggedOut whether the request was logged out: only a request the
   *          container signed in is, one with no remote user having no
   *          sign-in to end
   */
  private void assertEnded(boolean loggedOut) throws Exception {
    verify(conversationRegistry).unregister(any(StateKey.class), eq(false));
    verify(session).invalidate();
    verify(request, loggedOut ? times(1) : never()).logout();
    ArgumentCaptor<Cookie> cookie = ArgumentCaptor.forClass(Cookie.class);
    verify(response).addCookie(cookie.capture());
    assertEquals(0, cookie.getValue().getMaxAge());
  }

  private void assertSignInEndedWithoutLocalSession() throws Exception {
    verify(request).logout();
    verify(conversationRegistry, never()).unregister(any(StateKey.class), anyBoolean());
    ArgumentCaptor<Cookie> cookie = ArgumentCaptor.forClass(Cookie.class);
    verify(response).addCookie(cookie.capture());
    assertEquals(0, cookie.getValue().getMaxAge());
  }

  /**
   * A session that is served keeps every attribute: the only one ever written
   * is its sign-in time
   */
  private void assertServed(HttpSession servedSession) throws Exception {
    verify(servedSession, never()).invalidate();
    verify(servedSession, never()).setAttribute(argThat(name -> !SignInTimeUtils.SIGN_IN_TIME_ATTRIBUTE.equals(name)), any());
    verify(servedSession, never()).removeAttribute(nullable(String.class));
    verify(request, never()).logout();
    verify(response, never()).addCookie(any(Cookie.class));
  }

  private long assertTimeRecorded(HttpSession recordingSession, long before) {
    ArgumentCaptor<Object> recorded = ArgumentCaptor.forClass(Object.class);
    verify(recordingSession).setAttribute(eq(SignInTimeUtils.SIGN_IN_TIME_ATTRIBUTE), recorded.capture());
    SignInTime signInTime = (SignInTime) recorded.getValue();
    assertEquals("john", signInTime.login());
    assertTrue(signInTime.time() >= before && signInTime.time() <= System.currentTimeMillis());
    return signInTime.time();
  }

  private void assertNoTimeRecorded(HttpSession checkedSession) {
    verify(checkedSession, never()).setAttribute(eq(SignInTimeUtils.SIGN_IN_TIME_ATTRIBUTE), any());
  }

}
