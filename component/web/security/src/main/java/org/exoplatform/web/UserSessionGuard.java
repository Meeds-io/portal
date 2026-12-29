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

import java.io.IOException;
import java.util.LongSummaryStatistics;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

import jakarta.servlet.ServletException;
import jakarta.servlet.http.Cookie;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.http.HttpSession;

import org.gatein.wci.ServletContainerFactory;
import org.gatein.wci.session.SessionTaskVisitor;

import org.exoplatform.container.PortalContainer;
import org.exoplatform.container.component.ComponentRequestLifecycle;
import org.exoplatform.container.component.RequestLifeCycle;
import org.exoplatform.services.cache.CacheService;
import org.exoplatform.services.log.ExoLogger;
import org.exoplatform.services.log.Log;
import org.exoplatform.services.organization.OrganizationService;
import org.exoplatform.services.organization.User;
import org.exoplatform.services.organization.UserStatus;
import org.exoplatform.services.security.ConversationRegistry;
import org.exoplatform.services.security.ConversationState;
import org.exoplatform.services.security.IdentityConstants;
import org.exoplatform.services.security.web.HttpSessionStateKey;
import org.exoplatform.web.login.LoginUtils;

import io.meeds.portal.security.model.SignInTime;
import io.meeds.portal.security.util.SignInTimeUtils;
import io.meeds.web.security.model.SessionRevocation;
import io.meeds.web.security.model.SingleSignOnSignIn;
import io.meeds.web.security.storage.SessionRevocationStorage;

/**
 * Ends the session of a request that may no longer be served:
 * <ul>
 * <li>a session of a user that is disabled or no longer exists: the user is
 * read once, when the conversation is built. A change of the user makes every
 * node build its conversations again (ConversationRegistry invalidateUser), so
 * each node reads the user again at the next request.</li>
 * <li>a session signed in before its user's sessions were revoked
 * (SessionRevocationService), unless it is the kept one: checked at every
 * request, against the revocation the user may have. A revocation is held
 * until the cluster restarts; past the size of their cache an entry can be
 * evicted, a recent one included when no request has read it, and the
 * sessions it ended are then served again (SessionRevocationStorage).</li>
 * </ul>
 * Either way the sign-in is ended through the container logout, which
 * invalidates the session of every webapp under the browser's session id, the
 * request's own session being invalidated in any case. A request that is
 * served keeps its session and its attributes; the only attribute written is
 * the session's sign-in time, when none is recorded for its user yet.
 */
public final class UserSessionGuard {

  /**
   * The cookie the container's single sign-on valve signs a request in from:
   * the default name of Tomcat's valve (Constants.SINGLE_SIGN_ON_COOKIE in
   * org.apache.catalina.authenticator), which the distribution keeps by
   * declaring the valve with no cookie name in its server.xml
   */
  public static final String SINGLE_SIGN_ON_COOKIE = "JSESSIONIDSSO";

  /**
   * The value the container's single sign-on valve writes on the request's
   * single sign-on cookie when it finds no single sign-on under it (Tomcat's
   * SingleSignOn invoke), the cookie being then removed from the browser
   */
  public static final String UNRESOLVED_SINGLE_SIGN_ON = "REMOVE";

  private static final Log   LOG                   = ExoLogger.getLogger(UserSessionGuard.class);

  private UserSessionGuard() {
  }

  /**
   * @param request the current request
   * @param response the current response
   * @param state the conversation of the request
   * @param organizationService the organization service
   * @param conversationRegistry the conversation registry
   * @return true when the user is disabled or deleted: the session is ended
   *         and the response written, the caller stops the request
   * @throws IOException when the response cannot be written
   */
  public static boolean endSessionOfAGoneUser(HttpServletRequest request,
                                              HttpServletResponse response,
                                              ConversationState state,
                                              OrganizationService organizationService,
                                              ConversationRegistry conversationRegistry) throws IOException {
    if (state == null
        || state.getIdentity() == null
        || IdentityConstants.ANONIM.equals(state.getIdentity().getUserId())
        || state.getAttribute(CacheUserProfileFilter.USER_PROFILE) != null) {
      return false;
    }
    User user = findUser(organizationService, state.getIdentity().getUserId());
    if (user != null && user.isEnabled()) {
      state.setAttribute(CacheUserProfileFilter.USER_PROFILE, user);
      return false;
    }
    endSession(request, response, conversationRegistry);
    return true;
  }

  /**
   * Ends the session of a request signed in before its user's sessions were
   * revoked, unless it is the kept one, as {@link #isSignInRevoked} decides:
   * the session and the sign-in end ({@link #endSignIn}), the remember-me
   * cookie is cleared, and a page navigation is redirected to the portal root,
   * any other request answered 401.
   *
   * @param request the current request
   * @param response the current response
   * @param state the conversation of the request
   * @param conversationRegistry the conversation registry
   * @param cacheService the cache service, holding the revocations
   * @return true when the sign-in counts as made before its user's sessions
   *         were revoked: the session is ended and the response written, the
   *         caller stops the request
   * @throws IOException when the response cannot be written
   */
  public static boolean endRevokedSession(HttpServletRequest request,
                                          HttpServletResponse response,
                                          ConversationState state,
                                          ConversationRegistry conversationRegistry,
                                          CacheService cacheService) throws IOException {
    if (state == null
        || state.getIdentity() == null
        || IdentityConstants.ANONIM.equals(state.getIdentity().getUserId())
        || !isRevokedOrEnded(request, getStoredUsername(state), cacheService)) {
      return false;
    }
    endSession(request, response, conversationRegistry);
    return true;
  }

  /**
   * @return true when the sign-in is revoked, or when the request's own
   *         session ended meanwhile, by a request refused at the same time:
   *         its sign-in is ended, so refused. This is known here and not in
   *         {@link #isSignInRevoked}, whose other callers read "true" as "a
   *         revocation is held"
   */
  private static boolean isRevokedOrEnded(HttpServletRequest request, String storedUsername, CacheService cacheService) {
    try {
      return isSignInRevoked(request, storedUsername, cacheService);
    } catch (IllegalStateException _) {
      return true;
    }
  }

  /**
   * Tells whether the sign-in of a request counts as made before its user's
   * sessions were last revoked (SessionRevocationService), the session being
   * then no longer served. It writes no response and works with or without a
   * session of this webapp. Called at every signed-in request. A revocation is
   * held until the cluster restarts, or until the size of its cache lets it be
   * evicted (SessionRevocationStorage), so a user who changed a credential
   * since the start runs the decision at each request. Its cost:
   * <ul>
   * <li>with no revocation held: one read of a local cache and, when the
   * request has a session, one read of its sign-in attribute; plus, when the
   * request carries a single sign-on cookie, one read of a second local cache,
   * then a second read of that attribute when the single sign-on remembers a
   * sign-in of its user, else one read of the browser's sessions on this
   * node;</li>
   * <li>with a revocation held and the request's own session signed in after
   * it: the reads of the first item, but for the browser's sessions,
   * which are not read. The kept own session is the exception, whatever time
   * it records: it takes the path of the first item, and reads the browser's
   * sessions in the same case;</li>
   * <li>with a revocation held and no session of the request's own, whose
   * requested id is the kept one: the browser's sessions on this node are read
   * to tell whether a session of that id is alive. When one is, the request is
   * served as the kept session, and the sessions are read a second time when it
   * carries a single sign-on cookie and the single sign-on remembers no sign-in
   * of its user. When none is, the decision goes on as in the next item, which
   * reads them a second time;</li>
   * <li>otherwise: the browser's sessions on this node are read once, none when
   * the request carries no session id, and the request's session records the
   * time found when it is after the revocation, so that its next
   * requests need no such read.</li>
   * </ul>
   * A single sign-on's sign-in is written to the cache when it is first
   * remembered and when an earlier time of its user is found, and again once
   * an hour at most while the single sign-on is in use
   * (SessionRevocationStorage). In a cluster each write is synchronous: the
   * request that makes it waits until the other nodes hold the entry, once an
   * hour for each single sign-on in use.
   * <p>
   * A sign-in time counts only for the user it was recorded for, the login as
   * stored. The kept session is the request's own session when its id is the
   * kept one. A request with no session of its own is the kept session only
   * when the id it requests is the kept one and a session of that id is alive
   * on this node, in any webapp: the id of a session that ended is no more the
   * kept one than any other id. While a revocation is held, the request's
   * session being not the kept one, the time of the sign-in is, in this order:
   * <ul>
   * <li>the one the request's own session records for the user, when it is
   * after the revocation;</li>
   * <li>else the latest one recorded for the user on the browser's sessions on
   * this node, one per webapp under the same id: the request's own session,
   * else the session its id names. When it is after the revocation, the
   * request's session records it, if it holds no time of the user;</li>
   * <li>else, when the request carries a single sign-on cookie the container
   * resolved, the sign-in remembered for that single sign-on, which the
   * request's session then records; with none remembered the time is
   * unknown;</li>
   * <li>else, when the container signed the request in (it has a remote user)
   * and the request has no single sign-on, the current time, whatever its
   * session: a sign-in the container makes without a single sign-on counts
   * from that request, and is served when that time is after the revocation.
   * The session records it;</li>
   * <li>else the time is unknown.</li>
   * </ul>
   * An unknown time counts as made before the revocation, and so does a time
   * equal to it: a sign-in is served only when made after the change. With no
   * revocation held, or for the kept session, the request is served, and its
   * session, when it records no time for the user, records the sign-in
   * remembered for its single sign-on, else the current time.
   * <p>
   * A single sign-on remembers the earliest time recorded for its user on the
   * browser's sessions, whether a revocation is held or not: with none held,
   * the browser's sessions are read only when nothing is remembered, and an
   * earlier time of the request's own session replaces the one remembered. A
   * single sign-on cookie the container could not resolve, which its valve
   * rewrites to {@value #UNRESOLVED_SINGLE_SIGN_ON} on the request, counts as
   * absent.
   *
   * @param request the signed-in request
   * @param storedUsername the login of its user, as stored
   * @param cacheService the cache service, holding the revocations and the
   *          single sign-ons
   * @return true when a revocation is held for the user and the request's
   *         sign-in counts as made before it, the request's session not being
   *         the kept one
   */
  public static boolean isSignInRevoked(HttpServletRequest request, String storedUsername, CacheService cacheService) {
    SessionRevocationStorage storage = new SessionRevocationStorage(cacheService);
    HttpSession session = request.getSession(false);
    String sessionId = session == null ? request.getRequestedSessionId() : session.getId();
    String singleSignOnHash = getSingleSignOnHash(request);
    SessionRevocation revocation = storage.getUserRevocation(storedUsername);
    if (revocation == null || isKeptSession(revocation, session, sessionId)) {
      Long singleSignOnTime = singleSignOnHash == null ? null
                                                       : rememberSingleSignOn(storage,
                                                                              singleSignOnHash,
                                                                              storedUsername,
                                                                              sessionId,
                                                                              session);
      recordFirstSignIn(session, storedUsername, singleSignOnTime == null ? System.currentTimeMillis() : singleSignOnTime);
      return false;
    }
    Long sessionSignInTime = session == null ? null : SignInTimeUtils.getSignInTime(session, storedUsername);
    if (sessionSignInTime != null && sessionSignInTime > revocation.changedAt()) {
      // Signed in after the change: no other session is read
      if (singleSignOnHash != null) {
        storage.saveSingleSignOnSignIn(singleSignOnHash, new SignInTime(storedUsername, sessionSignInTime));
      }
      return false;
    }
    Long signInTime = getLatestSignInTime(sessionId, session, storedUsername);
    if (signInTime != null) {
      if (singleSignOnHash != null) {
        storage.saveSingleSignOnSignIn(singleSignOnHash, new SignInTime(storedUsername, signInTime));
      }
      if (signInTime <= revocation.changedAt()) {
        return true;
      }
      // Served on another webapp's session time: the request's session
      // records it, so that its next requests read no other session
      recordFirstSignIn(session, storedUsername, signInTime);
      return false;
    }
    if (singleSignOnHash != null) {
      SingleSignOnSignIn remembered = storage.getSingleSignOnSignIn(singleSignOnHash);
      if (remembered == null || !remembered.isOf(storedUsername)) {
        // Signed in from a single sign-on whose own sign-in is not known
        return true;
      }
      storage.saveSingleSignOnSignIn(singleSignOnHash, remembered, new SignInTime(storedUsername, remembered.time()));
      recordFirstSignIn(session, storedUsername, remembered.time());
      return remembered.time() <= revocation.changedAt();
    }
    if (request.getRemoteUser() != null) {
      // A sign-in the container makes without a single sign-on counts from this
      // request, made after the change only once the clock is past it
      long requestTime = System.currentTimeMillis();
      recordFirstSignIn(session, storedUsername, requestTime);
      return requestTime <= revocation.changedAt();
    }
    // Signed in by the webapp, at a time not known
    return true;
  }

  /**
   * @return true when the session is the kept one of the revocation: the id of
   *         the request's own session is the kept one, or, for a request with
   *         no session of its own, the id it requests is the kept one and a
   *         session of that id is alive on this node. That lookup is made on
   *         that branch only
   */
  private static boolean isKeptSession(SessionRevocation revocation, HttpSession session, String sessionId) {
    return sessionId != null
           && SessionRevocationStorage.hashSessionId(sessionId).equals(revocation.keptSessionHash())
           && (session != null || hasLiveSession(sessionId));
  }

  /**
   * @return true when a session of that id is alive in a webapp of this node:
   *         found, not invalidated and not past its maximum inactive interval
   */
  private static boolean hasLiveSession(String sessionId) {
    AtomicBoolean live = new AtomicBoolean();
    ServletContainerFactory.getServletContainer().visit(new SessionTaskVisitor(sessionId, session -> {
      if (isLive(session)) {
        live.set(true);
      }
      return true;
    }));
    return live.get();
  }

  private static boolean isLive(HttpSession session) {
    try {
      // Read first: it throws on an invalidated session
      long lastAccessedTime = session.getLastAccessedTime();
      int maxInactiveInterval = session.getMaxInactiveInterval();
      return maxInactiveInterval <= 0 || System.currentTimeMillis() - lastAccessedTime < TimeUnit.SECONDS.toMillis(maxInactiveInterval);
    } catch (IllegalStateException e) {
      // Invalidated meanwhile: no longer a session of the browser
      return false;
    }
  }

  /**
   * Tells whether a sign-in made at a known time counts as made before its
   * user's sessions were last revoked, for a sign-in no session records yet:
   * a remember-me token that is about to sign its user in counts from the time
   * it was issued. Only the revocation is read: no session is read or
   * written, and no response is written.
   *
   * @param storedUsername the login of the user, as stored
   * @param signInTime the time of the sign-in, in epoch milliseconds
   * @param cacheService the cache service, holding the revocations
   * @return true when a revocation is held for the user and the sign-in is
   *         before it or at its time: only a sign-in made after the change is
   *         served
   */
  public static boolean isSignInRevoked(String storedUsername, long signInTime, CacheService cacheService) {
    SessionRevocation revocation = new SessionRevocationStorage(cacheService).getUserRevocation(storedUsername);
    return revocation != null && signInTime <= revocation.changedAt();
  }

  /**
   * Ends a sign-in without writing the response, as {@link #endSignIn(HttpServletRequest, HttpServletResponse, ConversationRegistry)}
   * does with no response to hand to the container's logout, which the
   * Tomcat container does not use
   *
   * @param request the request whose sign-in ends
   * @param conversationRegistry the conversation registry
   */
  public static void endSignIn(HttpServletRequest request, ConversationRegistry conversationRegistry) {
    endSignIn(request, null, conversationRegistry);
  }

  /**
   * Ends a sign-in without writing the response, through the logout of the
   * container: each webapp holds its own session under the browser's session
   * id, and invalidating the request's own session leaves the others signed
   * in until a request reaches them. In a Spring Security webapp that session
   * holds the user Spring Security saved, which the single sign-on of the
   * container does not end. The logout invalidates the session of every
   * webapp, then logs the request out, which ends the sign-in shared by the
   * webapps.
   * <p>
   * The container logout is made for a request the container signed in (it has
   * a remote user) and finds the browser's sessions by the request's own
   * session: for a request with no session of this webapp, the container
   * logout finds nothing and only the request is logged out, and for a request
   * with no remote user it is not called; the own session, when there is one,
   * is invalidated in every case. The request is logged out again only when
   * the container logout left it signed in, a second logout of a request
   * already logged out making the container open a new session. The sessions
   * of the other webapps then end at their own next request, the guard
   * checking every one against the revocation.
   *
   * @param request the request whose sign-in ends
   * @param response the response of the request, handed to the container's
   *          logout, which writes nothing on it; null is accepted
   * @param conversationRegistry the conversation registry
   */
  public static void endSignIn(HttpServletRequest request,
                               HttpServletResponse response,
                               ConversationRegistry conversationRegistry) {
    HttpSession session = request.getSession(false);
    if (session != null) {
      conversationRegistry.unregister(new HttpSessionStateKey(session), false);
    }
    try {
      if (request.getRemoteUser() != null) {
        try {
          // The sessions of every webapp, the request's own included
          ServletContainerFactory.getServletContainer().logout(request, response);
        } catch (RuntimeException e) {
          // The sessions of the other webapps stay signed in until their next
          // request: the sign-in of this request still ends below
          LOG.warn("Cannot end the sessions of every webapp of a disabled, deleted or revoked user: {}", e.toString());
          LOG.debug("Container logout failure", e);
        }
      }
    } finally {
      // Whatever the container logout did, even when it failed with an error
      if (session != null) {
        try {
          session.invalidate();
        } catch (IllegalStateException _) {
          // Already ended by the logout
        }
      }
      if (request.getRemoteUser() != null) {
        try {
          request.logout();
        } catch (ServletException e) {
          LOG.debug("Cannot log out the request of a disabled, deleted or revoked user", e);
        }
      }
    }
  }

  /**
   * Ends the sign-in, clears the remember-me cookie, and redirects a page
   * navigation to the portal root or answers 401
   */
  private static void endSession(HttpServletRequest request,
                                 HttpServletResponse response,
                                 ConversationRegistry conversationRegistry) throws IOException {
    endSignIn(request, response, conversationRegistry);
    LoginUtils.clearRememberMeCookie(request, response);
    if (isPortalNavigation(request)) {
      response.sendRedirect(request.getContextPath() + "/");
    } else {
      response.sendError(HttpServletResponse.SC_UNAUTHORIZED);
    }
  }

  /**
   * @return the hash of the request's single sign-on cookie, the first one the
   *         request carries as the valve reads it, null when it carries none
   *         or one the container could not resolve
   */
  private static String getSingleSignOnHash(HttpServletRequest request) {
    Cookie[] cookies = request.getCookies();
    if (cookies != null) {
      for (Cookie cookie : cookies) {
        if (SINGLE_SIGN_ON_COOKIE.equals(cookie.getName())) {
          String value = cookie.getValue();
          return value == null || value.isEmpty() || UNRESOLVED_SINGLE_SIGN_ON.equals(value) ? null
                                                                                              : SessionRevocationStorage.hashSingleSignOnId(value);
        }
      }
    }
    return null;
  }

  /**
   * Makes the single sign-on remember the earliest sign-in time of the user on
   * the browser's sessions, reading them only when nothing is remembered for
   * the user: else the request's own session is the only one read.
   *
   * @return the sign-in time the single sign-on remembers for the user, null
   *         when none is known
   */
  private static Long rememberSingleSignOn(SessionRevocationStorage storage,
                                           String singleSignOnHash,
                                           String login,
                                           String sessionId,
                                           HttpSession session) {
    SingleSignOnSignIn remembered = storage.getSingleSignOnSignIn(singleSignOnHash);
    Long signInTime;
    if (remembered == null || !remembered.isOf(login)) {
      signInTime = getLatestSignInTime(sessionId, session, login);
    } else {
      Long sessionSignInTime = session == null ? null : SignInTimeUtils.getSignInTime(session, login);
      signInTime = sessionSignInTime != null && sessionSignInTime < remembered.time() ? sessionSignInTime : remembered.time();
    }
    if (signInTime != null) {
      storage.saveSingleSignOnSignIn(singleSignOnHash, remembered, new SignInTime(login, signInTime));
    }
    return signInTime;
  }

  /**
   * Records a sign-in time of the user on the session, unless one is recorded
   * for the user already
   */
  private static void recordFirstSignIn(HttpSession session, String login, long signInTime) {
    if (session != null && SignInTimeUtils.getSignInTime(session, login) == null) {
      SignInTimeUtils.recordSignIn(session, login, signInTime);
    }
  }

  /**
   * @return the latest sign-in time recorded for the user on the browser's
   *         sessions on this node, found under the session id, the request's
   *         own session included; null when none is recorded for the user. The
   *         sessions are only read.
   */
  private static Long getLatestSignInTime(String sessionId, HttpSession requestSession, String login) {
    LongSummaryStatistics signInTimes = new LongSummaryStatistics();
    if (sessionId != null) {
      ServletContainerFactory.getServletContainer()
                             .visit(new SessionTaskVisitor(sessionId, session -> readSignInTime(session, login, signInTimes)));
    }
    if (requestSession != null) {
      readSignInTime(requestSession, login, signInTimes);
    }
    return signInTimes.getCount() == 0 ? null : signInTimes.getMax();
  }

  private static boolean readSignInTime(HttpSession session, String login, LongSummaryStatistics signInTimes) {
    try {
      Long signInTime = SignInTimeUtils.getSignInTime(session, login);
      if (signInTime != null) {
        signInTimes.accept(signInTime);
      }
      return true;
    } catch (IllegalStateException e) {
      // Invalidated meanwhile: no longer one of the browser's sessions
      return false;
    }
  }

  /**
   * The revocations are filed under the login as stored: the user the
   * conversation was checked against when it carries it, else the login of
   * its identity
   */
  private static String getStoredUsername(ConversationState state) {
    return state.getAttribute(CacheUserProfileFilter.USER_PROFILE) instanceof User user ? user.getUserName()
                                                                                        : state.getIdentity().getUserId();
  }

  /**
   * Only a GET of the portal webapp is a page navigation redirected to the
   * portal root; any other request is answered with 401, the portal webapp's
   * own REST servlet included.
   */
  private static boolean isPortalNavigation(HttpServletRequest request) {
    return "GET".equalsIgnoreCase(request.getMethod())
           && ("/" + PortalContainer.getCurrentPortalContainerName()).equals(request.getContextPath())
           && !("/" + PortalContainer.getCurrentRestContextName()).equals(request.getServletPath());
  }

  private static User findUser(OrganizationService organizationService, String userId) {
    boolean begun = organizationService instanceof ComponentRequestLifecycle;
    if (begun) {
      RequestLifeCycle.begin((ComponentRequestLifecycle) organizationService);
    }
    try {
      return organizationService.getUserHandler().findUserByName(userId, UserStatus.ANY);
    } catch (Exception e) {
      throw new IllegalStateException("Cannot read the user " + userId, e);
    } finally {
      if (begun) {
        RequestLifeCycle.end();
      }
    }
  }

}
