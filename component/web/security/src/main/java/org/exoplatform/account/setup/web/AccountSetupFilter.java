/**
 * This file is part of the Meeds project (https://meeds.io/).
 *
 * Copyright (C) 2020 - 2025 Meeds Association contact@meeds.io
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

import java.io.IOException;
import java.util.List;
import java.util.Locale;
import java.util.Set;

import org.exoplatform.web.filter.Filter;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletContext;
import jakarta.servlet.ServletException;
import jakarta.servlet.ServletRequest;
import jakarta.servlet.ServletResponse;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

import org.exoplatform.container.ExoContainer;
import org.exoplatform.container.PortalContainer;
import org.exoplatform.web.security.security.CookieTokenService;
import org.exoplatform.web.security.security.RemindPasswordTokenService;

public class AccountSetupFilter implements Filter {
  private static final String PLF_PLATFORM_EXTENSION_SERVLET_CTX = "/portal";

  private static final List<String> ALLOWED_PAGES                = List.of("/forgot-password", "/logout", "/login");

  private static final Set<String>  STATIC_EXTENSIONS            = Set.of("js", "css", "map", "png", "jpg", "jpeg", "gif",
                                                                          "svg", "ico", "webp", "woff", "woff2", "ttf", "eot",
                                                                          "json");

  private static final String ACCOUNT_SETUP_SERVLET              = "/accountSetup";
  private static final String ACCOUNT_SETUP_ACTION              = "/accountSetupAction";
  
  @Override
  public void doFilter(ServletRequest request, ServletResponse response, FilterChain chain) throws IOException, ServletException {
    HttpServletRequest httpServletRequest = (HttpServletRequest) request;
    HttpServletResponse httpServletResponse = (HttpServletResponse) response;

    ExoContainer container = PortalContainer.getInstance();
    AccountSetupService accountSetupService = container.getComponentInstanceOfType(AccountSetupService.class);

    // First start without the setup screen, when the configuration gives the
    // root password
    accountSetupService.bootstrapRootPassword();
    boolean setupDone = accountSetupService.mustSkipAccountSetup();

    String requestUri = httpServletRequest.getRequestURI();
    boolean isRestUri = requestUri.contains(container.getContext().getRestContextName());
    // A path segment, not a substring: a page URL may contain the REST context name
    boolean isRestCall = requestUri.contains("/" + container.getContext().getRestContextName() + "/");
    boolean isAccountSetupUri = requestUri.equals(PLF_PLATFORM_EXTENSION_SERVLET_CTX+ACCOUNT_SETUP_SERVLET) ||
        requestUri.equals(PLF_PLATFORM_EXTENSION_SERVLET_CTX+ACCOUNT_SETUP_ACTION);
    if (!isAccountSetupUri && !setupDone && !isRestUri) {
      ServletContext platformExtensionContext = httpServletRequest.getSession()
                                                                  .getServletContext()
                                                                  .getContext(PLF_PLATFORM_EXTENSION_SERVLET_CTX);
      platformExtensionContext.getRequestDispatcher(ACCOUNT_SETUP_SERVLET).forward(httpServletRequest, httpServletResponse);
      return;
    }
    if (setupDone
        && isTopLevelNavigation(httpServletRequest)
        && mustChangeRootPassword(httpServletRequest.getRemoteUser(), requestUri, isRestCall)
        && accountSetupService.isRootPasswordChangeRequired()) {
      RemindPasswordTokenService tokenService = container.getComponentInstanceOfType(RemindPasswordTokenService.class);
      if (tokenService != null) {
        String tokenId = tokenService.createToken(AccountSetupService.ROOT_USER_NAME, CookieTokenService.FORGOT_PASSWORD_TOKEN);
        httpServletResponse.sendRedirect(httpServletResponse.encodeRedirectURL(PLF_PLATFORM_EXTENSION_SERVLET_CTX
            + "/forgot-password?token=" + tokenId));
        return;
      }
    }
    chain.doFilter(request, response);
  }

  /**
   * Only page navigations are redirected, so that a request made in the
   * background by the password change page does not create a new token.
   */
  private static boolean isTopLevelNavigation(HttpServletRequest request) {
    String accept = request.getHeader("Accept");
    return "GET".equals(request.getMethod()) && accept != null && accept.contains("text/html");
  }

  /**
   * The root account, signed in with a generated password, is sent to the
   * password change page for every page navigation until the password is
   * changed. This is a redirection of the user interface, not an access
   * control: REST calls stay reachable, as the change page needs them.
   */
  static boolean mustChangeRootPassword(String remoteUser, String requestUri, boolean isRestUri) {
    if (!AccountSetupService.ROOT_USER_NAME.equals(remoteUser) || isRestUri || requestUri == null) {
      return false;
    }
    String path = requestUri;
    if (path.startsWith(PLF_PLATFORM_EXTENSION_SERVLET_CTX)) {
      path = path.substring(PLF_PLATFORM_EXTENSION_SERVLET_CTX.length());
    }
    for (String allowed : ALLOWED_PAGES) {
      if (path.equals(allowed) || path.startsWith(allowed + "/")) {
        return false;
      }
    }
    String lastSegment = path.substring(path.lastIndexOf('/') + 1);
    int dot = lastSegment.lastIndexOf('.');
    String extension = dot < 0 ? "" : lastSegment.substring(dot + 1).toLowerCase(Locale.ROOT);
    return !STATIC_EXTENSIONS.contains(extension);
  }
}
