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
package org.exoplatform.services.organization;

import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;

import java.util.List;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.Mock;
import org.mockito.junit.MockitoJUnitRunner;

import org.exoplatform.container.xml.InitParams;
import org.exoplatform.container.xml.ObjectParameter;
import org.exoplatform.services.organization.idm.UserImpl;
import org.exoplatform.services.organization.impl.NewUserConfig;
import org.exoplatform.services.organization.plugin.NewUserEventListener;

/**
 * The profile and the default memberships are written when a user is created,
 * and nothing is when an existing user is saved
 */
@RunWith(MockitoJUnitRunner.class)
public class TestNewUserEventListener {

  private static final String   GROUP_ID        = "/platform/users";

  private static final String   MEMBERSHIP_TYPE = "member";

  private final User            user            = new UserImpl("jdoe");

  private final NewUserConfig   config          = new NewUserConfig();

  @Mock
  private OrganizationService   organizationService;

  @Mock
  private UserProfileHandler    profileHandler;

  @Mock
  private GroupHandler          groupHandler;

  @Mock
  private MembershipTypeHandler membershipTypeHandler;

  @Mock
  private MembershipHandler     membershipHandler;

  @Mock
  private UserProfile           profile;

  @Mock
  private Group                 group;

  @Mock
  private MembershipType        membershipType;

  private NewUserEventListener  listener;

  @Before
  @SuppressWarnings("unchecked")
  public void setUp() throws Exception {
    NewUserConfig.JoinGroup joinGroup = new NewUserConfig.JoinGroup();
    joinGroup.setGroupId(GROUP_ID);
    joinGroup.setMembership(MEMBERSHIP_TYPE);
    ((List<Object>) config.getGroup()).add(joinGroup);
    ObjectParameter parameter = new ObjectParameter();
    parameter.setName("configuration");
    parameter.setObject(config);
    InitParams params = new InitParams();
    params.addParam(parameter);
    listener = new NewUserEventListener(organizationService, params);
    // Every handler answers in every test, so that a write no test expects
    // reaches the handler that is verified
    lenient().when(organizationService.getUserProfileHandler()).thenReturn(profileHandler);
    lenient().when(organizationService.getGroupHandler()).thenReturn(groupHandler);
    lenient().when(organizationService.getMembershipTypeHandler()).thenReturn(membershipTypeHandler);
    lenient().when(organizationService.getMembershipHandler()).thenReturn(membershipHandler);
    lenient().when(profileHandler.createUserProfileInstance("jdoe")).thenReturn(profile);
    lenient().when(groupHandler.findGroupById(GROUP_ID)).thenReturn(group);
    lenient().when(membershipTypeHandler.findMembershipType(MEMBERSHIP_TYPE)).thenReturn(membershipType);
  }

  @Test
  public void testANewUserGetsItsProfileAndItsDefaultMemberships() throws Exception {
    listener.postSave(user, true);

    verify(profileHandler).saveUserProfile(profile, false);
    verify(membershipHandler).linkMembership(user, group, membershipType, true);
  }

  @Test
  public void testANewUserTheConfigurationIgnoresGetsItsProfileOnly() throws Exception {
    config.setIgnoredUser("jdoe");

    listener.postSave(user, true);

    verify(profileHandler).saveUserProfile(profile, false);
    verifyNoInteractions(membershipHandler);
  }

  @Test
  public void testAnExistingUserIsLeftAsSaved() throws Exception {
    listener.postSave(user, false);

    verifyNoInteractions(profileHandler);
    verifyNoInteractions(membershipHandler);
  }

}
