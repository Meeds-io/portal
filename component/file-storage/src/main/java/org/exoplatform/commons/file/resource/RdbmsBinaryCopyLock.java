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
package org.exoplatform.commons.file.resource;

import java.util.concurrent.locks.ReentrantLock;

/**
 * The lock of a binary's local copy, kept only while a thread uses it.
 */
class RdbmsBinaryCopyLock extends ReentrantLock {

  private static final long serialVersionUID = 5262738291546067303L;

  /** Count of the threads that retained the lock, changed under the map's own lock of its key. */
  private int               users;

  int retain() {
    return ++users;
  }

  int release() {
    return --users;
  }

}
