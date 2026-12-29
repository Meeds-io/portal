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

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import static io.meeds.web.security.service.AttemptCountServiceTest.inTheWindow;

import java.util.Arrays;
import java.util.Collections;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.Mock;
import org.mockito.junit.MockitoJUnitRunner;
import org.springframework.test.util.ReflectionTestUtils;

import org.exoplatform.commons.api.settings.SettingService;

import io.meeds.web.security.plugin.OtpPlugin;

import lombok.SneakyThrows;

@RunWith(MockitoJUnitRunner.Silent.class)
public class OtpServiceTest {

  private static final String       KEY    = "attemptCount.otp/john";

  private final Map<String, String> counts = new ConcurrentHashMap<>();

  private final SettingService      store  = AttemptCountServiceTest.storeOn(counts);

  @Mock
  private OtpPlugin                 otpPlugin;

  private OtpService                otpService;

  @Before
  public void setUp() {
    otpService = new OtpService();
    ReflectionTestUtils.setField(otpService, "attemptCountService", AttemptCountServiceTest.countServiceOn(store, 3));
    otpService.setOtpPlugins(Arrays.asList(otpPlugin));

    when(otpPlugin.getName()).thenReturn("sms");
  }

  @Test
  public void testSendOtpCodeSuccess() {
    otpService.sendOtpCode("john", "sms");
    verify(otpPlugin).generateOtpCode("john");
  }

  @Test(expected = IllegalAccessException.class)
  @SneakyThrows
  public void testSendOtpCodeNoPluginFoundThrowsException() {
    otpService.setOtpPlugins(Collections.emptyList());
    otpService.sendOtpCode("john", "email");
  }

  @Test
  public void testValidateOtpBlankCodeThrowsException() {
    assertThrows(IllegalAccessException.class, () -> otpService.validateOtp("john", "sms", " "));

    assertNull("A blank code is no attempt", counts.get(KEY));
  }

  @Test
  public void testValidateOtpTooManyAttemptsThrowsException() {
    counts.put(KEY, inTheWindow(3));

    assertThrows(IllegalAccessException.class, () -> otpService.validateOtp("john", "sms", "1234"));

    verify(otpPlugin, never()).validateOtp(anyString(), anyString());
  }

  @Test
  public void testValidateOtpNoPluginFoundThrowsException() {
    otpService.setOtpPlugins(Collections.emptyList());

    assertThrows(IllegalAccessException.class, () -> otpService.validateOtp("john", "sms", "1234"));
  }

  @Test
  public void testValidateOtpPluginInvalidatesCodeIncrementsCounter() {
    counts.put(KEY, inTheWindow(1));
    when(otpPlugin.validateOtp("john", "1234")).thenReturn(false);

    assertThrows(IllegalAccessException.class, () -> otpService.validateOtp("john", "sms", "1234"));

    assertTrue(counts.get(KEY), counts.get(KEY).endsWith(":2"));
  }

  @Test
  @SneakyThrows
  public void testValidateOtpPluginValidatesCodeResetsCounter() {
    counts.put(KEY, inTheWindow(1));
    when(otpPlugin.validateOtp("john", "1234")).thenReturn(true);

    otpService.validateOtp("john", "sms", "1234");

    assertNull(counts.get(KEY));
  }

  @Test
  public void testValidateOtpRefusesTheCodeUncheckedWhenTheStoreFails() {
    doThrow(new IllegalStateException("database down")).when(store).getFromStore(any(), any(), anyString());

    assertThrows(IllegalAccessException.class, () -> otpService.validateOtp("john", "sms", "1234"));

    verify(otpPlugin, never()).validateOtp(anyString(), anyString());
  }

  @Test
  @SneakyThrows
  public void testValidateAndConsumeOtpConsumesTheCode() {
    when(otpPlugin.validateOtp("john", "1234")).thenReturn(true);
    when(otpPlugin.consumeOtp("john", "1234")).thenReturn(true);

    otpService.validateAndConsumeOtp("john", "sms", "1234");

    verify(otpPlugin).consumeOtp("john", "1234");
  }

  /**
   * Two validations of one code: the first consumes it, the second finds it
   * gone and is refused like a wrong code, without counting a failed attempt
   */
  @Test
  @SneakyThrows
  public void testValidateAndConsumeOtpHasOneWinnerPerCode() {
    when(otpPlugin.validateOtp("john", "1234")).thenReturn(true);
    when(otpPlugin.consumeOtp("john", "1234")).thenReturn(true, false);

    otpService.validateAndConsumeOtp("john", "sms", "1234");
    try {
      otpService.validateAndConsumeOtp("john", "sms", "1234");
      fail("A consumed code must not validate twice");
    } catch (IllegalAccessException e) {
      // Expected
    }
    assertNull("No failed attempt is left counted", counts.get(KEY));
  }

  @Test
  @SneakyThrows
  public void testValidateAndConsumeOtpKeepsTheCodeOnWrongCode() {
    when(otpPlugin.validateOtp("john", "0000")).thenReturn(false);
    try {
      otpService.validateAndConsumeOtp("john", "sms", "0000");
      fail("A wrong code must be refused");
    } catch (IllegalAccessException e) {
      // Expected
    }
    verify(otpPlugin, never()).consumeOtp(anyString(), anyString());
    assertTrue(counts.get(KEY), counts.get(KEY).endsWith(":1"));
  }

  @Test
  @SneakyThrows
  public void testValidateAndConsumeOtpRefusesThrottledUserWithoutConsuming() {
    counts.put(KEY, inTheWindow(3));
    try {
      otpService.validateAndConsumeOtp("john", "sms", "1234");
      fail("A throttled user must be refused");
    } catch (IllegalAccessException e) {
      // Expected
    }
    verify(otpPlugin, never()).validateOtp(anyString(), anyString());
    verify(otpPlugin, never()).consumeOtp(anyString(), anyString());
  }

  @Test
  public void testConsumeOtpOfUnknownMethodConsumesNothing() {
    assertFalse(otpService.consumeOtp("john", "email", "1234"));
    verify(otpPlugin, never()).consumeOtp(anyString(), anyString());
  }

  @Test
  public void testConsumeOtpDelegatesToThePlugin() {
    when(otpPlugin.consumeOtp("john", "1234")).thenReturn(true);
    assertTrue(otpService.consumeOtp("john", "sms", "1234"));
  }

  @Test
  public void testDefaultPluginConsumptionHasNothingToConsume() {
    OtpPlugin plugin = mock(OtpPlugin.class, org.mockito.Mockito.CALLS_REAL_METHODS);
    assertTrue(plugin.consumeOtp("john", "1234"));
    assertEquals(0, plugin.getCodeTtlMinutes());
    assertEquals(0, plugin.getSendIntervalSeconds());
  }

  /**
   * Wrong codes sent in parallel each count as an attempt: once the allowed
   * attempts are taken, the others are refused before their code is checked.
   * Counted after the check, every request would read the same count and all
   * of them would reach the check.
   */
  @Test
  public void testConcurrentWrongCodesEachCountAsAnAttempt() throws Exception {
    int requests = 8;
    CountDownLatch allSent = new CountDownLatch(requests);
    AtomicInteger checkedCodes = new AtomicInteger();
    when(otpPlugin.validateOtp("john", "0000")).thenAnswer(invocation -> {
      checkedCodes.incrementAndGet();
      allSent.await(2, TimeUnit.SECONDS);
      return false;
    });

    ExecutorService executor = Executors.newFixedThreadPool(requests);
    try {
      for (int i = 0; i < requests; i++) {
        executor.execute(() -> {
          try {
            allSent.countDown();
            otpService.validateOtp("john", "sms", "0000");
          } catch (IllegalAccessException e) {
            // refused, as every wrong code is
          }
        });
      }
    } finally {
      executor.shutdown();
      assertTrue(executor.awaitTermination(10, TimeUnit.SECONDS));
    }

    assertEquals(3, checkedCodes.get());
    assertTrue(counts.get(KEY).endsWith(":3"));
  }

}
