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
package org.exoplatform.portal.rest;

import static org.junit.Assert.assertNotEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.exoplatform.commons.utils.ListAccess;
import org.exoplatform.portal.config.UserACL;
import org.exoplatform.portal.rest.model.GroupRestEntity;
import org.exoplatform.portal.rest.model.NestedGroupRestEntity;
import org.exoplatform.portal.rest.services.BaseRestServicesTestCase;
import org.exoplatform.services.organization.Group;
import org.exoplatform.services.organization.GroupHandler;
import org.exoplatform.services.organization.MembershipHandler;
import org.exoplatform.services.organization.NestedMembership;
import org.exoplatform.services.organization.OrganizationService;
import org.exoplatform.services.organization.search.GroupSearchService;
import org.exoplatform.services.rest.impl.ContainerResponse;
import org.exoplatform.services.security.ConversationState;

import io.meeds.portal.plugin.GroupMembersCountPlugin;

public class GroupRestResourcesTest extends BaseRestServicesTestCase {

  private static final String PARENT_GROUP_ID = "/company";

  private static final String SECOND_MEMBERS_COUNTER = "secondMembersCounter";

  private static final String ADMIN           = "admin";

  private OrganizationService organizationService;

  private GroupHandler        groupHandler;

  private GroupSearchService  groupSearchService;

  private MembershipHandler   membershipHandler;

  private UserACL             userACL;

  protected Class<?> getComponentClass() {
    return GroupRestResourcesV1.class;
  }

  @Override
  public void setUp() throws Exception {
    super.setUp();

    organizationService = mock(OrganizationService.class);
    groupHandler = mock(GroupHandler.class);
    groupSearchService = mock(GroupSearchService.class);
    membershipHandler = mock(MembershipHandler.class);
    userACL = mock(UserACL.class);
    when(organizationService.getGroupHandler()).thenReturn(groupHandler);
    when(organizationService.getMembershipHandler()).thenReturn(membershipHandler);

    getContainer().unregisterComponent(OrganizationService.class);
    getContainer().unregisterComponent(GroupSearchService.class);
    getContainer().unregisterComponent(UserACL.class);
    getContainer().registerComponentInstance("org.exoplatform.services.organization.OrganizationService", organizationService);
    getContainer().registerComponentInstance("org.exoplatform.services.organization.search.GroupSearchService",
                                             groupSearchService);
    getContainer().registerComponentInstance("org.exoplatform.portal.config.UserACL", userACL);
  }

  @Override
  public void tearDown() throws Exception {
    getContainer().unregisterComponent("org.exoplatform.services.organization.OrganizationService");
    getContainer().unregisterComponent("org.exoplatform.services.organization.search.GroupSearchService");
    getContainer().unregisterComponent("org.exoplatform.portal.config.UserACL");
    getContainer().unregisterComponent(GroupMembersCountPlugin.class.getName());
    getContainer().unregisterComponent(SECOND_MEMBERS_COUNTER);
    super.tearDown();
  }

  public void testGetGroups() throws Exception {
    startUserSession("root");
    Group sales = mockGroup("/company/sales");
    Group it = mockGroup("/company/it");
    mockGroupSearch(sales, it);

    ContainerResponse resp = launcher.service("GET", "/v1/groups?q=comp&returnSize=true", "", null, null, null);

    assertEquals(200, resp.getStatus());
    @SuppressWarnings("unchecked")
    CollectionEntity<GroupRestEntity> collection = (CollectionEntity<GroupRestEntity>) resp.getEntity();
    assertEquals(2, collection.getEntities().size());
    assertEquals(2, collection.getSize());
  }

  public void testGetGroupsAsTree() throws Exception {
    startUserSession("root");
    Group parent = mockGroup(PARENT_GROUP_ID);
    Group sales = mockGroup("/company/sales");
    when(sales.getParentId()).thenReturn(PARENT_GROUP_ID);
    mockGroupSearch(parent, sales);

    ContainerResponse resp = launcher.service("GET", "/v1/groups?q=comp&tree=true", "", null, null, null);

    assertEquals(200, resp.getStatus());
    @SuppressWarnings("unchecked")
    CollectionEntity<GroupRestEntity> collection = (CollectionEntity<GroupRestEntity>) resp.getEntity();
    // The child group is attached under its parent instead of being listed at root
    assertEquals(1, collection.getEntities().size());
    GroupRestEntity root = collection.getEntities().get(0);
    assertEquals(PARENT_GROUP_ID, root.getId());
    assertEquals(1, root.getChildren().size());
    assertEquals("/company/sales", root.getChildren().get(0).getId());
  }

  public void testGetNestedGroupsMandatoryGroupId() throws Exception {
    startUserSession("root");

    ContainerResponse resp = launcher.service("GET", "/v1/groups/nested", "", null, null, null);

    assertEquals(400, resp.getStatus());
  }

  public void testGetNestedGroupsParentGroupNotFound() throws Exception {
    startUserSession("root");
    when(groupHandler.findGroupById(PARENT_GROUP_ID)).thenReturn(null);

    ContainerResponse resp = launcher.service("GET", "/v1/groups/nested?groupId=" + PARENT_GROUP_ID, "", null, null, null);

    assertEquals(404, resp.getStatus());
  }

  public void testGetNestedGroupsSortedWithSize() throws Exception {
    startUserSession("root");
    mockGroup(PARENT_GROUP_ID);
    mockGroup("/company/sales");
    mockGroup("/company/it");
    mockGroup("/marketing/design");
    Set<NestedMembership> nestedMemberships = new LinkedHashSet<>();
    nestedMemberships.add(new NestedMembership(null, PARENT_GROUP_ID, null, "/company/sales"));
    nestedMemberships.add(new NestedMembership(null, PARENT_GROUP_ID, null, "/company/it"));
    nestedMemberships.add(new NestedMembership(null, PARENT_GROUP_ID, null, "/marketing/design"));
    when(groupHandler.getNestedMemberships(PARENT_GROUP_ID)).thenReturn(nestedMemberships);

    ContainerResponse resp = launcher.service("GET",
                                              "/v1/groups/nested?groupId=" + PARENT_GROUP_ID + "&returnSize=true",
                                              "",
                                              null,
                                              null,
                                              null);

    assertEquals(200, resp.getStatus());
    @SuppressWarnings("unchecked")
    CollectionEntity<GroupRestEntity> collection = (CollectionEntity<GroupRestEntity>) resp.getEntity();
    assertEquals(3, collection.getSize());
    assertEquals(3, collection.getEntities().size());
    // Nested group ids are sorted case-insensitively
    assertEquals("/company/it", collection.getEntities().get(0).getId());
    assertEquals("/company/sales", collection.getEntities().get(1).getId());
    assertEquals("/marketing/design", collection.getEntities().get(2).getId());
  }

  public void testGetNestedGroupsPaginated() throws Exception {
    startUserSession("root");
    mockGroup(PARENT_GROUP_ID);
    mockGroup("/company/sales");
    mockGroup("/company/it");
    Set<NestedMembership> nestedMemberships = new LinkedHashSet<>();
    nestedMemberships.add(new NestedMembership(null, PARENT_GROUP_ID, null, "/company/sales"));
    nestedMemberships.add(new NestedMembership(null, PARENT_GROUP_ID, null, "/company/it"));
    when(groupHandler.getNestedMemberships(PARENT_GROUP_ID)).thenReturn(nestedMemberships);

    ContainerResponse resp = launcher.service("GET",
                                              "/v1/groups/nested?groupId=" + PARENT_GROUP_ID + "&offset=1&limit=1",
                                              "",
                                              null,
                                              null,
                                              null);

    assertEquals(200, resp.getStatus());
    @SuppressWarnings("unchecked")
    CollectionEntity<GroupRestEntity> collection = (CollectionEntity<GroupRestEntity>) resp.getEntity();
    // Size not returned when returnSize is false
    assertEquals(0, collection.getSize());
    assertEquals(1, collection.getEntities().size());
    assertEquals("/company/sales", collection.getEntities().get(0).getId());
  }

  public void testGetNestedGroupsLooksUpOnlyRequestedPage() throws Exception {
    startUserSession("root");
    mockGroup(PARENT_GROUP_ID);
    String[] ids = { "/company/e", "/company/b", "/company/d", "/company/a", "/company/c" };
    Set<NestedMembership> nestedMemberships = new LinkedHashSet<>();
    for (String id : ids) {
      mockGroup(id);
      nestedMemberships.add(new NestedMembership(null, PARENT_GROUP_ID, null, id));
    }
    when(groupHandler.getNestedMemberships(PARENT_GROUP_ID)).thenReturn(nestedMemberships);

    ContainerResponse resp = launcher.service("GET",
                                              "/v1/groups/nested?groupId=" + PARENT_GROUP_ID + "&offset=1&limit=2&returnSize=true",
                                              "",
                                              null,
                                              null,
                                              null);

    assertEquals(200, resp.getStatus());
    @SuppressWarnings("unchecked")
    CollectionEntity<GroupRestEntity> collection = (CollectionEntity<GroupRestEntity>) resp.getEntity();
    assertEquals(5, collection.getSize());
    assertEquals(2, collection.getEntities().size());
    assertEquals("/company/b", collection.getEntities().get(0).getId());
    assertEquals("/company/c", collection.getEntities().get(1).getId());
    // Only the page's groups are looked up, plus the parent group
    verify(groupHandler).findGroupById("/company/b");
    verify(groupHandler).findGroupById("/company/c");
    verify(groupHandler, never()).findGroupById("/company/a");
    verify(groupHandler, never()).findGroupById("/company/d");
    verify(groupHandler, never()).findGroupById("/company/e");
  }

  public void testGetNestedGroupsDanglingIdDroppedFromItsPage() throws Exception {
    startUserSession("root");
    mockGroup(PARENT_GROUP_ID);
    String[] ids = { "/company/e", "/company/b", "/company/d", "/company/a", "/company/c" };
    Set<NestedMembership> nestedMemberships = new LinkedHashSet<>();
    for (String id : ids) {
      if (!"/company/b".equals(id)) {
        mockGroup(id);
      }
      nestedMemberships.add(new NestedMembership(null, PARENT_GROUP_ID, null, id));
    }
    when(groupHandler.findGroupById("/company/b")).thenReturn(null);
    when(groupHandler.getNestedMemberships(PARENT_GROUP_ID)).thenReturn(nestedMemberships);

    ContainerResponse resp = launcher.service("GET",
                                              "/v1/groups/nested?groupId=" + PARENT_GROUP_ID + "&offset=1&limit=2&returnSize=true",
                                              "",
                                              null,
                                              null,
                                              null);

    assertEquals(200, resp.getStatus());
    @SuppressWarnings("unchecked")
    CollectionEntity<GroupRestEntity> collection = (CollectionEntity<GroupRestEntity>) resp.getEntity();
    // The total is the id count, not the number of resolved groups
    assertEquals(5, collection.getSize());
    // The page is shorter than the limit: the id that does not resolve is dropped from it
    assertEquals(1, collection.getEntities().size());
    assertEquals("/company/c", collection.getEntities().get(0).getId());
  }

  public void testGetNestedGroupsWithMembersCounts() throws Exception {
    startUserSession("root");
    mockNestedGroupsOfParent("/company/e", "/company/b", "/company/d", "/company/a", "/company/c");
    GroupMembersCountPlugin membersCountPlugin = registerMembersCountPlugin();
    when(membersCountPlugin.countMembers(any(), any())).thenReturn(Map.of("/company/b", 7L, "/company/d", 3L));

    List<GroupRestEntity> groups = getNestedGroups("&offset=1&limit=3&returnMembersCount=true");

    assertEquals(Arrays.asList("/company/b", "/company/c", "/company/d"), groups.stream().map(GroupRestEntity::getId).toList());
    assertEquals(Arrays.asList(7L, null, 3L),
                 groups.stream().map(group -> ((NestedGroupRestEntity) group).getMembersCount()).toList());
    verify(membersCountPlugin).countMembers(Arrays.asList("/company/b", "/company/c", "/company/d"),
                                            ConversationState.getCurrent().getIdentity());
  }

  public void testGetNestedGroupsCountsNoMembersUnlessAsked() throws Exception {
    startUserSession("root");
    mockNestedGroupsOfParent("/company/a");
    GroupMembersCountPlugin membersCountPlugin = registerMembersCountPlugin();

    List<GroupRestEntity> groups = getNestedGroups("");

    assertEquals(GroupRestEntity.class, groups.get(0).getClass());
    verify(membersCountPlugin, never()).countMembers(any(), any());
  }

  public void testGetNestedGroupsWithoutAMembersCounter() throws Exception {
    startUserSession("root");
    mockNestedGroupsOfParent("/company/a");

    List<GroupRestEntity> groups = getNestedGroups("&returnMembersCount=true");

    assertNull(((NestedGroupRestEntity) groups.get(0)).getMembersCount());
  }

  public void testGetNestedGroupsKeepsTheListWhenTheCountFails() throws Exception {
    startUserSession("root");
    mockNestedGroupsOfParent("/company/a");
    GroupMembersCountPlugin membersCountPlugin = registerMembersCountPlugin();
    when(membersCountPlugin.countMembers(any(), any())).thenThrow(new IllegalStateException("database down"));

    List<GroupRestEntity> groups = getNestedGroups("&returnMembersCount=true");

    assertEquals(1, groups.size());
    assertNull(((NestedGroupRestEntity) groups.get(0)).getMembersCount());
  }

  public void testGetNestedGroupsKeepsTheListWhenTheCounterCannotBeFound() throws Exception {
    startUserSession("root");
    mockNestedGroupsOfParent("/company/a");
    registerMembersCountPlugin();
    // With two counters, the container cannot tell which one to give
    getContainer().registerComponentInstance(SECOND_MEMBERS_COUNTER, mock(GroupMembersCountPlugin.class));

    List<GroupRestEntity> groups = getNestedGroups("&returnMembersCount=true");

    assertEquals(1, groups.size());
    assertNull(((NestedGroupRestEntity) groups.get(0)).getMembersCount());
  }

  public void testGetNestedGroupsReadsNoAnswerOfTheCounterAsNoCount() throws Exception {
    startUserSession("root");
    mockNestedGroupsOfParent("/company/a");
    GroupMembersCountPlugin membersCountPlugin = registerMembersCountPlugin();
    when(membersCountPlugin.countMembers(any(), any())).thenReturn(null);

    List<GroupRestEntity> groups = getNestedGroups("&returnMembersCount=true");

    assertEquals(1, groups.size());
    assertNull(((NestedGroupRestEntity) groups.get(0)).getMembersCount());
  }

  public void testGetNestedGroupsCountsNothingForAnEmptyPage() throws Exception {
    startUserSession("root");
    mockNestedGroupsOfParent("/company/a");
    GroupMembersCountPlugin membersCountPlugin = registerMembersCountPlugin();

    assertEquals(Collections.emptyList(), getNestedGroups("&offset=5&returnMembersCount=true"));
    verify(membersCountPlugin, never()).countMembers(any(), any());
  }

  private void mockNestedGroupsOfParent(String... groupIds) throws Exception {
    mockGroup(PARENT_GROUP_ID);
    Set<NestedMembership> nestedMemberships = new LinkedHashSet<>();
    for (String groupId : groupIds) {
      mockGroup(groupId);
      nestedMemberships.add(new NestedMembership(null, PARENT_GROUP_ID, null, groupId));
    }
    when(groupHandler.getNestedMemberships(PARENT_GROUP_ID)).thenReturn(nestedMemberships);
  }

  private GroupMembersCountPlugin registerMembersCountPlugin() {
    GroupMembersCountPlugin membersCountPlugin = mock(GroupMembersCountPlugin.class);
    getContainer().registerComponentInstance(GroupMembersCountPlugin.class.getName(), membersCountPlugin);
    return membersCountPlugin;
  }

  @SuppressWarnings("unchecked")
  private List<GroupRestEntity> getNestedGroups(String parameters) throws Exception {
    ContainerResponse resp = launcher.service("GET",
                                              "/v1/groups/nested?groupId=" + PARENT_GROUP_ID + parameters,
                                              "",
                                              null,
                                              null,
                                              null);
    assertEquals(200, resp.getStatus());
    return ((CollectionEntity<GroupRestEntity>) resp.getEntity()).getEntities();
  }

  private Group mockGroup(String groupId) throws Exception {
    Group group = mock(Group.class);
    when(group.getId()).thenReturn(groupId);
    when(groupHandler.findGroupById(groupId)).thenReturn(group);
    return group;
  }

  private void mockGroupSearch(Group... groups) throws Exception {
    ListAccess<Group> listAccess = new ListAccess<Group>() {
      public Group[] load(int index, int length) {
        return Arrays.copyOfRange(groups, index, Math.min(index + length, groups.length));
      }

      public int getSize() {
        return groups.length;
      }
    };
    when(groupSearchService.searchGroups("comp")).thenReturn(listAccess);
  }


  public void testCreateGroupRequiresConfirmedSession() throws Exception {
    startUserSession(ADMIN);
    ContainerResponse response = getResponse("POST", "/v1/groups", "{\"groupName\":\"\"}", unconfirmedContext(ADMIN));
    assertOtpRequired(response);
    response = getResponse("POST", "/v1/groups", "{\"groupName\":\"\"}", confirmedContext(ADMIN));
    assertEquals(400, response.getStatus());
    assertEquals("NAME:MANDATORY", response.getEntity());
    verify(groupHandler, never()).addChild(any(), any(), anyBoolean());
  }

  public void testUpdateGroupRequiresConfirmedSession() throws Exception {
    startUserSession(ADMIN);
    String body = "{\"id\":\"/unknown\",\"groupName\":\"unknown\"}";
    ContainerResponse response = getResponse("PUT", "/v1/groups", body, unconfirmedContext(ADMIN));
    assertOtpRequired(response);
    verify(groupHandler, never()).findGroupById(anyString());
    response = getResponse("PUT", "/v1/groups", body, confirmedContext(ADMIN));
    assertEquals(404, response.getStatus());
    verify(groupHandler, never()).updateGroup(any(), anyBoolean());
  }

  public void testDeleteGroupRequiresConfirmedSession() throws Exception {
    startUserSession(ADMIN);
    ContainerResponse response = launcher.service("DELETE", "/v1/groups?groupId=/unknown", "", null, null, unconfirmedContext(ADMIN));
    assertOtpRequired(response);
    verify(groupHandler, never()).findGroupById(anyString());
    response = launcher.service("DELETE", "/v1/groups?groupId=/unknown", "", null, null, confirmedContext(ADMIN));
    assertEquals(404, response.getStatus());
    verify(groupHandler, never()).removeGroup(any(), anyBoolean());
  }

  public void testDeleteGroupWithChildIsRefused() throws Exception {
    startUserSession(ADMIN);
    Group parent = mockGroup(PARENT_GROUP_ID);
    Group child = mockGroup(PARENT_GROUP_ID + "/child");
    when(groupHandler.findGroupById(PARENT_GROUP_ID)).thenReturn(parent);
    when(groupHandler.findGroups(parent)).thenReturn(Arrays.asList(child));

    ContainerResponse response = launcher.service("DELETE",
                                                  "/v1/groups?groupId=" + PARENT_GROUP_ID,
                                                  "",
                                                  null,
                                                  null,
                                                  confirmedContext(ADMIN));

    assertEquals(400, response.getStatus());
    assertEquals("GroupHasChildren", response.getEntity());
    verify(groupHandler, never()).removeGroup(any(), anyBoolean());
  }

  public void testDeleteGroupWithoutChildRemovesIt() throws Exception {
    startUserSession(ADMIN);
    Group group = mockGroup(PARENT_GROUP_ID);
    when(groupHandler.findGroups(group)).thenReturn(Collections.emptyList());

    ContainerResponse response = launcher.service("DELETE",
                                                  "/v1/groups?groupId=" + PARENT_GROUP_ID,
                                                  "",
                                                  null,
                                                  null,
                                                  confirmedContext(ADMIN));

    assertEquals(204, response.getStatus());
    verify(groupHandler).removeGroup(group, true);
  }

  public void testCreateMembershipRequiresConfirmedSessionAfterPermissionCheck() throws Exception {
    startUserSession(ADMIN);
    String body = "{\"groupId\":\"" + PARENT_GROUP_ID + "\",\"membershipType\":\"member\"}";

    // Not allowed on the group: today's answer, without the confirmation code
    ContainerResponse response = getResponse("POST", "/v1/groups/memberships", body, unconfirmedContext(ADMIN));
    assertEquals(403, response.getStatus());
    assertNotEquals(UserAccountConfirmation.OTP_REQUIRED, response.getEntity());

    when(userACL.isAdministrator(any())).thenReturn(true);
    response = getResponse("POST", "/v1/groups/memberships", body, unconfirmedContext(ADMIN));
    assertOtpRequired(response);
    verify(membershipHandler, never()).findMembership(any());

    response = getResponse("POST", "/v1/groups/memberships", body, confirmedContext(ADMIN));
    assertEquals(400, response.getStatus());
    assertEquals("USER:MANDATORY", response.getEntity());
    verify(membershipHandler, never()).linkMembership(any(), any(), any(), anyBoolean());
  }

  public void testCreateMultipleMembershipsRequiresConfirmedSession() throws Exception {
    startUserSession(ADMIN);
    String body = "[{\"groupId\":\"\"}]";
    ContainerResponse response = getResponse("POST", "/v1/groups/memberships/bulk", body, unconfirmedContext(ADMIN));
    assertOtpRequired(response);
    response = getResponse("POST", "/v1/groups/memberships/bulk", body, confirmedContext(ADMIN));
    assertEquals(400, response.getStatus());
    assertEquals("GROUP_ID:MANDATORY", response.getEntity());
    verify(membershipHandler, never()).linkMembership(any(), any(), any(), anyBoolean());
  }

  public void testUpdateMembershipRequiresConfirmedSession() throws Exception {
    startUserSession(ADMIN);
    String body = "{\"groupId\":\"" + PARENT_GROUP_ID + "\"}";
    ContainerResponse response = getResponse("PUT", "/v1/groups/memberships", body, unconfirmedContext(ADMIN));
    assertOtpRequired(response);
    response = getResponse("PUT", "/v1/groups/memberships", body, confirmedContext(ADMIN));
    assertEquals(400, response.getStatus());
    verify(membershipHandler, never()).findMembership(any());
    verify(membershipHandler, never()).removeMembership(any(), anyBoolean());
  }

  public void testDeleteMembershipRequiresConfirmedSessionAfterPermissionCheck() throws Exception {
    startUserSession(ADMIN);
    String path = "/v1/groups/memberships?membershipId=member:john:" + PARENT_GROUP_ID;

    ContainerResponse response = launcher.service("DELETE", path, "", null, null, unconfirmedContext(ADMIN));
    assertEquals(403, response.getStatus());
    assertNotEquals(UserAccountConfirmation.OTP_REQUIRED, response.getEntity());

    when(userACL.isAdministrator(any())).thenReturn(true);
    response = launcher.service("DELETE", path, "", null, null, unconfirmedContext(ADMIN));
    assertOtpRequired(response);
    verify(membershipHandler, never()).findMembership(any());

    response = launcher.service("DELETE", path, "", null, null, confirmedContext(ADMIN));
    assertEquals(404, response.getStatus());
    verify(membershipHandler, never()).removeMembership(any(), anyBoolean());
  }

  private void assertOtpRequired(ContainerResponse response) {
    assertEquals(403, response.getStatus());
    assertEquals(UserAccountConfirmation.OTP_REQUIRED, response.getEntity());
  }

}
