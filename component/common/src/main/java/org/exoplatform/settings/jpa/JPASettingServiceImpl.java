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
package org.exoplatform.settings.jpa;

import org.apache.commons.lang3.StringUtils;
import org.exoplatform.commons.api.persistence.DataInitializer;
import org.exoplatform.commons.api.persistence.ExoTransactional;
import org.exoplatform.commons.api.settings.SettingService;
import org.exoplatform.commons.api.settings.SettingValue;
import org.exoplatform.commons.api.settings.data.*;
import org.exoplatform.commons.event.impl.EventManagerImpl;
import org.exoplatform.commons.persistence.impl.EntityManagerService;
import org.exoplatform.container.ExoContainerContext;
import org.exoplatform.services.listener.Event;
import org.exoplatform.services.log.ExoLogger;
import org.exoplatform.services.log.Log;
import org.exoplatform.settings.jpa.entity.ContextEntity;
import org.exoplatform.settings.jpa.entity.ScopeEntity;
import org.exoplatform.settings.jpa.entity.SettingsEntity;

import java.util.*;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.UnaryOperator;
import java.util.stream.Collectors;

import io.meeds.common.ContainerTransactional;

import jakarta.persistence.EntityManager;

import static org.exoplatform.settings.jpa.EntityConverter.convertContextToContextEntity;
import static org.exoplatform.settings.jpa.EntityConverter.convertScopeToScopeEntity;

/**
 * Created by The eXo Platform SAS Author : eXoPlatform exo@exoplatform.com Mar
 * 07, 2017
 */
public class JPASettingServiceImpl implements SettingService {

  private static final Log                                           LOG = ExoLogger.getLogger(JPASettingServiceImpl.class);

  private SettingsDAO                                                settingsDAO;

  private SettingContextDAO                                          settingContextDAO;

  private SettingScopeDAO                                            settingScopeDAO;

  private final EventManagerImpl<JPASettingServiceImpl, SettingData> eventManager;

  /**
   * JPASettingServiceImpl must depend on DataInitializer to make sure data
   * structure is created before initializing it
   */
  public JPASettingServiceImpl(SettingsDAO settingsDAO,
                               SettingContextDAO settingContextDAO,
                               SettingScopeDAO settingScopeDAO,
                               EventManagerImpl<JPASettingServiceImpl, SettingData> eventManager,
                               DataInitializer dataInitializer) {
    this.settingsDAO = settingsDAO;
    this.settingContextDAO = settingContextDAO;
    this.settingScopeDAO = settingScopeDAO;
    this.eventManager = eventManager;
  }

  /**
   * {@inheritDoc}
   */
  @Override
  @ExoTransactional
  public void set(Context context, Scope scope, String key, SettingValue<?> value) {
    validateContextArgument(context);
    validateScopeArgument(scope);
    validateArgumentNullability(key, "setting name is null");
    validateArgumentNullability(value, "setting value is null");

    try {
      if (context == null) {
        LOG.warn("Context is null, can't save setting key={}", key);
        return;
      }
      if (scope == null) {
        scope = Scope.GLOBAL.id(null);
      }
      LOG.debug("=== setting save, contextType={}, contextName={}, scopeType={} and scopeName={} and key={}",
                context.getName(),
                context.getId(),
                scope.getName(),
                scope.getId(),
                key);
      ContextEntity contextEntity = settingContextDAO.getContextByTypeAndName(context.getName(), context.getId());
      boolean contextAndScopeFound = true;
      if (contextEntity == null) {
        contextAndScopeFound = false;
        contextEntity = settingContextDAO.create(convertContextToContextEntity(context));
      }
      ScopeEntity scopeEntity = settingScopeDAO.getScopeByTypeAndName(scope.getName(), scope.getId());
      if (scopeEntity == null) {
        contextAndScopeFound = false;
        scopeEntity = convertScopeToScopeEntity(scope);
        scopeEntity = settingScopeDAO.create(scopeEntity);
      }

      SettingsEntity settingsEntity = null;
      if (contextAndScopeFound) {
        // If context or scope not found, the setting doesn't exist consequently
        // So no need to request database for the setting
        settingsEntity = settingsDAO.getSettingByContextAndScopeAndKey(context.getName(),
                                                                       context.getId(),
                                                                       scope.getName(),
                                                                       scope.getId(),
                                                                       key);
      }
      if (settingsEntity == null) {
        settingsDAO.create(new SettingsEntity().setScope(scopeEntity)
                                               .setContext(contextEntity)
                                               .setName(key)
                                               .setValue(value.getValue().toString()));
      } else {
        settingsEntity.setValue(value.getValue().toString());
        settingsDAO.update(settingsEntity);
      }

      // broadcast event
      SettingData data = new SettingData(EventType.SETTING_SET, new SettingKey(context, scope, key), value);
      eventManager.broadcastEvent(new Event<JPASettingServiceImpl, SettingData>(data.getEventType().toString(), this, data));
    } catch (Exception e) {
      LOG.error("An error occurred while saving setting: contextType=" + context.getName() + ", contextName=" + context.getId()
          + ", scopeType=" + scope.getName() + " and scopeName=" + scope.getId() + " and key=" + key, e);
    }
  }

  /**
   * {@inheritDoc}
   * <p>
   * The check is the unique constraint of the settings table (name, scope,
   * context), which every node of the cluster shares. Where the scope the key
   * belongs to has a row, the database stores the key once: the call that
   * stores it answers true, and a call for a key that is stored finds its
   * value and answers false. The context and the scope rows are resolved, or
   * created, in a transaction of their own that is committed before the key is
   * inserted, and the scope of a null name (the global scope) is read as the
   * one of the lowest identifier. No unique key protects a scope row of a null
   * name: until the global scope has a row in the database, the database does
   * not guarantee that the key is stored once.
   * <p>
   * It must be called with no transaction active, as the refusal is raised at
   * the flush or the commit of the transaction that {@code insertIfAbsent}
   * begins, and only a caller outside that transaction can read the stored
   * value after it.
   *
   * @throws IllegalStateException when a transaction is active on the current
   *           thread
   */
  @Override
  public boolean setIfAbsent(Context context, Scope scope, String key, SettingValue<?> value) {
    validateContextArgument(context);
    validateScopeArgument(scope);
    validateArgumentNullability(key, "setting name is null");
    validateArgumentNullability(value, "setting value is null");
    checkNoTransactionActive("A setting can't be stored only when absent inside an active transaction");

    resolveContextAndScope(context, scope);
    try {
      if (!insertIfAbsent(context, scope, key, value)) {
        return false;
      }
    } catch (RuntimeException e) {
      if (get(context, scope, key) != null) {
        // Another call stored the key first, and this insert was refused
        return false;
      }
      throw e;
    }
    SettingData data = new SettingData(EventType.SETTING_SET, new SettingKey(context, scope, key), value);
    eventManager.broadcastEvent(new Event<JPASettingServiceImpl, SettingData>(data.getEventType().toString(), this, data));
    return true;
  }

  /**
   * {@inheritDoc}
   * <p>
   * The lock is the one of the setting's row, waited for at most
   * {@link SettingsEntity#LOCK_TIMEOUT_MILLIS} on PostgreSQL. A key that is not
   * stored has no row to lock: of two calls that insert it at once, the
   * database refuses one, which starts again once and finds the other's row.
   * Any other failure reaches the caller at the first attempt.
   */
  @Override
  public SettingValue<?> update(Context context, Scope scope, String key, UnaryOperator<String> change) {
    validateContextArgument(context);
    validateScopeArgument(scope);
    validateArgumentNullability(key, "setting name is null");
    validateArgumentNullability(change, "setting change is null");
    checkNoTransactionActive("A setting can't be changed under its lock inside an active transaction");

    resolveContextAndScope(context, scope);
    AtomicBoolean inserting = new AtomicBoolean();
    String stored;
    try {
      stored = updateLocked(context, scope, key, change, inserting);
    } catch (RuntimeException e) {
      if (!inserting.get()) {
        throw e;
      }
      LOG.debug("The first value of setting {} was refused, it is changed again from the stored one", key, e);
      stored = updateLocked(context, scope, key, change, inserting);
    }
    SettingValue<String> value = SettingValue.create(stored);
    SettingData data = new SettingData(EventType.SETTING_SET, new SettingKey(context, scope, key), value);
    eventManager.broadcastEvent(new Event<JPASettingServiceImpl, SettingData>(data.getEventType().toString(), this, data));
    return value;
  }

  /**
   * {@inheritDoc}
   */
  @Override
  @ExoTransactional
  public void remove(Context context, Scope scope, String key) {
    validateContextArgument(context);
    validateScopeArgument(scope);
    validateArgumentNullability(key, "setting name is null");

    SettingsEntity setting = settingsDAO.getSettingByContextAndScopeAndKey(context.getName(),
                                                                           context.getId(),
                                                                           scope.getName(),
                                                                           scope.getId(),
                                                                           key);
    if (setting != null) {
      settingsDAO.delete(setting);
      SettingData data = new SettingData(EventType.SETTING_REMOVE_KEY, new SettingKey(context, scope, key));
      eventManager.broadcastEvent(new Event<JPASettingServiceImpl, SettingData>(data.getEventType().toString(), this, data));
    }
  }

  /**
   * {@inheritDoc}
   */
  @Override
  @ExoTransactional
  public void remove(Context context, Scope scope) {
    validateContextArgument(context);
    validateScopeArgument(scope);

    List<SettingsEntity> settings = settingsDAO.getSettingsByContextAndScope(context.getName(),
                                                                             context.getId(),
                                                                             scope.getName(),
                                                                             scope.getId());
    settingsDAO.deleteAll(settings);
    SettingData data = new SettingData(EventType.SETTING_REMOVE_SCOPE, new SettingScope(context, scope));
    eventManager.broadcastEvent(new Event<JPASettingServiceImpl, SettingData>(data.getEventType().toString(), this, data));
  }

  /**
   * {@inheritDoc}
   */
  @Override
  @ExoTransactional
  public void remove(Context context) {
    validateContextArgument(context);

    List<SettingsEntity> settings = settingsDAO.getSettingsByContextTypeAndName(context.getName(), context.getId());
    settingsDAO.deleteAll(settings);
    SettingData data = new SettingData(EventType.SETTING_REMOVE_CONTEXT, new SettingContext(context));
    eventManager.broadcastEvent(new Event<JPASettingServiceImpl, SettingData>(data.getEventType().toString(), this, data));
  }

  /**
   * {@inheritDoc}
   */
  @Override
  @ExoTransactional
  public SettingValue<?> get(Context context, Scope scope, String key) {
    validateContextArgument(context);
    validateScopeArgument(scope);
    validateArgumentNullability(key, "setting name is null");

    SettingsEntity setting = settingsDAO.getSettingByContextAndScopeAndKey(context.getName(),
                                                                           context.getId(),
                                                                           scope.getName(),
                                                                           scope.getId(),
                                                                           key);
    if (setting == null) {
      return null; // Property doesn't exist
    } else {
      return SettingValue.create((String) setting.getValue());
    }
  }

  /**
   * {@inheritDoc}
   */
  @ExoTransactional
  @Override
  public void save(Context context) {
    validateContextArgument(context);

    ContextEntity contextEntity = settingContextDAO.getContextByTypeAndName(context.getName(), context.getId());
    if (contextEntity == null) {
      contextEntity = new ContextEntity();
      contextEntity.setType(context.getName());
      contextEntity.setName(context.getId());
      settingContextDAO.create(contextEntity);
    }
  }

  /**
   * {@inheritDoc}
   */
  @ExoTransactional
  @Override
  public Map<Scope, Map<String, SettingValue<String>>> getSettingsByContext(Context context) {
    validateContextArgument(context);

    Collection<SettingsEntity> settings = settingsDAO.getSettingsByContextTypeAndName(context.getName(), context.getId());
    if (settings == null || settings.isEmpty()) {
      return Collections.emptyMap();
    } else {
      Map<Scope, Map<String, SettingValue<String>>> settingsByScopeByName =
                                                                          settings.stream()
                                                                                  .collect(Collectors.groupingBy(setting -> new Scope(setting.getScope()
                                                                                                                                             .getType(),
                                                                                                                                      setting.getScope()
                                                                                                                                             .getName()),
                                                                                                                 Collectors.toMap(setting -> setting.getName(),
                                                                                                                                  setting -> SettingValue.create((String) setting.getValue()))));
      return settingsByScopeByName;
    }
  }

  /**
   * {@inheritDoc}
   */
  @Override
  public long countContextsByType(String contextType) {
    validateArgumentNullability(contextType, "context type is null");
    return settingContextDAO.countContextsByType(contextType);
  }

  /**
   * {@inheritDoc}
   */
  @Override
  public List<String> getContextNamesByType(String contextType, int offset, int limit) {
    validateArgumentNullability(contextType, "context type is null");
    return settingContextDAO.getContextNamesByType(contextType, offset, limit);
  }

  /**
   * {@inheritDoc}
   */
  @ExoTransactional
  @Override
  public Set<String> getEmptyContextsByTypeAndScopeAndSettingName(String contextType,
                                                                  String scopeType,
                                                                  String scopeName,
                                                                  String settingName,
                                                                  int offset,
                                                                  int limit) {
    validateArgumentNullability(contextType, "context type is null");
    validateArgumentNullability(scopeType, "scope type is null");
    validateArgumentNullability(settingName, "setting name is null");

    List<ContextEntity> emptyContexts = settingContextDAO.getEmptyContextsByScopeAndContextType(contextType,
                                                                                                scopeType,
                                                                                                scopeName,
                                                                                                settingName,
                                                                                                offset,
                                                                                                limit);
    return emptyContexts.stream().map(context -> context.getName()).collect(Collectors.toSet());
  }

  /**
   * {@inheritDoc}
   */
  @ExoTransactional
  @Override
  public List<Context> getContextsByTypeAndScopeAndSettingName(String contextType,
                                                               String scopeType,
                                                               String scopeName,
                                                               String settingName,
                                                               int offset,
                                                               int limit) {
    validateArgumentNullability(contextType, "context type is null");
    validateArgumentNullability(scopeType, "scope type is null");
    validateArgumentNullability(settingName, "setting name is null");

    List<ContextEntity> contexts = settingContextDAO.getContextsByTypeAndSettingNameAndScope(contextType,
                                                                                             scopeType,
                                                                                             scopeName,
                                                                                             settingName,
                                                                                             offset,
                                                                                             limit);
    return contexts.stream().map(context -> new Context(context.getType(), context.getName())).collect(Collectors.toList());
  }

  @ExoTransactional
  public long countSettingsByNameAndValueAndScope(Scope scope, String key, String value) {
    validateScopeArgument(scope);
    validateArgumentNullability(key, "setting name is null");
    validateArgumentNullability(value, "setting value is null");
    return settingsDAO.countSettingsByNameAndValueAndScope(scope.getName(), scope.getId(), key, value);
  }

  /**
   * Makes sure the context and the scope rows exist, each in a transaction of
   * its own that is committed before the setting is inserted, so that the
   * setting is inserted under committed rows. A creation that the database
   * refuses because the context already has a row is repeated once, and finds
   * it.
   */
  private void resolveContextAndScope(Context context, Scope scope) {
    try {
      createContextAndScopeIfAbsent(context, scope);
    } catch (RuntimeException e) {
      createContextAndScopeIfAbsent(context, scope);
    }
  }

  @ExoTransactional
  private void createContextAndScopeIfAbsent(Context context, Scope scope) {
    if (settingContextDAO.getContextByTypeAndName(context.getName(), context.getId()) == null) {
      settingContextDAO.create(convertContextToContextEntity(context));
    }
    if (settingScopeDAO.getScopeByTypeAndName(scope.getName(), scope.getId()) == null) {
      settingScopeDAO.create(convertScopeToScopeEntity(scope));
    }
  }

  /**
   * Inserts the setting in a transaction of its own, which is committed when
   * the method returns. It is the same mechanism as every write of this
   * service, which a replacement of this annotation moves as a whole.
   *
   * @return true when the setting was inserted, false when it was found stored
   */
  @ExoTransactional
  private boolean insertIfAbsent(Context context, Scope scope, String key, SettingValue<?> value) {
    ContextEntity contextEntity = settingContextDAO.getContextByTypeAndName(context.getName(), context.getId());
    ScopeEntity scopeEntity = settingScopeDAO.getScopeByTypeAndName(scope.getName(), scope.getId());
    if (contextEntity == null || scopeEntity == null) {
      throw new IllegalStateException("The context or the scope of the setting was removed while it was stored");
    }
    if (settingsDAO.getSettingByContextAndScopeAndKey(context.getName(),
                                                      context.getId(),
                                                      scope.getName(),
                                                      scope.getId(),
                                                      key) != null) {
      return false;
    }
    settingsDAO.create(new SettingsEntity().setScope(scopeEntity)
                                           .setContext(contextEntity)
                                           .setName(key)
                                           .setValue(value.getValue().toString()));
    return true;
  }

  /**
   * Changes the setting in a transaction of its own, which is committed when
   * the method returns
   *
   * @param inserting set once the setting is to be inserted, none being stored
   */
  @ContainerTransactional(atomic = true)
  private String updateLocked(Context context, Scope scope, String key, UnaryOperator<String> change, AtomicBoolean inserting) {
    SettingsEntity setting = settingsDAO.getSettingForUpdate(context.getName(),
                                                             context.getId(),
                                                             scope.getName(),
                                                             scope.getId(),
                                                             key);
    String value = change.apply(setting == null ? null : setting.getValue());
    validateArgumentNullability((Object) value, "setting value is null");
    if (setting == null) {
      ContextEntity contextEntity = settingContextDAO.getContextByTypeAndName(context.getName(), context.getId());
      ScopeEntity scopeEntity = settingScopeDAO.getScopeByTypeAndName(scope.getName(), scope.getId());
      if (contextEntity == null || scopeEntity == null) {
        throw new IllegalStateException("The context or the scope of the setting was removed while it was changed");
      }
      inserting.set(true);
      settingsDAO.create(new SettingsEntity().setScope(scopeEntity).setContext(contextEntity).setName(key).setValue(value));
    } else {
      setting.setValue(value);
      settingsDAO.update(setting);
    }
    return value;
  }

  private void checkNoTransactionActive(String message) {
    EntityManagerService entityManagerService = ExoContainerContext.getService(EntityManagerService.class);
    EntityManager entityManager = entityManagerService == null ? null : entityManagerService.getEntityManager();
    if (entityManager != null && entityManager.getTransaction().isActive()) {
      throw new IllegalStateException(message);
    }
  }

  private void validateScopeArgument(Scope scope) {
    if (scope == null) {
      throw new IllegalArgumentException("scope is null");
    }
    validateArgumentNullability(scope.getName(), "scope name is null");
  }

  private void validateContextArgument(Context context) {
    if (context == null) {
      throw new IllegalArgumentException("context is null");
    }
    validateArgumentNullability(context.getId(), "context id is null");
    validateArgumentNullability(context.getName(), "context name is null");
  }

  private void validateArgumentNullability(String arg, String message) {
    if (StringUtils.isBlank(arg)) {
      throw new IllegalArgumentException(message);
    }
  }

  private void validateArgumentNullability(Object obj, String message) {
    if (obj == null) {
      throw new IllegalArgumentException(message);
    }
  }

  @Override
  public Map<String, SettingValue> getSettingsByContextAndScope(String contextType,
                                                                String contextName,
                                                                String scopeType,
                                                                String scopeName) {

    Map<String, SettingValue> settingsKeyValue = new HashMap<>();
    List<SettingsEntity> settingsList = settingsDAO.getSettingsByContextAndScope(contextType, contextName, scopeType, scopeName);
    settingsList.stream().forEach(setting -> settingsKeyValue.put(setting.getName(), SettingValue.create(setting.getValue())));

    return settingsKeyValue;
  }
}
