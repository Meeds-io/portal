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
package org.exoplatform.portal.webui.util;

import static java.util.Map.entry;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.RETURNS_SELF;
import static org.mockito.Mockito.doNothing;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.when;

import java.io.File;
import java.io.InputStream;
import java.io.StringWriter;
import java.lang.reflect.Field;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.ListResourceBundle;
import java.util.Locale;
import java.util.Map;

import javax.portlet.WindowState;

import org.json.JSONTokener;
import org.jsoup.Jsoup;
import org.jsoup.nodes.Document;
import org.jsoup.nodes.Element;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import org.exoplatform.container.ExoContainer;
import org.exoplatform.container.ExoContainerContext;
import org.exoplatform.groovyscript.GroovyTemplate;
import org.exoplatform.groovyscript.text.TemplateService;
import org.exoplatform.groovyscript.text.TemplateStatisticService;
import org.exoplatform.portal.application.PortalApplication;
import org.exoplatform.portal.application.PortalRequestContext;
import org.exoplatform.portal.branding.BrandingService;
import org.exoplatform.portal.config.model.Application;
import org.exoplatform.portal.config.model.Container;
import org.exoplatform.portal.config.model.ModelObject;
import org.exoplatform.portal.module.ModuleRegistry;
import org.exoplatform.portal.mop.service.LayoutService;
import org.exoplatform.portal.webui.application.UIPortlet;
import org.exoplatform.portal.webui.container.UIContainer;
import org.exoplatform.portal.webui.container.UITabContainer;
import org.exoplatform.portal.webui.page.UISiteBody;
import org.exoplatform.services.cache.CacheService;
import org.exoplatform.services.cache.concurrent.ConcurrentFIFOExoCache;
import org.exoplatform.services.resources.Orientation;
import org.exoplatform.web.application.JavascriptManager;
import org.exoplatform.web.application.RequestContext;
import org.exoplatform.web.application.RequireJS;
import org.exoplatform.webui.application.ConfigurationManager;
import org.exoplatform.webui.application.WebuiApplication;
import org.exoplatform.webui.core.UIComponent;
import org.exoplatform.webui.core.lifecycle.WebuiBindingContext;

import jakarta.servlet.ServletConfig;
import jakarta.servlet.ServletContext;

/**
 * How the style name, name, id, title, width and height of a page container and
 * of a window are written in the page. The shipped templates are rendered and
 * their attributes read back with an HTML parser; the page mapping, the
 * component, its lifecycle, the template service and the resolver of the portal
 * application are the real ones.
 */
public class ContainerAttributeValuesTest {

  private static final Path                      WEBAPP             = Path.of("../web/portal/src/main/webapp");

  private static final String                    GROOVY             = "/groovy/portal/webui/";

  private static final String                    CONTAINERS         = "system:" + GROOVY + "container/";

  // What a first rendering stores, replaced in what it writes by the values
  // under test to get what the second one is expected to write
  private static final String                    CLASS_TOKEN        = "classToken";

  private static final String                    NAME_TOKEN         = "nameToken";

  private static final String                    TITLE_TOKEN        = "titleToken";

  private static final String                    ID_TOKEN           = "idToken";

  private static final String                    CHILD_ID_TOKEN     = "childToken";

  private static final String                    WIDTH_TOKEN        = "111px";

  private static final String                    HEIGHT_TOKEN       = "222px";

  private static final String                    CHILD_WIDTH_TOKEN  = "333px";

  private static final List<String>              BOX                =
                                                     List.of(CLASS_TOKEN, ID_TOKEN, WIDTH_TOKEN, HEIGHT_TOKEN);

  private static final List<String>              TABLE              =
                                                       List.of(CLASS_TOKEN,
                                                               ID_TOKEN,
                                                               WIDTH_TOKEN,
                                                               HEIGHT_TOKEN,
                                                               CHILD_ID_TOKEN,
                                                               CHILD_WIDTH_TOKEN);

  /** Each container template printing the values, with those it prints */
  private static final Map<String, List<String>> TEMPLATES          =
                                                           Map.ofEntries(entry("UIAddOnColumnContainer",
                                                                               List.of(CLASS_TOKEN,
                                                                                       NAME_TOKEN,
                                                                                       ID_TOKEN,
                                                                                       HEIGHT_TOKEN)),
                                                                         entry("UIAddOnContainer",
                                                                               List.of(CLASS_TOKEN,
                                                                                       NAME_TOKEN,
                                                                                       ID_TOKEN,
                                                                                       WIDTH_TOKEN,
                                                                                       HEIGHT_TOKEN)),
                                                                         entry("UIColumnContainer",
                                                                               List.of(ID_TOKEN, HEIGHT_TOKEN)),
                                                                         entry("UIContainer", BOX),
                                                                         entry("UIMobileSwipeContainer",
                                                                               List.of(CLASS_TOKEN,
                                                                                       ID_TOKEN,
                                                                                       WIDTH_TOKEN,
                                                                                       HEIGHT_TOKEN,
                                                                                       CHILD_ID_TOKEN)),
                                                                         entry("UIResponsiveColumnContainer",
                                                                               List.of(CLASS_TOKEN, ID_TOKEN, HEIGHT_TOKEN)),
                                                                         entry("UIResponsiveColumnGroupContainer", BOX),
                                                                         entry("UIResponsiveContainer", BOX),
                                                                         entry("UIResponsiveRowContainer",
                                                                               List.of(CLASS_TOKEN, ID_TOKEN)),
                                                                         entry("UIResponsiveTableBigSmallColumnContainer",
                                                                               TABLE),
                                                                         entry("UIResponsiveTableColumnContainer", TABLE),
                                                                         entry("UIResponsiveTableFourColumnContainer", TABLE),
                                                                         entry("UIResponsiveTableSmallBigColumnContainer",
                                                                               TABLE),
                                                                         entry("UIResponsiveTableThreeColumnContainer", TABLE),
                                                                         entry("UIResponsiveTableTwoColumnContainer", TABLE),
                                                                         entry("UISimpleColumnContainer", BOX),
                                                                         entry("UISimpleRowContainer", BOX),
                                                                         entry("UISimpleTableContainer", BOX),
                                                                         entry("UISwitchingContainer",
                                                                               List.of(CLASS_TOKEN,
                                                                                       ID_TOKEN,
                                                                                       HEIGHT_TOKEN,
                                                                                       CHILD_ID_TOKEN,
                                                                                       CHILD_WIDTH_TOKEN)),
                                                                         entry("UITabContainer",
                                                                               List.of(CLASS_TOKEN, ID_TOKEN, TITLE_TOKEN)),
                                                                         entry("UITableAutofitColumnContainer", TABLE),
                                                                         entry("UITableColumnContainer", TABLE),
                                                                         entry("UITopBarContainer",
                                                                               List.of(CLASS_TOKEN,
                                                                                       ID_TOKEN,
                                                                                       WIDTH_TOKEN,
                                                                                       HEIGHT_TOKEN,
                                                                                       CHILD_ID_TOKEN)),
                                                                         entry("UIVColContainer", BOX),
                                                                         entry("UIVRowContainer", BOX));

  private static final List<String>              NAMES              = List.of("layout-sticky-section",
                                                                              "ms-5 me-15",
                                                                              "first-class second_class third.class,4:5",
                                                                              "50\" wide",
                                                                              "R&D",
                                                                              "R&amp;D",
                                                                              "it's",
                                                                              "a<b",
                                                                              "élève 中文 \uD83D\uDE00",
                                                                              "two\tnames\nlines");

  private static final List<String>              KEPT_IDS           = List.of("plain",
                                                                              "my-id_1.a:b",
                                                                              "élève-2",
                                                                              "中文");

  private static final List<String>              REPLACED_IDS       = List.of("50\" wide",
                                                                              "R&D",
                                                                              "it's",
                                                                              "a<b",
                                                                              "two words",
                                                                              "a/b",
                                                                              "a`b",
                                                                              "a$b",
                                                                              "a\\b");

  private static final List<String>              KEPT_SIZES         = List.of("250px",
                                                                              "100%",
                                                                              "calc(100% - 2rem)",
                                                                              "min(10px, 5vw)",
                                                                              "var(--w)",
                                                                              "R&D",
                                                                              "it's",
                                                                              "a<b");

  private static final List<String>              IGNORED_SIZES      = List.of("50\" wide",
                                                                              "\"",
                                                                              "javascript:",
                                                                              "JavaScript:10px",
                                                                              "10px JAVASCRIPT:");

  private ExoContainer                           previousContainer;

  /** Held here: the kernel only keeps a weak reference to the current one */
  private ExoContainer                           container;

  private PortalRequestContext                   context;

  private StringWriter                           output;

  /** The scripts the templates added to the page */
  private final List<String>                     scripts            = new ArrayList<>();

  @Before
  public void setUp() throws Exception {
    URL found = new File("found").toURI().toURL();
    ServletContext servletContext = mock(ServletContext.class);
    when(servletContext.getContextPath()).thenReturn("/portal");
    when(servletContext.getResource(anyString())).thenAnswer(i -> Files.exists(file(i.getArgument(0))) ? found : null);
    when(servletContext.getResourceAsStream(anyString())).thenAnswer(i -> {
      Path file = file(i.getArgument(0));
      return Files.exists(file) ? Files.newInputStream(file) : null;
    });
    ServletConfig servletConfig = mock(ServletConfig.class);
    when(servletConfig.getServletContext()).thenReturn(servletContext);
    PortalApplication application = new PortalApplication(servletConfig);
    try (InputStream configuration = getClass().getResourceAsStream("/webui-configuration.xml")) {
      Field field = WebuiApplication.class.getDeclaredField("configManager_");
      field.setAccessible(true); // NOSONAR what onInit sets, without the container it needs
      field.set(application, new ConfigurationManager(configuration));
    }

    CacheService cacheService = mock(CacheService.class);
    when(cacheService.getCacheInstance(anyString())).thenAnswer(i -> new ConcurrentFIFOExoCache<>(100));
    TemplateService templateService = new TemplateService(new TemplateStatisticService(), cacheService, null);
    container = mock(ExoContainer.class);
    when(container.getComponentInstanceOfType(TemplateService.class)).thenReturn(templateService);
    LayoutService layoutService = mock(LayoutService.class);
    when(layoutService.getId(any())).thenReturn("application/portlet");
    when(container.getComponentInstanceOfType(LayoutService.class)).thenReturn(layoutService);
    when(container.getComponentInstanceOfType(ModuleRegistry.class)).thenReturn(mock(ModuleRegistry.class));
    previousContainer = ExoContainerContext.getCurrentContainerIfPresent();
    ExoContainerContext.setCurrentContainer(container);

    RequireJS requireJS = mock(RequireJS.class, RETURNS_SELF);
    when(requireJS.addScripts(anyString())).thenAnswer(i -> {
      scripts.add(i.getArgument(0));
      return requireJS;
    });
    JavascriptManager javascriptManager = mock(JavascriptManager.class);
    when(javascriptManager.require(anyString())).thenReturn(requireJS);
    when(javascriptManager.require(anyString(), anyString())).thenReturn(requireJS);

    output = new StringWriter();
    context = mock(PortalRequestContext.class);
    when(context.getApplication()).thenReturn(application);
    when(context.getResourceResolver(anyString())).thenCallRealMethod();
    when(context.getWriter()).thenReturn(output);
    when(context.getLocale()).thenReturn(Locale.ENGLISH);
    when(context.getOrientation()).thenReturn(Orientation.LT);
    when(context.getJavascriptManager()).thenReturn(javascriptManager);
    when(context.getApplicationResourceBundle()).thenReturn(new ListResourceBundle() {
      @Override
      protected Object[][] getContents() {
        return new Object[0][0];
      }
    });
    RequestContext.setCurrentInstance(context);
  }

  @After
  public void tearDown() {
    RequestContext.setCurrentInstance(null);
    ExoContainerContext.setCurrentContainer(previousContainer);
  }

  @Test
  public void testContainerAttributesAreReadBackAsStored() throws Exception {
    for (String template : TEMPLATES.keySet()) {
      Values tokens = new Values(CLASS_TOKEN,
                                 NAME_TOKEN,
                                 TITLE_TOKEN,
                                 ID_TOKEN,
                                 WIDTH_TOKEN,
                                 HEIGHT_TOKEN,
                                 CHILD_ID_TOKEN,
                                 CHILD_WIDTH_TOKEN);
      List<String> written = render(template, tokens);
      for (String token : TEMPLATES.get(template)) {
        assertTrue(template + " writes " + token + " " + written, written.stream().anyMatch(item -> item.contains(token)));
      }

      for (int i = 0; i < NAMES.size(); i++) {
        Values values = new Values(NAMES.get(i),
                                   NAMES.get((i + 1) % NAMES.size()),
                                   NAMES.get(i).replace('.', '-'),
                                   KEPT_IDS.get(i % KEPT_IDS.size()),
                                   KEPT_SIZES.get(i % KEPT_SIZES.size()),
                                   KEPT_SIZES.get((i + 1) % KEPT_SIZES.size()),
                                   KEPT_IDS.get((i + 1) % KEPT_IDS.size()),
                                   KEPT_SIZES.get((i + 2) % KEPT_SIZES.size()));
        List<String> expected = written.stream()
                                       .map(item -> item.replace(CLASS_TOKEN, values.cssClass())
                                                        .replace(NAME_TOKEN, values.name())
                                                        .replace(TITLE_TOKEN, values.title())
                                                        .replace(ID_TOKEN, values.id())
                                                        .replace(WIDTH_TOKEN, values.width())
                                                        .replace(HEIGHT_TOKEN, values.height())
                                                        .replace(CHILD_ID_TOKEN, values.childId())
                                                        .replace(CHILD_WIDTH_TOKEN, values.childWidth()))
                                       .toList();

        assertEquals(template + " " + values, expected, render(template, values));
      }
    }
  }

  @Test
  public void testSpacesAreKept() {
    Container model = model("id");
    model.setCssClass("first second  third");
    model.setName("fourth fifth");

    UIContainer uiContainer = component(model);

    assertEquals("first second  third", uiContainer.getCssClass());
    assertEquals("fourth fifth", uiContainer.getName());
  }

  @Test
  public void testSeveralStyleNamesStaySeveral() throws Exception {
    Values values = new Values("first second  third", "fourth fifth", null, "id", null, null, "child", null);

    render("UIAddOnContainer", values);
    Element element = Jsoup.parseBodyFragment(output.toString()).selectFirst("#id");

    assertEquals(List.of("UIContainer", "first", "second", "third", "fourth", "fifth"),
                 List.of(element.className().split("\\s+")));
  }

  @Test
  public void testTabTitlesAreNotCompiled() throws Exception {
    String title = "{{ name }}";
    render("UITabContainer", new Values("class", null, title, "id", null, null, "child", null));
    Document page = Jsoup.parseBodyFragment(output.toString());

    for (String selector : List.of("div.header", "a.tabsTitle")) {
      List<Element> elements = page.select(selector);
      assertEquals(selector, 1, elements.size());
      assertTrue(selector, elements.get(0).hasAttr("v-pre"));
      assertEquals(selector, title, elements.get(0).text());
    }
  }

  @Test
  public void testTabContentsAreNotCompiled() throws Exception {
    render("UITabContainer", new Values(null, null, null, "id", null, null, "child", null));
    Document page = Jsoup.parseBodyFragment(output.toString());

    assertEquals(page.outerHtml(), 1, page.select("v-tab-item > div[v-pre] > .UIContainer").size());
  }

  @Test
  public void testScriptOfTheSwitchingContainerReceivesTheIdAndWidth() throws Exception {
    for (String width : List.of("250px", "calc(100% - 2rem)", "R&D", "it's", "a<b", "a\\b", "two\nlines")) {
      scripts.clear();
      String id = KEPT_IDS.get(1);
      render("UISwitchingContainer", new Values(null, null, null, id, width, null, "child", null));

      assertEquals(scripts.toString(), 1, scripts.size());
      String script = scripts.get(0);
      assertFalse(script, script.contains("<"));
      assertTrue(script, script.startsWith("toggleContainer.addContainer(") && script.endsWith(");"));
      JSONTokener arguments = new JSONTokener(script.substring(script.indexOf('(') + 1, script.length() - 2));
      assertEquals(script, id, arguments.nextValue());
      assertEquals(script, ',', arguments.nextClean());
      assertEquals(script, width, arguments.nextValue());
      assertFalse(script, arguments.more());
    }
  }

  @Test
  public void testOtherSizesAreIgnored() throws Exception {
    for (String template : TEMPLATES.keySet()) {
      List<String> withoutSize = render(template, sizes(null));

      for (String size : IGNORED_SIZES) {
        scripts.clear();
        assertEquals(template + " " + size, withoutSize, render(template, sizes(size)));
        assertEquals(template + " " + size, List.of(), scripts);
      }
    }
  }

  @Test
  public void testOtherIdsAreReplacedByTheStorageId() {
    for (String id : REPLACED_IDS) {
      Container model = model(id);
      UIContainer uiContainer = component(model);

      assertEquals(id, model.getStorageId(), uiContainer.getId());
    }
    for (String id : KEPT_IDS) {
      assertEquals(id, component(model(id)).getId());
    }
  }

  @Test
  public void testIdWithoutStorageIdIsNumbered() {
    Container model = model("two words");
    model.setStorageId(null);

    assertTrue(component(model).getId(), component(model).getId().matches("-?\\d+"));
  }

  @Test
  public void testMissingAndBlankValuesAreKept() {
    Container model = model(null);
    UIContainer uiContainer = component(model);

    assertTrue(uiContainer.getId(), uiContainer.getId().matches("-?\\d+"));
    assertNull(uiContainer.getCssClass());
    assertNull(uiContainer.getName());
    assertNull(uiContainer.getWidth());
    assertNull(uiContainer.getHeight());

    for (String blank : List.of("", "  ")) {
      model = model(blank);
      model.setCssClass(blank);
      model.setName(blank);
      model.setWidth(blank);
      model.setHeight(blank);
      uiContainer = component(model);

      assertEquals(blank, uiContainer.getId());
      assertEquals(blank, uiContainer.getCssClass());
      assertEquals(blank, uiContainer.getName());
      assertEquals(blank, uiContainer.getWidth());
      assertEquals(blank, uiContainer.getHeight());
    }
  }

  @Test
  public void testStoredModelIsNotChanged() {
    Container model = model("two words");
    model.setCssClass("a<b");
    model.setName("R&D");
    model.setWidth("50\" wide");
    model.setHeight("javascript:");

    component(model);

    assertEquals("two words", model.getId());
    assertEquals("a<b", model.getCssClass());
    assertEquals("R&D", model.getName());
    assertEquals("50\" wide", model.getWidth());
    assertEquals("javascript:", model.getHeight());
  }

  @Test
  public void testWindowAttributesAreReadBackAsStored() throws Exception {
    for (int i = 0; i < KEPT_SIZES.size(); i++) {
      String width = KEPT_SIZES.get(i);
      String height = KEPT_SIZES.get((i + 1) % KEPT_SIZES.size());
      String id = KEPT_IDS.get(i % KEPT_IDS.size());

      Element window = window(id, null, width, height);

      assertEquals(id, window.id());
      Element fragment = window.selectFirst(".PORTLET-FRAGMENT");
      assertEquals("width: " + width + ";height: " + height + ";", fragment.attr("style"));
      assertEquals(List.of("class", "style"), keys(fragment));
    }
  }

  @Test
  public void testWindowOtherSizesAreIgnored() throws Exception {
    for (String size : IGNORED_SIZES) {
      Element fragment = window("window", null, size, "10px").selectFirst(".PORTLET-FRAGMENT");
      assertEquals(size, "height: 10px;", fragment.attr("style"));
      assertEquals(size, List.of("class", "style"), keys(fragment));

      fragment = window("window", null, "10px", size).selectFirst(".PORTLET-FRAGMENT");
      assertEquals(size, "width: 10px;", fragment.attr("style"));
      assertEquals(size, List.of("class", "style"), keys(fragment));
    }
  }

  @Test
  public void testWindowOtherIdsAreReplaced() throws Exception {
    for (String id : REPLACED_IDS) {
      assertEquals(id, "12", window(id, "12", null, null).id());

      String numbered = window(id, null, null, null).id();
      assertTrue(id + " " + numbered, numbered.matches("-?\\d+"));
    }
  }

  @Test
  public void testSiteNameIsReadBackAsStored() throws Exception {
    for (String name : List.of("intranet", "R&D", "it's", "50\" wide", "a<b", "élève 中文", "two sites")) {
      when(context.getPortalOwner()).thenReturn(name);
      UISiteBody uiSiteBody = spy(new UISiteBody());
      doReturn(mock(UIComponent.class)).when(uiSiteBody).getUIComponent();
      doNothing().when(uiSiteBody).renderChildren();

      Element siteBody = Jsoup.parseBodyFragment(renderText("page/UISiteBody.gtmpl", uiSiteBody)).selectFirst("#UISiteBody");

      assertEquals("UISiteBody " + name.toUpperCase() + "Site", siteBody.attr("class"));
      assertEquals(List.of("class", "id", "tabindex"), keys(siteBody));
    }
  }

  /** The elements a container template writes for the given stored values */
  private List<String> render(String template, Values values) throws Exception {
    output.getBuffer().setLength(0);
    Container child = model(values.childId());
    child.setTemplate(CONTAINERS + "UIContainer.gtmpl");
    child.setTitle(values.title());
    child.setWidth(values.childWidth());
    Container model = model(values.id(), child);
    model.setTemplate(CONTAINERS + template + ".gtmpl");
    model.setCssClass(values.cssClass());
    model.setName(values.name());
    model.setTitle(values.title());
    model.setWidth(values.width());
    model.setHeight(values.height());

    UIContainer uiContainer;
    if ("UITabContainer".equals(template)) {
      uiContainer = new UITabContainer();
      uiContainer.setComponentConfig(UITabContainer.class, null);
    } else {
      uiContainer = new UIContainer();
    }
    PortalDataMapper.toUIContainer(uiContainer, model);
    uiContainer.processRender(context);
    return elements(output.toString());
  }

  /** Each element, each of its attributes and its text, one entry each */
  private static List<String> elements(String page) {
    List<String> elements = new ArrayList<>();
    for (Element element : Jsoup.parseBodyFragment(page).body().getAllElements()) {
      elements.add("<" + element.tagName());
      element.attributes().forEach(attribute -> elements.add(attribute.getKey() + "=" + attribute.getValue()));
      elements.add("text " + ("script".equals(element.tagName()) ? element.data() : element.wholeOwnText()).strip());
    }
    return elements;
  }

  /** A window as its template writes it */
  private Element window(String id, String storageId, String width, String height) throws Exception {
    Application model = new Application();
    model.setId(id);
    model.setStorageId(storageId);
    model.setWidth(width);
    model.setHeight(height);
    UIPortlet uiPortlet = spy(new UIPortlet());
    doReturn(null).when(uiPortlet).getProducedOfferedPortlet();
    doReturn(WindowState.NORMAL).when(uiPortlet).getCurrentWindowState();
    doReturn("application").when(uiPortlet).getSkinId();
    doReturn(null).when(uiPortlet).getApplicationComponent(BrandingService.class);
    // as its callers do before the mapping
    uiPortlet.setStorageId(storageId);
    PortalDataMapper.toUIPortlet(uiPortlet, model);

    return Jsoup.parseBodyFragment(renderText("application/UIPortlet.gtmpl", uiPortlet)).body().child(0);
  }

  private String renderText(String template, UIComponent uiComponent) throws Exception {
    WebuiBindingContext bindingContext = mock(WebuiBindingContext.class);
    when(bindingContext.getRequestContext()).thenReturn(context);
    Map<String, Object> binding = new HashMap<>();
    binding.put("_ctx", bindingContext);
    binding.put("uicomponent", uiComponent);
    binding.put("portletContent", "content");
    StringWriter writer = new StringWriter();
    new GroovyTemplate(Files.readString(file(GROOVY + template), StandardCharsets.UTF_8)).render(writer, binding);
    return writer.toString();
  }

  private static List<String> keys(Element element) {
    return element.attributes().asList().stream().map(attribute -> attribute.getKey()).toList();
  }

  private static Values sizes(String size) {
    return new Values("class", "name", "title", "id", size, size, "child", size);
  }

  private static UIContainer component(Container model) {
    try {
      UIContainer uiContainer = new UIContainer();
      PortalDataMapper.toUIContainer(uiContainer, model);
      return uiContainer;
    } catch (Exception e) {
      throw new IllegalStateException(e);
    }
  }

  private static Container model(String id, Container... children) {
    Container model = new Container();
    model.setStorageId(String.valueOf(1000 + children.length));
    model.setId(id);
    model.setAccessPermissions(new String[0]);
    model.setChildren(new ArrayList<ModelObject>(List.of(children)));
    return model;
  }

  private static Path file(String path) {
    return WEBAPP.resolve(path.substring(1));
  }

  private record Values(String cssClass,
                        String name,
                        String title,
                        String id,
                        String width,
                        String height,
                        String childId,
                        String childWidth) {
  }

}
