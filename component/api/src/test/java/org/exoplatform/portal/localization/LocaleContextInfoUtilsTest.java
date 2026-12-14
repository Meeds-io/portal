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
package org.exoplatform.portal.localization;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.when;

import java.util.List;
import java.util.Locale;
import java.util.Set;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.mockito.MockedStatic;
import org.mockito.invocation.InvocationOnMock;

import org.exoplatform.portal.config.model.PortalConfig;
import org.exoplatform.services.resources.LocaleContextInfo;

import jakarta.servlet.http.Cookie;
import jakarta.servlet.http.HttpServletRequest;

public class LocaleContextInfoUtilsTest {

  private static final Locale                  PT_BR = new Locale("pt", "BR");

  private MockedStatic<LocaleContextInfoUtils> utils;

  private PortalConfig                         site;

  private HttpServletRequest                   request;

  @Before
  public void setup() {
    utils = mockStatic(LocaleContextInfoUtils.class, InvocationOnMock::callRealMethod);
    utils.when(LocaleContextInfoUtils::getSupportedLocales)
         .thenReturn(Set.of(Locale.ENGLISH, Locale.FRENCH, Locale.GERMAN, PT_BR));
    site = mock(PortalConfig.class);
    when(site.getId()).thenReturn(12L);
    request = mock(HttpServletRequest.class);
  }

  @After
  public void teardown() {
    utils.close();
  }

  @Test
  public void testConfiguredLocaleIsOneOfThePlatformLanguages() {
    assertEquals(Locale.FRENCH, LocaleContextInfoUtils.getConfiguredLocale("fr"));
    assertEquals(PT_BR, LocaleContextInfoUtils.getConfiguredLocale("pt-BR"));
    assertEquals(PT_BR, LocaleContextInfoUtils.getConfiguredLocale("pt_BR"));
    assertNull(LocaleContextInfoUtils.getConfiguredLocale("pt"));
    assertNull(LocaleContextInfoUtils.getConfiguredLocale("it"));
    assertNull(LocaleContextInfoUtils.getConfiguredLocale(" "));
    assertNull(LocaleContextInfoUtils.getConfiguredLocale(null));
  }

  @Test
  public void testSiteLocalesAreTheSiteLanguagesThePlatformHasInTheSiteOrder() {
    when(site.getProperty(LocaleContextInfoUtils.SITE_LANGUAGES_PROPERTY)).thenReturn("pt-BR, fr,it,fr,en");
    assertEquals(List.of(PT_BR, Locale.FRENCH, Locale.ENGLISH), LocaleContextInfoUtils.getSiteLocales(site));

    when(site.getProperty(LocaleContextInfoUtils.SITE_LANGUAGES_PROPERTY)).thenReturn(null);
    assertTrue(LocaleContextInfoUtils.getSiteLocales(site).isEmpty());
    assertTrue(LocaleContextInfoUtils.getSiteLocales(null).isEmpty());
  }

  @Test
  public void testSiteWithLanguagesCompletesTheContextWithItsChoiceCookie() {
    when(site.getProperty(LocaleContextInfoUtils.SITE_LANGUAGES_PROPERTY)).thenReturn("fr,de");
    when(site.getLocale()).thenReturn("de");
    when(request.getCookies()).thenReturn(new Cookie[] { new Cookie("LOCALE", "en"),
                                                         new Cookie("SITE_LOCALE_13", "en"),
                                                         new Cookie("SITE_LOCALE_12", "pt-BR") });
    LocaleContextInfo context = new LocaleContextInfo();
    LocaleContextInfoUtils.setSiteLocales(context, site, request);

    assertTrue(context.hasSiteLocales());
    assertEquals(List.of(Locale.FRENCH, Locale.GERMAN), context.getSiteLocales());
    assertEquals(Locale.GERMAN, context.getPortalLocale());
    assertEquals("The choice kept for this site, not another site's", PT_BR, context.getSiteChoiceLocale());
  }

  @Test
  public void testSiteDefaultIsItsFirstLanguageWhenItsOwnIsNotOffered() {
    when(site.getProperty(LocaleContextInfoUtils.SITE_LANGUAGES_PROPERTY)).thenReturn("fr,de");
    when(site.getLocale()).thenReturn("en");
    LocaleContextInfo context = new LocaleContextInfo();
    LocaleContextInfoUtils.setSiteLocales(context, site, request);
    assertEquals(Locale.FRENCH, context.getPortalLocale());

    when(site.getLocale()).thenReturn(null);
    context = new LocaleContextInfo();
    LocaleContextInfoUtils.setSiteLocales(context, site, request);
    assertEquals(Locale.FRENCH, context.getPortalLocale());
    assertEquals(Locale.FRENCH, LocaleContextInfoUtils.getSiteDefaultLocale(null, List.of(Locale.FRENCH, Locale.GERMAN)));
  }

  @Test
  public void testRequestNamingNoLanguageBringsNoBrowserLanguage() {
    when(site.getProperty(LocaleContextInfoUtils.SITE_LANGUAGES_PROPERTY)).thenReturn("fr,en");
    LocaleContextInfo context = new LocaleContextInfo();
    // What a servlet container answers for a request without the header: its own language
    context.setBrowserLocales(List.of(Locale.ENGLISH));
    when(request.getHeader("Accept-Language")).thenReturn(null);
    LocaleContextInfoUtils.setSiteLocales(context, site, request);
    assertNull(context.getBrowserLocales());

    context = new LocaleContextInfo();
    context.setBrowserLocales(List.of(Locale.ENGLISH));
    when(request.getHeader("Accept-Language")).thenReturn("en");
    LocaleContextInfoUtils.setSiteLocales(context, site, request);
    assertEquals(List.of(Locale.ENGLISH), context.getBrowserLocales());
  }

  @Test
  public void testSiteWithoutLanguagesLeavesTheContextUnchanged() {
    when(request.getCookies()).thenReturn(new Cookie[] { new Cookie("SITE_LOCALE_12", "fr") });
    LocaleContextInfo context = new LocaleContextInfo();
    LocaleContextInfoUtils.setSiteLocales(context, site, request);

    assertFalse(context.hasSiteLocales());
    assertNull(context.getPortalLocale());
    assertNull(context.getSiteChoiceLocale());
  }

  @Test
  public void testRequestWithoutASiteLeavesTheContextUnchanged() {
    when(request.getCookies()).thenReturn(new Cookie[] { new Cookie("SITE_LOCALE_12", "fr") });
    LocaleContextInfo context = new LocaleContextInfo();
    context.setBrowserLocales(List.of(Locale.ENGLISH));
    LocaleContextInfoUtils.setSiteLocales(context, null, request);

    assertFalse(context.hasSiteLocales());
    assertNull(context.getPortalLocale());
    assertNull(context.getSiteChoiceLocale());
    assertEquals(List.of(Locale.ENGLISH), context.getBrowserLocales());
  }

}
