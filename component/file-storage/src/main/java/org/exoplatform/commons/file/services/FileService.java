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
package org.exoplatform.commons.file.services;

import org.exoplatform.commons.file.model.FileInfo;
import org.exoplatform.commons.file.model.FileItem;

import java.io.IOException;
import java.io.InputStream;
import java.util.List;

/**
 * Created by The eXo Platform SAS Author : eXoPlatform exo@exoplatform.com
 */
public interface FileService {
  /**
   * Get only the file info of the given id
   *
   * @param id file id
   * @return file info
   */
  public FileInfo getFileInfo(long id);

  /**
   * Get the file (info + binary) of the given id
   *
   * @param id file id
   * @return fileItem
   * @throws FileStorageException signals that an I/O exception of some sort has
   *           occurred.
   */
  public FileItem getFile(long id) throws FileStorageException;

  /**
   * Opens the stored content of a file for a read that must not hold it whole
   * in memory, as the read of a part of a large file. The caller closes the
   * stream. To call outside a transaction: on the database store the first
   * read of a large file copies it, for up to 50 seconds, by queries that
   * open no transaction of their own and join the caller's. The size the
   * file was written with has to be the length of its content: the database
   * store reads a large file up to that size, and refuses another one with a
   * {@link BinarySizeMismatchException}.
   *
   * @param id file id
   * @return the stream of the stored content, or null when the file does not
   *         exist, is deleted or has no stored content
   * @throws IOException when the content cannot be read, a
   *           {@link FileNotReadyException} when it cannot be read yet
   */
  default InputStream getFileInputStream(long id) throws IOException {
    try {
      FileItem file = getFile(id);
      return file == null ? null : file.getAsStream();
    } catch (FileStorageException e) {
      throw new IOException("Cannot read the content of file " + id, e);
    }
  }

  /**
   * Store the file using the provided DAO and binary provider. This method is
   * transactional, meaning that if the write of the info or of the binary
   * fails, nothing must be persisted.
   *
   * @param file file item
   * @return updated file item
   * @throws IOException signals that an I/O exception of some sort has
   *           occurred.
   * @throws FileStorageException signals that an error occur on save resource.
   */
  public FileItem writeFile(FileItem file) throws FileStorageException, IOException;

  /**
   * Update the stored file using the provided DAO and binary provider. This
   * method is transactional, meaning that if the write of the info or of the
   * binary fails, nothing must be persisted.
   *
   * @param file file item
   * @return updated file item
   * @throws IOException signals that an I/O exception of some sort has
   *           occurred.
   * @throws FileStorageException signals that an error occur on save resource.
   */
  public FileItem updateFile(FileItem file) throws FileStorageException, IOException;

  /**
   * Delete file with the given id The file is not physically deleted, it is
   * only a logical deletion
   *
   * @param id Id of the file to delete
   * @return file Info
   */
  public FileInfo deleteFile(long id);
  
  /**
   * Get the files info of the given checksum
   *
   * @param checksum files checksum
   * @return list file info
   * @throws Exception
   */
  default public List<FileInfo> getFileInfoListByChecksum(String checksum) throws Exception {
    throw new UnsupportedOperationException();
  }
  
  /**
   * Get the files (info + binary) of the given checksum
   *
   * @param checksum files checksum
   * @return list fileItem
   * @throws FileStorageException signals that an I/O exception of some sort has
   *           occurred.
   */
  default public List<FileItem> getFilesByChecksum(String checksum) throws FileStorageException {
    throw new UnsupportedOperationException();
  }
}
