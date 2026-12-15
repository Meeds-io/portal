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
package io.meeds.spring.web.security;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.lang.reflect.Field;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletRequest;
import jakarta.servlet.ServletResponse;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.http.HttpSession;

import org.exoplatform.container.ExoContainer;
import org.exoplatform.container.ExoContainerContext;
import org.exoplatform.services.cache.CacheService;
import org.exoplatform.services.cache.ExoCache;
import org.exoplatform.services.cache.concurrent.ConcurrentFIFOExoCache;
import org.exoplatform.services.security.ConversationRegistry;
import org.exoplatform.services.security.ConversationState;
import org.exoplatform.services.security.Identity;

import io.meeds.web.security.model.SessionRevocation;
import io.meeds.web.security.storage.SessionRevocationStorage;

/**
 * A request of a Spring webapp is checked against its user's revocation at
 * every request, the conversation being already set or not.
 */
public class PortalIdentityFilterTest {

  private HttpServletRequest                  request;

  private HttpServletResponse                 response;

  private HttpSession                         session;

  private FilterChain                         chain;

  private ExoCache<String, SessionRevocation> usersCache;

  /**
   * Held here: the current container is only weakly referenced
   */
  private ExoContainer                        container;

  @Before
  public void setUp() throws Exception {
    resetCachedServices();
    request = mock(HttpServletRequest.class);
    response = mock(HttpServletResponse.class);
    chain = mock(FilterChain.class);
    session = mock(HttpSession.class);
    when(session.getId()).thenReturn("session");
    when(request.getSession(false)).thenReturn(session);
    usersCache = new ConcurrentFIFOExoCache<>(SessionRevocationStorage.USERS_CACHE_NAME, 100);
    CacheService cacheService = mock(CacheService.class);
    when(cacheService.getCacheInstance(SessionRevocationStorage.USERS_CACHE_NAME)).thenReturn((ExoCache) usersCache); // NOSONAR
    container = mock(ExoContainer.class);
    when(container.getComponentInstanceOfType(CacheService.class)).thenReturn(cacheService);
    when(container.getComponentInstanceOfType(ConversationRegistry.class)).thenReturn(mock(ConversationRegistry.class));
    ExoContainerContext.setCurrentContainer(container);
    ConversationState.setCurrent(new ConversationState(new Identity("john")));
  }

  @After
  public void tearDown() throws Exception {
    ConversationState.setCurrent(null);
    ExoContainerContext.setCurrentContainer(null);
    resetCachedServices();
  }

  @Test
  public void testARevokedSessionIsEndedThoughTheConversationIsSet() throws Exception {
    usersCache.put("john", new SessionRevocation(System.currentTimeMillis() + 60000, null));

    new PortalIdentityFilter().doFilter(request, response, chain);

    verify(session).invalidate();
    verify(response).sendError(HttpServletResponse.SC_UNAUTHORIZED);
    verify(chain, never()).doFilter(any(ServletRequest.class), any(ServletResponse.class));
  }

  @Test
  public void testASessionOfAUserWithNoRevocationIsServed() throws Exception {
    new PortalIdentityFilter().doFilter(request, response, chain);

    verify(chain).doFilter(request, response);
    verify(session, never()).invalidate();
  }

  /**
   * The filter keeps the services it resolved in static fields
   */
  private static void resetCachedServices() throws Exception {
    for (String name : new String[] { "conversationRegistry", "cacheService" }) {
      Field field = PortalIdentityFilter.class.getDeclaredField(name);
      field.setAccessible(true);
      field.set(null, null);
    }
  }

}
