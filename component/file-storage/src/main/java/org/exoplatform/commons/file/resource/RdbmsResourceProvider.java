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
package org.exoplatform.commons.file.resource;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.URL;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.Calendar;
import java.util.Date;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

import org.apache.commons.lang3.StringUtils;

import org.exoplatform.commons.file.model.FileInfo;
import org.exoplatform.commons.file.model.FileItem;
import org.exoplatform.commons.file.storage.dao.FileBinaryDAO;
import org.exoplatform.commons.file.storage.entity.FileBinaryEntity;
import org.exoplatform.commons.utils.PropertyManager;
import org.exoplatform.container.ExoContainer;
import org.exoplatform.container.ExoContainerContext;
import org.exoplatform.container.component.RequestLifeCycle;
import org.exoplatform.services.log.ExoLogger;
import org.exoplatform.services.log.Log;

/**
 * This class provide database implementation of the File RDBMS API.
 */
public class RdbmsResourceProvider implements BinaryProvider {
  public static final String       COPIES_PATH_PROPERTY     = "exo.files.binaries.rdbms.copies.path";

  public static final String       COPIES_MAX_SIZE_PROPERTY = "exo.files.binaries.rdbms.copies.maxSize";

  public static final String       UPLOAD_LIMIT_PROPERTY    = "exo.uploadLimit";

  public static final long         DEFAULT_COPIES_MAX_SIZE  = 2048;

  public static final long         DEFAULT_UPLOAD_LIMIT     = 10;

  public static final String       COPIES_FOLDER            = "files-binaries";

  private static final Log         LOG                      = ExoLogger.getLogger(RdbmsResourceProvider.class);

  private static final long        MEGABYTE                 = 1024L * 1024;

  private FileBinaryDAO            fileBinaryDAO;

  private RdbmsBinaryCopies        copies;

  private ScheduledExecutorService copiesCleaner;

  public RdbmsResourceProvider(FileBinaryDAO fileBinaryDAO) {
    this.fileBinaryDAO = fileBinaryDAO;
  }

  /**
   * Deletes the incomplete local copies a previous run left, then starts the
   * hourly task that deletes the copies of the binaries the store no longer
   * holds. The task runs on a thread of its own on each server, since the
   * copies are local to it.
   */
  @Override
  public void start() {
    ExoContainer container = ExoContainerContext.getCurrentContainer();
    getCopies().deleteTemps();
    copiesCleaner = Executors.newSingleThreadScheduledExecutor(task -> {
      Thread thread = new Thread(task, "files-binaries-copies-cleaner");
      thread.setDaemon(true);
      return thread;
    });
    copiesCleaner.scheduleWithFixedDelay(() -> cleanUpCopies(container), 0, 1, TimeUnit.HOURS);
  }

  @Override
  public void stop() {
    if (copiesCleaner != null) {
      copiesCleaner.shutdownNow();
      copiesCleaner = null;
    }
  }

  /**
   * A binary of at most {@link RdbmsBinaryCopies#CHUNK_SIZE} is read in one
   * query. A larger one is read from its local copy, made first when this
   * server has none.
   */
  @Override
  public InputStream openStream(String name, long size) throws IOException {
    if (size <= RdbmsBinaryCopies.CHUNK_SIZE || !getCopies().accepts(name)) {
      FileBinaryEntity fileBinaryEntity = fileBinaryDAO.findFileBinaryByName(name);
      byte[] bytes = fileBinaryEntity == null ? null : fileBinaryEntity.getData();
      return bytes == null ? null : new ByteArrayInputStream(bytes);
    }
    return getCopies().open(name, size);
  }

  @Override
  public void put(String name, InputStream data) throws IOException {
    Date now = Calendar.getInstance().getTime();
    FileBinaryEntity fileBinaryEntity = new FileBinaryEntity();
    fileBinaryEntity.setData(FileUtils.readBytes(data));
    fileBinaryEntity.setName(name);
    fileBinaryEntity.setUpdatedDate(now);
    fileBinaryDAO.create(fileBinaryEntity);
  }

  @Override
  public void put(FileItem fileItem) throws IOException {
    Date now = Calendar.getInstance().getTime();
    FileBinaryEntity fileBinaryEntity = new FileBinaryEntity();
    fileBinaryEntity.setData(FileUtils.readBytes(fileItem.getAsStream()));
    fileBinaryEntity.setName(fileItem.getFileInfo().getChecksum());
    fileBinaryEntity.setUpdatedDate(now);
    fileBinaryDAO.create(fileBinaryEntity);
  }

  @Override
  public void put(String name, byte[] data) throws IOException {
    Date now = Calendar.getInstance().getTime();
    FileBinaryEntity fileBinaryEntity = new FileBinaryEntity();
    fileBinaryEntity.setData(data);
    fileBinaryEntity.setName(name);
    fileBinaryEntity.setUpdatedDate(now);
    fileBinaryDAO.create(fileBinaryEntity);
  }

  @Override
  public InputStream getStream(String name) {
    InputStream stream = null;
    byte[] bytes = fileBinaryDAO.findFileBinaryByName(name).getData();
    if (bytes != null) {
      stream = new ByteArrayInputStream(bytes);
    }
    return stream;
  }

  @Override
  public String getFilePath(FileInfo fileInfo) {
    FileBinaryEntity fileBinaryEntity = fileBinaryDAO.findFileBinaryByName(fileInfo.getChecksum());
    return fileBinaryEntity != null ? "rdbms:" + fileBinaryEntity.getId() : null;
  }

  @Override
  public String getFilePath(String name) {
    FileBinaryEntity fileBinaryEntity = fileBinaryDAO.findFileBinaryByName(name);
    return fileBinaryEntity != null ? "rdbms:" + fileBinaryEntity.getId() : null;
  }

  @Override
  public byte[] getBytes(String name) {
    return fileBinaryDAO.findFileBinaryByName(name).getData();
  }

  @Override
  public void remove(String name) throws IOException {
    FileBinaryEntity fileBinaryEntity = fileBinaryDAO.findFileBinaryByName(name);
    if (fileBinaryEntity != null)
      fileBinaryDAO.delete(fileBinaryEntity);
    getCopies().remove(name);
  }

  @Override
  public boolean remove(FileInfo fileInfo) throws IOException {
    FileBinaryEntity fileBinaryEntity = fileBinaryDAO.findFileBinaryByName(fileInfo.getChecksum());
    getCopies().remove(fileInfo.getChecksum());
    if (fileBinaryEntity != null) {
      fileBinaryDAO.delete(fileBinaryEntity);
      return true;
    }
    return false;
  }

  @Override
  public boolean exists(String name) throws IOException {
    FileBinaryEntity fileBinaryEntity = fileBinaryDAO.findFileBinaryByName(name);
    return fileBinaryEntity != null;
  }

  @Override
  public long lastModified(String name) throws IOException {
    FileBinaryEntity fileBinaryEntity = fileBinaryDAO.findFileBinaryByName(name);
    return fileBinaryEntity.getUpdatedDate().getTime();
  }

  @Override
  public URL getURL(String name) {
    throw new UnsupportedOperationException();
  }

  @Override
  public String getLocation() {
    return "rdbms";
  }

  @Override
  public boolean equals(Object o) {
    if (this == o) {
      return true;
    }
    if (o == null || getClass() != o.getClass()) {
      return false;
    }
    RdbmsResourceProvider that = (RdbmsResourceProvider) o;
    return getLocation().equals(that.getLocation());
  }

  @Override
  public int hashCode() {
    return getLocation().hashCode();
  }

  @Override
  public String toString() {
    return getLocation();
  }

  private void cleanUpCopies(ExoContainer container) {
    ExoContainerContext.setCurrentContainer(container);
    RequestLifeCycle.begin(container);
    try {
      getCopies().cleanUp();
    } catch (Throwable e) { // NOSONAR a throw would end the scheduled task for good
      LOG.warn("Error while cleaning the local copies of binaries", e);
    } finally {
      RequestLifeCycle.end();
    }
  }

  private RdbmsBinaryCopies getCopies() {
    if (copies == null) {
      copies = new RdbmsBinaryCopies(getCopiesPath(),
                                     getCopiesMaxSize(),
                                     (name, offset, length) -> fileBinaryDAO.findBinaryRange(name, (int) offset, length),
                                     fileBinaryDAO::existsByName);
    }
    return copies;
  }

  /**
   * @return the folder of the copies, one of their own under the configured
   *         path: every file in it is taken as a copy, removed once its
   *         binary is gone. The path is one of the server's local disk, never
   *         shared between servers: each server locks, resumes and cleans its
   *         copies on its own.
   */
  private static Path getCopiesPath() {
    String path = PropertyManager.getProperty(COPIES_PATH_PROPERTY);
    return Paths.get(StringUtils.isBlank(path) ? System.getProperty("java.io.tmpdir") : path, COPIES_FOLDER);
  }

  /**
   * @return the bound of the local copies, in bytes: one under the largest
   *         upload would refuse the copy of a file the platform accepted, so
   *         it is raised to it
   */
  static long getCopiesMaxSize() {
    long maxSize = getMegabytes(COPIES_MAX_SIZE_PROPERTY, DEFAULT_COPIES_MAX_SIZE);
    long uploadLimit = getMegabytes(UPLOAD_LIMIT_PROPERTY, DEFAULT_UPLOAD_LIMIT);
    if (maxSize < uploadLimit) {
      LOG.warn("{}={} MB is under the upload limit {}={} MB, {} MB is used instead",
               COPIES_MAX_SIZE_PROPERTY,
               maxSize,
               UPLOAD_LIMIT_PROPERTY,
               uploadLimit,
               uploadLimit);
      maxSize = uploadLimit;
    }
    return maxSize * MEGABYTE;
  }

  private static long getMegabytes(String property, long defaultValue) {
    String value = PropertyManager.getProperty(property);
    try {
      return StringUtils.isBlank(value) ? defaultValue : Long.parseLong(value.trim());
    } catch (NumberFormatException e) {
      LOG.warn("Invalid value '{}' for {}, {} MB is used instead", value, property, defaultValue);
      return defaultValue;
    }
  }

}
