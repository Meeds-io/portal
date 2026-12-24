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
package org.exoplatform.web.security.hash;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.RETURNS_DEEP_STUBS;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.when;

import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;
import java.util.function.Supplier;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.picketlink.idm.api.Attribute;
import org.picketlink.idm.api.CredentialEncoder;
import org.picketlink.idm.api.User;
import org.picketlink.idm.api.cfg.IdentityConfiguration;
import org.picketlink.idm.impl.api.session.IdentitySessionImpl;
import org.picketlink.idm.impl.api.session.context.IdentitySessionContext;
import org.picketlink.idm.impl.credential.HashingEncoder;
import org.picketlink.idm.spi.configuration.metadata.IdentityConfigurationMetaData;
import org.picketlink.idm.spi.configuration.metadata.RealmConfigurationMetaData;
import org.picketlink.idm.spi.model.IdentityObjectCredential;
import org.picketlink.idm.spi.repository.IdentityStoreRepository;

import org.exoplatform.services.organization.idm.PicketLinkIDMService;

import org.gatein.portal.idm.impl.credential.HashRefusedException;
import org.gatein.portal.idm.impl.store.attribute.ExtendedAttributeManager;

/**
 * The password check of a sign-in: the identity transaction is ended once the
 * salt is read and before each hash, the stored hash is compared after it, and
 * the salt and the hash of an old password are written together
 */
public class SignInHashingTest {

  private static final String  STORED_HASH_READ  = "storedHashRead";

  private static final String  SALT_READ         = "saltRead";

  private static final String  TRANSACTION_ENDED = "transactionEnded";

  private static final String  HASH              = "hash";

  private static final String  SALT_WRITTEN      = "saltWritten";

  private static final String  OLD_SALT_REMOVED  = "oldSaltRemoved";

  private static final String  HASH_WRITTEN      = "hashWritten";

  private static final String  NEW_SALT          = "newSalt";

  private final List<String>   events            = new ArrayList<>();

  private final Runnable       endTransaction    = () -> events.add(TRANSACTION_ENDED);

  private final User           user              = mock(User.class);

  private String               storedHash;

  private boolean              accountSalted;

  private boolean              hashRefused;

  private Object               previousIdmService;

  private Argon2IdPasswordEncoder encoder;

  private HashingEncoder       oldEncoder;

  @Before
  public void setUp() throws Exception {
    when(user.getKey()).thenReturn("jdoe");

    // The hash is replaced by a readable value, the order of the steps is what
    // is checked
    encoder = spy(new Argon2IdPasswordEncoder());
    doAnswer(invocation -> {
      String password = invocation.getArgument(1);
      Consumer<String> newSalt = invocation.getArgument(2);
      events.add(SALT_READ);
      if (!accountSalted) {
        newSalt.accept(NEW_SALT);
      }
      return (Supplier<String>) () -> {
        if (hashRefused) {
          throw new HashRefusedException("no turn");
        }
        events.add(HASH);
        return argon(password);
      };
    }).when(encoder).prepareEncoding(anyString(), anyString(), any());

    oldEncoder = new HashingEncoder();
    oldEncoder.initialize(Collections.emptyMap(), null);

    RealmConfigurationMetaData realm = mock(RealmConfigurationMetaData.class);
    when(realm.getOptions()).thenReturn(Map.of("oldCredentialEncoder.class",
                                               List.of(HashingEncoder.class.getName())));
    IdentityConfigurationMetaData configMD = mock(IdentityConfigurationMetaData.class);
    when(configMD.getRealms()).thenReturn(List.of(realm));
    PicketLinkIDMService idmService = mock(PicketLinkIDMService.class);
    when(idmService.getConfigMD()).thenReturn(configMD);
    when(idmService.getIdentityConfiguration()).thenReturn(mock(IdentityConfiguration.class));
    Field field = idmServiceField();
    previousIdmService = field.get(null);
    field.set(null, idmService);
  }

  @After
  public void tearDown() throws Exception {
    idmServiceField().set(null, previousIdmService);
  }

  @Test
  public void testTransactionEndedBeforeTheHashOfARightPassword() throws Exception {
    storedHash = argon("secret");

    assertTrue(manager(encoder, true).validatePassword(user, "secret", endTransaction));

    assertEquals(List.of(SALT_READ, TRANSACTION_ENDED, HASH, STORED_HASH_READ), events);
  }

  @Test
  public void testTransactionEndedBeforeEachHashOfAWrongPassword() throws Exception {
    storedHash = argon("secret");

    assertFalse(manager(encoder, true).validatePassword(user, "other", endTransaction));

    assertEquals(List.of(SALT_READ,
                         TRANSACTION_ENDED,
                         HASH,
                         STORED_HASH_READ,
                         SALT_READ,
                         TRANSACTION_ENDED,
                         HASH,
                         STORED_HASH_READ,
                         STORED_HASH_READ),
                 events);
  }

  @Test
  public void testHashOfAnOldPasswordReplaced() throws Exception {
    storedHash = argon(oldEncoder.encodeCredential("jdoe", "secret"));

    assertTrue(manager(encoder, true).validatePassword(user, "secret", endTransaction));

    assertEquals(argon("secret"), storedHash);
    assertEquals(List.of(SALT_READ,
                         TRANSACTION_ENDED,
                         HASH,
                         STORED_HASH_READ,
                         SALT_READ,
                         TRANSACTION_ENDED,
                         HASH,
                         STORED_HASH_READ,
                         OLD_SALT_REMOVED,
                         HASH_WRITTEN),
                 events);
  }

  @Test
  public void testRightPasswordAcceptedWhenItsOldHashIsReplacedDuringTheCheck() throws Exception {
    storedHash = argon(oldEncoder.encodeCredential("jdoe", "secret"));
    Runnable replaceHashBeforeTheSecondHash = () -> {
      if (events.contains(HASH)) {
        storedHash = argon("secret");
      }
    };

    assertTrue(manager(encoder, true).validatePassword(user, "secret", replaceHashBeforeTheSecondHash));

    assertEquals(argon("secret"), storedHash);
    assertFalse(events.contains(HASH_WRITTEN));
  }

  @Test
  public void testAccountWithoutSaltGetsItsSaltWithItsNewHash() throws Exception {
    storedHash = oldEncoder.encodeCredential("jdoe", "secret");

    assertTrue(manager(encoder, false).validatePassword(user, "secret", endTransaction));

    assertEquals(argon("secret"), storedHash);
    assertEquals(List.of(STORED_HASH_READ,
                         SALT_READ,
                         TRANSACTION_ENDED,
                         HASH,
                         STORED_HASH_READ,
                         SALT_WRITTEN,
                         OLD_SALT_REMOVED,
                         HASH_WRITTEN),
                 events);
  }

  @Test
  public void testAccountWithoutSaltAndAWrongPasswordIsNotHashedAgain() throws Exception {
    storedHash = oldEncoder.encodeCredential("jdoe", "secret");

    assertFalse(manager(encoder, false).validatePassword(user, "other", endTransaction));

    assertEquals(List.of(STORED_HASH_READ), events);
  }

  @Test
  public void testPasswordChangedDuringTheHashIsKept() throws Exception {
    storedHash = oldEncoder.encodeCredential("jdoe", "secret");
    Runnable changePassword = () -> storedHash = argon("changed");

    assertTrue(manager(encoder, false).validatePassword(user, "secret", changePassword));

    assertEquals(argon("changed"), storedHash);
    assertFalse(events.contains(SALT_WRITTEN));
    assertFalse(events.contains(HASH_WRITTEN));
  }

  @Test
  public void testSaltStoredDuringTheHashIsKept() throws Exception {
    storedHash = oldEncoder.encodeCredential("jdoe", "secret");
    Runnable storeSalt = () -> accountSalted = true;

    assertTrue(manager(encoder, false).validatePassword(user, "secret", storeSalt));

    assertFalse(events.contains(SALT_WRITTEN));
    assertFalse(events.contains(HASH_WRITTEN));
  }

  @Test
  public void testRightPasswordAcceptedWhenItsNewHashIsRefused() throws Exception {
    storedHash = oldEncoder.encodeCredential("jdoe", "secret");
    hashRefused = true;

    assertTrue(manager(encoder, false).validatePassword(user, "secret", endTransaction));

    assertEquals(oldEncoder.encodeCredential("jdoe", "secret"), storedHash);
    assertFalse(events.contains(SALT_WRITTEN));
  }

  @Test
  public void testPasswordNotAcceptedWhenItsHashIsRefused() throws Exception {
    storedHash = argon("secret");
    hashRefused = true;
    ExtendedAttributeManager manager = manager(encoder, true);

    assertThrows(HashRefusedException.class, () -> manager.validatePassword(user, "secret", endTransaction));
  }

  @Test
  public void testEncoderWithoutTheTwoStepsCheckedAsBefore() throws Exception {
    storedHash = oldEncoder.encodeCredential("jdoe", "secret");
    ExtendedAttributeManager manager = manager(oldEncoder, true);

    assertTrue(manager.validatePassword(user, "secret", endTransaction));
    assertFalse(manager.validatePassword(user, "other", endTransaction));

    assertEquals(List.of(STORED_HASH_READ, STORED_HASH_READ), events);
  }

  private ExtendedAttributeManager manager(CredentialEncoder credentialEncoder, boolean salted) throws Exception {
    IdentitySessionContext sessionContext = mock(IdentitySessionContext.class, RETURNS_DEEP_STUBS);
    IdentityStoreRepository repository = sessionContext.getIdentityStoreRepository();
    doAnswer(invocation -> {
      events.add(STORED_HASH_READ);
      IdentityObjectCredential credential = invocation.getArgument(2);
      return storedHash.equals(credential.getEncodedValue());
    }).when(repository).validateCredential(any(), any(), any());
    doAnswer(invocation -> {
      events.add(HASH_WRITTEN);
      IdentityObjectCredential credential = invocation.getArgument(2);
      storedHash = (String) credential.getEncodedValue();
      return null;
    }).when(repository).updateCredential(any(), any(), any());
    IdentitySessionImpl session = mock(IdentitySessionImpl.class);
    when(session.getSessionContext()).thenReturn(sessionContext);
    when(session.getCredentialEncoder()).thenReturn(credentialEncoder);

    ExtendedAttributeManager manager = spy(new ExtendedAttributeManager(session));
    accountSalted = salted;
    Attribute salt = mock(Attribute.class);
    doAnswer(invocation -> accountSalted ? salt : null).when(manager)
                                                       .getAttribute("jdoe",
                                                                     ExtendedAttributeManager.PASSWORD_SALT_USER_ATTRIBUTE);
    doAnswer(invocation -> events.add(OLD_SALT_REMOVED)).when(manager)
                                                        .removeAttributes("jdoe",
                                                                          new String[] {
                                                                            ExtendedAttributeManager.OLD_PASSWORD_SALT_USER_ATTRIBUTE
                                                                          });
    doAnswer(invocation -> events.add(SALT_WRITTEN)).when(manager)
                                                    .addAttribute(user,
                                                                  ExtendedAttributeManager.PASSWORD_SALT_USER_ATTRIBUTE,
                                                                  NEW_SALT);
    return manager;
  }

  private static Field idmServiceField() throws NoSuchFieldException {
    Field field = ExtendedAttributeManager.class.getDeclaredField("idmService");
    field.setAccessible(true);
    return field;
  }

  private static String argon(String password) {
    return "argon(" + password + ")";
  }
}
