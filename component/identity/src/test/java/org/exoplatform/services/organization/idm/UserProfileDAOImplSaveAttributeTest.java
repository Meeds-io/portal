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
package org.exoplatform.services.organization.idm;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.MockitoJUnitRunner;
import org.picketlink.idm.api.Attribute;
import org.picketlink.idm.api.AttributesManager;
import org.picketlink.idm.api.IdentitySession;

import org.exoplatform.services.organization.User;
import org.exoplatform.services.organization.UserHandler;
import org.exoplatform.services.organization.UserStatus;

@RunWith(MockitoJUnitRunner.class)
public class UserProfileDAOImplSaveAttributeTest {

  @Mock
  private PicketLinkIDMOrganizationServiceImpl orgService;

  @Mock
  private PicketLinkIDMService                 idmService;

  @Mock
  private IdentitySession                      identitySession;

  @Mock
  private AttributesManager                    attributesManager;

  @Mock
  private UserHandler                          userHandler;

  @Mock
  private User                                 user;

  private UserProfileDAOImpl                   userProfileDAO;

  @Before
  public void setup() throws Exception {
    lenient().when(idmService.getIdentitySession()).thenReturn(identitySession);
    lenient().when(identitySession.getAttributesManager()).thenReturn(attributesManager);
    lenient().when(orgService.getUserHandler()).thenReturn(userHandler);
    lenient().when(userHandler.findUserByName("john", UserStatus.ANY)).thenReturn(user);
    lenient().when(user.getUserName()).thenReturn("john");
    userProfileDAO = new UserProfileDAOImpl(orgService, idmService);
  }

  /**
   * The store is given the one attribute, and the profile is never read: a
   * write that read the profile and saved it back would carry every other
   * attribute as read.
   */
  @Test
  public void testSaveAttributeGivesTheStoreThatAttributeOnlyAndReadsNoProfile() throws Exception {
    userProfileDAO.saveAttribute("john", UserProfileAttributeWriter.USER_LANGUAGE_ATTRIBUTE, "fr");

    ArgumentCaptor<Attribute[]> attributes = ArgumentCaptor.forClass(Attribute[].class);
    verify(attributesManager).updateAttributes(eq("john"), attributes.capture());
    assertEquals(1, attributes.getValue().length);
    assertEquals("user.language", attributes.getValue()[0].getName());
    assertEquals("fr", attributes.getValue()[0].getValue());
    verify(attributesManager, never()).getAttributes(anyString());
    verify(orgService).flush();
  }

  @Test
  public void testSaveAttributeWritesTheTimeZoneAlone() throws Exception {
    userProfileDAO.saveAttribute("john", UserProfileAttributeWriter.USER_TIME_ZONE_ATTRIBUTE, "Europe/Paris");

    ArgumentCaptor<Attribute[]> attributes = ArgumentCaptor.forClass(Attribute[].class);
    verify(attributesManager).updateAttributes(eq("john"), attributes.capture());
    assertEquals(1, attributes.getValue().length);
    assertEquals("user.timeZone", attributes.getValue()[0].getName());
    assertEquals("Europe/Paris", attributes.getValue()[0].getValue());
  }

  @Test
  public void testSaveAttributeClearsAnEmptyValue() throws Exception {
    userProfileDAO.saveAttribute("john", UserProfileAttributeWriter.USER_LANGUAGE_ATTRIBUTE, "");

    ArgumentCaptor<Attribute[]> attributes = ArgumentCaptor.forClass(Attribute[].class);
    verify(attributesManager).updateAttributes(eq("john"), attributes.capture());
    assertNull(attributes.getValue()[0].getValue());
  }

  @Test
  public void testSaveAttributeRefusesAnyOtherAttribute() {
    assertThrows(IllegalArgumentException.class, () -> userProfileDAO.saveAttribute("john", "user.name.given", "John"));
    verifyNoInteractions(attributesManager);
  }

  @Test
  public void testSaveAttributeRefusesAUserThatDoesNotExist() throws Exception {
    assertThrows(Exception.class,
                 () -> userProfileDAO.saveAttribute("jack", UserProfileAttributeWriter.USER_LANGUAGE_ATTRIBUTE, "fr"));
    verify(attributesManager, never()).updateAttributes(anyString(), any(Attribute[].class));
  }

}
