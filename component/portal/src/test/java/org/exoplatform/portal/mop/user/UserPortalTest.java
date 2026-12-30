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
package org.exoplatform.portal.mop.user;

import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import org.exoplatform.portal.config.AbstractConfigTest;
import org.exoplatform.portal.config.UserPortalConfig;
import org.exoplatform.portal.config.UserPortalConfigService;
import org.exoplatform.portal.config.model.PortalConfig;
import org.exoplatform.portal.mop.SiteKey;
import org.exoplatform.portal.mop.State;
import org.exoplatform.portal.mop.navigation.NavigationContext;
import org.exoplatform.portal.mop.navigation.NavigationState;
import org.exoplatform.portal.mop.navigation.NodeContext;
import org.exoplatform.portal.mop.navigation.NodeModel;
import org.exoplatform.portal.mop.navigation.NodeState;
import org.exoplatform.portal.mop.navigation.Scope;
import org.exoplatform.portal.mop.rest.model.UserNodeRestEntity;
import org.exoplatform.portal.mop.service.DescriptionService;
import org.exoplatform.portal.mop.service.LayoutService;
import org.exoplatform.portal.mop.service.NavigationService;
import org.exoplatform.services.resources.LocaleConfigService;
import org.exoplatform.services.security.Identity;
import org.exoplatform.services.security.IdentityRegistry;
import org.exoplatform.services.security.MembershipEntry;

public class UserPortalTest extends AbstractConfigTest {

  private static final String     TEST_USER_PORTAL_GROUP    = "/platform";

  private static final SiteKey    TEST_USER_PORTAL_SITE_KEY = SiteKey.group(TEST_USER_PORTAL_GROUP);

  private UserPortalImpl          userPortal;

  private NavigationService       navigationService;

  private UserPortalConfigService portalConfigService;

  private LayoutService           layoutService;

  @Override
  protected void setUp() throws Exception {
    super.setUp();
    begin();
    this.navigationService = getContainer().getComponentInstanceOfType(NavigationService.class);
    this.portalConfigService = getContainer().getComponentInstanceOfType(UserPortalConfigService.class);
    this.layoutService = getContainer().getComponentInstanceOfType(LayoutService.class);
    UserPortalImpl.portalConfigService = this.portalConfigService; // NOSONAR
    UserPortalImpl.layoutService = this.layoutService; // NOSONAR

    UserPortalConfig userPortalConfig = portalConfigService.getUserPortalConfig("classic", "root"); // NOSONAR
    this.userPortal = (UserPortalImpl) userPortalConfig.getUserPortal();

    removeTestedNavigation();
    getContainer().getComponentInstanceOfType(IdentityRegistry.class)
                  .register(new Identity("root",
                                         Arrays.asList(
                                                       new MembershipEntry(TEST_USER_PORTAL_GROUP),
                                                       new MembershipEntry("/platform/users"),
                                                       new MembershipEntry("/platform/administrators"))));
  }

  @Override
  protected void tearDown() throws Exception {
    removeTestedNavigation();
    end();
    getContainer().getComponentInstanceOfType(IdentityRegistry.class).unregister("root");
    super.tearDown();
  }

  public void testCreate() throws Exception {
    List<UserNavigation> navs = userPortal.getNavigations();
    assertFalse(navs.isEmpty());
    int initialSize = navs.size();

    createTestedNavigation();
    userPortal.refresh();
    navs = userPortal.getNavigations();
    assertEquals(initialSize + 1, navs.size());
  }

  @SuppressWarnings({
    "rawtypes", "unchecked"
  })
  public void testUpdate() throws Exception {
    List<UserNavigation> navs = userPortal.getNavigations();
    assertFalse(navs.isEmpty());
    int initialSize = navs.size();

    createTestedNavigation();
    userPortal.refresh();

    navs = userPortal.getNavigations();
    assertFalse(navs.isEmpty());
    assertEquals(initialSize + 1, navs.size());

    UserNavigation userNavigation = userPortal.getNavigation(TEST_USER_PORTAL_SITE_KEY);
    assertNotNull(userNavigation);

    NodeContext root = navigationService.loadNode(NodeModel.SELF_MODEL, userNavigation.navigation, Scope.ALL, null);
    root.add(null, "foo");
    navigationService.saveNode(root, null);
    userPortal.refresh();

    navs = userPortal.getNavigations();
    assertEquals(initialSize + 1, navs.size());

    navigationService.destroyNavigation(TEST_USER_PORTAL_SITE_KEY);
    userPortal.refresh();

    navs = userPortal.getNavigations();
    assertEquals(initialSize, navs.size());
  }

  public void testDestroy() throws Exception {
    List<UserNavigation> navs = userPortal.getNavigations();
    assertFalse(navs.isEmpty());
    int initialSize = navs.size();

    createTestedNavigation();
    userPortal.refresh();

    navs = userPortal.getNavigations();
    assertFalse(navs.isEmpty());
    assertEquals(initialSize + 1, navs.size());

    UserNavigation userNavigation = userPortal.getNavigation(TEST_USER_PORTAL_SITE_KEY);
    assertNotNull(userNavigation);

    navigationService.destroyNavigation(TEST_USER_PORTAL_SITE_KEY);
    userPortal.refresh();

    navs = userPortal.getNavigations();
    assertEquals(initialSize, navs.size());
  }

  public void testGetSiteLabels() {
    assertEquals("Classic", userPortal.getPortalLabel(SiteKey.portal("classic")));
    assertEquals("Site classique", userPortal.getPortalLabel(SiteKey.portal("classic"), Locale.FRENCH));
    assertEquals("This is classic portal for testing", userPortal.getPortalDescription(SiteKey.portal("classic")));
    assertEquals("Un site pour test seulement", userPortal.getPortalDescription(SiteKey.portal("classic"), Locale.FRENCH));
  }

  /**
   * A page's description is resolved in the user's language from the localized
   * store beside its labels, and its icon color is the node's own; a stored
   * language that has a description and no name does not hide the node's
   * label.
   */
  @SuppressWarnings({
    "rawtypes", "unchecked"
  })
  public void testResolveDescriptionAndIconColor() throws Exception {
    createTestedNavigation();
    userPortal.refresh();
    UserNavigation userNavigation = userPortal.getNavigation(TEST_USER_PORTAL_SITE_KEY);
    NodeContext root = navigationService.loadNode(NodeModel.SELF_MODEL, userNavigation.navigation, Scope.ALL, null);
    NodeContext foo = root.add(null, "foo");
    foo.setState(new NodeState.Builder().label("Foo").iconColor("#1A2B3C").build());
    navigationService.saveNode(root, null);
    restartTransaction();

    DescriptionService descriptionService = getContainer().getComponentInstanceOfType(DescriptionService.class);
    descriptionService.setDescriptions(foo.getId(),
                                       Map.of(userPortal.getUserLocale(), new State(null, "Teams and projects")));
    restartTransaction();
    userPortal.refresh();

    UserNode userNode = userPortal.getNode(userPortal.getNavigation(TEST_USER_PORTAL_SITE_KEY),
                                           Scope.ALL,
                                           UserNodeFilterConfig.builder().build(),
                                           null)
                                  .getChild("foo");
    assertEquals("#1A2B3C", userNode.getIconColor());
    assertEquals("Teams and projects", userNode.getResolvedDescription());
    assertEquals("Foo", userNode.getResolvedLabel());
    assertEquals("#1A2B3C", new UserNodeRestEntity(userNode).getIconColor());
    assertEquals("Teams and projects", new UserNodeRestEntity(userNode).getDescription());

    descriptionService.setDescriptions(foo.getId(), Map.of(userPortal.getUserLocale(), new State("Bar", null)));
    restartTransaction();
    userPortal.refresh();
    userNode = userPortal.getNode(userPortal.getNavigation(TEST_USER_PORTAL_SITE_KEY),
                                  Scope.ALL,
                                  UserNodeFilterConfig.builder().build(),
                                  null)
                         .getChild("foo");
    assertNull(userNode.getResolvedDescription());
    assertEquals("Bar", userNode.getResolvedLabel());

    // the default language is set, so each step of the name fallback is told from the next
    LocaleConfigService localeConfigService = getContainer().getComponentInstanceOfType(LocaleConfigService.class);
    localeConfigService.saveDefaultLocaleConfig("fr");
    try {
      Locale arabic = Locale.forLanguageTag("ar");
      // a user whose language stores a name and no description reads the default language's description
      UserNode node = resolveForGerman(descriptionService,
                                       foo.getId(),
                                       Map.of(Locale.GERMAN, new State("Bar", null), Locale.FRENCH, new State("Truc", "Équipes")));
      assertEquals("Bar", node.getResolvedLabel());
      assertEquals("Équipes", node.getResolvedDescription());

      // a user whose language stores a description and no name: the default language's name
      node = resolveForGerman(descriptionService,
                              foo.getId(),
                              Map.of(Locale.GERMAN,
                                     new State(null, "Teams"),
                                     Locale.FRENCH,
                                     new State("Truc", null),
                                     Locale.ENGLISH,
                                     new State("Squads", null),
                                     arabic,
                                     new State("Fira", null)));
      assertEquals("Truc", node.getResolvedLabel());
      assertEquals("Teams", node.getResolvedDescription());

      // no name in the user's nor the default language: the English one before any other
      node = resolveForGerman(descriptionService,
                              foo.getId(),
                              Map.of(Locale.ENGLISH, new State("Squads", null), arabic, new State("Fira", null)));
      assertEquals("Squads", node.getResolvedLabel());

      // else the first language, by tag, that stores a name (a map of cs and ar iterates cs first)
      node = resolveForGerman(descriptionService,
                              foo.getId(),
                              Map.of(Locale.forLanguageTag("cs"), new State("Týmy", null), arabic, new State("Fira", null)));
      assertEquals("Fira", node.getResolvedLabel());

      // a description follows the same order: the default language's, else the English one, else the first by tag
      node = resolveForGerman(descriptionService,
                              foo.getId(),
                              Map.of(Locale.FRENCH,
                                     new State(null, "Nos équipes"),
                                     Locale.ENGLISH,
                                     new State(null, "Our teams"),
                                     arabic,
                                     new State(null, "Firaquna")));
      assertEquals("Nos équipes", node.getResolvedDescription());
      node = resolveForGerman(descriptionService,
                              foo.getId(),
                              Map.of(Locale.ENGLISH, new State(null, "Our teams"), arabic, new State(null, "Firaquna")));
      assertEquals("Our teams", node.getResolvedDescription());
      node = resolveForGerman(descriptionService,
                              foo.getId(),
                              Map.of(Locale.forLanguageTag("cs"), new State(null, "Naše týmy"), arabic, new State(null, "Firaquna")));
      assertEquals("Firaquna", node.getResolvedDescription());

      // a regional language that stores one text only: the other one comes from its base language
      Locale swissGerman = Locale.forLanguageTag("de-CH");
      node = resolveFor(descriptionService,
                        foo.getId(),
                        swissGerman,
                        Map.of(swissGerman,
                               new State(null, "Unsere Teams"),
                               Locale.GERMAN,
                               new State("Mannschaften", "Teams"),
                               Locale.ENGLISH,
                               new State("Squads", null)));
      assertEquals("Mannschaften", node.getResolvedLabel());
      assertEquals("Unsere Teams", node.getResolvedDescription());
    } finally {
      localeConfigService.saveDefaultLocaleConfig(null);
    }
  }

  private UserNode resolveForGerman(DescriptionService descriptionService, String nodeId, Map<Locale, State> descriptions) {
    return resolveFor(descriptionService, nodeId, Locale.GERMAN, descriptions);
  }

  private UserNode resolveFor(DescriptionService descriptionService,
                              String nodeId,
                              Locale locale,
                              Map<Locale, State> descriptions) {
    descriptionService.setDescriptions(nodeId, descriptions);
    restartTransaction();
    UserPortalImpl germanUserPortal = (UserPortalImpl) portalConfigService.getUserPortalConfig("classic", "root", locale)
                                                                          .getUserPortal();
    return germanUserPortal.getNode(germanUserPortal.getNavigation(TEST_USER_PORTAL_SITE_KEY),
                                    Scope.ALL,
                                    UserNodeFilterConfig.builder().build(),
                                    null)
                           .getChild("foo");
  }

  private void createTestedNavigation() {
    portalConfigService.createUserPortalConfig(PortalConfig.GROUP_TYPE,
                                               TEST_USER_PORTAL_GROUP,
                                               "group",
                                               "jar:/org/exoplatform/portal/config/conf");
    navigationService.saveNavigation(new NavigationContext(TEST_USER_PORTAL_SITE_KEY, new NavigationState(1)));
    restartTransaction();
  }

  private void removeTestedNavigation() {
    NavigationContext navigationContext = navigationService.loadNavigation(TEST_USER_PORTAL_SITE_KEY);
    if (navigationContext != null) {
      layoutService.remove(layoutService.getPortalConfig(TEST_USER_PORTAL_SITE_KEY));
      restartTransaction();
    }
  }

}
