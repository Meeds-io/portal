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
package org.exoplatform.portal.mop.storage;

import static org.exoplatform.portal.mop.storage.utils.MOPUtils.generateStorageName;
import static org.exoplatform.portal.mop.storage.utils.MOPUtils.parseJsonArray;
import static org.exoplatform.portal.mop.storage.utils.MOPUtils.parseJsonObject;

import java.io.ByteArrayInputStream;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Date;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.apache.commons.collections.CollectionUtils;
import org.apache.commons.lang3.StringUtils;
import org.jibx.runtime.BindingDirectory;
import org.jibx.runtime.IBindingFactory;
import org.jibx.runtime.impl.UnmarshallingContext;
import org.json.simple.JSONArray;
import org.json.simple.JSONObject;

import org.exoplatform.commons.api.settings.SettingService;
import org.exoplatform.commons.api.settings.SettingValue;
import org.exoplatform.commons.api.settings.data.Context;
import org.exoplatform.commons.api.settings.data.Scope;
import org.exoplatform.commons.file.model.FileItem;
import org.exoplatform.commons.file.services.FileService;
import org.exoplatform.commons.utils.IOUtil;
import org.exoplatform.container.configuration.ConfigurationManager;
import org.exoplatform.portal.config.NoSuchDataException;
import org.exoplatform.portal.config.model.Container;
import org.exoplatform.portal.config.model.PortalConfig;
import org.exoplatform.portal.jdbc.entity.ComponentEntity;
import org.exoplatform.portal.jdbc.entity.PermissionEntity;
import org.exoplatform.portal.jdbc.entity.SiteEntity;
import org.exoplatform.portal.mop.SiteFilter;
import org.exoplatform.portal.mop.SiteKey;
import org.exoplatform.portal.mop.SiteType;
import org.exoplatform.portal.mop.dao.SiteDAO;
import org.exoplatform.portal.mop.importer.Status;
import org.exoplatform.portal.pom.data.ComponentData;
import org.exoplatform.portal.pom.data.ContainerData;
import org.exoplatform.portal.pom.data.PortalData;
import org.exoplatform.portal.pom.data.PortalKey;
import org.exoplatform.services.log.ExoLogger;
import org.exoplatform.services.log.Log;
import org.exoplatform.services.security.IdentityConstants;
import org.exoplatform.upload.UploadResource;
import org.exoplatform.upload.UploadService;

import io.meeds.common.ContainerTransactional;

public class SiteStorageImpl implements SiteStorage {

  /**
   * Site properties written one at a time by {@link #saveProperty}, each
   * under the site row's lock, and left as stored by a whole-site save
   */
  public static final Set<String> SINGLE_WRITE_PROPERTIES = Set.of("consent", "languages", "mobileOrder");

  private static final String  DEFAULT_SHAREDLAYOUT_PATH = "war:/conf/portal/portal/sharedlayout.xml";   // NOSONAR

  private static final String  IMPORTED_STATUS           = Status.class.getName();

  private static final Log     LOG                       = ExoLogger.getExoLogger(SiteStorageImpl.class);

  private static final String  FILE_API_NAME_SPACE       = "sites";

  private SettingService       settingService;

  private ConfigurationManager configurationManager;

  private NavigationStorage    navigationStorage;

  private PageStorage          pageStorage;

  private LayoutStorage        layoutStorage;

  private SiteDAO              siteDAO;

  private final UploadService  uploadService;

  private final FileService    fileService;

  public SiteStorageImpl(SettingService settingService, // NOSONAR
                         ConfigurationManager configurationManager,
                         NavigationStorage navigationStorage,
                         PageStorage pageStorage,
                         LayoutStorage layoutStorage,
                         SiteDAO siteDAO,
                         UploadService uploadService,
                         FileService fileService) {
    this.navigationStorage = navigationStorage;
    this.pageStorage = pageStorage;
    this.layoutStorage = layoutStorage;
    this.settingService = settingService;
    this.configurationManager = configurationManager;
    this.siteDAO = siteDAO;
    this.uploadService = uploadService;
    this.fileService = fileService;
  }

  @Override
  public void create(PortalConfig config) {
    if (StringUtils.isNotBlank(config.getBannerUploadId())) {
      Long bannerFileId = saveSiteBanner(config.getBannerUploadId(), config.getBannerFileId());
      config.setBannerFileId(bannerFileId == null ? 0 : bannerFileId);
    }
    create(config.build());
  }

  @Override
  @ContainerTransactional(atomic = true)
  public void create(PortalData config) {
    SiteEntity entity = new SiteEntity();
    buildSiteEntity(entity, config, false);
    entity = siteDAO.create(entity);
    savePermissions(entity.getId(), config);
  }

  @Override
  public void save(PortalConfig config) {
    if (StringUtils.isNotBlank(config.getBannerUploadId())) {
      Long bannerFileId = saveSiteBanner(config.getBannerUploadId(), config.getBannerFileId());
      config.setBannerFileId(bannerFileId == null ? 0 : bannerFileId);
    }
    save(config.build());
  }

  /**
   * Replaces the site layout and its attributes in one transaction, so that a
   * concurrent reader never reads a site whose layout containers are deleted
   * while its new ones aren't committed yet. The layout replaced is the one of
   * the site row as stored, not as the current persistence context may hold it
   * since an earlier read of the same request.
   */
  @Override
  @ContainerTransactional(atomic = true)
  public void save(PortalData config) {
    SiteKey siteKey = new SiteKey(config.getKey().getType(), config.getKey().getId());
    SiteEntity entity = siteDAO.findByKey(siteKey);
    if (entity != null) {
      entity = siteDAO.refresh(entity);
    }
    if (entity == null) {
      throw new IllegalStateException("Cannot update portal " + config.getName() + " that does not exist");
    }
    if (config.isLayoutUnresolved()) {
      LOG.warn("The layout of site {} wasn't resolved when the site was read, the stored layout is kept", siteKey);
    }
    String storedProperties = siteDAO.findPropertiesForUpdate(entity.getId());
    buildSiteEntity(entity, config, config.isLayoutUnresolved());
    entity.setProperties(keepSingleWriteProperties(entity.getProperties(), storedProperties));
    entity = siteDAO.update(entity);
    savePermissions(entity.getId(), config);
  }

  @Override
  @ContainerTransactional(atomic = true)
  public void saveProperty(SiteKey siteKey, String name, String value, Runnable work) {
    SiteEntity entity = siteDAO.findByKey(siteKey);
    if (entity != null) {
      entity = siteDAO.findForUpdate(entity.getId());
    }
    if (entity == null) {
      throw new IllegalStateException("Cannot update the property " + name + " of site " + siteKey + " that does not exist");
    }
    JSONObject properties = parseProperties(entity.getProperties());
    if (value == null) {
      properties.remove(name);
    } else {
      properties.put(name, value);
    }
    entity.setProperties(properties.toJSONString());
    siteDAO.update(entity);
    if (work != null) {
      work.run();
    }
  }

  @Override
  public void remove(PortalConfig config) {
    remove(config.build());
  }

  @Override
  public void remove(PortalData config) {
    SiteKey siteKey = new SiteKey(config.getKey().getType(), config.getKey().getId());
    remove(siteKey);
  }

  /**
   * Removes the site layout, pages, navigation and row in one transaction, so
   * that a concurrent reader never reads a site whose layout containers are
   * already deleted. The layout removed is the one of the site row as stored,
   * not as the current persistence context may hold it since an earlier read
   * of the same request.
   */
  @Override
  @ContainerTransactional(atomic = true)
  public void remove(SiteKey siteKey) {
    PortalData config = getPortalConfig(siteKey);
    if (config != null && config.isRemovable()) {
      SiteEntity entity = siteDAO.findByKey(siteKey);
      if (entity != null) {
        entity = siteDAO.refresh(entity);
      }
      if (entity == null) {
        throw new NoSuchDataException("Could not remove non existing portal " + siteKey);
      }
      String siteBody = entity.getSiteBody();
      JSONArray children = parseJsonArray(siteBody);
      layoutStorage.deleteChildren(children);
      layoutStorage.deletePermissions(SiteEntity.class.getName(), entity.getId());
      navigationStorage.destroyNavigation(siteKey);
      pageStorage.destroyPages(siteKey);
      siteDAO.delete(entity);
    } else if (config == null) {
      throw new NoSuchDataException("Could not remove non existing portal " + siteKey);
    } else {
      throw new IllegalStateException(String.format("Site %s isn't removable", siteKey));
    }
  }

  @Override
  public PortalConfig getPortalConfig(String ownerType, String portalName) {
    SiteKey siteKey = new SiteKey(ownerType, portalName);
    PortalData data = getPortalConfig(siteKey);
    return data != null ? new PortalConfig(data) : null;
  }

  @Override
  public PortalData getPortalConfig(PortalKey key) {
    SiteKey siteKey = new SiteKey(key.getType(), key.getId());
    return getPortalConfig(siteKey);
  }

  @Override
  public PortalData getPortalConfig(SiteKey siteKey) {
    return buildResolvedPortalData(siteDAO.findByKey(siteKey));
  }

  @Override
  public PortalData getPortalConfig(long siteId) {
    return buildResolvedPortalData(siteDAO.find(siteId));
  }

  @Override
  public List<String> getSiteNames(SiteType siteType, int offset, int limit) {
    return switch (siteType) {
    case PORTAL -> siteDAO.findPortalSites(offset, limit);
    case GROUP -> siteDAO.findGroupSites(offset, limit);
    case SPACE -> siteDAO.findSpaceSites(offset, limit);
    case USER -> siteDAO.findUserSites(offset, limit);
    default -> throw new IllegalArgumentException("Unexpected value: " + siteType);
    };
  }

  @Override
  public Status getImportStatus() {
    @SuppressWarnings("unchecked")
    SettingValue<String> setting = (SettingValue<String>) settingService.get(Context.GLOBAL,
                                                                             Scope.GLOBAL.id(null),
                                                                             IMPORTED_STATUS);
    if (setting != null) {
      String value = setting.getValue();
      try {
        return Status.getStatus(Integer.parseInt(value));
      } catch (Exception ex) {
        LOG.error("Can't parse setting value of import status", ex);
      }
    }
    return null;
  }

  @Override
  public void saveImportStatus(Status status) {
    settingService.set(Context.GLOBAL,
                       Scope.GLOBAL.id(null),
                       IMPORTED_STATUS,
                       SettingValue.create(String.valueOf(status.status())));
  }

  @Override
  public Container getSharedLayout(String siteName) {
    String path = null;
    if (StringUtils.isBlank(siteName)) {
      path = DEFAULT_SHAREDLAYOUT_PATH;
    } else {
      path = "war:/conf/portal/portal/sharedlayout-" + siteName + ".xml";
    }
    try {
      InputStream inputStream = configurationManager.getInputStream(path);
      String out = IOUtil.getStreamContentAsString(inputStream);
      ByteArrayInputStream is = new ByteArrayInputStream(out.getBytes(StandardCharsets.UTF_8));
      IBindingFactory bfact = BindingDirectory.getFactory(Container.class);
      UnmarshallingContext uctx = (UnmarshallingContext) bfact.createUnmarshallingContext();
      uctx.setDocument(is, null, "UTF-8", false);
      Container container = (Container) uctx.unmarshalElement();
      generateStorageName(container);
      return container;
    } catch (IOException e) {
      if (StringUtils.isNotBlank(siteName)) {
        return getSharedLayout(null);
      } else {
        throw new IllegalStateException("Unable to read file with path: " + path, e);
      }
    } catch (Exception e) {
      throw new IllegalStateException("Unable to parse shared layout foud in path: " + path, e);
    }
  }

  @Override
  public List<SiteKey> getSitesKeys(SiteFilter siteFilter) {
    return siteDAO.findSitesKeys(siteFilter);
  }


  /**
   * A whole-site save comes from a site read earlier, which may predate the
   * last write of a property that only {@link #saveProperty} writes: those
   * properties are taken from the stored row, never from the site saved.
   */
  @SuppressWarnings("unchecked")
  private String keepSingleWriteProperties(String savedProperties, String storedProperties) {
    JSONObject saved = parseProperties(savedProperties);
    JSONObject stored = parseProperties(storedProperties);
    for (String name : SINGLE_WRITE_PROPERTIES) {
      Object value = stored.get(name);
      if (value == null) {
        saved.remove(name);
      } else {
        saved.put(name, value);
      }
    }
    return saved.toJSONString();
  }

  private JSONObject parseProperties(String properties) {
    JSONObject jsonObject = StringUtils.isBlank(properties) ? null : parseJsonObject(properties);
    return jsonObject == null ? new JSONObject() : jsonObject;
  }

  private void buildSiteEntity(SiteEntity entity, PortalData config, boolean keepStoredLayout) {
    entity.setDescription(config.getDescription());
    entity.setLabel(config.getLabel());
    entity.setLocale(config.getLocale());
    entity.setName(config.getName());
    entity.setSiteType(SiteType.valueOf(config.getKey().getType().toUpperCase()));
    entity.setDefaultSiteBody(config.isDefaultLayout());
    entity.setSkin(config.getSkin());
    String propertiesString = "{}";
    Map<String, String> properties = config.getProperties();
    if (properties != null) {
      propertiesString = new JSONObject(properties).toJSONString();
    }
    entity.setProperties(propertiesString);

    if (!keepStoredLayout) {
      List<ComponentData> children = new ArrayList<>();
      children.add(config.getPortalLayout());

      JSONArray siteBody = parseJsonArray(entity.getSiteBody());
      List<ComponentEntity> newSiteBody = layoutStorage.saveChildren(siteBody, children);
      entity.setChildren(newSiteBody);
      entity.setSiteBody(((JSONArray) entity.toJSON().get("children")).toJSONString());
    }
    entity.setDisplayed(config.isDisplayed());
    entity.setDisplayOrder(config.getDisplayOrder());
    entity.setBannerFileId(config.getBannerFileId());
  }

  /**
   * A site row read while a concurrent save replaces its layout can reference
   * root containers that this save already deleted: the row is then read again
   * to get the committed layout.
   */
  private PortalData buildResolvedPortalData(SiteEntity entity) {
    PortalData portalData = buildPortalData(entity);
    if (portalData != null && portalData.isLayoutUnresolved()) {
      portalData = buildPortalData(siteDAO.refresh(entity));
      if (portalData != null && portalData.isLayoutUnresolved()) {
        LOG.warn("The root container of the layout of site {}:{} doesn't exist, the site is read with an empty layout",
                 portalData.getType(),
                 portalData.getName());
      }
    }
    return portalData;
  }

  @SuppressWarnings("unchecked")
  private PortalData buildPortalData(SiteEntity entity) {
    if (entity == null) {
      return null;
    }
    JSONArray siteBody = parseJsonArray(entity.getSiteBody());
    List<ComponentData> children = layoutStorage.buildChildren(siteBody,
                                                               "site " + entity.getSiteType().getName() + ":" + entity.getName());
    ContainerData rootContainer = null;
    if (!children.isEmpty()) {
      rootContainer = (ContainerData) children.get(0);
    }

    List<String> access = layoutStorage.getPermissions(SiteEntity.class.getName(),
                                                       entity.getId(),
                                                       PermissionEntity.TYPE.ACCESS);
    List<String> editPermissionsList = layoutStorage.getPermissions(SiteEntity.class.getName(),
                                                                    entity.getId(),
                                                                    PermissionEntity.TYPE.EDIT);
    String editPermission = CollectionUtils.isEmpty(editPermissionsList) ? null : editPermissionsList.get(0);

    Map<String, String> properties = new HashMap<>();
    if (StringUtils.isNotBlank(entity.getProperties())) {
      JSONObject jProp = parseJsonObject(entity.getProperties());
      jProp.forEach((key, value) -> {
        if (key != null && value != null) {
          properties.put(key.toString(), value.toString());
        }
      });
    }

    PortalData portalData = new PortalData("site_" + entity.getId(),
                                           entity.getName(),
                                           entity.getSiteType().getName(),
                                           entity.getLocale(),
                                           entity.getLabel(),
                                           entity.getDescription(),
                                           access,
                                           editPermission,
                                           Collections.unmodifiableMap(properties),
                                           entity.getSkin(),
                                           rootContainer,
                                           entity.isDefaultSiteBody(),
                                           entity.isDisplayed(),
                                           entity.getDisplayOrder(),
                                           entity.getBannerFileId());
    portalData.setLayoutUnresolved(rootContainer == null && siteBody != null && !siteBody.isEmpty());
    return portalData;
  }

  private void savePermissions(Long id, PortalData config) {
    if (id == null) {
      throw new IllegalArgumentException("id is null");
    }
    layoutStorage.savePermissions(SiteEntity.class.getName(),
                                  id,
                                  PermissionEntity.TYPE.ACCESS,
                                  config.getAccessPermissions());
    layoutStorage.savePermissions(SiteEntity.class.getName(),
                                  id,
                                  PermissionEntity.TYPE.EDIT,
                                  Arrays.asList(config.getEditPermission()));
  }

  private Long saveSiteBanner(String uploadId, Long oldFileId) {
    if (uploadId == null || uploadId.isBlank()) {
      throw new IllegalArgumentException("uploadId is mandatory");
    }
    if (oldFileId != null && oldFileId != 0) {
      fileService.deleteFile(oldFileId);
    }
    UploadResource uploadResource = uploadService.getUploadResource(uploadId);
    if (uploadResource == null) {
      throw new IllegalStateException("Can't find uploaded resource with id : " + uploadId);
    }
    try { // NOSONAR
      InputStream inputStream = new FileInputStream(uploadResource.getStoreLocation());
      FileItem fileItem = new FileItem(null,
              uploadResource.getFileName(),
              uploadResource.getMimeType(),
              FILE_API_NAME_SPACE,
              (long) uploadResource.getUploadedSize(),
              new Date(),
              IdentityConstants.SYSTEM,
              false,
              inputStream);
      fileItem = fileService.writeFile(fileItem);
      return fileItem != null && fileItem.getFileInfo() != null ? fileItem.getFileInfo().getId() : null;
    } catch (Exception e) {
      throw new IllegalStateException("Error while saving site image file", e);
    } finally {
      uploadService.removeUploadResource(uploadResource.getUploadId());
    }
  }
}
