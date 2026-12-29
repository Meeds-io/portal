/*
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
package org.exoplatform.portal.config;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertSame;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.stream.Stream;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.Mock;
import org.mockito.junit.MockitoJUnitRunner;
import org.springframework.test.util.ReflectionTestUtils;

import org.exoplatform.commons.api.settings.SettingService;
import org.exoplatform.portal.config.model.PortalConfig;
import org.exoplatform.portal.mop.SiteKey;
import org.exoplatform.portal.mop.service.LayoutService;
import org.exoplatform.portal.mop.service.NavigationService;
import org.exoplatform.services.listener.ListenerService;

import io.meeds.portal.navigation.constant.SidebarItemType;
import io.meeds.portal.navigation.model.SidebarConfiguration;
import io.meeds.portal.navigation.model.SidebarItem;
import io.meeds.portal.navigation.service.NavigationConfigurationService;

@RunWith(MockitoJUnitRunner.class)
public class UserPortalConfigServiceSidebarTest {

  private static final String            USER          = "john";

  @Mock
  private LayoutService                  layoutService;

  @Mock
  private UserACL                        userAcl;

  @Mock
  private NavigationConfigurationService navigationConfigurationService;

  private UserPortalConfigService        userPortalConfigService;

  private List<SidebarItem>              items         = new ArrayList<>();

  private List<SidebarItem>              resolvedItems = new ArrayList<>();

  @Before
  public void setUp() {
    userPortalConfigService = new UserPortalConfigService(layoutService,
                                                          mock(NavigationService.class),
                                                          mock(SettingService.class),
                                                          mock(ListenerService.class),
                                                          userAcl,
                                                          null);
    ReflectionTestUtils.setField(userPortalConfigService, "navigationConfigurationService", navigationConfigurationService);
  }

  @Test
  public void theDefaultPathIsTheFirstOneOfTheSidebar() {
    items.addAll(List.of(item(SidebarItemType.LINK, "https://example.org", false),
                         withItems(item(SidebarItemType.SPACE_TEMPLATE, null, false), item(SidebarItemType.SPACE, "/portal/s/4", true)),
                         site("contribute")));
    when(navigationConfigurationService.getSidebarItems(USER, Locale.ENGLISH)).thenReturn(items.stream().peek(resolvedItems::add));

    assertEquals("/portal/s/4", userPortalConfigService.getDefaultPath(USER));
    assertEquals("No item is resolved after the first default path", items.subList(0, 2), resolvedItems);
    verify(navigationConfigurationService, never()).getSidebarConfiguration(any(), any());
  }

  @Test
  public void theDefaultPathIsTheOneOfAnItemBeforeTheOnesOfItsPages() {
    items.addAll(List.of(withItems(site("contribute"), item(SidebarItemType.PAGE, "/portal/contribute/home", true)),
                         site("myworkspace")));
    when(navigationConfigurationService.getSidebarItems(USER, Locale.ENGLISH)).thenReturn(items.stream().peek(resolvedItems::add));

    assertEquals("/portal/contribute", userPortalConfigService.getDefaultPath(USER));
    assertEquals(items.subList(0, 1), resolvedItems);
  }

  @Test
  public void theDefaultSiteIsTheFirstDefaultOneOfTheSidebar() {
    SidebarItem hiddenSite = site("hidden");
    hiddenSite.setDefaultPath(false);
    items.addAll(List.of(hiddenSite, site("contribute"), site("myworkspace")));
    when(navigationConfigurationService.getSidebarItems(USER,
                                                        Locale.ENGLISH,
                                                        SidebarItemType.SITE)).thenReturn(items.stream().peek(resolvedItems::add));
    PortalConfig site = new PortalConfig(PortalConfig.PORTAL_TYPE, "contribute");
    when(layoutService.getSites(any())).thenReturn(List.of(site));
    when(userAcl.hasAccessPermission(any(PortalConfig.class), any())).thenReturn(true);
    when(layoutService.getPortalConfig(SiteKey.portal("contribute"))).thenReturn(site);

    assertSame(site, userPortalConfigService.getDefaultSite(USER));
    assertEquals(items.subList(0, 2), resolvedItems);
    verify(navigationConfigurationService, never()).getSidebarConfiguration(any(), any());
  }

  @Test
  public void theItemsOfTheSidebarConfigurationAreRetrievedByDefault() {
    items.addAll(List.of(site("contribute"), item(SidebarItemType.LINK, "https://example.org", false), site("myworkspace")));
    SidebarConfiguration sidebarConfiguration = new SidebarConfiguration();
    sidebarConfiguration.setItems(items);
    when(navigationConfigurationService.getSidebarConfiguration(USER, Locale.FRENCH)).thenReturn(sidebarConfiguration);
    when(navigationConfigurationService.getSidebarItems(USER, Locale.FRENCH)).thenCallRealMethod();
    when(navigationConfigurationService.getSidebarItems(USER, Locale.FRENCH, SidebarItemType.LINK)).thenCallRealMethod();

    assertEquals(items, navigationConfigurationService.getSidebarItems(USER, Locale.FRENCH).toList());
    assertEquals(items.subList(1, 2),
                 navigationConfigurationService.getSidebarItems(USER, Locale.FRENCH, SidebarItemType.LINK).toList());
  }

  private SidebarItem site(String name) {
    SidebarItem site = item(SidebarItemType.SITE, "/portal/" + name, true);
    site.setProperties(Map.of("siteType", "PORTAL", "siteName", name));
    return site;
  }

  private SidebarItem item(SidebarItemType type, String url, boolean defaultPath) {
    SidebarItem item = new SidebarItem(type);
    item.setUrl(url);
    item.setDefaultPath(defaultPath);
    return item;
  }

  private SidebarItem withItems(SidebarItem item, SidebarItem... subItems) {
    item.setItems(Arrays.asList(subItems));
    return item;
  }

}
