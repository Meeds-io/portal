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

import static org.junit.Assert.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;
import org.mockito.Mock;
import org.mockito.junit.MockitoJUnitRunner;
import org.picketlink.idm.api.IdentitySession;
import org.picketlink.idm.api.PersistenceManager;

import org.exoplatform.services.organization.idm.Config;
import org.exoplatform.services.organization.idm.PicketLinkIDMOrganizationServiceImpl;
import org.exoplatform.services.organization.idm.PicketLinkIDMService;
import org.exoplatform.services.organization.idm.UserDAOImpl;
import org.exoplatform.services.organization.idm.UserImpl;

import org.gatein.portal.idm.impl.store.attribute.ExtendedAttributeManager;

/**
 * The action a sign-in hands to the password check ends the identity
 * transaction of the request and opens a new one, and opens none when no
 * transaction is active
 */
@RunWith(MockitoJUnitRunner.class)
public class TestUserDAOImplSignIn {

  @Mock
  private PicketLinkIDMOrganizationServiceImpl orgService;

  @Mock
  private PicketLinkIDMService                 idmService;

  @Mock
  private IdentitySession                      session;

  @Mock
  private PersistenceManager                   persistenceManager;

  @Mock
  private ExtendedAttributeManager             attributeManager;

  @Mock
  private Config                               config;

  @Test
  public void testActiveTransactionEndedThenANewOneStarted() throws Exception {
    Runnable action = beforeHashing();
    when(orgService.isStarted(isNull())).thenReturn(true);

    action.run();

    InOrder inOrder = inOrder(orgService);
    inOrder.verify(orgService).endRequest(isNull());
    inOrder.verify(orgService).startRequest(isNull());
  }

  @Test
  public void testNoTransactionOpenedWhenNoneIsActive() throws Exception {
    Runnable action = beforeHashing();
    when(orgService.isStarted(isNull())).thenReturn(false);

    action.run();

    verify(orgService, never()).endRequest(any());
    verify(orgService, never()).startRequest(any());
  }

  private Runnable beforeHashing() throws Exception {
    org.picketlink.idm.api.User idmUser = mock(org.picketlink.idm.api.User.class);
    when(orgService.getConfiguration()).thenReturn(config);
    when(idmService.getIdentitySession()).thenReturn(session);
    when(session.getPersistenceManager()).thenReturn(persistenceManager);
    when(persistenceManager.findUser("jdoe")).thenReturn(idmUser);
    when(idmService.getExtendedAttributeManager()).thenReturn(attributeManager);
    ArgumentCaptor<Runnable> action = ArgumentCaptor.forClass(Runnable.class);
    when(attributeManager.validatePassword(eq(idmUser), eq("secret"), action.capture())).thenReturn(true);

    assertTrue(new UserDAOImpl(orgService, idmService).authenticateDB(new UserImpl("jdoe"), "secret"));

    return action.getValue();
  }
}
