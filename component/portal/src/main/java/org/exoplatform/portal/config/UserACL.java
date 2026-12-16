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
package org.exoplatform.portal.config;

import java.io.Serializable;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.stream.Stream;

import org.apache.commons.collections4.CollectionUtils;
import org.apache.commons.lang3.StringUtils;

import org.exoplatform.container.ExoContainerContext;
import org.exoplatform.container.xml.InitParams;
import org.exoplatform.container.xml.ValueParam;
import org.exoplatform.container.xml.ValuesParam;
import org.exoplatform.portal.config.model.Page;
import org.exoplatform.portal.config.model.PortalConfig;
import org.exoplatform.portal.mop.page.PageContext;
import org.exoplatform.portal.mop.page.PageKey;
import org.exoplatform.services.cache.CacheService;
import org.exoplatform.services.cache.future.FutureExoCache;
import org.exoplatform.services.log.ExoLogger;
import org.exoplatform.services.log.Log;
import org.exoplatform.services.organization.Group;
import org.exoplatform.services.organization.OrganizationService;
import org.exoplatform.services.organization.UserStatus;
import org.exoplatform.services.security.Authenticator;
import org.exoplatform.services.security.Identity;
import org.exoplatform.services.security.IdentityConstants;
import org.exoplatform.services.security.IdentityRegistry;

import io.meeds.portal.plugin.AclPlugin;
import io.meeds.portal.plugin.PagePermissionPlugin;

import lombok.Data;
import lombok.Getter;
import lombok.Setter;
import lombok.SneakyThrows;

public class UserACL {

  public static final String                 EVERYONE               = "Everyone";

  private static final String                CACHE_NAME             = "portal.IdentityRegistry";

  private static final String                DRAFT_OWNER_SEPARATOR  = "_draft_";

  private static final Log                   LOG                    = ExoLogger.getLogger(UserACL.class);

  @Getter
  private String                             superUser;

  @Getter
  private String                             guestsGroup;

  @Getter
  private List<String>                       portalCreatorGroups;

  @Getter
  private String                             makableMT;

  @Getter
  private List<String>                       mandatoryGroups;

  @Getter
  private List<String>                       mandatoryMSTypes;

  @Getter
  @Setter
  private String                             adminGroups;

  @Getter
  @Setter
  private String                             adminMSType;

  private Map<String, AclPlugin>             aclPlugins             = new HashMap<>();

  private Map<String, GroupVisibilityPlugin> groupVisibilityPlugins = new HashMap<>();

  private List<PagePermissionPlugin>         pagePermissionPlugins  = new CopyOnWriteArrayList<>();

  private Authenticator                      authenticator;

  private OrganizationService                organizationService;

  private CacheService                       cacheService;

  private IdentityRegistry                   identityRegistry;

  private FutureExoCache<String, Identity, Object> futureIdentitiesCache;

  public UserACL(InitParams params) { // NOSONAR
    ValuesParam mandatoryGroupsParam = params.getValuesParam("mandatory.groups");
    if (mandatoryGroupsParam != null) {
      mandatoryGroups = mandatoryGroupsParam.getValues();
    } else {
      mandatoryGroups = new ArrayList<>();
    }

    ValuesParam mandatoryMSTypesParam = params.getValuesParam("mandatory.mstypes");
    if (mandatoryMSTypesParam != null)
      mandatoryMSTypes = mandatoryMSTypesParam.getValues();
    else
      mandatoryMSTypes = new ArrayList<>();

    // tam.nguyen get admin group value
    ValueParam adminGroupsParam = params.getValueParam("portal.administrator.groups");
    if (adminGroupsParam != null) {
      setAdminGroups(adminGroupsParam.getValue());
    }

    // tam.nguyen get administrator member type
    ValueParam adminMSTypeParam = params.getValueParam("portal.administrator.mstype");
    if (adminMSTypeParam != null) {
      setAdminMSType(adminMSTypeParam.getValue());
    }

    UserACLMetaData md = new UserACLMetaData(params);
    if (md.getSuperUser() != null) {
      superUser = md.getSuperUser();
    }
    if (superUser == null || superUser.trim().length() == 0) {
      superUser = "root";
    }

    if (md.getGuestsGroups() != null) {
      guestsGroup = md.getGuestsGroups();
    }
    if (guestsGroup == null || guestsGroup.trim().length() < 1) {
      guestsGroup = "/platform/guests";
    }

    if (md.getNavigationCreatorMembershipType() != null) {
      makableMT = md.getNavigationCreatorMembershipType();
    }
    if (makableMT == null || makableMT.trim().length() == 0) {
      makableMT = "owner";
    }

    String allGroups = "";
    if (md.getPortalCreateGroups() != null) {
      allGroups = md.getPortalCreateGroups();
    }
    portalCreatorGroups = defragmentPermission(allGroups);
    futureIdentitiesCache = new FutureExoCache<>((c, k) -> {
      Identity identity = getAuthenticator().createIdentity(k);
      if (identity != null) {
        getIdentityRegistry().register(identity);
      }
      return identity;
    }, getCacheService().getCacheInstance(CACHE_NAME));
  }

  public void addGroupVisibilityPlugin(GroupVisibilityPlugin plugin) {
    this.groupVisibilityPlugins.put(plugin.getName(), plugin);
  }

  public boolean hasPermission(Identity identity, Group group, String pluginId) {
    GroupVisibilityPlugin plugin = groupVisibilityPlugins.get(pluginId);
    return plugin == null || plugin.hasPermission(identity, group);
  }

  /**
   * Retrieves the User ACL {@link Identity} from Registry, else build it from
   * {@link OrganizationService} using
   * {@link Authenticator#createIdentity(String)}
   * 
   * @param username
   * @return
   */
  @SneakyThrows
  public Identity getUserIdentity(String username) {
    if (StringUtils.isBlank(username) || IdentityConstants.ANONIM.equals(username)) {
      return null;
    } else {
      return futureIdentitiesCache.get(null, username);
    }
  }

  /**
   * Checks whether a designated {@link Identity} is the super user of platform
   * or not
   * 
   * @return true if super user, else false
   */
  public boolean isSuperUser(Identity identity) {
    return isSameUser(identity, getSuperUser());
  }

  /**
   * Checks whether a designated {@link Identity} is a super administrator or a
   * member of <strong>manager:/platform/administrators</strong>
   * 
   * @param identity {@link Identity} to check
   * @return true if is an administrator, else false
   */
  public boolean isAdministrator(Identity identity) {
    return isSuperUser(identity) || isMemberOf(identity, getAdminMSType(), getAdminGroups());
  }

  /**
   * Check whether the designated {@link Identity} has permissions to create a
   * new Site of type PORTAL
   * 
   * @param identity {@link Identity}
   * @return true if has site creation permission else false
   */
  public boolean hasCreatePortalPermission(Identity identity) {
    if (isAdministrator(identity)) {
      return true;
    }
    return CollectionUtils.isNotEmpty(getPortalCreatorGroups())
           && getPortalCreatorGroups().stream().anyMatch(expression -> isMemberOf(identity, expression));
  }

  /**
   * Checks whether a designated {@link Identity} has edit permission on
   * designated {@link PortalConfig} or not
   * 
   * @param portalConfig
   * @param identity
   * @return true if have edit permission else false
   */
  public boolean hasEditPermission(PortalConfig portalConfig, Identity identity) {
    return portalConfig != null && hasEditPermission(identity,
                                                     portalConfig.getType(),
                                                     portalConfig.getName(),
                                                     portalConfig.getEditPermission());
  }

  /**
   * Checks whether a designated {@link Identity} has edit permission on
   * designated {@link Page} or not
   * 
   * @param page
   * @param identity
   * @return true if have edit permission else false
   */
  public boolean hasEditPermission(Page page, Identity identity) {
    if (page == null) {
      return false;
    }
    PagePermissionPlugin plugin = getPagePermissionPlugin(page.getOwnerType(), page.getOwnerId());
    if (plugin != null) {
      return isAdministrator(identity) || plugin.hasEditPermission(page.getPageKey(), identity);
    }
    return hasEditPermission(identity,
                             page.getOwnerType(),
                             page.getOwnerId(),
                             page.getEditPermission());
  }

  /**
   * Checks whether a designated {@link Identity} has edit permission on
   * designated {@link PageContext} or not
   * 
   * @param pageContext
   * @param identity
   * @return true if have edit permission else false
   */
  public boolean hasEditPermission(PageContext pageContext, Identity identity) {
    if (pageContext == null) {
      return false;
    }
    PagePermissionPlugin plugin = getPagePermissionPlugin(pageContext.getKey().getSite().getTypeName(),
                                                          pageContext.getKey().getSite().getName());
    if (plugin != null) {
      return isAdministrator(identity) || plugin.hasEditPermission(pageContext.getKey(), identity);
    }
    return hasEditPermission(identity,
                             pageContext.getKey().getSite().getTypeName(),
                             pageContext.getKey().getSite().getName(),
                             pageContext.getState().getEditPermission());
  }

  /**
   * Checks whether a designated {@link Identity} may write a designated
   * {@link Page}: its layout, its windows' preferences, its permissions or its
   * link. It needs the page's edit permission and, on a site a
   * {@link PagePermissionPlugin} claims, the plugin's write answer, which
   * applies to administrators too.
   *
   * @param page
   * @param identity
   * @return true if the page may be written, else false
   */
  public boolean hasWritePermission(Page page, Identity identity) {
    if (!hasEditPermission(page, identity)) {
      return false;
    }
    PagePermissionPlugin plugin = getPagePermissionPlugin(page.getOwnerType(), page.getOwnerId());
    return plugin == null || plugin.hasWritePermission(page.getPageKey(), identity);
  }

  /**
   * Checks whether a designated {@link Identity} has access permission on
   * designated Site or not
   * 
   * @param portalConfig
   * @param identity
   * @return true if have access permission else false
   */
  public boolean hasAccessPermission(PortalConfig portalConfig, Identity identity) {
    return (portalConfig != null && hasAccessPermission(identity,
                                                        portalConfig.getType(),
                                                        portalConfig.getName(),
                                                        portalConfig.getAccessPermissions()))
           || hasEditPermission(portalConfig, identity);
  }

  /**
   * Checks whether a designated {@link Identity} has access permission on
   * designated Page or not
   * 
   * @param page
   * @param identity
   * @return true if have access permission else false
   */
  public boolean hasAccessPermission(Page page, Identity identity) {
    if (page == null) {
      return false;
    }
    PagePermissionPlugin plugin = getPagePermissionPlugin(page.getOwnerType(), page.getOwnerId());
    if (plugin != null) {
      return isAdministrator(identity) || plugin.hasAccessPermission(page.getPageKey(), identity);
    }
    return hasAccessPermission(identity,
                               page.getOwnerType(),
                               page.getOwnerId(),
                               page.getAccessPermissions())
           || hasEditPermission(page, identity);
  }

  /**
   * Checks whether a designated {@link Identity} has access permission on
   * designated Page or not
   * 
   * @param pageContext
   * @param identity
   * @return true if have access permission else false
   */
  public boolean hasAccessPermission(PageContext pageContext, Identity identity) {
    if (pageContext == null) {
      return false;
    }
    PagePermissionPlugin plugin = getPagePermissionPlugin(pageContext.getKey().getSite().getTypeName(),
                                                          pageContext.getKey().getSite().getName());
    if (plugin != null) {
      return isAdministrator(identity) || plugin.hasAccessPermission(pageContext.getKey(), identity);
    }
    return hasAccessPermission(identity,
                               pageContext.getKey().getSite().getTypeName(),
                               pageContext.getKey().getSite().getName(),
                               pageContext.getState().getAccessPermissions())
           || hasEditPermission(pageContext, identity);
  }

  /**
   * Checks whether the designated {@link Identity} belongs to a designated
   * group or not
   * 
   * @param identity {@link Identity}
   * @param group groupId
   * @return true if has an associated memberdshipType with this group else
   *         false
   */
  public boolean isUserInGroup(Identity identity, String group) {
    if (identity == null
        || group == null
        || CollectionUtils.isEmpty(identity.getGroups())) {
      return false;
    } else {
      return identity.getGroups().stream().anyMatch(g -> g.equals(group));
    }
  }

  public boolean hasPermission(Identity identity, String[] expressions) {
    return isAdministrator(identity) || Arrays.stream(expressions).anyMatch(expression -> isMemberOf(identity, expression));
  }

  public boolean hasPermission(Identity identity, String expression) {
    return isAdministrator(identity) || isMemberOf(identity, expression);
  }

  public boolean hasPermission(Identity identity, String membershipType, String groupId) {
    return isAdministrator(identity) || isMemberOf(identity, membershipType, groupId);
  }

  /**
   * Checks whether user is member of a groupId or membershipType:groupId
   * 
   * @param identity {@link Identity} to check
   * @param expression permission expression of type groupId or
   *          membershipType:groupId
   * @return true if is member, else false
   */
  public boolean isMemberOf(Identity identity, String expression) {
    if (expression == null) {
      return false;
    }
    String[] temp = expression.split(":");
    String membershipType = temp.length == 2 ? temp[0].trim() : "*";
    String groupId = temp.length == 2 ? temp[1].trim() : expression;
    return isMemberOf(identity, membershipType, groupId);
  }

  public boolean isMemberOf(Identity identity, String membershipType, String groupId) {
    return EVERYONE.equals(groupId)
           || (isGuestsGroup(groupId) && isAnonymousUser(identity))
           || (identity != null && identity.isMemberOf(groupId, membershipType));
  }

  public boolean hasEditPermission(Identity identity, String ownerType, String ownerId, String expression) {
    if (isAdministrator(identity)) {
      return true;
    } else if (PortalConfig.GROUP_TEMPLATE.equalsIgnoreCase(ownerType)
               || PortalConfig.PORTAL_TEMPLATE.equalsIgnoreCase(ownerType)) {
      return isAdministrator(identity);
    } else if (PortalConfig.DRAFT.equals(ownerType)) {
      return isDraftOwner(identity, ownerId);
    } else if (PortalConfig.USER_TYPE.equals(ownerType)) {
      return isSameUser(identity, ownerId);
    }
    return isMemberOf(identity, expression);
  }

  public boolean hasAccessPermission(Identity identity,
                                     String ownerType,
                                     String ownerId,
                                     String[] expressions) {
    return hasAccessPermission(identity,
                               ownerType,
                               ownerId,
                               expressions == null ? Stream.empty() : Arrays.stream(expressions));
  }

  public boolean hasAccessPermission(Identity identity,
                                     String ownerType,
                                     String ownerId,
                                     List<String> expressions) {
    return hasAccessPermission(identity,
                               ownerType,
                               ownerId,
                               expressions == null ? Stream.empty() : expressions.stream());
  }

  public boolean hasAccessPermission(Identity identity, String ownerType, String ownerId, Stream<String> expressionsStream) {
    if (isAdministrator(identity)) {
      return true;
    } else if (PortalConfig.GROUP_TEMPLATE.equalsIgnoreCase(ownerType)
               || PortalConfig.PORTAL_TEMPLATE.equalsIgnoreCase(ownerType)) {
      return isAdministrator(identity);
    } else if (PortalConfig.DRAFT.equals(ownerType)) {
      return isDraftOwner(identity, ownerId);
    } else if (PortalConfig.USER_TYPE.equals(ownerType)) {
      return isSameUser(identity, ownerId);
    }
    return expressionsStream.anyMatch(expression -> isMemberOf(identity, expression));
  }

  public boolean isGuestsGroup(String groupId) {
    return getGuestsGroup().equals(groupId);
  }

  public boolean isAnonymousUser(Identity identity) {
    return identity == null || isAnonymousUser(identity.getUserId());
  }

  public boolean isAnonymousUser(String username) {
    return StringUtils.isBlank(username) || IdentityConstants.ANONIM.equals(username)
           || IdentityConstants.SYSTEM.equals(username);
  }

  public boolean hasAccessPermission(String objectType,
                                     String objectId,
                                     String username) {
    Identity identity = StringUtils.isBlank(username) ? null : getUserIdentity(username);
    return hasAccessPermission(objectType, objectId, identity);
  }

  public boolean hasAccessPermission(String objectType, String objectId, Identity identity) {
    return hasPermission(objectType,
                         objectId,
                         AclPlugin.VIEW_PERMISSION_TYPE,
                         identity);
  }

  public boolean hasEditPermission(String objectType,
                                   String objectId,
                                   String username) {
    Identity identity = StringUtils.isBlank(username) ? null : getUserIdentity(username);
    return hasEditPermission(objectType, objectId, identity);
  }

  public boolean hasEditPermission(String objectType, String objectId, Identity identity) {
    return hasPermission(objectType,
                         objectId,
                         AclPlugin.EDIT_PERMISSION_TYPE,
                         identity);
  }

  public boolean hasDeletePermission(String objectType,
                                     String objectId,
                                     String username) {
    Identity identity = StringUtils.isBlank(username) ? null : getUserIdentity(username);
    return hasDeletePermission(objectType, objectId, identity);
  }

  public boolean hasDeletePermission(String objectType, String objectId, Identity identity) {
    return hasPermission(objectType,
                         objectId,
                         AclPlugin.DELETE_PERMISSION_TYPE,
                         identity);
  }

  public boolean hasPermission(String objectType,
                               String objectId,
                               String permissionType,
                               String username) {
    Identity identity = StringUtils.isBlank(username) ? null : getUserIdentity(username);
    return hasPermission(objectType, objectId, permissionType, identity);
  }

  public boolean hasPermission(String objectType, String objectId, String permissionType, Identity identity) {
    AclPlugin aclPlugin = getAclPlugin(objectType);
    return aclPlugin.hasPermission(objectId,
                                   permissionType,
                                   identity);
  }

  public void addAclPlugin(AclPlugin aclPlugin) {
    this.aclPlugins.put(aclPlugin.getObjectType(), aclPlugin);
  }

  /**
   * Registers a plugin answering the page checks of the sites it claims
   *
   * @param plugin {@link PagePermissionPlugin}
   */
  public void addPagePermissionPlugin(PagePermissionPlugin plugin) {
    pagePermissionPlugins.add(plugin);
  }

  /**
   * @param  siteType a site's type
   * @param  siteName a site's name
   * @return          whether a {@link PagePermissionPlugin} answers the page
   *                  checks of the site, so that its pages' expressions do not
   *                  say who may view or edit them
   */
  public boolean isClaimedSite(String siteType, String siteName) {
    return getPagePermissionPlugin(siteType, siteName) != null;
  }

  /**
   * Checks whether a designated {@link Identity} may write a content recorded
   * under a page of a site a {@link PagePermissionPlugin} claims: the plugin's
   * content answer, which applies to administrators too. A site no plugin
   * claims has no such answer: its contents follow their page's permissions,
   * which the caller reads once {@link #isClaimedSite(String, String)} told it
   * so.
   *
   * @param  pageKey     the page the content is recorded under
   * @param  contentType the type the application keys its contents by
   * @param  contentName the content's name
   * @param  identity    the identity to check
   * @return             the claiming plugin's content answer, false when no
   *                     plugin claims the page's site
   */
  public boolean hasContentEditPermission(PageKey pageKey, String contentType, String contentName, Identity identity) {
    if (pageKey == null) {
      return false;
    }
    PagePermissionPlugin plugin = getPagePermissionPlugin(pageKey.getSite().getTypeName(), pageKey.getSite().getName());
    return plugin != null && plugin.hasContentEditPermission(pageKey, contentType, contentName, identity);
  }

  public boolean hasAclPlugin(String objectType) {
    return this.aclPlugins.containsKey(objectType);
  }

  public AclPlugin getAclPlugin(String objectType) {
    AclPlugin aclPlugin = this.aclPlugins.get(objectType);
    if (aclPlugin == null) {
      throw new IllegalArgumentException(String.format("ACL Plugin of type '%s' doesn't exist", objectType));
    }
    return aclPlugin;
  }

  public Authenticator getAuthenticator() {
    if (authenticator == null) {
      authenticator = ExoContainerContext.getService(Authenticator.class);
    }
    return authenticator;
  }

  public OrganizationService getOrganizationService() {
    if (organizationService == null) {
      organizationService = ExoContainerContext.getService(OrganizationService.class);
    }
    return organizationService;
  }

  public CacheService getCacheService() {
    if (cacheService == null) {
      cacheService = ExoContainerContext.getService(CacheService.class);
    }
    return cacheService;
  }

  public IdentityRegistry getIdentityRegistry() {
    if (identityRegistry == null) {
      identityRegistry = ExoContainerContext.getService(IdentityRegistry.class);
    }
    return identityRegistry;
  }

  private List<String> defragmentPermission(String permission) {
    List<String> result = new ArrayList<>();
    if (permission != null) {
      if (permission.contains(",")) {
        String[] groups = permission.split(",");
        for (String group : groups) {
          result.add(group.trim());
        }
      } else {
        result.add(permission);
      }
    }
    return result;
  }

  private PagePermissionPlugin getPagePermissionPlugin(String siteType, String siteName) {
    if (pagePermissionPlugins.isEmpty()) {
      return null;
    }
    return pagePermissionPlugins.stream()
                                .filter(plugin -> plugin.isClaimed(siteType, siteName))
                                .findFirst()
                                .orElse(null);
  }

  private boolean isSameUser(Identity identity, String ownerId) {
    return identity != null && identity.getUserId().equals(ownerId);
  }

  /**
   * A draft site is named {@code <type>_<name>_draft_<owner>}. A site name may
   * hold {@code _draft_} or end with {@code _draft}, and a username may hold
   * {@code _draft_} or start with {@code draft_}, so every suffix following a
   * {@code _draft_} of the name is a candidate owner. The identity owns the
   * draft when it is a candidate and no other candidate is an existing user:
   * two users who could both have produced the name are both refused.
   */
  private boolean isDraftOwner(Identity identity, String ownerId) {
    if (identity == null || !StringUtils.endsWith(ownerId, DRAFT_OWNER_SEPARATOR + identity.getUserId())) {
      return false;
    }
    String username = identity.getUserId();
    return getDraftOwnerCandidates(ownerId).stream()
                                           .filter(candidate -> !candidate.equals(username))
                                           .noneMatch(this::isExistingUser);
  }

  private List<String> getDraftOwnerCandidates(String ownerId) {
    List<String> candidates = new ArrayList<>();
    int index = ownerId.indexOf(DRAFT_OWNER_SEPARATOR);
    while (index >= 0) {
      candidates.add(ownerId.substring(index + DRAFT_OWNER_SEPARATOR.length()));
      index = ownerId.indexOf(DRAFT_OWNER_SEPARATOR, index + 1);
    }
    return candidates;
  }

  private boolean isExistingUser(String username) {
    if (StringUtils.isBlank(username)) {
      return false;
    }
    try {
      return getOrganizationService().getUserHandler().findUserByName(username, UserStatus.ANY) != null;
    } catch (Exception e) {
      // A candidate that cannot be checked is taken as existing: the draft is refused
      LOG.warn("Error while checking whether user {} exists to resolve a draft site owner", username, e);
      return true;
    }
  }

  @Data
  public static class Permission implements Serializable {

    private static final long serialVersionUID = -2642107810551203332L;

    private String            name;

    private String            groupId          = "";

    private String            membership       = "";

    private String            expression;

    private boolean           selected         = false;

    public void setPermissionExpression(String exp) {
      if (exp == null || exp.length() == 0) {
        return;
      }
      String[] temp = exp.split(":");
      if (temp.length < 2) {
        return;
      }
      expression = exp;
      membership = temp[0].trim();
      groupId = temp[1].trim();
    }

    public String getValue() {
      if (membership.length() == 0 || groupId.length() == 0) {
        return null;
      }
      return membership + ":" + groupId;
    }
  }
}
