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
package org.exoplatform.services.organization.idm.cache;

import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

import org.apache.commons.lang3.StringUtils;
import org.picketlink.idm.impl.store.hibernate.PatchedHibernateIdentityStoreImpl;
import org.picketlink.idm.spi.configuration.metadata.IdentityConfigurationMetaData;
import org.picketlink.idm.spi.configuration.metadata.IdentityRepositoryConfigurationMetaData;
import org.picketlink.idm.spi.configuration.metadata.IdentityStoreConfigurationMetaData;
import org.picketlink.idm.spi.configuration.metadata.IdentityStoreMappingMetaData;
import org.picketlink.idm.spi.configuration.metadata.RealmConfigurationMetaData;

import org.exoplatform.commons.cache.future.FutureExoCache;
import org.exoplatform.commons.cache.future.Loader;
import org.exoplatform.services.cache.ExoCache;
import org.exoplatform.services.organization.ExtendedCloneable;
import org.exoplatform.services.organization.Membership;
import org.exoplatform.services.organization.User;
import org.exoplatform.services.organization.UserProfile;
import org.exoplatform.services.organization.UserStatus;
import org.exoplatform.services.organization.cache.MembershipCacheKey;
import org.exoplatform.services.organization.cache.OrganizationCacheHandler;
import org.exoplatform.services.organization.idm.PicketLinkIDMOrganizationServiceImpl;
import org.exoplatform.services.organization.idm.PicketLinkIDMService;
import org.exoplatform.services.organization.idm.UserDAOImpl;

public class CacheableUserHandlerImpl extends UserDAOImpl {

  /**
   * The option that makes an identity store whose class folds the names of
   * USER objects match them whatever their case
   */
  private static final String                        CASE_INSENSITIVE_OPTION = "allowNotCaseSensitiveSearch";

  private static final String                        USER_TYPE               = "USER";

  private final ExoCache<String, User>               userCache;

  private final FutureExoCache<String, User, UserStatus> futureUserCache;

  private final ExoCache<String, UserProfile>        userProfileCache;

  private final ExoCache<MembershipCacheKey, Object> membershipCache;

  /**
   * Used to avoid this problem 
   * 1/ Delete from cache
   * 2/ super.delete
   * 2.1 trigger preDelete listeners: the listener.findEntity => cache is populated again
   * 2.2 delete from Store
   * 2.3 trigger postDelete listeners => Error: when
   *    listener a listener calls findUserById, the entity is returned from cache
   */
  private final ThreadLocal<Boolean>                 disableCacheInThread = new ThreadLocal<>();

  /**
   * Whether every identity store that can hold USER objects declares
   * allowNotCaseSensitiveSearch as true, with a store class that folds names
   * under it and a realm whose user type is USER, as read from the IDM
   * configuration the service parsed. When it does, an account has one cache
   * entry under its lower-cased name, whatever spelling a caller or a writer
   * holds.
   */
  private final boolean                                caseInsensitiveKeys;

  @SuppressWarnings("unchecked")
  public CacheableUserHandlerImpl(OrganizationCacheHandler organizationCacheHandler,
                                  PicketLinkIDMOrganizationServiceImpl orgService,
                                  PicketLinkIDMService idmService) {
    super(orgService, idmService);
    this.caseInsensitiveKeys = isCaseInsensitiveUserSearch(idmService.getConfigMD());
    this.userCache = organizationCacheHandler.getUserCache();
    futureUserCache = new FutureExoCache<>(new Loader<String, User, UserStatus>() {
      @Override
      public User retrieve(UserStatus context, String key) throws Exception {
        disableCacheInThread.set(true);
        try {
          return findUserByName(key, context);
        } finally {
          disableCacheInThread.set(false);
        }
      }
    }, userCache);
    this.userProfileCache = organizationCacheHandler.getUserProfileCache();
    this.membershipCache = organizationCacheHandler.getMembershipCache();
  }

  /**
   * {@inheritDoc}
   */
  public User removeUser(String userName, boolean broadcast) throws Exception {
    User user = null;
    disableCacheInThread.set(true);
    try {
      user = super.removeUser(userName, broadcast);
    } finally {
      disableCacheInThread.set(false);
    }
    return user;
  }

  @Override
  public boolean authenticate(String username, String password) throws Exception {
    boolean authenticate = super.authenticate(username, password);
    if (authenticate) {
      User user = findUserByName(username, UserStatus.ANY);
      String storedName = user == null ? username : user.getUserName();
      membershipCache.remove(new MembershipCacheKey(storedName, null, null));
    }
    return authenticate;
  }

  /**
   * {@inheritDoc}
   */
  public void saveUser(User user, boolean broadcast) throws Exception {
    disableCacheInThread.set(true);
    try {
      super.saveUser(user, broadcast);
    } finally {
      disableCacheInThread.set(false);
    }
  }

  /**
   * {@inheritDoc}
   */
  public void createUser(User user, boolean broadcast) throws Exception {
    disableCacheInThread.set(true);
    try {
      super.createUser(user, broadcast);
    } finally {
      disableCacheInThread.set(false);
    }
  }

  /**
   * {@inheritDoc}
   */
  @Override
  public User setEnabled(String userName, boolean enabled, boolean automaticDeactivation, boolean broadcast) throws Exception {
    disableCacheInThread.set(true);
    try {
      return super.setEnabled(userName, enabled, automaticDeactivation, broadcast);
    } finally {
      disableCacheInThread.set(false);
    }
  }

  /**
   * {@inheritDoc}
   */
  public User findUserByName(String userName, UserStatus status) throws Exception {
    User user = null;
    if (disableCacheInThread.get() == null || !disableCacheInThread.get()) {
      String key = key(userName);
      user = futureUserCache.get(status, key);
      if (user != null && !key(user.getUserName()).equals(key)) {
        // The store matched a name that is not the stored login's key, which
        // is the only key a write of the user evicts: keep no entry under it.
        // The load put it on this node only, so no other node holds it
        userCache.removeLocal(key);
      }
    } else {
      user = super.findUserByName(userName, status);
    }
    return user == null ? null : (status.matches(user.isEnabled()) ? (User) ((ExtendedCloneable) user).clone() : null);
  }

  @Override
  protected void onUserRemoved(String userName) {
    // The profile handler holds the loads of profiles in flight
    orgService.runNowAndAfterTransaction(() -> {
      evictUser(userName);
      userProfileCache.remove(userName);
    });
    orgService.runNowAndAfterTransaction(() -> evictMemberships(userName));
  }

  @Override
  protected void onUserWritten(String userName) {
    orgService.runNowAndAfterTransaction(() -> {
      evictUser(userName);
      // A configuration with ExoLegacyFallbackIdentityStoreRepository reads
      // profile attributes from a directory, which changes without a write of
      // the profile: a sign-in, which saves the user, has them read again
      userProfileCache.remove(userName);
    });
  }

  public void clearCache() {
    userCache.clearCache();
  }

  /**
   * Evicts one account so that the next read reaches the store: a writer that
   * bypassed this handler left the cached copy behind. When every store that
   * can hold USER objects declares allowNotCaseSensitiveSearch as true, with a
   * store class that folds names and a realm whose user type is USER, the
   * account is evicted whatever the spelling of the name given; otherwise, as
   * with the shipped LDAP and MSAD configurations, pass the stored login.
   *
   * @param userName the login of the account
   */
  public void clearCache(String userName) {
    if (StringUtils.isNotBlank(userName)) {
      userCache.remove(key(userName));
    }
  }

  public void disableCache() {
    disableCacheInThread.set(true);
  }

  public void enableCache() {
    disableCacheInThread.remove();
  }

  /**
   * Reads whether every identity store that can hold USER objects declares
   * allowNotCaseSensitiveSearch as true, so that two accounts cannot differ by
   * case alone. Those stores are the default store and the stores USER is
   * mapped to, in every repository of the configuration. A store counts only
   * when its class folds the names of USER objects under the option (a
   * {@link PatchedHibernateIdentityStoreImpl}), and only when every realm maps
   * its user type to USER, the type name that class folds. A store that does
   * not declare the option, whatever its class defaults to, a class that
   * cannot be loaded and a configuration that cannot be read count as not
   * matching: the user cache then keys by the exact name.
   *
   * @param  configMD the IDM configuration the service parsed
   * @return          true when every such store qualifies
   */
  static boolean isCaseInsensitiveUserSearch(IdentityConfigurationMetaData configMD) {
    if (configMD == null
        || configMD.getRepositories() == null
        || configMD.getIdentityStores() == null
        || !isUserTypeOfEveryRealm(configMD.getRealms())) {
      return false;
    }
    Set<String> userStoreIds = new HashSet<>();
    for (IdentityRepositoryConfigurationMetaData repository : configMD.getRepositories()) {
      if (StringUtils.isNotBlank(repository.getDefaultIdentityStoreId())) {
        userStoreIds.add(repository.getDefaultIdentityStoreId());
      }
      List<IdentityStoreMappingMetaData> mappings = repository.getIdentityStoreToIdentityObjectTypeMappings();
      if (mappings != null) {
        for (IdentityStoreMappingMetaData mapping : mappings) {
          List<String> types = mapping.getIdentityObjectTypeMappings();
          if (types != null && types.stream().anyMatch(USER_TYPE::equalsIgnoreCase)) {
            userStoreIds.add(mapping.getIdentityStoreId());
          }
        }
      }
    }
    return !userStoreIds.isEmpty()
           && userStoreIds.stream().allMatch(storeId -> isCaseInsensitive(configMD.getIdentityStores(), storeId));
  }

  private static boolean isUserTypeOfEveryRealm(List<RealmConfigurationMetaData> realms) {
    return realms != null
           && !realms.isEmpty()
           && realms.stream().allMatch(realm -> USER_TYPE.equalsIgnoreCase(realm.getIdentityMapping()));
  }

  private void evictUser(String userName) {
    String key = key(userName);
    futureUserCache.removeFuture(key);
    userCache.remove(key);
  }

  /**
   * @param  userName the name of an account, in any spelling
   * @return          the key of its entry in the user cache: the name
   *                  lower-cased in the default locale, as the stores fold it,
   *                  when every store that can hold USER objects declares
   *                  allowNotCaseSensitiveSearch as true (with a store class
   *                  that folds names and a realm whose user type is USER),
   *                  else the name itself, as is a null or a blank one
   */
  private String key(String userName) {
    return caseInsensitiveKeys && StringUtils.isNotBlank(userName) ? userName.toLowerCase(Locale.getDefault()) : userName;
  }

  private static boolean isCaseInsensitive(List<IdentityStoreConfigurationMetaData> stores, String storeId) {
    return stores.stream()
                 .filter(store -> StringUtils.equals(store.getId(), storeId))
                 .anyMatch(store -> "true".equalsIgnoreCase(store.getOptionSingleValue(CASE_INSENSITIVE_OPTION))
                                    && foldsUserNames(store.getClassName()));
  }

  private static boolean foldsUserNames(String storeClassName) {
    if (StringUtils.isBlank(storeClassName)) {
      return false;
    }
    try {
      return PatchedHibernateIdentityStoreImpl.class.isAssignableFrom(Class.forName(storeClassName,
                                                                                    false,
                                                                                    CacheableUserHandlerImpl.class.getClassLoader()));
    } catch (ClassNotFoundException | LinkageError e) {
      return false;
    }
  }

  private void evictMemberships(String userName) {
    membershipCache.remove(new MembershipCacheKey(userName, null, null));
    List<?> objects;
    try {
      objects = membershipCache.getCachedObjects();
    } catch (Exception e) {
      throw new IllegalStateException("Cannot read the cached memberships of " + userName, e);
    }
    for (Object obj : objects) {
      if (obj instanceof Membership membership && membership.getUserName().equals(userName)) {
        membershipCache.remove(new MembershipCacheKey(membership));
      }
    }
  }

}
