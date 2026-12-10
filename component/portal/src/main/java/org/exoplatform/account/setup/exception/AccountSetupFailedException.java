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
package org.exoplatform.account.setup.exception;

/**
 * Thrown when the account setup could not be completed: its done state could
 * not be stored, or a step of it failed once the done state was stored. A
 * setup that was refused because the platform is already set up is not a
 * failure, and is not reported with it.
 */
public class AccountSetupFailedException extends RuntimeException {

  private static final long serialVersionUID = 4116395326571337306L;

  public AccountSetupFailedException(String message) {
    super(message);
  }

  public AccountSetupFailedException(String message, Throwable cause) {
    super(message, cause);
  }

}
