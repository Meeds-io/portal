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
package org.exoplatform.commons.file.resource;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.nio.file.attribute.PosixFilePermissions;
import java.time.Duration;
import java.util.Arrays;
import java.util.Map;
import java.util.Random;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.locks.ReentrantLock;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import org.exoplatform.commons.file.services.BinarySizeMismatchException;
import org.exoplatform.commons.file.services.FileNotReadyException;

/**
 * The local copies of the database store, over a store held in memory that
 * counts its range reads. The range query itself is run by its engine in
 * RdbmsResourceProviderStreamTest.
 */
public class RdbmsBinaryCopiesTest {

  private static final int          CHUNK   = 1024;

  private static final Duration     LONG    = Duration.ofSeconds(30);

  @TempDir
  Path                              parent;

  private Path                      directory;

  private final Map<String, byte[]> store   = new ConcurrentHashMap<>();

  private final AtomicInteger       queries = new AtomicInteger();

  private final AtomicInteger       probes  = new AtomicInteger();

  private volatile Runnable         beforeQuery;

  private ExecutorService           executor;

  @BeforeEach
  public void setUp() {
    directory = parent.resolve("copies");
    executor = Executors.newFixedThreadPool(2);
  }

  @AfterEach
  public void tearDown() {
    executor.shutdownNow();
  }

  @Test
  public void aThreeChunkBinaryIsCopiedByThreeQueriesThenReadWithNone() throws Exception {
    byte[] content = put("a", 3 * CHUNK);
    RdbmsBinaryCopies copies = copies(Long.MAX_VALUE, LONG, LONG, LONG);

    assertArrayEquals(content, read(copies.open("a", content.length)));
    assertEquals(3, queries.get());

    assertArrayEquals(content, read(copies.open("a", content.length)));
    assertEquals(3, queries.get());
    assertFalse(Files.exists(directory.resolve("a.tmp")));
  }

  @Test
  public void aLastChunkShorterThanTheOthersIsCopied() throws Exception {
    byte[] content = put("a", 2 * CHUNK + 10);
    RdbmsBinaryCopies copies = copies(Long.MAX_VALUE, LONG, LONG, LONG);

    assertArrayEquals(content, read(copies.open("a", content.length)));
    assertEquals(3, queries.get());
  }

  @Test
  public void concurrentFirstReadsMakeOneCopy() throws Exception {
    byte[] content = put("a", 4 * CHUNK);
    RdbmsBinaryCopies copies = copies(Long.MAX_VALUE, LONG, LONG, LONG);
    beforeQuery = () -> sleep(30);

    Future<byte[]> first = executor.submit(() -> read(copies.open("a", content.length)));
    Future<byte[]> second = executor.submit(() -> read(copies.open("a", content.length)));

    assertArrayEquals(content, first.get(20, TimeUnit.SECONDS));
    assertArrayEquals(content, second.get(20, TimeUnit.SECONDS));
    assertEquals(4, queries.get());
  }

  @Test
  public void aBinaryRemovedBetweenTwoQueriesIsAnsweredAsMissingAndLeavesNoFile() throws Exception {
    put("a", 3 * CHUNK);
    RdbmsBinaryCopies copies = copies(Long.MAX_VALUE, LONG, LONG, LONG);
    beforeQuery = () -> {
      if (queries.get() == 1) {
        store.remove("a");
      }
    };

    assertNull(copies.open("a", 3 * CHUNK));
    assertFalse(Files.exists(directory.resolve("a")));
    assertFalse(Files.exists(directory.resolve("a.tmp")));
  }

  @Test
  public void aBinaryTheStoreDoesNotHoldIsAnsweredAsMissing() throws Exception {
    RdbmsBinaryCopies copies = copies(Long.MAX_VALUE, LONG, LONG, LONG);

    assertNull(copies.open("unknown", 3 * CHUNK));
    assertFalse(Files.exists(directory.resolve("unknown.tmp")));
  }

  @Test
  public void aCopyBeyondTheBoundRemovesTheOneUsedTheLongestAgo() throws Exception {
    put("a", 2 * CHUNK);
    put("b", 2 * CHUNK);
    put("c", 2 * CHUNK);
    RdbmsBinaryCopies copies = copies(5L * CHUNK, LONG, LONG, LONG);
    copies.open("a", 2 * CHUNK).close();
    copies.open("b", 2 * CHUNK).close();
    Files.setLastModifiedTime(directory.resolve("a"), FileTime.fromMillis(System.currentTimeMillis() - 20000));
    Files.setLastModifiedTime(directory.resolve("b"), FileTime.fromMillis(System.currentTimeMillis() - 10000));
    // A read of the oldest copy makes it the most recently used
    copies.open("a", 2 * CHUNK).close();

    copies.open("c", 2 * CHUNK).close();

    assertTrue(Files.exists(directory.resolve("a")));
    assertFalse(Files.exists(directory.resolve("b")));
    assertTrue(Files.exists(directory.resolve("c")));
  }

  @Test
  public void aSecondReaderWhoseWaitExpiresIsToldTheFileIsNotReady() throws Exception {
    put("a", 2 * CHUNK);
    RdbmsBinaryCopies copies = copies(Long.MAX_VALUE, LONG, Duration.ofMillis(100), LONG);
    CountDownLatch copying = new CountDownLatch(1);
    CountDownLatch release = new CountDownLatch(1);
    beforeQuery = () -> {
      copying.countDown();
      await(release);
    };
    Future<byte[]> first = executor.submit(() -> read(copies.open("a", 2 * CHUNK)));
    assertTrue(copying.await(20, TimeUnit.SECONDS));

    assertThrows(FileNotReadyException.class, () -> copies.open("a", 2 * CHUNK));

    release.countDown();
    assertEquals(2 * CHUNK, first.get(20, TimeUnit.SECONDS).length);
  }

  @Test
  public void aReaderThatWaitedCopiesOnlyInTheTimeItsWaitLeft() throws Exception {
    byte[] content = put("a", 6 * CHUNK);
    // The bound of 600 ms counts from each request's start, its wait included
    RdbmsBinaryCopies copies = copies(Long.MAX_VALUE, Duration.ofMillis(600), LONG, LONG);
    CountDownLatch copying = new CountDownLatch(1);
    CountDownLatch fail = new CountDownLatch(1);
    AtomicBoolean failed = new AtomicBoolean();
    beforeQuery = () -> {
      if (failed.compareAndSet(false, true)) {
        copying.countDown();
        await(fail);
        throw new IllegalStateException("query timeout");
      }
      sleep(250);
    };
    Future<byte[]> first = executor.submit(() -> read(copies.open("a", content.length)));
    assertTrue(copying.await(20, TimeUnit.SECONDS));
    long start = System.currentTimeMillis();
    Future<byte[]> second = executor.submit(() -> read(copies.open("a", content.length)));
    sleep(300);
    fail.countDown();

    ExecutionException failure = assertThrows(ExecutionException.class, () -> first.get(20, TimeUnit.SECONDS));
    assertEquals(FileNotReadyException.class, failure.getCause().getClass());
    ExecutionException secondFailure = assertThrows(ExecutionException.class, () -> second.get(20, TimeUnit.SECONDS));
    assertEquals(FileNotReadyException.class, secondFailure.getCause().getClass());
    // It got the lock 300 ms after its start: of its six queries of 250 ms, two
    // started before its 600 ms, where a bound counted from the lock allows three
    assertTrue(System.currentTimeMillis() - start < 1300);
    assertEquals(2L * CHUNK, Files.size(directory.resolve("a.tmp")));
  }

  @Test
  public void aCopyPastItsTimeBoundKeepsItsPartThenResumesWithTheRemainingQueries() throws Exception {
    byte[] content = put("a", 4 * CHUNK);
    RdbmsBinaryCopies copies = copies(Long.MAX_VALUE, Duration.ofMillis(200), LONG, LONG);
    beforeQuery = () -> sleep(150);

    assertThrows(FileNotReadyException.class, () -> copies.open("a", content.length));
    assertEquals(2, queries.get());
    assertEquals(2L * CHUNK, Files.size(directory.resolve("a.tmp")));
    assertFalse(Files.exists(directory.resolve("a")));

    beforeQuery = null;
    assertArrayEquals(content, read(copies.open("a", content.length)));
    assertEquals(4, queries.get());
  }

  @Test
  public void aFailedReadKeepsThePartCopied() throws Exception {
    byte[] content = put("a", 3 * CHUNK);
    RdbmsBinaryCopies copies = copies(Long.MAX_VALUE, LONG, LONG, LONG);
    beforeQuery = () -> {
      if (queries.get() == 1) {
        throw new IllegalStateException("query timeout");
      }
    };

    FileNotReadyException refusal = assertThrows(FileNotReadyException.class, () -> copies.open("a", content.length));
    assertEquals(IllegalStateException.class, refusal.getCause().getClass());
    assertEquals(CHUNK, Files.size(directory.resolve("a.tmp")));

    beforeQuery = null;
    assertArrayEquals(content, read(copies.open("a", content.length)));
  }

  @Test
  public void aCopyEndingAtAnotherSizeIsDroppedAndAnsweredAsNotReady() throws Exception {
    put("a", 3 * CHUNK);
    RdbmsBinaryCopies copies = copies(Long.MAX_VALUE, LONG, LONG, LONG);
    // the binary is of the size given when the copy starts, and shorter before its end
    beforeQuery = () -> {
      if (queries.get() == 1) {
        put("a", 2 * CHUNK + 10);
      }
    };

    assertThrows(FileNotReadyException.class, () -> copies.open("a", 3 * CHUNK));
    assertEquals(1, probes.get());
    assertFalse(Files.exists(directory.resolve("a.tmp")));
    assertFalse(Files.exists(directory.resolve("a")));
  }

  @Test
  public void theCleanUpDeletesAnIncompleteCopyNoReaderTouchedForTheIdleTime() throws Exception {
    put("a", 2 * CHUNK);
    RdbmsBinaryCopies copies = copies(Long.MAX_VALUE, LONG, LONG, Duration.ofHours(1));
    Files.createDirectories(directory);
    Path idle = Files.write(directory.resolve("a.tmp"), new byte[CHUNK]);
    Path recent = Files.write(directory.resolve("b.tmp"), new byte[CHUNK]);
    Files.setLastModifiedTime(idle, FileTime.fromMillis(System.currentTimeMillis() - Duration.ofMinutes(61).toMillis()));
    Files.setLastModifiedTime(recent, FileTime.fromMillis(System.currentTimeMillis() - Duration.ofMinutes(59).toMillis()));

    copies.cleanUp();

    assertFalse(Files.exists(idle));
    assertTrue(Files.exists(recent));
  }

  @Test
  public void theCleanUpKeepsTheIncompleteCopyAReaderIsMaking() throws Exception {
    put("a", 2 * CHUNK);
    RdbmsBinaryCopies copies = copies(Long.MAX_VALUE, LONG, LONG, Duration.ZERO);
    CountDownLatch secondQuery = new CountDownLatch(1);
    CountDownLatch release = new CountDownLatch(1);
    beforeQuery = () -> {
      if (queries.get() == 1) {
        secondQuery.countDown();
        await(release);
      }
    };
    Future<byte[]> reader = executor.submit(() -> read(copies.open("a", 2 * CHUNK)));
    assertTrue(secondQuery.await(20, TimeUnit.SECONDS));
    sleep(20);

    copies.cleanUp();
    copies.deleteTemps();
    copies.remove("a");

    assertTrue(Files.exists(directory.resolve("a.tmp")));
    release.countDown();
    assertEquals(2 * CHUNK, reader.get(20, TimeUnit.SECONDS).length);
  }

  @Test
  public void theCleanUpDeletesTheCopyOfABinaryTheStoreNoLongerHolds() throws Exception {
    put("a", 2 * CHUNK);
    put("b", 2 * CHUNK);
    RdbmsBinaryCopies copies = copies(Long.MAX_VALUE, LONG, LONG, LONG);
    copies.open("a", 2 * CHUNK).close();
    copies.open("b", 2 * CHUNK).close();
    store.remove("a");

    copies.cleanUp();

    assertFalse(Files.exists(directory.resolve("a")));
    assertTrue(Files.exists(directory.resolve("b")));
  }

  @Test
  public void theStartDeletesTheIncompleteCopiesAndKeepsTheCompleteOnes() throws Exception {
    byte[] content = put("a", 2 * CHUNK);
    RdbmsBinaryCopies copies = copies(Long.MAX_VALUE, LONG, LONG, LONG);
    copies.open("a", content.length).close();
    Files.write(directory.resolve("b.tmp"), new byte[CHUNK]);

    RdbmsBinaryCopies restarted = copies(Long.MAX_VALUE, LONG, LONG, LONG);
    restarted.deleteTemps();

    assertFalse(Files.exists(directory.resolve("b.tmp")));
    assertArrayEquals(content, read(restarted.open("a", content.length)));
    assertEquals(2, queries.get());
  }

  @Test
  public void aRemovalDeletesTheCopyAndItsIncompleteOne() throws Exception {
    put("a", 2 * CHUNK);
    RdbmsBinaryCopies copies = copies(Long.MAX_VALUE, LONG, LONG, LONG);
    copies.open("a", 2 * CHUNK).close();
    Files.write(directory.resolve("a.tmp"), new byte[CHUNK]);

    copies.remove("a");

    assertFalse(Files.exists(directory.resolve("a")));
    assertFalse(Files.exists(directory.resolve("a.tmp")));
  }

  @Test
  public void noLockIsKeptOnceItsUsersAreDone() throws Exception {
    byte[] content = put("a", 2 * CHUNK);
    put("c", CHUNK);
    RdbmsBinaryCopies copies = copies(3L * CHUNK, LONG, LONG, LONG);
    for (int i = 0; i < 50; i++) {
      copies.remove("removed" + i);
    }
    assertEquals(0, copies.getLockCount());

    copies.open("c", CHUNK).close();
    Files.write(directory.resolve("b.tmp"), new byte[CHUNK]);
    Files.write(directory.resolve("d.tmp"), new byte[CHUNK]);
    // Makes its room by removing an incomplete copy, under that copy's lock
    assertArrayEquals(content, read(copies.open("a", content.length)));
    assertArrayEquals(content, read(copies.open("a", content.length)));
    copies.cleanUp();
    copies.deleteTemps();
    copies.remove("a");
    assertNull(copies.open("unknown", 2 * CHUNK));

    assertEquals(0, copies.getLockCount());
  }

  @Test
  public void aLockInUseIsTheSameForItsUsersUntilTheLastOneReleasesIt() {
    RdbmsBinaryCopies copies = copies(Long.MAX_VALUE, LONG, LONG, LONG);

    ReentrantLock first = copies.retainLock("a");
    ReentrantLock second = copies.retainLock("a");
    assertSame(first, second);
    copies.releaseLock("a");
    assertSame(first, copies.retainLock("a"));
    copies.releaseLock("a");
    copies.releaseLock("a");

    assertEquals(0, copies.getLockCount());
  }

  @Test
  public void aNameThatIsNoPlainFileNameIsNeverCopied() {
    RdbmsBinaryCopies copies = copies(Long.MAX_VALUE, LONG, LONG, LONG);

    assertTrue(copies.accepts("0a1b2c3d4e5f"));
    assertFalse(copies.accepts("../a"));
    assertFalse(copies.accepts("a.tmp"));
    assertFalse(copies.accepts(""));
    assertFalse(copies.accepts(null));
  }

  @Test
  public void aSizeThatIsNotTheBinarysMakesNoCopyAndRemovesNone() throws Exception {
    put("a", 3 * CHUNK);
    put("b", 3 * CHUNK);
    RdbmsBinaryCopies copies = copies(4 * CHUNK, LONG, LONG, LONG);
    copies.open("a", 3 * CHUNK).close();
    queries.set(0);
    probes.set(0);

    for (long size : new long[] { Long.MAX_VALUE, 3 * CHUNK + 1L, 9L * CHUNK, 3 * CHUNK - 1L, 2L * CHUNK }) {
      assertThrows(BinarySizeMismatchException.class, () -> copies.open("b", size));
    }

    assertEquals(0, queries.get());
    assertEquals(5, probes.get());
    assertTrue(Files.exists(directory.resolve("a")));
    assertFalse(Files.exists(directory.resolve("b")));
    assertFalse(Files.exists(directory.resolve("b.tmp")));
    assertEquals(0, copies.getLockCount());
  }

  @Test
  public void aReaderWhoseWaitTookItsTimeBoundAsksNothingOfTheStore() throws Exception {
    put("a", 2 * CHUNK);
    RdbmsBinaryCopies copies = copies(Long.MAX_VALUE, Duration.ofMillis(-1), LONG, LONG);

    assertThrows(FileNotReadyException.class, () -> copies.open("a", 2 * CHUNK));

    assertEquals(0, queries.get());
    assertEquals(0, probes.get());
  }

  @Test
  public void theDirectoryAndTheCopiesAreReadableByTheServerUserOnly() throws Exception {
    assumeTrue(parent.getFileSystem().supportedFileAttributeViews().contains("posix"));
    put("a", 2 * CHUNK);

    copies(Long.MAX_VALUE, LONG, LONG, LONG).open("a", 2 * CHUNK).close();

    assertEquals("rwx------", PosixFilePermissions.toString(Files.getPosixFilePermissions(directory)));
    assertEquals("rw-------", PosixFilePermissions.toString(Files.getPosixFilePermissions(directory.resolve("a"))));
  }

  @Test
  public void aDirectoryThatExistedIsNarrowedToTheServerUser() throws Exception {
    assumeTrue(parent.getFileSystem().supportedFileAttributeViews().contains("posix"));
    Files.createDirectories(directory);
    Files.setPosixFilePermissions(directory, PosixFilePermissions.fromString("rwxr-xr-x"));
    put("a", 2 * CHUNK);

    copies(Long.MAX_VALUE, LONG, LONG, LONG).open("a", 2 * CHUNK).close();

    assertEquals("rwx------", PosixFilePermissions.toString(Files.getPosixFilePermissions(directory)));
  }

  @Test
  public void aCopyStartedWhileAnotherTakesTheRoomWaitsThenRemovesItOnceComplete() throws Exception {
    byte[] contentA = put("a", 2 * CHUNK);
    byte[] contentB = put("b", 2 * CHUNK);
    RdbmsBinaryCopies copies = copies(3L * CHUNK, LONG, LONG, LONG);
    CountDownLatch copying = new CountDownLatch(1);
    CountDownLatch release = new CountDownLatch(1);
    beforeQuery = () -> {
      // Held before its first byte is written: only its reservation takes room
      copying.countDown();
      await(release);
    };
    Future<byte[]> first = executor.submit(() -> read(copies.open("a", contentA.length)));
    assertTrue(copying.await(20, TimeUnit.SECONDS));

    assertThrows(FileNotReadyException.class, () -> copies.open("b", contentB.length));
    assertFalse(Files.exists(directory.resolve("b.tmp")));

    release.countDown();
    assertArrayEquals(contentA, first.get(20, TimeUnit.SECONDS));
    beforeQuery = null;
    assertArrayEquals(contentB, read(copies.open("b", contentB.length)));
    assertFalse(Files.exists(directory.resolve("a")));
  }

  @Test
  public void aCopyRefusedForRoomRemovesNoOtherCopy() throws Exception {
    put("a", 2 * CHUNK);
    put("b", 2 * CHUNK);
    put("c", CHUNK);
    RdbmsBinaryCopies copies = copies(3L * CHUNK, LONG, LONG, LONG);
    copies.open("c", CHUNK).close();
    CountDownLatch copying = new CountDownLatch(1);
    CountDownLatch release = new CountDownLatch(1);
    beforeQuery = () -> {
      copying.countDown();
      await(release);
    };
    Future<byte[]> first = executor.submit(() -> read(copies.open("a", 2 * CHUNK)));
    assertTrue(copying.await(20, TimeUnit.SECONDS));

    assertThrows(FileNotReadyException.class, () -> copies.open("b", 2 * CHUNK));

    assertTrue(Files.exists(directory.resolve("c")));
    release.countDown();
    assertEquals(2 * CHUNK, first.get(20, TimeUnit.SECONDS).length);
  }

  @Test
  public void anIncompleteCopyNoReaderIsMakingIsRemovedToMakeRoomAfterTheCompleteOnes() throws Exception {
    byte[] content = put("a", 2 * CHUNK);
    put("c", CHUNK);
    RdbmsBinaryCopies copies = copies(3L * CHUNK, LONG, LONG, LONG);
    copies.open("c", CHUNK).close();
    Files.write(directory.resolve("b.tmp"), new byte[CHUNK]);
    Files.write(directory.resolve("d.tmp"), new byte[CHUNK]);
    Files.setLastModifiedTime(directory.resolve("b.tmp"), FileTime.fromMillis(System.currentTimeMillis() - 10000));
    // The complete copy is the most recently used of the three
    Files.setLastModifiedTime(directory.resolve("c"), FileTime.fromMillis(System.currentTimeMillis() + 10000));

    assertArrayEquals(content, read(copies.open("a", content.length)));

    assertFalse(Files.exists(directory.resolve("c")));
    assertFalse(Files.exists(directory.resolve("b.tmp")));
    assertTrue(Files.exists(directory.resolve("d.tmp")));
    // The lock taken to remove the incomplete copy is free for its binary's next reader
    byte[] contentB = put("b", 2 * CHUNK);
    assertArrayEquals(contentB, executor.submit(() -> read(copies.open("b", contentB.length))).get(10, TimeUnit.SECONDS));
  }

  @Test
  public void anIncompleteCopyAReaderHoldsIsNotCountedAsRoom() throws Exception {
    put("a", 2 * CHUNK);
    put("c", CHUNK);
    RdbmsBinaryCopies copies = copies(3L * CHUNK, LONG, LONG, LONG);
    copies.open("c", CHUNK).close();
    Files.write(directory.resolve("b.tmp"), new byte[2 * CHUNK]);
    CountDownLatch locked = new CountDownLatch(1);
    CountDownLatch release = new CountDownLatch(1);
    // A reader that holds the lock of its binary and has not counted its copy yet
    Future<?> holder = executor.submit(() -> {
      ReentrantLock lock = copies.retainLock("b");
      lock.lock();
      try {
        locked.countDown();
        await(release);
      } finally {
        lock.unlock();
        copies.releaseLock("b");
      }
    });
    assertTrue(locked.await(20, TimeUnit.SECONDS));

    assertThrows(FileNotReadyException.class, () -> copies.open("a", 2 * CHUNK));

    assertTrue(Files.exists(directory.resolve("b.tmp")));
    assertTrue(Files.exists(directory.resolve("c")));
    release.countDown();
    holder.get(20, TimeUnit.SECONDS);
    assertEquals(2 * CHUNK, read(copies.open("a", 2 * CHUNK)).length);
    assertFalse(Files.exists(directory.resolve("b.tmp")));
    // The lock found held was released by the reader that was refused
    assertEquals(0, copies.getLockCount());
  }

  @Test
  public void theStartRestrictsADirectoryThatExistedToTheServerUser() throws Exception {
    assumeTrue(parent.getFileSystem().supportedFileAttributeViews().contains("posix"));
    Files.createDirectories(directory);
    Files.setPosixFilePermissions(directory, PosixFilePermissions.fromString("rwxr-xr-x"));

    copies(Long.MAX_VALUE, LONG, LONG, LONG).deleteTemps();

    assertEquals("rwx------", PosixFilePermissions.toString(Files.getPosixFilePermissions(directory)));
  }

  @Test
  public void aBinaryLargerThanTheBoundIsStillCopiedWhenNoOtherCopyIsBeingMade() throws Exception {
    byte[] content = put("a", 4 * CHUNK);
    RdbmsBinaryCopies copies = copies(3L * CHUNK, LONG, LONG, LONG);

    assertArrayEquals(content, read(copies.open("a", content.length)));
  }

  private RdbmsBinaryCopies copies(long maxSize, Duration copyBound, Duration readerWait, Duration tempIdle) {
    return new RdbmsBinaryCopies(directory, maxSize, CHUNK, copyBound, readerWait, tempIdle, this::readRange, store::containsKey);
  }

  private byte[] readRange(String name, long offset, int length) {
    Runnable hook = beforeQuery;
    if (hook != null && length != RdbmsBinaryCopies.SIZE_PROBE_LENGTH) {
      hook.run();
    }
    if (offset > Integer.MAX_VALUE) {
      throw new IllegalStateException("The store reads no byte past the largest binary it can hold");
    }
    byte[] content = store.get(name);
    if (length == RdbmsBinaryCopies.SIZE_PROBE_LENGTH) {
      // the check of the size, made once before a copy: not one of its queries
      probes.incrementAndGet();
    } else {
      queries.incrementAndGet();
    }
    if (content == null) {
      return null; // NOSONAR the reader's contract for a missing binary
    }
    int from = (int) Math.min(offset, content.length);
    return Arrays.copyOfRange(content, from, Math.min(from + length, content.length));
  }

  private byte[] put(String name, int size) {
    byte[] content = new byte[size];
    new Random(size).nextBytes(content);
    store.put(name, content);
    return content;
  }

  private static byte[] read(InputStream stream) throws IOException {
    assertNotNull(stream);
    try (stream) {
      return stream.readAllBytes();
    }
  }

  private static void sleep(long millis) {
    try {
      Thread.sleep(millis);
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
    }
  }

  private static void await(CountDownLatch latch) {
    try {
      latch.await(20, TimeUnit.SECONDS);
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
    }
  }

}
