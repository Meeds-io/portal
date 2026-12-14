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
package org.exoplatform.web.security.security;

import java.util.Date;
import java.util.regex.Pattern;

import org.exoplatform.container.xml.InitParams;
import org.exoplatform.container.xml.ObjectParameter;
import org.exoplatform.web.security.PortalToken;
import org.exoplatform.web.security.hash.JCASaltedHashService;
import org.exoplatform.web.security.hash.SaltedHashException;
import org.exoplatform.web.security.hash.SaltedHashService;

import io.meeds.web.security.model.TokenData;
import io.meeds.web.security.storage.PortalTokenStorage;

import lombok.SneakyThrows;

public class CookieTokenService extends AbstractTokenService<PortalToken, String> {

  public static final String LIFECYCLE_NAME              = "lifecycle-name";

  public static final String HASH_SERVICE_INIT_PARAM     = "hash.service";

  public static final String ONBOARD_TOKEN               = "onboard";

  public static final String EMAIL_VALIDATION_TOKEN      = "email-validation";

  public static final String FORGOT_PASSWORD_TOKEN       = "forgot-password";

  public static final String EXTERNAL_REGISTRATION_TOKEN = "external-registration";

  public static final String SEPARATOR_CHAR              = ".";

  /** The type of a remember-me token, created by {@link #createToken(String)} */
  public static final String REMEMBER_ME_TOKEN           = "";

  private PortalTokenStorage tokenStore;

  private SaltedHashService  saltedHashService;

  public CookieTokenService(InitParams initParams, PortalTokenStorage tokenStore) {
    super(initParams);

    this.tokenStore = tokenStore;

    ObjectParameter hashServiceParam = initParams.getObjectParam(HASH_SERVICE_INIT_PARAM);
    if (hashServiceParam == null || hashServiceParam.getObject() == null) {
      /* the default */
      saltedHashService = new JCASaltedHashService();
    } else {
      saltedHashService = (SaltedHashService) hashServiceParam.getObject();
    }
  }

  public String createToken(String username) {
    return createToken(username, System.currentTimeMillis());
  }

  /**
   * Creates a remember-me token issued at a given time rather than at the
   * time it is created: its expiration time, from which its issue time is
   * read back ({@link #getIssueTime(String)}), is that time plus the
   * validity of the tokens. A sign-in issues its token at the time it started,
   * so that a token created after the sessions of its user were revoked during
   * the sign-in does not count as issued after that revocation.
   *
   * @param username the user the token is issued to
   * @param issuedAt the time the token is issued, in epoch milliseconds
   * @return the remember-me token, as its cookie holds it
   */
  public String createToken(String username, long issuedAt) {
    return createToken(username, REMEMBER_ME_TOKEN, issuedAt);
  }

  public String createToken(String username, String type) {
    return createToken(username, type, System.currentTimeMillis());
  }

  private String createToken(String username, String type, long issuedAt) {
    if (validityMillis < 0) {
      throw new IllegalArgumentException();
    }
    if (username == null) {
      throw new NullPointerException();
    }

    String cookieTokenString = null;
    while (cookieTokenString == null) {
      String selector = nextTokenId();
      String validator = nextRandom();

      String hashedRandomString = hashToken(validator + SEPARATOR_CHAR + type);
      long expirationTimeMillis = issuedAt + validityMillis;
      cookieTokenString = selector + SEPARATOR_CHAR + validator;
      try {
        this.tokenStore.createToken(new TokenData(selector,
                                                hashedRandomString,
                                                username,
                                                new Date(expirationTimeMillis),
                                                type));
      } catch (TokenExistsException e) {
        cookieTokenString = null;
      }
    }
    return cookieTokenString;
  }

  @Override
  protected String nextTokenId() {
    return nextRandom();
  }

  @Override
  public PortalToken getToken(String cookieTokenString, String tokenType) {
    try {
      CookieToken token = new CookieToken(cookieTokenString);
      // cookieTokenString = selector#validator

      TokenData encryptedToken = tokenStore.getToken(token.getId());
      // encryptedToken = expirationTime selector hash (hash(validator#type)
      // tokenType userId
      if (encryptedToken != null && cookieTokenString.contains(SEPARATOR_CHAR)) {
        String[] splittedToken = cookieTokenString.split(Pattern.quote(SEPARATOR_CHAR));
        String validator = splittedToken[1];

        String tokenRandomString = validator + SEPARATOR_CHAR + tokenType;
        if (saltedHashService.validate(tokenRandomString, encryptedToken.getHash())) {
          return new PortalToken(encryptedToken.getExpirationTime().getTime(), encryptedToken.getUsername());
        }
      }
    } catch (SaltedHashException e) {
      log.warn("Could not validate cookie token against its salted hash.", e);
    } catch (TokenParseException e) {
      log.warn("Could not parse cookie token:" + e.getMessage());
    }
    return null;
  }

  @Override
  public PortalToken getToken(String id) {
    return getToken(id, "");
  }

  /**
   * The time a remember-me token was issued: its expiration time less the
   * validity of the tokens, a token's expiration time being written once,
   * when the token is created, and never extended. The validity is the
   * current one, not the one the token was issued under: lowering it makes a
   * token issued under the longer validity look issued later, by the
   * difference, and raising it makes it look issued earlier.
   *
   * @param cookieTokenString the remember-me token, as its cookie holds it
   * @return the time the token was issued, in epoch milliseconds; null when
   *         the token is not found or was deleted meanwhile
   * @throws RuntimeException when the token store cannot be read: that says
   *           nothing about the token, which is not reported as not found
   */
  public Long getIssueTime(String cookieTokenString) {
    PortalToken token = getToken(cookieTokenString, REMEMBER_ME_TOKEN);
    return token == null ? null : token.getExpirationTimeMillis() - validityMillis;
  }

  @Override
  public PortalToken deleteToken(String cookieTokenString) {
    return deleteToken(cookieTokenString, "");
  }

  @Override
  public PortalToken deleteToken(String cookieTokenString, String tokenType) {
    try {
      PortalToken result = this.getToken(cookieTokenString, tokenType);
      if (result != null) {
        CookieToken token = new CookieToken(cookieTokenString);
        tokenStore.deleteToken(token.getId());
        return result;
      }
    } catch (TokenParseException e) {
      log.warn("Could not parse cookie token:" + e.getMessage());
    }
    return null;
  }

  /**
   * The UI should offer a way to delete all existing tokens of the current
   * user.
   *
   * @param user
   */
  public void deleteTokensOfUser(final String user) {
    this.tokenStore.deleteTokenOfUser(user);
  }

  /**
   * The UI should offer a way to delete all existing tokens of the current
   * user.
   *
   * @param username username Target username
   * @param tokenType tokenType of the username
   */
  public void deleteTokensByUsernameAndType(final String username, final String tokenType) {
    this.tokenStore.deleteTokensByUsernameAndType(username, tokenType);
  }

  /**
   * Removes all stored tokens
   */
  public void deleteAll() {
    this.tokenStore.deleteAll();
  }

  @Override
  public void cleanExpiredTokens() {
    this.tokenStore.cleanExpired();
  }

  @Override
  public long size() {
    return this.tokenStore.size();
  }

  @Override
  protected String decodeKey(String stringKey) {
    return stringKey;
  }

  @SneakyThrows
  private String hashToken(String tokenId) {
    if (saltedHashService != null) {
      return saltedHashService.getSaltedHash(tokenId);
    } else {
      /* no hash if saltedHashService is null */
      return tokenId;
    }
  }

}
