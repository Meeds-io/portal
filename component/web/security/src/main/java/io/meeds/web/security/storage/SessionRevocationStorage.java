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
package io.meeds.web.security.storage;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.concurrent.TimeUnit;

import org.springframework.stereotype.Component;

import org.exoplatform.services.cache.CacheService;
import org.exoplatform.services.cache.ExoCache;

import io.meeds.portal.security.model.SignInTime;
import io.meeds.web.security.model.SessionRevocation;
import io.meeds.web.security.model.SingleSignOnSignIn;

/**
 * The last revocation of each user's sessions, and the sign-in of each single
 * sign-on browser, in caches no store backs: in a cluster they are replicated,
 * so that every node, a node that joins included, holds them. A kept session
 * is filed as the SHA-256 of its id, a single sign-on as the SHA-256 of its
 * cookie's value, never as the value itself.
 * <p>
 * Both caches are declared with no live time, and only their size bounds
 * them. The {@value #USERS_CACHE_NAME} cache holds one entry per account whose
 * password or email changed since the cluster started, and a revocation is
 * held until the cluster restarts, whatever the sessions of its user do
 * meanwhile. Past the cache's size an entry can be evicted, a recent one
 * included when no request has read it, after which the sessions it ended are
 * served again: the local cache (a FIFO, where a new write of an entry moves
 * it to the tail) drops the entry written first, and the clustered one
 * (Infinispan 16, a bounded container that admits entries by frequency)
 * can drop a new entry no request has read yet.
 * <p>
 * The sign-in of a single sign-on is the earliest sign-in time of its user
 * found on the browser's sessions. It is stored again when it is used and was
 * last stored more than {@link #SINGLE_SIGN_ON_REFRESH_TIME} ago: under the
 * local cache that keeps a used entry from being the oldest written; under the
 * clustered one, which admits by frequency, it protects no entry. Past the
 * cache's size an entry can be evicted, and the sign-in of its browser is then
 * unknown: it is stored again from the browser's sessions at the browser's
 * next request, and while a revocation is held a session of the browser that
 * holds no time is refused, which signs that browser in again.
 * <p>
 * The configuration of each cache, size included, is the one declared under
 * its name.
 */
@Component
public class SessionRevocationStorage {

  public static final String                        USERS_CACHE_NAME           = "portal.SessionRevocationUsers";

  public static final String                        SINGLE_SIGN_ONS_CACHE_NAME = "portal.SessionRevocationSingleSignOns";

  /**
   * How long a single sign-on's sign-in is used before it is stored again, in
   * milliseconds
   */
  public static final long                          SINGLE_SIGN_ON_REFRESH_TIME = TimeUnit.HOURS.toMillis(1);

  private final ExoCache<String, SessionRevocation> usersCache;

  private final ExoCache<String, SingleSignOnSignIn> singleSignOnsCache;

  public SessionRevocationStorage(CacheService cacheService) {
    this.usersCache = cacheService.getCacheInstance(USERS_CACHE_NAME);
    this.singleSignOnsCache = cacheService.getCacheInstance(SINGLE_SIGN_ONS_CACHE_NAME);
  }

  /**
   * @param sessionId an HTTP session id
   * @return the SHA-256 of the session id, in hexadecimal: the form a kept
   *         session is filed under
   */
  public static String hashSessionId(String sessionId) {
    return sha256(sessionId);
  }

  /**
   * @param singleSignOnId the value of a single sign-on cookie
   * @return the SHA-256 of the value, in hexadecimal: the form a single
   *         sign-on is filed under
   */
  public static String hashSingleSignOnId(String singleSignOnId) {
    return sha256(singleSignOnId);
  }

  /**
   * @param singleSignOnHash the hash of a single sign-on cookie's value
   * @return the sign-in remembered for the single sign-on, null when none is
   */
  public SingleSignOnSignIn getSingleSignOnSignIn(String singleSignOnHash) {
    return singleSignOnsCache.get(singleSignOnHash);
  }

  /**
   * Remembers a sign-in of a single sign-on, as
   * {@link #saveSingleSignOnSignIn(String, SingleSignOnSignIn, SignInTime)}
   * does with the one it reads
   *
   * @param singleSignOnHash the hash of a single sign-on cookie's value
   * @param signIn the sign-in found for the single sign-on
   */
  public void saveSingleSignOnSignIn(String singleSignOnHash, SignInTime signIn) {
    saveSingleSignOnSignIn(singleSignOnHash, singleSignOnsCache.get(singleSignOnHash), signIn);
  }

  /**
   * Remembers a sign-in of a single sign-on, unless the one remembered is of
   * the same user and as early: of two sign-ins of the user, the earliest
   * stays, the single sign-on's own. A sign-in remembered for another user is
   * replaced. The one that stays is stored again when it was last stored
   * more than {@link #SINGLE_SIGN_ON_REFRESH_TIME} ago.
   *
   * @param singleSignOnHash the hash of a single sign-on cookie's value
   * @param held the sign-in remembered for the single sign-on, as just read,
   *          null when none is
   * @param signIn the sign-in found for the single sign-on
   */
  public void saveSingleSignOnSignIn(String singleSignOnHash, SingleSignOnSignIn held, SignInTime signIn) {
    long now = System.currentTimeMillis();
    if (held == null || !held.isOf(signIn.login()) || signIn.time() < held.time()) {
      singleSignOnsCache.put(singleSignOnHash, new SingleSignOnSignIn(signIn.login(), signIn.time(), now));
    } else if (now - held.storedAt() >= SINGLE_SIGN_ON_REFRESH_TIME) {
      singleSignOnsCache.put(singleSignOnHash, new SingleSignOnSignIn(held.login(), held.time(), now));
    }
  }

  /**
   * @param username the user's login as stored
   * @return the user's last revocation, null when none is held
   */
  public SessionRevocation getUserRevocation(String username) {
    return usersCache.get(username);
  }

  /**
   * Stores a new revocation of the user's sessions, unless the one held is
   * later: of two revocations stored one after the other, in either order, the
   * later one stays, with the session it keeps or none; of two made at the same
   * time, the one that keeps no session stays. The cache offers no
   * compare-and-set: two revocations stored at once, each read before the
   * other is written, end with whichever is written last. The window is the
   * time between the read and the write of each, plus the replication of the
   * first write when the two are stored on different nodes.
   *
   * @param username the user's login as stored
   * @param revocation the user's new revocation
   */
  public void saveUserRevocation(String username, SessionRevocation revocation) {
    SessionRevocation held = usersCache.get(username);
    if (held == null
        || revocation.changedAt() > held.changedAt()
        || (revocation.changedAt() == held.changedAt() && held.keptSessionHash() != null)) {
      usersCache.put(username, revocation);
    }
  }

  private static String sha256(String value) {
    try {
      MessageDigest digest = MessageDigest.getInstance("SHA-256");
      return HexFormat.of().formatHex(digest.digest(value.getBytes(StandardCharsets.UTF_8)));
    } catch (NoSuchAlgorithmException e) {
      throw new IllegalStateException("The SHA-256 digest is not available", e);
    }
  }

}
