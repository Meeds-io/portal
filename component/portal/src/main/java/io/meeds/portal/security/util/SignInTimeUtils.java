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
package io.meeds.portal.security.util;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpSession;

import io.meeds.portal.security.model.SignInTime;

/**
 * The time a session was signed in, which tells a session signed in after its
 * user's sessions were revoked (SessionRevocationService) from one signed in
 * before. The container keeps the session a sign-in starts from and changes
 * its id, so that session may have been created long before the sign-in.
 * <p>
 * The time is recorded with the login, as stored, of the user signed in, and
 * counts for that user only.
 */
public final class SignInTimeUtils {

  /**
   * The session attribute holding the {@link SignInTime} of the sign-in that
   * authenticated the session: the user's login and the time, in epoch
   * milliseconds
   */
  public static final String SIGN_IN_TIME_ATTRIBUTE = "io.meeds.portal.security.signInTime";

  private SignInTimeUtils() {
  }

  /**
   * Records the time of a sign-in on the session the sign-in leaves. A sign-in
   * whose time is not that of its own request calls it; a sign-in the
   * container makes with no single sign-on and no call counts from its request
   * (UserSessionGuard):
   * <ul>
   * <li>a password sign-in records the time taken before it called the
   * container login, so that a revocation made while the login ran ends the
   * session;</li>
   * <li>a remember-me sign-in records the time its token was issued, so that a
   * session opened with a token issued before a revocation is not served,
   * whichever node the token is used on and whenever its deletion reaches
   * it, and a later revocation ends the session. A token issued before a
   * revocation signs nobody in: the remember-me login module of the
   * container's login chain supplies no identity for it, and, where the
   * remember-me filter runs after the guard, as in the Spring webapps, that
   * filter checks the token's issue time before it signs the user in.</li>
   * </ul>
   * Only this attribute is written. The session is the one the request had
   * before the sign-in, which the container keeps, and every attribute it
   * holds stays, those an add-on stored while the session was anonymous
   * included; a session is created only when the request has none, and none is
   * ever invalidated or replaced.
   *
   * @param request the request the container just signed in
   * @param login the login of the user signed in, as stored
   * @param signInTime the time of the sign-in, in epoch milliseconds
   */
  public static void recordSignIn(HttpServletRequest request, String login, long signInTime) {
    recordSignIn(request.getSession(), login, signInTime);
  }

  /**
   * Records the time of a sign-in of the user on the session, in place of the
   * one recorded for any other user
   *
   * @param session an HTTP session
   * @param login the login of the user signed in, as stored
   * @param signInTime the time of the sign-in, in epoch milliseconds
   */
  public static void recordSignIn(HttpSession session, String login, long signInTime) {
    session.setAttribute(SIGN_IN_TIME_ATTRIBUTE, new SignInTime(login, signInTime));
  }

  /**
   * @param session an HTTP session
   * @param login the login of a user, as stored
   * @return the time, in epoch milliseconds, of the sign-in of that user
   *         recorded on the session, null when none was, or when the one
   *         recorded is another user's
   */
  public static Long getSignInTime(HttpSession session, String login) {
    return session.getAttribute(SIGN_IN_TIME_ATTRIBUTE) instanceof SignInTime signInTime && signInTime.isOf(login) ? signInTime.time()
                                                                                                                    : null;
  }

}
