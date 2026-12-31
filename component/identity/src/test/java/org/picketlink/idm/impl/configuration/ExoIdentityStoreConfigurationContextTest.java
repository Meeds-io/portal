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
package org.picketlink.idm.impl.configuration;

import static org.junit.Assert.assertEquals;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.util.ArrayList;
import java.util.List;

import org.junit.After;
import org.junit.Test;
import org.picketlink.idm.spi.configuration.IdentityStoreConfigurationContext;
import org.picketlink.idm.spi.configuration.metadata.IdentityObjectAttributeMetaData;
import org.picketlink.idm.spi.configuration.metadata.IdentityObjectTypeMetaData;

import org.exoplatform.commons.utils.PropertyManager;

public class ExoIdentityStoreConfigurationContextTest {

  private static final String STREET_MAPPING = "exo.ldap.users.attributes.street.mapping";

  @After
  public void tearDown() {
    System.clearProperty(ExoIdentityStoreConfigurationContext.LDAP_USERS_ATTRIBUTES_NAMES_PROP);
    System.clearProperty(STREET_MAPPING);
    PropertyManager.refresh();
  }

  @Test
  public void customAttributeNamesAreTrimmedAndBlankOnesIgnored() {
    PropertyManager.setProperty(ExoIdentityStoreConfigurationContext.LDAP_USERS_ATTRIBUTES_NAMES_PROP,
                                " title , street,, ");
    PropertyManager.setProperty(STREET_MAPPING, "streetAddress");

    IdentityObjectTypeMetaData userType = mock(IdentityObjectTypeMetaData.class);
    when(userType.getName()).thenReturn("USER");

    ExoIdentityStoreConfigurationContext context =
                                                 new ExoIdentityStoreConfigurationContext(mock(IdentityStoreConfigurationContext.class));
    List<IdentityObjectAttributeMetaData> attributes = context.enrichAttributes(userType);

    assertEquals(List.of("title", "street"), attributes.stream().map(IdentityObjectAttributeMetaData::getName).toList());
    assertEquals("streetAddress", attributes.get(1).getStoreMapping());
  }

  @Test
  public void paddedCustomNameDoesNotRedeclareAnAttribute() {
    PropertyManager.setProperty(ExoIdentityStoreConfigurationContext.LDAP_USERS_ATTRIBUTES_NAMES_PROP, "title, email, title");

    IdentityObjectAttributeMetaData email = mock(IdentityObjectAttributeMetaData.class);
    when(email.getName()).thenReturn("email");
    IdentityObjectTypeMetaData userType = mock(IdentityObjectTypeMetaData.class);
    when(userType.getName()).thenReturn("USER");
    when(userType.getAttributes()).thenReturn(new ArrayList<>(List.of(email)));

    ExoIdentityStoreConfigurationContext context =
                                                 new ExoIdentityStoreConfigurationContext(mock(IdentityStoreConfigurationContext.class));

    assertEquals(List.of("email", "title"),
                 context.enrichAttributes(userType).stream().map(IdentityObjectAttributeMetaData::getName).toList());
  }

  @Test
  public void unpaddedCustomNameStillRedeclaresAnAttribute() {
    PropertyManager.setProperty(ExoIdentityStoreConfigurationContext.LDAP_USERS_ATTRIBUTES_NAMES_PROP, "email");

    IdentityObjectAttributeMetaData email = mock(IdentityObjectAttributeMetaData.class);
    when(email.getName()).thenReturn("email");
    IdentityObjectTypeMetaData userType = mock(IdentityObjectTypeMetaData.class);
    when(userType.getName()).thenReturn("USER");
    when(userType.getAttributes()).thenReturn(new ArrayList<>(List.of(email)));

    ExoIdentityStoreConfigurationContext context =
                                                 new ExoIdentityStoreConfigurationContext(mock(IdentityStoreConfigurationContext.class));

    assertEquals(List.of("email", "email"),
                 context.enrichAttributes(userType).stream().map(IdentityObjectAttributeMetaData::getName).toList());
  }
}
