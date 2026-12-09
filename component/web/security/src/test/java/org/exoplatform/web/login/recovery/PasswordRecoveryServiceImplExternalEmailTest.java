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
package org.exoplatform.web.login.recovery;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.io.Reader;
import java.io.StringReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Locale;
import java.util.PropertyResourceBundle;
import java.util.ResourceBundle;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.MockedStatic;
import org.mockito.Mockito;
import org.mockito.junit.jupiter.MockitoExtension;

import org.exoplatform.commons.utils.MailUtils;
import org.exoplatform.container.xml.InitParams;
import org.exoplatform.container.xml.ValueParam;
import org.exoplatform.portal.branding.BrandingService;
import org.exoplatform.services.mail.MailService;
import org.exoplatform.services.mail.Message;
import org.exoplatform.services.organization.OrganizationService;
import org.exoplatform.services.organization.User;
import org.exoplatform.services.organization.UserHandler;
import org.exoplatform.services.resources.ResourceBundleService;
import org.exoplatform.web.WebAppController;
import org.exoplatform.web.security.security.CookieTokenService;
import org.exoplatform.web.security.security.RemindPasswordTokenService;

/**
 * Renders the email inviting an external person to a space with the English
 * source bundle the portal ships, so that a key the template or the subject
 * reads and the bundle does not hold shows up as an unresolved key.
 */
@ExtendWith(MockitoExtension.class)
class PasswordRecoveryServiceImplExternalEmailTest {

  private static final Path          WEBUI_EN_BUNDLE = Path.of("../../../web/portal/src/main/resources/locale/portal/webui_en.properties");

  private static final String        SENDER          = "john";

  private static final String        SENDER_NAME     = "John Smith";

  private static final String        SPACE_NAME      = "Marketing";

  private static final String        COMPANY_NAME    = "Acme";

  @Mock
  private OrganizationService        organizationService;

  @Mock
  private UserHandler                userHandler;

  @Mock
  private MailService                mailService;

  @Mock
  private ResourceBundleService      resourceBundleService;

  @Mock
  private RemindPasswordTokenService remindPasswordTokenService;

  @Mock
  private CookieTokenService         cookieTokenService;

  @Mock
  private WebAppController           webAppController;

  @Mock
  private BrandingService            brandingService;

  private ResourceBundle             bundle;

  private PasswordRecoveryServiceImpl passwordRecoveryService;

  @BeforeEach
  void setUp() throws Exception {
    try (Reader reader = Files.newBufferedReader(WEBUI_EN_BUNDLE, StandardCharsets.UTF_8)) {
      bundle = new PropertyResourceBundle(reader);
    }
    InitParams initParams = new InitParams();
    ValueParam connectorParam = new ValueParam();
    connectorParam.setName("changePasswordConnector");
    connectorParam.setValue("default");
    initParams.addParameter(connectorParam);
    passwordRecoveryService = new PasswordRecoveryServiceImpl(initParams,
                                                              organizationService,
                                                              mailService,
                                                              resourceBundleService,
                                                              remindPasswordTokenService,
                                                              cookieTokenService,
                                                              webAppController,
                                                              brandingService);
  }

  @Test
  void spaceInvitationReadsKeysTheEnglishBundleHolds() throws Exception {
    Message message = sendSpaceInvitation();

    assertFalse(message.getSubject().contains("external.email."), message.getSubject());
    assertFalse(message.getBody().contains("external.email."), message.getBody());
  }

  /**
   * The sentence puts the sender before the invitation wording, and that
   * wording is not "You have been invited by", the 7.1.x line's, which a
   * translation sync can write back on this branch and which makes the email
   * address the sender. The wording itself belongs to the translators: the
   * expected texts are read from the bundle, so a change of wording through
   * Crowdin keeps this test green.
   */
  @Test
  void spaceInvitationNamesTheSenderAsTheOneWhoInvites() throws Exception {
    Message message = sendSpaceInvitation();

    assertFalse(message.getBody().contains(SENDER_NAME + " You have been invited by"), message.getBody());

    assertEquals(bundle.getString("external.email.invitation.subject") + " " + SPACE_NAME + " "
        + bundle.getString("external.email.on") + " " + COMPANY_NAME, message.getSubject());
    String invitationLine = SENDER_NAME + " " + bundle.getString("external.email.invitation.invitesYou") + " " + SPACE_NAME
        + " " + bundle.getString("external.email.on") + " " + COMPANY_NAME;
    assertTrue(message.getBody().contains(invitationLine), message.getBody());
    assertTrue(message.getBody().contains(bundle.getString("external.email.invitation.createAccount")), message.getBody());
    assertTrue(message.getBody().contains(bundle.getString("external.email.invitation.bye")), message.getBody());
  }

  /**
   * A translation sync can remove labels from the bundle: the invitation is
   * still sent, the missing label shown as its key, since the caller records an
   * invitation only once it is sent. Mutant: the subject read by
   * {@link ResourceBundle#getString(String)} throws, and no email goes out.
   */
  @Test
  void spaceInvitationIsSentWhenTheBundleLacksItsLabels() throws Exception {
    bundle = new PropertyResourceBundle(new StringReader("external.email.hello=Hello"));

    Message message = sendSpaceInvitation();

    assertTrue(message.getSubject().startsWith("external.email.invitation.subject " + SPACE_NAME), message.getSubject());
    assertTrue(message.getBody().contains("external.email.invitation.invitesYou"), message.getBody());
  }

  private Message sendSpaceInvitation() throws Exception {
    when(resourceBundleService.getSharedResourceBundleNames()).thenReturn(new String[] { "locale.portal.webui" });
    when(resourceBundleService.getResourceBundle(Mockito.<String[]> any(), eq(Locale.ENGLISH))).thenReturn(bundle);
    when(remindPasswordTokenService.createToken(anyString(), anyString())).thenReturn("token");
    when(organizationService.getUserHandler()).thenReturn(userHandler);
    User sender = mock(User.class);
    when(sender.getDisplayName()).thenReturn(SENDER_NAME);
    when(userHandler.findUserByName(SENDER)).thenReturn(sender);
    when(brandingService.getCompanyName()).thenReturn(COMPANY_NAME);

    try (MockedStatic<MailUtils> mailUtils = Mockito.mockStatic(MailUtils.class)) {
      mailUtils.when(MailUtils::getSenderName).thenReturn(COMPANY_NAME);
      mailUtils.when(MailUtils::getSenderEmail).thenReturn("noreply@acme.com");
      passwordRecoveryService.sendExternalRegisterEmail(SENDER,
                                                        "guest@example.com",
                                                        Locale.ENGLISH,
                                                        SPACE_NAME,
                                                        new StringBuilder("https://acme.com/portal"),
                                                        true,
                                                        null);
    }
    ArgumentCaptor<Message> messageCaptor = ArgumentCaptor.forClass(Message.class);
    verify(mailService).sendMessage(messageCaptor.capture());
    return messageCaptor.getValue();
  }
}
