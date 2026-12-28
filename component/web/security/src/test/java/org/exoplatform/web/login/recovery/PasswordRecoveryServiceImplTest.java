/**
 * This file is part of the Meeds project (https://meeds.io/).
 *
 * Copyright (C) 2020 - 2026 Meeds Association contact@meeds.io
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
package org.exoplatform.web.login.recovery;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.util.ArrayList;
import java.util.Date;
import java.util.Enumeration;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.ResourceBundle;
import java.util.Vector;
import java.util.concurrent.TimeUnit;

import jakarta.servlet.ServletContext;
import jakarta.servlet.http.HttpServletRequest;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.MockedStatic;
import org.mockito.Mockito;
import org.mockito.junit.MockitoJUnitRunner;

import org.exoplatform.commons.utils.MailUtils;
import org.exoplatform.commons.utils.PropertyManager;
import org.exoplatform.container.ExoContainerContext;
import org.exoplatform.container.PortalContainer;
import org.exoplatform.container.component.RequestLifeCycle;
import org.exoplatform.container.xml.InitParams;
import org.exoplatform.container.xml.ValueParam;
import org.exoplatform.portal.branding.BrandingService;
import org.exoplatform.services.log.Log;
import org.exoplatform.services.mail.MailService;
import org.exoplatform.services.mail.Message;
import org.exoplatform.services.organization.OrganizationService;
import org.exoplatform.services.organization.User;
import org.exoplatform.services.organization.UserHandler;
import org.exoplatform.services.organization.UserStatus;
import org.exoplatform.services.organization.idm.UserImpl;
import org.exoplatform.services.resources.ResourceBundleService;
import org.exoplatform.web.WebAppController;
import org.exoplatform.web.security.PortalToken;
import org.exoplatform.web.security.security.CookieTokenService;
import org.exoplatform.web.security.security.OnboardingTokenService;
import org.exoplatform.web.security.security.RemindPasswordTokenService;

import io.meeds.portal.security.service.SessionRevocationService;

@RunWith(MockitoJUnitRunner.class)
public class PasswordRecoveryServiceImplTest {

  private static final long           SEVEN_DAYS = TimeUnit.DAYS.toMillis(7);

  @Mock
  private OrganizationService         organizationService;

  @Mock
  private MailService                 mailService;

  @Mock
  private ResourceBundleService       bundleService;

  @Mock
  private RemindPasswordTokenService  remindPasswordTokenService;

  @Mock
  private OnboardingTokenService      onboardingTokenService;

  @Mock
  private CookieTokenService          cookieTokenService;

  @Mock
  private WebAppController            webAppController;

  @Mock
  private BrandingService             brandingService;

  private PasswordRecoveryServiceImpl passwordRecoveryService;

  private ResourceBundle              bundle;

  private String                      previousDomain;

  private String                      previousDevelopping;

  private Log                         previousLog;

  @After
  public void tearDown() {
    setSystemProperty(PasswordRecoveryServiceImpl.CONFIGURED_DOMAIN_URL_KEY, previousDomain);
    setSystemProperty(PropertyManager.DEVELOPING, previousDevelopping);
    PasswordRecoveryServiceImpl.log = previousLog;
  }

  @Before
  public void setUp() {
    previousDomain = System.getProperty(PasswordRecoveryServiceImpl.CONFIGURED_DOMAIN_URL_KEY);
    previousDevelopping = System.getProperty(PropertyManager.DEVELOPING);
    previousLog = PasswordRecoveryServiceImpl.log;
    passwordRecoveryService = newPasswordRecoveryService();
    bundle = new ResourceBundle() {
      private final Map<String, String> labels = Map.of("onboarding.email.validity.days",
                                                        "{0} days",
                                                        "onboarding.email.validity.hours",
                                                        "{0} hours",
                                                        "onboarding.email.header",
                                                        "Join",
                                                        "onboarding.email.hello",
                                                        "Hello",
                                                        "gatein.forgotPassword.email.hi",
                                                        "Hi",
                                                        "gatein.forgotPassword.email.username",
                                                        "Your login",
                                                        "external.confirmation.account.email.reminder",
                                                        "Your username is:",
                                                        "external.confirmation.account.email.signIn",
                                                        "Sign In",
                                                        "email.button.fallback",
                                                        "Copy this address:",
                                                        "onboarding.email.accessLink",
                                                        "Click the link");

      @Override
      protected Object handleGetObject(String key) {
        return labels.get(key);
      }

      @Override
      public Enumeration<String> getKeys() {
        return new Vector<>(labels.keySet()).elements();
      }
    };
    lenient().when(bundleService.getSharedResourceBundleNames()).thenReturn(new String[0]);
    lenient().when(bundleService.getResourceBundle(any(String[].class), any(Locale.class))).thenReturn(bundle);
    lenient().when(brandingService.getCompanyName()).thenReturn("Acme");
    lenient().when(onboardingTokenService.getValidityMillis()).thenReturn(SEVEN_DAYS);
    lenient().when(onboardingTokenService.createToken(anyString(), eq(CookieTokenService.ONBOARD_TOKEN))).thenReturn("tok.en");
    lenient().when(remindPasswordTokenService.getValidityTime()).thenReturn(TimeUnit.HOURS.toSeconds(24));
  }

  /**
   * The message is the caller's sanitized HTML, inserted as given: its
   * markup stays, and a placeholder's form inside it stays text, never the
   * link
   */
  @Test
  public void testOnboardingMessageIsInsertedAsGivenWithPlaceholdersAsText() {
    String body = passwordRecoveryService.buildOnboardingEmailBody(user(),
                                                                   bundle,
                                                                   "https://acme.example/on-boarding?token=tok.en",
                                                                   "<p>Welcome ${RESET_PASSWORD_LINK} <b>Jane</b></p>",
                                                                   SEVEN_DAYS);
    assertTrue(body, body.contains("<p>Welcome ${RESET_PASSWORD_LINK} <b>Jane</b></p>"));
    assertTrue(body, body.contains("href=\"https://acme.example/on-boarding?token=tok.en\""));
    // the button (twice, for Outlook and for the other clients), the plain address (twice) and the Gmail action (twice)
    assertEquals(body, 6, countOf(body, "https://acme.example/on-boarding?token=tok.en"));
    // The only placeholder form left is the message's own text
    assertFalse(body, body.replace("Welcome ${RESET_PASSWORD_LINK}", "").contains("${"));
  }

  @Test
  public void testOnboardingMessageBlockIsAbsentWhenBlank() {
    String body = passwordRecoveryService.buildOnboardingEmailBody(user(), bundle, "https://acme.example/x", "  ", SEVEN_DAYS);
    assertFalse(body, body.contains("line-height:22px;\">"));
    assertFalse(body, body.contains("${"));
    assertTrue(body, body.contains("Jane Doe"));
    assertTrue(body, body.contains("Acme"));
  }

  /**
   * Whole days from one day on, whole hours under a day
   */
  @Test
  public void testValidityLabel() {
    assertEquals("7 days", PasswordRecoveryServiceImpl.buildValidityLabel(bundle, SEVEN_DAYS));
    assertEquals("24 hours", PasswordRecoveryServiceImpl.buildValidityLabel(bundle, TimeUnit.HOURS.toMillis(24)));
    assertEquals("25 hours", PasswordRecoveryServiceImpl.buildValidityLabel(bundle, TimeUnit.HOURS.toMillis(25)));
    assertEquals("2 days", PasswordRecoveryServiceImpl.buildValidityLabel(bundle, TimeUnit.HOURS.toMillis(48)));
    assertEquals("36 hours", PasswordRecoveryServiceImpl.buildValidityLabel(bundle, TimeUnit.HOURS.toMillis(36)));
    assertEquals("23 hours", PasswordRecoveryServiceImpl.buildValidityLabel(bundle, TimeUnit.HOURS.toMillis(23)));
    assertEquals("0 hours", PasswordRecoveryServiceImpl.buildValidityLabel(bundle, TimeUnit.MINUTES.toMillis(30)));
  }

  /**
   * The onboarding email is sent with the onboarding token's validity and
   * the message; the external registration email shares the template with
   * the password reminder's validity and no message
   */
  @Test
  public void testSendOnboardingEmailStatesTheOnboardingValidity() throws Exception {
    try (MockedStatic<MailUtils> mailUtils = Mockito.mockStatic(MailUtils.class)) {
      mailUtils.when(MailUtils::getSenderName).thenReturn("Acme");
      mailUtils.when(MailUtils::getSenderEmail).thenReturn("noreply@acme.example");
      assertTrue(passwordRecoveryService.sendOnboardingEmail(user(),
                                                             Locale.ENGLISH,
                                                             new StringBuilder("https://acme.example/portal"),
                                                             "Hello there"));
      ArgumentCaptor<Message> sent = ArgumentCaptor.forClass(Message.class);
      verify(mailService).sendMessage(sent.capture());
      String body = sent.getValue().getBody();
      assertTrue(body, body.contains("7 days"));
      assertTrue(body, body.contains("Hello there"));
      assertTrue(body, body.contains("href=\"https://acme.example/portal/on-boarding?lang=en&amp;token=tok.en\""));
      assertEquals("jane@example.com", sent.getValue().getTo());
      verify(remindPasswordTokenService, never()).createToken(anyString(), anyString());
    }
  }

  @Test
  public void testSendOnboardingEmailWithoutMessageKeepsTheThreeArgumentContract() throws Exception {
    try (MockedStatic<MailUtils> mailUtils = Mockito.mockStatic(MailUtils.class)) {
      mailUtils.when(MailUtils::getSenderName).thenReturn("Acme");
      mailUtils.when(MailUtils::getSenderEmail).thenReturn("noreply@acme.example");
      assertTrue(passwordRecoveryService.sendOnboardingEmail(user(), Locale.FRENCH, new StringBuilder("https://acme.example/portal")));
      ArgumentCaptor<Message> sent = ArgumentCaptor.forClass(Message.class);
      verify(mailService).sendMessage(sent.capture());
      assertFalse(sent.getValue().getBody(), sent.getValue().getBody().contains("line-height:22px;\">"));
      assertTrue(sent.getValue().getBody(), sent.getValue().getBody().contains("lang=fr"));
    }
  }

  @Test
  public void testExternalRegistrationEmailStatesTheReminderValidity() throws Exception {
    try (MockedStatic<MailUtils> mailUtils = Mockito.mockStatic(MailUtils.class)) {
      mailUtils.when(MailUtils::getSenderName).thenReturn("Acme");
      mailUtils.when(MailUtils::getSenderEmail).thenReturn("noreply@acme.example");
      when(remindPasswordTokenService.createToken("jane@example.com", CookieTokenService.EXTERNAL_REGISTRATION_TOKEN)).thenReturn("ext.tok");

      String token = passwordRecoveryService.sendExternalRegisterEmail("admin",
                                                                       "jane@example.com",
                                                                       Locale.ENGLISH,
                                                                       null,
                                                                       new StringBuilder("https://acme.example/portal"),
                                                                       false,
                                                                       null);
      assertEquals("ext.tok", token);
      ArgumentCaptor<Message> sent = ArgumentCaptor.forClass(Message.class);
      verify(mailService).sendMessage(sent.capture());
      assertTrue(sent.getValue().getBody(), sent.getValue().getBody().contains("24 hours"));
      assertFalse(sent.getValue().getBody(), sent.getValue().getBody().contains("${"));
      verify(onboardingTokenService, never()).createToken(anyString(), anyString());
    }
  }

  @Test
  public void testOnboardingTokenValidity() {
    assertEquals(SEVEN_DAYS, passwordRecoveryService.getOnboardingTokenValidity());
  }

  /**
   * Onboard tokens are verified and deleted through their own issuer, the
   * other types through the password reminder's
   */
  @Test
  public void testTokensAreRoutedByType() throws Exception {
    when(organizationService.getUserHandler()).thenReturn(mock(UserHandler.class));
    PortalToken onboard = mock(PortalToken.class);
    when(onboard.isExpired()).thenReturn(false);
    when(onboard.getUsername()).thenReturn("jdoe");
    when(onboardingTokenService.getToken("tok.en", CookieTokenService.ONBOARD_TOKEN)).thenReturn(onboard);
    assertEquals("jdoe", passwordRecoveryService.verifyToken("tok.en", CookieTokenService.ONBOARD_TOKEN));
    verify(remindPasswordTokenService, never()).getToken(anyString(), anyString());

    assertNull(passwordRecoveryService.verifyToken("tok.en", CookieTokenService.FORGOT_PASSWORD_TOKEN));
    verify(remindPasswordTokenService).getToken("tok.en", CookieTokenService.FORGOT_PASSWORD_TOKEN);

    passwordRecoveryService.deleteToken("tok.en", CookieTokenService.ONBOARD_TOKEN);
    verify(onboardingTokenService).deleteToken("tok.en", CookieTokenService.ONBOARD_TOKEN);
    passwordRecoveryService.deleteToken("tok.en", CookieTokenService.FORGOT_PASSWORD_TOKEN);
    verify(remindPasswordTokenService).deleteToken("tok.en", CookieTokenService.FORGOT_PASSWORD_TOKEN);
  }

  @Test
  public void testRecoverEmailSetsTheLoginApartAndOffersAResetButton() {
    String body = passwordRecoveryService.buildRecoverEmailBody(user(), bundle, "https://acme.example/reset?token=t&lang=en");
    assertTrue(body, body.contains("Hi Jane,"));
    assertTrue(body, body.contains("Your login"));
    assertTrue(body, body.contains(">jdoe</strong>"));
    // no translation of the button yet: the English label stands in
    assertTrue(body, body.contains(">Reset password</a>"));
    assertTrue(body, body.contains("href=\"https://acme.example/reset?token=t&amp;lang=en\""));
    assertTrue(body, body.contains("Copy this address:"));
    assertFalse(body, body.contains("${"));
  }

  @Test
  public void testAccountCreatedEmailsCarryTheUsernameAndTheSignInLink() {
    String body = passwordRecoveryService.buildExternalConfirmationAccountEmailBody("Jane Doe",
                                                                                    "jdoe",
                                                                                    "https://acme.example/login",
                                                                                    bundle);
    assertTrue(body, body.contains("Your username is:"));
    assertTrue(body, body.contains(">jdoe</strong>"));
    assertTrue(body, body.contains(">Sign In</a>"));
    assertTrue(body, body.contains("Acme!"));
  }

  @Test
  public void testNamesAreEscapedInEveryEmail() {
    String evil = "<script>alert(1)</script>";
    User attacker = user();
    ((UserImpl) attacker).setDisplayName(evil);
    ((UserImpl) attacker).setFirstName(evil);
    String[] bodies = { passwordRecoveryService.buildOnboardingEmailBody(attacker, bundle, "https://acme.example/x", null, SEVEN_DAYS),
        passwordRecoveryService.buildRecoverEmailBody(attacker, bundle, "https://acme.example/x"),
        passwordRecoveryService.buildExternalEmailBody(evil, evil, "https://acme.example/x", bundle),
        passwordRecoveryService.buildExternalConfirmationAccountEmailBody(evil, evil, "https://acme.example/x", bundle) };
    for (String body : bodies) {
      assertFalse(body, body.contains("<script>"));
      assertTrue(body, body.contains("&lt;script&gt;"));
    }
  }

  @Test
  public void testGreetingHasNoDanglingSpaceWhenTheReaderIsUnknown() {
    String body = passwordRecoveryService.buildOnboardingEmailBody(null, bundle, "https://acme.example/x", null, SEVEN_DAYS);
    assertTrue(body, body.contains("Hello,"));
    assertFalse(body, body.contains("Hello ,"));
  }

  @Test
  public void testLanguageOfTheReaderIsOnTheDocument() throws Exception {
    try (MockedStatic<MailUtils> mailUtils = Mockito.mockStatic(MailUtils.class)) {
      mailUtils.when(MailUtils::getSenderName).thenReturn("Acme");
      mailUtils.when(MailUtils::getSenderEmail).thenReturn("noreply@acme.example");
      assertTrue(passwordRecoveryService.sendOnboardingEmail(user(), Locale.FRENCH, new StringBuilder("https://acme.example/portal")));
      ArgumentCaptor<Message> sent = ArgumentCaptor.forClass(Message.class);
      verify(mailService).sendMessage(sent.capture());
      // the test bundle has no locale, so the document falls back to English
      assertTrue(sent.getValue().getBody(), sent.getValue().getBody().startsWith("<!doctype html><html lang=\"en\""));
    }
  }

  @Test
  public void testDocumentFollowsTheLocaleOfTheBundle() {
    ResourceBundle arabic = new ResourceBundle() {
      @Override
      protected Object handleGetObject(String key) {
        return bundle.containsKey(key) ? bundle.getObject(key) : null;
      }

      @Override
      public java.util.Enumeration<String> getKeys() {
        return bundle.getKeys();
      }

      @Override
      public Locale getLocale() {
        return Locale.forLanguageTag("ar");
      }
    };
    String body = passwordRecoveryService.buildRecoverEmailBody(user(), arabic, "https://acme.example/x");
    assertTrue(body, body.startsWith("<!doctype html><html lang=\"ar\" dir=\"rtl\""));
    ResourceBundle root = new ResourceBundle() {
      @Override
      protected Object handleGetObject(String key) {
        return bundle.containsKey(key) ? bundle.getObject(key) : null;
      }

      @Override
      public java.util.Enumeration<String> getKeys() {
        return bundle.getKeys();
      }

      @Override
      public Locale getLocale() {
        return Locale.ROOT;
      }
    };
    assertTrue(passwordRecoveryService.buildRecoverEmailBody(user(), root, "https://acme.example/x").startsWith("<!doctype html><html lang=\"en\""));
  }

  @Test
  public void testLeadInEndsWithAColonUnlessTheTranslationAlreadyHasPunctuation() {
    assertTrue(passwordRecoveryService.buildOnboardingEmailBody(user(), bundle, "https://acme.example/x", null, SEVEN_DAYS)
                                      .contains("Click the link:"));
    for (String done : new String[] { "Click the link.", "Click the link:", "Cliquez sur le lien\u00a0:", "\u0627\u0646\u0642\u0631 \u0647\u0646\u0627\u060c" }) {
      ResourceBundle custom = new ResourceBundle() {
        @Override
        protected Object handleGetObject(String key) {
          return "onboarding.email.accessLink".equals(key) ? done : null;
        }

        @Override
        public Enumeration<String> getKeys() {
          return new Vector<String>().elements();
        }
      };
      String body = passwordRecoveryService.buildOnboardingEmailBody(user(), custom, "https://acme.example/x", null, SEVEN_DAYS);
      assertTrue(body, body.contains(">" + done + "<"));
    }
  }

  @Test
  public void testAnOnboardingLinkEndsOnceItsAccountHasSignedIn() throws Exception {
    long now = System.currentTimeMillis();
    long expiration = now + SEVEN_DAYS - TimeUnit.HOURS.toMillis(1);
    long issued = expiration - SEVEN_DAYS;
    PortalToken onboard = mock(PortalToken.class);
    when(onboard.isExpired()).thenReturn(false);
    when(onboard.getUsername()).thenReturn("jdoe");
    when(onboard.getExpirationTimeMillis()).thenReturn(expiration);
    when(onboardingTokenService.getToken("tok.en", CookieTokenService.ONBOARD_TOKEN)).thenReturn(onboard);
    UserHandler userHandler = mock(UserHandler.class);
    when(organizationService.getUserHandler()).thenReturn(userHandler);
    User user = user();
    user.setCreatedDate(new Date(issued - TimeUnit.DAYS.toMillis(1)));
    when(userHandler.findUserByName("jdoe", UserStatus.ANY)).thenReturn(user);

    user.setLastLoginTime(new Date(now - TimeUnit.HOURS.toMillis(2)));
    assertEquals("jdoe", passwordRecoveryService.verifyToken("tok.en", CookieTokenService.ONBOARD_TOKEN));
    // a sign-in at the very time the link is issued does not end it
    user.setLastLoginTime(new Date(issued));
    assertEquals("jdoe", passwordRecoveryService.verifyToken("tok.en", CookieTokenService.ONBOARD_TOKEN));
    // an account whose last sign-in is its creation, at the time the link is issued
    user.setCreatedDate(new Date(issued));
    user.setLastLoginTime(new Date(issued));
    assertEquals("jdoe", passwordRecoveryService.verifyToken("tok.en", CookieTokenService.ONBOARD_TOKEN));
    verify(onboardingTokenService, never()).deleteToken(anyString(), anyString());

    // the sign-in account creation records, after an issue time a raised
    // validity moves back
    user.setCreatedDate(new Date(issued + TimeUnit.MINUTES.toMillis(1)));
    user.setLastLoginTime(user.getCreatedDate());
    assertEquals("jdoe", passwordRecoveryService.verifyToken("tok.en", CookieTokenService.ONBOARD_TOKEN));
    verify(onboardingTokenService, never()).deleteToken(anyString(), anyString());

    user.setCreatedDate(new Date(issued - TimeUnit.DAYS.toMillis(1)));
    user.setLastLoginTime(new Date(now));
    assertNull(passwordRecoveryService.verifyToken("tok.en", CookieTokenService.ONBOARD_TOKEN));
    verify(onboardingTokenService).deleteToken("tok.en", CookieTokenService.ONBOARD_TOKEN);
    verify(onboardingTokenService, never()).deleteTokensByUsernameAndType(anyString(), anyString());
  }

  @Test
  public void testAnOnboardingLinkIsRefusedAndKeptWhenItsAccountCannotBeRead() throws Exception {
    PortalToken onboard = mock(PortalToken.class);
    when(onboard.isExpired()).thenReturn(false);
    when(onboard.getUsername()).thenReturn("jdoe");
    when(onboard.getExpirationTimeMillis()).thenReturn(System.currentTimeMillis() + SEVEN_DAYS);
    when(onboardingTokenService.getToken("tok.en", CookieTokenService.ONBOARD_TOKEN)).thenReturn(onboard);
    UserHandler userHandler = mock(UserHandler.class);
    when(organizationService.getUserHandler()).thenReturn(userHandler);
    when(userHandler.findUserByName("jdoe", UserStatus.ANY)).thenThrow(new IllegalStateException("store down"));

    assertNull(passwordRecoveryService.verifyToken("tok.en", CookieTokenService.ONBOARD_TOKEN));
    verify(onboardingTokenService, never()).deleteToken(anyString(), anyString());
    verify(onboardingTokenService, never()).deleteTokensByUsernameAndType(anyString(), anyString());
  }

  @Test
  public void testAForgotPasswordLinkIsNotEndedByASignIn() throws Exception {
    long now = System.currentTimeMillis();
    PortalToken forgot = mock(PortalToken.class);
    when(forgot.isExpired()).thenReturn(false);
    when(forgot.getUsername()).thenReturn("jdoe");
    when(remindPasswordTokenService.getToken("tok.en", CookieTokenService.FORGOT_PASSWORD_TOKEN)).thenReturn(forgot);
    UserHandler userHandler = mock(UserHandler.class);
    lenient().when(organizationService.getUserHandler()).thenReturn(userHandler);
    User user = user();
    user.setCreatedDate(new Date(now - TimeUnit.DAYS.toMillis(1)));
    user.setLastLoginTime(new Date(now));
    lenient().when(userHandler.findUserByName("jdoe", UserStatus.ANY)).thenReturn(user);

    assertEquals("jdoe", passwordRecoveryService.verifyToken("tok.en", CookieTokenService.FORGOT_PASSWORD_TOKEN));
  }

  /**
   * A password set from a reset link or an onboarding link ends every
   * session of the account: the link is followed outside any session of it
   */
  @Test
  public void testAPasswordSetFromALinkEndsEverySessionOfTheAccount() throws Exception {
    ChangePasswordConnector connector = connector();
    SessionRevocationService sessionRevocationService = mock(SessionRevocationService.class);
    when(organizationService.getUserHandler()).thenReturn(mock(UserHandler.class));
    try (MockedStatic<ExoContainerContext> container = Mockito.mockStatic(ExoContainerContext.class)) {
      container.when(() -> ExoContainerContext.getService(SessionRevocationService.class)).thenReturn(sessionRevocationService);

      assertTrue(passwordRecoveryService.changePass("tok.en", CookieTokenService.FORGOT_PASSWORD_TOKEN, "jdoe", "LongEnough1"));
      assertTrue(passwordRecoveryService.changePass("tok.en", CookieTokenService.ONBOARD_TOKEN, "jdoe", "LongEnough2"));
    }

    verify(connector).changePassword("jdoe", "LongEnough1");
    verify(connector).changePassword("jdoe", "LongEnough2");
    verify(sessionRevocationService, org.mockito.Mockito.times(2)).revokeSessions("jdoe", null);
  }

  /**
   * A revocation that fails is logged: the password stays changed and the
   * change is reported as done
   */
  @Test
  public void testAPasswordSetFromALinkIsDoneWhenTheRevocationFails() throws Exception {
    ChangePasswordConnector connector = connector();
    SessionRevocationService sessionRevocationService = mock(SessionRevocationService.class);
    doThrow(new IllegalStateException("cache down")).when(sessionRevocationService).revokeSessions("jdoe", null);
    when(organizationService.getUserHandler()).thenReturn(mock(UserHandler.class));
    try (MockedStatic<ExoContainerContext> container = Mockito.mockStatic(ExoContainerContext.class)) {
      container.when(() -> ExoContainerContext.getService(SessionRevocationService.class)).thenReturn(sessionRevocationService);

      assertTrue(passwordRecoveryService.changePass("tok.en", CookieTokenService.FORGOT_PASSWORD_TOKEN, "jdoe", "LongEnough1"));
    }

    verify(connector).changePassword("jdoe", "LongEnough1");
    verify(sessionRevocationService).revokeSessions("jdoe", null);
  }

  /**
   * The sessions end once the password set from a link is committed, so that
   * the revocation follows every sign-in the former password allowed
   */
  @Test
  public void testAPasswordSetFromALinkIsCommittedBeforeTheSessionsEnd() throws Exception {
    ChangePasswordConnector connector = connector();
    SessionRevocationService sessionRevocationService = mock(SessionRevocationService.class);
    when(organizationService.getUserHandler()).thenReturn(mock(UserHandler.class));
    List<String> events = new ArrayList<>();
    doAnswer(invocation -> events.add("write")).when(connector).changePassword("jdoe", "LongEnough1");
    doAnswer(invocation -> events.add("revoke")).when(sessionRevocationService).revokeSessions("jdoe", null);
    try (MockedStatic<ExoContainerContext> container = Mockito.mockStatic(ExoContainerContext.class);
         MockedStatic<RequestLifeCycle> lifeCycle = Mockito.mockStatic(RequestLifeCycle.class)) {
      container.when(() -> ExoContainerContext.getService(SessionRevocationService.class)).thenReturn(sessionRevocationService);
      lifeCycle.when(() -> RequestLifeCycle.restartTransaction()).thenAnswer(invocation -> events.add("commit"));

      assertTrue(passwordRecoveryService.changePass("tok.en", CookieTokenService.FORGOT_PASSWORD_TOKEN, "jdoe", "LongEnough1"));
    }

    assertEquals(List.of("write", "commit", "revoke"), events);
  }

  /**
   * A commit that fails still ends the sessions: the password may be stored
   */
  @Test
  public void testAPasswordSetFromALinkEndsTheSessionsWhenTheCommitFails() throws Exception {
    connector();
    SessionRevocationService sessionRevocationService = mock(SessionRevocationService.class);
    try (MockedStatic<ExoContainerContext> container = Mockito.mockStatic(ExoContainerContext.class);
         MockedStatic<RequestLifeCycle> lifeCycle = Mockito.mockStatic(RequestLifeCycle.class)) {
      container.when(() -> ExoContainerContext.getService(SessionRevocationService.class)).thenReturn(sessionRevocationService);
      lifeCycle.when(() -> RequestLifeCycle.restartTransaction()).thenThrow(new IllegalStateException("restart failed"));

      assertFalse(passwordRecoveryService.changePass("tok.en", CookieTokenService.FORGOT_PASSWORD_TOKEN, "jdoe", "LongEnough1"));
    }

    verify(sessionRevocationService).revokeSessions("jdoe", null);
  }

  /**
   * A password the connector refuses ends no session
   */
  @Test
  public void testAPasswordTheConnectorRefusesEndsNoSession() throws Exception {
    ChangePasswordConnector connector = connector();
    doThrow(new IllegalStateException("refused")).when(connector).changePassword("jdoe", "LongEnough1");
    try (MockedStatic<ExoContainerContext> container = Mockito.mockStatic(ExoContainerContext.class)) {
      assertFalse(passwordRecoveryService.changePass("tok.en", CookieTokenService.FORGOT_PASSWORD_TOKEN, "jdoe", "LongEnough1"));

      container.verify(() -> ExoContainerContext.getService(SessionRevocationService.class), never());
    }
  }

  private ChangePasswordConnector connector() {
    ChangePasswordConnector connector = mock(ChangePasswordConnector.class);
    when(connector.getName()).thenReturn("DefaultChangePasswordConnector");
    passwordRecoveryService.addConnector(connector);
    return connector;
  }

  private static User user() {
    UserImpl user = new UserImpl("jdoe");
    user.setFirstName("Jane");
    user.setLastName("Doe");
    user.setDisplayName("Jane Doe");
    user.setEmail("jane@example.com");
    user.setCreatedDate(new Date());
    return user;
  }

  @Test
  public void testRecoverPasswordEmailLinkStartsWithTheConfiguredAddress() throws Exception {
    assertRecoverLinkStartsWith("https://platform.example", "https://platform.example");
  }

  @Test
  public void testRecoverPasswordEmailLinkHasNoDoubleSlash() throws Exception {
    assertRecoverLinkStartsWith("  https://platform.example:8443/intranet/ ", "https://platform.example:8443/intranet");
  }

  @Test
  public void testRecoverPasswordEmailLinkUsesTheDefaultAddressWhenNoneIsConfigured() throws Exception {
    assertRecoverLinkStartsWith("   ", "http://localhost:8080");
    assertRecoverLinkStartsWith(null, "http://localhost:8080");
  }

  @Test
  public void testWarnsWhenTheAddressIsNotConfigured() {
    setSystemProperty(PropertyManager.DEVELOPING, "false");
    for (String value : new String[] { null, "  ", "http://localhost:8080", "http://localhost:8080/" }) {
      setSystemProperty(PasswordRecoveryServiceImpl.CONFIGURED_DOMAIN_URL_KEY, value);
      Log logger = mock(Log.class);
      PasswordRecoveryServiceImpl.log = logger;

      newPasswordRecoveryService();

      verify(logger).warn(argThat((String message) -> message.contains("exo.base.url") && message.contains("links of the mails")),
                          eq("http://localhost:8080"));
    }
  }

  @Test
  public void testRecoverPasswordEmailIsNotSentWhenNoLinkCanStartWithTheAddress() {
    for (String value : new String[] { "intranet.mycompany.com", "https://my platform.example" }) {
      assertFalse(value, sendRecoverPasswordEmail(value));
    }

    verifyNoInteractions(mailService);
  }

  @Test
  public void testOnboardingEmailIsNotSentWhenNoLinkCanStartWithItsAddress() {
    for (String value : new String[] { "intranet.mycompany.com", "https://my platform.example" }) {
      assertFalse(value,
                  passwordRecoveryService.sendOnboardingEmail(user(), Locale.ENGLISH, new StringBuilder(value)));
    }

    verifyNoInteractions(mailService);
  }

  @Test
  public void testWarnsWhenTheAddressIsNotAFullOne() {
    setSystemProperty(PropertyManager.DEVELOPING, "false");
    for (String value : new String[] { "intranet.mycompany.com", "https://my platform.example" }) {
      setSystemProperty(PasswordRecoveryServiceImpl.CONFIGURED_DOMAIN_URL_KEY, value);
      Log logger = mock(Log.class);
      PasswordRecoveryServiceImpl.log = logger;

      newPasswordRecoveryService();

      verify(logger).warn(argThat((String message) -> message.contains("exo.base.url") && message.contains("not a full address")),
                          eq(value));
    }
  }

  @Test
  public void testDoesNotWarnWhenTheAddressIsConfigured() {
    setSystemProperty(PropertyManager.DEVELOPING, "false");
    Log logger = mock(Log.class);
    PasswordRecoveryServiceImpl.log = logger;

    for (String value : new String[] { "https://platform.example", "http://platform.example", "HTTPS://platform.example" }) {
      setSystemProperty(PasswordRecoveryServiceImpl.CONFIGURED_DOMAIN_URL_KEY, value);
      newPasswordRecoveryService();
    }

    verifyNoInteractions(logger);
  }

  @Test
  public void testDoesNotWarnInDevelopmentMode() {
    setSystemProperty(PropertyManager.DEVELOPING, "true");
    Log logger = mock(Log.class);
    PasswordRecoveryServiceImpl.log = logger;

    for (String value : new String[] { null, "intranet.mycompany.com" }) {
      setSystemProperty(PasswordRecoveryServiceImpl.CONFIGURED_DOMAIN_URL_KEY, value);
      newPasswordRecoveryService();
    }

    verifyNoInteractions(logger);
  }

  private void assertRecoverLinkStartsWith(String configuredAddress, String expectedAddress) throws Exception {
    clearInvocations(mailService);
    try (MockedStatic<MailUtils> mailUtils = Mockito.mockStatic(MailUtils.class)) {
      mailUtils.when(MailUtils::getSenderName).thenReturn("Acme");
      mailUtils.when(MailUtils::getSenderEmail).thenReturn("noreply@acme.example");
      assertTrue(sendRecoverPasswordEmail(configuredAddress));
    }

    ArgumentCaptor<Message> sent = ArgumentCaptor.forClass(Message.class);
    verify(mailService).sendMessage(sent.capture());
    String body = sent.getValue().getBody();
    assertTrue(body, body.contains("href=\"" + expectedAddress + "/portal/forgot-password?token=rec.tok&amp;lang=en\""));
    assertFalse(body, body.contains("other.example"));
  }

  private boolean sendRecoverPasswordEmail(String configuredAddress) {
    setSystemProperty(PasswordRecoveryServiceImpl.CONFIGURED_DOMAIN_URL_KEY, configuredAddress);
    ResourceBundle withSubject = new ResourceBundle() {
      {
        setParent(bundle);
      }

      @Override
      protected Object handleGetObject(String key) {
        return "gatein.forgotPassword.email.subject".equals(key) ? "Reset your password" : null;
      }

      @Override
      public Enumeration<String> getKeys() {
        return bundle.getKeys();
      }
    };
    when(bundleService.getResourceBundle(any(String[].class), any(Locale.class))).thenReturn(withSubject);
    when(remindPasswordTokenService.createToken("jdoe", CookieTokenService.FORGOT_PASSWORD_TOKEN)).thenReturn("rec.tok");
    HttpServletRequest request = mock(HttpServletRequest.class);
    lenient().when(request.getScheme()).thenReturn("http");
    lenient().when(request.getServerName()).thenReturn("other.example");
    lenient().when(request.getServerPort()).thenReturn(8081);
    ServletContext servletContext = mock(ServletContext.class);
    when(request.getServletContext()).thenReturn(servletContext);
    ServletContext portalContext = mock(ServletContext.class);
    when(portalContext.getContextPath()).thenReturn("/portal");
    PortalContainer container = mock(PortalContainer.class);
    when(container.getPortalContext()).thenReturn(portalContext);

    try (MockedStatic<PortalContainer> portal = Mockito.mockStatic(PortalContainer.class)) {
      portal.when(() -> PortalContainer.getCurrentInstance(servletContext)).thenReturn(container);

      return passwordRecoveryService.sendRecoverPasswordEmail(user(), Locale.ENGLISH, request);
    }
  }

  private PasswordRecoveryServiceImpl newPasswordRecoveryService() {
    InitParams initParams = new InitParams();
    ValueParam connector = new ValueParam();
    connector.setName("changePasswordConnector");
    connector.setValue("DefaultChangePasswordConnector");
    initParams.addParameter(connector);
    return new PasswordRecoveryServiceImpl(initParams,
                                           organizationService,
                                           mailService,
                                           bundleService,
                                           remindPasswordTokenService,
                                           onboardingTokenService,
                                           cookieTokenService,
                                           webAppController,
                                           brandingService);
  }

  private static void setSystemProperty(String name, String value) {
    if (value == null) {
      System.clearProperty(name);
    } else {
      System.setProperty(name, value);
    }
    // the property manager caches the values it has read
    PropertyManager.refresh();
  }

  private static int countOf(String text, String part) {
    int count = 0;
    int index = text.indexOf(part);
    while (index >= 0) {
      count++;
      index = text.indexOf(part, index + part.length());
    }
    return count;
  }

}
