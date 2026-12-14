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
package org.exoplatform.portal.webui.test;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doCallRealMethod;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.List;
import java.util.Locale;
import java.util.ResourceBundle;

import jakarta.servlet.http.HttpServletRequest;

import org.junit.AfterClass;
import org.junit.BeforeClass;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.MockedStatic;
import org.mockito.Mockito;
import org.mockito.junit.MockitoJUnitRunner;

import org.exoplatform.commons.utils.ExpressionUtil;
import org.exoplatform.container.ExoContainer;
import org.exoplatform.container.ExoContainerContext;
import org.exoplatform.portal.application.PortalRequestContext;
import org.exoplatform.portal.config.UserPortalConfig;
import org.exoplatform.portal.config.UserPortalConfigService;
import org.exoplatform.portal.localization.LocaleContextInfoUtils;
import org.exoplatform.portal.mop.SiteType;
import org.exoplatform.portal.mop.page.PageContext;
import org.exoplatform.portal.mop.page.PageState;
import org.exoplatform.portal.mop.user.UserNode;
import org.exoplatform.portal.webui.portal.UIPortal;
import org.exoplatform.services.resources.LocaleContextInfo;
import org.exoplatform.services.resources.LocalePolicy;
import org.exoplatform.web.application.Application;

import junit.framework.TestCase;

@RunWith(MockitoJUnitRunner.Silent.class)
public class PortalRequestContextTest extends TestCase {

  private static MockedStatic<ExpressionUtil> EXPRESSION_UTIL;

  @BeforeClass
  public static void beforeClass() {
    EXPRESSION_UTIL = mockStatic(ExpressionUtil.class);
  }

  @AfterClass
  public static void afterClass() {
    EXPRESSION_UTIL.close();
  }

  @Test
  public void testGetTitle() throws Exception {

    PortalRequestContext prc = mock(PortalRequestContext.class);
    HttpServletRequest request = mock(HttpServletRequest.class, Mockito.CALLS_REAL_METHODS);
    ExoContainer container = mock(ExoContainer.class);
    UserNode userNode = mock(UserNode.class);
    UserPortalConfigService configService = mock(UserPortalConfigService.class);
    PortalRequestContext.portalConfigService = configService;
    UIPortal uiPortal = mock(UIPortal.class);
    PageState state = mock(PageState.class);
    PageContext page = mock(PageContext.class);
    Application app = mock(Application.class);

    ResourceBundle bundle = ResourceBundle.getBundle("test");

    when(prc.getUiPortal()).thenReturn(uiPortal);
    EXPRESSION_UTIL.when(() -> ExpressionUtil.getExpressionValue(bundle, "title")).thenCallRealMethod();

    doCallRealMethod().when(prc).setPageTitle(anyString());

    when(prc.getTitle()).thenCallRealMethod();

    when(container.getComponentInstanceOfType(UserPortalConfigService.class)).thenReturn(configService);
    when(configService.getPage(any(), any())).thenReturn(page);
    when(page.getState()).thenReturn(state);
    when(state.getDisplayName()).thenReturn("title");
    when(userNode.getResolvedLabel()).thenReturn("test");
    when(app.getApplicationServiceContainer()).thenReturn(container);
    when(prc.getApplication()).thenReturn(app);
    when(prc.getApplicationResourceBundle()).thenReturn(bundle);
    when(uiPortal.getSelectedUserNode()).thenReturn(userNode);
    when(prc.getRequest()).thenReturn(request);

    request.setAttribute(PortalRequestContext.REQUEST_TITLE, "title");
    assertEquals("test", prc.getTitle());

    prc.setPageTitle("otherTest");
    assertEquals("otherTest", prc.getTitle());

  }

  /**
   * The site model, which holds the page names and the navigation labels, is
   * built in the language resolved for the request, the one the localization
   * lifecycle then sets
   */
  @Test
  public void testSiteModelIsBuiltInTheLanguageOfTheRequest() throws Exception {
    PortalRequestContext prc = mock(PortalRequestContext.class);
    UserPortalConfigService configService = mock(UserPortalConfigService.class);
    PortalRequestContext.portalConfigService = configService;
    UserPortalConfig frenchModel = mock(UserPortalConfig.class);
    UserPortalConfig defaultModel = mock(UserPortalConfig.class);
    when(configService.getUserPortalConfig("site", "john", Locale.FRENCH)).thenReturn(frenchModel);
    when(configService.getUserPortalConfig("site", "john")).thenReturn(defaultModel);
    when(prc.getSiteType()).thenReturn(SiteType.PORTAL);
    when(prc.getSiteName()).thenReturn("site");
    when(prc.getRemoteUser()).thenReturn("john");
    when(prc.getUserPortalConfig()).thenCallRealMethod();
    try (MockedStatic<ExoContainerContext> containerContext = mockStatic(ExoContainerContext.class)) {
      when(prc.resolveLocale(any())).thenReturn(Locale.FRENCH);
      assertSame(frenchModel, prc.getUserPortalConfig());
      verify(configService, never()).getUserPortalConfig("site", "john");
    }
  }

  /**
   * The language of a request is decided once, from what the request and the
   * site it asks for say, whoever asks for it afterwards
   */
  @Test
  public void testLanguageOfTheRequestIsDecidedOnce() {
    PortalRequestContext prc = mock(PortalRequestContext.class);
    HttpServletRequest request = mock(HttpServletRequest.class);
    when(prc.getRequest()).thenReturn(request);
    when(prc.getLocaleContextInfo()).thenCallRealMethod();
    when(prc.resolveLocale(any())).thenCallRealMethod();
    LocaleContextInfo localeContext = new LocaleContextInfo();
    LocalePolicy localePolicy = mock(LocalePolicy.class);
    when(localePolicy.determineLocale(localeContext)).thenReturn(Locale.FRENCH, Locale.GERMAN);
    try (MockedStatic<LocaleContextInfoUtils> utils = mockStatic(LocaleContextInfoUtils.class)) {
      utils.when(() -> LocaleContextInfoUtils.buildLocaleContextInfo(request)).thenReturn(localeContext);

      assertNull("No language without a policy to decide it", prc.resolveLocale(null));
      assertEquals(Locale.FRENCH, prc.resolveLocale(localePolicy));
      assertEquals(Locale.FRENCH, prc.resolveLocale(localePolicy));
      assertSame(localeContext, prc.getLocaleContextInfo());

      verify(localePolicy, times(1)).determineLocale(localeContext);
      utils.verify(() -> LocaleContextInfoUtils.buildLocaleContextInfo(request), times(1));
      utils.verify(() -> LocaleContextInfoUtils.setSiteLocales(localeContext, null, request), times(1));
    }
  }

  /**
   * A request that resolves no site has no language address, default language
   * nor choice cookie to publish. A site without its own languages still has a
   * cookie name, and its own language as its default when it has one: that
   * case needs a site, which this fixture does not build.
   */
  @Test
  public void testRequestWithoutASitePublishesNoLanguageAddressNorDefaultNorChoiceCookie() {
    PortalRequestContext prc = mock(PortalRequestContext.class);
    when(prc.getLocaleContextInfo()).thenReturn(new LocaleContextInfo());
    when(prc.getSiteLanguageURLs()).thenCallRealMethod();
    when(prc.getSiteDefaultLanguage()).thenCallRealMethod();
    when(prc.getSiteLocaleCookieName()).thenCallRealMethod();

    assertTrue(prc.getSiteLanguageURLs().isEmpty());
    assertNull(prc.getSiteDefaultLanguage());
    assertNull(prc.getSiteLocaleCookieName());
  }

  @Test
  public void testSiteWithLanguagesPublishesTheDefaultAVisitorIsServed() {
    PortalRequestContext prc = mock(PortalRequestContext.class);
    Locale brazilian = new Locale("pt", "BR");
    LocaleContextInfo localeContext = new LocaleContextInfo();
    localeContext.setSiteLocales(List.of(Locale.FRENCH, brazilian));
    localeContext.setPortalLocale(brazilian);
    when(prc.getLocaleContextInfo()).thenReturn(localeContext);
    when(prc.getSiteDefaultLanguage()).thenCallRealMethod();

    assertEquals("pt-BR", prc.getSiteDefaultLanguage());
  }

}
