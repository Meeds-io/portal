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
package org.exoplatform.web.login;

import static org.junit.Assert.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.lang.reflect.Field;

import org.gatein.portal.idm.impl.credential.HashRefusedException;
import org.gatein.wci.ServletContainer;
import org.gatein.wci.ServletContainerFactory;
import org.gatein.wci.authentication.AuthenticationException;
import org.gatein.wci.security.Credentials;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.mockito.MockedStatic;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

import jakarta.servlet.ServletContext;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

import org.exoplatform.container.PortalContainer;
import org.exoplatform.services.listener.ListenerService;
import org.exoplatform.services.organization.OrganizationService;
import org.exoplatform.services.organization.User;
import org.exoplatform.services.organization.UserHandler;
import org.exoplatform.services.organization.auth.OrganizationAuthenticatorImpl;
import org.exoplatform.services.organization.plugin.SecurityCheckAuthenticationPlugin;
import org.exoplatform.services.security.Authenticator;
import org.exoplatform.services.security.Credential;
import org.exoplatform.services.security.PasswordCredential;
import org.exoplatform.services.security.UsernameCredential;
import org.exoplatform.web.ControllerContext;
import org.exoplatform.web.login.recovery.PasswordRecoveryService;
import org.exoplatform.web.security.AuthenticationRegistry;
import org.exoplatform.web.security.sso.SSOHelper;

import io.meeds.portal.security.service.SecuritySettingService;

/**
 * A sign-in whose password is not hashed, no turn being left, shows its own
 * error, not the one of a wrong password, and counts no failed attempt
 */
public class LoginHandlerRefusedHashTest {

  private static final String                   LOGIN_PAGE = "http://localhost/portal/login";

  private MockedStatic<ServletContainerFactory> servletContainerFactory;

  private ServletContainer                      servletContainer;

  private MockHttpServletRequest                request;

  private MockHttpServletResponse               response;

  private LoginHandler                          loginHandler;

  private ControllerContext                     context;

  private UserHandler                           userHandler;

  private OrganizationAuthenticatorImpl         authenticator;

  private SecurityCheckAuthenticationPlugin     securityCheck;

  @Before
  public void setUp() throws Exception {
    servletContainer = mock(ServletContainer.class);
    servletContainerFactory = mockStatic(ServletContainerFactory.class);
    servletContainerFactory.when(ServletContainerFactory::getServletContainer).thenReturn(servletContainer);

    userHandler = mock(UserHandler.class);
    User user = mock(User.class);
    when(user.getUserName()).thenReturn("john");
    when(userHandler.findUserByName("john")).thenReturn(user);
    OrganizationService organizationService = mock(OrganizationService.class);
    when(organizationService.getUserHandler()).thenReturn(userHandler);
    authenticator = new OrganizationAuthenticatorImpl(organizationService, mock(ListenerService.class));
    securityCheck = mock(SecurityCheckAuthenticationPlugin.class);
    authenticator.addSecurityCheckAuthenticatorPlugin(securityCheck);
    PortalContainer container = mock(PortalContainer.class);
    when(container.getComponentInstanceOfType(Authenticator.class)).thenReturn(authenticator);

    loginHandler = new LoginHandler(container,
                                    organizationService,
                                    mock(PasswordRecoveryService.class),
                                    mock(AuthenticationRegistry.class),
                                    null,
                                    null,
                                    mock(SecuritySettingService.class),
                                    null,
                                    mock(ListenerService.class),
                                    null,
                                    mock(SSOHelper.class),
                                    null);
    ServletContext servletContext = mock(ServletContext.class);
    when(servletContext.getContextPath()).thenReturn("/portal");
    set("servletContext", servletContext);
    set("loginJspPath", "/login.jsp");

    request = new MockHttpServletRequest("POST", "/portal/login");
    request.setContextPath("/portal");
    request.setParameter("username", "john");
    request.setParameter("password", "secret");
    request.addHeader("Referer", LOGIN_PAGE);
    response = new MockHttpServletResponse();
    context = mock(ControllerContext.class);
    when(context.getRequest()).thenReturn(request);
    when(context.getResponse()).thenReturn(response);
  }

  @After
  public void tearDown() {
    // The authenticator keeps the failure on the thread the tests share
    authenticator.getLastExceptionOnValidateUser();
    servletContainerFactory.close();
  }

  @Test
  public void testARefusedHashShowsItsOwnErrorAndCountsNoFailedAttempt() throws Exception {
    // What the identity handler throws: the refused hash is the cause
    when(userHandler.authenticate("john", "secret")).thenThrow(new IllegalStateException("Cannot authenticate user: john; ",
                                                                                          new HashRefusedException("no turn")));
    signInThroughTheAuthenticator();

    loginHandler.execute(context);

    assertEquals(LOGIN_PAGE + "?error=TooManySignIns", response.getRedirectedUrl());
    verify(securityCheck, never()).onCheckFail(any());
    verify(securityCheck).onCheckAborted("john");
  }

  @Test
  public void testAWrongPasswordKeepsTheUsualError() throws Exception {
    when(userHandler.authenticate("john", "secret")).thenReturn(false);
    signInThroughTheAuthenticator();

    loginHandler.execute(context);

    assertEquals(LOGIN_PAGE + "?error=SigninFail", response.getRedirectedUrl());
    verify(securityCheck).onCheckFail("john");
  }

  /**
   * The thread serves other requests: the refusal that one of them left on it
   * is not the outcome of a sign-in that fails before any password check
   */
  @Test
  public void testARefusalLeftOnTheThreadByAnEarlierCheckIsNotShown() throws Exception {
    when(userHandler.authenticate("jane", "other")).thenThrow(new IllegalStateException("Cannot authenticate user: jane; ",
                                                                                         new HashRefusedException("no turn")));
    try {
      authenticator.validateUser(new Credential[] { new UsernameCredential("jane"), new PasswordCredential("other") });
    } catch (IllegalStateException e) {
      // Refused: its caller reads nothing from the authenticator
    }
    doThrow(new AuthenticationException(new ServletException("login failed"))).when(servletContainer)
                                                                             .login(any(HttpServletRequest.class),
                                                                                    any(HttpServletResponse.class),
                                                                                    any(Credentials.class));

    loginHandler.execute(context);

    assertEquals(LOGIN_PAGE + "?error=SigninFail", response.getRedirectedUrl());
  }

  /**
   * As the container does: its login module checks the password with the
   * authenticator on the request thread, and gives no cause when it fails
   */
  private void signInThroughTheAuthenticator() throws Exception {
    doAnswer(invocation -> {
      Credentials credentials = invocation.getArgument(2);
      try {
        authenticator.validateUser(new Credential[] { new UsernameCredential(credentials.getUsername()),
            new PasswordCredential(credentials.getPassword()) });
      } catch (Exception e) {
        throw new AuthenticationException(new ServletException("login failed"));
      }
      return null;
    }).when(servletContainer).login(any(HttpServletRequest.class), any(HttpServletResponse.class), any(Credentials.class));
  }

  private void set(String fieldName, Object value) throws ReflectiveOperationException {
    Field field = LoginHandler.class.getDeclaredField(fieldName);
    field.setAccessible(true);
    field.set(loginHandler, value);
  }

}
