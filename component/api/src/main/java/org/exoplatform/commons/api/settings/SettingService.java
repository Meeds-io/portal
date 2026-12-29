/**
 * This file is part of the Meeds project (https://meeds.io/).
 *
 * Copyright (C) 2020 - 2025 Meeds Association contact@meeds.io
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
package org.exoplatform.commons.api.settings;

import org.exoplatform.commons.api.settings.data.Context;
import org.exoplatform.commons.api.settings.data.Scope;

import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Stores and removes a value associated with a key.
 * 
 * @LevelAPI Experimental
 */
public interface SettingService {

  /**
   * Sets a value with the key that is composed by context, scope, key. The value
   * will be saved in the database.
   *
   * @param context The context with which the specified value is associated.
   * @param scope The scope with which the specified value is associated.
   * @param key The key with which the specified value is associated.
   * @param value The value associated with the specified key.
   * @LevelAPI Experimental
   */
  public void set(Context context, Scope scope, String key, SettingValue<?> value);

  /**
   * Saves a value with the key that is composed by context, scope, key only
   * when no value is stored for it. The call that saves the value answers
   * true, and a call for a key that has a value stored answers false,
   * whichever node of the cluster stored it. A call that could not save the
   * value, nor find one stored, fails with an exception, unlike
   * {@link #set(Context, Scope, String, SettingValue)}, whose failure may only
   * be logged. This default fails: an implementation that stores the value
   * overrides it with a check that the nodes of the cluster share, since a
   * check that is not atomic would give a guarantee it does not hold. An
   * implementation states where its check does not hold.
   * <p>
   * No transaction may be active on the calling thread: the call commits its
   * own, and a refusal that the database raises when the enclosing transaction
   * ends could not be answered as a stored value. An implementation fails with
   * an {@link IllegalStateException} when one is active.
   *
   * @param context The context with which the specified value is associated.
   * @param scope The scope with which the specified value is associated.
   * @param key The key with which the specified value is associated.
   * @param value The value associated with the specified key.
   * @return true when this call saved the value, false when a value was
   *         already stored for the key
   * @throws IllegalStateException when a transaction is active on the calling
   *           thread
   * @LevelAPI Experimental
   */
  default boolean setIfAbsent(Context context, Scope scope, String key, SettingValue<?> value) {
    throw new UnsupportedOperationException("This setting service can't store a value only when none is stored");
  }

  /**
   * Replaces the value of the key that is composed by context, scope, key, only
   * when the stored value equals the expected one, compared as text and case
   * sensitively. The call that replaces the value answers true, and a call that
   * finds another value, or no value at all, answers false and stores nothing,
   * whichever node of the cluster wrote what is stored. A call that could not
   * replace the value, nor find the stored one, fails with an exception, unlike
   * {@link #set(Context, Scope, String, SettingValue)}, whose failure may only
   * be logged. A key with no value is stored with
   * {@link #setIfAbsent(Context, Scope, String, SettingValue)}. This default
   * fails: an implementation that stores the value overrides it with a check
   * that the nodes of the cluster share, since a check that is not atomic would
   * give a guarantee it does not hold.
   * <p>
   * No transaction may be active on the calling thread: the call commits its
   * own. An implementation fails with an {@link IllegalStateException} when one
   * is active.
   *
   * @param context The context with which the specified value is associated.
   * @param scope The scope with which the specified value is associated.
   * @param key The key with which the specified value is associated.
   * @param expected The value that must be stored for the replacement to happen.
   * @param value The value to store.
   * @return true when this call stored the value, false when the stored value
   *         is not the expected one or when the key has no value
   * @throws IllegalStateException when a transaction is active on the calling
   *           thread
   * @LevelAPI Experimental
   */
  default boolean replace(Context context, Scope scope, String key, SettingValue<?> expected, SettingValue<?> value) {
    throw new UnsupportedOperationException("This setting service can't replace a value only when it holds the expected one");
  }

  /**
   * Removes a value associated with a specified composite key.
   *
   * @param context The context with which the specified value is associated.
   * @param scope The scope with which the specified value is associated.
   * @param key The key with which the specified value is associated.
   * @LevelAPI Experimental
   */
  public void remove(Context context, Scope scope, String key);

  /**
   * Removes all values associated with a specified context and scope from the
   * database.
   *
   * @param context The context with which the specified value is associated. The
   *          context type must be USER and context, and Id must not be "null".
   * @param scope The scope with which the specified value is associated. The
   *          scope.id must not be "null".
   * @LevelAPI Experimental
   */
  public void remove(Context context, Scope scope);

  /**
   * Removes all values associated with a specified context from the database.
   * 
   * @param context The context with which the specified value is associated. The
   *          context type must be USER and context, and Id must not be "null".
   * @LevelAPI Experimental
   */
  public void remove(Context context);

  /**
   * Gets values associated with a specified composite key (context, scope, key)
   * in the database.
   *
   * @param context The context with which the specified value is associated. The
   *          context type must be USER and context and Id must not be "null".
   * @param scope The scope with which the specified value is associated. The
   *          scope.id must not be "null".
   * @param key The key with which the specified value is associated.
   * @LevelAPI Experimental
   */
  public SettingValue<?> get(Context context, Scope scope, String key);

  /**
   * Gets the value associated with a specified composite key (context, scope,
   * key) like {@link #get(Context, Scope, String)}, but a read that could not
   * be completed raises an exception instead of being answered as an absent
   * value. A returned null always means that the key is absent. This default
   * delegates to {@link #get(Context, Scope, String)}: an implementation whose
   * {@code get} answers a failed read with null overrides this method.
   *
   * @param context The context with which the specified value is associated.
   * @param scope The scope with which the specified value is associated.
   * @param key The key with which the specified value is associated.
   * @return the value, or null when the key is absent
   * @LevelAPI Experimental
   */
  default SettingValue<?> getOrThrow(Context context, Scope scope, String key) {
    return get(context, scope, key);
  }

  /**
   * Gets the value associated with a specified composite key (context, scope,
   * key) from the store, never from a cache, like
   * {@link #getOrThrow(Context, Scope, String)} for a read that could not be
   * completed. A request that has already read or written the setting gets the
   * stored value too; inside an active transaction, the value is the one this
   * transaction sees. This default delegates to
   * {@link #getOrThrow(Context, Scope, String)}: an implementation that reads a
   * cache there overrides this method.
   *
   * @param context The context with which the specified value is associated.
   * @param scope The scope with which the specified value is associated.
   * @param key The key with which the specified value is associated.
   * @return the value, or null when the key is absent
   * @LevelAPI Experimental
   */
  default SettingValue<?> getFromStore(Context context, Scope scope, String key) {
    return getOrThrow(context, scope, key);
  }

  /**
   * Returns the total count of contexts by type
   *
   * @param contextType context type name ('USER' OR 'GLOBAL')
   * @return count of contexts by type
   */
  default long countContextsByType(String contextType) {
    return 0;
  }

  /**
   * Returns context names by type
   *
   * @param contextType context type name ('USER' OR 'GLOBAL')
   * @param offset query offset
   * @param limit query max results
   * @return the list of context names
   */
  default List<String> getContextNamesByType(String contextType, int offset, int limit) {
    return null;
  }

  /**
   * Get settings related to a scope and a context
   *
   * @param context {@link Context} used to search settings
   * @return {@link Map} of settings with key = setting name and as value =
   *         corresponding {@link SettingValue}
   */
  Map<Scope, Map<String, SettingValue<String>>> getSettingsByContext(Context context);

  /**
   * Gets a list of names of contexts of a chosen type that have a setting
   * associated to a dedicated scope
   *
   * @param contextType type of context used in filter
   * @param scopeType type of scope used in filter
   * @param scopeName name of scope used in filter
   * @param settingName name of setting used in filter
   * @param offset search query offset
   * @param limit search query limit
   * @return a {@link List} of {@link String} for filtered context names
   */
  List<Context> getContextsByTypeAndScopeAndSettingName(String contextType,
                                                        String scopeType,
                                                        String scopeName,
                                                        String settingName,
                                                        int offset,
                                                        int limit);

  /**
   * Gets a list of names of contexts of a chosen type that doesn't have settings
   * associated to a dedicated scope
   *
   * @param contextType type of context used in filter
   * @param scopeType type of scope used in filter
   * @param scopeName name of scope used in filter
   * @param settingName
   * @param offset search query offset
   * @param limit search query limit
   * @return a {@link Set} of {@link String} for filtered context names
   */
  public Set<String> getEmptyContextsByTypeAndScopeAndSettingName(String contextType,
                                                                  String scopeType,
                                                                  String scopeName,
                                                                  String settingName,
                                                                  int offset,
                                                                  int limit);

  /**
   * Saves a {@link Context} on database
   *
   * @param context context to save
   */
  public void save(Context context);

  /**
   * Get a list of settings that belongs to the context and scope
   *
   * @param contextType type of ontext
   * @param contextName name of ontext
   * @param scopeType type of scope
   * @param scopeName name of scope
   * @return Map of settings key and value
   */
  public Map<String, SettingValue> getSettingsByContextAndScope(String contextType,
                                                                String contextName,
                                                                String scopeType,
                                                                String scopeName);

}
