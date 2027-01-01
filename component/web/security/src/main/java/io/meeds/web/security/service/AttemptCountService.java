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

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import org.exoplatform.commons.api.settings.SettingService;
import org.exoplatform.commons.api.settings.SettingValue;
import org.exoplatform.commons.api.settings.data.Context;
import org.exoplatform.commons.api.settings.data.Scope;
import org.exoplatform.services.log.ExoLogger;
import org.exoplatform.services.log.Log;

import lombok.Setter;

/**
 * Counts the attempts of a user in the settings store:
 * {@code meeds.apiKey.otp.maxTentatives.count} attempts are allowed, and they
 * are forgotten {@code meeds.apiKey.otp.maxTentatives.ttl} minutes after the
 * last one. The count of a user is one setting of the global context, in a
 * scope of each thing counted, whose value is the end of its window and the
 * number of attempts, as {@code <expiry>:<count>}.
 * <p>
 * The count is written with {@link SettingService#setIfAbsent} and
 * {@link SettingService#replace}, so the callers of this service run with no
 * transaction active.
 */
@Service
public class AttemptCountService {

  private static final Log    LOG              = ExoLogger.getLogger(AttemptCountService.class);

  private static final String SCOPE_PREFIX     = "attemptCount.";

  private static final char   EXPIRY_SEPARATOR = ':';

  /**
   * Writes of a count that other attempts may win before the attempt is refused
   */
  private static final int    MAX_WRITES       = 5;

  @Autowired
  private SettingService      settingService;

  /**
   * Minutes a count lives after the last attempt
   */
  @Value("${meeds.apiKey.otp.maxTentatives.ttl:5}")
  @Setter
  private long                attemptsTtl;

  @Value("${meeds.apiKey.otp.maxTentatives.count:5}")
  @Setter
  private long                maxAttempts;

  /**
   * Counts an attempt, before it is checked
   *
   * @param userName user login
   * @param attemptName name of what is counted
   * @return true when the attempt is counted and may be checked, false when the
   *         allowed attempts are taken or the count could not be stored
   */
  public boolean countAttempt(String userName, String attemptName) {
    Scope scope = getScope(attemptName);
    try {
      for (int write = 0; write < MAX_WRITES; write++) {
        SettingValue<?> stored = settingService.getFromStore(Context.GLOBAL, scope, userName);
        long count = getCount(stored);
        if (count >= maxAttempts) {
          return false;
        }
        if (writeCount(scope, userName, stored, count + 1)) {
          return true;
        }
      }
      LOG.warn("Attempt of user {} refused, its count changed at each of the {} writes", userName, MAX_WRITES);
    } catch (RuntimeException e) {
      LOG.warn("Attempt of user {} refused, its count could not be stored", userName, e);
    }
    return false;
  }

  /**
   * Whether another attempt would be counted, for a caller that drops what is
   * checked once the last allowed attempt is taken
   *
   * @param userName user login
   * @param attemptName name of what is counted
   * @return false when the allowed attempts are taken or the count could not be
   *         read
   */
  public boolean hasAttemptsLeft(String userName, String attemptName) {
    try {
      return getCount(settingService.getFromStore(Context.GLOBAL, getScope(attemptName), userName)) < maxAttempts;
    } catch (RuntimeException e) {
      LOG.warn("Error reading the attempts of user {}", userName, e);
      return false;
    }
  }

  /**
   * Forgets the attempts of a user, once an attempt succeeded. A count that
   * can't be removed ends with its window.
   *
   * @param userName user login
   * @param attemptName name of what is counted
   */
  public void resetAttempts(String userName, String attemptName) {
    try {
      settingService.remove(Context.GLOBAL, getScope(attemptName), userName);
    } catch (RuntimeException e) {
      LOG.warn("Error forgetting the attempts of user {}", userName, e);
    }
  }

  private long getCount(SettingValue<?> stored) {
    if (stored == null) {
      return 0;
    }
    String value = stored.getValue().toString();
    int separator = value.indexOf(EXPIRY_SEPARATOR);
    long expiry = Long.parseLong(value.substring(0, separator));
    return expiry > System.currentTimeMillis() ? Long.parseLong(value.substring(separator + 1)) : 0;
  }

  private boolean writeCount(Scope scope, String userName, SettingValue<?> stored, long count) {
    SettingValue<String> counted = SettingValue.create(String.valueOf(System.currentTimeMillis() + attemptsTtl * 60000)
        + EXPIRY_SEPARATOR + count);
    return stored == null ? settingService.setIfAbsent(Context.GLOBAL, scope, userName, counted)
                          : settingService.replace(Context.GLOBAL, scope, userName, stored, counted);
  }

  private Scope getScope(String attemptName) {
    return Scope.APPLICATION.id(SCOPE_PREFIX + attemptName);
  }

}
