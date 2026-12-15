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
package io.meeds.web.security.service;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.concurrent.atomic.AtomicReference;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.InOrder;
import org.mockito.Mock;
import org.mockito.junit.MockitoJUnitRunner;

import org.exoplatform.services.cache.CacheService;
import org.exoplatform.services.cache.ExoCache;
import org.exoplatform.services.cache.concurrent.ConcurrentFIFOExoCache;
import org.exoplatform.services.listener.ListenerService;
import org.exoplatform.services.security.ConversationRegistry;
import org.exoplatform.web.security.security.CookieTokenService;

import io.meeds.portal.security.service.SessionRevocationService;
import io.meeds.web.security.model.SessionRevocation;
import io.meeds.web.security.storage.SessionRevocationStorage;

/**
 * A revocation stores its time and the hash of the kept session before every
 * node builds the user's conversations again, deletes the remember-me tokens
 * and is broadcast; the session id itself is never stored.
 */
@RunWith(MockitoJUnitRunner.class)
public class SessionRevocationServiceImplTest {

  private static final String                 SESSION_ID = "Kept-Session.node1";

  @Mock
  private CacheService                        cacheService;

  @Mock
  private ConversationRegistry                conversationRegistry;

  @Mock
  private ListenerService                     listenerService;

  @Mock
  private CookieTokenService                  cookieTokenService;

  private ExoCache<String, SessionRevocation> usersCache;

  private SessionRevocationStorage            storage;

  private SessionRevocationServiceImpl        service;

  @Before
  public void setUp() {
    usersCache = new ConcurrentFIFOExoCache<>(SessionRevocationStorage.USERS_CACHE_NAME, 100);
    when(cacheService.getCacheInstance(SessionRevocationStorage.USERS_CACHE_NAME)).thenReturn((ExoCache) usersCache); // NOSONAR
    storage = spy(new SessionRevocationStorage(cacheService));
    service = new SessionRevocationServiceImpl(storage, conversationRegistry, listenerService, cookieTokenService);
  }

  /**
   * The revocation holds the time it was made and the SHA-256 (hex) of the
   * kept session id, never the id; each revocation replaces the previous one
   */
  @Test
  public void testARevocationStoresItsTimeAndTheHashOfTheKeptSession() throws Exception {
    long before = System.currentTimeMillis();
    service.revokeSessions("john", SESSION_ID);
    long after = System.currentTimeMillis();

    SessionRevocation revocation = usersCache.get("john");
    assertNotNull(revocation);
    assertTrue(revocation.changedAt() >= before && revocation.changedAt() <= after);
    String expectedHash = HexFormat.of()
                                   .formatHex(MessageDigest.getInstance("SHA-256")
                                                           .digest(SESSION_ID.getBytes(StandardCharsets.UTF_8)));
    assertEquals(expectedHash, revocation.keptSessionHash());
    assertFalse(revocation.toString().contains(SESSION_ID));

    service.revokeSessions("john", null);

    SessionRevocation next = usersCache.get("john");
    assertTrue(next.changedAt() >= revocation.changedAt());
    assertNull(next.keptSessionHash());
  }

  /**
   * A blank kept session id keeps no session
   */
  @Test
  public void testABlankKeptSessionKeepsNone() {
    service.revokeSessions("john", " ");

    assertNull(usersCache.get("john").keptSessionHash());
  }

  /**
   * The revocation is stored before the conversations are built again, so
   * that each session is checked against it; then the remember-me tokens are
   * deleted and the revocation broadcast, with the username as source
   */
  @Test
  public void testTheRevocationIsStoredBeforeTheConversationsAreBuiltAgain() {
    AtomicReference<SessionRevocation> storedAtInvalidation = new AtomicReference<>();
    doAnswer(invocation -> {
      storedAtInvalidation.set(usersCache.get("john"));
      return null;
    }).when(conversationRegistry).invalidateUser("john");

    service.revokeSessions("john", null);

    assertNotNull(storedAtInvalidation.get());
    InOrder order = inOrder(storage, conversationRegistry, cookieTokenService, listenerService);
    order.verify(storage).saveUserRevocation(eq("john"), any(SessionRevocation.class));
    order.verify(conversationRegistry).invalidateUser("john");
    order.verify(cookieTokenService).deleteTokensByUsernameAndType("john", "");
    order.verify(listenerService).broadcast("exo.portal.user.sessions.revoked", "john", null);
    assertEquals("exo.portal.user.sessions.revoked", SessionRevocationService.SESSIONS_REVOKED_EVENT);
  }

  /**
   * A step that fails does not stop the others, and the revocation is
   * reported as incomplete with that failure as its cause
   */
  @Test
  public void testAFailedStepDoesNotStopTheOthersAndIsReported() {
    IllegalStateException storeDown = new IllegalStateException("store down");
    doThrow(storeDown).when(cookieTokenService).deleteTokensByUsernameAndType("john", "");

    IllegalStateException e = assertThrows(IllegalStateException.class, () -> service.revokeSessions("john", null));

    assertSame(storeDown, e.getCause());
    assertNotNull(usersCache.get("john"));
    verify(conversationRegistry).invalidateUser("john");
    verify(listenerService).broadcast(SessionRevocationService.SESSIONS_REVOKED_EVENT, "john", null);
  }

  /**
   * A blank username is refused before anything is changed
   */
  @Test
  public void testABlankUsernameIsRefused() {
    assertThrows(IllegalArgumentException.class, () -> service.revokeSessions(" ", null));

    assertEquals(0, usersCache.getCacheSize());
    verifyNoInteractions(conversationRegistry, cookieTokenService, listenerService);
  }

}
