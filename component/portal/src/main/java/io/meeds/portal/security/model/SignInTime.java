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
package io.meeds.portal.security.model;

import java.io.Serializable;

/**
 * The time of a sign-in and the login, as stored, of the user it signed in: a
 * time counts only for that user
 *
 * @param login the login of the user signed in, as stored
 * @param time the time of the sign-in, in epoch milliseconds
 */
public record SignInTime(String login, long time) implements Serializable {

  /**
   * @param username a login, as stored
   * @return true when the sign-in is the one of that user
   */
  public boolean isOf(String username) {
    return login != null && login.equals(username);
  }

}
