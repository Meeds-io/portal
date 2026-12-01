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
package org.exoplatform.commons.file.storage.dao.impl;

import org.exoplatform.commons.file.storage.dao.FileBinaryDAO;
import org.exoplatform.commons.file.storage.entity.FileBinaryEntity;
import org.exoplatform.commons.persistence.impl.GenericDAOJPAImpl;

import org.hibernate.dialect.HSQLDialect;

import io.meeds.common.ContainerTransactional;

import jakarta.persistence.NoResultException;
import jakarta.persistence.PersistenceException;
import jakarta.persistence.TypedQuery;

import java.sql.Blob;
import java.sql.SQLException;
import java.util.List;

/**
 * Data Access Object layer for binary data files. Created by The eXo Platform
 * SAS Author : eXoPlatform exo@exoplatform.com
 */
public class FileBinaryDAOImpl extends GenericDAOJPAImpl<FileBinaryEntity, Long> implements FileBinaryDAO {

  public static final int     RANGE_QUERY_TIMEOUT_MILLIS = 10000;

  private static final String RANGE_QUERY                =
                                          "SELECT SUBSTRING(DATA FROM ?1 FOR ?2) FROM FILES_BINARY WHERE NAME = ?3";

  /**
   * HSQLDB refuses SUBSTRING on a BLOB column from any byte after the first
   * one (2.7.3, in memory and on file) and accepts it on the column cast to a
   * binary string.
   */
  private static final String HSQLDB_RANGE_QUERY         =
                                                 "SELECT SUBSTRING(CAST(DATA AS LONGVARBINARY) FROM ?1 FOR ?2) FROM FILES_BINARY WHERE NAME = ?3";

  private static final String COUNT_QUERY                = "SELECT COUNT(t) FROM FileBinaryEntity t WHERE t.name = :name";

  private static final String QUERY_TIMEOUT_HINT         = "jakarta.persistence.query.timeout";

  @Override
  public FileBinaryEntity findFileBinaryByName(String name) {
    TypedQuery<FileBinaryEntity> query =
                                       getEntityManager().createNamedQuery("FileBinaryEntity.findByName", FileBinaryEntity.class)
                                                         .setParameter("name", name);
    try {
      return query.getSingleResult();
    } catch (NoResultException ex) {
      return null;
    }
  }


  @Override
  @ContainerTransactional
  public byte[] findBinaryRange(String name, int offset, int length) {
    // SQL counts the bytes from 1
    String query = getHibernateDialect() instanceof HSQLDialect ? HSQLDB_RANGE_QUERY : RANGE_QUERY;
    List<?> rows = getEntityManager().createNativeQuery(query)
                                     .setParameter(1, offset + 1)
                                     .setParameter(2, length)
                                     .setParameter(3, name)
                                     .setHint(QUERY_TIMEOUT_HINT, RANGE_QUERY_TIMEOUT_MILLIS)
                                     .getResultList();
    return rows.isEmpty() ? null : toBytes(rows.get(0));
  }

  @Override
  @ContainerTransactional
  public boolean existsByName(String name) {
    Long count = getEntityManager().createQuery(COUNT_QUERY, Long.class).setParameter("name", name).getSingleResult();
    return count != null && count > 0;
  }

  private static byte[] toBytes(Object data) {
    try {
      if (data instanceof byte[] bytes) {
        return bytes;
      } else if (data instanceof Blob blob) {
        return blob.length() == 0 ? new byte[0] : blob.getBytes(1, (int) blob.length());
      } else if (data == null) {
        return new byte[0];
      }
    } catch (SQLException e) {
      throw new PersistenceException("Unable to read the part of a binary", e);
    }
    throw new PersistenceException("Unexpected type for the part of a binary: " + data.getClass().getName());
  }

}
