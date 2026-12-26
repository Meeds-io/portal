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
package org.exoplatform.commons.cache.future;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.ObjectInputStream;
import java.io.ObjectOutputStream;
import java.io.Serializable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import org.exoplatform.services.cache.ExoCache;
import org.exoplatform.services.cache.concurrent.ConcurrentFIFOExoCache;
import org.exoplatform.services.cache.invalidation.AsyncInvalidationExoCache;
import org.exoplatform.services.cache.invalidation.HashCode;
import org.exoplatform.services.cache.invalidation.InvalidationExoCache;

/**
 * A value loaded on a node while another one changes it, on an asynchronously
 * invalidated cache of two nodes.
 */
class FutureExoCacheDuringRemoteChangeTest {

  private static final String                       KEY          = "key";

  private final AtomicReference<String>             database     = new AtomicReference<>("former");

  private final AtomicInteger                       loads        = new AtomicInteger();

  private final CountDownLatch                      loading      = new CountDownLatch(1);

  private final CountDownLatch                      release      = new CountDownLatch(1);

  private boolean                                   blockFirstLoad;

  private Runnable                                  beforeWrite  = () -> {
                                                                 };

  private Runnable                                  afterWrite   = () -> {
                                                                 };

  private AsyncInvalidationExoCache<String, String> writer;

  private AsyncInvalidationExoCache<String, String> reader;

  @BeforeEach
  void linkTheNodes() {
    LinkedCache<String> writerNode = new LinkedCache<>();
    LinkedCache<String> readerNode = new LinkedCache<>();
    writerNode.other = readerNode;
    readerNode.other = writerNode;
    writer = new AsyncInvalidationExoCache<>(writerNode);
    reader = new AsyncInvalidationExoCache<String, String>(readerNode) {
      @Override
      public void putLocal(String key, String value) {
        beforeWrite.run();
        super.putLocal(key, value);
        afterWrite.run();
      }
    };
  }

  @Test
  void testAValueRemovedByAnotherNodeWhileItLoadsIsNotKept() throws Exception {
    assertAForgottenLoadIsNotKept(() -> writer.remove(KEY));
  }

  @Test
  void testAValueClearedByAnotherNodeWhileItLoadsIsNotKept() throws Exception {
    assertAForgottenLoadIsNotKept(() -> writer.clearCache());
  }

  @Test
  void testARemovalArrivingBeforeTheWriteLeavesNothing() {
    FutureExoCache<String, String, Object> cache = futureCache(reader);
    beforeWrite = this::changeOnAnotherNode;

    assertEquals("former", cache.get(null, KEY));

    beforeWrite = () -> {
    };
    assertNull(reader.get(KEY));
    assertEquals("new", cache.get(null, KEY));
    assertEquals(2, loads.get());
  }

  @Test
  void testARemovalArrivingAfterTheWriteLeavesNothing() {
    FutureExoCache<String, String, Object> cache = futureCache(reader);
    afterWrite = this::changeOnAnotherNode;

    assertEquals("former", cache.get(null, KEY));

    afterWrite = () -> {
    };
    assertNull(reader.get(KEY));
    assertEquals("new", cache.get(null, KEY));
  }

  @Test
  void testAClearArrivingBeforeTheWriteLeavesNothing() {
    FutureExoCache<String, String, Object> cache = futureCache(reader);
    beforeWrite = this::clearOnAnotherNode;

    assertEquals("former", cache.get(null, KEY));

    beforeWrite = () -> {
    };
    assertNull(reader.get(KEY));
    assertEquals("new", cache.get(null, KEY));
  }

  @Test
  void testAClearArrivingAfterTheWriteLeavesNothing() {
    FutureExoCache<String, String, Object> cache = futureCache(reader);
    afterWrite = this::clearOnAnotherNode;

    assertEquals("former", cache.get(null, KEY));

    afterWrite = () -> {
    };
    assertNull(reader.get(KEY));
    assertEquals("new", cache.get(null, KEY));
  }

  @Test
  void testAReaderWaitingForAForgottenLoadGetsItsValue() throws Exception {
    FutureExoCache<String, String, Object> cache = futureCache(reader);
    blockFirstLoad = true;
    AtomicReference<String> first = new AtomicReference<>();
    AtomicReference<String> waiting = new AtomicReference<>();
    Thread firstThread = new Thread(() -> first.set(cache.get(null, KEY)));
    Thread waitingThread = new Thread(() -> waiting.set(cache.get(null, KEY)));
    firstThread.start();
    try {
      assertTrue(loading.await(10, TimeUnit.SECONDS));
      waitingThread.start();
      awaitParked(waitingThread);
      changeOnAnotherNode();
    } finally {
      release.countDown();
      firstThread.join(10000);
      waitingThread.join(10000);
    }

    assertEquals("former", first.get());
    assertEquals("former", waiting.get());
    assertEquals(1, loads.get());
    assertNull(reader.get(KEY));
  }

  @Test
  void testAReaderArrivingAfterTheChangeStartsItsOwnLoad() throws Exception {
    FutureExoCache<String, String, Object> cache = futureCache(reader);
    blockFirstLoad = true;
    AtomicReference<String> late = new AtomicReference<>();
    Thread firstThread = new Thread(() -> cache.get(null, KEY));
    Thread lateThread = new Thread(() -> late.set(cache.get(null, KEY)));
    firstThread.start();
    try {
      assertTrue(loading.await(10, TimeUnit.SECONDS));
      changeOnAnotherNode();
      lateThread.start();
      lateThread.join(10000);
      assertEquals("new", late.get(), "A reader arriving after the change doesn't wait for the forgotten load");
    } finally {
      release.countDown();
      firstThread.join(10000);
      lateThread.join(10000);
    }

    assertEquals(2, loads.get());
    assertEquals("new", cache.get(null, KEY));
    assertEquals(2, loads.get(), "The forgotten load left the newer value in place");
  }

  @Test
  void testALoadNobodyForgetsIsKept() {
    assertKept(reader);
  }

  @Test
  void testALoadOfACacheOfOneServerIsKept() {
    assertKept(new ConcurrentFIFOExoCache<String, String>(100));
  }

  @Test
  @SuppressWarnings({ "unchecked", "rawtypes" })
  void testALoadOfACacheThatAnnouncesNothingIsKept() {
    assertKept(new InvalidationExoCache<>((ExoCache) new LinkedCache<String>()));
  }

  @Test
  void testAFutureMapForgetsAValueWrittenWhileItWasForgotten() {
    AtomicReference<FutureMap<String, String, Object>> reference = new AtomicReference<>();
    reference.set(new FutureMap<>((context, key) -> database.get()) {
      @Override
      protected void putOnly(String key, String value) {
        reference.get().removeFuture(key);
        super.putOnly(key, value);
      }
    });

    assertEquals("former", reference.get().get(null, KEY));

    assertNull(reference.get().get(KEY));
  }

  private void assertKept(ExoCache<String, String> exoCache) {
    FutureExoCache<String, String, Object> cache = futureCache(exoCache);

    assertEquals("former", cache.get(null, KEY));
    assertEquals("former", cache.get(null, KEY));

    assertEquals(1, loads.get());
  }

  private void assertAForgottenLoadIsNotKept(Runnable change) throws InterruptedException {
    AtomicInteger writes = new AtomicInteger();
    beforeWrite = writes::incrementAndGet;
    FutureExoCache<String, String, Object> cache = futureCache(reader);
    blockFirstLoad = true;
    AtomicReference<String> former = new AtomicReference<>();
    Thread readerThread = new Thread(() -> former.set(cache.get(null, KEY)));
    readerThread.start();
    try {
      assertTrue(loading.await(10, TimeUnit.SECONDS));
      database.set("new");
      change.run();
    } finally {
      release.countDown();
      readerThread.join(10000);
    }

    assertEquals("former", former.get(), "The load in flight returns its value to its reader");
    assertEquals(0, writes.get(), "A load forgotten before it writes writes nothing");
    assertNull(reader.get(KEY));
    assertEquals("new", cache.get(null, KEY));
  }

  private void changeOnAnotherNode() {
    database.set("new");
    writer.remove(KEY);
  }

  private void clearOnAnotherNode() {
    database.set("new");
    writer.clearCache();
  }

  private void awaitParked(Thread thread) throws InterruptedException {
    long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(10);
    while (thread.getState() != Thread.State.WAITING && System.nanoTime() < deadline) {
      Thread.sleep(5);
    }
    assertEquals(Thread.State.WAITING, thread.getState());
  }

  private FutureExoCache<String, String, Object> futureCache(ExoCache<String, String> exoCache) {
    Loader<String, String, Object> loader = (context, key) -> {
      String value = database.get();
      if (loads.incrementAndGet() == 1 && blockFirstLoad) {
        loading.countDown();
        assertTrue(release.await(10, TimeUnit.SECONDS));
      }
      return value;
    };
    return new FutureExoCache<>(loader, exoCache);
  }

  /**
   * The replicated cache of a node, which sends its puts to the other node, its
   * values left out as a replicated Infinispan cache leaves them out of an
   * invalidation hash.
   */
  private static class LinkedCache<K extends Serializable> extends ConcurrentFIFOExoCache<K, HashCode<String>> {

    private LinkedCache<K> other;

    LinkedCache() {
      super("invalidated", 100);
    }

    @Override
    public void put(K key, HashCode<String> value) {
      super.put(key, value);
      if (other != null) {
        other.receive(overTheWire(key), overTheWire(value));
      }
    }

    private void receive(K key, HashCode<String> value) {
      super.put(key, value);
    }

    @SuppressWarnings("unchecked")
    private static <T> T overTheWire(T value) {
      try {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (ObjectOutputStream out = new ObjectOutputStream(bytes)) {
          out.writeObject(value);
        }
        return (T) new ObjectInputStream(new ByteArrayInputStream(bytes.toByteArray())).readObject();
      } catch (IOException | ClassNotFoundException e) {
        throw new IllegalStateException(e);
      }
    }
  }
}
