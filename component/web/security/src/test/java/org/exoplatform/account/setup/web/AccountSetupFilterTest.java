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
package org.exoplatform.account.setup.web;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import org.junit.Test;
import org.mockito.MockedStatic;

import jakarta.servlet.FilterChain;
import jakarta.servlet.RequestDispatcher;
import jakarta.servlet.ServletContext;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.http.HttpSession;

import org.exoplatform.container.ExoContainerContext;
import org.exoplatform.container.PortalContainer;
import org.exoplatform.web.security.security.RemindPasswordTokenService;

public class AccountSetupFilterTest {

  @Test
  public void redirectsRootOnPages() {
    assertTrue(AccountSetupFilter.mustChangeRootPassword("root", "/portal/dw/overview", false));
    assertTrue(AccountSetupFilter.mustChangeRootPassword("root", "/portal/", false));
  }

  @Test
  public void neverRedirectsOtherUsersOrAnonymous() {
    assertFalse(AccountSetupFilter.mustChangeRootPassword("john", "/portal/dw/overview", false));
    assertFalse(AccountSetupFilter.mustChangeRootPassword(null, "/portal/dw/overview", false));
  }

  @Test
  public void keepsThePasswordChangeLoginAndLogoutReachable() {
    assertFalse(AccountSetupFilter.mustChangeRootPassword("root", "/portal/forgot-password", false));
    assertFalse(AccountSetupFilter.mustChangeRootPassword("root", "/portal/logout", false));
    assertFalse(AccountSetupFilter.mustChangeRootPassword("root", "/portal/login", false));
  }

  @Test
  public void substringOfAllowedPageDoesNotBypass() {
    assertTrue(AccountSetupFilter.mustChangeRootPassword("root", "/portal/dw/x/login", false));
    assertTrue(AccountSetupFilter.mustChangeRootPassword("root", "/portal/dw/forgot-password-x", false));
  }

  @Test
  public void onlyKnownStaticExtensionsAreExempt() {
    assertFalse(AccountSetupFilter.mustChangeRootPassword("root", "/portal/scripts/app.js", false));
    assertFalse(AccountSetupFilter.mustChangeRootPassword("root", "/portal/skin/a.CSS", false));
    assertTrue(AccountSetupFilter.mustChangeRootPassword("root", "/portal/dw/anything.x", false));
  }

  @Test
  public void restStaysReachable() {
    assertFalse(AccountSetupFilter.mustChangeRootPassword("root", "/portal/rest/x", true));
  }

  private static final class Env {
    final AccountSetupService        service      = mock(AccountSetupService.class);

    final RemindPasswordTokenService tokenService = mock(RemindPasswordTokenService.class);

    final HttpServletRequest         request      = mock(HttpServletRequest.class);

    final HttpServletResponse        response     = mock(HttpServletResponse.class);

    final FilterChain                chain        = mock(FilterChain.class);

    final PortalContainer            container    = mock(PortalContainer.class);

    Env(String user, String uri, String method, String accept) {
      ExoContainerContext context = mock(ExoContainerContext.class);
      when(context.getRestContextName()).thenReturn("rest");
      when(container.getContext()).thenReturn(context);
      when(container.getComponentInstanceOfType(AccountSetupService.class)).thenReturn(service);
      when(container.getComponentInstanceOfType(RemindPasswordTokenService.class)).thenReturn(tokenService);
      when(request.getRemoteUser()).thenReturn(user);
      when(request.getRequestURI()).thenReturn(uri);
      when(request.getMethod()).thenReturn(method);
      when(request.getHeader("Accept")).thenReturn(accept);
      when(response.encodeRedirectURL(anyString())).thenAnswer(i -> i.getArgument(0));
      when(tokenService.createToken(eq("root"), any())).thenReturn("tok");
    }

    void run() throws Exception {
      try (MockedStatic<PortalContainer> portal = mockStatic(PortalContainer.class)) {
        portal.when(PortalContainer::getInstance).thenReturn(container);
        new AccountSetupFilter().doFilter(request, response, chain);
      }
    }
  }

  @Test
  public void bootstrapsTheRootPasswordThenRedirectsRootToThePasswordChangePage() throws Exception {
    Env env = new Env("root", "/portal/dw/overview", "GET", "text/html,*/*");
    when(env.service.mustSkipAccountSetup()).thenReturn(true);
    when(env.service.isRootPasswordChangeRequired()).thenReturn(true);

    env.run();

    verify(env.service).bootstrapRootPassword();
    verify(env.response).sendRedirect("/portal/forgot-password?token=tok");
    verify(env.chain, never()).doFilter(any(), any());
    verify(env.tokenService, never()).deleteTokensByUsernameAndType(any(), any());
  }

  @Test
  public void letsRootThroughOnceThePasswordIsChanged() throws Exception {
    Env env = new Env("root", "/portal/dw/overview", "GET", "text/html");
    when(env.service.mustSkipAccountSetup()).thenReturn(true);
    when(env.service.isRootPasswordChangeRequired()).thenReturn(false);

    env.run();

    verify(env.chain).doFilter(env.request, env.response);
    verify(env.response, never()).sendRedirect(anyString());
  }

  @Test
  public void doesNotRedirectBackgroundRequestsOrOtherUsers() throws Exception {
    for (Env env : new Env[] { new Env("root", "/portal/dw/overview", "POST", "text/html"),
        new Env("root", "/portal/dw/overview", "GET", "application/json"),
        new Env("root", "/portal/dw/overview", "GET", null),
        new Env("john", "/portal/dw/overview", "GET", "text/html"),
        new Env("root", "/portal/rest/v1/users", "GET", "text/html") }) {
      when(env.service.mustSkipAccountSetup()).thenReturn(true);
      when(env.service.isRootPasswordChangeRequired()).thenReturn(true);

      env.run();

      verify(env.chain).doFilter(env.request, env.response);
      verify(env.response, never()).sendRedirect(anyString());
    }
  }

  @Test
  public void doesNotRedirectWhenNoTokenServiceIsAvailable() throws Exception {
    Env env = new Env("root", "/portal/dw/overview", "GET", "text/html");
    when(env.container.getComponentInstanceOfType(RemindPasswordTokenService.class)).thenReturn(null);
    when(env.service.mustSkipAccountSetup()).thenReturn(true);
    when(env.service.isRootPasswordChangeRequired()).thenReturn(true);

    env.run();

    verify(env.chain).doFilter(env.request, env.response);
  }

  @Test
  public void forwardsToTheSetupScreenWhileTheSetupIsNotDone() throws Exception {
    Env env = new Env(null, "/portal/dw/overview", "GET", "text/html");
    when(env.service.mustSkipAccountSetup()).thenReturn(false);
    HttpSession session = mock(HttpSession.class);
    ServletContext servletContext = mock(ServletContext.class);
    ServletContext portalContext = mock(ServletContext.class);
    RequestDispatcher dispatcher = mock(RequestDispatcher.class);
    when(env.request.getSession()).thenReturn(session);
    when(session.getServletContext()).thenReturn(servletContext);
    when(servletContext.getContext("/portal")).thenReturn(portalContext);
    when(portalContext.getRequestDispatcher("/accountSetup")).thenReturn(dispatcher);

    env.run();

    verify(env.service).bootstrapRootPassword();
    verify(dispatcher).forward(env.request, env.response);
    verify(env.chain, never()).doFilter(any(), any());
  }

  @Test
  public void keepsTheSetupScreenReachableAndRestCallsOpenWhileTheSetupIsNotDone() throws Exception {
    for (String uri : new String[] { "/portal/accountSetup", "/portal/accountSetupAction",
        "/portal/rest/welcomeScreen/checkUsername" }) {
      Env env = new Env(null, uri, "GET", "text/html");
      when(env.service.mustSkipAccountSetup()).thenReturn(false);

      env.run();

      verify(env.chain).doFilter(env.request, env.response);
    }
  }

  @Test
  public void redirectsRootOnAPageWhoseUrlContainsTheRestContextName() throws Exception {
    Env env = new Env("root", "/portal/dw/forest", "GET", "text/html");
    when(env.service.mustSkipAccountSetup()).thenReturn(true);
    when(env.service.isRootPasswordChangeRequired()).thenReturn(true);

    env.run();

    verify(env.response).sendRedirect("/portal/forgot-password?token=tok");
  }
}
