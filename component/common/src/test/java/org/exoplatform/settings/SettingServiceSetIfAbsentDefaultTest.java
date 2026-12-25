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
package org.exoplatform.settings;

import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.CALLS_REAL_METHODS;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

import org.junit.jupiter.api.Test;

import org.exoplatform.commons.api.settings.SettingService;
import org.exoplatform.commons.api.settings.SettingValue;
import org.exoplatform.commons.api.settings.data.Context;
import org.exoplatform.commons.api.settings.data.Scope;

public class SettingServiceSetIfAbsentDefaultTest {

  /**
   * A setting service that does not override the method fails: a fallback on a
   * read then a save would not hold for the cluster, and would claim it did.
   */
  @Test
  public void setIfAbsentFailsWhenTheServiceDoesNotOverrideIt() {
    SettingService service = mock(SettingService.class, CALLS_REAL_METHODS);

    assertThrows(UnsupportedOperationException.class,
                 () -> service.setIfAbsent(Context.GLOBAL, Scope.GLOBAL, "key", SettingValue.create("value")));

    verify(service, never()).set(any(Context.class), any(Scope.class), any(String.class), any(SettingValue.class));
  }

  @Test
  public void replaceFailsWhenTheServiceDoesNotOverrideIt() {
    SettingService service = mock(SettingService.class, CALLS_REAL_METHODS);

    assertThrows(UnsupportedOperationException.class,
                 () -> service.replace(Context.GLOBAL,
                                       Scope.GLOBAL,
                                       "key",
                                       SettingValue.create("expected"),
                                       SettingValue.create("value")));

    verify(service, never()).set(any(Context.class), any(Scope.class), any(String.class), any(SettingValue.class));
  }
}
