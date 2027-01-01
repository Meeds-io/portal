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
import org.gatein.portal.idm.impl.repository.ExoFallbackIdentityStoreRepository;
import org.picketlink.idm.impl.store.hibernate.PatchedHibernateIdentityStoreImpl;
import org.picketlink.idm.spi.configuration.metadata.IdentityConfigurationMetaData;
import org.picketlink.idm.spi.configuration.metadata.IdentityRepositoryConfigurationMetaData;
import org.picketlink.idm.spi.configuration.metadata.IdentityStoreConfigurationMetaData;
import org.picketlink.idm.spi.configuration.metadata.IdentityStoreMappingMetaData;
import org.picketlink.idm.spi.configuration.metadata.RealmConfigurationMetaData;

import org.exoplatform.commons.cache.future.FutureCache;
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

/**
 * The user handler that answers reads from the user caches. portal.User keeps a
 * user under its stored name. When every store a cached read by name reaches
 * folds names, portal.UserName keeps, under the name lower-cased, what the lookup
 * of a name that is not a stored login answered: the stored name it found, or
 * that no user has it. Those answers last until the account is written, removed or created,
 * or the entry expires. That no user has a name is kept only when an account
 * could be stored under it, and only when the thread's IDM transaction had not
 * started before the read.
 */
public class CacheableUserHandlerImpl extends UserDAOImpl {

  /**
   * The option that makes an identity store whose class folds the names of
   * USER objects match them whatever their case
   */
  private static final String                        CASE_INSENSITIVE_OPTION = "allowNotCaseSensitiveSearch";

  private static final String                        USER_TYPE               = "USER";

  /**
   * The longest name an account can be stored under: the length of the column
   * that keeps the names of the identities
   */
  private static final int                           MAX_STORED_NAME_LENGTH  = 255;

  private final ExoCache<String, User>               userCache;

  private final FutureExoCache<String, User, UserStatus> futureUserCache;

  /**
   * What the lookup of a name that is not a stored login answered, by the name
   * lower-cased. Null when no cache is given: nothing is kept about such names.
   */
  private final ExoCache<String, UserNameMatch>      userNameCache;

  /**
   * The loads by name in flight when the stores fold names, one at a time per
   * name lower-cased; the context is the name asked
   */
  private final FutureCache<String, UserLoad, String> userNameLoads;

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
   * Whether every identity store a cached read by name reaches matches names
   * whatever their case, as {@link #isCaseInsensitiveUserSearch} reads it from
   * the IDM configuration the service parsed. Only then is what the lookup of a
   * name that is not a stored login answered kept. A directory such a read
   * reaches does not match: an account can appear in it without the platform
   * being told.
   */
  private final boolean                                caseInsensitiveKeys;

  public CacheableUserHandlerImpl(OrganizationCacheHandler organizationCacheHandler,
                                  PicketLinkIDMOrganizationServiceImpl orgService,
                                  PicketLinkIDMService idmService) {
    this(organizationCacheHandler, orgService, idmService, null);
  }

  @SuppressWarnings("unchecked")
  public CacheableUserHandlerImpl(OrganizationCacheHandler organizationCacheHandler,
                                  PicketLinkIDMOrganizationServiceImpl orgService,
                                  PicketLinkIDMService idmService,
                                  ExoCache<String, UserNameMatch> userNameCache) {
    super(orgService, idmService);
    this.caseInsensitiveKeys = isCaseInsensitiveUserSearch(idmService.getConfigMD());
    this.userCache = organizationCacheHandler.getUserCache();
    futureUserCache = new FutureExoCache<>(new Loader<String, User, UserStatus>() {
      @Override
      public User retrieve(UserStatus context, String key) throws Exception {
        Boolean formerFlag = disableCacheInThread.get();
        disableCacheInThread.set(true);
        try {
          return findUserByName(key, context);
        } finally {
          disableCacheInThread.set(formerFlag);
        }
      }
    }, userCache);
    this.userNameCache = userNameCache;
    this.userNameLoads = new FutureCache<String, UserLoad, String>(new Loader<String, UserLoad, String>() {
      @Override
      public UserLoad retrieve(String userName, String foldedName) throws Exception {
        // Asked before the read of the store, which starts the transaction
        boolean inStartedTransaction = orgService.isStarted(null);
        return new UserLoad(userName, findUserInStore(userName), inStartedTransaction);
      }
    }) {
      @Override
      protected UserLoad get(String foldedName) {
        // The caches are read before a load is asked for
        return null;
      }

      @Override
      protected void put(String foldedName, UserLoad load) {
        putOnly(foldedName, load);
      }

      @Override
      protected void putOnly(String foldedName, UserLoad load) {
        remember(foldedName, load);
      }
    };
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
    if (Boolean.TRUE.equals(disableCacheInThread.get())) {
      user = super.findUserByName(userName, status);
    } else if (caseInsensitiveKeys && StringUtils.isNotBlank(userName)) {
      user = findCachedUser(userName);
    } else {
      user = futureUserCache.get(status, userName);
      if (user != null && !key(user.getUserName()).equals(userName)) {
        // The store matched a name that is not the stored login's key, which
        // is the only key a write of the user evicts: keep no entry under it.
        // The load put it on this node only, so no other node holds it
        userCache.removeLocal(userName);
      }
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
    userNameLoads.clearFutures();
    futureUserCache.clearFutures();
    userCache.clearCache();
    if (userNameCache != null) {
      userNameCache.clearCache();
    }
  }

  /**
   * Evicts one account so that the next read reaches the store: a writer that
   * bypassed this handler left the cached copy behind. Pass the stored login:
   * portal.User keeps the account under it. When
   * {@link #isCaseInsensitiveUserSearch} holds, what portal.UserName keeps for
   * the name lower-cased is evicted too, with the account it records: a name
   * given in another case evicts the account only when a read under another
   * case has recorded it.
   *
   * @param userName the login of the account
   */
  public void clearCache(String userName) {
    if (StringUtils.isBlank(userName)) {
      return;
    }
    if (caseInsensitiveKeys) {
      evictUser(userName);
    } else {
      userCache.remove(userName);
    }
  }

  public void disableCache() {
    disableCacheInThread.set(true);
  }

  public void enableCache() {
    disableCacheInThread.remove();
  }

  /**
   * Reads whether every identity store a cached read by name reaches declares
   * allowNotCaseSensitiveSearch as true, so that a name is found whatever its
   * case. Two accounts may still differ by case only: each is then found by its
   * exact name, and no other spelling finds either. Those stores are, in every
   * repository of the configuration, the default store and the stores USER is
   * mapped to. An {@link ExoFallbackIdentityStoreRepository}, of that very
   * class, reaches its default store only: it reads its other store for a
   * thread that switched it there, which the external store service does with
   * the organization cache off on that thread, and an account of that directory
   * reaches the default store through createUser, which evicts its name. A
   * store counts only when its class folds the names of USER
   * objects under the option (a {@link PatchedHibernateIdentityStoreImpl}), and
   * only when every realm maps its user type to USER, the type name that class
   * folds. A store that does not declare the option, whatever its class
   * defaults to, a class that cannot be loaded and a configuration that cannot
   * be read count as not matching: nothing is then kept about a name that is not
   * a stored login.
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
      if (mappings != null && !ExoFallbackIdentityStoreRepository.class.getName().equals(repository.getClassName())) {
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
    if (caseInsensitiveKeys) {
      String foldedName = key(userName);
      // The load in flight is forgotten first: one ending later could put the
      // account back under its stored name
      userNameLoads.removeFuture(foldedName);
      UserNameMatch match = userNameCache == null ? null : userNameCache.get(foldedName);
      userCache.remove(userName);
      if (userNameCache != null) {
        userNameCache.remove(foldedName);
      }
      // The stored name, when the name given is another spelling of it
      if (match != null && match.storedName() != null) {
        userCache.remove(match.storedName());
      }
    } else {
      futureUserCache.removeFuture(userName);
      userCache.remove(userName);
    }
  }

  /**
   * @param  userName the name of an account, in any spelling
   * @return          the name lower-cased in the default locale, as the stores
   *                  fold it, when {@link #isCaseInsensitiveUserSearch} holds:
   *                  the key of portal.UserName and of the loads by name in
   *                  flight, portal.User being keyed by the stored name; else
   *                  the name itself, as is a null or a blank one
   */
  private String key(String userName) {
    return caseInsensitiveKeys && StringUtils.isNotBlank(userName) ? userName.toLowerCase(Locale.getDefault()) : userName;
  }

  /**
   * Answers a read by name when the stores fold names: from portal.User under
   * the stored name, else from what portal.UserName keeps, else from the store.
   * The account is returned whatever its status.
   */
  private User findCachedUser(String userName) throws Exception {
    User user = userCache.get(userName);
    if (user != null) {
      return user;
    }
    UserNameMatch match = userNameCache == null ? null : userNameCache.get(key(userName));
    if (match != null) {
      if (match.storedName() != null) {
        user = userCache.get(match.storedName());
        return user == null ? loadUser(match.storedName()) : user;
      } else if (match.requestedName().equals(userName)) {
        // Only for that spelling: two accounts that differ by case only are
        // each found by their own name, and by no other spelling
        return null;
      }
    }
    return loadUser(userName);
  }

  private User loadUser(String userName) throws Exception {
    UserLoad load = userNameLoads.get(userName, key(userName));
    if (load == null || !load.answers(userName)) {
      // The load joined was made for another spelling, and its answer is not
      // the one of this name: read it, sharing and keeping nothing
      return findUserInStore(userName);
    }
    return load.user();
  }

  /**
   * Reads the account in the store whatever its status, with the cache off for
   * what that read looks up itself
   */
  private User findUserInStore(String userName) throws Exception {
    Boolean formerFlag = disableCacheInThread.get();
    disableCacheInThread.set(true);
    try {
      return super.findUserByName(userName, UserStatus.ANY);
    } finally {
      disableCacheInThread.set(formerFlag);
    }
  }

  /**
   * Keeps, on this node, what a load by name answered
   *
   * @param foldedName the name lower-cased
   * @param load       the name asked and the account found
   */
  private void remember(String foldedName, UserLoad load) {
    String requestedName = load.requestedName();
    User user = load.user();
    if (user == null) {
      // A transaction already started may read the store as it was before
      // another thread's commit, and no eviction comes after that
      if (!load.inStartedTransaction() && isPossibleLogin(requestedName)) {
        rememberMatch(foldedName, new UserNameMatch(requestedName, null));
      }
    } else if (user.getUserName().equals(requestedName)) {
      userCache.putLocal(requestedName, user);
    } else if (key(user.getUserName()).equals(foldedName)) {
      userCache.putLocal(user.getUserName(), user);
      rememberMatch(foldedName, new UserNameMatch(requestedName, user.getUserName()));
    }
    // Else the store matched a name that does not lower-case to the one asked:
    // no eviction of the account would reach an entry under it
  }

  /**
   * @param  userName a name no account was found under
   * @return          false for a name longer than the store keeps one, or with
   *                  a blank at one of its ends, which no account is given:
   *                  nothing is worth keeping about it
   */
  private static boolean isPossibleLogin(String userName) {
    return userName.length() <= MAX_STORED_NAME_LENGTH && userName.strip().length() == userName.length();
  }

  private void rememberMatch(String foldedName, UserNameMatch match) {
    if (userNameCache != null) {
      userNameCache.putLocal(foldedName, match);
    }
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
