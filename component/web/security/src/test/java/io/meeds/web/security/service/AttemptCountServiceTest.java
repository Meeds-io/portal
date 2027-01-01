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

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.same;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import org.junit.Test;
import org.mockito.AdditionalAnswers;
import org.mockito.invocation.InvocationOnMock;
import org.springframework.test.util.ReflectionTestUtils;

import org.exoplatform.commons.api.settings.SettingService;
import org.exoplatform.commons.api.settings.SettingValue;
import org.exoplatform.commons.api.settings.data.Context;
import org.exoplatform.commons.api.settings.data.Scope;

public class AttemptCountServiceTest {

  private static final String       NAME   = "otp";

  private static final String       KEY    = "attemptCount.otp/john";

  private final Map<String, String> counts = new ConcurrentHashMap<>();

  private final SettingService      store  = storeOn(counts);

  @Test
  public void testTwoServicesOnOneStoreCountTheSameAttempts() {
    AttemptCountService first = countServiceOn(store, 5);
    AttemptCountService second = countServiceOn(store, 5);

    for (int attempt = 0; attempt < 5; attempt++) {
      assertTrue((attempt % 2 == 0 ? first : second).countAttempt("john", NAME));
    }

    assertFalse(first.countAttempt("john", NAME));
    assertFalse(second.countAttempt("john", NAME));
    assertTrue(counts.get(KEY), counts.get(KEY).endsWith(":5"));
  }

  @Test
  public void testTwoAttemptsReadingOneCountAtOnceBothCount() throws Exception {
    assertEquals(2, countAtOnce(storeReadByBothBeforeEitherWrites(store), 5));

    assertTrue(counts.get(KEY), counts.get(KEY).endsWith(":2"));
  }

  @Test
  public void testTheLastAttemptIsTakenByOneOfTwoAttemptsReadingItAtOnce() throws Exception {
    counts.put(KEY, inTheWindow(4));

    assertEquals(1, countAtOnce(storeReadByBothBeforeEitherWrites(store), 5));

    assertTrue(counts.get(KEY), counts.get(KEY).endsWith(":5"));
  }

  @Test
  public void testAWriteLostToAnotherAttemptIsMadeAgainOnTheStoredCount() {
    counts.put(KEY, inTheWindow(1));
    doAnswer(invocation -> {
      counts.put(KEY, inTheWindow(2));
      return false;
    }).doAnswer(invocation -> counts.replace(key(invocation), value(invocation, 3), value(invocation, 4)))
      .when(store)
      .replace(any(), any(), anyString(), any(), any());

    assertTrue(countServiceOn(store, 5).countAttempt("john", NAME));

    assertTrue(counts.get(KEY), counts.get(KEY).endsWith(":3"));
  }

  @Test
  public void testAnAttemptIsRefusedAfterFiveLostWrites() {
    counts.put(KEY, inTheWindow(1));
    doReturn(false).when(store).replace(any(), any(), anyString(), any(), any());

    assertFalse(countServiceOn(store, 100).countAttempt("john", NAME));

    verify(store, times(5)).replace(any(), any(), anyString(), any(), any());
  }

  @Test
  public void testTheCountIsReadFromTheStoreAndNotFromTheCache() {
    counts.put(KEY, inTheWindow(1));
    // A cache still holding a count that was since removed and started again
    doReturn(SettingValue.create(inTheWindow(5))).when(store).get(any(), any(), anyString());

    assertTrue(countServiceOn(store, 5).countAttempt("john", NAME));

    assertTrue(counts.get(KEY), counts.get(KEY).endsWith(":2"));
  }

  @Test
  public void testAttemptsAreLeftUntilTheLastOneIsTaken() {
    counts.put(KEY, inTheWindow(3));
    AttemptCountService service = countServiceOn(store, 5);

    assertTrue(service.countAttempt("john", NAME));
    assertTrue(service.hasAttemptsLeft("john", NAME));
    assertTrue(service.countAttempt("john", NAME));
    assertFalse(service.hasAttemptsLeft("john", NAME));
  }

  @Test
  public void testNoAttemptIsLeftWhenTheCountCannotBeRead() {
    doThrow(new IllegalStateException("database down")).when(store).getFromStore(any(), any(), anyString());

    assertFalse(countServiceOn(store, 5).hasAttemptsLeft("john", NAME));
  }

  @Test
  public void testAnAttemptIsRefusedWhenTheCountCannotBeRead() {
    doThrow(new IllegalStateException("database down")).when(store).getFromStore(any(), any(), anyString());

    assertFalse(countServiceOn(store, 5).countAttempt("john", NAME));

    verify(store, never()).setIfAbsent(any(), any(), anyString(), any());
    verify(store, never()).replace(any(), any(), anyString(), any(), any());
  }

  @Test
  public void testAnAttemptIsRefusedWhenItsCountCannotBeStored() {
    doThrow(new IllegalStateException("database read-only")).when(store).setIfAbsent(any(), any(), anyString(), any());
    AttemptCountService service = countServiceOn(store, 5);

    assertFalse(service.countAttempt("john", NAME));

    counts.put(KEY, inTheWindow(1));
    doThrow(new IllegalStateException("database read-only")).when(store).replace(any(), any(), anyString(), any(), any());

    assertFalse(service.countAttempt("john", NAME));
  }

  @Test
  public void testAttemptsPastTheirWindowNoLongerCount() {
    counts.put(KEY, (System.currentTimeMillis() - 1000) + ":5");

    assertTrue(countServiceOn(store, 5).countAttempt("john", NAME));

    assertTrue(counts.get(KEY), counts.get(KEY).endsWith(":1"));
  }

  @Test
  public void testAttemptsInsideTheirWindowStillLock() {
    String stored = inTheWindow(5);
    counts.put(KEY, stored);

    assertFalse(countServiceOn(store, 5).countAttempt("john", NAME));

    assertEquals(stored, counts.get(KEY));
  }

  @Test
  public void testEachAttemptStartsTheWindowAgain() {
    counts.put(KEY, (System.currentTimeMillis() + 1000) + ":1");
    long before = System.currentTimeMillis();

    assertTrue(countServiceOn(store, 5).countAttempt("john", NAME));

    long expiry = Long.parseLong(counts.get(KEY).split(":")[0]);
    assertTrue(expiry >= before + 5 * 60000);
    assertTrue(expiry <= System.currentTimeMillis() + 5 * 60000);
  }

  @Test
  public void testResetForgetsTheAttempts() {
    counts.put(KEY, inTheWindow(5));
    AttemptCountService service = countServiceOn(store, 5);

    service.resetAttempts("john", NAME);

    assertTrue(counts.isEmpty());
    assertTrue(service.countAttempt("john", NAME));
  }

  @Test
  public void testAResetThatFailsLeavesTheCallerGoOn() {
    doThrow(new IllegalStateException("database down")).when(store).remove(any(Context.class), any(Scope.class), anyString());

    countServiceOn(store, 5).resetAttempts("john", NAME);

    verify(store).remove(any(Context.class), any(Scope.class), anyString());
  }

  /**
   * The counts are settings of the global context, one for each user and each
   * thing counted
   */
  @Test
  public void testEachUserAndEachThingCountedHasItsOwnCount() {
    AttemptCountService service = countServiceOn(store, 1);

    assertTrue(service.countAttempt("john", NAME));
    assertFalse(service.countAttempt("john", NAME));
    assertTrue(service.countAttempt("mary", NAME));
    assertTrue(service.countAttempt("john", "other"));

    assertEquals(3, counts.size());
    verify(store, times(3)).setIfAbsent(same(Context.GLOBAL), any(), anyString(), any());
  }

  static AttemptCountService countServiceOn(SettingService store, long maxAttempts) {
    AttemptCountService service = new AttemptCountService();
    ReflectionTestUtils.setField(service, "settingService", store);
    service.setMaxAttempts(maxAttempts);
    service.setAttemptsTtl(5);
    return service;
  }

  /**
   * A settings store held in a map, whose conditional writes are atomic. Its
   * keys are the scope of the setting and its name: {@code <scope>/<name>}.
   */
  static SettingService storeOn(Map<String, String> values) {
    SettingService store = mock(SettingService.class);
    when(store.getFromStore(any(), any(), anyString())).thenAnswer(invocation -> {
      String stored = values.get(key(invocation));
      return stored == null ? null : SettingValue.create(stored);
    });
    when(store.setIfAbsent(any(), any(), anyString(), any()))
        .thenAnswer(invocation -> values.putIfAbsent(key(invocation), value(invocation, 3)) == null);
    when(store.replace(any(), any(), anyString(), any(), any()))
        .thenAnswer(invocation -> values.replace(key(invocation), value(invocation, 3), value(invocation, 4)));
    doAnswer(invocation -> values.remove(key(invocation))).when(store)
                                                          .remove(any(Context.class), any(Scope.class), anyString());
    return store;
  }

  static String inTheWindow(int attempts) {
    return (System.currentTimeMillis() + 60000) + ":" + attempts;
  }

  private static String key(InvocationOnMock invocation) {
    return invocation.getArgument(1, Scope.class).getId() + "/" + invocation.getArgument(2, String.class);
  }

  private static String value(InvocationOnMock invocation, int argument) {
    return invocation.getArgument(argument, SettingValue.class).getValue().toString();
  }

  /**
   * The store, its first two reads returning only once both are made
   */
  private SettingService storeReadByBothBeforeEitherWrites(SettingService delegate) {
    CyclicBarrier bothRead = new CyclicBarrier(2);
    Map<Thread, Boolean> read = new ConcurrentHashMap<>();
    SettingService meeting = mock(SettingService.class, AdditionalAnswers.delegatesTo(delegate));
    doAnswer(invocation -> {
      SettingValue<?> stored = delegate.getFromStore(invocation.getArgument(0),
                                                     invocation.getArgument(1),
                                                     invocation.getArgument(2));
      if (read.putIfAbsent(Thread.currentThread(), true) == null) {
        bothRead.await(10, TimeUnit.SECONDS);
      }
      return stored;
    }).when(meeting).getFromStore(any(), any(), anyString());
    return meeting;
  }

  private int countAtOnce(SettingService sharedStore, long maxAttempts) throws Exception {
    ExecutorService callers = Executors.newFixedThreadPool(2);
    try {
      Future<Boolean> first = callers.submit(() -> countServiceOn(sharedStore, maxAttempts).countAttempt("john", NAME));
      Future<Boolean> second = callers.submit(() -> countServiceOn(sharedStore, maxAttempts).countAttempt("john", NAME));
      return (first.get(30, TimeUnit.SECONDS) ? 1 : 0) + (second.get(30, TimeUnit.SECONDS) ? 1 : 0);
    } finally {
      callers.shutdownNow();
    }
  }

}
