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
package org.exoplatform.services.organization.auth;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertThrows;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

import javax.security.auth.login.LoginException;

import org.junit.Before;
import org.junit.Test;

import org.exoplatform.services.listener.ListenerService;
import org.exoplatform.services.organization.DisabledUserException;
import org.exoplatform.services.organization.OrganizationService;
import org.exoplatform.services.organization.User;
import org.exoplatform.services.organization.UserHandler;
import org.exoplatform.services.organization.plugin.SecurityCheckAuthenticationPlugin;
import org.exoplatform.services.security.Credential;
import org.exoplatform.services.security.PasswordCredential;
import org.exoplatform.services.security.UsernameCredential;

/**
 * What each security check plugin is told once its check passed: the result of
 * the login, or that the login ended without one.
 */
public class OrganizationAuthenticatorSecurityCheckTest {

  private static final String          USERNAME = "john";

  private static final String          PASSWORD = "secret";

  private final List<String>           calls    = new CopyOnWriteArrayList<>();

  private UserHandler                  userHandler;

  private OrganizationAuthenticatorImpl authenticator;

  @Before
  public void setUp() throws Exception {
    OrganizationService organizationService = mock(OrganizationService.class);
    userHandler = mock(UserHandler.class);
    User user = mock(User.class);
    when(user.getUserName()).thenReturn(USERNAME);
    when(organizationService.getUserHandler()).thenReturn(userHandler);
    when(userHandler.findUserByName(USERNAME)).thenReturn(user);
    authenticator = new OrganizationAuthenticatorImpl(organizationService, mock(ListenerService.class));
  }

  @Test
  public void aLaterCheckThatRefusesTheLoginEndsTheChecksPassedBeforeIt() throws Exception {
    authenticator.addSecurityCheckAuthenticatorPlugin(new RecordingPlugin("first", null));
    authenticator.addSecurityCheckAuthenticatorPlugin(new RecordingPlugin("second", new DisabledUserException(USERNAME)));
    authenticator.addSecurityCheckAuthenticatorPlugin(new RecordingPlugin("third", null));

    assertThrows(LoginException.class, this::login);

    assertEquals(List.of("first.doCheck", "second.doCheck", "first.onCheckAborted:" + USERNAME), calls);
  }

  @Test
  public void anErrorOfThePasswordCheckEndsEveryCheckPassed() throws Exception {
    IllegalStateException error = new IllegalStateException("store unavailable");
    when(userHandler.authenticate(USERNAME, PASSWORD)).thenThrow(error);
    authenticator.addSecurityCheckAuthenticatorPlugin(new RecordingPlugin("first", null));
    authenticator.addSecurityCheckAuthenticatorPlugin(new RecordingPlugin("second", null));

    assertSame(error, assertThrows(IllegalStateException.class, this::login));

    assertEquals(List.of("first.doCheck",
                         "second.doCheck",
                         "first.onCheckAborted:" + USERNAME,
                         "second.onCheckAborted:" + USERNAME),
                 calls);
  }

  @Test
  public void aFailedLoginIsReportedToEveryPluginAndEndsNoCheck() throws Exception {
    when(userHandler.authenticate(USERNAME, PASSWORD)).thenReturn(false);
    authenticator.addSecurityCheckAuthenticatorPlugin(new RecordingPlugin("first", null));
    authenticator.addSecurityCheckAuthenticatorPlugin(new RecordingPlugin("second", null));

    assertThrows(LoginException.class, this::login);

    assertEquals(List.of("first.doCheck",
                         "second.doCheck",
                         "first.onCheckFail:" + USERNAME,
                         "second.onCheckFail:" + USERNAME),
                 calls);
  }

  @Test
  public void anErrorWhileReportingTheResultToOnePluginEndsTheChecksOfThePluginsAfterIt() throws Exception {
    IllegalStateException error = new IllegalStateException("cannot count");
    when(userHandler.authenticate(USERNAME, PASSWORD)).thenReturn(false);
    authenticator.addSecurityCheckAuthenticatorPlugin(new RecordingPlugin("first", null) {
      @Override
      public void onCheckFail(String userName) {
        super.onCheckFail(userName);
        throw error;
      }
    });
    authenticator.addSecurityCheckAuthenticatorPlugin(new RecordingPlugin("second", null));

    assertSame(error, assertThrows(IllegalStateException.class, this::login));

    assertEquals(List.of("first.doCheck",
                         "second.doCheck",
                         "first.onCheckFail:" + USERNAME,
                         "second.onCheckAborted:" + USERNAME),
                 calls);
  }

  @Test
  public void aSuccessfulLoginIsReportedToEveryPluginAndEndsNoCheck() throws Exception {
    when(userHandler.authenticate(USERNAME, PASSWORD)).thenReturn(true);
    authenticator.addSecurityCheckAuthenticatorPlugin(new RecordingPlugin("first", null));
    authenticator.addSecurityCheckAuthenticatorPlugin(new RecordingPlugin("second", null));

    assertEquals(USERNAME, login());

    assertEquals(List.of("first.doCheck",
                         "second.doCheck",
                         "first.onCheckSuccess:" + USERNAME,
                         "second.onCheckSuccess:" + USERNAME),
                 calls);
  }

  @Test
  public void anErrorWhileEndingOneCheckNeitherSkipsTheOthersNorReplacesTheRefusal() throws Exception {
    authenticator.addSecurityCheckAuthenticatorPlugin(new RecordingPlugin("first", null) {
      @Override
      public void onCheckAborted(String userName) {
        super.onCheckAborted(userName);
        throw new IllegalStateException("cannot end");
      }
    });
    authenticator.addSecurityCheckAuthenticatorPlugin(new RecordingPlugin("second", null));
    authenticator.addSecurityCheckAuthenticatorPlugin(new RecordingPlugin("third", new DisabledUserException(USERNAME)));

    assertThrows(LoginException.class, this::login);

    assertEquals(List.of("first.doCheck",
                         "second.doCheck",
                         "third.doCheck",
                         "first.onCheckAborted:" + USERNAME,
                         "second.onCheckAborted:" + USERNAME),
                 calls);
  }

  private String login() throws Exception {
    return authenticator.validateUser(new Credential[] { new UsernameCredential(USERNAME), new PasswordCredential(PASSWORD) });
  }

  private class RecordingPlugin extends SecurityCheckAuthenticationPlugin {

    private final String    name;

    private final Exception refusal;

    RecordingPlugin(String name, Exception refusal) {
      this.name = name;
      this.refusal = refusal;
    }

    @Override
    public void doCheck(User user) throws Exception {
      calls.add(name + ".doCheck");
      if (refusal != null) {
        throw refusal;
      }
    }

    @Override
    public void onCheckFail(String userName) {
      calls.add(name + ".onCheckFail:" + userName);
    }

    @Override
    public void onCheckSuccess(String userName) {
      calls.add(name + ".onCheckSuccess:" + userName);
    }

    @Override
    public void onCheckAborted(String userName) {
      calls.add(name + ".onCheckAborted:" + userName);
    }
  }
}
