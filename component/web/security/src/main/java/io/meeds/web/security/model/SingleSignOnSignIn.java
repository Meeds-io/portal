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
package io.meeds.web.security.model;

import java.io.Serializable;

/**
 * The sign-in a single sign-on remembers: the sign-in time of its user, and
 * when it was last stored, which tells when to store it again.
 *
 * @param login the login of the user, as stored
 * @param time the sign-in time, in epoch milliseconds
 * @param storedAt when it was last stored, in epoch milliseconds
 */
public record SingleSignOnSignIn(String login, long time, long storedAt) implements Serializable {

  /**
   * @param username the login of a user, as stored
   * @return true when the sign-in is that user's
   */
  public boolean isOf(String username) {
    return login != null && login.equals(username);
  }

}
