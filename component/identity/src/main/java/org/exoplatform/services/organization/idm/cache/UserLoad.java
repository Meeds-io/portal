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
package org.exoplatform.services.organization.idm.cache;

import org.exoplatform.services.organization.User;

/**
 * The answer of one load of a user by name, shared by the readers that asked
 * for a spelling of it while it was running
 *
 * @param requestedName        the name the load was made for
 * @param user                 the account the store found, null when it found
 *                               none
 * @param inStartedTransaction true when the loading thread's IDM transaction had
 *                               started before the read, which then may not see
 *                               what was committed since
 */
record UserLoad(String requestedName, User user, boolean inStartedTransaction) {

  /**
   * @param  userName the name a reader of this load asked for
   * @return          true when this is the answer to that name: the load was
   *                  made for it, or found the account stored under it
   */
  boolean answers(String userName) {
    return requestedName.equals(userName) || (user != null && user.getUserName().equals(userName));
  }
}
