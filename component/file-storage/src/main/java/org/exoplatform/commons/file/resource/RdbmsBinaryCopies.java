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

import java.io.FileInputStream;
import java.io.FileNotFoundException;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.nio.file.attribute.FileTime;
import java.nio.file.attribute.PosixFilePermissions;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.locks.ReentrantLock;
import java.util.function.Predicate;
import java.util.regex.Pattern;

import org.exoplatform.commons.file.services.BinarySizeMismatchException;
import org.exoplatform.commons.file.services.FileNotReadyException;
import org.exoplatform.services.log.ExoLogger;
import org.exoplatform.services.log.Log;

/**
 * The local files a server keeps of the large binaries of the database store,
 * so that a part of one is read from disk and never loaded whole in memory. A
 * binary is copied once per server, by successive range reads, under a
 * temporary name that takes the binary's name when the copy is complete. A
 * copy is never stale: a binary's name changes with its content.
 */
public class RdbmsBinaryCopies {

  public static final int                  CHUNK_SIZE       = 4 * 1024 * 1024;

  public static final Duration             COPY_BOUND       = Duration.ofSeconds(40);

  public static final Duration             READER_WAIT      = Duration.ofSeconds(50);

  public static final Duration             TEMP_IDLE        = Duration.ofHours(1);

  static final String                      TEMP_SUFFIX      = ".tmp";

  /** The last byte of a binary and the one after it. */
  static final int                         SIZE_PROBE_LENGTH = 2;

  private static final Log                 LOG              = ExoLogger.getLogger(RdbmsBinaryCopies.class);

  /** A name outside this form is never used as a file name. */
  private static final Pattern             COPY_NAME        = Pattern.compile("[A-Za-z0-9_-]{1,200}");

  private static final String              OWNER_ONLY       = "rwx------";

  private static final String              OWNER_ONLY_FILE  = "rw-------";

  private final Path                       directory;

  private final long                       maxSize;

  private final int                        chunkSize;

  private final long                       copyBoundMillis;

  private final long                       readerWaitMillis;

  private final long                       tempIdleMillis;

  private final BinaryRangeReader          rangeReader;

  private final Predicate<String>          binaryExists;

  /** The locks in use, each one dropped when its last user releases it. */
  private final Map<String, RdbmsBinaryCopyLock> locks      = new ConcurrentHashMap<>();

  /** The size of each copy being made, counted whole in the bound before it is written. */
  private final Map<String, Long>          reservations     = new HashMap<>();

  private final Object                     evictionMonitor  = new Object();

  public RdbmsBinaryCopies(Path directory, long maxSize, BinaryRangeReader rangeReader, Predicate<String> binaryExists) {
    this(directory, maxSize, CHUNK_SIZE, COPY_BOUND, READER_WAIT, TEMP_IDLE, rangeReader, binaryExists);
  }

  RdbmsBinaryCopies(Path directory, // NOSONAR the bounds are parameters for the tests
                    long maxSize,
                    int chunkSize,
                    Duration copyBound,
                    Duration readerWait,
                    Duration tempIdle,
                    BinaryRangeReader rangeReader,
                    Predicate<String> binaryExists) {
    this.directory = directory;
    this.maxSize = maxSize;
    this.chunkSize = chunkSize;
    this.copyBoundMillis = copyBound.toMillis();
    this.readerWaitMillis = readerWait.toMillis();
    this.tempIdleMillis = tempIdle.toMillis();
    this.rangeReader = rangeReader;
    this.binaryExists = binaryExists;
  }

  /**
   * @param name binary name
   * @return true when a local copy can be kept under this name
   */
  public boolean accepts(String name) {
    return name != null && COPY_NAME.matcher(name).matches();
  }

  /**
   * Opens the local copy of a binary, made first when this server has none.
   *
   * @param name binary name
   * @param size binary size
   * @return the stream of the local copy, or null when no binary has this name
   * @throws BinarySizeMismatchException when the size is not the length of the
   *           stored binary: no copy is made and none is removed for it
   * @throws FileNotReadyException when the copy is not complete: another
   *           reader was still making it at the end of the wait, or this copy
   *           was abandoned at its time bound, counted from this call's start,
   *           the wait for another reader's copy included, on a failed read or on a
   *           content of another size than expected, or the copies
   *           being made or held leave it no room under the bound
   * @throws IOException when the local file cannot be written or read
   */
  public InputStream open(String name, long size) throws IOException {
    Path copy = directory.resolve(name);
    InputStream stream = openCopy(copy, size);
    if (stream != null) {
      return stream;
    }
    long start = System.currentTimeMillis();
    ReentrantLock lock = retainLock(name);
    try {
      if (!waitLock(lock)) {
        throw new FileNotReadyException("The local copy of binary " + name + " is still being made");
      }
      try {
        stream = openCopy(copy, size);
        if (stream == null && copy(name, size, copy, start)) {
          stream = openCopy(copy, size);
          if (stream == null) {
            throw new FileNotReadyException("The local copy of binary " + name + " was removed once made");
          }
        }
        return stream;
      } finally {
        lock.unlock();
      }
    } finally {
      releaseLock(name);
    }
  }

  /**
   * Deletes the local copy of a binary and, unless a reader is making it, its
   * incomplete copy.
   *
   * @param name binary name
   */
  public void remove(String name) {
    if (!accepts(name)) {
      return;
    }
    delete(directory.resolve(name));
    deleteTemp(name, false);
  }

  /**
   * Deletes every incomplete copy a previous run left, and restricts the
   * directory found to the server's user. The complete copies are kept and
   * served.
   */
  public void deleteTemps() {
    try {
      if (Files.isDirectory(directory)) {
        restrictDirectory();
      }
    } catch (IOException e) {
      LOG.warn("Unable to restrict the directory of the local copies {} to the server's user", directory, e);
    }
    for (Path file : listFiles()) {
      if (isTemp(file)) {
        deleteTemp(getBinaryName(file), false);
      }
    }
  }

  /**
   * Deletes the copies of the binaries the store no longer holds, and the
   * incomplete copies no reader touched for an hour.
   */
  public void cleanUp() {
    for (Path file : listFiles()) {
      String name = getBinaryName(file);
      if (isTemp(file)) {
        deleteTemp(name, true);
      } else if (!binaryExists.test(name)) {
        delete(file);
      }
    }
  }

  /**
   * @return the lock of a binary's copy, kept until each thread that retained
   *         it called {@link #releaseLock(String)}
   */
  ReentrantLock retainLock(String name) {
    return locks.compute(name, (key, lock) -> {
      RdbmsBinaryCopyLock retained = lock == null ? new RdbmsBinaryCopyLock() : lock;
      retained.retain();
      return retained;
    });
  }

  void releaseLock(String name) {
    locks.computeIfPresent(name, (key, lock) -> lock.release() == 0 ? null : lock);
  }

  int getLockCount() {
    return locks.size();
  }

  private boolean copy(String name, long size, Path copy, long requestStart) throws IOException {
    if (System.currentTimeMillis() > requestStart + copyBoundMillis) {
      throw new FileNotReadyException("The local copy of binary " + name + " waited until its time bound");
    }
    Path temp = getTemp(name);
    if (!isSizeOfBinary(name, size)) {
      delete(temp);
      return false;
    }
    createDirectory();
    long offset = Files.exists(temp) ? Files.size(temp) : 0;
    if (offset > size) {
      delete(temp);
      offset = 0;
    }
    reserve(name, size);
    try {
      return copy(name, size, copy, temp, offset, requestStart);
    } finally {
      release(name);
    }
  }

  private boolean copy(String name, long size, Path copy, Path temp, long start, long requestStart) throws IOException { // NOSONAR
    long offset = start;
    // Counted from the request's start: a reader that waited for another one's
    // copy copies in what is left of the bound. The last query starts before
    // it and may end one query timeout later.
    long deadline = requestStart + copyBoundMillis;
    boolean missing = false;
    createTemp(temp);
    try (OutputStream output = Files.newOutputStream(temp, StandardOpenOption.APPEND)) {
      while (offset < size && !missing) {
        if (System.currentTimeMillis() > deadline) {
          throw new FileNotReadyException("The local copy of binary " + name + " stopped at its time bound, at byte " + offset);
        }
        int length = (int) Math.min(chunkSize, size - offset);
        byte[] chunk = readRange(name, offset, length);
        if (chunk == null) {
          missing = true;
        } else if (chunk.length != length) {
          break;
        } else {
          output.write(chunk);
          offset += length;
        }
      }
    }
    if (missing) {
      delete(temp);
      return false;
    }
    if (offset != size || Files.size(temp) != size) {
      delete(temp);
      LOG.warn("The local copy of binary {} ended at another size than the {} bytes expected, it is dropped", name, size);
      throw new FileNotReadyException("The local copy of binary " + name + " ended at another size than expected");
    }
    Files.move(temp, copy, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
    return true;
  }

  /**
   * Reads the last byte expected and the one after it, before any room is
   * made for the copy.
   *
   * @return false when no binary has this name
   * @throws BinarySizeMismatchException when the binary ends before or after
   *           the size given
   */
  private boolean isSizeOfBinary(String name, long size) throws IOException {
    boolean readable = size > 0 && size <= Integer.MAX_VALUE;
    byte[] end = readRange(name, readable ? size - 1 : 0, SIZE_PROBE_LENGTH);
    if (end == null) {
      return false;
    }
    if (!readable || end.length != 1) {
      LOG.warn("Binary {} is not of the {} bytes its file declares, no local copy is made of it", name, size);
      throw new BinarySizeMismatchException("Binary " + name + " is not of the size its file declares");
    }
    return true;
  }

  private byte[] readRange(String name, long offset, int length) throws FileNotReadyException {
    try {
      return rangeReader.read(name, offset, length);
    } catch (RuntimeException e) {
      throw new FileNotReadyException("The local copy of binary " + name + " stopped on a failed read, at byte " + offset, e);
    }
  }

  private InputStream openCopy(Path copy, long size) throws IOException {
    try {
      if (!Files.isRegularFile(copy) || Files.size(copy) != size) {
        return null;
      }
      // The last use, read when a copy is removed to make room. Set before the
      // copy is opened: a copy removed meanwhile leaves no stream open.
      Files.setLastModifiedTime(copy, FileTime.fromMillis(System.currentTimeMillis()));
      return new FileInputStream(copy.toFile());
    } catch (FileNotFoundException | NoSuchFileException e) {
      return null;
    }
  }

  /**
   * Counts a copy to make in the bound, whole and before it is written, so
   * that two copies started together cannot each take the same room. Room is
   * made by removing the complete copies used the longest ago, then the
   * incomplete copies no reader holds, each under its binary's lock, taken
   * without waiting. Nothing is removed for a copy answered as not ready.
   *
   * @throws FileNotReadyException when the copies being made, or the
   *           incomplete ones whose lock is held (by a reader, a removal or
   *           the cleaning task), leave it no room
   */
  private void reserve(String name, long size) throws FileNotReadyException {
    Map<String, ReentrantLock> held = new HashMap<>();
    synchronized (evictionMonitor) {
      try {
        List<Path> removable = new ArrayList<>();
        long total = size;
        for (Path file : listFiles()) {
          String binaryName = getBinaryName(file);
          if (binaryName.equals(name) || reservations.containsKey(binaryName)) {
            continue;
          }
          total += size(file);
          removable.add(file);
        }
        long reserved = reservations.values().stream().mapToLong(Long::longValue).sum();
        total += reserved;
        removable.sort(Comparator.comparing(RdbmsBinaryCopies::isTemp).thenComparingLong(RdbmsBinaryCopies::lastModified));
        List<Path> removed = new ArrayList<>();
        boolean heldByReaders = reserved > 0;
        for (Path file : removable) {
          if (total <= maxSize) {
            break;
          }
          if (isTemp(file)) {
            String binaryName = getBinaryName(file);
            ReentrantLock lock = retainLock(binaryName);
            if (!lock.tryLock()) {
              releaseLock(binaryName);
              heldByReaders = true;
              continue;
            }
            held.put(binaryName, lock);
          }
          total -= size(file);
          removed.add(file);
        }
        if (total > maxSize && heldByReaders) {
          throw new FileNotReadyException("The local copy of binary " + name + " waits for room under the bound of the copies");
        }
        removed.forEach(RdbmsBinaryCopies::delete);
        reservations.put(name, size);
      } finally {
        held.forEach((binaryName, lock) -> {
          lock.unlock();
          releaseLock(binaryName);
        });
      }
    }
  }

  private void release(String name) {
    synchronized (evictionMonitor) {
      reservations.remove(name);
    }
  }

  /**
   * Deletes an incomplete copy under its binary's lock, taken without waiting:
   * a copy a reader is making is left to it.
   */
  private void deleteTemp(String name, boolean idleOnly) {
    Path temp = getTemp(name);
    if (Files.notExists(temp)) {
      return;
    }
    ReentrantLock lock = retainLock(name);
    try {
      if (!lock.tryLock()) {
        return;
      }
      try {
        if (!idleOnly || System.currentTimeMillis() - lastModified(temp) > tempIdleMillis) {
          delete(temp);
        }
      } finally {
        lock.unlock();
      }
    } finally {
      releaseLock(name);
    }
  }

  private boolean waitLock(ReentrantLock lock) throws IOException {
    try {
      return lock.tryLock(readerWaitMillis, TimeUnit.MILLISECONDS);
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
      throw new FileNotReadyException("Interrupted while waiting for a local copy", e);
    }
  }

  private void createDirectory() throws IOException {
    Files.createDirectories(directory);
    restrictDirectory();
  }

  /** A directory that existed is narrowed as one this class creates. */
  private void restrictDirectory() throws IOException {
    if (isPosix()) {
      Files.setPosixFilePermissions(directory, PosixFilePermissions.fromString(OWNER_ONLY));
    }
  }

  private void createTemp(Path temp) throws IOException {
    if (Files.exists(temp)) {
      return;
    }
    if (isPosix()) {
      Files.createFile(temp, PosixFilePermissions.asFileAttribute(PosixFilePermissions.fromString(OWNER_ONLY_FILE)));
    } else {
      Files.createFile(temp);
    }
  }

  private boolean isPosix() {
    return directory.getFileSystem().supportedFileAttributeViews().contains("posix");
  }

  private List<Path> listFiles() {
    List<Path> files = new ArrayList<>();
    if (Files.isDirectory(directory)) {
      try (DirectoryStream<Path> stream = Files.newDirectoryStream(directory, Files::isRegularFile)) {
        stream.forEach(files::add);
      } catch (IOException e) {
        LOG.warn("Unable to list the local copies of binaries in {}", directory, e);
      }
    }
    return files;
  }

  private Path getTemp(String name) {
    return directory.resolve(name + TEMP_SUFFIX);
  }

  private static boolean isTemp(Path file) {
    return file.getFileName().toString().endsWith(TEMP_SUFFIX);
  }

  private static String getBinaryName(Path file) {
    String fileName = file.getFileName().toString();
    return isTemp(file) ? fileName.substring(0, fileName.length() - TEMP_SUFFIX.length()) : fileName;
  }

  private static long size(Path file) {
    try {
      return Files.size(file);
    } catch (IOException e) {
      return 0;
    }
  }

  private static long lastModified(Path file) {
    try {
      return Files.getLastModifiedTime(file).toMillis();
    } catch (IOException e) {
      return Long.MAX_VALUE;
    }
  }

  private static void delete(Path file) {
    try {
      Files.deleteIfExists(file);
    } catch (IOException e) {
      LOG.warn("Unable to delete the local copy {}", file, e);
    }
  }

}
