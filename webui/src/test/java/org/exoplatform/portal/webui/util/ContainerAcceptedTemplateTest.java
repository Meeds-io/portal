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
package org.exoplatform.portal.webui.util;

import static org.junit.Assert.assertEquals;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.io.ByteArrayInputStream;
import java.io.File;
import java.io.InputStream;
import java.io.StringWriter;
import java.lang.reflect.Field;
import java.net.MalformedURLException;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.slf4j.LoggerFactory;

import org.exoplatform.commons.utils.PropertyManager;
import org.exoplatform.container.ExoContainer;
import org.exoplatform.container.ExoContainerContext;
import org.exoplatform.groovyscript.text.TemplateService;
import org.exoplatform.groovyscript.text.TemplateStatisticService;
import org.exoplatform.portal.application.PortalApplication;
import org.exoplatform.portal.application.PortalRequestContext;
import org.exoplatform.portal.config.model.Container;
import org.exoplatform.portal.config.model.ModelObject;
import org.exoplatform.portal.config.model.Page;
import org.exoplatform.portal.webui.container.UIContainer;
import org.exoplatform.portal.webui.container.UISimpleColumnContainer;
import org.exoplatform.portal.webui.page.UIPage;
import org.exoplatform.services.cache.CacheService;
import org.exoplatform.services.cache.concurrent.ConcurrentFIFOExoCache;
import org.exoplatform.services.resources.Orientation;
import org.exoplatform.web.application.RequestContext;
import org.exoplatform.webui.application.ConfigurationManager;
import org.exoplatform.webui.application.WebuiApplication;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import jakarta.servlet.ServletConfig;
import jakarta.servlet.ServletContext;

/**
 * Which template a page container is displayed with. The page mapping, the
 * component, its lifecycle, the template service and the resolver of the portal
 * application are the real ones.
 */
public class ContainerAcceptedTemplateTest {

  private static final String       DEFAULT_TEMPLATE  = "system:/groovy/portal/webui/container/UIContainer.gtmpl";

  private static final List<String> NAMES             = List.of("FlexContainer",
                                                                "GridContainer",
                                                                "CellContainer",
                                                                "Sidebar",
                                                                "SidebarCell",
                                                                "Banner",
                                                                "BannerCell",
                                                                "SiteMiddleBody",
                                                                "SiteMiddleCenterBody",
                                                                "PageBody",
                                                                "empty",
                                                                "nop");

  private static final List<String> SHIPPED_ADDRESSES =
                                                      List.of(DEFAULT_TEMPLATE,
                                                              "system:/groovy/portal/webui/container/UIPageLayout.gtmpl",
                                                              "system:/groovy/portal/webui/container/UISiteLayout.gtmpl",
                                                              "system:/groovy/portal/webui/container/UIAddOnContainer.gtmpl",
                                                              "system:/groovy/portal/webui/container/UIAddOnColumnContainer.gtmpl",
                                                              "system:/groovy/portal/webui/container/UISimpleColumnContainer.gtmpl",
                                                              "system:/groovy/portal/webui/container/UITopBarContainer.gtmpl",
                                                              "system:/groovy/portal/webui/container/UIResponsiveColumnGroupContainer.gtmpl",
                                                              "system:/groovy/portal/webui/workspace/UIParentSiteContainer.gtmpl",
                                                              "groovy/social/webui/UITopbarApplicationsContainer.gtmpl");

  private static final List<String> OTHER_ADDRESSES   = List.of("war:/groovy/custom/MyContainer.gtmpl",
                                                                "app:/groovy/custom/my-container.gtmpl",
                                                                "/groovy/custom/MyContainer.gtmpl",
                                                                "system:groovy/custom/My_Container 2.gtmpl",
                                                                "war:/groovy/custom/Entête.v2.gtmpl",
                                                                "war:/groovy/custom/Header (new) + menu@2,'a'.gtmpl");

  private static final String       JAR_ADDRESS       = "jar:/groovy/custom/MyContainer.gtmpl";

  private static final List<String> NOT_ACCEPTED      = List.of("resources:/groovy/custom/MyContainer.gtmpl",
                                                                "unknown:/groovy/custom/MyContainer.gtmpl",
                                                                "SYSTEM:/groovy/custom/MyContainer.gtmpl",
                                                                "system:/groovy/custom/MyContainer.GTMPL",
                                                                " system:/groovy/custom/MyContainer.gtmpl",
                                                                "system:/groovy/custom/MyContainer.gtmpl ",
                                                                " groovy/custom/MyContainer.gtmpl",
                                                                "system: /groovy/custom/MyContainer.gtmpl",
                                                                "system:",
                                                                ".gtmpl",
                                                                "system:/groovy/custom/MyContainer",
                                                                "system:/groovy/custom/MyContainer.txt",
                                                                "system:/groovy/custom/MyContainergtmpl",
                                                                "system:/groovy/custom/My..Container.gtmpl",
                                                                "system:/groovy/custom/My%Container.gtmpl",
                                                                "system:/groovy/custom/My?Container.gtmpl",
                                                                "system:/groovy/custom/My#Container.gtmpl",
                                                                "system:/groovy/custom/My;Container.gtmpl",
                                                                "system:/groovy/custom/My\\Container.gtmpl",
                                                                "system:/groovy/custom/My:Container.gtmpl",
                                                                "system:/groovy/custom/My\nContainer.gtmpl",
                                                                "system:/groovy/custom/My\u2028Container.gtmpl",
                                                                "system:/groovy/custom/My\u2029Container.gtmpl",
                                                                "system:/groovy/custom/My\u200BContainer.gtmpl",
                                                                "Flex Container",
                                                                "Flex-Container");

  private ExoContainer              previousContainer;

  /** Held here: the kernel only keeps a weak reference to the current one */
  private ExoContainer              container;

  private PortalRequestContext      context;

  private StringWriter              output;

  private ServletContext            servletContext;

  /** The files of the web application, by path */
  private final Map<String, String> files             = new HashMap<>();

  @Before
  public void setUp() throws Exception {
    addFile(DEFAULT_TEMPLATE, "[<% uicomponent.renderChildren(); %>]");
    addFile("/groovy/shipped.gtmpl", "shipped");
    addFile("/groovy/other.gtmpl", "other");
    URL found = new File("found").toURI().toURL();
    servletContext = mock(ServletContext.class);
    when(servletContext.getContextPath()).thenReturn("/portal");
    when(servletContext.getResource(anyString())).thenAnswer(i -> files.containsKey(i.<String> getArgument(0)) ? found : null);
    when(servletContext.getResourceAsStream(anyString())).thenAnswer(i -> {
      String content = files.get(i.<String> getArgument(0));
      return content == null ? null : text(content);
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
    when(cacheService.getCacheInstance(anyString())).thenAnswer(i -> new ConcurrentFIFOExoCache<>(10));
    TemplateService templateService = new TemplateService(new TemplateStatisticService(), cacheService, null);
    container = mock(ExoContainer.class);
    when(container.getComponentInstanceOfType(TemplateService.class)).thenReturn(templateService);
    previousContainer = ExoContainerContext.getCurrentContainerIfPresent();
    ExoContainerContext.setCurrentContainer(container);

    output = new StringWriter();
    context = mock(PortalRequestContext.class);
    when(context.getApplication()).thenReturn(application);
    when(context.getResourceResolver(anyString())).thenCallRealMethod();
    when(context.getWriter()).thenReturn(output);
    when(context.getLocale()).thenReturn(Locale.ENGLISH);
    when(context.getOrientation()).thenReturn(Orientation.LT);
    RequestContext.setCurrentInstance(context);
  }

  @After
  public void tearDown() {
    RequestContext.setCurrentInstance(null);
    ExoContainerContext.setCurrentContainer(previousContainer);
  }

  @Test
  public void testAcceptedTemplatesAreKept() {
    SHIPPED_ADDRESSES.forEach(this::assertKept);
    OTHER_ADDRESSES.forEach(this::assertKept);
    assertKept(JAR_ADDRESS);
  }

  @Test
  public void testNamesAreReplaced() {
    NAMES.forEach(this::assertReplaced);
  }

  @Test
  public void testOtherTemplatesAreReplaced() {
    NOT_ACCEPTED.forEach(this::assertReplaced);
  }

  @Test
  public void testBlankTemplateIsKept() {
    assertKept(null);
    assertKept("");
    assertKept("  ");
  }

  @Test
  public void testBlankTemplateKeepsTheOneOfTheComponent() {
    UIContainer uiContainer = new UISimpleColumnContainer();
    uiContainer.setComponentConfig(UISimpleColumnContainer.class, null);
    PortalDataMapper.toUIContainer(uiContainer, model(""));

    assertEquals("system:/groovy/portal/webui/container/UISimpleColumnContainer.gtmpl", uiContainer.getTemplate());
  }

  @Test
  public void testBlankTemplateOfAComponentWithoutOneDisplaysTheChildren() throws Exception {
    for (String template : Arrays.asList("", null)) {
      output.getBuffer().setLength(0);
      Container model = model(DEFAULT_TEMPLATE, model(template, model("system:/groovy/shipped.gtmpl")));

      assertEquals("[[shipped]]", display(model));
    }
  }

  @Test
  public void testContainerIsMappedOutsideARequest() {
    RequestContext.setCurrentInstance(null);

    assertEquals(JAR_ADDRESS, component(model(JAR_ADDRESS)).getTemplate());
    assertEquals(DEFAULT_TEMPLATE, component(model("resources:/groovy/other.gtmpl")).getTemplate());
    assertEquals(DEFAULT_TEMPLATE, component(model("FlexContainer")).getTemplate());
  }

  @Test
  public void testAcceptedTemplateIsDisplayed() throws Exception {
    assertEquals("shipped", display(model("system:/groovy/shipped.gtmpl")));
  }

  @Test
  public void testReplacedTemplateDisplaysTheChildren() throws Exception {
    Container model = model("resources:/groovy/other.gtmpl", model("system:/groovy/shipped.gtmpl"));

    assertEquals("[shipped]", display(model));
  }

  @Test
  public void testTemplateWithoutResolverDisplaysTheChildren() throws Exception {
    Container model = model("jar:/groovy/other.gtmpl", model("system:/groovy/shipped.gtmpl"));

    assertEquals("[shipped]", display(model));
  }

  @Test
  public void testMissingTemplateDisplaysTheChildren() throws Exception {
    for (String prefix : List.of("system:", "war:", "app:", "")) {
      output.getBuffer().setLength(0);
      Container model = model(DEFAULT_TEMPLATE,
                              model(unknownAddress(prefix), model("system:/groovy/shipped.gtmpl")),
                              model("system:/groovy/shipped.gtmpl"));

      assertEquals(prefix, "[[shipped]shipped]", display(model));
    }
  }

  @Test
  public void testNameInAReplacedContainerDisplaysTheChildren() throws Exception {
    for (String template : List.of("resources:/groovy/other.gtmpl", unknownAddress("war:"))) {
      output.getBuffer().setLength(0);
      Container model = model(template,
                              model("FlexContainer", model("system:/groovy/shipped.gtmpl")),
                              model("system:/groovy/shipped.gtmpl"));

      assertEquals(template, "[[shipped]shipped]", display(model));
    }
  }

  @Test
  public void testTemplateThatAppearsIsDisplayed() throws Exception {
    String address = unknownAddress("war:");
    UIContainer uiContainer = component(model(address));
    uiContainer.processRender(context);
    assertEquals("[]", output.toString());

    addFile(address, "added");
    output.getBuffer().setLength(0);
    uiContainer.processRender(context);

    assertEquals("added", output.toString());
  }

  @Test
  public void testFoundAddressIsNotLookedUpAgain() throws Exception {
    String address = unknownAddress("war:");
    addFile(address, "added");
    UIContainer uiContainer = component(model(address));

    assertEquals(address, uiContainer.getTemplate());
    removeFile(address);
    assertEquals(address, uiContainer.getTemplate());

    verify(servletContext, times(1)).getResource(path(address));
  }

  @Test
  public void testAddressIsLookedUpAgainInDevelopmentMode() {
    String address = unknownAddress("war:");
    addFile(address, "added");
    UIContainer uiContainer = component(model(address));
    String developing = System.getProperty(PropertyManager.DEVELOPING);
    try {
      System.setProperty(PropertyManager.DEVELOPING, "true");
      PropertyManager.refresh();

      assertEquals(address, uiContainer.getTemplate());
      removeFile(address);
      assertEquals(DEFAULT_TEMPLATE, uiContainer.getTemplate());
    } finally {
      if (developing == null) {
        System.clearProperty(PropertyManager.DEVELOPING);
      } else {
        System.setProperty(PropertyManager.DEVELOPING, developing);
      }
      PropertyManager.refresh();
    }
    assertEquals(DEFAULT_TEMPLATE, uiContainer.getTemplate());
  }

  @Test
  public void testLookupFailureReplacesTheTemplate() throws Exception {
    String address = unknownAddress("war:");
    doThrow(new MalformedURLException()).when(servletContext).getResource(path(address));

    assertEquals("[shipped]", display(model(address, model("system:/groovy/shipped.gtmpl"))));
  }

  @Test
  public void testContainerThatIsNotMappedIsReplaced() {
    UIContainer uiContainer = new UIContainer();
    uiContainer.setTemplate(unknownAddress("war:"));

    assertEquals(DEFAULT_TEMPLATE, uiContainer.getTemplate());
  }

  @Test
  public void testReplacedTemplateIsLoggedOncePerContainer() {
    Container first = model("resources:/groovy/other.gtmpl");
    Container second = model("resources:/groovy/other.gtmpl");
    Container accepted = model("system:/groovy/shipped.gtmpl");
    Container name = model("FlexContainer");

    List<String> logs = logs(() -> {
      PortalDataMapper.getAcceptedTemplate(first);
      PortalDataMapper.getAcceptedTemplate(first);
      PortalDataMapper.getAcceptedTemplate(second);
      PortalDataMapper.getAcceptedTemplate(accepted);
      PortalDataMapper.getAcceptedTemplate(name);
    });

    assertEquals(List.of(warning("with storage id '" + first.getStorageId() + "'"),
                         warning("with storage id '" + second.getStorageId() + "'")),
                 logs);
  }

  @Test
  public void testMissingTemplateIsLoggedOncePerContainer() {
    Container model = model(unknownAddress("war:"));
    UIContainer uiContainer = component(model);

    List<String> logs = logs(() -> {
      uiContainer.getTemplate();
      uiContainer.getTemplate();
    });

    assertEquals(List.of(warning("with storage id '" + model.getStorageId() + "'")), logs);
  }

  @Test
  public void testContainerWithoutStorageIdIsLoggedWithItsIdOrName() {
    String id = UUID.randomUUID().toString();
    Container first = model("resources:/groovy/other.gtmpl");
    first.setStorageId(null);
    first.setId("first" + id);
    Container second = model("resources:/groovy/other.gtmpl");
    second.setStorageId(null);
    second.setId("second" + id);
    Container named = model("resources:/groovy/other.gtmpl");
    named.setStorageId(null);
    named.setId(null);
    named.setName("named" + id);

    List<String> logs = logs(() -> {
      component(first);
      component(second);
      component(named);
      component(first);
    });

    assertEquals(List.of(warning("with id 'first" + id + "'"),
                         warning("with id 'second" + id + "'"),
                         warning("named 'named" + id + "'")),
                 logs);
  }

  private void assertKept(String template) {
    assertEquals(template, PortalDataMapper.getAcceptedTemplate(model(template)));
  }

  private void assertReplaced(String template) {
    assertEquals(template, DEFAULT_TEMPLATE, PortalDataMapper.getAcceptedTemplate(model(template)));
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

  private static List<String> logs(Runnable action) {
    Logger logger = (Logger) LoggerFactory.getLogger("portal:PortalDataMapper");
    ListAppender<ILoggingEvent> appender = new ListAppender<>();
    appender.start();
    logger.addAppender(appender);
    try {
      action.run();
      return appender.list.stream()
                          .filter(event -> event.getLevel().isGreaterOrEqual(Level.WARN))
                          .map(event -> event.getLevel() + " " + event.getFormattedMessage())
                          .toList();
    } finally {
      logger.detachAppender(appender);
    }
  }

  private static String warning(String logReference) {
    return "WARN Container " + logReference + " is displayed with the default container template";
  }

  private static String unknownAddress(String prefix) {
    return prefix + "/groovy/custom/" + UUID.randomUUID() + ".gtmpl";
  }

  private static String path(String address) {
    return address.substring(address.indexOf(':') + 1);
  }

  private void addFile(String address, String content) {
    files.put(path(address), content);
  }

  private void removeFile(String address) {
    files.remove(path(address));
  }

  private String display(Container model) throws Exception {
    Page page = new Page("portal", "test", "home");
    page.setChildren(new ArrayList<>(List.of(model)));

    UIPage uiPage = new UIPage();
    PortalDataMapper.toUIPage(uiPage, page);
    UIContainer uiContainer = uiPage.getChild(0);
    uiContainer.processRender(context);
    return output.toString();
  }

  private static Container model(String template, Container... children) {
    Container model = new Container();
    String storageId = UUID.randomUUID().toString();
    model.setStorageId(storageId);
    model.setId("container" + storageId);
    model.setTemplate(template);
    model.setAccessPermissions(new String[0]);
    model.setChildren(new ArrayList<ModelObject>(List.of(children)));
    return model;
  }

  private static InputStream text(String text) {
    return new ByteArrayInputStream(text.getBytes(StandardCharsets.UTF_8));
  }

}
