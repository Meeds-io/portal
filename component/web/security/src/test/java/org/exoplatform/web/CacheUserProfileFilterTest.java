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

import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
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
import org.exoplatform.services.organization.OrganizationService;
import org.exoplatform.services.organization.UserHandler;
import org.exoplatform.services.organization.UserStatus;
import org.exoplatform.services.security.ConversationRegistry;
import org.exoplatform.services.security.ConversationState;
import org.exoplatform.services.security.Identity;

import io.meeds.web.security.model.SessionRevocation;
import io.meeds.web.security.storage.SessionRevocationStorage;

/**
 * A request whose user cannot be read is answered with 503 and never reaches
 * the chain; a failure of the chain itself is not swallowed; a session signed
 * in before its user's sessions were revoked is ended at any request.
 */
public class CacheUserProfileFilterTest {

  private HttpServletRequest  request;

  private HttpServletResponse response;

  private FilterChain         chain;

  private UserHandler         userHandler;

  private ExoCache<String, SessionRevocation> usersCache;

  /**
   * Held here: the current container is only weakly referenced
   */
  private ExoContainer        container;

  @Before
  public void setUp() {
    request = mock(HttpServletRequest.class);
    response = mock(HttpServletResponse.class);
    chain = mock(FilterChain.class);
    OrganizationService organizationService = mock(OrganizationService.class);
    userHandler = mock(UserHandler.class);
    when(organizationService.getUserHandler()).thenReturn(userHandler);
    container = mock(ExoContainer.class);
    when(container.getComponentInstanceOfType(OrganizationService.class)).thenReturn(organizationService);
    when(container.getComponentInstanceOfType(ConversationRegistry.class)).thenReturn(mock(ConversationRegistry.class));
    usersCache = new ConcurrentFIFOExoCache<>(SessionRevocationStorage.USERS_CACHE_NAME, 100);
    CacheService cacheService = mock(CacheService.class);
    when(cacheService.getCacheInstance(SessionRevocationStorage.USERS_CACHE_NAME)).thenReturn((ExoCache) usersCache); // NOSONAR
    when(container.getComponentInstanceOfType(CacheService.class)).thenReturn(cacheService);
    ExoContainerContext.setCurrentContainer(container);
    ConversationState.setCurrent(new ConversationState(new Identity("john")));
  }

  @After
  public void tearDown() {
    ConversationState.setCurrent(null);
    ExoContainerContext.setCurrentContainer(null);
  }

  @Test
  public void testAFailedUserReadIsAnswered503() throws Exception {
    when(userHandler.findUserByName("john", UserStatus.ANY)).thenThrow(new IllegalStateException("store down"));

    new CacheUserProfileFilter().doFilter(request, response, chain);

    verify(response).sendError(HttpServletResponse.SC_SERVICE_UNAVAILABLE);
    verify(chain, never()).doFilter(any(ServletRequest.class), any(ServletResponse.class));
  }

  @Test
  public void testAFailureOfTheChainIsNotSwallowed() throws Exception {
    org.exoplatform.services.organization.User user = mock(org.exoplatform.services.organization.User.class);
    when(user.isEnabled()).thenReturn(true);
    when(userHandler.findUserByName("john", UserStatus.ANY)).thenReturn(user);
    ServletException failure = new ServletException("chain");
    doThrow(failure).when(chain).doFilter(request, response);

    ServletException thrown = assertThrows(ServletException.class,
                                           () -> new CacheUserProfileFilter().doFilter(request, response, chain));

    assertSame(failure, thrown);
    verify(response, never()).sendError(HttpServletResponse.SC_SERVICE_UNAVAILABLE);
  }

  /**
   * The revocation is checked at every request, not only when the
   * conversation is built: a conversation that already carries its user is
   * ended once the user's sessions are revoked
   */
  @Test
  public void testARevokedSessionIsEndedThoughItsConversationCarriesItsUser() throws Exception {
    org.exoplatform.services.organization.User user = mock(org.exoplatform.services.organization.User.class);
    when(user.getUserName()).thenReturn("john");
    ConversationState.getCurrent().setAttribute(CacheUserProfileFilter.USER_PROFILE, user);
    HttpSession session = mock(HttpSession.class);
    when(session.getId()).thenReturn("session");
    when(request.getSession(false)).thenReturn(session);
    usersCache.put("john", new SessionRevocation(System.currentTimeMillis() + 60000, null));

    new CacheUserProfileFilter().doFilter(request, response, chain);

    verify(session).invalidate();
    verify(response).sendError(HttpServletResponse.SC_UNAUTHORIZED);
    verify(chain, never()).doFilter(any(ServletRequest.class), any(ServletResponse.class));
    verify(userHandler, never()).findUserByName(anyString(), any(UserStatus.class));
  }

}
