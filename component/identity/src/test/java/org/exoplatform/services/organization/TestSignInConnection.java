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

import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;
import java.util.function.Supplier;

import org.hibernate.engine.spi.SharedSessionContractImplementor;
import org.picketlink.idm.api.Attribute;
import org.picketlink.idm.api.AttributesManager;
import org.picketlink.idm.api.CredentialEncoder;
import org.picketlink.idm.common.exception.IdentityException;
import org.picketlink.idm.impl.api.session.IdentitySessionImpl;
import org.picketlink.idm.impl.credential.DatabaseReadingSaltEncoder;
import org.picketlink.idm.impl.credential.HashingEncoder;

import org.exoplatform.component.test.AbstractKernelTest;
import org.exoplatform.component.test.ConfigurationUnit;
import org.exoplatform.component.test.ConfiguredBy;
import org.exoplatform.component.test.ContainerScope;
import org.exoplatform.container.component.RequestLifeCycle;
import org.exoplatform.services.organization.idm.PicketLinkIDMService;
import org.exoplatform.services.organization.idm.PicketLinkIDMServiceImpl;

import org.gatein.portal.idm.impl.credential.TwoStepCredentialEncoder;
import org.gatein.portal.idm.impl.store.attribute.ExtendedAttributeManager;

/**
 * A sign-in on the real identity store: no database connection is held while a
 * password is hashed, and an account hashed by the former encoder gets its new
 * salt and hash together
 */
@ConfiguredBy({
  @ConfigurationUnit(scope = ContainerScope.ROOT, path = "conf/configuration.xml"),
  @ConfigurationUnit(scope = ContainerScope.PORTAL, path = "org/exoplatform/services/organization/TestOrganization-configuration.xml"),
})
public class TestSignInConnection extends AbstractKernelTest {// NOSONAR

  private static final String      OLD_ENCODER_OPTION = "oldCredentialEncoder.class";

  private final List<Boolean>      connectedAtHash    = new ArrayList<>();

  private Runnable                 duringHash         = () -> {};

  private OrganizationService      organizationService;                               // NOSONAR

  private PicketLinkIDMServiceImpl idmService;                                        // NOSONAR

  private CredentialEncoder        formerEncoder;

  private Object                   previousIdmService;

  private String                   userName;

  @Override
  protected void setUp() throws Exception {
    organizationService = getContainer().getComponentInstanceOfType(OrganizationService.class);
    idmService = (PicketLinkIDMServiceImpl) getContainer().getComponentInstanceOfType(PicketLinkIDMService.class);
    begin();
    userName = UUID.randomUUID().toString();
    formerEncoder = identitySession().getCredentialEncoder();
    realmOptions().put(OLD_ENCODER_OPTION, List.of(DatabaseReadingSaltEncoder.class.getName()));
    previousIdmService = field(ExtendedAttributeManager.class, "idmService").get(null);
    field(ExtendedAttributeManager.class, "idmService").set(null, idmService);
  }

  @Override
  protected void tearDown() throws Exception {
    field(ExtendedAttributeManager.class, "idmService").set(null, previousIdmService);
    realmOptions().remove(OLD_ENCODER_OPTION);
    useEncoder(formerEncoder);
    organizationService.getUserHandler().removeUser(userName, true);
    end();
  }

  public void testNoConnectionHeldWhileHashing() throws Exception {
    useEncoder(new TwoStepEncoder());
    createUser("secret");
    connectedAtHash.clear();

    assertTrue(signIn("secret"));
    assertFalse(signIn("other"));

    assertEquals(Collections.nCopies(3, false), connectedAtHash);
  }

  public void testAccountOfTheFormerEncoderSignsInThenKeepsItsPassword() throws Exception {
    createUser("secret");
    useEncoder(new TwoStepEncoder());
    assertNull(storedSalt());

    assertTrue(signIn("secret"));

    assertEquals(List.of(false), connectedAtHash);
    restartTransaction();
    assertNotNull(storedSalt());
    assertTrue(signIn("secret"));
    assertEquals("The new hash is the one compared", 2, connectedAtHash.size());
    assertFalse(signIn("other"));
  }

  public void testPasswordChangedDuringTheHashIsKept() throws Exception {
    createUser("secret");
    useEncoder(new TwoStepEncoder());
    duringHash = () -> {
      duringHash = () -> {};
      CompletableFuture.runAsync(() -> changePassword("changed")).join();
    };

    assertTrue(signIn("secret"));

    restartTransaction();
    assertTrue(signIn("changed"));
    assertFalse(signIn("secret"));
  }

  public void testAccountOfTheFormerEncoderSigningInTwiceAtOnceKeepsOneSalt() throws Exception {
    createUser("secret");
    useEncoder(new TwoStepEncoder());
    AtomicBoolean otherSignIn = new AtomicBoolean();
    duringHash = () -> {
      duringHash = () -> {};
      CompletableFuture.runAsync(() -> otherSignIn.set(signInFromAnotherRequest("secret"))).join();
    };

    assertTrue(signIn("secret"));

    assertTrue(otherSignIn.get());
    restartTransaction();
    assertEquals(1, storedSalt().getSize());
    assertTrue(signIn("secret"));
    assertFalse(signIn("other"));
  }

  public void testSaltIsNotKeptWhenTheNewHashCannotBeWritten() throws Exception {
    createUser("secret");
    useEncoder(new TwoStepEncoder());
    ExtendedAttributeManager failing = new ExtendedAttributeManager(identitySession()) {
      @Override
      public void removeAttributes(String id, String[] attributeNames) throws IdentityException {
        // Called between the write of the new salt and the one of the new hash
        assertNotNull(getAttribute(id, PASSWORD_SALT_USER_ATTRIBUTE));
        throw new IdentityException("hash not written");
      }
    };
    field(PicketLinkIDMServiceImpl.class, "extendedAttributeManager").set(idmService, failing);

    try {
      signIn("secret");
      fail("The failure of the write should be raised");
    } catch (IllegalStateException e) {
      assertEquals("hash not written", e.getCause().getMessage());
    }

    restartTransaction();
    assertNull(storedSalt());
    useEncoder(new TwoStepEncoder());
    assertTrue(signIn("secret"));
  }

  private boolean signInFromAnotherRequest(String password) {
    RequestLifeCycle.begin(getContainer());
    try {
      return signIn(password);
    } catch (Exception e) {
      throw new IllegalStateException(e);
    } finally {
      RequestLifeCycle.end();
    }
  }

  private boolean signIn(String password) throws Exception {
    return organizationService.getUserHandler().authenticate(userName, password);
  }

  private void createUser(String password) throws Exception {
    User user = organizationService.getUserHandler().createUserInstance(userName);
    user.setFirstName("First Name");
    user.setLastName("Last Name");
    user.setEmail(userName + "@test.com");
    user.setPassword(password);
    organizationService.getUserHandler().createUser(user, true);
    restartTransaction();
  }

  private void changePassword(String password) {
    RequestLifeCycle.begin(getContainer());
    try {
      idmService.getExtendedAttributeManager()
                .updatePassword(identitySession().getPersistenceManager().findUser(userName), password);
    } catch (Exception e) {
      throw new IllegalStateException(e);
    } finally {
      RequestLifeCycle.end();
    }
  }

  private Attribute storedSalt() throws Exception {
    return identitySession().getAttributesManager()
                            .getAttribute(userName, ExtendedAttributeManager.PASSWORD_SALT_USER_ATTRIBUTE);
  }

  private void useEncoder(CredentialEncoder encoder) throws Exception {
    encoder.setIdentitySession(identitySession());
    field(IdentitySessionImpl.class, "credentialEncoder").set(identitySession(), encoder);
    // Keeps the encoder its session had when it was built
    field(PicketLinkIDMServiceImpl.class, "extendedAttributeManager").set(idmService, null);
  }

  private IdentitySessionImpl identitySession() throws Exception {
    return (IdentitySessionImpl) idmService.getIdentitySession();
  }

  private Map<String, List<String>> realmOptions() {
    return idmService.getConfigMD().getRealms().get(0).getOptions();
  }

  private boolean isConnectionHeld() {
    SharedSessionContractImplementor session =
                                             (SharedSessionContractImplementor) idmService.getHibernateService()
                                                                                          .getSessionFactory()
                                                                                          .getCurrentSession();
    return session.getJdbcCoordinator().getLogicalConnection().isPhysicallyConnected();
  }

  private static Field field(Class<?> type, String name) throws NoSuchFieldException {
    Field field = type.getDeclaredField(name);
    field.setAccessible(true);
    return field;
  }

  /**
   * Hashes to a readable value made of the salt and the password
   */
  private class TwoStepEncoder extends HashingEncoder implements TwoStepCredentialEncoder {

    @Override
    public String encodeCredential(String username, String rawPassword) {
      return hash(salt(username, null), rawPassword);
    }

    @Override
    public Supplier<String> prepareEncoding(String username, String rawPassword, Consumer<String> newSalt) {
      String salt = salt(username, newSalt);
      return () -> hash(salt, rawPassword);
    }

    private String hash(String salt, String rawPassword) {
      connectedAtHash.add(isConnectionHeld());
      duringHash.run();
      return salt + ":" + rawPassword;
    }

    private String salt(String username, Consumer<String> newSalt) {
      try {
        AttributesManager attributesManager = getIdentitySession().getAttributesManager();
        Attribute stored = attributesManager.getAttribute(username, ExtendedAttributeManager.PASSWORD_SALT_USER_ATTRIBUTE);
        if (stored != null) {
          return stored.getValue().toString();
        }
        String salt = UUID.randomUUID().toString();
        if (newSalt == null) {
          attributesManager.addAttribute(username, ExtendedAttributeManager.PASSWORD_SALT_USER_ATTRIBUTE, salt);
        } else {
          newSalt.accept(salt);
        }
        return salt;
      } catch (IdentityException e) {
        throw new IllegalStateException(e);
      }
    }
  }
}
