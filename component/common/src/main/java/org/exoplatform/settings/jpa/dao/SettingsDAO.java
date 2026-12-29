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
package org.exoplatform.settings.jpa.dao;

import org.apache.commons.lang3.StringUtils;
import org.exoplatform.commons.api.persistence.ExoTransactional;
import org.exoplatform.commons.persistence.impl.GenericDAOJPAImpl;
import org.exoplatform.services.log.ExoLogger;
import org.exoplatform.services.log.Log;
import org.exoplatform.settings.jpa.entity.SettingsEntity;

import jakarta.persistence.EntityManager;
import jakarta.persistence.LockModeType;
import jakarta.persistence.NoResultException;
import jakarta.persistence.NonUniqueResultException;
import jakarta.persistence.TypedQuery;
import java.util.List;
import java.util.Objects;

/**
 * Created by exo on 3/8/17.
 */
public class SettingsDAO extends GenericDAOJPAImpl<SettingsEntity, Long> implements org.exoplatform.settings.jpa.SettingsDAO {
  private static final Log LOG = ExoLogger.getLogger(SettingsDAO.class);

  @ExoTransactional
  @Override
  public List<SettingsEntity> getSettingsByContextTypeAndName(String contextType, String contextName) {
    TypedQuery<SettingsEntity> query;
    if (StringUtils.isBlank(contextName)) {
      query = getEntityManager().createNamedQuery("SettingsEntity.getSettingsByContextByTypeAndNullName", SettingsEntity.class)
                                .setParameter("contextType", contextType);
    } else {
      query = getEntityManager().createNamedQuery("SettingsEntity.getSettingsByContextByTypeAndName", SettingsEntity.class)
                                .setParameter("contextType", contextType)
                                .setParameter("contextName", contextName);
    }
    return query.getResultList();
  }

  @ExoTransactional
  @Override
  public List<SettingsEntity> getSettingsByContextAndScope(String contextType,
                                                           String contextName,
                                                           String scopeType,
                                                           String scopeName) {
    TypedQuery<SettingsEntity> query;
    boolean nullScopeName = StringUtils.isBlank(scopeName);
    if (nullScopeName) {
      query = getEntityManager().createNamedQuery("SettingsEntity.getSettingsByContextAndScopeWithNullName", SettingsEntity.class)
                                .setParameter("contextType", contextType)
                                .setParameter("contextName", contextName)
                                .setParameter("scopeType", scopeType);
    } else {
      query = getEntityManager().createNamedQuery("SettingsEntity.getSettingsByContextAndScope", SettingsEntity.class)
                                .setParameter("contextType", contextType)
                                .setParameter("contextName", contextName)
                                .setParameter("scopeType", scopeType)
                                .setParameter("scopeName", scopeName);
    }
    return query.getResultList();
  }

  @ExoTransactional
  @Override
  public SettingsEntity getSettingByContextAndScopeAndKey(String contextType,
                                                          String contextName,
                                                          String scopeType,
                                                          String scopeName,
                                                          String key) {

    TypedQuery<SettingsEntity> query;
    boolean nullScope = StringUtils.isBlank(scopeName);
    if (nullScope) {
      query = getEntityManager().createNamedQuery("SettingsEntity.getSettingByContextAndScopeWithNullNameAndKey", SettingsEntity.class)
                                .setParameter("settingName", key)
                                .setParameter("contextType", contextType)
                                .setParameter("contextName", contextName)
                                .setParameter("scopeType", scopeType);
    } else {
      query = getEntityManager().createNamedQuery("SettingsEntity.getSettingByContextAndScopeAndKey", SettingsEntity.class)
                                .setParameter("settingName", key)
                                .setParameter("contextType", contextType)
                                .setParameter("contextName", contextName)
                                .setParameter("scopeType", scopeType)
                                .setParameter("scopeName", scopeName);
    }
    try {
      return query.getSingleResult();
    } catch (NoResultException e) {
      return null;
    } catch (NonUniqueResultException e) {
      LOG.warn("Setting with name ={}, contextType = {}, contextName = {}, scopeType = {}, scopeName = {} is not unique",
               key,
               contextType,
               contextName,
               scopeType,
               scopeName);
      return query.getResultList().get(0);
    }
  }

  @ExoTransactional
  @Override
  public SettingsEntity reload(SettingsEntity setting) {
    EntityManager entityManager = getEntityManager();
    entityManager.detach(setting);
    // A query of the setting's table alone: one statement reads and locks the
    // row on every database, and answers nothing once the row is deleted
    return entityManager.createNamedQuery("SettingsEntity.getById", SettingsEntity.class)
                        .setParameter("id", setting.getId())
                        .setLockMode(LockModeType.PESSIMISTIC_WRITE)
                        .getResultStream()
                        .findFirst()
                        .orElse(null);
  }

  @ExoTransactional
  @Override
  public boolean replaceValue(SettingsEntity setting, String expectedValue, String value) {
    EntityManager entityManager = getEntityManager();
    boolean replaced = entityManager.createNamedQuery("SettingsEntity.replaceValue")
                                    .setParameter("id", setting.getId())
                                    .setParameter("expectedValue", expectedValue)
                                    .setParameter("value", value)
                                    .executeUpdate() == 1;
    // The update leaves the entity as it was: the next read loads the row
    entityManager.detach(setting);
    return replaced;
  }

  @ExoTransactional
  @Override
  public List<String> getStoredValues(String contextType,
                                      String contextName,
                                      String scopeType,
                                      String scopeName,
                                      String key) {
    TypedQuery<String> query;
    if (StringUtils.isBlank(scopeName)) {
      query = getEntityManager().createNamedQuery("SettingsEntity.getValueByContextAndScopeWithNullNameAndKey", String.class);
    } else {
      query = getEntityManager().createNamedQuery("SettingsEntity.getValueByContextAndScopeAndKey", String.class)
                                .setParameter("scopeName", scopeName);
    }
    List<String> values = query.setParameter("settingName", key)
                               .setParameter("contextType", contextType)
                               .setParameter("contextName", contextName)
                               .setParameter("scopeType", scopeType)
                               .getResultList();
    if (values.size() > 1) {
      LOG.warn("Setting with name ={}, contextType = {}, contextName = {}, scopeType = {}, scopeName = {} is not unique",
               key,
               contextType,
               contextName,
               scopeType,
               scopeName);
    }
    // A row with no value reads as an empty text, as the entity reads it
    return values.stream().map(value -> Objects.toString(value, "")).toList();
  }

  @ExoTransactional
  @Override
  public boolean updateStoredValue(String contextType,
                                   String contextName,
                                   String scopeType,
                                   String scopeName,
                                   String key,
                                   String value) {
    TypedQuery<Object[]> query;
    if (StringUtils.isBlank(scopeName)) {
      query = getEntityManager().createNamedQuery("SettingsEntity.getIdAndValueByContextAndScopeWithNullNameAndKey",
                                                  Object[].class);
    } else {
      query = getEntityManager().createNamedQuery("SettingsEntity.getIdAndValueByContextAndScopeAndKey", Object[].class)
                                .setParameter("scopeName", scopeName);
    }
    List<Object[]> rows = query.setParameter("settingName", key)
                               .setParameter("contextType", contextType)
                               .setParameter("contextName", contextName)
                               .setParameter("scopeType", scopeType)
                               .getResultList();
    if (rows.isEmpty()) {
      return false;
    } else if (rows.size() > 1) {
      LOG.warn("Setting with name ={}, contextType = {}, contextName = {}, scopeType = {}, scopeName = {} is not unique",
               key,
               contextType,
               contextName,
               scopeType,
               scopeName);
    }
    Long id = (Long) rows.get(0)[0];
    EntityManager entityManager = getEntityManager();
    if (!Objects.equals(rows.get(0)[1], value)) {
      entityManager.createNamedQuery("SettingsEntity.updateValue")
                   .setParameter("id", id)
                   .setParameter("value", value)
                   .executeUpdate();
    }
    // An entity that the request holds is not updated: the next read loads the
    // row. The query above wrote first what this entity had not written yet
    entityManager.detach(entityManager.getReference(SettingsEntity.class, id));
    return true;
  }

  @ExoTransactional
  @Override
  public long countSettingsByNameAndValueAndScope(String scopeType, String scopeName, String key, String value) {
    TypedQuery<Long> query;
    if (StringUtils.isBlank(scopeName)) {
      query = getEntityManager().createNamedQuery("SettingsEntity.countSettingsByNameAndValueAndScopeWithNullName", Long.class)
                                .setParameter("settingName", key)
                                .setParameter("settinValue", value)
                                .setParameter("scopeType", scopeType);
    } else {
      query = getEntityManager().createNamedQuery("SettingsEntity.countSettingsByNameAndValueAndScope", Long.class)
                                .setParameter("settingName", key)
                                .setParameter("settingValue", value)
                                .setParameter("scopeType", scopeType)
                                .setParameter("scopeName", scopeName);
    }
    return query.getSingleResult().longValue();
  }
}
