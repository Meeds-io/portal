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
package org.exoplatform.web.security;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.Date;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import org.exoplatform.container.xml.InitParams;
import org.exoplatform.container.xml.ObjectParameter;
import org.exoplatform.container.xml.ValuesParam;
import org.exoplatform.web.security.hash.NoSaltedHashService;
import org.exoplatform.web.security.security.CookieTokenService;

import io.meeds.web.security.model.TokenData;
import io.meeds.web.security.storage.PortalTokenStorage;

/**
 * Pins what {@link CookieTokenService#getIssueTime(String)} tells: the time a
 * token was issued, none for a token not found, and a failure of the token
 * store thrown, never told as a token not found
 */
@ExtendWith(MockitoExtension.class)
class CookieTokenServiceIssueTimeTest {

  private static final long    VALIDITY_MILLIS = 2_000L;

  private static final String  SELECTOR        = "selector";

  private static final String  VALIDATOR       = "validator";

  private static final String  TOKEN           = SELECTOR + "." + VALIDATOR;

  @Mock
  private PortalTokenStorage   tokenStore;

  private CookieTokenService   service;

  @BeforeEach
  void setUp() {
    InitParams initParams = new InitParams();
    ValuesParam configuration = new ValuesParam();
    configuration.setName("service.configuration");
    configuration.getValues().add("cookie-token");
    configuration.getValues().add("2");
    configuration.getValues().add("SECOND");
    initParams.addParameter(configuration);
    ObjectParameter hashService = new ObjectParameter();
    hashService.setName(CookieTokenService.HASH_SERVICE_INIT_PARAM);
    hashService.setObject(new NoSaltedHashService());
    initParams.addParameter(hashService);
    service = new CookieTokenService(initParams, tokenStore);
  }

  @Test
  void theIssueTimeOfATokenIsItsExpirationTimeLessTheValidity() {
    when(tokenStore.getToken(SELECTOR)).thenReturn(new TokenData(SELECTOR,
                                                                 VALIDATOR + ".",
                                                                 "john",
                                                                 new Date(50_000L),
                                                                 CookieTokenService.REMEMBER_ME_TOKEN));

    assertEquals(50_000L - VALIDITY_MILLIS, service.getIssueTime(TOKEN));
  }

  /**
   * A token created for a given issue time expires one validity later, which
   * is the issue time it tells back
   */
  @Test
  void aTokenCreatedForAnIssueTimeExpiresOneValidityAfterIt() throws Exception {
    String token = service.createToken("john", 50_000L);

    TokenData stored = storedToken();
    assertEquals("john", stored.getUsername());
    assertEquals(CookieTokenService.REMEMBER_ME_TOKEN, stored.getTokenType());
    assertEquals(50_000L + VALIDITY_MILLIS, stored.getExpirationTime().getTime());
    when(tokenStore.getToken(stored.getTokenId())).thenReturn(stored);
    assertEquals(50_000L, service.getIssueTime(token));
  }

  /**
   * ... and a token created with no issue time is issued when it is created
   */
  @Test
  void aTokenCreatedWithNoIssueTimeIsIssuedWhenItIsCreated() throws Exception {
    long before = System.currentTimeMillis();
    service.createToken("john");
    long after = System.currentTimeMillis();

    long expiresAt = storedToken().getExpirationTime().getTime();
    assertTrue(expiresAt >= before + VALIDITY_MILLIS && expiresAt <= after + VALIDITY_MILLIS);
  }

  @Test
  void aTokenNotFoundHasNoIssueTime() {
    when(tokenStore.getToken(SELECTOR)).thenReturn(null);

    assertNull(service.getIssueTime(TOKEN));
  }

  @Test
  void aFailureOfTheTokenStoreIsThrownNotToldAsATokenNotFound() {
    IllegalStateException failure = new IllegalStateException("token store down");
    when(tokenStore.getToken(anyString())).thenThrow(failure);

    assertSame(failure, assertThrows(IllegalStateException.class, () -> service.getIssueTime(TOKEN)));
  }

  private TokenData storedToken() throws Exception {
    ArgumentCaptor<TokenData> stored = ArgumentCaptor.forClass(TokenData.class);
    verify(tokenStore).createToken(stored.capture());
    return stored.getValue();
  }

}
