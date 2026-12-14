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
package org.exoplatform.services.organization.idm;

/**
 * Writes one attribute of a user's profile, and nothing else of it. A profile
 * save writes back every attribute it read: two requests saving the same
 * profile for different attributes lose one of the two changes. An attribute
 * written through here is never carried by another writer's stale copy of the
 * profile, as long as that other writer goes through here too.
 */
public interface UserProfileAttributeWriter {

  /**
   * Profile attribute holding the user's language
   */
  String USER_LANGUAGE_ATTRIBUTE  = "user.language";

  /**
   * Profile attribute holding the user's time zone
   */
  String USER_TIME_ZONE_ATTRIBUTE = "user.timeZone";

  /**
   * Writes one attribute of a user's profile. No profile listener is called.
   *
   * @param userName name of an existing user
   * @param name name of the attribute, one of those this writer accepts
   * @param value value of the attribute, null or empty to clear it
   * @throws IllegalArgumentException when the attribute isn't one this writer
   *           accepts
   * @throws Exception when the store can't be written
   */
  void saveAttribute(String userName, String name, String value) throws Exception;

}
