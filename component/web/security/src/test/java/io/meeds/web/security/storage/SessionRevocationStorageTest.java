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

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import org.junit.Before;
import org.junit.Test;

import org.exoplatform.services.cache.CacheService;
import org.exoplatform.services.cache.ExoCache;
import org.exoplatform.services.cache.concurrent.ConcurrentFIFOExoCache;

import io.meeds.portal.security.model.SignInTime;
import io.meeds.web.security.model.SessionRevocation;
import io.meeds.web.security.model.SingleSignOnSignIn;

/**
 * Of two revocations of a user's sessions stored in either order, the later
 * one stays, with the session it keeps or none. Of two sign-ins of a single
 * sign-on's user, the earliest stays.
 */
public class SessionRevocationStorageTest {

  private static final SessionRevocation EARLIER_KEEPING_ONE = new SessionRevocation(1_000L, "kept-hash");

  private static final SessionRevocation LATER_KEEPING_NONE  = new SessionRevocation(2_000L, null);

  private static final SessionRevocation LATER_KEEPING_ONE   = new SessionRevocation(2_000L, "other-hash");

  private static final SessionRevocation EARLIER_KEEPING_NONE = new SessionRevocation(1_000L, null);

  private SessionRevocationStorage       storage;

  private ExoCache<String, SingleSignOnSignIn> singleSignOnsCache;

  @Before
  public void setUp() {
    ExoCache<String, SessionRevocation> usersCache = new ConcurrentFIFOExoCache<>(SessionRevocationStorage.USERS_CACHE_NAME, 10);
    singleSignOnsCache = new ConcurrentFIFOExoCache<>(SessionRevocationStorage.SINGLE_SIGN_ONS_CACHE_NAME, 10);
    CacheService cacheService = mock(CacheService.class);
    when(cacheService.getCacheInstance(SessionRevocationStorage.USERS_CACHE_NAME)).thenReturn((ExoCache) usersCache); // NOSONAR
    when(cacheService.getCacheInstance(SessionRevocationStorage.SINGLE_SIGN_ONS_CACHE_NAME)).thenReturn((ExoCache) singleSignOnsCache); // NOSONAR
    storage = new SessionRevocationStorage(cacheService);
  }

  /**
   * A single sign-on keeps the earliest sign-in of its user, whatever order
   * they are stored in
   */
  @Test
  public void testASingleSignOnKeepsTheEarliestSignInOfItsUser() {
    storage.saveSingleSignOnSignIn("sso-hash", new SignInTime("john", 2_000L));
    storage.saveSingleSignOnSignIn("sso-hash", new SignInTime("john", 1_000L));
    assertSignIn("john", 1_000L, storage.getSingleSignOnSignIn("sso-hash"));

    storage.saveSingleSignOnSignIn("sso-hash", new SignInTime("john", 3_000L));
    assertSignIn("john", 1_000L, storage.getSingleSignOnSignIn("sso-hash"));
  }

  /**
   * A sign-in remembered for another user is replaced
   */
  @Test
  public void testASignInOfAnotherUserIsReplaced() {
    storage.saveSingleSignOnSignIn("sso-hash", new SignInTime("mary", 1_000L));
    storage.saveSingleSignOnSignIn("sso-hash", new SignInTime("john", 2_000L));

    assertSignIn("john", 2_000L, storage.getSingleSignOnSignIn("sso-hash"));
    assertNull(storage.getSingleSignOnSignIn("other-hash"));
  }

  /**
   * A sign-in stored again unchanged is not written while it was stored less
   * than the refresh time ago, and written again, with its time, once it was
   * stored longer ago
   */
  @Test
  public void testAnUnchangedSignInIsStoredAgainOnlyOnceTheRefreshTimeIsOver() {
    long now = System.currentTimeMillis();
    SingleSignOnSignIn recent = new SingleSignOnSignIn("john", 1_000L, now - 1000);
    singleSignOnsCache.put("sso-hash", recent);

    storage.saveSingleSignOnSignIn("sso-hash", recent, new SignInTime("john", 1_000L));
    storage.saveSingleSignOnSignIn("sso-hash", new SignInTime("john", 2_000L));
    assertSame(recent, storage.getSingleSignOnSignIn("sso-hash"));

    SingleSignOnSignIn old = new SingleSignOnSignIn("john", 1_000L, now - SessionRevocationStorage.SINGLE_SIGN_ON_REFRESH_TIME);
    singleSignOnsCache.put("sso-hash", old);
    storage.saveSingleSignOnSignIn("sso-hash", old, new SignInTime("john", 2_000L));
    SingleSignOnSignIn refreshed = storage.getSingleSignOnSignIn("sso-hash");
    assertSignIn("john", 1_000L, refreshed);
    assertTrue(refreshed.storedAt() >= now);
  }

  /**
   * A single sign-on is filed under the SHA-256 of its cookie's value
   */
  @Test
  public void testASingleSignOnIsFiledUnderTheHashOfItsCookie() {
    assertEquals("e0bebd22819993425814866b62701e2919ea26f1370499c1037b53b9d49c2c8a",
                 SessionRevocationStorage.hashSingleSignOnId("ABC123"));
  }

  @Test
  public void testALaterRevocationKeepingNoSessionReplacesAnEarlierOne() {
    storage.saveUserRevocation("john", EARLIER_KEEPING_ONE);
    storage.saveUserRevocation("john", LATER_KEEPING_NONE);

    assertEquals(LATER_KEEPING_NONE, storage.getUserRevocation("john"));
  }

  @Test
  public void testAnEarlierRevocationStoredLastLeavesTheLaterOneKeepingNoSession() {
    storage.saveUserRevocation("john", LATER_KEEPING_NONE);
    storage.saveUserRevocation("john", EARLIER_KEEPING_ONE);

    assertEquals(LATER_KEEPING_NONE, storage.getUserRevocation("john"));
  }

  @Test
  public void testAnEarlierRevocationStoredLastLeavesTheLaterOneWithTheSessionItKeeps() {
    storage.saveUserRevocation("john", LATER_KEEPING_ONE);
    storage.saveUserRevocation("john", EARLIER_KEEPING_NONE);

    assertEquals(LATER_KEEPING_ONE, storage.getUserRevocation("john"));
  }

  /**
   * Of two revocations made at the same time, the one that keeps no session
   * stays, in either order
   */
  @Test
  public void testOfTwoRevocationsAtTheSameTimeTheOneKeepingNoSessionStays() {
    SessionRevocation keepingOne = new SessionRevocation(2_000L, "kept-hash");

    storage.saveUserRevocation("john", LATER_KEEPING_NONE);
    storage.saveUserRevocation("john", keepingOne);
    assertEquals(LATER_KEEPING_NONE, storage.getUserRevocation("john"));

    storage.saveUserRevocation("mary", keepingOne);
    storage.saveUserRevocation("mary", LATER_KEEPING_NONE);
    assertEquals(LATER_KEEPING_NONE, storage.getUserRevocation("mary"));
  }

  private static void assertSignIn(String login, long time, SingleSignOnSignIn signIn) {
    assertEquals(login, signIn == null ? null : signIn.login());
    assertEquals(time, signIn.time());
  }

}
