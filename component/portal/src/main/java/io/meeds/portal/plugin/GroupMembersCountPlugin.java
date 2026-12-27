/**
 * This file is part of the Meeds project (https://meeds.io/).
 *
 * Copyright (C) 2020 - 2026 Meeds Association contact@meeds.io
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
package io.meeds.portal.plugin;

import java.util.List;
import java.util.Map;

import org.exoplatform.services.security.Identity;

/**
 * Counts the members of groups for the lists that show them. The addon that
 * knows the members of a group implements it; without one, no count is given.
 */
public interface GroupMembersCountPlugin {

  /**
   * @param groupIds the groups to count the members of
   * @param identity the user asking for the counts
   * @return the number of members of each group whose members the user is
   *         allowed to count, members of its nested groups included. A group the
   *         user isn't given a count for is absent.
   */
  Map<String, Long> countMembers(List<String> groupIds, Identity identity);

}
