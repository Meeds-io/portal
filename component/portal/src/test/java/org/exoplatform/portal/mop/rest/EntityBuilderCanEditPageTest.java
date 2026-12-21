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
package org.exoplatform.portal.mop.rest;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.util.Collections;
import java.util.List;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import org.exoplatform.portal.config.UserACL;
import org.exoplatform.portal.config.model.Page;
import org.exoplatform.portal.mop.PageType;
import org.exoplatform.portal.mop.page.PageKey;
import org.exoplatform.portal.mop.rest.model.UserNodeRestEntity;
import org.exoplatform.portal.mop.service.LayoutService;
import org.exoplatform.portal.mop.user.UserNode;
import org.exoplatform.services.organization.OrganizationService;
import org.exoplatform.services.security.ConversationState;
import org.exoplatform.services.security.Identity;

/**
 * The navigation REST's {@code canEditPage} is the page's write answer, which a
 * page-rights plugin can refuse to a holder of the page's edit permission: the
 * sites administration then offers no layout edit on that page.
 */
public class EntityBuilderCanEditPageTest {

  private final PageKey       pageKey  = PageKey.parse("portal::claimed::page");

  private final Identity      identity = new Identity("manager");

  private final LayoutService layoutService = mock(LayoutService.class);

  private final UserACL       userAcl  = mock(UserACL.class);

  private UserNode            node;

  private Page                page;

  @Before
  public void setUp() {
    page = new Page("portal", "claimed", "page");
    page.setType(PageType.PAGE.name());
    page.setEditPermission("manager:/team");
    when(layoutService.getPage(pageKey)).thenReturn(page);
    node = mock(UserNode.class);
    when(node.getPageRef()).thenReturn(pageKey);
    when(node.getChildren()).thenReturn(Collections.emptyList());
    ConversationState.setCurrent(new ConversationState(identity));
  }

  @After
  public void tearDown() {
    ConversationState.setCurrent(null);
  }

  @Test
  public void shouldRefuseCanEditPageWhenTheWriteAnswerRefusesAnEditor() {
    when(userAcl.hasEditPermission(page, identity)).thenReturn(true);
    when(userAcl.hasWritePermission(page, identity)).thenReturn(false);

    assertFalse(build().isCanEditPage());
  }

  @Test
  public void shouldGrantCanEditPageOnTheWriteAnswer() {
    when(userAcl.hasWritePermission(page, identity)).thenReturn(true);

    assertTrue(build().isCanEditPage());
  }

  private UserNodeRestEntity build() {
    List<UserNodeRestEntity> entities = EntityBuilder.toUserNodeRestEntity(List.of(node),
                                                                           true,
                                                                           mock(OrganizationService.class),
                                                                           layoutService,
                                                                           userAcl,
                                                                           null,
                                                                           false);
    return entities.get(0);
  }

}
