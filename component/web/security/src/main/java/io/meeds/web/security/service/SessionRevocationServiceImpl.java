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
package io.meeds.web.security.service;

import java.util.ArrayList;
import java.util.List;

import org.apache.commons.lang3.StringUtils;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Service;

import org.exoplatform.services.listener.ListenerService;
import org.exoplatform.services.security.ConversationRegistry;
import org.exoplatform.web.security.security.CookieTokenService;

import io.meeds.portal.security.service.SessionRevocationService;
import io.meeds.web.security.model.SessionRevocation;
import io.meeds.web.security.storage.SessionRevocationStorage;

/**
 * Revokes a user's sessions in four steps, each attempted whatever the others
 * do: the time of the revocation and the kept session are stored first, each
 * request of a session signed in before that time being then refused
 * (UserSessionGuard); every node is made to build the user's conversations
 * again (ConversationRegistry invalidateUser, run once more ten seconds
 * later); the remember-me tokens are deleted; the revocation is broadcast. The
 * revocation is stored in a cache no transaction holds back, replicated
 * synchronously in a cluster: it is on every node once stored.
 */
@Service
public class SessionRevocationServiceImpl implements SessionRevocationService {

  private final SessionRevocationStorage sessionRevocationStorage;

  private final ConversationRegistry     conversationRegistry;

  private final ListenerService          listenerService;

  private final CookieTokenService       cookieTokenService;

  /**
   * @param cookieTokenService the token service of the remember-me tokens, not
   *          one of the services extending it: they share one store, told
   *          apart by the token type
   */
  public SessionRevocationServiceImpl(SessionRevocationStorage sessionRevocationStorage,
                                      ConversationRegistry conversationRegistry,
                                      ListenerService listenerService,
                                      @Qualifier("org.exoplatform.web.security.security.CookieTokenService")
                                      CookieTokenService cookieTokenService) {
    this.sessionRevocationStorage = sessionRevocationStorage;
    this.conversationRegistry = conversationRegistry;
    this.listenerService = listenerService;
    this.cookieTokenService = cookieTokenService;
  }

  @Override
  public void revokeSessions(String username, String keptSessionId) {
    if (StringUtils.isBlank(username)) {
      throw new IllegalArgumentException("username is mandatory");
    }
    String keptSessionHash = StringUtils.isBlank(keptSessionId) ? null : SessionRevocationStorage.hashSessionId(keptSessionId);
    SessionRevocation revocation = new SessionRevocation(System.currentTimeMillis(), keptSessionHash);
    List<RuntimeException> failures = new ArrayList<>();
    attempt(failures, () -> sessionRevocationStorage.saveUserRevocation(username, revocation));
    attempt(failures, () -> conversationRegistry.invalidateUser(username));
    attempt(failures, () -> cookieTokenService.deleteTokensByUsernameAndType(username, CookieTokenService.REMEMBER_ME_TOKEN));
    attempt(failures, () -> listenerService.broadcast(SESSIONS_REVOKED_EVENT, username, null));
    if (!failures.isEmpty()) {
      IllegalStateException failure = new IllegalStateException("The sessions of user " + username + " were not all revoked",
                                                                failures.get(0));
      failures.stream().skip(1).forEach(failure::addSuppressed);
      throw failure;
    }
  }

  private static void attempt(List<RuntimeException> failures, Runnable step) {
    try {
      step.run();
    } catch (RuntimeException e) {
      failures.add(e);
    }
  }

}
