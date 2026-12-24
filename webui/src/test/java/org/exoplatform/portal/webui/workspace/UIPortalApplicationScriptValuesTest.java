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
package org.exoplatform.portal.webui.workspace;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.RETURNS_DEEP_STUBS;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.when;

import java.io.StringWriter;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.json.JSONObject;
import org.json.JSONTokener;
import org.junit.Test;
import org.mockito.MockedStatic;

import org.exoplatform.container.PortalContainer;
import org.exoplatform.groovyscript.GroovyTemplate;
import org.exoplatform.portal.application.PortalRequestContext;
import org.exoplatform.portal.branding.BrandingService;
import org.exoplatform.portal.config.UserPortalConfigService;
import org.exoplatform.portal.config.model.PortalConfig;
import org.exoplatform.portal.mop.SiteKey;
import org.exoplatform.portal.mop.user.UserNode;
import org.exoplatform.portal.webui.portal.UIPortal;
import org.exoplatform.portal.webui.util.Util;
import org.exoplatform.services.resources.LocaleConfigService;
import org.exoplatform.services.resources.Orientation;
import org.exoplatform.web.security.csrf.CSRFTokenUtil;
import org.exoplatform.webui.core.lifecycle.WebuiBindingContext;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpSession;

/**
 * Renders the portal page template, as shipped, and reads back the names and page
 * addresses its script assigns: each one is a single script string evaluating to
 * the value it prints, so that any name is displayed as typed.
 */
public class UIPortalApplicationScriptValuesTest {

  private static final Path         TEMPLATE   =
                                             Path.of("../web/portal/src/main/webapp/groovy/portal/webui/workspace/UIPortalApplication.gtmpl");

  private static final Pattern      ASSIGNMENT = Pattern.compile("^\\s*eXo\\.env\\.portal\\.(\\w+)\\s*=\\s*(.*?)\\s*;\\s*$",
                                                                 Pattern.MULTILINE | Pattern.UNIX_LINES);

  // The template's one class that comes from commons, which this repository does
  // not hold: the template is compiled with ProductNames in its place
  private static final String       COMMONS_IMPORT = "import org.exoplatform.commons.info.ProductInformations;";

  private static final List<String> NAMES      = List.of("L'équipe RH",
                                                         "The \"Core\" team",
                                                         "Sales\\Marketing",
                                                         "a < b",
                                                         "Développement",
                                                         "Sales\nTeam");

  @Test
  public void namesAreReadBackAsTyped() throws Exception {
    for (String name : NAMES) {
      Map<String, String> assignments = assignments(render(name, name, name, name, name, name));

      assertScriptString(assignments, "userName", name);
      assertScriptString(assignments, "siteKeyName", name);
      assertScriptString(assignments, "siteLabel", name);
      assertScriptString(assignments, "selectedNodeUri", name);
      assertScriptString(assignments, "previousURI", name);
      assertScriptString(assignments, "homeLink", name);
      assertScriptString(assignments, "defaultPath", name);
    }
  }

  @Test
  public void missingSiteLabelAndPreviousAddressAreEmptyTexts() throws Exception {
    Map<String, String> assignments = assignments(render("john", "site", null, "home", null, "/portal/site/home"));

    assertScriptString(assignments, "siteLabel", "");
    assertScriptString(assignments, "previousURI", "");
  }

  @Test
  public void anonymousUserNameIsAnEmptyText() throws Exception {
    Map<String, String> assignments = assignments(render(null, "site", "Site", "home", "home", "/portal/site/home"));

    assertScriptString(assignments, "userName", "");
  }

  private void assertScriptString(Map<String, String> assignments, String name, String value) {
    String literal = assignments.get(name);
    assertNotNull(name + " not assigned", literal);
    String message = name + " = " + literal;
    assertTrue(message, literal.startsWith("\"") && literal.indexOf('<') < 0);
    JSONTokener tokener = new JSONTokener(literal);
    assertEquals(message, value, tokener.nextValue());
    assertFalse(message, tokener.more());
  }

  private Map<String, String> assignments(String output) {
    Map<String, String> assignments = new HashMap<>();
    Matcher matcher = ASSIGNMENT.matcher(output);
    while (matcher.find()) {
      assignments.put(matcher.group(1), matcher.group(2));
    }
    return assignments;
  }

  private String render(String userName,
                        String siteName,
                        String siteLabel,
                        String nodeUri,
                        String previousUri,
                        String homeUri) throws Exception {
    HttpSession session = mock(HttpSession.class);
    when(session.getAttribute("previousURI")).thenReturn(previousUri);
    HttpServletRequest request = mock(HttpServletRequest.class);
    when(request.getSession()).thenReturn(session);
    PortalConfig portalConfig = mock(PortalConfig.class);
    when(portalConfig.getStorageId()).thenReturn("portal_1");

    PortalRequestContext requestContext = mock(PortalRequestContext.class);
    when(requestContext.getRequest()).thenReturn(request);
    when(requestContext.getRemoteUser()).thenReturn(userName);
    when(requestContext.getLocale()).thenReturn(Locale.ENGLISH);
    when(requestContext.getMetaPortal()).thenReturn("site");
    when(requestContext.getPortalOwner()).thenReturn("site");
    when(requestContext.getDynamicPortalConfig()).thenReturn(portalConfig);
    when(requestContext.getSiteLabel()).thenReturn(siteLabel);

    LocaleConfigService localeConfigService = mock(LocaleConfigService.class, RETURNS_DEEP_STUBS);
    when(localeConfigService.getDefaultLocaleConfig().getLocale()).thenReturn(Locale.ENGLISH);
    UserPortalConfigService portalConfigService = mock(UserPortalConfigService.class);
    when(portalConfigService.getUserHomePage(any())).thenReturn(homeUri);
    ProductNames productNames = mock(ProductNames.class);
    BrandingService brandingService = mock(BrandingService.class);

    UIPortalApplication uicomponent = mock(UIPortalApplication.class);
    when(uicomponent.getJSConfig()).thenReturn(new JSONObject());
    when(uicomponent.getUserHomePage()).thenReturn(homeUri);
    when(uicomponent.getApplicationComponent(ProductNames.class)).thenReturn(productNames);
    when(uicomponent.getApplicationComponent(BrandingService.class)).thenReturn(brandingService);
    when(uicomponent.getApplicationComponent(LocaleConfigService.class)).thenReturn(localeConfigService);
    when(uicomponent.getApplicationComponent(UserPortalConfigService.class)).thenReturn(portalConfigService);

    UserNode userNode = mock(UserNode.class);
    when(userNode.getId()).thenReturn("1");
    when(userNode.getURI()).thenReturn(nodeUri);
    UIPortal uiPortal = mock(UIPortal.class);
    when(uiPortal.getSelectedUserNode()).thenReturn(userNode);
    when(uiPortal.getSiteKey()).thenReturn(SiteKey.portal(siteName));

    WebuiBindingContext bindingContext = mock(WebuiBindingContext.class);
    when(bindingContext.getRequestContext()).thenReturn(requestContext);

    PortalContainer portalContainer = mock(PortalContainer.class);
    try (MockedStatic<Util> util = mockStatic(Util.class);
         MockedStatic<PortalContainer> container = mockStatic(PortalContainer.class);
         MockedStatic<CSRFTokenUtil> csrfTokenUtil = mockStatic(CSRFTokenUtil.class)) {
      util.when(Util::getUIPortal).thenReturn(uiPortal);
      container.when(PortalContainer::getInstance).thenReturn(portalContainer);

      String text = Files.readString(TEMPLATE, StandardCharsets.UTF_8);
      assertTrue(COMMONS_IMPORT, text.contains(COMMONS_IMPORT));
      GroovyTemplate template =
                              new GroovyTemplate(text.replace(COMMONS_IMPORT,
                                                              "import " + ProductNames.class.getCanonicalName()
                                                                  + " as ProductInformations;"));
      Map<String, Object> binding = new HashMap<>();
      binding.put("_ctx", bindingContext);
      binding.put("uicomponent", uicomponent);
      binding.put("orientation", Orientation.LT);
      binding.put("dir", "ltr");
      StringWriter writer = new StringWriter();
      template.render(writer, binding);
      return writer.toString();
    }
  }

  public interface ProductNames {
    String getProductName();

    String getProductLink();
  }

}
