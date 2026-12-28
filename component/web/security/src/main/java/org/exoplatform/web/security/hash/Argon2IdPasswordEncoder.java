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
package org.exoplatform.web.security.hash;

import org.apache.commons.codec.binary.Hex;
import org.bouncycastle.crypto.generators.Argon2BytesGenerator;
import org.bouncycastle.crypto.params.Argon2Parameters;
import org.exoplatform.container.PortalContainer;
import org.exoplatform.services.log.ExoLogger;
import org.exoplatform.services.log.Log;
import org.exoplatform.web.security.codec.AbstractCodec;
import org.exoplatform.web.security.codec.CodecInitializer;
import org.exoplatform.web.security.security.TokenServiceInitializationException;
import org.gatein.portal.idm.impl.credential.HashRefusedException;
import org.gatein.portal.idm.impl.credential.TwoStepCredentialEncoder;
import org.picketlink.idm.api.Attribute;
import org.picketlink.idm.api.AttributesManager;
import org.picketlink.idm.api.CredentialEncoder;
import org.picketlink.idm.api.SecureRandomProvider;
import org.picketlink.idm.common.exception.IdentityException;
import org.picketlink.idm.impl.credential.HashingEncoder;

import java.nio.charset.StandardCharsets;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;
import java.util.function.Supplier;

/**
 * Hashes the passwords with Argon2id, each account with its own salt.
 * <p>
 * A password check compares the stored hash with what
 * {@link #prepareEncoding(String, String, Consumer)} computes, and never calls
 * {@link #encodeCredential(String, String)}. A subclass that overrides
 * {@code encodeCredential} to return another value must therefore override
 * {@code prepareEncoding} the same way, and store the salt of the account in its
 * {@code passwordSalt128} attribute.
 */
public class Argon2IdPasswordEncoder extends HashingEncoder implements TwoStepCredentialEncoder {

  private static final Log        LOG                                               =
                                      ExoLogger.getLogger(Argon2IdPasswordEncoder.class);

  private static final String     PASSWORD_SALT_USER_ATTRIBUTE                      = "passwordSalt128";

  private static final int        ARGON2_HASHING_ITERATIONS                         = 2;

  private static final int        ARGON2_MEMORY_LIMIT                               = 32768;

  private static final int        ARGON2_PARALLEL_EXECUTIONS                        = 2;

  private static final int        ARGON2_HASH_LENGTH                                = 32;

  private static final String     OPTION_CREDENTIAL_ENCODER_SECURE_RANDOM_ALGORITHM =
                                                                                    CredentialEncoder.CREDENTIAL_ENCODER_OPTION_PREFIX
                                                                                        + "secureRandomAlgorithm";

  private static final String     OPTION_DEFAULT_SECURE_RANDOM_ALGORITHM            = "SHA1PRNG";

  public static final String      OPTION_SECURE_RANDOM_PROVIDER_REGISTRY_NAME       =
                                                                              CredentialEncoder.CREDENTIAL_ENCODER_OPTION_PREFIX
                                                                                  + "secureRandom.providerRegistryName";

  public static final String      DEFAULT_SECURE_RANDOM_PROVIDER_REGISTRY_NAME      = "secureRandomProvider";

  /**
   * Bounds the hashes of {@link #prepareEncoding(String, String, Consumer)}
   * computed at once: each one takes a processor and
   * {@link #ARGON2_MEMORY_LIMIT} KB of heap, and holds no database connection
   * that would limit them
   */
  static final Semaphore          HASH_PERMITS                                      =
                                              new Semaphore(Math.max(2, Runtime.getRuntime().availableProcessors()), true);

  /**
   * How long a hash waits for its turn, in milliseconds. One hash takes 0.11 to
   * 0.14 s of processor, and the 200 request threads of Tomcat's default bound
   * the sign-ins that wait at once: on one processor, the last of them waits
   * about 28 s. The wait stays under the 60 s that a reverse proxy usually gives
   * a request
   */
  static final long               HASH_WAIT_TIMEOUT                                 = 45000L;

  private final Semaphore         hashPermits;

  private final long              hashWaitTimeout;

  private SecureRandomProvider    registeredSecureRandomProvider;

  private String                  secureRandomAlgorithm;

  private static CodecInitializer codecInitializer;

  public Argon2IdPasswordEncoder() {
    this(HASH_PERMITS, HASH_WAIT_TIMEOUT);
  }

  Argon2IdPasswordEncoder(Semaphore hashPermits, long hashWaitTimeout) {
    this.hashPermits = hashPermits;
    this.hashWaitTimeout = hashWaitTimeout;
  }

  @Override
  public String encodeCredential(String username, String rawPassword) {
    return encode(hash(getParameters(username, null), rawPassword));
  }

  @Override
  public Supplier<String> prepareEncoding(String username, String rawPassword, Consumer<String> newSalt) {
    Argon2Parameters parameters = getParameters(username, newSalt);
    return () -> encode(hashWithPermit(parameters, rawPassword));
  }

  private Argon2Parameters getParameters(String username, Consumer<String> newSalt) {
    return new Argon2Parameters.Builder(Argon2Parameters.ARGON2_id).withIterations(ARGON2_HASHING_ITERATIONS)
                                                                   .withMemoryAsKB(ARGON2_MEMORY_LIMIT)
                                                                   .withParallelism(ARGON2_PARALLEL_EXECUTIONS)
                                                                   .withSalt(getSalt(username, newSalt))
                                                                   .build();
  }

  byte[] hash(Argon2Parameters parameters, String rawPassword) {
    byte[] hash = new byte[ARGON2_HASH_LENGTH];
    Argon2BytesGenerator generator = new Argon2BytesGenerator();
    generator.init(parameters);
    generator.generateBytes(rawPassword.getBytes(StandardCharsets.UTF_8), hash, 0, hash.length);
    return hash;
  }

  private byte[] hashWithPermit(Argon2Parameters parameters, String rawPassword) {
    try {
      if (!hashPermits.tryAcquire(hashWaitTimeout, TimeUnit.MILLISECONDS)) {
        LOG.warn("Password not hashed: too many hashes are waiting, no turn after {} ms", hashWaitTimeout);
        throw new HashRefusedException("Password not hashed: no turn after " + hashWaitTimeout + " ms");
      }
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
      throw new IllegalStateException("Password not hashed: interrupted while waiting for its turn", e);
    }
    try {
      return hash(parameters, rawPassword);
    } finally {
      hashPermits.release();
    }
  }

  private String encode(byte[] hash) {
    try {
      return getCodec().encode(Hex.encodeHexString(hash));
    } catch (TokenServiceInitializationException e) {
      LOG.error("Error while applying symmetrical encryption on password hash", e);
      throw new RuntimeException(e);
    }
  }

  private String getRegisteredProviderName() {
    String registeredName = getEncoderProperty(OPTION_SECURE_RANDOM_PROVIDER_REGISTRY_NAME);
    if (registeredName == null) {
      registeredName = DEFAULT_SECURE_RANDOM_PROVIDER_REGISTRY_NAME;
    }
    return registeredName;
  }

  @Override
  protected void afterInitialize() {
    super.afterInitialize();
    try {
      if (getConfigurationRegistry() != null) {
        registeredSecureRandomProvider = (SecureRandomProvider) getConfigurationRegistry().getObject(getRegisteredProviderName());
        LOG.info("Registered SecureRandomProvider will be used for random generating of password salts");
        return;
      }
    } catch (IdentityException ie) {
      LOG.info("SecureRandomProvider not registered. We will always create new SecureRandom");
    }
    secureRandomAlgorithm = getEncoderProperty(OPTION_CREDENTIAL_ENCODER_SECURE_RANDOM_ALGORITHM);
    if (secureRandomAlgorithm == null) {
      secureRandomAlgorithm = OPTION_DEFAULT_SECURE_RANDOM_ALGORITHM;
    }
    LOG.info("Algorithm {} will be used for random generating of password salts", secureRandomAlgorithm);
  }

  /**
   * Gives the salt of an account. The one generated for an account that has none
   * is given to newSalt, or stored at once when newSalt is null.
   */
  private byte[] getSalt(String username, Consumer<String> newSalt) {
    try {
      AttributesManager attributesManager = getIdentitySession().getAttributesManager();
      Attribute salt = attributesManager.getAttribute(username, PASSWORD_SALT_USER_ATTRIBUTE);
      if (salt == null) {
        byte[] generatedSalt = generateRandomSalt();
        String saltString = Hex.encodeHexString(generatedSalt);
        if (newSalt == null) {
          attributesManager.addAttribute(username, PASSWORD_SALT_USER_ATTRIBUTE, saltString);
        } else {
          newSalt.accept(saltString);
        }
        return generatedSalt;
      } else {
        return Hex.decodeHex(((String) salt.getValue()).toCharArray());
      }
    } catch (Exception e) {
      LOG.error("Error while getting stored password hash salt", e);
      throw new RuntimeException(e);
    }
  }

  public byte[] generateRandomSalt() throws NoSuchAlgorithmException {
    SecureRandom secureRandom = getSecureRandomInstance();
    byte[] salt = new byte[16];
    secureRandom.nextBytes(salt);
    return salt;
  }

  private static AbstractCodec getCodec() throws TokenServiceInitializationException {
    if (codecInitializer == null) {
      PortalContainer container = PortalContainer.getInstance();
      codecInitializer = container.getComponentInstanceOfType(CodecInitializer.class);
      return codecInitializer.getCodec();
    }
    return codecInitializer.getCodec();
  }

  private SecureRandom getSecureRandomInstance() throws NoSuchAlgorithmException {
    if (registeredSecureRandomProvider == null) {
      return SecureRandom.getInstance(secureRandomAlgorithm);
    }
    return registeredSecureRandomProvider.getSecureRandom();
  }
}
