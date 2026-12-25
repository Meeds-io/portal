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
package org.exoplatform.portal.webui.util;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Pattern;

import org.apache.commons.lang3.StringUtils;
import org.gatein.common.net.media.MediaType;
import org.gatein.pc.api.Portlet;
import org.gatein.pc.api.info.ModeInfo;
import org.gatein.pc.api.info.PortletInfo;
import org.gatein.pc.portlet.impl.info.ContainerPortletInfo;

import org.exoplatform.commons.utils.HTMLEntityEncoder;
import org.exoplatform.commons.utils.PropertyManager;
import org.exoplatform.portal.config.UserPortalConfigService;
import org.exoplatform.portal.config.model.Application;
import org.exoplatform.portal.config.model.Container;
import org.exoplatform.portal.config.model.ModelObject;
import org.exoplatform.portal.config.model.Page;
import org.exoplatform.portal.config.model.PageBody;
import org.exoplatform.portal.config.model.PortalConfig;
import org.exoplatform.portal.config.model.SiteBody;
import org.exoplatform.portal.mop.SiteKey;
import org.exoplatform.portal.webui.application.PortletState;
import org.exoplatform.portal.webui.application.UIPortlet;
import org.exoplatform.portal.webui.container.UIComponentFactory;
import org.exoplatform.portal.webui.container.UIContainer;
import org.exoplatform.portal.webui.page.UIPage;
import org.exoplatform.portal.webui.page.UIPageBody;
import org.exoplatform.portal.webui.page.UISiteBody;
import org.exoplatform.portal.webui.portal.UIPortal;
import org.exoplatform.resolver.ResourceResolver;
import org.exoplatform.services.log.ExoLogger;
import org.exoplatform.services.log.Log;
import org.exoplatform.web.application.RequestContext;
import org.exoplatform.webui.application.WebuiRequestContext;
import org.exoplatform.webui.core.UIComponent;

import lombok.SneakyThrows;

public class PortalDataMapper {

  public static final String SITE_LAYOUT_TEMPLATE = "system:/groovy/portal/webui/container/UISiteLayout.gtmpl";

  /** What a page container is displayed with when it has no template to display */
  public static final String DEFAULT_CONTAINER_TEMPLATE = "system:/groovy/portal/webui/container/UIContainer.gtmpl";

  protected static final Log log                  = ExoLogger.getLogger("portal:PortalDataMapper");

  /**
   * The template addresses a page container keeps: a {@code .gtmpl} path with
   * the {@code system:}, {@code war:}, {@code app:}, {@code jar:} or no prefix.
   * The path isn't empty and doesn't start with a space, holds no character of
   * the Unicode category C (control, format, unpaired surrogate, private-use or
   * unassigned), no line nor paragraph separator, none of {@code \ : % ; ? #}
   * and no {@code ..}
   */
  private static final Pattern ACCEPTED_ADDRESS =
      Pattern.compile("(?!.*\\.\\.)(?:(?:system|war|app|jar):)?(?!\\s)[^\\p{C}\\p{Zl}\\p{Zp}\\\\:%;?#]+\\.gtmpl");

  /** The ids kept as they are */
  private static final Pattern ACCEPTED_ID = Pattern.compile("[\\p{L}\\p{Nd}_.:-]+");

  /** The addresses found: they aren't looked up again */
  private static final Set<String> FOUND_ADDRESSES = ConcurrentHashMap.newKeySet();

  /** The containers already logged */
  private static final Set<String> REPORTED_CONTAINERS = ConcurrentHashMap.newKeySet();

  public static void toUIPortlet(UIPortlet uiPortlet, Application model) {
    PortletState portletState = new PortletState(model.getState());
    uiPortlet.setWidth(getDisplayedSize(model.getWidth()));
    uiPortlet.setHeight(getDisplayedSize(model.getHeight()));
    uiPortlet.setState(portletState);
    uiPortlet.setTitle(model.getTitle());
    uiPortlet.setIcon(model.getIcon());
    uiPortlet.setDescription(model.getDescription());
    uiPortlet.setShowInfoBar(model.getShowInfoBar());
    uiPortlet.setShowWindowState(model.getShowApplicationState());
    uiPortlet.setShowPortletMode(model.getShowApplicationMode());
    uiPortlet.setProperties(model.getProperties());
    uiPortlet.setTheme(model.getTheme());
    uiPortlet.setId(getDisplayedId(model.getId(), model.getStorageId()));
    if (model.getAccessPermissions() != null) {
      uiPortlet.setAccessPermissions(model.getAccessPermissions());
    }

    Portlet portlet = uiPortlet.getProducedOfferedPortlet();
    if (portlet == null || portlet.getInfo() == null)
      return;

    PortletInfo portletInfo = portlet.getInfo();

    /*
     * Define which portlet modes the portlet supports and hence should be shown
     * in the portlet info bar
     */
    Set<ModeInfo> modes = portletInfo.getCapabilities().getModes(MediaType.create("text/html"));
    uiPortlet.setSupportModes(modes.stream()
                                   .map(modeInfo -> modeInfo.getModeName().toLowerCase())
                                   .filter(mode -> modes.size() == 1 || !"view".equals(mode))
                                   .toList());
    if (portletInfo instanceof ContainerPortletInfo containerPortletInfo) {
      uiPortlet.setCssClass(containerPortletInfo.getInitParameter("layout-css-class"));
    }
  }

  /**
   * Maps a container for its templates: cssClass and name arrive already written
   * for an attribute, title, icon and description as stored. An id holding other
   * than letters, digits, - _ . : is replaced by the storage id, which a window
   * declared in a configuration lacks. UIAddOnContainer finds its applications by
   * that name.
   */
  public static void toUIContainer(UIContainer uiContainer, Container model) {
    uiContainer.setStorageId(model.getStorageId());
    uiContainer.setId(getDisplayedId(model.getId(), model.getStorageId()));
    uiContainer.setWidth(getDisplayedSize(model.getWidth()));
    uiContainer.setHeight(getDisplayedSize(model.getHeight()));
    uiContainer.setProfiles(model.getProfiles());
    uiContainer.setCssClass(toAttributeValue(model.getCssClass()));
    uiContainer.setTitle(model.getTitle());
    uiContainer.setIcon(model.getIcon());
    uiContainer.setDescription(model.getDescription());
    uiContainer.setFactoryId(model.getFactoryId());
    uiContainer.setName(toAttributeValue(model.getName()));
    uiContainer.setLogReference(getLogReference(model));
    uiContainer.setTemplate(getAcceptedTemplate(model));
    if (model.getAccessPermissions() != null) {
      uiContainer.setAccessPermissions(model.getAccessPermissions());
    }
    List<ModelObject> children = model.getChildren();
    if (children == null)
      return;
    for (Object child : children) {
      buildUIContainer(uiContainer, child);
    }
  }

  public static void toUIPage(UIPage uiPage, Page model) {
    uiPage.setSiteKey(new SiteKey(model.getOwnerType(), model.getOwnerId()));
    uiPage.setIcon(model.getIcon());
    uiPage.setAccessPermissions(model.getAccessPermissions());
    uiPage.setEditPermission(model.getEditPermission());
    uiPage.setFactoryId(model.getFactoryId());
    uiPage.setPageId(model.getPageId());
    uiPage.setTitle(model.getTitle());
    uiPage.setProfiles(model.getProfiles());
    uiPage.setShowMaxWindow(model.isShowMaxWindow());
    uiPage.setHideSharedLayout(model.isHideSharedLayout());
    uiPage.setShowSharedLayout(model.isShowSharedLayout());

    toUIContainer(uiPage, model);
    List<UIPortlet> portlets = new ArrayList<>();
    uiPage.findComponentOfType(portlets, UIPortlet.class);
  }

  public static void toUIPortal(UIPortal uiPortal, PortalConfig model) {
    buildUIPortal(uiPortal, model, false);
  }

  public static void toUIPortalWithMetaLayout(UIPortal uiPortal, PortalConfig model) {
    buildUIPortal(uiPortal, model, true);
  }

  /**
   * @param template the template a page container keeps
   * @param logReference what the logs name the container with
   * @return the template the container is displayed with: the given one when
   *         the resolver of its prefix finds its file, or outside a web request,
   *         else {@link #DEFAULT_CONTAINER_TEMPLATE}
   */
  public static String getDisplayedTemplate(String template, String logReference) {
    if (!(RequestContext.getCurrentInstance() instanceof WebuiRequestContext context) || isFound(context, template)) {
      return template;
    }
    report(logReference);
    return DEFAULT_CONTAINER_TEMPLATE;
  }

  /**
   * @param container a stored container
   * @return the template the container keeps: its own one when it is blank or
   *         an accepted address, else {@link #DEFAULT_CONTAINER_TEMPLATE}, which
   *         a name made of letters gets without a log
   */
  static String getAcceptedTemplate(Container container) {
    String template = container.getTemplate();
    if (StringUtils.isBlank(template) || ACCEPTED_ADDRESS.matcher(template).matches()) {
      return template;
    }
    if (!StringUtils.isAlpha(template)) {
      report(getLogReference(container));
    }
    return DEFAULT_CONTAINER_TEMPLATE;
  }

  /**
   * @return the value as written in an HTML attribute, its spaces kept, or null
   */
  private static String toAttributeValue(String value) {
    return value == null ? null : HTMLEntityEncoder.getInstance().encodeHTML(value);
  }

  /**
   * @return the given id when it is blank or made of letters, digits and
   *         {@code - _ . :}, else the storage id
   */
  private static String getDisplayedId(String id, String storageId) {
    return StringUtils.isBlank(id) || ACCEPTED_ID.matcher(id).matches() ? id : storageId;
  }

  /**
   * @return the given width or height, or null when it holds a double quote or a
   *         text that is not part of a size, in any case
   */
  private static String getDisplayedSize(String size) {
    return StringUtils.contains(size, '"') || StringUtils.containsIgnoreCase(size, "javascript:") ? null : size;
  }

  /** The storage id of the container, or its id, or else its name */
  private static String getLogReference(Container container) {
    if (StringUtils.isNotBlank(container.getStorageId())) {
      return "with storage id '" + container.getStorageId() + "'";
    } else if (StringUtils.isNotBlank(container.getId())) {
      return "with id '" + container.getId() + "'";
    } else {
      return "named '" + container.getName() + "'";
    }
  }

  private static void report(String logReference) {
    if (REPORTED_CONTAINERS.add(logReference)) {
      log.warn("Container {} is displayed with the default container template", logReference);
    }
  }

  private static boolean isFound(WebuiRequestContext context, String template) {
    boolean developing = PropertyManager.isDevelopping();
    if (!developing && FOUND_ADDRESSES.contains(template)) {
      return true;
    }
    boolean found = false;
    try {
      ResourceResolver resolver = context.getResourceResolver(template);
      found = resolver != null && resolver.getResource(template) != null;
    } catch (Exception e) {
      log.debug("Error while looking up the template {}", template, e);
    }
    if (found && !developing) {
      FOUND_ADDRESSES.add(template);
    }
    return found;
  }

  private static void buildUIPortal(UIPortal uiPortal, PortalConfig model, boolean metaLayout) {
    uiPortal.setSiteKey(new SiteKey(model.getType(), model.getName()));
    uiPortal.setStorageId(model.getStorageId());
    uiPortal.setName(model.getName());
    uiPortal.setId("UIPortal");

    uiPortal.setLabel(model.getLabel());
    uiPortal.setDescription(model.getDescription());
    uiPortal.setLocale(model.getLocale());
    uiPortal.setSkin(model.getSkin());
    uiPortal.setAccessPermissions(model.getAccessPermissions());
    uiPortal.setEditPermission(model.getEditPermission());
    uiPortal.setProperties(model.getProperties());
    uiPortal.setUseDynamicLayout(model.isDefaultLayout());
    UserPortalConfigService userPortalConfigService = uiPortal.getApplicationComponent(UserPortalConfigService.class);
    PortalConfig metaSite = userPortalConfigService.getMetaPortalConfig();

    Container layout = metaLayout && model.isDisplayed() ? metaSite.getPortalLayout() : model.getPortalLayout();
    List<ModelObject> children = layout.getChildren();
    if (children != null) {
      if (StringUtils.equals(layout.getTemplate(), SITE_LAYOUT_TEMPLATE)) {
        buildUIContainer(uiPortal, layout);
      } else {
        for (ModelObject child : children) {
          buildUIContainer(uiPortal, child);
        }
      }
    }
  }

  @SneakyThrows
  private static void buildUIContainer(UIContainer uiContainer, Object model) {
    UIComponent uiComponent = null;
    WebuiRequestContext context = Util.getPortalRequestContext();

    if (model instanceof SiteBody) {
      uiComponent = uiContainer.createUIComponent(context, UISiteBody.class, null, null);
    } else if (model instanceof PageBody) {
      uiComponent = uiContainer.createUIComponent(context, UIPageBody.class, null, null);
    } else if (model instanceof Application application) {
      UIPortlet uiPortlet = uiContainer.createUIComponent(context, UIPortlet.class, null, null);
      uiPortlet.setStorageId(application.getStorageId());
      if (application.getStorageName() != null) {
        uiPortlet.setStorageName(application.getStorageName());
      } else {
        uiPortlet.setStorageName(application.getStorageId());
      }
      toUIPortlet(uiPortlet, application);
      uiComponent = uiPortlet;
    } else if (model instanceof Container container) {
      UIComponentFactory<? extends UIContainer> factory = UIComponentFactory.getInstance(UIContainer.class);
      UIContainer uiTempContainer = factory.createUIComponent(container.getFactoryId(), context);

      if (uiTempContainer == null) {
        log.warn("Can't find container factory for: {}. Default container is used", container.getFactoryId());
        uiTempContainer = uiContainer.createUIComponent(context, UIContainer.class, null, null);
      }

      toUIContainer(uiTempContainer, (Container) model);
      uiComponent = uiTempContainer;
    }
    uiContainer.addChild(uiComponent);
  }

}
