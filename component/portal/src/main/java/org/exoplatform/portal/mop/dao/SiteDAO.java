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
package org.exoplatform.portal.mop.dao;

import java.util.List;

import org.exoplatform.commons.api.persistence.GenericDAO;
import org.exoplatform.portal.jdbc.entity.SiteEntity;
import org.exoplatform.portal.mop.SiteFilter;
import org.exoplatform.portal.mop.SiteKey;
import org.exoplatform.portal.mop.SiteType;

public interface SiteDAO extends GenericDAO<SiteEntity, Long> {

  SiteEntity findByKey(SiteKey siteKey);

  /**
   * Reads the site row again from the database, bypassing the state already
   * loaded in the current persistence context
   *
   * @param entity a site entity loaded by this DAO, detached from the
   *          persistence context by this call
   * @return the entity read again, null when the site was removed meanwhile
   */
  SiteEntity refresh(SiteEntity entity);

  /**
   * Reads the site row from the database under a write lock held until the
   * current transaction ends, bypassing the state already loaded in the
   * current persistence context
   *
   * @param id technical identifier of the site
   * @return the entity read under the lock, null when the site doesn't exist
   */
  SiteEntity findForUpdate(Long id);

  /**
   * Reads the stored properties of a site under a write lock on its row, held
   * until the current transaction ends
   *
   * @param id technical identifier of the site
   * @return the stored properties as JSON, null when the site doesn't exist
   */
  String findPropertiesForUpdate(Long id);

  List<SiteEntity> findByType(SiteType siteType);

  List<SiteKey> findSiteKey(SiteType siteType);

  List<String> findPortalSites(int offset, int limit);

  List<String> findGroupSites(int offset, int limit);

  List<String> findSpaceSites(int offset, int limit);

  List<String> findUserSites(int offset, int limit);

  List<SiteKey> findSitesKeys(SiteFilter siteFilter);
}
