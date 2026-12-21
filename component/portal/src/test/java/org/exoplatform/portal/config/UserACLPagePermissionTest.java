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
package org.exoplatform.portal.config;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.nullable;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.List;

import org.junit.Before;
import org.junit.Test;

import org.exoplatform.container.xml.InitParams;
import org.exoplatform.container.xml.ValueParam;
import org.exoplatform.portal.config.model.Page;
import org.exoplatform.portal.config.model.PortalConfig;
import org.exoplatform.portal.mop.page.PageContext;
import org.exoplatform.portal.mop.page.PageKey;
import org.exoplatform.portal.mop.page.PageState;
import org.exoplatform.services.security.Identity;
import org.exoplatform.services.security.IdentityConstants;
import org.exoplatform.services.security.MembershipEntry;

import io.meeds.portal.plugin.PagePermissionPlugin;

/**
 * The page checks of {@link UserACL} with and without a
 * {@link PagePermissionPlugin}: without one, or for a site no plugin claims,
 * every answer is the expressions' one; for a claimed site, an administrator is
 * admitted first, then the plugin answers whatever the expressions say, and the
 * write answer applies to administrators too.
 */
public class UserACLPagePermissionTest {

  private static final String  ADMINISTRATORS_GROUP = "/platform/administrators";

  private static final String  TEAM_GROUP           = "/team";

  private static final String  CLAIMED_SITE         = "claimed";

  private static final String  OTHER_SITE           = "other";

  private UserACL              userAcl;

  private PagePermissionPlugin plugin;

  private Identity             administrator;

  private Identity             teamMember;

  private Identity             teamManager;

  private Identity             outsider;

  private Identity             visitor;

  @Before
  public void setUp() {
    InitParams params = new InitParams();
    params.addParameter(valueParam("portal.administrator.groups", ADMINISTRATORS_GROUP));
    params.addParameter(valueParam("portal.administrator.mstype", "manager"));
    userAcl = spy(new UserACL(params));
    administrator = new Identity("admin", List.of(new MembershipEntry(ADMINISTRATORS_GROUP, "manager")));
    teamMember = new Identity("member", List.of(new MembershipEntry(TEAM_GROUP, "member")));
    teamManager = new Identity("manager", List.of(new MembershipEntry(TEAM_GROUP, "manager")));
    outsider = new Identity("outsider", List.of(new MembershipEntry("/platform/users", "member")));
    visitor = new Identity(IdentityConstants.ANONIM);
    plugin = mock(PagePermissionPlugin.class);
    when(plugin.isClaimed(PortalConfig.PORTAL_TYPE, CLAIMED_SITE)).thenReturn(true);
  }

  @Test
  public void shouldAnswerTheExpressionsWithoutPlugin() {
    assertEveryPageAnswerIsTheExpressions(false);
  }

  @Test
  public void shouldAnswerTheExpressionsOnSitesNoPluginClaims() {
    userAcl.addPagePermissionPlugin(plugin);

    assertEveryPageAnswerIsTheExpressions(true);
    verify(plugin, never()).hasAccessPermission(any(), nullable(Identity.class));
    verify(plugin, never()).hasEditPermission(any(), nullable(Identity.class));
    verify(plugin, never()).hasWritePermission(any(), nullable(Identity.class));
  }

  @Test
  public void shouldTellTheSitesAPluginClaims() {
    assertFalse(userAcl.isClaimedSite(PortalConfig.PORTAL_TYPE, CLAIMED_SITE));

    userAcl.addPagePermissionPlugin(plugin);

    assertTrue(userAcl.isClaimedSite(PortalConfig.PORTAL_TYPE, CLAIMED_SITE));
    assertFalse(userAcl.isClaimedSite(PortalConfig.PORTAL_TYPE, OTHER_SITE));
    assertFalse(userAcl.isClaimedSite(PortalConfig.GROUP_TYPE, CLAIMED_SITE));
  }

  @Test
  public void shouldAdmitAnAdministratorToAClaimedPageThePluginRefuses() {
    userAcl.addPagePermissionPlugin(plugin);
    Page page = page(PortalConfig.PORTAL_TYPE, CLAIMED_SITE, "page", new String[] { "Everyone" }, "*:" + TEAM_GROUP);

    assertTrue(userAcl.hasAccessPermission(page, administrator));
    assertTrue(userAcl.hasEditPermission(page, administrator));
    assertTrue(userAcl.hasAccessPermission(pageContext(page), administrator));
    assertTrue(userAcl.hasEditPermission(pageContext(page), administrator));
  }

  @Test
  public void shouldRefuseAClaimedPageThePluginRefusesWhateverItsExpressions() {
    userAcl.addPagePermissionPlugin(plugin);
    Page page = page(PortalConfig.PORTAL_TYPE, CLAIMED_SITE, "page", new String[] { "Everyone" }, "*:" + TEAM_GROUP);

    for (Identity identity : List.of(teamMember, teamManager, outsider, visitor)) {
      assertFalse(identity.getUserId(), userAcl.hasAccessPermission(page, identity));
      assertFalse(identity.getUserId(), userAcl.hasEditPermission(page, identity));
      assertFalse(identity.getUserId(), userAcl.hasAccessPermission(pageContext(page), identity));
      assertFalse(identity.getUserId(), userAcl.hasEditPermission(pageContext(page), identity));
    }
  }

  @Test
  public void shouldGrantAClaimedPageThePluginGrantsWhateverItsExpressions() {
    userAcl.addPagePermissionPlugin(plugin);
    Page page = page(PortalConfig.PORTAL_TYPE, CLAIMED_SITE, "page", new String[] { "*:" + ADMINISTRATORS_GROUP }, null);
    PageKey pageKey = page.getPageKey();
    when(plugin.hasAccessPermission(pageKey, outsider)).thenReturn(true);
    when(plugin.hasEditPermission(pageKey, teamMember)).thenReturn(true);

    assertTrue(userAcl.hasAccessPermission(page, outsider));
    assertTrue(userAcl.hasAccessPermission(pageContext(page), outsider));
    assertFalse(userAcl.hasEditPermission(page, outsider));
    assertFalse(userAcl.hasEditPermission(pageContext(page), outsider));
    assertTrue(userAcl.hasEditPermission(page, teamMember));
    assertTrue(userAcl.hasEditPermission(pageContext(page), teamMember));
    assertFalse("the plugin's access answer is not widened by its edit answer",
                userAcl.hasAccessPermission(page, teamMember));
  }

  @Test
  public void shouldAskThePluginsWriteAnswerOnAClaimedPageAdministratorsIncluded() {
    userAcl.addPagePermissionPlugin(plugin);
    Page page = page(PortalConfig.PORTAL_TYPE, CLAIMED_SITE, "page", new String[] { "Everyone" }, "*:" + TEAM_GROUP);
    PageKey pageKey = page.getPageKey();
    when(plugin.hasEditPermission(pageKey, teamManager)).thenReturn(true);

    assertFalse(userAcl.hasWritePermission(page, administrator));
    assertFalse(userAcl.hasWritePermission(page, teamManager));

    when(plugin.hasWritePermission(pageKey, administrator)).thenReturn(true);
    when(plugin.hasWritePermission(pageKey, teamManager)).thenReturn(true);
    when(plugin.hasWritePermission(pageKey, teamMember)).thenReturn(true);

    assertTrue(userAcl.hasWritePermission(page, administrator));
    assertTrue(userAcl.hasWritePermission(page, teamManager));
    assertFalse("the write answer needs the edit permission too", userAcl.hasWritePermission(page, teamMember));
  }

  /**
   * The content answer is the plugin's alone: neither an administrator nor
   * the page's edit permission grants a content the plugin refuses, and a
   * site no plugin claims has none.
   */
  @Test
  public void shouldAskThePluginsContentAnswerOnAClaimedPageAdministratorsIncluded() {
    userAcl.addPagePermissionPlugin(plugin);
    PageKey pageKey = new PageKey(PortalConfig.PORTAL_TYPE, CLAIMED_SITE, "page");
    when(plugin.hasEditPermission(pageKey, teamManager)).thenReturn(true);

    assertFalse(userAcl.hasContentEditPermission(pageKey, "type", "name", administrator));
    assertFalse(userAcl.hasContentEditPermission(pageKey, "type", "name", teamManager));

    when(plugin.hasContentEditPermission(pageKey, "type", "name", administrator)).thenReturn(true);
    when(plugin.hasContentEditPermission(pageKey, "type", "name", outsider)).thenReturn(true);

    assertTrue(userAcl.hasContentEditPermission(pageKey, "type", "name", administrator));
    assertTrue(userAcl.hasContentEditPermission(pageKey, "type", "name", outsider));
    assertFalse("another content of the page", userAcl.hasContentEditPermission(pageKey, "type", "other", administrator));
    assertFalse(userAcl.hasContentEditPermission(pageKey, "type", "name", teamManager));
  }

  @Test
  public void shouldGiveNoContentAnswerOnAnUnclaimedPage() {
    PageKey pageKey = new PageKey(PortalConfig.PORTAL_TYPE, OTHER_SITE, "page");

    assertFalse(userAcl.hasContentEditPermission(pageKey, "type", "name", administrator));

    userAcl.addPagePermissionPlugin(plugin);

    assertFalse(userAcl.hasContentEditPermission(pageKey, "type", "name", administrator));
    assertFalse(userAcl.hasContentEditPermission(null, "type", "name", administrator));
    verify(plugin, never()).hasContentEditPermission(any(), any(), any(), nullable(Identity.class));
  }

  @Test
  public void shouldTakeTheEditAnswerAsWriteAnswerOnAnUnclaimedPage() {
    userAcl.addPagePermissionPlugin(plugin);
    Page page = page(PortalConfig.PORTAL_TYPE, OTHER_SITE, "page", new String[] { "Everyone" }, "*:" + TEAM_GROUP);

    assertTrue(userAcl.hasWritePermission(page, administrator));
    assertTrue(userAcl.hasWritePermission(page, teamMember));
    assertFalse(userAcl.hasWritePermission(page, outsider));
    assertFalse(userAcl.hasWritePermission(null, administrator));
    verify(plugin, never()).hasWritePermission(any(), nullable(Identity.class));
  }

  /**
   * Every page check against the answer its expressions give, on a portal,
   * group, user, draft and template page, for an administrator, a member and
   * a manager of the page's group, another user and a visitor
   *
   * @param withPlugin whether the claiming plugin is registered, in which case
   *          the claimed site's page is left out
   */
  private void assertEveryPageAnswerIsTheExpressions(boolean withPlugin) {
    List<Page> pages = List.of(page(PortalConfig.PORTAL_TYPE,
                                    CLAIMED_SITE,
                                    "page",
                                    new String[] { "member:" + TEAM_GROUP },
                                    "manager:" + TEAM_GROUP),
                               page(PortalConfig.PORTAL_TYPE, OTHER_SITE, "everyone", new String[] { "Everyone" }, null),
                               page(PortalConfig.PORTAL_TYPE, OTHER_SITE, "nobody", null, null),
                               page(PortalConfig.GROUP_TYPE,
                                    TEAM_GROUP,
                                    "page",
                                    new String[] { "*:" + TEAM_GROUP },
                                    "manager:" + TEAM_GROUP),
                               page(PortalConfig.USER_TYPE, "member", "page", null, null),
                               page(PortalConfig.DRAFT,
                                    "portal_" + OTHER_SITE + "_draft_member",
                                    "page",
                                    new String[] { "Everyone" },
                                    "*:" + TEAM_GROUP),
                               page(PortalConfig.PORTAL_TEMPLATE,
                                    OTHER_SITE,
                                    "page",
                                    new String[] { "Everyone" },
                                    "*:" + TEAM_GROUP));
    List<Identity> identities = List.of(administrator, teamMember, teamManager, outsider, visitor);
    boolean[][] expectedAccess = {
      { true, true, true, false, false },
      { true, true, true, true, true },
      { true, false, false, false, false },
      { true, true, true, false, false },
      { true, true, false, false, false },
      { true, true, false, false, false },
      { true, false, false, false, false },
    };
    boolean[][] expectedEdit = {
      { true, false, true, false, false },
      { true, false, false, false, false },
      { true, false, false, false, false },
      { true, false, true, false, false },
      { true, true, false, false, false },
      { true, true, false, false, false },
      { true, false, false, false, false },
    };
    for (int i = withPlugin ? 1 : 0; i < pages.size(); i++) {
      Page page = pages.get(i);
      for (int j = 0; j < identities.size(); j++) {
        Identity identity = identities.get(j);
        String label = page.getPageKey().format() + " / " + identity.getUserId();
        assertEquals(label, expectedAccess[i][j], userAcl.hasAccessPermission(page, identity));
        assertEquals(label, expectedAccess[i][j], userAcl.hasAccessPermission(pageContext(page), identity));
        assertEquals(label, expectedEdit[i][j], userAcl.hasEditPermission(page, identity));
        assertEquals(label, expectedEdit[i][j], userAcl.hasEditPermission(pageContext(page), identity));
        assertEquals(label, expectedEdit[i][j], userAcl.hasWritePermission(page, identity));
      }
    }
  }

  private Page page(String ownerType, String ownerId, String name, String[] accessPermissions, String editPermission) {
    Page page = new Page(ownerType, ownerId, name);
    page.setAccessPermissions(accessPermissions);
    page.setEditPermission(editPermission);
    return page;
  }

  private PageContext pageContext(Page page) {
    PageState state = new PageState(page.getTitle(),
                                    page.getDescription(),
                                    false,
                                    null,
                                    page.getAccessPermissions() == null ? List.of() : List.of(page.getAccessPermissions()),
                                    page.getEditPermission());
    return new PageContext(page.getPageKey(), state);
  }

  private ValueParam valueParam(String name, String value) {
    ValueParam param = new ValueParam();
    param.setName(name);
    param.setValue(value);
    return param;
  }

}
