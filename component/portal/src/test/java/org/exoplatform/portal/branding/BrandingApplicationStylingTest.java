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
package org.exoplatform.portal.branding;

import static org.exoplatform.portal.branding.BrandingServiceImpl.BRANDING_CONTEXT;
import static org.exoplatform.portal.branding.BrandingServiceImpl.BRANDING_PAGE_BG_COLOR_INIT_PARAM;
import static org.exoplatform.portal.branding.BrandingServiceImpl.BRANDING_PAGE_WIDTH_INIT_PARAM;
import static org.exoplatform.portal.branding.BrandingServiceImpl.BRANDING_SCOPE;
import static org.exoplatform.portal.branding.BrandingServiceImpl.BRANDING_THEME_LESS_PATH;
import static org.exoplatform.portal.branding.BrandingServiceImpl.BRANDING_THEME_VARIABLES;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;
import static org.junit.Assume.assumeTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.io.ByteArrayInputStream;
import java.io.FileInputStream;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.junit.Test;
import org.mockito.ArgumentCaptor;

import org.exoplatform.commons.api.settings.SettingService;
import org.exoplatform.commons.api.settings.SettingValue;
import org.exoplatform.commons.api.settings.data.Context;
import org.exoplatform.commons.api.settings.data.Scope;
import org.exoplatform.commons.file.services.FileService;
import org.exoplatform.container.PortalContainer;
import org.exoplatform.container.configuration.ConfigurationManager;
import org.exoplatform.container.xml.InitParams;
import org.exoplatform.container.xml.ValueParam;
import org.exoplatform.container.xml.ValuesParam;
import org.exoplatform.portal.branding.model.Branding;
import org.exoplatform.portal.config.UserACL;
import org.exoplatform.services.listener.ListenerService;
import org.exoplatform.services.resources.LocaleConfigService;
import org.exoplatform.upload.UploadService;

/**
 * Platform-wide application styling: the declaration loader
 * (new <code>name=value</code> form, empty default, legacy form), the real
 * Less compilation of the template with the new variables (a mock cannot tell
 * a value the compiler refuses), the Topbar gradient neutralized at read time,
 * the stylesheet version marker, the configured page defaults and the strict
 * grammar of the new keys.
 */
@SuppressWarnings({ "rawtypes", "unchecked" })
public class BrandingApplicationStylingTest {

  private static final String BRANDING_LESS_PATH = "../../web/portal/src/main/webapp/WEB-INF/conf/branding/branding.less";

  private static final String LESS_FILE_PATH     = "war:/conf/branding/branding.less";

  private static final String RADIAL_GRADIENT    = "radial-gradient(#AABBCCDD 0%, #AABBCCDD 30%, #112233FF 100%)";

  private static final String CONIC_GRADIENT     =
                                             "conic-gradient(from 90deg at top left, #AABBCCDD 0deg, #AABBCCDD 27.00deg, #112233FF 90deg)";

  private static final String CONIC_GRADIENT_FIRST_COLOR = "#AABBCCDD";

  private static final String LINEAR_GRADIENT    = "linear-gradient(to right, #AABBCCFF 0%, #AABBCCFF 30%, #112233FF 100%)";

  // the shades portal's branding.less derives per version for the skin (platform-ui variables.less)
  private static final String[] DERIVED_SHADES = new String[] { "--allpagesprimarybackgroundhover",
      "--allpagesprimarybackgroundlight", "--allpagesprimarybackgroundlighter", "--allpagesrevealbackgroundselected",
      "--allpagesquoteprimarybackground", "--allpagesquoteprimaryborder", "--allpagesgreycolorlighten1opacity2",
      "--allpagesgreycolorlighten1opacity3", "--allpagesgreycolorlighten1opacity4", "--allpagesgreycolorlighten1opacity5",
      "--allpagesgreycoloropacity1", "--allpagesgreycoloropacity3", "--allpagesbtnborderbottom", "--allpagesinputfocusborder",
      "--allpagesinputfocusshadow" };

  @Test
  public void shouldCompileTemplateWithRealLessCompilerUsingSkinEqualDefaults() throws Exception {
    File lessFile = new File(BRANDING_LESS_PATH);
    assumeTrue("branding.less of web/portal is needed to run the real compilation", lessFile.exists());

    SettingService settingService = mock(SettingService.class);
    stub(settingService, "appMarginTop", "32px");
    stub(settingService, "appBorderColor", "#3F8487FF");
    stub(settingService, "appBorderSize", "2px");
    stub(settingService, "appBoxShadow", "0px 3px 3px -2px rgba(0, 0, 0, 0.2), 0px 3px 4px 0px rgba(0, 0, 0, 0.14)");
    stub(settingService, "appBackgroundImage", "url(/portal/rest/v1/platform/branding/appBackground?v=1), " + RADIAL_GRADIENT);
    stub(settingService, "appBackgroundRepeat", "no-repeat");
    stub(settingService, "appTextTitleColor", "#FF0000FF");
    stub(settingService, "appTextTitleBackgroundPaddingTop", "4px");
    stub(settingService, "sideBarBackgroundImage", CONIC_GRADIENT);
    stub(settingService, "topBarBackgroundScrollColor", "#00FF00FF");
    stub(settingService, "topBarSticky", "true");
    stub(settingService, "pageMarginTop", "30px");
    stub(settingService, "borderRadius", "12px");

    ConfigurationManager configurationManager = mock(ConfigurationManager.class);
    when(configurationManager.getInputStream(LESS_FILE_PATH)).thenAnswer(invocation -> new FileInputStream(lessFile));

    BrandingServiceImpl brandingService = newBrandingService(settingService, configurationManager, defaultInitParams());
    brandingService.start();

    String css = brandingService.getThemeCSSContent();
    assertNotNull("The Less template must compile with the new variables", css);
    // stored values, including keywords with '-' and 8-digit colours, travel verbatim
    assertTrue(css, css.contains("--allPagesAppMarginTop: 32px;"));
    assertTrue(css, css.contains("--allPagesAppBackgroundRepeat: no-repeat;"));
    assertTrue(css, css.contains("--allPagesAppBorderColor: #3F8487FF;"));
    assertTrue(css, css.contains("--allPagesAppBoxShadow: 0px 3px 3px -2px rgba(0, 0, 0, 0.2), 0px 3px 4px 0px rgba(0, 0, 0, 0.14);"));
    assertTrue(css, css.contains("--allPagesAppBackgroundImage: url(/portal/rest/v1/platform/branding/appBackground?v=1), " + RADIAL_GRADIENT + ";"));
    assertTrue(css, css.contains("--allPagesAppTextTitleColor: #FF0000FF;"));
    assertTrue(css, css.contains("--allPagesAppTextTitleBackgroundPaddingTop: 4px;"));
    assertTrue(css, css.contains("--allPagesSideBarBackgroundImage: " + CONIC_GRADIENT + ";"));
    assertTrue(css, css.contains("--allPagesTopBarBackgroundScrollColor: #00FF00FF;"));
    // not set: the template default equals the skin's built-in fallback
    assertTrue(css, css.contains("--allPagesAppMarginRight: 20px;"));
    assertTrue(css, css.contains("--allPagesAppBackgroundColor: #FFFFFF;"));
    assertTrue(css, css.contains("--allPagesAppBorderSize: 2px;"));
    assertTrue(css, css.contains("--allPagesAppBoxShadow: 0px 3px"));
    assertTrue(css, css.contains("--allPagesAppTextHeaderBackgroundColor: transparent;"));
    assertTrue(css, css.contains("--allPagesAppTextHeaderBackgroundPaddingTop: 0px;"));
    assertTrue(css, css.contains("--allPagesAppTextHeaderColor: #6B6B6B;"));
    assertTrue(css, css.contains("--allPagesAppTextTitleBackgroundColor: transparent;"));
    // chained defaults follow the global variables (borderRadius stored, textColor configured)
    assertTrue(css, css.contains("--allPagesAppBorderRadiusTopLeft: 12px;"));
    assertTrue(css, css.contains("--allPagesAppTextColor: #20282c;"));
    // page margins: unset ones stay 'initial' (two skin defaults), set one travels
    assertTrue(css, css.contains("--allPagesMarginTop: 30px;"));
    assertTrue(css, css.contains("--allPagesMarginRight: initial;"));
    // a set page margin also emits the first/last section companion, unset stays initial
    assertTrue(css, css.contains("--allPagesNoMarginTop: 0px;"));
    assertTrue(css, css.contains("--allPagesNoMarginBottom: initial;"));
    assertTrue(brandingService.isTopBarSticky());
  }

  @Test
  public void shouldLoadDeclarationsInNewLegacyAndEmptyForms() {
    SettingService settingService = mock(SettingService.class);
    ConfigurationManager configurationManager = mock(ConfigurationManager.class);
    BrandingServiceImpl brandingService = newBrandingService(settingService, configurationManager, defaultInitParams());

    Map<String, String> defaults = brandingService.getDefaultThemeStyle();
    // name=value (a property override resolves to the raw value, the name stays in front of '=')
    assertEquals("#20282c", defaults.get("textColor"));
    assertEquals("12px", defaults.get("appMarginLeft"));
    // legacy name:value still accepted
    assertEquals("#3f8487", defaults.get("primaryColor"));
    // an exo.properties override written for the old declaration (X=X:value) keeps working: the name prefix is dropped
    assertEquals("#abcdef", defaults.get("secondaryColor"));
    // empty default = declared but not set: absent from the effective style, present in the declaration
    assertTrue(defaults.containsKey("appMarginTop"));
    assertEquals("", defaults.get("appMarginTop"));
    Map<String, String> themeStyle = brandingService.getThemeStyle();
    assertFalse(themeStyle.containsKey("appMarginTop"));
    assertEquals("12px", themeStyle.get("appMarginLeft"));
    // a malformed configured value is not emitted, the built-in default applies
    assertFalse(themeStyle.containsKey("appBorderRadiusTopLeft"));
    assertEquals("false", themeStyle.get("topBarSticky"));
    assertFalse(brandingService.isTopBarSticky());
  }

  @Test
  public void shouldExposeConfiguredPageDefaults() {
    SettingService settingService = mock(SettingService.class);
    ConfigurationManager configurationManager = mock(ConfigurationManager.class);
    BrandingServiceImpl brandingService = newBrandingService(settingService, configurationManager, defaultInitParams());

    assertEquals("1440px", brandingService.getPageWidth());
    assertEquals("#F0F0F0", brandingService.getPageBackgroundColor());
    Map<String, String> defaults = brandingService.getDefaultThemeStyle();
    assertEquals("1440px", defaults.get("pageWidth"));
    assertEquals("#F0F0F0", defaults.get("pageBackgroundColor"));

    when(settingService.get(Context.GLOBAL, Scope.GLOBAL, BrandingServiceImpl.BRANDING_PAGE_WIDTH_KEY)).thenReturn((SettingValue) SettingValue.create("100%"));
    assertEquals("100%", brandingService.getPageWidth());

    // no init-param: today's behaviour, null unless stored
    BrandingServiceImpl bare = newBrandingService(mock(SettingService.class), configurationManager, new InitParams());
    assertNull(bare.getPageWidth());
    assertNull(bare.getPageBackgroundColor());
  }

  @Test
  public void shouldKeepTheDefaultPagePaddingForAnUnsetPageMargin() {
    // initial, the branding.less default every theme version resolves where no margin is set: the default padding stays
    Map<String, String> values = new HashMap<>();
    values.put("pageMarginTop", "initial");
    values.put("pageMarginBottom", " initial ");
    Map<String, String> compiled = BrandingServiceImpl.toCompiledValues(values);
    assertNull(compiled.get("pageNoMarginTop"));
    assertNull(compiled.get("pageNoMarginBottom"));

    values = new HashMap<>();
    values.put("pageMarginTop", "");
    compiled = BrandingServiceImpl.toCompiledValues(values);
    assertNull(compiled.get("pageNoMarginTop"));
    assertNull(compiled.get("pageNoMarginBottom"));

    // a margin set replaces the default page padding
    values = new HashMap<>();
    values.put("pageMarginTop", "24px");
    values.put("pageMarginBottom", "0px");
    compiled = BrandingServiceImpl.toCompiledValues(values);
    assertEquals("0px", compiled.get("pageNoMarginTop"));
    assertEquals("0px", compiled.get("pageNoMarginBottom"));
  }

  @Test
  public void shouldNeutralizeStoredTopBarGradientAtReadTime() {
    // gradient behind an image, transparent colour: the image URL is kept, the gradient's first colour becomes the colour
    Map<String, String> themeStyle = new HashMap<>();
    themeStyle.put("topBarBackgroundImage", "url(/portal/rest/v1/platform/branding/topBarBackground?v=1), " + LINEAR_GRADIENT);
    themeStyle.put("topBarBackgroundColor", "#FFFFFF00");
    BrandingServiceImpl.neutralizeTopBarGradient(themeStyle);
    assertEquals("url(/portal/rest/v1/platform/branding/topBarBackground?v=1)", themeStyle.get("topBarBackgroundImage"));
    assertEquals("#AABBCCFF", themeStyle.get("topBarBackgroundColor"));

    // gradient only, an explicit stored colour: the picker always stores one (white by default) next to a gradient,
    // so the gradient's first colour still wins (PO decision 5); the image becomes none
    themeStyle = new HashMap<>();
    themeStyle.put("topBarBackgroundImage", CONIC_GRADIENT);
    themeStyle.put("topBarBackgroundColor", "#FFFFFFFF");
    BrandingServiceImpl.neutralizeTopBarGradient(themeStyle);
    assertEquals("none", themeStyle.get("topBarBackgroundImage"));
    assertEquals(CONIC_GRADIENT_FIRST_COLOR, themeStyle.get("topBarBackgroundColor"));

    // gradient without a readable colour, transparent stored colour: dropped, the platform default applies
    themeStyle = new HashMap<>();
    themeStyle.put("topBarBackgroundImage", "linear-gradient(to right, var(--x), var(--y))");
    themeStyle.put("topBarBackgroundColor", "#FFFFFF00");
    BrandingServiceImpl.neutralizeTopBarGradient(themeStyle);
    assertEquals("none", themeStyle.get("topBarBackgroundImage"));
    assertNull(themeStyle.get("topBarBackgroundColor"));

    // no gradient: untouched
    themeStyle = new HashMap<>();
    themeStyle.put("topBarBackgroundImage", "url(/x)");
    themeStyle.put("topBarBackgroundColor", "#FFFFFF00");
    BrandingServiceImpl.neutralizeTopBarGradient(themeStyle);
    assertEquals("url(/x)", themeStyle.get("topBarBackgroundImage"));
    assertEquals("#FFFFFF00", themeStyle.get("topBarBackgroundColor"));

    // through the service read path
    SettingService settingService = mock(SettingService.class);
    stub(settingService, "topBarBackgroundImage", LINEAR_GRADIENT);
    stub(settingService, "topBarBackgroundColor", "transparent");
    BrandingServiceImpl brandingService = newBrandingService(settingService, mock(ConfigurationManager.class), defaultInitParams());
    Map<String, String> effective = brandingService.getThemeStyle();
    assertEquals("none", effective.get("topBarBackgroundImage"));
    assertEquals("#AABBCCFF", effective.get("topBarBackgroundColor"));
  }

  @Test
  public void shouldChangeStylesheetVersionWithTheShippedTemplateWithoutWriting() throws Exception {
    // nothing stored, two different shipped templates: two different v= values, no write at startup
    SettingService settingService = mock(SettingService.class);
    ConfigurationManager templateA = mock(ConfigurationManager.class);
    when(templateA.getInputStream(LESS_FILE_PATH)).thenAnswer(i -> new ByteArrayInputStream("@a: 1;".getBytes(StandardCharsets.UTF_8)));
    ConfigurationManager templateB = mock(ConfigurationManager.class);
    when(templateB.getInputStream(LESS_FILE_PATH)).thenAnswer(i -> new ByteArrayInputStream("@a: 2;".getBytes(StandardCharsets.UTF_8)));
    BrandingServiceImpl serviceA = newBrandingService(settingService, templateA, defaultInitParams());
    serviceA.start();
    BrandingServiceImpl serviceB = newBrandingService(settingService, templateB, defaultInitParams());
    serviceB.start();
    assertNotEquals(serviceA.getLastUpdatedTime(), serviceB.getLastUpdatedTime());
    assertNotEquals(serviceA.getTemplateHash(), serviceB.getTemplateHash());
    verify(settingService, never()).set(eq(Context.GLOBAL), eq(Scope.GLOBAL), eq(BrandingServiceImpl.BRANDING_LAST_UPDATED_TIME_KEY), any());

    // the hash is computed once, and a later save (greater stored time) still changes the exposed time
    assertEquals(serviceA.getTemplateHash(), serviceA.getTemplateHash());
    long before = serviceA.getLastUpdatedTime();
    when(settingService.get(Context.GLOBAL, Scope.GLOBAL, BrandingServiceImpl.BRANDING_LAST_UPDATED_TIME_KEY))
        .thenReturn((SettingValue) SettingValue.create(String.valueOf(System.currentTimeMillis() + 60000)));
    assertTrue(serviceA.getLastUpdatedTime() > before);
  }

  @Test
  public void shouldStripImageLayersSentBackByClientsAndRefuseUnbalancedParentheses() throws Exception {
    File lessFile = new File(BRANDING_LESS_PATH);
    assumeTrue("branding.less of web/portal is needed to run the real compilation", lessFile.exists());
    SettingService settingService = mock(SettingService.class);
    ConfigurationManager configurationManager = mock(ConfigurationManager.class);
    when(configurationManager.getInputStream(LESS_FILE_PATH)).thenAnswer(invocation -> new FileInputStream(lessFile));
    BrandingServiceImpl brandingService = newBrandingService(settingService, configurationManager, defaultInitParams());
    brandingService.start();

    // the server is the only source of the image URL: the stored value round-tripped by the UI (even doubled by an
    // older version) is reduced to its effect, so two consecutive saves are accepted and heal the stored value
    assertEquals("none", BrandingServiceImpl.stripImageLayers("url(/p?v=1)"));
    assertEquals("none", BrandingServiceImpl.stripImageLayers("url(/p?v=1), url(/p?v=1)"));
    assertEquals(LINEAR_GRADIENT, BrandingServiceImpl.stripImageLayers("url(/p?v=1), url(/p?v=1), " + LINEAR_GRADIENT));
    assertEquals("none", BrandingServiceImpl.stripImageLayers("url(https://tracker.example.com/p.png)"));
    // a layer left unclosed by an older, truncating save is stripped too, so the Branding save is never blocked
    assertEquals("none", BrandingServiceImpl.stripImageLayers("url(/p"));
    assertEquals("none", BrandingServiceImpl.stripImageLayers("url(/p), url(/p"));
    assertEquals("none", BrandingServiceImpl.stripImageLayers("url(/p), url(/p), url(/p"));
    assertEquals(LINEAR_GRADIENT, BrandingServiceImpl.stripImageLayers("url(/p), " + LINEAR_GRADIENT + ", url(/p"));
    ArgumentCaptor<SettingValue> stored = ArgumentCaptor.forClass(SettingValue.class);
    brandingService.updateBrandingInformation(branding("sideBarBackgroundImage", "url(/p?v=1), url(/p?v=1)"));
    brandingService.updateBrandingInformation(branding("sideBarBackgroundImage", "url(/p?v=1), " + CONIC_GRADIENT));
    verify(settingService, times(2)).set(eq(BRANDING_CONTEXT), eq(BRANDING_SCOPE), eq("sideBarBackgroundImage"), stored.capture());
    // no image uploaded in this test: the effect alone is stored (processBackgroundImage adds the URL when a file exists)
    assertEquals("none", stored.getAllValues().get(0).getValue());
    assertEquals(CONIC_GRADIENT, stored.getAllValues().get(1).getValue());

    // unbalanced parentheses would keep the browser's parser open until the end of the stylesheet: refused
    for (String[] probe : new String[][] {
        { "sideBarBackgroundImage", "linear-gradient((red)" },
        { "sideBarBackgroundImage", "linear-gradient(red, a(b)" },
        { "drawerBackgroundImage", "linear-gradient((#fff)" },
        { "appBoxShadow", "rgb(0 0 0" } }) {
      IllegalArgumentException e = assertThrows(probe[1],
                                                IllegalArgumentException.class,
                                                () -> brandingService.updateBrandingInformation(branding(probe[0], probe[1])));
      assertEquals("branding.theme.invalidValue:" + probe[0], e.getMessage());
    }
    assertTrue(BrandingServiceImpl.hasBalancedParentheses("rgba(0, 0, 0, 0.2) 0px 3px"));
    assertFalse(BrandingServiceImpl.hasBalancedParentheses(")("));
  }

  @Test
  public void shouldStoreUnitlessSizesWithPxAndAcceptHexShadows() {
    assertEquals("32px", BrandingServiceImpl.normalizeSizeUnits("appMarginTop", "32"));
    assertEquals("-8px", BrandingServiceImpl.normalizeSizeUnits("appMarginLeft", "-8"));
    assertEquals("2px", BrandingServiceImpl.normalizeSizeUnits("appBorderSize", "2px"));
    assertEquals("initial", BrandingServiceImpl.normalizeSizeUnits("appTextTitleFontSize", "initial"));
    assertEquals("0px 4px 0px 4px", BrandingServiceImpl.normalizeSizeUnits("appTextTitleBackgroundRadius", "0 4px 0 4"));
    assertEquals("#F5F5F5FF", BrandingServiceImpl.normalizeSizeUnits("appBackgroundColor", "#F5F5F5FF"));

    SettingService settingService = mock(SettingService.class);
    ConfigurationManager configurationManager = mock(ConfigurationManager.class);
    BrandingServiceImpl brandingService = newBrandingService(settingService, configurationManager, defaultInitParams());
    brandingService.updateBrandingInformation(branding("appBoxShadow", "0 2px 4px #0003"));
    verify(settingService).set(any(), any(), eq("appBoxShadow"), argThat(v -> "0 2px 4px #0003".equals(v.getValue())));
    brandingService.updateBrandingInformation(branding("appMarginTop", "32"));
    verify(settingService).set(any(), any(), eq("appMarginTop"), argThat(v -> "32px".equals(v.getValue())));
  }

  @Test
  public void shouldNeutralizeValuesTheGrammarAcceptsButLessWouldParse() throws Exception {
    File lessFile = new File(BRANDING_LESS_PATH);
    assumeTrue("branding.less of web/portal is needed to run the real compilation", lessFile.exists());
    // values accepted by the grammar that less4j refuses when written plain: written as Less escapes, they travel
    // verbatim to the CSS (the browser ignores an invalid declaration), the stylesheet never breaks
    SettingService settingService = mock(SettingService.class);
    stub(settingService, "appTextTitleFontWeight", "-");
    stub(settingService, "appBoxShadow", "unit(a)");
    stub(settingService, "appBackgroundImage", "linear-gradient(lighten(x), red)");
    stub(settingService, "sideBarBackgroundImage", "lighten(x)");
    stub(settingService, "drawerBackgroundImage", "data-uri(x)");
    ConfigurationManager configurationManager = mock(ConfigurationManager.class);
    when(configurationManager.getInputStream(LESS_FILE_PATH)).thenAnswer(invocation -> new FileInputStream(lessFile));
    BrandingServiceImpl brandingService = newBrandingService(settingService, configurationManager, defaultInitParams());
    brandingService.start();

    String css = brandingService.getThemeCSSContent();
    assertNotNull(css);
    assertTrue(css, css.contains("--allPagesAppTextTitleFontWeight: -;"));
    assertTrue(css, css.contains("--allPagesAppBoxShadow: unit(a);"));
    assertTrue(css, css.contains("--allPagesAppBackgroundImage: linear-gradient(lighten(x), red);"));
    assertTrue(css, css.contains("--allPagesSideBarBackgroundImage: lighten(x);"));
    assertTrue(css, css.contains("--allPagesDrawerBackgroundImage: data-uri(x);"));
    // colours and sizes stay plain Less values: the template still derives its shades from them
    assertTrue(css, css.contains("--allPagesPrimaryColor: #3f8487;"));
    // a quote can never close the escape
    assertEquals("~\"a\"", BrandingServiceImpl.toLessEscape("a\"\\\n"));
  }

  @Test
  public void shouldCompileRealTemplateWithASelectedFontFamily() throws Exception {
    File lessFile = new File(BRANDING_LESS_PATH);
    assumeTrue("branding.less of web/portal is needed to run the real compilation", lessFile.exists());
    SettingService settingService = mock(SettingService.class);
    stub(settingService, "fontFamily", "Open Sans");
    ConfigurationManager configurationManager = mock(ConfigurationManager.class);
    when(configurationManager.getInputStream(LESS_FILE_PATH)).thenAnswer(invocation -> new FileInputStream(lessFile));
    BrandingServiceImpl brandingService = newBrandingService(settingService, configurationManager, defaultInitParams());
    brandingService.start();

    String css = brandingService.getThemeCSSContent();
    assertTrue(css, css.contains("--allPagesFontFamily: Open Sans;"));

    stub(settingService, "fontFamily", "Comic Sans");
    brandingService.updateLastUpdatedTime(1);
    assertTrue(brandingService.getThemeCSSContent(), brandingService.getThemeCSSContent().contains("--allPagesFontFamily: Arimo;"));
  }

  @Test
  public void shouldEmitCommentBackgroundOnlyForAColouredApplicationOrDrawerBackground() throws Exception {
    File lessFile = new File(BRANDING_LESS_PATH);
    assumeTrue("branding.less of web/portal is needed to run the real compilation", lessFile.exists());
    SettingService settingService = mock(SettingService.class);
    ConfigurationManager configurationManager = mock(ConfigurationManager.class);
    when(configurationManager.getInputStream(LESS_FILE_PATH)).thenAnswer(invocation -> new FileInputStream(lessFile));
    BrandingServiceImpl brandingService = newBrandingService(settingService, configurationManager, defaultInitParams());
    brandingService.start();

    // template defaults: white application and drawer backgrounds keep the skin's default bubble colour
    String css = brandingService.getThemeCSSContent();
    // no bubble colour: declared initial, so a light scope never inherits a dark bubble and the skin's default applies
    assertTrue(css, css.contains("--allPagesCommentBackgroundColor: initial;"));
    assertTrue(css, css.contains("--allPagesDrawerCommentBackgroundColor: initial;"));
    assertFalse(css, css.contains("--allPagesCommentBackgroundColor: color-mix"));

    long time = 1;
    stub(settingService, "appBackgroundColor", "#EBADCBFF");
    stub(settingService, "drawerBackgroundColor", "#3F8487");
    brandingService.updateLastUpdatedTime(time++);
    css = brandingService.getThemeCSSContent();
    assertTrue(css, css.contains("--allPagesCommentBackgroundColor: color-mix(in srgb, #EBADCBFF 60%, white);"));
    assertTrue(css, css.contains("--allPagesDrawerCommentBackgroundColor: color-mix(in srgb, #3F8487 60%, white);"));
    int supports = css.indexOf("@supports (color: color-mix(");
    assertTrue("the derived values are emitted only where color-mix is supported: " + css,
               supports >= 0 && supports < css.indexOf("--allPagesCommentBackgroundColor"));

    // every spelling of white the colour grammar accepts, transparent (the keyword and a zero alpha), the unset value,
    // and the grammar's lengths that are not CSS colours (color-mix() would be invalid and the bubble transparent)
    // declare initial, so the skin's default bubble applies
    for (String white : new String[] { "#FFFFFF", "#ffffff", "#FFF", "#fff", "#FFFF", "#ffff", "#FFFFFFFF", "#ffffffff",
        "#FfFfFfFf", "transparent", "#00000000", "#AABBCC00", "#ABC0", "initial", "#AABBC", "#AABBCCD" }) {
      stub(settingService, "appBackgroundColor", white);
      stub(settingService, "drawerBackgroundColor", white);
      brandingService.updateLastUpdatedTime(time++);
      css = brandingService.getThemeCSSContent();
      assertTrue(white + ": " + css, css.contains("--allPagesCommentBackgroundColor: initial;"));
      assertTrue(white + ": " + css, css.contains("--allPagesDrawerCommentBackgroundColor: initial;"));
      assertFalse(white + ": " + css, css.contains("color-mix(in srgb, " + white));
    }

    // any other colour compiles and is mixed (less4j writes a 3-digit hex out in 6 digits)
    for (String[] colour : new String[][] { { "#ABC", "#aabbcc" }, { "#ABCD", "#ABCD" }, { "#AABBCC80", "#AABBCC80" },
        { "#AABBCC01", "#AABBCC01" }, { "#FFFFFE", "#FFFFFE" }, { "#FFFFFFFE", "#FFFFFFFE" } }) {
      stub(settingService, "appBackgroundColor", colour[0]);
      stub(settingService, "drawerBackgroundColor", colour[0]);
      brandingService.updateLastUpdatedTime(time++);
      css = brandingService.getThemeCSSContent();
      assertTrue(colour[0] + ": " + css,
                 css.contains("--allPagesCommentBackgroundColor: color-mix(in srgb, " + colour[1] + " 60%, white);"));
      assertTrue(colour[0] + ": " + css,
                 css.contains("--allPagesDrawerCommentBackgroundColor: color-mix(in srgb, " + colour[1] + " 60%, white);"));
    }
  }

  @Test
  public void shouldKeepLastCompiledStylesheetWhenAValueDoesNotCompile() throws Exception {
    File lessFile = new File(BRANDING_LESS_PATH);
    assumeTrue("branding.less of web/portal is needed to run the real compilation", lessFile.exists());
    SettingService settingService = mock(SettingService.class);
    ConfigurationManager configurationManager = mock(ConfigurationManager.class);
    when(configurationManager.getInputStream(LESS_FILE_PATH)).thenAnswer(invocation -> new FileInputStream(lessFile));
    BrandingServiceImpl brandingService = newBrandingService(settingService, configurationManager, defaultInitParams());
    brandingService.start();
    String goodCss = brandingService.getThemeCSSContent();
    assertNotNull(goodCss);

    // a stored value of a non-escaped key that breaks the template (e.g. written outside the validated PUT path)
    stub(settingService, "borderRadius", "8px; }");
    brandingService.updateLastUpdatedTime(1);
    assertEquals("the last compiled stylesheet is served, not nothing", goodCss, brandingService.getThemeCSSContent());
  }

  @Test
  public void shouldDarkenTheShippedDefaultsAndFallBackToTheBuiltInDarkValues() throws Exception {
    File lessFile = new File(BRANDING_LESS_PATH);
    assumeTrue("branding.less of web/portal is needed to run the real compilation", lessFile.exists());
    ConfigurationManager configurationManager = mock(ConfigurationManager.class);
    when(configurationManager.getInputStream(LESS_FILE_PATH)).thenAnswer(invocation -> new FileInputStream(lessFile));
    BrandingServiceImpl brandingService = newBrandingService(mock(SettingService.class), configurationManager, defaultInitParams());
    io.meeds.portal.theme.service.ThemeService themeService = mock(io.meeds.portal.theme.service.ThemeService.class);
    // the shipped configuration alone: blank defaults included, nothing added by hand (resolved before the stubbing,
    // which must not call another mock)
    io.meeds.portal.theme.model.ResolvedTheme shipped =
                                                      io.meeds.portal.theme.util.ThemeValueResolver.resolve(brandingService.getResolutionDefaults(),
                                                                                                              Map.of(),
                                                                                                              Map.of());
    when(themeService.resolve((io.meeds.portal.theme.model.Theme) null)).thenReturn(shipped);
    String css = brandingService.compileThemeVersions(themeService);
    int dark = css.indexOf(":root[data-display-mode=\"dark\"] {\n");
    int media = css.indexOf("@media (prefers-color-scheme: dark)");
    int scope = css.indexOf("[data-display-mode=\"light\"]:not(:root) {\n");
    String darkBlock = css.substring(dark, media).toLowerCase();
    assertTrue(darkBlock, darkBlock.contains("--allpagesappbackgroundcolor: #1e2328"));
    assertTrue(darkBlock, darkBlock.contains("--allpagesapptexttitlecolor: #e6e9eb"));
    assertTrue("the light scope declares its own bubble", css.substring(scope).contains("--themeCommentBackgroundColor: initial"));

    // a dark compile that fails with no earlier dark result serves the built-in dark values, never a light block
    BrandingServiceImpl failing = newBrandingService(mock(SettingService.class), configurationManager, defaultInitParams());
    Map<String, String> broken = new HashMap<>(io.meeds.portal.theme.util.ThemeValueResolver.resolve(failing.getResolutionDefaults(),
                                                                                                         Map.of(),
                                                                                                         Map.of())
                                                                                                .getDark());
    broken.put("borderRadius", "8px; }");
    io.meeds.portal.theme.model.ResolvedTheme resolved = new io.meeds.portal.theme.model.ResolvedTheme();
    resolved.setLight(io.meeds.portal.theme.util.ThemeValueResolver.resolve(failing.getResolutionDefaults(), Map.of(), Map.of()).getLight());
    resolved.setDark(broken);
    when(themeService.resolve((io.meeds.portal.theme.model.Theme) null)).thenReturn(resolved);
    css = failing.compileThemeVersions(themeService);
    dark = css.indexOf(":root[data-display-mode=\"dark\"] {\n");
    media = css.indexOf("@media (prefers-color-scheme: dark)");
    assertTrue(css.substring(dark, media).toLowerCase().contains("--allpagesappbackgroundcolor: #1e2328"));
    assertTrue("and the template constants no theme sets, as the pristine dark values",
               css.substring(dark, media).toLowerCase().contains("--allpagesprimarybackground: #14181b"));
  }

  @Test
  public void shouldCheckEverythingBeforeTheFirstWriteOfTheFormerPage() throws Exception {
    SettingService settingService = mock(SettingService.class);
    BrandingServiceImpl brandingService = newBrandingService(settingService, mock(ConfigurationManager.class), defaultInitParams());
    io.meeds.portal.theme.service.ThemeService themeService = mock(io.meeds.portal.theme.service.ThemeService.class);
    brandingService.setThemeService(themeService);
    io.meeds.portal.theme.ThemeReadiness.setReady();
    try {
      Branding branding = new Branding();
      branding.setSiteName("Site");
      branding.setCustomCss("body { background: url(javascript:alert(1)) }");
      assertThrows(IllegalArgumentException.class, () -> brandingService.updateBrandingInformation(branding));
      verify(settingService, never()).set(any(), any(), any(), any());

      branding.setCustomCss(null);
      when(themeService.publishLegacy(any(), eq(false))).thenThrow(new IllegalArgumentException("branding.theme.invalidValue:primaryColor"));
      assertThrows(IllegalArgumentException.class, () -> brandingService.updateBrandingInformation(branding));
      verify(settingService, never()).set(any(), any(), any(), any());
    } finally {
      io.meeds.portal.theme.ThemeReadiness.reset();
    }
  }

  @Test
  public void shouldLayerEachImageFileBeforeItsGradient() {
    Map<String, String> values = BrandingServiceImpl.withImageUrls(Map.of("sideBarBackgroundImage",
                                                                          "linear-gradient(#fff, #000)",
                                                                          "sideBarBackgroundImageFile",
                                                                          "12",
                                                                          "appBackgroundImage",
                                                                          "none",
                                                                          "appBackgroundImageFile",
                                                                          "13"),
                                                                   4,
                                                                   true);
    assertEquals("url(/portal/rest/v1/platform/branding/themes/4/images/sideBarBackgroundImage?version=dark&v=12), linear-gradient(#fff, #000)",
                 values.get("sideBarBackgroundImage"));
    assertEquals("url(/portal/rest/v1/platform/branding/themes/4/images/appBackgroundImage?version=dark&v=13)",
                 values.get("appBackgroundImage"));
  }

  @Test
  public void shouldServeBothVersionsInOneStylesheet() throws Exception {
    File lessFile = new File(BRANDING_LESS_PATH);
    assumeTrue("branding.less of web/portal is needed to run the real compilation", lessFile.exists());
    ConfigurationManager configurationManager = mock(ConfigurationManager.class);
    when(configurationManager.getInputStream(LESS_FILE_PATH)).thenAnswer(invocation -> new FileInputStream(lessFile));
    BrandingServiceImpl brandingService = newBrandingService(mock(SettingService.class), configurationManager, defaultInitParams());
    io.meeds.portal.theme.service.ThemeService themeService = mock(io.meeds.portal.theme.service.ThemeService.class);
    io.meeds.portal.theme.model.ResolvedTheme resolved =
                                                        io.meeds.portal.theme.util.ThemeValueResolver.resolve(Map.of("primaryColor",
                                                                                                                       "#3F8487",
                                                                                                                       "appBackgroundColor",
                                                                                                                       "#FFFFFF",
                                                                                                                       // the template's literals, as the resolution defaults carry them
                                                                                                                       "primaryBackground",
                                                                                                                       "#f0f0f0",
                                                                                                                       "greyColor",
                                                                                                                       "#e1e8ee"),
                                                                                                                Map.of(),
                                                                                                                Map.of("primaryColor",
                                                                                                                       "#5FA9AC"));
    when(themeService.resolve((io.meeds.portal.theme.model.Theme) null)).thenReturn(resolved);

    String css = brandingService.compileThemeVersions(themeService);
    assertTrue(css, css.contains(":root { color-scheme: light; "));
    assertTrue(css, css.contains(":root[data-display-mode=\"dark\"] { color-scheme: dark; }"));
    assertTrue(css, css.contains("@media (prefers-color-scheme: dark) {"));
    assertTrue(css, css.contains(":root[data-display-mode=\"auto\"] {"));
    assertTrue(css, css.contains("[data-display-mode=\"light\"]:not(:root) {"));
    int dark = css.indexOf(":root[data-display-mode=\"dark\"] {\n");
    int auto = css.indexOf(":root[data-display-mode=\"auto\"] {\n");
    int scope = css.indexOf("[data-display-mode=\"light\"]:not(:root) {\n");
    assertTrue(css, dark > 0 && auto > dark && scope > auto);
    assertTrue("the dark block holds the dark value", css.substring(dark, auto).toLowerCase().contains("--allpagesprimarycolor: #5fa9ac"));
    assertTrue("the light scope repeats the light value", css.substring(scope).toLowerCase().contains("--allpagesprimarycolor: #3f8487"));
    String bubble = "--themeCommentBackgroundColor: " + resolved.getDark().get("commentBubbleColor");
    int media = css.indexOf("@media (prefers-color-scheme: dark)");
    assertTrue("the dark block carries the calculated bubble", css.substring(dark, media).contains(bubble));
    assertTrue("and so does the automatic block", css.substring(media, scope).contains(bubble));
    assertFalse("no bare :root left in the dark and scope blocks", css.substring(dark).contains("\n:root {"));
    assertTrue("template constants no theme sets take their dark value",
               css.substring(dark, auto).toLowerCase().contains("--allpagesprimarybackground: #14181b"));
    assertTrue(css.substring(dark, auto).toLowerCase().contains("--allpagesbordercolor: #3a424a"));
    assertTrue("and keep their light literal in light", css.substring(0, dark).toLowerCase().contains("--allpagesprimarybackground: #f0f0f0"));
    assertTrue(css.substring(scope).toLowerCase().contains("--allpagesbordercolor: #e1e8ee"));
  }

  @Test
  public void shouldEmitThePrimaryFillOnWhichWhiteTextReadsInEachVersion() throws Exception {
    File lessFile = new File(BRANDING_LESS_PATH);
    assumeTrue("branding.less of web/portal is needed to run the real compilation", lessFile.exists());
    ConfigurationManager configurationManager = mock(ConfigurationManager.class);
    when(configurationManager.getInputStream(LESS_FILE_PATH)).thenAnswer(invocation -> new FileInputStream(lessFile));
    BrandingServiceImpl brandingService = newBrandingService(mock(SettingService.class), configurationManager, defaultInitParams());
    io.meeds.portal.theme.service.ThemeService themeService = mock(io.meeds.portal.theme.service.ThemeService.class);
    io.meeds.portal.theme.model.ResolvedTheme resolved =
                                                        io.meeds.portal.theme.util.ThemeValueResolver.resolve(Map.of("primaryColor",
                                                                                                                       "#F2C230",
                                                                                                                       "appBackgroundColor",
                                                                                                                       "#FFFFFF"),
                                                                                                                Map.of(),
                                                                                                                Map.of("primaryColor",
                                                                                                                       "#FFE680"));
    when(themeService.resolve((io.meeds.portal.theme.model.Theme) null)).thenReturn(resolved);

    String css = brandingService.compileThemeVersions(themeService).toLowerCase();
    String lightFill = resolved.getLight().get(io.meeds.portal.theme.util.ThemeValueResolver.PRIMARY_FILL_COLOR).toLowerCase();
    String darkFill = resolved.getDark().get(io.meeds.portal.theme.util.ThemeValueResolver.PRIMARY_FILL_COLOR).toLowerCase();
    assertNotEquals("a light Primary is darkened for white text", "#f2c230", lightFill);
    int dark = css.indexOf(":root[data-display-mode=\"dark\"] {\n");
    int auto = css.indexOf(":root[data-display-mode=\"auto\"] {\n");
    assertTrue(css, dark > 0 && auto > dark);
    assertTrue(css, css.substring(0, dark).contains("--allpagesprimaryfillcolor: " + lightFill));
    assertTrue(css, css.substring(dark, auto).contains("--allpagesprimaryfillcolor: " + darkFill));
  }

  @Test
  public void shouldDeriveTheSkinShadesFromTheDarkColorsInTheDarkVersionOnly() throws Exception {
    File lessFile = new File(BRANDING_LESS_PATH);
    assumeTrue("branding.less of web/portal is needed to run the real compilation", lessFile.exists());
    ConfigurationManager configurationManager = mock(ConfigurationManager.class);
    when(configurationManager.getInputStream(LESS_FILE_PATH)).thenAnswer(invocation -> new FileInputStream(lessFile));
    BrandingServiceImpl brandingService = newBrandingService(mock(SettingService.class), configurationManager, defaultInitParams());
    io.meeds.portal.theme.service.ThemeService themeService = mock(io.meeds.portal.theme.service.ThemeService.class);
    io.meeds.portal.theme.model.ResolvedTheme resolved =
                                                        io.meeds.portal.theme.util.ThemeValueResolver.resolve(Map.of("primaryColor",
                                                                                                                       "#3F8487",
                                                                                                                       "primaryBackground",
                                                                                                                       "#f0f0f0",
                                                                                                                       "greyColor",
                                                                                                                       "#e1e8ee"),
                                                                                                                Map.of(),
                                                                                                                Map.of("primaryColor",
                                                                                                                       "#5FA9AC",
                                                                                                                       "secondaryColor",
                                                                                                                       "#476A9C"));
    when(themeService.resolve((io.meeds.portal.theme.model.Theme) null)).thenReturn(resolved);

    String css = brandingService.compileThemeVersions(themeService).toLowerCase();
    int dark = css.indexOf(":root[data-display-mode=\"dark\"] {\n");
    int auto = css.indexOf(":root[data-display-mode=\"auto\"] {\n");
    int scope = css.indexOf("[data-display-mode=\"light\"]:not(:root) {\n");
    String light = css.substring(0, dark);
    String darkBlock = css.substring(dark, auto);
    String autoBlock = css.substring(auto, scope);
    String scopeBlock = css.substring(scope);
    for (String property : DERIVED_SHADES) {
      assertTrue("the light version leaves " + property + " to the skin's light derivation", light.contains(property + ": initial"));
      assertTrue("and so does a light scope", scopeBlock.contains(property + ": initial"));
      assertFalse("the dark version derives " + property, darkBlock.contains(property + ": initial"));
      assertTrue(property + " in the dark block", darkBlock.contains(property + ": "));
      assertTrue(property + " in the automatic block", autoBlock.contains(property + ": "));
      assertFalse(autoBlock.contains(property + ": initial"));
    }
    // a hover raises the dark page background clear of the application surface (#1E2328), never darkens it
    assertTrue(darkBlock, darkBlock.contains("--allpagesprimarybackgroundhover: #252d32"));
    // a tint mixes the dark Primary into the dark application surface, the Secondary likewise
    assertTrue(darkBlock, darkBlock.contains("--allpagesrevealbackgroundselected: #2e4549"));
    assertTrue(darkBlock, darkBlock.contains("--allpagesinputfocusborder: #374e6e"));
    // an opacity of the Grey text colour, and a border raised from the dark grey
    assertTrue(darkBlock, darkBlock.contains("--allpagesgreycolorlighten1opacity3: rgba(95, 112, 138, 0.2)"));
    assertTrue(darkBlock, darkBlock.contains("--allpagesbtnborderbottom: #505c67"));

    // a theme's own dark application background is the one the tints mix into
    io.meeds.portal.theme.model.ResolvedTheme ownSurface =
                                                          io.meeds.portal.theme.util.ThemeValueResolver.resolve(Map.of("primaryColor",
                                                                                                                         "#3F8487",
                                                                                                                         "primaryBackground",
                                                                                                                         "#f0f0f0"),
                                                                                                                  Map.of(),
                                                                                                                  Map.of("primaryColor",
                                                                                                                         "#5FA9AC",
                                                                                                                         "appBackgroundColor",
                                                                                                                         "#000000"));
    when(themeService.resolve((io.meeds.portal.theme.model.Theme) null)).thenReturn(ownSurface);
    css = brandingService.compileThemeVersions(themeService).toLowerCase();
    darkBlock = css.substring(css.indexOf(":root[data-display-mode=\"dark\"] {\n"), css.indexOf(":root[data-display-mode=\"auto\"] {\n"));
    assertTrue(darkBlock, darkBlock.contains("--allpagesrevealbackgroundselected: #182a2b"));
  }

  @Test
  public void shouldDeclareThePageBackgroundAndTheDefaultBubbleOfEachVersionInItsBlock() throws Exception {
    File lessFile = new File(BRANDING_LESS_PATH);
    assumeTrue("branding.less of web/portal is needed to run the real compilation", lessFile.exists());
    ConfigurationManager configurationManager = mock(ConfigurationManager.class);
    when(configurationManager.getInputStream(LESS_FILE_PATH)).thenAnswer(invocation -> new FileInputStream(lessFile));
    BrandingServiceImpl brandingService = newBrandingService(mock(SettingService.class), configurationManager, defaultInitParams());
    io.meeds.portal.theme.service.ThemeService themeService = mock(io.meeds.portal.theme.service.ThemeService.class);
    io.meeds.portal.theme.model.ResolvedTheme resolved =
                                                        io.meeds.portal.theme.util.ThemeValueResolver.resolve(Map.of("pageBackgroundColor",
                                                                                                                       "#F0F0F0",
                                                                                                                       "pageBackgroundAttachment",
                                                                                                                       "scroll",
                                                                                                                       "pageWidth",
                                                                                                                       "1320px"),
                                                                                                                Map.of(),
                                                                                                                Map.of("pageBackgroundColor",
                                                                                                                       "#101418"));
    when(themeService.resolve((io.meeds.portal.theme.model.Theme) null)).thenReturn(resolved);

    String css = brandingService.compileThemeVersions(themeService);
    int dark = css.indexOf(":root[data-display-mode=\"dark\"] {\n");
    int media = css.indexOf("@media (prefers-color-scheme: dark)");
    int scope = css.indexOf("[data-display-mode=\"light\"]:not(:root) {");
    String light = css.substring(0, dark);
    String darkBlock = css.substring(dark, media);
    String auto = css.substring(media, scope);
    String lightScope = css.substring(scope);
    for (String block : List.of(light, lightScope)) {
      assertTrue(block, block.contains("--allPagesBackgroundColor: #F0F0F0;"));
      assertTrue(block, block.contains("--commentDefaultBackgroundColor: #f2f5f8;"));
    }
    String darkBubble = io.meeds.portal.theme.util.ThemeColorCalculator.commentBubble("#1E2328");
    for (String block : List.of(darkBlock, auto)) {
      assertTrue(block, block.contains("--allPagesBackgroundColor: #101418;"));
      assertTrue(block, block.contains("--commentDefaultBackgroundColor: " + darkBubble + ";"));
      assertFalse("the dark default bubble is never the light one", darkBubble.equalsIgnoreCase("#f2f5f8"));
    }
    assertTrue("the width is shared", darkBlock.contains("--allPagesWidth: 1320px;") && light.contains("--allPagesWidth: 1320px;"));
    assertTrue("scroll follows the content", light.contains("--allPagesBackgroundAttachment: local;"));
    assertTrue("an unset key is initial, never inherited from the other version",
               light.contains("--allPagesBackgroundRepeat: initial;"));
    // no page colour anywhere: the dark page sits below the dark application surface, the light one keeps the skin's
    when(themeService.resolve((io.meeds.portal.theme.model.Theme) null))
                                                                       .thenReturn(io.meeds.portal.theme.util.ThemeValueResolver.resolve(Map.of(),
                                                                                                                                           Map.of(),
                                                                                                                                           Map.of()));
    css = brandingService.compileThemeVersions(themeService);
    dark = css.indexOf(":root[data-display-mode=\"dark\"] {\n");
    media = css.indexOf("@media (prefers-color-scheme: dark)");
    assertTrue(css.substring(dark, media).contains("--allPagesBackgroundColor: #14181B;"));
    assertTrue(css.substring(0, dark).contains("--allPagesBackgroundColor: initial;"));
  }

  @Test
  @SuppressWarnings({ "rawtypes", "unchecked" })
  public void shouldReadThePageSettingsFromTheThemeInUseOnceReady() throws Exception {
    File lessFile = new File(BRANDING_LESS_PATH);
    assumeTrue("branding.less of web/portal is needed: the theme stylesheet needs its template", lessFile.exists());
    ConfigurationManager configurationManager = mock(ConfigurationManager.class);
    when(configurationManager.getInputStream(LESS_FILE_PATH)).thenAnswer(invocation -> new FileInputStream(lessFile));
    SettingService settingService = mock(SettingService.class);
    when(settingService.get(org.exoplatform.commons.api.settings.data.Context.GLOBAL,
                            org.exoplatform.commons.api.settings.data.Scope.GLOBAL,
                            "page.backgroundColor")).thenReturn((SettingValue) SettingValue.create("#ABCDEF"));
    BrandingServiceImpl brandingService = newBrandingService(settingService, configurationManager, defaultInitParams());
    io.meeds.portal.theme.service.ThemeService themeService = mock(io.meeds.portal.theme.service.ThemeService.class);
    io.meeds.portal.theme.model.ResolvedTheme resolved = new io.meeds.portal.theme.model.ResolvedTheme();
    resolved.setLight(new HashMap<>(Map.of("pageBackgroundColor", "#123456", "pageBackgroundImage", "none", "pageWidth", "1320px")));
    when(themeService.resolve((io.meeds.portal.theme.model.Theme) null)).thenReturn(resolved);
    when(themeService.getState()).thenReturn(new io.meeds.portal.theme.model.BrandingState(1, true, null, null, null, null, null, null, null, null, null, 0));
    brandingService.setThemeService(themeService);
    assertFalse("before the readiness flag, the inline page style stays", brandingService.isPageStyleInStylesheet());
    assertEquals("#ABCDEF", brandingService.getPageBackgroundColor());
    io.meeds.portal.theme.ThemeReadiness.setReady();
    try {
      assertTrue(brandingService.isPageStyleInStylesheet());
      BrandingServiceImpl noTemplate = newBrandingService(settingService, mock(ConfigurationManager.class), defaultInitParams());
      noTemplate.setThemeService(themeService);
      assertFalse("no template, no theme stylesheet: the page style stays inline", noTemplate.isPageStyleInStylesheet());
      assertEquals("the published theme, not the former setting", "#123456", brandingService.getPageBackgroundColor());
      assertEquals("1320px", brandingService.getPageWidth());
      assertNull("no effect", brandingService.getPageBackgroundEffect());
      assertNull(brandingService.getPageBackgroundRepeat());
    } finally {
      io.meeds.portal.theme.ThemeReadiness.reset();
    }
  }

  @Test
  @SuppressWarnings({ "rawtypes", "unchecked" })
  public void shouldReadTheStickyTopBarFromTheThemeInUseOnceReady() {
    // the former setting says the opposite of the theme in use, in both directions
    assertStickyTopBar("true", "false", true);
    assertStickyTopBar(null, "true", false);
    assertStickyTopBar("false", null, false);
  }

  @SuppressWarnings({ "rawtypes", "unchecked" })
  private void assertStickyTopBar(String themeValue, String legacyValue, boolean expected) {
    SettingService settingService = mock(SettingService.class);
    if (legacyValue != null) {
      when(settingService.get(org.exoplatform.commons.api.settings.data.Context.GLOBAL,
                              org.exoplatform.commons.api.settings.data.Scope.GLOBAL,
                              "topBarSticky")).thenReturn((SettingValue) SettingValue.create(legacyValue));
    }
    BrandingServiceImpl brandingService = newBrandingService(settingService, mock(ConfigurationManager.class), defaultInitParams());
    io.meeds.portal.theme.service.ThemeService themeService = mock(io.meeds.portal.theme.service.ThemeService.class);
    io.meeds.portal.theme.model.ResolvedTheme resolved = new io.meeds.portal.theme.model.ResolvedTheme();
    if (themeValue != null) {
      resolved.setLight(new HashMap<>(Map.of("topBarSticky", themeValue)));
    }
    when(themeService.resolve((io.meeds.portal.theme.model.Theme) null)).thenReturn(resolved);
    when(themeService.getState()).thenReturn(new io.meeds.portal.theme.model.BrandingState(1, true, null, null, null, null, null, null, null, null, null, 0));
    brandingService.setThemeService(themeService);
    io.meeds.portal.theme.ThemeReadiness.setReady();
    try {
      assertEquals(expected, brandingService.isTopBarSticky());
    } finally {
      io.meeds.portal.theme.ThemeReadiness.reset();
    }
  }

  @Test
  public void shouldTellWhetherTheTopBarOfEachVersionLetsThePageBackgroundThrough() {
    // a colour at rest or once scrolled that is not fully opaque, each version on its own
    assertTopBarTransparent(Map.of("topBarBackgroundColor", "#FFFFFF00"), Map.of("topBarBackgroundColor", "#14181BFF"), true, false);
    assertTopBarTransparent(Map.of("topBarBackgroundColor", "#FFFFFF", "topBarBackgroundScrollColor", "#FFFFFFC7"),
                            Map.of("topBarBackgroundColor", "transparent"),
                            true,
                            true);
    assertTopBarTransparent(Map.of("topBarBackgroundColor", "#FFFFFFFF", "topBarBackgroundScrollColor", "#FF0000FF"),
                            Map.of("topBarBackgroundScrollColor", "#1E232880"),
                            false,
                            true);
    assertTopBarTransparent(Map.of(), Map.of(), false, false);
  }

  @Test
  public void shouldTellWhetherTheTopBarLetsThePageBackgroundThroughBeforeTheThemesAreReady() {
    SettingService settingService = mock(SettingService.class);
    stub(settingService, "topBarBackgroundScrollColor", "#FFFFFFC7");
    BrandingServiceImpl brandingService = newBrandingService(settingService, mock(ConfigurationManager.class), defaultInitParams());
    assertTrue(brandingService.isTopBarTransparent(false));
    // a page has the light version only then
    assertFalse(brandingService.isTopBarTransparent(true));
    // the configured Topbar colour is opaque
    assertFalse(newBrandingService(mock(SettingService.class),
                                   mock(ConfigurationManager.class),
                                   defaultInitParams()).isTopBarTransparent(false));
  }

  private void assertTopBarTransparent(Map<String, String> light,
                                       Map<String, String> dark,
                                       boolean lightExpected,
                                       boolean darkExpected) {
    BrandingServiceImpl brandingService = newBrandingService(mock(SettingService.class), mock(ConfigurationManager.class), defaultInitParams());
    io.meeds.portal.theme.service.ThemeService themeService = mock(io.meeds.portal.theme.service.ThemeService.class);
    io.meeds.portal.theme.model.ResolvedTheme resolved = new io.meeds.portal.theme.model.ResolvedTheme();
    resolved.setLight(new HashMap<>(light));
    resolved.setDark(new HashMap<>(dark));
    when(themeService.resolve((io.meeds.portal.theme.model.Theme) null)).thenReturn(resolved);
    when(themeService.getState()).thenReturn(new io.meeds.portal.theme.model.BrandingState(1, true, null, null, null, null, null, null, null, null, null, 0));
    brandingService.setThemeService(themeService);
    io.meeds.portal.theme.ThemeReadiness.setReady();
    try {
      assertEquals(lightExpected, brandingService.isTopBarTransparent(false));
      assertEquals(darkExpected, brandingService.isTopBarTransparent(true));
    } finally {
      io.meeds.portal.theme.ThemeReadiness.reset();
    }
  }

  @Test
  public void shouldCompileOneVersionsValuesOrRefuseThemWithTheCompilationCode() throws Exception {
    File lessFile = new File(BRANDING_LESS_PATH);
    assumeTrue("branding.less of web/portal is needed to run the real compilation", lessFile.exists());
    SettingService settingService = mock(SettingService.class);
    ConfigurationManager configurationManager = mock(ConfigurationManager.class);
    when(configurationManager.getInputStream(LESS_FILE_PATH)).thenAnswer(invocation -> new FileInputStream(lessFile));
    BrandingServiceImpl brandingService = newBrandingService(settingService, configurationManager, defaultInitParams());

    // a dark version's values, the page margins' overrides applied as in the real compile
    String css = brandingService.compileThemeStyle(Map.of("primaryColor", "#9BB8E0", "pageMarginTop", "30px"));
    assertTrue(css, css.contains("#9BB8E0") || css.contains("#9bb8e0"));
    // a plain value the grammar would refuse never reaches here: Less refusing one is the trial compile's refusal
    IllegalArgumentException e = assertThrows(IllegalArgumentException.class,
                                              () -> brandingService.compileThemeStyle(Map.of("borderRadius", "8px; }")));
    assertEquals("branding.theme.stylesheetCompilationError", e.getMessage());
  }

  @Test
  public void shouldRefuseASaveWhoseEffectiveStylesheetDoesNotCompile() throws Exception {
    File lessFile = new File(BRANDING_LESS_PATH);
    assumeTrue("branding.less of web/portal is needed to run the real compilation", lessFile.exists());
    // a stored value that breaks the template (legacy data, the read path is not re-validated)
    SettingService settingService = mock(SettingService.class);
    stub(settingService, "borderRadius", "8px; }");
    ConfigurationManager configurationManager = mock(ConfigurationManager.class);
    when(configurationManager.getInputStream(LESS_FILE_PATH)).thenAnswer(invocation -> new FileInputStream(lessFile));
    BrandingServiceImpl brandingService = newBrandingService(settingService, configurationManager, defaultInitParams());
    brandingService.start();

    // the trial compiles the effective stylesheet (stored values + submitted ones): refused, nothing stored
    IllegalArgumentException e = assertThrows(IllegalArgumentException.class,
                                              () -> brandingService.updateBrandingInformation(branding("primaryColor", "#476A9C")));
    assertEquals("branding.theme.stylesheetCompilationError", e.getMessage());
    verify(settingService, never()).set(eq(BRANDING_CONTEXT), eq(BRANDING_SCOPE), eq("primaryColor"), any());
    // a save that repairs the broken value compiles and is accepted
    brandingService.updateBrandingInformation(branding("borderRadius", "8px"));
    verify(settingService).set(eq(BRANDING_CONTEXT), eq(BRANDING_SCOPE), eq("borderRadius"), any());
    // the grammar refusal carries the key
    e = assertThrows(IllegalArgumentException.class, () -> brandingService.updateBrandingInformation(branding("appMarginTop", "12px; }")));
    assertEquals("branding.theme.invalidValue:appMarginTop", e.getMessage());
  }

  @Test
  public void shouldRefuseFreeFormValuesOfEveryAreaThatWouldInjectCss() throws Exception {
    File lessFile = new File(BRANDING_LESS_PATH);
    assumeTrue("branding.less of web/portal is needed to run the real compilation", lessFile.exists());
    SettingService settingService = mock(SettingService.class);
    ConfigurationManager configurationManager = mock(ConfigurationManager.class);
    when(configurationManager.getInputStream(LESS_FILE_PATH)).thenAnswer(invocation -> new FileInputStream(lessFile));
    BrandingServiceImpl brandingService = newBrandingService(settingService, configurationManager, defaultInitParams());
    brandingService.start();

    // Topbar, Sidebar and Drawer keys follow the same grammar as the application keys: a value that would compile
    // under the Less escape but inject CSS is refused before anything is stored
    for (String[] probe : new String[][] {
        { "sideBarBackgroundImage", "none; } body { display: none } x {" },
        { "topBarTextFontWeight", "bold; } * { visibility: hidden } a {" },
        { "drawerBackgroundPosition", "left; } :root { --allPagesPrimaryColor: red } a {" },
        { "topBarBackgroundImage", "linear-gradient(rgba(1;} body{display:none} a{), #fff)" },
        { "primaryColor", "red; } body { display: none } a {" } }) {
      IllegalArgumentException e = assertThrows(probe[0],
                                                IllegalArgumentException.class,
                                                () -> brandingService.updateBrandingInformation(branding(probe[0], probe[1])));
      assertEquals("branding.theme.invalidValue:" + probe[0], e.getMessage());
      verify(settingService, never()).set(eq(BRANDING_CONTEXT), eq(BRANDING_SCOPE), eq(probe[0]), any());
    }
    // the grammar the UI and the server produce is accepted for those areas too
    brandingService.updateBrandingInformation(branding("sideBarBackgroundImage", CONIC_GRADIENT));
    brandingService.updateBrandingInformation(branding("topBarBackgroundImage", "url(/portal/rest/v1/platform/branding/topBarBackground?v=12), " + LINEAR_GRADIENT));
    brandingService.updateBrandingInformation(branding("drawerBackgroundPosition", "left top"));
    brandingService.updateBrandingInformation(branding("primaryColor", "#476A9C"));
    // the historical check answers with a message code, never with the submitted value
    IllegalArgumentException e = assertThrows(IllegalArgumentException.class,
                                              () -> brandingService.updateBrandingInformation(branding("primaryColor", "javascript:alert(1)")));
    assertEquals("branding.css.forbiddenValue", e.getMessage());
  }

  @Test
  public void shouldServePristineTemplateWhenTheFirstCompileFails() throws Exception {
    File lessFile = new File(BRANDING_LESS_PATH);
    assumeTrue("branding.less of web/portal is needed to run the real compilation", lessFile.exists());
    // a stored value that breaks the template before anything compiled (the read path is not re-validated)
    SettingService settingService = mock(SettingService.class);
    stub(settingService, "borderRadius", "8px; }");
    ConfigurationManager configurationManager = mock(ConfigurationManager.class);
    when(configurationManager.getInputStream(LESS_FILE_PATH)).thenAnswer(invocation -> new FileInputStream(lessFile));
    BrandingServiceImpl brandingService = newBrandingService(settingService, configurationManager, defaultInitParams());
    brandingService.start();

    String css = brandingService.getThemeCSSContent();
    assertNotNull("the pristine template is served, not nothing", css);
    assertTrue(css, css.contains("--allPagesBorderRadius: 8px;"));
    // remembered: the failing compile does not run again on the next request
    assertSame(css, brandingService.getThemeCSSContent());
  }

  @Test
  public void shouldRejectMalformedApplicationStylingValues() {
    SettingService settingService = mock(SettingService.class);
    ConfigurationManager configurationManager = mock(ConfigurationManager.class);
    BrandingServiceImpl brandingService = newBrandingService(settingService, configurationManager, defaultInitParams());

    assertThrows(IllegalArgumentException.class, () -> brandingService.updateBrandingInformation(branding("appMarginTop", "12px; }")));
    assertThrows(IllegalArgumentException.class, () -> brandingService.updateBrandingInformation(branding("pageMarginTop", "12px; }")));
    assertThrows(IllegalArgumentException.class, () -> brandingService.updateBrandingInformation(branding("appBorderColor", "red")));
    assertThrows(IllegalArgumentException.class, () -> brandingService.updateBrandingInformation(branding("topBarSticky", "yes")));
    assertThrows(IllegalArgumentException.class, () -> brandingService.updateBrandingInformation(branding("drawerIconColor", "red")));
    assertThrows(IllegalArgumentException.class,
                 () -> brandingService.updateBrandingInformation(branding("topBarIconColor", "#FF00FF; }")));
    assertThrows(IllegalArgumentException.class,
                 () -> brandingService.updateBrandingInformation(branding("appIconColor", "#707070; }")));
    assertThrows(IllegalArgumentException.class,
                 () -> brandingService.updateBrandingInformation(branding("appBackgroundImage", "url(javascript:alert(1))")));
    assertThrows(IllegalArgumentException.class,
                 () -> brandingService.updateBrandingInformation(branding("appTextTitleBackgroundImage", "url(javascript:alert(1))")));
    assertThrows(IllegalArgumentException.class,
                 () -> brandingService.updateBrandingInformation(branding("appTextTitleFontWeight", "bold; background: url(x)")));
    assertThrows(IllegalArgumentException.class,
                 () -> brandingService.updateBrandingInformation(branding("appBoxShadow", "0 0 1px red; color: url(x)")));
    assertThrows(IllegalArgumentException.class,
                 () -> brandingService.updateBrandingInformation(branding("appTextTitleBackgroundPaddingTop", "4px; }")));

    // the grammar the UI produces is accepted
    brandingService.updateBrandingInformation(branding("appMarginTop", "32px"));
    brandingService.updateBrandingInformation(branding("pageMarginTop", "30px"));
    brandingService.updateBrandingInformation(branding("appBorderColor", "#3F8487FF"));
    brandingService.updateBrandingInformation(branding("appBackgroundImage", RADIAL_GRADIENT));
    brandingService.updateBrandingInformation(branding("appBackgroundImage", CONIC_GRADIENT));
    brandingService.updateBrandingInformation(branding("appTextTitleBackgroundImage", LINEAR_GRADIENT));
    brandingService.updateBrandingInformation(branding("appTextTitleBackgroundPaddingTop", "4px"));
    brandingService.updateBrandingInformation(branding("appTextTitleBackgroundRadius", "8px"));
    brandingService.updateBrandingInformation(branding("appTextTitleFontWeight", "bold"));
    brandingService.updateBrandingInformation(branding("appBoxShadow",
                                                       "0px 3px 3px -2px rgba(0, 0, 0, 0.2), 0px 3px 4px 0px rgba(0, 0, 0, 0.14), 0px 1px 8px 0px rgba(0, 0, 0, 0.12)"));
    brandingService.updateBrandingInformation(branding("topBarSticky", "true"));
    brandingService.updateBrandingInformation(branding("topBarBackgroundScrollColor", "#00FF00FF"));
    brandingService.updateBrandingInformation(branding("sideBarIconColor", "#3F8487FF"));
    brandingService.updateBrandingInformation(branding("topBarIconColor", "transparent"));
    brandingService.updateBrandingInformation(branding("appIconColor", "#707070"));
  }

  /**
   * Container and platform-wide icon colours: a key that is not set is emitted as
   * the CSS keyword {@code initial}, a guaranteed-invalid custom property the
   * skin's fallback chains treat as absent (each icon family keeps its own
   * built-in colour); a stored value travels verbatim.
   */
  @Test
  public void shouldEmitContainerIconColoursAsInitialWhenUnsetAndVerbatimWhenSet() throws Exception {
    File lessFile = new File(BRANDING_LESS_PATH);
    assumeTrue("branding.less of web/portal is needed to run the real compilation", lessFile.exists());

    SettingService settingService = mock(SettingService.class);
    stub(settingService, "topBarIconColor", "#FF00FFFF");
    stub(settingService, "appIconColor", "#00AA00FF");

    ConfigurationManager configurationManager = mock(ConfigurationManager.class);
    when(configurationManager.getInputStream(LESS_FILE_PATH)).thenAnswer(invocation -> new FileInputStream(lessFile));

    BrandingServiceImpl brandingService = newBrandingService(settingService, configurationManager, defaultInitParams());
    brandingService.start();

    String css = brandingService.getThemeCSSContent();
    assertNotNull("The Less template must compile with the icon colour variables", css);
    assertTrue(css, css.contains("--allPagesTopBarIconColor: #FF00FFFF;"));
    assertTrue(css, css.contains("--allPagesSideBarIconColor: initial;"));
    assertTrue(css, css.contains("--allPagesDrawerIconColor: initial;"));
    assertTrue(css, css.contains("--allPagesAppIconColor: #00AA00FF;"));

    Map<String, String> themeStyle = brandingService.getThemeStyle();
    assertEquals("#FF00FFFF", themeStyle.get("topBarIconColor"));
    assertFalse(themeStyle.containsKey("sideBarIconColor"));
    assertFalse(themeStyle.containsKey("drawerIconColor"));
    assertEquals("#00AA00FF", themeStyle.get("appIconColor"));
    Map<String, String> defaults = brandingService.getDefaultThemeStyle();
    assertEquals("", defaults.get("drawerIconColor"));
    assertEquals("", defaults.get("appIconColor"));
  }

  private Branding branding(String key, String value) {
    Branding branding = new Branding();
    Map<String, String> themeStyle = new HashMap<>();
    themeStyle.put(key, value);
    branding.setThemeStyle(themeStyle);
    branding.setLoginTitle(new HashMap<>());
    branding.setLoginSubtitle(new HashMap<>());
    return branding;
  }

  private void stub(SettingService settingService, String key, String value) {
    when(settingService.get(BRANDING_CONTEXT, BRANDING_SCOPE, key)).thenReturn((SettingValue) SettingValue.create(value));
  }

  private InitParams defaultInitParams() {
    InitParams initParams = new InitParams();
    ValuesParam themeVariables = new ValuesParam();
    themeVariables.setName(BRANDING_THEME_VARIABLES);
    List<String> variables = Arrays.asList("primaryColor:#3f8487", // legacy declaration form
                                           "fontFamily=Arimo",
                                           "secondaryColor=secondaryColor:#abcdef", // legacy override form (exo.properties X=X:value)
                                           "textColor=#20282c",
                                           "borderRadius=8px",
                                           "topBarBackgroundColor=#FFFFFFFF",
                                           "topBarBackgroundImage=none",
                                           "sideBarBackgroundImage=none",
                                           "drawerBackgroundImage=none",
                                           "pageMarginTop=",
                                           "pageMarginRight=",
                                           "appMarginTop=",
                                           "appMarginRight=",
                                           "appMarginLeft=12px", // configured override
                                           "appBorderColor=",
                                           "appBorderSize=",
                                           "appBoxShadow=",
                                           "appBorderRadiusTopLeft=8px; }", // malformed configured value
                                           "appBackgroundColor=",
                                           "appBackgroundImage=",
                                           "appBackgroundRepeat=",
                                           "drawerBackgroundColor=",
                                           "appTextTitleColor=",
                                           "appTextHeaderColor=",
                                           "appTextTitleFontWeight=",
                                           "appTextTitleBackgroundPaddingTop=",
                                           "appTextTitleBackgroundImage=",
                                           "appTextTitleBackgroundRadius=",
                                           "topBarSticky=false",
                                           "topBarBackgroundScrollColor=",
                                           "topBarIconColor=",
                                           "sideBarIconColor=",
                                           "drawerIconColor=",
                                           "appIconColor=");
    themeVariables.setValues(variables);
    initParams.addParam(themeVariables);

    ValueParam lessPath = new ValueParam();
    lessPath.setName(BRANDING_THEME_LESS_PATH);
    lessPath.setValue(LESS_FILE_PATH);
    initParams.addParam(lessPath);

    ValueParam pageWidth = new ValueParam();
    pageWidth.setName(BRANDING_PAGE_WIDTH_INIT_PARAM);
    pageWidth.setValue("1440px");
    initParams.addParam(pageWidth);

    ValueParam pageBackgroundColor = new ValueParam();
    pageBackgroundColor.setName(BRANDING_PAGE_BG_COLOR_INIT_PARAM);
    pageBackgroundColor.setValue("#F0F0F0");
    initParams.addParam(pageBackgroundColor);
    return initParams;
  }

  private BrandingServiceImpl newBrandingService(SettingService settingService,
                                                 ConfigurationManager configurationManager,
                                                 InitParams initParams) {
    LocaleConfigService localeConfigService = mock(LocaleConfigService.class);
    return new BrandingServiceImpl(mock(PortalContainer.class),
                                   configurationManager,
                                   settingService,
                                   mock(FileService.class),
                                   mock(UploadService.class),
                                   localeConfigService,
                                   mock(ListenerService.class),
                                   mock(UserACL.class),
                                   initParams);
  }


  @Test
  public void shouldCompileTheLightBlockFromLessNotFromTheResolvedBubbleEntries() throws Exception {
    File lessFile = new File(BRANDING_LESS_PATH);
    assumeTrue("branding.less of web/portal is needed to run the real compilation", lessFile.exists());
    ConfigurationManager configurationManager = mock(ConfigurationManager.class);
    when(configurationManager.getInputStream(LESS_FILE_PATH)).thenAnswer(invocation -> new FileInputStream(lessFile));
    BrandingServiceImpl brandingService = newBrandingService(mock(SettingService.class), configurationManager, defaultInitParams());
    io.meeds.portal.theme.service.ThemeService themeService = mock(io.meeds.portal.theme.service.ThemeService.class);
    io.meeds.portal.theme.model.ResolvedTheme resolved =
        io.meeds.portal.theme.util.ThemeValueResolver.resolve(Map.of("primaryColor", "#3F8487", "appBackgroundColor", "#EBADCBFF",
                                                                     "drawerBackgroundColor", "#3F8487"),
                                                              Map.of(),
                                                              Map.of());
    when(themeService.resolve((io.meeds.portal.theme.model.Theme) null)).thenReturn(resolved);
    String lightBubble = resolved.getLight().get("commentBubbleColor");
    assertEquals("color-mix(in srgb, #EBADCBFF 60%, white)", lightBubble);

    String with = brandingService.compileThemeVersions(themeService);
    resolved.getLight().remove("commentBubbleColor");
    resolved.getLight().remove("drawerCommentBubbleColor");
    String without = brandingService.compileThemeVersions(themeService);

    String dark = ":root[data-display-mode=\"dark\"] { color-scheme: dark; }";
    assertTrue(with, with.indexOf(dark) > 0);
    assertEquals("the light block is the same with or without the resolved bubble entries",
                 without.substring(0, without.indexOf(dark)),
                 with.substring(0, with.indexOf(dark)));
    assertEquals(without, with);
    assertTrue(with, with.substring(0, with.indexOf(dark)).contains("--allPagesCommentBackgroundColor: " + lightBubble + ";"));
    assertTrue(with, with.substring(0, with.indexOf(dark))
                         .contains("--allPagesDrawerCommentBackgroundColor: color-mix(in srgb, #3F8487 60%, white);"));
  }

}
