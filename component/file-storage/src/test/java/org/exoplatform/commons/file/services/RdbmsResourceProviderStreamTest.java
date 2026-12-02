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
package org.exoplatform.commons.file.services;

import java.io.ByteArrayInputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermissions;
import java.util.Arrays;
import java.util.Comparator;
import java.util.Date;
import java.util.Random;
import java.util.stream.Stream;

import org.junit.After;
import org.junit.Before;

import org.exoplatform.commons.file.CommonsJPAIntegrationTest;
import org.exoplatform.commons.file.model.FileInfo;
import org.exoplatform.commons.file.resource.RdbmsBinaryCopies;
import org.exoplatform.commons.file.resource.RdbmsResourceProvider;
import org.exoplatform.commons.file.storage.entity.FileBinaryEntity;
import org.exoplatform.commons.utils.PropertyManager;

/**
 * The stream of a binary of the database store, with the range query run by
 * HSQLDB. No run on MySQL or PostgreSQL is made here.
 */
public class RdbmsResourceProviderStreamTest extends CommonsJPAIntegrationTest {

  private static final int      LARGE = 2 * RdbmsBinaryCopies.CHUNK_SIZE + 1000;

  private Path                  root;

  private Path                  directory;

  private RdbmsResourceProvider provider;

  @Override
  @Before
  public void setUp() {
    super.setUp();
    try {
      root = Files.createTempDirectory("rdbms-copies-test");
    } catch (Exception e) {
      throw new IllegalStateException(e);
    }
    directory = root.resolve(RdbmsResourceProvider.COPIES_FOLDER);
    PropertyManager.setProperty(RdbmsResourceProvider.COPIES_PATH_PROPERTY, root.toString());
    provider = new RdbmsResourceProvider(fileBinaryDAO);
  }

  @Override
  @After
  public void tearDown() {
    provider.stop();
    // PropertyManager keeps the values it read: a blank one is read as unset
    PropertyManager.setProperty(RdbmsResourceProvider.COPIES_PATH_PROPERTY, "");
    try (Stream<Path> files = Files.walk(root)) {
      files.sorted(Comparator.reverseOrder()).map(Path::toFile).forEach(File::delete);
    } catch (IOException e) {
      throw new IllegalStateException(e);
    }
    super.tearDown();
  }

  public void testRangeQueryReadsThePartAsked() {
    byte[] content = create("ranges", 1000);

    assertTrue(Arrays.equals(Arrays.copyOfRange(content, 0, 100), fileBinaryDAO.findBinaryRange("ranges", 0, 100)));
    assertTrue(Arrays.equals(Arrays.copyOfRange(content, 250, 600), fileBinaryDAO.findBinaryRange("ranges", 250, 350)));
    assertTrue(Arrays.equals(Arrays.copyOfRange(content, 900, 1000), fileBinaryDAO.findBinaryRange("ranges", 900, 500)));
    assertNull(fileBinaryDAO.findBinaryRange("unknown", 0, 100));
  }

  public void testExistsByName() {
    create("existing", 10);

    assertTrue(fileBinaryDAO.existsByName("existing"));
    assertFalse(fileBinaryDAO.existsByName("unknown"));
  }

  public void testLargeBinaryIsReadFromItsLocalCopy() throws Exception {
    byte[] content = create("large", LARGE);

    try (InputStream stream = provider.openStream("large", LARGE)) {
      assertTrue(stream instanceof FileInputStream);
      assertTrue(Arrays.equals(content, stream.readAllBytes()));
    }
    assertEquals(LARGE, Files.size(directory.resolve("large")));
  }

  public void testSmallBinaryIsReadFromMemoryWithNoLocalCopy() throws Exception {
    byte[] content = create("small", 1024 * 1024);

    try (InputStream stream = provider.openStream("small", content.length)) {
      assertTrue(stream instanceof ByteArrayInputStream);
      assertTrue(Arrays.equals(content, stream.readAllBytes()));
    }
    assertFalse(Files.exists(directory.resolve("small")));
  }

  public void testASizeThatIsNotTheBinarysIsRefusedAndRemovesNoCopy() throws Exception {
    create("kept", LARGE);
    create("wrong", LARGE);
    provider.openStream("kept", LARGE).close();

    for (long size : new long[] { Long.MAX_VALUE, LARGE + 1L, 3L * LARGE, LARGE - 1L }) {
      try {
        provider.openStream("wrong", size);
        fail("A size of " + size + " is not the binary's");
      } catch (BinarySizeMismatchException e) {
        // expected
      }
    }
    assertTrue(Files.exists(directory.resolve("kept")));
    assertFalse(Files.exists(directory.resolve("wrong")));
    assertFalse(Files.exists(directory.resolve("wrong.tmp")));
    assertNull(provider.openStream("unknownlarge", Long.MAX_VALUE));
  }

  public void testTheFilesOfTheConfiguredFolderAreLeftAsTheyAre() throws Exception {
    Path foreign = Files.write(root.resolve("foreign.tmp"), new byte[] { 1 });
    Path rights = Files.createFile(root.resolve("foreign"));
    boolean posix = root.getFileSystem().supportedFileAttributeViews().contains("posix");
    if (posix) {
      Files.setPosixFilePermissions(root, PosixFilePermissions.fromString("rwxr-xr-x"));
    }
    create("large", LARGE);
    // a copy whose binary is gone: the cleaning task has run once it is removed
    Path gone = Files.write(Files.createDirectories(directory).resolve("gone"), new byte[] { 1 });

    provider.start();
    provider.openStream("large", LARGE).close();
    long limit = System.currentTimeMillis() + 10000;
    while (Files.exists(gone) && System.currentTimeMillis() < limit) {
      Thread.sleep(50);
    }

    assertFalse(Files.exists(gone));
    assertTrue(Files.exists(directory.resolve("large")));
    assertTrue(Files.exists(foreign));
    assertTrue(Files.exists(rights));
    if (posix) {
      assertEquals("rwxr-xr-x", PosixFilePermissions.toString(Files.getPosixFilePermissions(root)));
    }
    Files.delete(foreign);
    Files.delete(rights);
  }

  public void testMissingBinaryHasNoStream() throws Exception {
    assertNull(provider.openStream("unknown", 100));
    assertNull(provider.openStream("unknownlarge", LARGE));
    assertFalse(Files.exists(directory.resolve("unknownlarge.tmp")));
  }

  public void testEachRemovalDeletesTheLocalCopy() throws Exception {
    create("byname", LARGE);
    create("byinfo", LARGE);
    provider.openStream("byname", LARGE).close();
    provider.openStream("byinfo", LARGE).close();

    provider.remove("byname");
    FileInfo fileInfo = new FileInfo(1L, "file", "video/mp4", null, LARGE, null, "", "byinfo", false);
    assertTrue(provider.remove(fileInfo));

    assertFalse(Files.exists(directory.resolve("byname")));
    assertFalse(Files.exists(directory.resolve("byinfo")));
    assertNull(provider.openStream("byname", LARGE));
  }

  public void testStartRunsTheCleanerAndStopEndsIt() throws Exception {
    assertFalse(isCleanerAlive());

    provider.start();
    assertTrue(isCleanerAlive());

    provider.stop();
    for (int i = 0; i < 100 && isCleanerAlive(); i++) {
      Thread.sleep(50);
    }
    assertFalse(isCleanerAlive());
  }

  private byte[] create(String name, int size) {
    byte[] content = new byte[size];
    new Random(size).nextBytes(content);
    FileBinaryEntity entity = new FileBinaryEntity();
    entity.setName(name);
    entity.setData(content);
    entity.setUpdatedDate(new Date());
    fileBinaryDAO.create(entity);
    return content;
  }

  private static boolean isCleanerAlive() {
    return Thread.getAllStackTraces()
                 .keySet()
                 .stream()
                 .anyMatch(thread -> thread.isAlive() && "files-binaries-copies-cleaner".equals(thread.getName()));
  }

}
