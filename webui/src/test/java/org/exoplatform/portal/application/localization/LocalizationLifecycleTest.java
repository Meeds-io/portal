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
package org.exoplatform.portal.application.localization;

import static org.mockito.Mockito.*;

import java.util.Locale;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.Mock;
import org.mockito.junit.MockitoJUnitRunner;

import org.exoplatform.container.ExoContainer;
import org.exoplatform.portal.application.PortalRequestContext;
import org.exoplatform.services.organization.OrganizationService;
import org.exoplatform.services.organization.UserProfileHandler;
import org.exoplatform.services.organization.idm.UserProfileAttributeWriter;
import org.exoplatform.services.resources.LocaleConfigService;
import org.exoplatform.services.resources.LocaleContextInfo;
import org.exoplatform.services.resources.LocalePolicy;
import org.exoplatform.web.application.Application;
import org.exoplatform.web.application.RequestContext;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.http.HttpSession;

@RunWith(MockitoJUnitRunner.class)
public class LocalizationLifecycleTest {

  @Mock
  LocaleContextInfo                                         localeContext;

  @Mock
  Application                                               app;

  @Mock
  ExoContainer                                              container;

  @Mock
  LocalePolicy                                              localePolicy;

  @Mock
  LocaleConfigService                                       localeConfigService;

  @Mock
  OrganizationService                                       organizationService;

  @Mock
  HttpServletRequest                                        request;

  @Mock
  PortalRequestContext                                      reqCtx;

  @Mock
  HttpServletResponse                                       response;

  @Mock
  HttpSession                                               session;

  @Before
  public void setup() {
    lenient().when(reqCtx.getLocaleContextInfo()).thenReturn(localeContext);
    lenient().when(app.getApplicationServiceContainer()).thenReturn(container);
    lenient().when(container.getComponentInstanceOfType(LocalePolicy.class)).thenReturn(localePolicy);
    lenient().when(container.getComponentInstanceOfType(LocaleConfigService.class)).thenReturn(localeConfigService);
    lenient().when(container.getComponentInstanceOfType(OrganizationService.class)).thenReturn(organizationService);
    lenient().when(reqCtx.getRequest()).thenReturn(request);
  }

  @Test
  public void testSaveProfileLocaleOnlyWhenProfileHoldsNoSupportedLanguage() throws Exception {
    LocalizationLifecycle localizationLifecycle = new LocalizationLifecycle();
    localizationLifecycle.onInit(app);
    localizationLifecycle.onStartRequest(app, null);
    verifyNoInteractions(reqCtx);

    when(reqCtx.resolveLocale(localePolicy)).thenReturn(Locale.FRENCH);
    localizationLifecycle.onStartRequest(app, reqCtx);
    verify(reqCtx, never()).setAttribute(anyString(), any());

    when(request.getRemoteUser()).thenReturn("test");
    localizationLifecycle.onStartRequest(app, reqCtx);
    verify(reqCtx, times(1)).setAttribute(LocalizationLifecycle.SAVE_PROFILE_LOCALE_ATTR, true);

    // A profile holding a supported language is left as it is, whatever
    // language the request resolves to
    when(localeContext.getUserProfileLocale()).thenReturn(Locale.ENGLISH);
    when(localeContext.getLocaleIfLangSupported(Locale.ENGLISH)).thenReturn(Locale.ENGLISH);
    localizationLifecycle.onStartRequest(app, reqCtx);
    verify(reqCtx, times(1)).setAttribute(LocalizationLifecycle.SAVE_PROFILE_LOCALE_ATTR, true);
    verify(reqCtx, never()).setAttribute(LocalizationLifecycle.TRANSIENT_LOCALE_ATTR, true);
  }

  @Test
  public void testLanguageOfTheAddressIsNotSaved() throws Exception {
    LocalizationLifecycle localizationLifecycle = new LocalizationLifecycle();
    localizationLifecycle.onInit(app);

    lenient().when(request.getRemoteUser()).thenReturn("test");
    when(reqCtx.getRequestLocale()).thenReturn(Locale.FRENCH);
    when(reqCtx.resolveLocale(localePolicy)).thenReturn(Locale.FRENCH);
    localizationLifecycle.onStartRequest(app, reqCtx);
    verify(reqCtx, times(1)).setAttribute(LocalizationLifecycle.TRANSIENT_LOCALE_ATTR, true);
    verify(reqCtx, never()).setAttribute(LocalizationLifecycle.SAVE_PROFILE_LOCALE_ATTR, true);
  }

  @Test
  public void testRefusedLanguageOfTheAddressIsNotTransient() throws Exception {
    LocalizationLifecycle localizationLifecycle = new LocalizationLifecycle();
    localizationLifecycle.onInit(app);

    // The address asks for a language the policy refused
    when(reqCtx.getRequestLocale()).thenReturn(Locale.CHINESE);
    when(reqCtx.resolveLocale(localePolicy)).thenReturn(Locale.ENGLISH);
    localizationLifecycle.onStartRequest(app, reqCtx);
    verify(reqCtx, never()).setAttribute(LocalizationLifecycle.TRANSIENT_LOCALE_ATTR, true);
  }

  @Test
  public void testLanguageOfASiteRuleIsNotSaved() throws Exception {
    LocalizationLifecycle localizationLifecycle = new LocalizationLifecycle();
    localizationLifecycle.onInit(app);

    lenient().when(request.getRemoteUser()).thenReturn("test");
    when(localeContext.hasSiteLocales()).thenReturn(true);
    when(reqCtx.resolveLocale(localePolicy)).thenReturn(Locale.GERMAN);
    localizationLifecycle.onStartRequest(app, reqCtx);
    verify(reqCtx, times(1)).setAttribute(LocalizationLifecycle.TRANSIENT_LOCALE_ATTR, true);
    verify(reqCtx, never()).setAttribute(LocalizationLifecycle.SAVE_PROFILE_LOCALE_ATTR, true);
  }

  @Test
  public void testTransientLanguageWritesNoProfileNoCookieNoSession() throws Exception {
    LocalizationLifecycle localizationLifecycle = new LocalizationLifecycle();
    localizationLifecycle.onInit(app);
    RequestContext.setCurrentInstance(reqCtx);
    try {
      when(reqCtx.getLocale()).thenReturn(Locale.FRENCH);
      when(reqCtx.getAttribute(LocalizationLifecycle.TRANSIENT_LOCALE_ATTR)).thenReturn(true);
      // Even when the two saving triggers are met
      lenient().when(reqCtx.getAttribute(LocalizationLifecycle.SAVE_PROFILE_LOCALE_ATTR)).thenReturn(true);
      lenient().when(reqCtx.getRemoteUser()).thenReturn("test");
      lenient().when(reqCtx.getResponse()).thenReturn(response);
      lenient().when(request.getSession(false)).thenReturn(session);
      lenient().when(session.getAttribute("org.gatein.LAST_LOCALE")).thenReturn("en");

      localizationLifecycle.onEndRequest(app, reqCtx);

      verifyNoInteractions(organizationService, response);
      verify(session, never()).setAttribute(anyString(), any());
    } finally {
      RequestContext.setCurrentInstance(null);
    }
  }

  @Test
  public void testChangedLanguageOfAUserWithAProfileLanguageWritesNoProfile() throws Exception {
    LocalizationLifecycle localizationLifecycle = new LocalizationLifecycle();
    localizationLifecycle.onInit(app);
    RequestContext.setCurrentInstance(reqCtx);
    try {
      when(reqCtx.getLocale()).thenReturn(Locale.FRENCH);
      when(reqCtx.getRemoteUser()).thenReturn("test");
      when(request.getSession(false)).thenReturn(session);
      when(session.getAttribute("org.gatein.LAST_LOCALE")).thenReturn("en");

      localizationLifecycle.onEndRequest(app, reqCtx);

      verifyNoInteractions(organizationService);
      verify(session).setAttribute("org.gatein.LOCALE", "fr");
      verify(session).setAttribute("org.gatein.LAST_LOCALE", "fr");
    } finally {
      RequestContext.setCurrentInstance(null);
    }
  }

  @Test
  public void testChangedLanguageOfAVisitorIsKeptInTheLocaleCookie() throws Exception {
    LocalizationLifecycle localizationLifecycle = new LocalizationLifecycle();
    localizationLifecycle.onInit(app);
    RequestContext.setCurrentInstance(reqCtx);
    try {
      when(reqCtx.getLocale()).thenReturn(Locale.FRENCH);
      when(reqCtx.getResponse()).thenReturn(response);
      when(request.getSession(false)).thenReturn(session);
      when(session.getAttribute("org.gatein.LAST_LOCALE")).thenReturn("en");

      localizationLifecycle.onEndRequest(app, reqCtx);

      verify(response).addCookie(argThat(cookie -> "LOCALE".equals(cookie.getName()) && "fr".equals(cookie.getValue())));
    } finally {
      RequestContext.setCurrentInstance(null);
    }
  }

  @Test
  public void testProfileLanguageIsWrittenAlone() throws Exception {
    LocalizationLifecycle localizationLifecycle = new LocalizationLifecycle();
    localizationLifecycle.onInit(app);
    RequestContext.setCurrentInstance(reqCtx);
    try {
      UserProfileHandler attributeWriter = mock(UserProfileHandler.class,
                                                withSettings().extraInterfaces(UserProfileAttributeWriter.class));
      when(organizationService.getUserProfileHandler()).thenReturn(attributeWriter);
      when(reqCtx.getLocale()).thenReturn(Locale.FRENCH);
      when(reqCtx.getRemoteUser()).thenReturn("test");
      when(reqCtx.getAttribute(LocalizationLifecycle.TRANSIENT_LOCALE_ATTR)).thenReturn(null);
      when(reqCtx.getAttribute(LocalizationLifecycle.SAVE_PROFILE_LOCALE_ATTR)).thenReturn(true);

      localizationLifecycle.onEndRequest(app, reqCtx);

      verify((UserProfileAttributeWriter) attributeWriter).saveAttribute("test", "user.language", "fr");
      verify(attributeWriter, never()).saveUserProfile(any(), anyBoolean());
      verify(attributeWriter, never()).findUserProfileByName(anyString());
    } finally {
      RequestContext.setCurrentInstance(null);
    }
  }

}
