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

import org.exoplatform.commons.file.model.FileInfo;
import org.exoplatform.commons.file.model.FileItem;

import java.io.IOException;
import java.io.InputStream;
import java.net.URL;

/**
 * When implementing a resource store you should implement equals and hashCode
 * method. A store is equals to another if the store location is the same.
 * Created by The eXo Platform SAS Author : eXoPlatform exo@exoplatform.com
 */
public interface BinaryProvider {

  void put(final String name, final InputStream data) throws IOException;

  void put(final FileItem fileItem) throws IOException;

  void put(final String name, final byte[] data) throws IOException;

  InputStream getStream(final String name);

  String getFilePath(final FileInfo fileInfo) throws IOException;

  String getFilePath(String name) throws IOException;

  byte[] getBytes(final String name);

  void remove(final String name) throws IOException;

  boolean remove(final FileInfo fileInfo) throws IOException;

  boolean exists(final String name) throws IOException;

  long lastModified(String name) throws IOException;

  URL getURL(final String name);

  String getLocation();

  /**
   * Opens the binary for a read that must not hold it whole in memory, as the
   * read of a part of a large file.
   *
   * @param name binary name
   * @param size the length of the stored binary: a store that reads it by
   *          parts refuses another size with a
   *          {@link org.exoplatform.commons.file.services.BinarySizeMismatchException}
   * @return the binary's stream, or null when the store has no such binary
   * @throws IOException when the binary cannot be read, a
   *           {@link org.exoplatform.commons.file.services.FileNotReadyException}
   *           when it cannot be read yet
   */
  default InputStream openStream(String name, long size) throws IOException {
    return getStream(name);
  }

  /**
   * Starts what the store runs beside its reads and writes. Called on the
   * selected store only.
   */
  default void start() {
    // Nothing to start by default
  }

  /**
   * Stops what {@link #start()} started.
   */
  default void stop() {
    // Nothing to stop by default
  }

}
