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
package org.exoplatform.portal.application.localization;

import static org.junit.Assert.assertEquals;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.mock;

import java.util.List;
import java.util.Locale;
import java.util.Set;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.Mock;
import org.mockito.junit.MockitoJUnitRunner;

import org.exoplatform.services.resources.LocaleConfig;
import org.exoplatform.services.resources.LocaleConfigService;
import org.exoplatform.services.resources.LocaleContextInfo;

@RunWith(MockitoJUnitRunner.class)
public class DefaultLocalePolicyServiceTest {

  private static final Locale        PT_BR = new Locale("pt", "BR");

  @Mock
  private LocaleConfigService        localeConfigService;

  private DefaultLocalePolicyService localePolicy;

  @Before
  public void setup() {
    LocaleConfig english = localeConfig(Locale.ENGLISH);
    List<LocaleConfig> localeConfigs = List.of(english,
                                               localeConfig(Locale.FRENCH),
                                               localeConfig(Locale.GERMAN),
                                               localeConfig(PT_BR));
    lenient().when(localeConfigService.getLocalConfigs()).thenReturn(localeConfigs);
    lenient().when(localeConfigService.getDefaultLocaleConfig()).thenReturn(english);
    localePolicy = new DefaultLocalePolicyService(localeConfigService, null);
  }

  @Test
  public void testConfiguredLanguageOfTheAddressIsUsed() {
    LocaleContextInfo context = newContext();
    context.setUserProfileLocale(Locale.ENGLISH);
    context.setRemoteUser("test");
    context.setRequestLocale(Locale.FRENCH);
    assertEquals(Locale.FRENCH, localePolicy.determineLocale(context));

    context.setRequestLocale(PT_BR);
    assertEquals(PT_BR, localePolicy.determineLocale(context));
  }

  @Test
  public void testUnconfiguredLanguageOfTheAddressIsRefused() {
    LocaleContextInfo context = newContext();
    context.setUserProfileLocale(Locale.GERMAN);
    context.setRemoteUser("test");
    // Neither a language outside the platform's ones, nor the bare language
    // of a configured regional one
    context.setRequestLocale(Locale.ITALIAN);
    assertEquals(Locale.GERMAN, localePolicy.determineLocale(context));
    context.setRequestLocale(new Locale("pt"));
    assertEquals(Locale.GERMAN, localePolicy.determineLocale(context));
  }

  @Test
  public void testSiteLanguageIsTheVisitorChoiceFirst() {
    LocaleContextInfo context = newSiteContext();
    context.setSiteChoiceLocale(Locale.GERMAN);
    context.setBrowserLocales(List.of(Locale.FRENCH));
    assertEquals(Locale.GERMAN, localePolicy.determineLocale(context));
  }

  @Test
  public void testSiteChoiceOutsideTheSiteLanguagesIsIgnored() {
    LocaleContextInfo context = newSiteContext();
    // A language the site offered once, or a forged cookie
    context.setSiteChoiceLocale(PT_BR);
    context.setBrowserLocales(List.of(Locale.GERMAN));
    assertEquals(Locale.GERMAN, localePolicy.determineLocale(context));
  }

  @Test
  public void testSiteLanguageIsTheFirstBrowserLanguageTheSiteOffers() {
    LocaleContextInfo context = newSiteContext();
    context.setBrowserLocales(List.of(Locale.ITALIAN, Locale.CANADA_FRENCH, Locale.GERMAN));
    assertEquals(Locale.FRENCH, localePolicy.determineLocale(context));
  }

  @Test
  public void testSiteLanguageIsTheSiteDefaultWhenTheBrowserLanguageIsNotOffered() {
    LocaleContextInfo context = newSiteContext();
    context.setBrowserLocales(List.of(Locale.ITALIAN));
    assertEquals(Locale.GERMAN, localePolicy.determineLocale(context));

    // No usable site default: the first language of the site
    context.setPortalLocale(Locale.ENGLISH);
    assertEquals(Locale.FRENCH, localePolicy.determineLocale(context));
    context.setPortalLocale(null);
    assertEquals(Locale.FRENCH, localePolicy.determineLocale(context));
  }

  @Test
  public void testSiteLanguageDoesNotConsultProfileCookieOrSession() {
    LocaleContextInfo context = newSiteContext();
    context.setRemoteUser("test");
    context.setUserProfileLocale(Locale.ENGLISH);
    context.setCookieLocales(List.of(Locale.ENGLISH));
    context.setSessionLocale(Locale.ENGLISH);
    assertEquals(Locale.GERMAN, localePolicy.determineLocale(context));
  }

  @Test
  public void testLanguageOfTheAddressWinsOverTheSiteRule() {
    LocaleContextInfo context = newSiteContext();
    context.setSiteChoiceLocale(Locale.GERMAN);
    context.setRequestLocale(Locale.FRENCH);
    assertEquals(Locale.FRENCH, localePolicy.determineLocale(context));
  }

  @Test
  public void testSiteWithoutLanguagesResolvesAsBefore() {
    LocaleContextInfo context = newContext();
    context.setRemoteUser("test");
    context.setUserProfileLocale(Locale.FRENCH);
    context.setSiteChoiceLocale(Locale.GERMAN);
    context.setPortalLocale(Locale.GERMAN);
    assertEquals(Locale.FRENCH, localePolicy.determineLocale(context));
  }

  private LocaleContextInfo newSiteContext() {
    LocaleContextInfo context = newContext();
    context.setSiteLocales(List.of(Locale.FRENCH, Locale.GERMAN));
    context.setPortalLocale(Locale.GERMAN);
    return context;
  }

  private LocaleContextInfo newContext() {
    LocaleContextInfo context = new LocaleContextInfo();
    context.setSupportedLocales(Set.of(Locale.ENGLISH, Locale.FRENCH, Locale.GERMAN, PT_BR));
    return context;
  }

  private LocaleConfig localeConfig(Locale locale) {
    LocaleConfig localeConfig = mock(LocaleConfig.class);
    lenient().when(localeConfig.getLocale()).thenReturn(locale);
    return localeConfig;
  }

}
