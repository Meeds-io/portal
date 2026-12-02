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
package org.exoplatform.commons.file.storage.dao;

import java.util.Arrays;

import org.exoplatform.commons.api.persistence.GenericDAO;
import org.exoplatform.commons.file.storage.entity.FileBinaryEntity;

/**
 * Data Access Object layer for binary data files.
 */
public interface FileBinaryDAO extends GenericDAO<FileBinaryEntity, Long> {
    FileBinaryEntity findFileBinaryByName(String name);

    /**
     * Reads a part of a binary. A database implementation reads it without
     * loading the rest of the binary; this default loads the binary whole and
     * suits an implementation that holds its binaries in memory only.
     *
     * @param name binary name
     * @param offset index of the first byte to read, starting at 0
     * @param length count of bytes to read
     * @return the bytes read, fewer than asked when the binary ends before, or
     *         null when no binary has this name
     */
    default byte[] findBinaryRange(String name, int offset, int length) {
      FileBinaryEntity fileBinaryEntity = findFileBinaryByName(name);
      if (fileBinaryEntity == null) {
        return null; // NOSONAR null tells a missing binary from an empty part
      }
      byte[] data = fileBinaryEntity.getData() == null ? new byte[0] : fileBinaryEntity.getData();
      int from = Math.min(offset, data.length);
      return Arrays.copyOfRange(data, from, (int) Math.min((long) from + length, data.length));
    }

    /**
     * @param name binary name
     * @return true when a binary has this name. A database implementation
     *         answers without reading the content; this default loads the
     *         binary and suits an implementation that holds its binaries in
     *         memory only.
     */
    default boolean existsByName(String name) {
      return findFileBinaryByName(name) != null;
    }
}
