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
package io.meeds.web.security.service;

import java.util.List;

import org.apache.commons.lang3.StringUtils;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import io.meeds.web.security.plugin.OtpPlugin;

import lombok.Getter;
import lombok.Setter;
import lombok.SneakyThrows;

@Service
public class OtpService {

  /**
   * Name under which the attempts at a one-time code are counted
   */
  private static final String OTP_ATTEMPTS = "otp";

  @Autowired
  private AttemptCountService attemptCountService;

  @Autowired(required = false)
  @Getter
  @Setter
  private List<OtpPlugin>     otpPlugins;

  @SneakyThrows
  public void sendOtpCode(String userName, String otpMethod) {
    OtpPlugin otpPlugin = getOtpPlugin(otpMethod);
    if (otpPlugin == null) {
      throw new IllegalAccessException();
    }
    otpPlugin.generateOtpCode(userName);
  }

  /**
   * Validates a code. The attempt is counted by {@link AttemptCountService}
   * before the code is checked, and the count is removed once the code is
   * right. A caller which has a transaction open is refused, so this method is
   * called outside one.
   *
   * @param userName user login
   * @param otpMethod OTP method name
   * @param otpCode code to validate
   * @throws IllegalAccessException when the code is blank, wrong or expired,
   *           when the user exceeded the allowed attempts, or when the attempt
   *           could not be counted
   */
  public void validateOtp(String userName, String otpMethod, String otpCode) throws IllegalAccessException {
    if (StringUtils.isBlank(otpCode)) {
      throw new IllegalAccessException();
    }
    OtpPlugin otpPlugin = getOtpPlugin(otpMethod);
    // The attempt is counted before the code is checked
    if (!attemptCountService.countAttempt(userName, OTP_ATTEMPTS)
        || otpPlugin == null
        || !otpPlugin.validateOtp(userName, otpCode)) {
      throw new IllegalAccessException();
    }
    attemptCountService.resetAttempts(userName, OTP_ATTEMPTS);
  }

  /**
   * Validates the code as {@link #validateOtp(String, String, String)} does,
   * then consumes it, so that the same code never validates a second time.
   * Two concurrent validations of one code on the same node see one winner:
   * the loser is refused like a wrong code, without counting as a failed
   * attempt. A caller which has a transaction open is refused, so this method
   * is called outside one.
   *
   * @param userName user login
   * @param otpMethod OTP method name
   * @param otpCode code to validate
   * @throws IllegalAccessException when the code is blank, wrong, expired,
   *           already consumed, when the user exceeded the allowed attempts, or
   *           when the attempt could not be counted
   */
  public void validateAndConsumeOtp(String userName, String otpMethod, String otpCode) throws IllegalAccessException {
    validateOtp(userName, otpMethod, otpCode);
    if (!consumeOtp(userName, otpMethod, otpCode)) {
      throw new IllegalAccessException();
    }
  }

  /**
   * Consumes a code already validated, for a flow that writes between its
   * validation and the consumption
   *
   * @param userName user login
   * @param otpMethod OTP method name
   * @param otpCode validated code
   * @return true when this call consumed the code, false when it was no longer
   *         there or the method is unknown
   */
  public boolean consumeOtp(String userName, String otpMethod, String otpCode) {
    OtpPlugin otpPlugin = getOtpPlugin(otpMethod);
    return otpPlugin != null && otpPlugin.consumeOtp(userName, otpCode);
  }

  private OtpPlugin getOtpPlugin(String otpMethod) {
    return otpPlugins.stream()
                     .filter(p -> p.getName().equals(otpMethod))
                     .findFirst()
                     .orElse(null);
  }

}
