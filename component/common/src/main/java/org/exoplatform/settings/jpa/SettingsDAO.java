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
package org.exoplatform.settings.jpa;

import java.util.List;

import org.exoplatform.commons.api.persistence.GenericDAO;
import org.exoplatform.settings.jpa.entity.SettingsEntity;

public interface SettingsDAO extends GenericDAO<SettingsEntity, Long> {

  List<SettingsEntity> getSettingsByContextTypeAndName(String contextType, String contextName);

  List<SettingsEntity> getSettingsByContextAndScope(String contextType, String contextName, String scopeType, String scopeName);

  SettingsEntity getSettingByContextAndScopeAndKey(String contextType, String contextName, String scopeType, String scopeName,
                                                   String key);

  /**
   * Reads the stored value of a setting, whatever state the persistence context
   * holds for it, without loading its context nor its scope.
   *
   * @return the stored values: none when the setting has no row, else one,
   *         which is empty when the row holds none
   */
  List<String> getStoredValues(String contextType, String contextName, String scopeType, String scopeName, String key);

  /**
   * Stores the value of a setting that has a row, by an update of the row when
   * the value differs from the stored one, whatever state the persistence
   * context holds for the setting, then detaches it.
   *
   * @return false when the setting has no row, so that nothing is stored
   */
  boolean updateStoredValue(String contextType,
                            String contextName,
                            String scopeType,
                            String scopeName,
                            String key,
                            String value);

  long countSettingsByNameAndValueAndScope(String scopeType, String scopeName, String key, String value);

  /**
   * Reads a setting from the database again, whatever state the persistence
   * context holds for it, and locks its row until the transaction ends, so
   * that no other transaction writes it in between.
   *
   * @param setting the setting to read again
   * @return the stored setting, or null when its row does not exist anymore
   */
  SettingsEntity reload(SettingsEntity setting);

  /**
   * Replaces the value of a setting by one update of its row, which applies
   * only while the row holds the expected value, then detaches the setting.
   *
   * @param setting the setting whose stored value is replaced
   * @param expectedValue the value that must be stored, compared as the
   *          database compares text
   * @param value the value to store
   * @return true when the row was updated
   */
  boolean replaceValue(SettingsEntity setting, String expectedValue, String value);

}
