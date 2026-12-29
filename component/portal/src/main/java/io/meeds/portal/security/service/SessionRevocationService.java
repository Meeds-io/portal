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
package io.meeds.portal.security.service;

/**
 * Ends the sessions of a user, all of them or all but one, on every node of a
 * cluster and in every webapp. Any feature that must end a user's other
 * sessions calls it, such as a change of the user's password or email: the
 * sessions opened with the former credentials stop being served, while the
 * browser of a user who changed their own credentials goes on.
 * <p>
 * Each session signed in before the call ends at its next request, which is
 * refused as the request of a disabled user is: the sign-in ends through the
 * container logout, which invalidates the session of every webapp, a page navigation is redirected to the portal
 * root and any other request is answered 401. The user's remember-me tokens
 * are deleted, and {@link #SESSIONS_REVOKED_EVENT} is broadcast so that the
 * features holding other credentials of the user (OAuth grants) end them too.
 * A session signed in after the call is served, the session it was signed in
 * from being opened before the call or after it. The time of the call and the
 * time of a sign-in are read on the clocks of the nodes that serve them: the
 * nodes' clocks are kept in sync (NTP), a drift between two nodes being the
 * margin by which a session signed in just before the call on one may be
 * served, or one signed in just after it refused.
 * <p>
 * The service is implemented in the web security module and registered in the
 * container at runtime by the Kernel-Spring bridge.
 */
public interface SessionRevocationService {

  /**
   * The event broadcast once a user's sessions are revoked, on the node that
   * revoked them: its source is the username, its data null
   */
  String SESSIONS_REVOKED_EVENT = "exo.portal.user.sessions.revoked";

  /**
   * Ends every session of the user signed in before the call except the kept
   * one, at its next request, on every node and in every webapp; deletes the user's remember-me tokens;
   * broadcasts {@link #SESSIONS_REVOKED_EVENT}.
   *
   * <p>
   * Whoever changes their own password or email keeps the session they made
   * the change from, whatever the screen: their own settings or the users
   * administration. A change made on another user's account keeps none of
   * that user's sessions.
   *
   * @param username the user's login as stored ({@code User#getUserName()})
   * @param keptSessionId the HTTP session id of the browser that goes on: the
   *          one the user changed their own password or email from; null or
   *          blank to end every session of the user
   * @throws IllegalArgumentException when the username is blank
   * @throws IllegalStateException when a step of the revocation failed: every
   *           step was attempted, the first failure is the cause
   */
  void revokeSessions(String username, String keptSessionId);

}
