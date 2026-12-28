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
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Supplier;

import org.bouncycastle.crypto.params.Argon2Parameters;
import org.junit.Test;
import org.picketlink.idm.api.Attribute;
import org.picketlink.idm.api.AttributesManager;
import org.picketlink.idm.api.IdentitySession;

import org.gatein.portal.idm.impl.credential.HashRefusedException;

public class Argon2IdPasswordEncoderBoundTest {

  private static final int PERMITS = 2;

  private Semaphore        permits = new Semaphore(PERMITS, true);

  /**
   * On one processor, where one hash takes up to 0.14 s, the sign-ins that the
   * 200 request threads of Tomcat's default let wait at once all get their turn
   * within the wait, which ends before a reverse proxy's usual 60 s
   */
  @Test
  public void testDefaultWaitServesTheRequestThreadsOnOneProcessor() {
    assertTrue(Argon2IdPasswordEncoder.HASH_WAIT_TIMEOUT > 200 * 140);
    assertTrue(Argon2IdPasswordEncoder.HASH_WAIT_TIMEOUT < 60000);
  }

  @Test
  public void testDefaultBoundIsFairAndSizedOnTheProcessors() {
    assertTrue(Argon2IdPasswordEncoder.HASH_PERMITS.isFair());
    assertEquals(Math.max(2, Runtime.getRuntime().availableProcessors()),
                 Argon2IdPasswordEncoder.HASH_PERMITS.availablePermits());
  }

  @Test
  public void testNoMoreHashesAtOnceThanPermitsAndPermitsGivenBack() throws Exception {
    int threads = PERMITS + 1;
    CountDownLatch bounded = new CountDownLatch(PERMITS);
    CountDownLatch release = new CountDownLatch(1);
    AtomicInteger running = new AtomicInteger();
    AtomicInteger maxRunning = new AtomicInteger();
    AtomicInteger hashes = new AtomicInteger();
    Argon2IdPasswordEncoder encoder = new Argon2IdPasswordEncoder(permits, 10000L) {
      @Override
      byte[] hash(Argon2Parameters parameters, String rawPassword) {
        hashes.incrementAndGet();
        maxRunning.accumulateAndGet(running.incrementAndGet(), Math::max);
        bounded.countDown();
        try {
          release.await(10, TimeUnit.SECONDS);
        } catch (InterruptedException e) {
          Thread.currentThread().interrupt();
        } finally {
          running.decrementAndGet();
        }
        // Ends the computation before the hash is encrypted, which needs a
        // container
        throw new UnsupportedOperationException("hash not computed");
      }
    };
    initialize(encoder, null);

    ExecutorService executor = Executors.newFixedThreadPool(threads);
    try {
      List<Future<String>> results = new ArrayList<>();
      for (int i = 0; i < threads; i++) {
        results.add(executor.submit(() -> encoder.prepareEncoding("user", "Password1234", salt -> {}).get()));
      }
      assertTrue(bounded.await(10, TimeUnit.SECONDS));
      long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(10);
      while (!permits.hasQueuedThreads() && running.get() <= PERMITS && System.nanoTime() < deadline) {
        Thread.onSpinWait();
      }
      assertTrue(permits.hasQueuedThreads());
      assertEquals(PERMITS, running.get());

      release.countDown();
      for (Future<String> result : results) {
        assertTrue(failure(result) instanceof UnsupportedOperationException);
      }
    } finally {
      release.countDown();
      executor.shutdownNow();
    }
    assertEquals(threads, hashes.get());
    assertEquals(PERMITS, maxRunning.get());
    assertEquals(PERMITS, permits.availablePermits());
  }

  @Test
  public void testSaltReadWithoutAPermit() throws Exception {
    AtomicInteger permitsAtSaltRead = new AtomicInteger(-1);
    Argon2IdPasswordEncoder encoder = new Argon2IdPasswordEncoder(permits, 0L);
    initialize(encoder, permitsAtSaltRead);

    encoder.prepareEncoding("user", "Password1234", salt -> {});

    assertEquals(PERMITS, permitsAtSaltRead.get());
    assertEquals(PERMITS, permits.availablePermits());
  }

  @Test
  public void testHashRefusedAfterTheWaitWithoutAPermit() throws Exception {
    Argon2IdPasswordEncoder encoder = new Argon2IdPasswordEncoder(permits, 1L);
    initialize(encoder, null);
    Supplier<String> hash = encoder.prepareEncoding("user", "Password1234", salt -> {});
    permits.acquire(PERMITS);

    assertThrows(HashRefusedException.class, hash::get);

    assertEquals(0, permits.availablePermits());
  }

  @Test
  public void testInterruptedWaitKeepsTheInterruptedStatus() throws Exception {
    Argon2IdPasswordEncoder encoder = new Argon2IdPasswordEncoder(permits, 10000L);
    initialize(encoder, null);
    Supplier<String> hash = encoder.prepareEncoding("user", "Password1234", salt -> {});
    permits.acquire(PERMITS);

    Thread.currentThread().interrupt();
    try {
      assertThrows(IllegalStateException.class, hash::get);
    } finally {
      assertTrue(Thread.interrupted());
    }

    assertEquals(0, permits.availablePermits());
  }

  @Test
  public void testPasswordWriteDoesNotWaitForAPermit() throws Exception {
    AtomicInteger hashes = new AtomicInteger();
    Argon2IdPasswordEncoder encoder = new Argon2IdPasswordEncoder(permits, 1L) {
      @Override
      byte[] hash(Argon2Parameters parameters, String rawPassword) {
        hashes.incrementAndGet();
        throw new UnsupportedOperationException("hash not computed");
      }
    };
    initialize(encoder, null);
    permits.acquire(PERMITS);

    assertThrows(UnsupportedOperationException.class, () -> encoder.encodeCredential("user", "Password1234"));

    assertEquals(1, hashes.get());
  }

  @Test
  public void testNewSaltGivenToTheCallerOrStoredByAPasswordWrite() throws Exception {
    IdentitySession identitySession = mock(IdentitySession.class);
    AttributesManager attributesManager = mock(AttributesManager.class);
    when(identitySession.getAttributesManager()).thenReturn(attributesManager);
    Argon2IdPasswordEncoder encoder = new Argon2IdPasswordEncoder(permits, 0L) {
      @Override
      byte[] hash(Argon2Parameters parameters, String rawPassword) {
        throw new UnsupportedOperationException("hash not computed");
      }
    };
    encoder.initialize(new HashMap<>(), null);
    encoder.setIdentitySession(identitySession);
    List<String> newSalts = new ArrayList<>();

    encoder.prepareEncoding("user", "Password1234", newSalts::add);

    assertEquals(1, newSalts.size());
    verify(attributesManager, never()).addAttribute(anyString(), anyString(), anyString());

    assertThrows(UnsupportedOperationException.class, () -> encoder.encodeCredential("user", "Password1234"));

    verify(attributesManager).addAttribute(eq("user"), eq("passwordSalt128"), anyString());
  }

  private void initialize(Argon2IdPasswordEncoder encoder, AtomicInteger permitsAtSaltRead) throws Exception {
    IdentitySession identitySession = mock(IdentitySession.class);
    AttributesManager attributesManager = mock(AttributesManager.class);
    Attribute salt = mock(Attribute.class);
    when(salt.getValue()).thenReturn("7f33a8dddac20d3b2b8e058be59d1a36");
    when(attributesManager.getAttribute("user", "passwordSalt128")).thenAnswer(invocation -> {
      if (permitsAtSaltRead != null) {
        permitsAtSaltRead.set(permits.availablePermits());
      }
      return salt;
    });
    when(identitySession.getAttributesManager()).thenReturn(attributesManager);
    encoder.initialize(new HashMap<>(), null);
    encoder.setIdentitySession(identitySession);
  }

  private Throwable failure(Future<String> result) throws Exception {
    try {
      result.get(10, TimeUnit.SECONDS);
      return null;
    } catch (ExecutionException e) {
      return e.getCause();
    }
  }
}
