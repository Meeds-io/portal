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
package org.gatein.portal.idm.impl.credential;

import java.util.function.Consumer;
import java.util.function.Supplier;

import org.picketlink.idm.api.CredentialEncoder;

/**
 * A {@link CredentialEncoder} that separates what it reads from the identity
 * store from the hash computation, so that a caller can release its database
 * connection between the two
 */
public interface TwoStepCredentialEncoder extends CredentialEncoder {

  /**
   * Reads from the identity store what the hash of a password needs, and writes
   * nothing to it
   *
   * @param username login of the account the password belongs to
   * @param rawPassword password to hash
   * @param newSalt receives the salt generated for an account that has none, to
   *          be stored together with the hash, never null
   * @return the hash computation, which doesn't use the identity store. For an
   *         account that has a salt, it gives the same value as
   *         {@link #encodeCredential(String, String)}. It throws a
   *         {@link HashRefusedException} when too many hashes are waiting
   */
  Supplier<String> prepareEncoding(String username, String rawPassword, Consumer<String> newSalt);

}
