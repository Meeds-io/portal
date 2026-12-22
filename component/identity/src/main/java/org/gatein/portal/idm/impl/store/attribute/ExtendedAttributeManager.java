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
package org.gatein.portal.idm.impl.store.attribute;

import org.exoplatform.container.ExoContainer;
import org.exoplatform.container.ExoContainerContext;
import org.exoplatform.container.PortalContainer;
import org.exoplatform.container.RootContainer;
import org.exoplatform.services.log.ExoLogger;
import org.exoplatform.services.log.Log;
import org.exoplatform.services.organization.idm.PicketLinkIDMService;
import org.gatein.portal.idm.impl.credential.HashRefusedException;
import org.gatein.portal.idm.impl.credential.HashedPasswordCredential;
import org.gatein.portal.idm.impl.credential.TwoStepCredentialEncoder;
import org.picketlink.idm.api.CredentialEncoder;
import org.picketlink.idm.api.User;
import org.picketlink.idm.common.exception.IdentityException;
import org.picketlink.idm.impl.api.session.IdentitySessionImpl;
import org.picketlink.idm.impl.api.session.managers.AttributesManagerImpl;

import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;
import java.util.function.Supplier;

public class ExtendedAttributeManager extends AttributesManagerImpl {

  private static final Log            LOG                              = ExoLogger.getExoLogger(ExtendedAttributeManager.class);

  public static final String          OLD_PASSWORD_SALT_USER_ATTRIBUTE = "passwordSalt";

  public static final String          PASSWORD_SALT_USER_ATTRIBUTE     = "passwordSalt128";

  private static final String         OLD_ENCODER_CLASS_PROPERTY       = "oldCredentialEncoder.class";

  private static PicketLinkIDMService idmService;

  public ExtendedAttributeManager(IdentitySessionImpl session) {
    super(session);
  }

  @Override
  public boolean validatePassword(User user, String password) throws IdentityException {
    return validatePassword(user, password, () -> {});
  }

  /**
   * Checks a password, without using the identity store while the default
   * encoder hashes. A right password whose stored hash comes from the old
   * encoder is hashed again with the default one.
   *
   * @param user account to check
   * @param password password to check
   * @param beforeHashing action run before each hash of the default encoder. It
   *          may end the current identity transaction, what follows the hash
   *          being read and written in a new one
   * @return true when the password is the one of the account
   * @throws IdentityException when the identity store can't be read or written
   */
  public boolean validatePassword(User user, String password, Runnable beforeHashing) throws IdentityException {
    if (password == null || !(getCredentialEncoder() instanceof TwoStepCredentialEncoder encoder)) {
      return super.validatePassword(user, password);
    }
    String username = user.getKey();
    if (getAttribute(username, PASSWORD_SALT_USER_ATTRIBUTE) == null) {
      // The user did not sign in since the default encoder replaced the old one:
      // the stored hash is oldEncoder(password)
      return validateOldPassword(user, password, encoder, beforeHashing);
    }
    HashedPasswordCredential credential = hash(encoder, username, password, beforeHashing, salt -> {});
    if (matchesStoredHash(user, credential)) {
      return true;
    }
    // The upgrade plugin hashed the old hash of a user who did not sign in since:
    // the stored hash is newEncoder(oldEncoder(password))
    HashedPasswordCredential oldCredential = hash(encoder,
                                                  username,
                                                  (String) encodeWithOldEncoder(username, password).getEncodedValue(),
                                                  beforeHashing,
                                                  salt -> {});
    if (matchesStoredHash(user, oldCredential)) {
      replaceCredential(user, credential);
      return true;
    }
    // Another sign-in may have replaced the old hash since the first comparison
    return matchesStoredHash(user, credential);
  }

  private boolean validateOldPassword(User user,
                                      String password,
                                      TwoStepCredentialEncoder encoder,
                                      Runnable beforeHashing) throws IdentityException {
    String username = user.getKey();
    HashedPasswordCredential oldCredential = encodeWithOldEncoder(username, password);
    if (!matchesStoredHash(user, oldCredential)) {
      return false;
    }
    AtomicReference<String> newSalt = new AtomicReference<>();
    HashedPasswordCredential newCredential;
    try {
      newCredential = hash(encoder, username, password, beforeHashing, newSalt::set);
    } catch (HashRefusedException e) {
      // The password is the right one, a next sign-in replaces its hash
      return true;
    }
    // What another sign-in or a password change stored during the hash is kept
    if (matchesStoredHash(user, oldCredential) && getAttribute(username, PASSWORD_SALT_USER_ATTRIBUTE) == null) {
      addAttribute(user, PASSWORD_SALT_USER_ATTRIBUTE, newSalt.get());
      replaceCredential(user, newCredential);
    }
    return true;
  }

  private void replaceCredential(User user, HashedPasswordCredential credential) throws IdentityException {
    removeAttributes(user.getKey(), new String[] { OLD_PASSWORD_SALT_USER_ATTRIBUTE });
    preCredentialUpdate(user, credential);
    getRepository().updateCredential(getInvocationContext(), createIdentityObject(user), credential);
    postCredentialUpdate(user, credential);
  }

  private boolean matchesStoredHash(User user, HashedPasswordCredential credential) throws IdentityException {
    return getRepository().validateCredential(getInvocationContext(), createIdentityObject(user), credential);
  }

  private HashedPasswordCredential hash(TwoStepCredentialEncoder encoder,
                                        String username,
                                        String password,
                                        Runnable beforeHashing,
                                        Consumer<String> newSalt) {
    Supplier<String> hash = encoder.prepareEncoding(username, password, newSalt);
    beforeHashing.run();
    return new HashedPasswordCredential(password, username, hash.get());
  }

  private HashedPasswordCredential encodeWithOldEncoder(String username, String password) {
    String hash = getOldCredentialEncoder().encodeCredential(username, password);
    return new HashedPasswordCredential(password, username, hash);
  }

  private CredentialEncoder getOldCredentialEncoder() {
    try {
      Class<?> credentialClass = Class.forName(getCredentialEncoderProps().get(OLD_ENCODER_CLASS_PROPERTY));
      CredentialEncoder oldCredentialEncoder = (CredentialEncoder) credentialClass.getDeclaredConstructor().newInstance();
      oldCredentialEncoder.setIdentitySession(getIdentitySession());
      oldCredentialEncoder.initialize(getCredentialEncoderProps(),
                                      getIdmService().getIdentityConfiguration().getIdentityConfigurationRegistry());
      return oldCredentialEncoder;
    } catch (Exception e) {
      LOG.error("Error while initializing old credential encoder", e);
      throw new RuntimeException();
    }
  }

  private Map<String, String> getCredentialEncoderProps() {
    Map<String, String> props = new HashMap<>();
    getIdmService().getConfigMD().getRealms().get(0).getOptions().forEach((k, v) -> props.put(k, v.get(0)));
    return props;
  }

  private static PicketLinkIDMService getIdmService() {
    if (idmService == null) {
      ExoContainer container = ExoContainerContext.getCurrentContainer();
      if (container instanceof RootContainer rootContainer) {
        container = rootContainer.getPortalContainer(PortalContainer.DEFAULT_PORTAL_CONTAINER_NAME);
      }
      idmService = container.getComponentInstanceOfType(PicketLinkIDMService.class);
    }
    return idmService;
  }

  public CredentialEncoder getDefaultCredentialEncoder() {
    return getCredentialEncoder();
  }
}
