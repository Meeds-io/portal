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

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.io.IOException;
import java.util.List;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import org.gatein.wci.ServletContainer;
import org.gatein.wci.ServletContainerFactory;
import org.gatein.wci.authentication.AuthenticationException;
import org.gatein.wci.security.Credentials;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.MockedStatic;
import org.slf4j.LoggerFactory;

import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.http.HttpSession;

import org.exoplatform.account.setup.exception.AccountSetupFailedException;
import org.exoplatform.container.PortalContainer;

import io.meeds.portal.security.model.SignInTime;
import io.meeds.portal.security.util.SignInTimeUtils;

public class AccountSetupTest {

  private static final String                   WRITE_ERROR_DETAIL = "write-error-detail";

  private MockedStatic<PortalContainer>         portalContainer;

  private MockedStatic<ServletContainerFactory> servletContainerFactory;

  private ServletContainer                      servletContainer;

  private AccountSetupService                   accountSetupService;

  private HttpServletRequest                    request;

  private HttpServletResponse                   response;

  private AccountSetup                          servlet;

  private Logger                                logger;

  private Level                                 previousLevel;

  private ListAppender<ILoggingEvent>           appender;

  @Before
  public void setUp() {
    accountSetupService = mock(AccountSetupService.class);
    PortalContainer container = mock(PortalContainer.class);
    when(container.getComponentInstanceOfType(AccountSetupService.class)).thenReturn(accountSetupService);
    portalContainer = mockStatic(PortalContainer.class);
    portalContainer.when(PortalContainer::getInstance).thenReturn(container);
    portalContainer.when(PortalContainer::getCurrentPortalContainerName).thenReturn("portal");
    servletContainer = mock(ServletContainer.class);
    servletContainerFactory = mockStatic(ServletContainerFactory.class);
    servletContainerFactory.when(ServletContainerFactory::getServletContainer).thenReturn(servletContainer);
    request = mock(HttpServletRequest.class);
    response = mock(HttpServletResponse.class);
    when(request.getParameter("setupbutton")).thenReturn("setup");
    // A container request always has a session to give
    when(request.getSession()).thenReturn(mock(HttpSession.class));
    servlet = new AccountSetup();
    logger = (Logger) LoggerFactory.getLogger(AccountSetup.class.getName());
    previousLevel = logger.getLevel();
    logger.setLevel(Level.DEBUG);
    appender = new ListAppender<>();
    appender.start();
    logger.addAppender(appender);
  }

  @After
  public void tearDown() {
    logger.detachAppender(appender);
    logger.setLevel(previousLevel);
    portalContainer.close();
    servletContainerFactory.close();
  }

  @Test
  public void doesNotRecordTheSetupWhenItMustBeSkipped() throws Exception {
    when(accountSetupService.mustSkipAccountSetup()).thenReturn(true);

    servlet.doGet(request, response);

    verify(accountSetupService, never()).setSkipSetup(true);
    verify(accountSetupService, never()).createAccount(any(), any(), any(), any(), any(), any());
    verify(response).sendRedirect("/portal");
  }

  @Test
  public void doesNotRecordTheSetupWhenTheSkipButtonIsUsedOnASetUpPlatform() throws Exception {
    when(request.getParameter("setupbutton")).thenReturn("skipform");
    when(accountSetupService.mustSkipAccountSetup()).thenReturn(true);

    servlet.doGet(request, response);

    verify(accountSetupService, never()).setSkipSetup(true);
    verify(response).sendRedirect("/portal");
  }

  @Test
  public void recordsTheSetupWhenTheSkipButtonIsUsed() throws Exception {
    when(request.getParameter("setupbutton")).thenReturn("skipform");

    servlet.doGet(request, response);

    verify(accountSetupService).setSkipSetup(true);
    verify(response).sendRedirect("/portal");
  }

  @Test
  public void doesNotLogInWhenTheAccountCreationIsRefused() throws Exception {
    when(accountSetupService.mustSkipAccountSetup()).thenReturn(false);
    when(accountSetupService.createAccount(any(), any(), any(), any(), any(), any())).thenReturn(false);

    servlet.doGet(request, response);

    servletContainerFactory.verify(ServletContainerFactory::getServletContainer, never());
    verify(response).sendRedirect("/portal");
  }

  @Test
  public void logsInTheCreatedAccount() throws Exception {
    when(request.getParameter("username")).thenReturn("admin");
    when(request.getParameter("password")).thenReturn("password1");
    when(accountSetupService.mustSkipAccountSetup()).thenReturn(false);
    when(accountSetupService.createAccount(any(), any(), any(), any(), any(), any())).thenReturn(true);

    servlet.doGet(request, response);

    verify(servletContainer).login(any(HttpServletRequest.class), eq(response), any(Credentials.class));
    verify(response).sendRedirect("/portal");
  }

  /**
   * The sign-in records on the session it signed in the time taken before the
   * container login, and only that: the session stays with every attribute it
   * held
   */
  @Test
  public void recordsTheSignInTimeOnTheSessionOfTheCreatedAccount() throws Exception {
    stubCreatedAccount();
    HttpSession session = mock(HttpSession.class);
    when(request.getSession()).thenReturn(session);
    long[] loginStartedAt = new long[1];
    doAnswer(invocation -> {
      loginStartedAt[0] = System.currentTimeMillis();
      Thread.sleep(5);
      return null;
    }).when(servletContainer).login(any(HttpServletRequest.class), eq(response), any(Credentials.class));

    servlet.doGet(request, response);

    ArgumentCaptor<SignInTime> signInTime = ArgumentCaptor.forClass(SignInTime.class);
    verify(session).setAttribute(eq(SignInTimeUtils.SIGN_IN_TIME_ATTRIBUTE), signInTime.capture());
    assertEquals("admin", signInTime.getValue().login());
    assertTrue(signInTime.getValue().time() <= loginStartedAt[0]);
    verify(session, never()).removeAttribute(anyString());
    verify(session, never()).invalidate();
  }

  @Test
  public void recordsNoSignInTimeWhenTheSignInOfTheCreatedAccountIsRefused() throws Exception {
    stubCreatedAccount();
    HttpSession session = mock(HttpSession.class);
    when(request.getSession()).thenReturn(session);
    doThrow(new AuthenticationException(new ServletException("login failed"))).when(servletContainer)
                                                                              .login(any(HttpServletRequest.class),
                                                                                     eq(response),
                                                                                     any(Credentials.class));

    servlet.doGet(request, response);

    verify(session, never()).setAttribute(anyString(), any());
  }

  @Test
  public void redirectsWhenTheSignInOfTheCreatedAccountIsRefused() throws Exception {
    stubCreatedAccount();
    doThrow(new AuthenticationException(new ServletException("login failed"))).when(servletContainer)
                                                                              .login(any(HttpServletRequest.class),
                                                                                     eq(response),
                                                                                     any(Credentials.class));

    servlet.doGet(request, response);

    verify(servletContainer).login(any(HttpServletRequest.class), eq(response), any(Credentials.class));
    verify(response).sendRedirect("/portal");
  }

  @Test
  public void redirectsWhenTheSignInOfTheCreatedAccountFindsAUserAlreadyLoggedIn() throws Exception {
    stubCreatedAccount();
    doThrow(new IllegalStateException("already logged in")).when(servletContainer)
                                                           .login(any(HttpServletRequest.class),
                                                                  eq(response),
                                                                  any(Credentials.class));

    servlet.doGet(request, response);

    verify(servletContainer).login(any(HttpServletRequest.class), eq(response), any(Credentials.class));
    verify(response).sendRedirect("/portal");
  }

  /**
   * The Tomcat SPI wraps a login failure into {@code AuthenticationException};
   * this pins the declared checked exception, unreachable through WCI's Tomcat
   * implementation today.
   */
  @Test
  public void redirectsWhenTheSignInOfTheCreatedAccountFailsOnIo() throws Exception {
    stubCreatedAccount();
    doThrow(new IOException("login failed")).when(servletContainer)
                                            .login(any(HttpServletRequest.class), eq(response), any(Credentials.class));

    servlet.doGet(request, response);

    verify(response).sendRedirect("/portal");
  }

  /**
   * The Tomcat SPI wraps a login failure into {@code AuthenticationException};
   * this pins the declared checked exception, unreachable through WCI's Tomcat
   * implementation today.
   */
  @Test
  public void redirectsWhenTheSignInOfTheCreatedAccountFailsOnServletException() throws Exception {
    stubCreatedAccount();
    doThrow(new ServletException("login failed")).when(servletContainer)
                                                 .login(any(HttpServletRequest.class), eq(response), any(Credentials.class));

    servlet.doGet(request, response);

    verify(response).sendRedirect("/portal");
  }

  @Test
  public void answersAnErrorWithoutSignInWhenTheSetupFails() throws Exception {
    when(request.getParameter("username")).thenReturn("admin");
    when(request.getParameter("password")).thenReturn("password1");
    when(accountSetupService.mustSkipAccountSetup()).thenReturn(false);
    when(accountSetupService.createAccount(any(), any(), any(), any(), any(), any()))
        .thenThrow(new AccountSetupFailedException("not recorded"));

    servlet.doGet(request, response);

    servletContainerFactory.verify(ServletContainerFactory::getServletContainer, never());
    verify(response).sendError(eq(HttpServletResponse.SC_INTERNAL_SERVER_ERROR), any(String.class));
    verify(response, never()).sendRedirect(any(String.class));
  }

  @Test
  public void answersAnErrorWhenTheSkipButtonCanNotRecordTheSetup() throws Exception {
    when(request.getParameter("setupbutton")).thenReturn("skipform");
    doThrow(new AccountSetupFailedException("not recorded")).when(accountSetupService).setSkipSetup(true);

    servlet.doGet(request, response);

    verify(response).sendError(eq(HttpServletResponse.SC_INTERNAL_SERVER_ERROR), any(String.class));
    verify(response, never()).sendRedirect(any(String.class));
  }

  @Test
  public void returnsAndLogsWhenTheAnswerToAFailedSetupCanNotBeWritten() throws Exception {
    when(request.getParameter("username")).thenReturn("admin");
    when(request.getParameter("password")).thenReturn("password1");
    when(accountSetupService.mustSkipAccountSetup()).thenReturn(false);
    when(accountSetupService.createAccount(any(), any(), any(), any(), any(), any()))
        .thenThrow(new AccountSetupFailedException("not recorded"));
    doThrow(new IOException(WRITE_ERROR_DETAIL)).when(response)
                                                .sendError(eq(HttpServletResponse.SC_INTERNAL_SERVER_ERROR), any(String.class));

    servlet.doGet(request, response);

    assertTheFailedAnswerIsLoggedAndNothingElseIsWritten();
    servletContainerFactory.verify(ServletContainerFactory::getServletContainer, never());
  }

  @Test
  public void returnsAndLogsWhenTheAnswerToAFailedSkipCanNotBeWritten() throws Exception {
    when(request.getParameter("setupbutton")).thenReturn("skipform");
    doThrow(new AccountSetupFailedException("not recorded")).when(accountSetupService).setSkipSetup(true);
    doThrow(new IOException(WRITE_ERROR_DETAIL)).when(response)
                                                .sendError(eq(HttpServletResponse.SC_INTERNAL_SERVER_ERROR), any(String.class));

    servlet.doGet(request, response);

    assertTheFailedAnswerIsLoggedAndNothingElseIsWritten();
  }

  /**
   * The servlet method returned normally, since the caller of the test did not
   * see an exception. The answer was attempted once, no redirect followed it,
   * and the write error is logged at WARN without its message, which stays on
   * the DEBUG entry that holds the exception.
   */
  private void assertTheFailedAnswerIsLoggedAndNothingElseIsWritten() throws IOException {
    verify(response).sendError(eq(HttpServletResponse.SC_INTERNAL_SERVER_ERROR), any(String.class));
    verify(response, never()).sendRedirect(any(String.class));
    List<String> answerFailures = appender.list.stream()
                                            .filter(e -> e.getLevel() == Level.WARN)
                                            .map(ILoggingEvent::getFormattedMessage)
                                            .filter(message -> message.contains("could not be answered"))
                                            .toList();
    assertEquals(1, answerFailures.size());
    assertFalse(answerFailures.get(0).contains(WRITE_ERROR_DETAIL));
    assertTrue(appender.list.stream()
                            .anyMatch(e -> e.getLevel() == Level.DEBUG && e.getThrowableProxy() != null
                                           && WRITE_ERROR_DETAIL.equals(e.getThrowableProxy().getMessage())));
  }

  private void stubCreatedAccount() {
    when(request.getParameter("username")).thenReturn("admin");
    when(request.getParameter("password")).thenReturn("password1");
    when(accountSetupService.mustSkipAccountSetup()).thenReturn(false);
    when(accountSetupService.createAccount(any(), any(), any(), any(), any(), any())).thenReturn(true);
  }
}
