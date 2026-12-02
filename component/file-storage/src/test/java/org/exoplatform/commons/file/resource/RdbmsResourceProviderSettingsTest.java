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

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import org.exoplatform.commons.utils.PropertyManager;

/**
 * The bound of the local copies, read from the server's properties.
 */
public class RdbmsResourceProviderSettingsTest {

  private static final long MEGABYTE = 1024L * 1024;

  @AfterEach
  public void tearDown() {
    // PropertyManager keeps the values it read: a blank one is read as unset
    PropertyManager.setProperty(RdbmsResourceProvider.COPIES_MAX_SIZE_PROPERTY, "");
    PropertyManager.setProperty(RdbmsResourceProvider.UPLOAD_LIMIT_PROPERTY, "");
  }

  @Test
  public void theBoundIs2048MegabytesWhenUnset() {
    assertEquals(2048 * MEGABYTE, RdbmsResourceProvider.getCopiesMaxSize());
  }

  @Test
  public void aBoundAboveTheUploadLimitIsKept() {
    PropertyManager.setProperty(RdbmsResourceProvider.COPIES_MAX_SIZE_PROPERTY, "4096");
    PropertyManager.setProperty(RdbmsResourceProvider.UPLOAD_LIMIT_PROPERTY, "200");

    assertEquals(4096 * MEGABYTE, RdbmsResourceProvider.getCopiesMaxSize());
  }

  @Test
  public void aBoundUnderTheUploadLimitIsRaisedToIt() {
    PropertyManager.setProperty(RdbmsResourceProvider.COPIES_MAX_SIZE_PROPERTY, "100");
    PropertyManager.setProperty(RdbmsResourceProvider.UPLOAD_LIMIT_PROPERTY, "200");

    assertEquals(200 * MEGABYTE, RdbmsResourceProvider.getCopiesMaxSize());
  }

  @Test
  public void aBoundUnderTheDefaultUploadLimitIsRaisedToIt() {
    PropertyManager.setProperty(RdbmsResourceProvider.COPIES_MAX_SIZE_PROPERTY, "5");

    assertEquals(10 * MEGABYTE, RdbmsResourceProvider.getCopiesMaxSize());
  }

  @Test
  public void anInvalidValueFallsBackToItsDefault() {
    PropertyManager.setProperty(RdbmsResourceProvider.COPIES_MAX_SIZE_PROPERTY, "abc");
    PropertyManager.setProperty(RdbmsResourceProvider.UPLOAD_LIMIT_PROPERTY, "many");

    assertEquals(2048 * MEGABYTE, RdbmsResourceProvider.getCopiesMaxSize());
  }

}
