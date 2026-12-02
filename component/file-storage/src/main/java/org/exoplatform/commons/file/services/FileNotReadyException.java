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
package org.exoplatform.commons.file.services;

import java.io.IOException;

/**
 * The stored file exists, and its content cannot be read yet: its local copy
 * is being made by another reader, or was left incomplete. The same read
 * succeeds later.
 */
public class FileNotReadyException extends IOException {

  private static final long serialVersionUID = -2954761130187704405L;

  public FileNotReadyException(String message) {
    super(message);
  }

  public FileNotReadyException(String message, Throwable cause) {
    super(message, cause);
  }

}
