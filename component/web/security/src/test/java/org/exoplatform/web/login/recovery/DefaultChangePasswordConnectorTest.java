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
package org.exoplatform.web.login.recovery;

import org.exoplatform.account.setup.web.AccountSetupService;
import org.exoplatform.container.xml.InitParams;
import org.exoplatform.container.xml.ValueParam;
import org.exoplatform.services.organization.OrganizationService;
import org.exoplatform.services.organization.User;
import org.exoplatform.services.organization.UserStatus;
import org.exoplatform.services.organization.idm.PicketLinkIDMService;
import org.exoplatform.services.organization.idm.UserDAOImpl;
import org.exoplatform.services.organization.idm.UserImpl;
import org.exoplatform.services.organization.idm.externalstore.PicketLinkIDMExternalStoreService;
import org.exoplatform.web.security.security.CookieTokenService;
import org.junit.Assert;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.Mockito;
import org.mockito.junit.MockitoJUnitRunner;

import static org.junit.Assert.assertThrows;
import static org.mockito.ArgumentMatchers.any;

@RunWith(MockitoJUnitRunner.class)
public class DefaultChangePasswordConnectorTest {
  
  @Mock
  OrganizationService               organizationService;

  @Mock
  CookieTokenService                cookieTokenService;
  @Mock
  PicketLinkIDMService picketLinkIDMService;
  @Mock
  PicketLinkIDMExternalStoreService picketLinkIDMExternalStoreService;
  
  @Test
  public void testChangePasswordFromInternalStore() throws Exception {
    User userTest = new UserImpl("utest");
    userTest.setFirstName("User");
    userTest.setLastName("Test");
    userTest.setEmail("user.test@acme.com");
    userTest.setPassword("P@ssword123");
    userTest.setOriginatingStore(OrganizationService.INTERNAL_STORE);
    
    UserDAOImpl userHandler = Mockito.mock(UserDAOImpl.class);
    Mockito.when(userHandler.findUserByName(userTest.getUserName(), UserStatus.ANY)).thenReturn(userTest);
    Mockito.when(organizationService.getUserHandler()).thenReturn(userHandler);
    InitParams initParams = new InitParams();

    Mockito.doNothing().when(cookieTokenService).deleteTokensByUsernameAndType(any(), any());
  
    DefaultChangePasswordConnector defaultChangePasswordConnector =
                                                                  new DefaultChangePasswordConnector(initParams,
                                                                                                     organizationService,
                                                                                                     cookieTokenService);
    
    String newPassword="newPassword";
    defaultChangePasswordConnector.changePassword(userTest.getUserName(),newPassword);
  
    ArgumentCaptor<User> argument = ArgumentCaptor.forClass(User.class);
    Mockito.verify(userHandler).saveUser(argument.capture(),Mockito.anyBoolean());
    Assert.assertEquals(newPassword, argument.getValue().getPassword());
  
    Mockito.verify(userHandler, Mockito.times(1)).saveUser(any(), Mockito.anyBoolean());
    Mockito.verify(cookieTokenService, Mockito.times(1)).deleteTokensByUsernameAndType("utest", "");
    Mockito.verify(cookieTokenService, Mockito.times(1)).deleteTokensByUsernameAndType("utest", CookieTokenService.ONBOARD_TOKEN);

  }
  
  /**
   * Once the password is saved, a deletion of tokens that fails is logged and
   * does not fail the change: a connector that throws stored nothing, which is
   * what its callers rely on to end the user's sessions
   */
  @Test
  public void testATokenDeletionFailureAfterThePasswordIsSavedDoesNotFailTheChange() throws Exception {
    UserDAOImpl userHandler = internalUserHandler();
    Mockito.doThrow(new IllegalStateException("token store down"))
           .when(cookieTokenService)
           .deleteTokensByUsernameAndType("utest", "");

    connector().changePassword("utest", "newPassword");

    ArgumentCaptor<User> saved = ArgumentCaptor.forClass(User.class);
    Mockito.verify(userHandler, Mockito.times(1)).saveUser(saved.capture(), Mockito.anyBoolean());
    Assert.assertEquals("newPassword", saved.getValue().getPassword());
    // The other deletion is attempted all the same
    Mockito.verify(cookieTokenService, Mockito.times(1)).deleteTokensByUsernameAndType("utest", CookieTokenService.ONBOARD_TOKEN);
  }

  @Test
  public void testAnOnboardingLinkDeletionFailureAfterThePasswordIsSavedDoesNotFailTheChange() throws Exception {
    UserDAOImpl userHandler = internalUserHandler();
    Mockito.doThrow(new IllegalStateException("token store down"))
           .when(cookieTokenService)
           .deleteTokensByUsernameAndType("utest", CookieTokenService.ONBOARD_TOKEN);

    connector().changePassword("utest", "newPassword");

    Mockito.verify(userHandler, Mockito.times(1)).saveUser(any(), Mockito.anyBoolean());
    Mockito.verify(cookieTokenService, Mockito.times(1)).deleteTokensByUsernameAndType("utest", "");
  }

  /**
   * A password that cannot be saved is thrown, and no token is deleted
   */
  @Test
  public void testAFailureToSaveThePasswordIsThrownAndNoTokenIsDeleted() throws Exception {
    UserDAOImpl userHandler = internalUserHandler();
    IllegalStateException failure = new IllegalStateException("IDM down");
    Mockito.doThrow(failure).when(userHandler).saveUser(any(), Mockito.anyBoolean());

    Exception thrown = Assert.assertThrows(Exception.class, () -> connector().changePassword("utest", "newPassword"));

    Assert.assertSame(failure, thrown);
    Mockito.verify(cookieTokenService, Mockito.never()).deleteTokensByUsernameAndType(any(), any());
  }

  @Test
  public void testChangePasswordFromExternalStoreAndNotAllowed() throws Exception {
    User userTest = new UserImpl("utest");
    userTest.setFirstName("User");
    userTest.setLastName("Test");
    userTest.setEmail("user.test@acme.com");
    userTest.setPassword("P@ssword123");
    userTest.setOriginatingStore(OrganizationService.EXTERNAL_STORE);
    
    UserDAOImpl userHandler = Mockito.mock(UserDAOImpl.class);
    Mockito.when(userHandler.findUserByName(userTest.getUserName(), UserStatus.ANY)).thenReturn(userTest);
    Mockito.when(organizationService.getUserHandler()).thenReturn(userHandler);

    InitParams initParams = new InitParams();
    ValueParam valueParam = new ValueParam();
    valueParam.setName("allowChangeExternalPassword");
    valueParam.setValue("false");
    initParams.addParameter(valueParam);
  
    DefaultChangePasswordConnector defaultChangePasswordConnector = new DefaultChangePasswordConnector(initParams,
                                                                                                       organizationService,
                                                                                                       cookieTokenService);
    String newPassword="newPassword";
    try {
      defaultChangePasswordConnector.changePassword(userTest.getUserName(), newPassword);
    } catch (Exception e) {
    
    }
  
    //if user is from external store and change password is not allowed for external store
    // we should not save his password
    Mockito.verify(userHandler, Mockito.times(0)).saveUser(any(), Mockito.anyBoolean());
    Mockito.verify(cookieTokenService, Mockito.times(0)).deleteTokensByUsernameAndType("utest", "");
  }

  private UserDAOImpl internalUserHandler() throws Exception {
    User user = new UserImpl("utest");
    user.setOriginatingStore(OrganizationService.INTERNAL_STORE);
    UserDAOImpl userHandler = Mockito.mock(UserDAOImpl.class);
    Mockito.when(userHandler.findUserByName("utest", UserStatus.ANY)).thenReturn(user);
    Mockito.when(organizationService.getUserHandler()).thenReturn(userHandler);
    return userHandler;
  }

  private DefaultChangePasswordConnector connector() {
    return new DefaultChangePasswordConnector(new InitParams(), organizationService, cookieTokenService);
  }

  @Test
  public void testChangingRootPasswordClearsTheChangeRequirement() throws Exception {
    User root = new UserImpl("root");
    root.setOriginatingStore(OrganizationService.INTERNAL_STORE);
    UserDAOImpl userHandler = Mockito.mock(UserDAOImpl.class);
    Mockito.when(userHandler.findUserByName("root", UserStatus.ANY)).thenReturn(root);
    Mockito.when(organizationService.getUserHandler()).thenReturn(userHandler);
    AccountSetupService accountSetupService =
        Mockito.mock(AccountSetupService.class);
    DefaultChangePasswordConnector connector =
        new DefaultChangePasswordConnector(new InitParams(), organizationService, cookieTokenService) {
          @Override
          protected AccountSetupService getAccountSetupService() {
            return accountSetupService;
          }
        };

    connector.changePassword("root", "newPassword");

    Mockito.verify(accountSetupService).rootPasswordChanged("newPassword");
    Mockito.verify(cookieTokenService).deleteTokensByUsernameAndType("root", CookieTokenService.FORGOT_PASSWORD_TOKEN);
  }

  @Test
  public void testChangingRootPasswordSucceedsEvenIfClearingTheRequirementFails() throws Exception {
    User root = new UserImpl("root");
    root.setOriginatingStore(OrganizationService.INTERNAL_STORE);
    UserDAOImpl userHandler = Mockito.mock(UserDAOImpl.class);
    Mockito.when(userHandler.findUserByName("root", UserStatus.ANY)).thenReturn(root);
    Mockito.when(organizationService.getUserHandler()).thenReturn(userHandler);
    AccountSetupService accountSetupService =
        Mockito.mock(AccountSetupService.class);
    Mockito.doThrow(new IllegalStateException("store down")).when(accountSetupService).rootPasswordChanged(Mockito.anyString());
    DefaultChangePasswordConnector connector =
        new DefaultChangePasswordConnector(new InitParams(), organizationService, cookieTokenService) {
          @Override
          protected AccountSetupService getAccountSetupService() {
            return accountSetupService;
          }
        };

    connector.changePassword("root", "newPassword");

    Mockito.verify(userHandler).saveUser(root, true);
  }

  @Test
  public void testChangingAnotherPasswordDoesNotTouchTheRequirement() throws Exception {
    User john = new UserImpl("john");
    john.setOriginatingStore(OrganizationService.INTERNAL_STORE);
    UserDAOImpl userHandler = Mockito.mock(UserDAOImpl.class);
    Mockito.when(userHandler.findUserByName("john", UserStatus.ANY)).thenReturn(john);
    Mockito.when(organizationService.getUserHandler()).thenReturn(userHandler);
    AccountSetupService accountSetupService =
        Mockito.mock(AccountSetupService.class);
    DefaultChangePasswordConnector connector =
        new DefaultChangePasswordConnector(new InitParams(), organizationService, cookieTokenService) {
          @Override
          protected AccountSetupService getAccountSetupService() {
            return accountSetupService;
          }
        };

    connector.changePassword("john", "newPassword");

    Mockito.verifyNoInteractions(accountSetupService);
  }

  @Test
  public void testChangingRootPasswordToTheCurrentGeneratedOneIsRefused() throws Exception {
    User root = new UserImpl("root");
    root.setOriginatingStore(OrganizationService.INTERNAL_STORE);
    UserDAOImpl userHandler = Mockito.mock(UserDAOImpl.class);
    Mockito.when(userHandler.findUserByName("root", UserStatus.ANY)).thenReturn(root);
    Mockito.when(organizationService.getUserHandler()).thenReturn(userHandler);
    AccountSetupService accountSetupService = Mockito.mock(AccountSetupService.class);
    Mockito.when(accountSetupService.isRootPasswordChangeRequired()).thenReturn(true);
    Mockito.when(accountSetupService.isRootPassword("generated")).thenReturn(true);
    DefaultChangePasswordConnector connector =
        new DefaultChangePasswordConnector(new InitParams(), organizationService, cookieTokenService) {
          @Override
          protected AccountSetupService getAccountSetupService() {
            return accountSetupService;
          }
        };

    assertThrows("the generated password typed again must be refused",
                 IllegalArgumentException.class,
                 () -> connector.changePassword("root", "generated"));

    Mockito.verify(userHandler, Mockito.never()).saveUser(any(), Mockito.anyBoolean());
    Mockito.verify(accountSetupService, Mockito.never()).rootPasswordChanged(Mockito.anyString());
  }
}
