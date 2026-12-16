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
package org.exoplatform.services.organization;

import static org.mockito.AdditionalAnswers.delegatesTo;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mock;

import java.io.File;
import java.lang.reflect.Field;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

import org.picketlink.idm.impl.configuration.jaxb2.JAXB2IdentityConfiguration;
import org.picketlink.idm.impl.configuration.metadata.IdentityStoreConfigurationMetaDataImpl;
import org.picketlink.idm.impl.configuration.metadata.RealmConfigurationMetaDataImpl;
import org.picketlink.idm.spi.configuration.metadata.IdentityConfigurationMetaData;
import org.picketlink.idm.spi.configuration.metadata.IdentityStoreConfigurationMetaData;

import org.exoplatform.component.test.AbstractKernelTest;
import org.exoplatform.component.test.ConfigurationUnit;
import org.exoplatform.component.test.ConfiguredBy;
import org.exoplatform.component.test.ContainerScope;
import org.exoplatform.services.cache.ExoCache;
import org.exoplatform.services.organization.cache.OrganizationCacheHandler;
import org.exoplatform.services.organization.idm.PicketLinkIDMOrganizationServiceImpl;
import org.exoplatform.services.organization.idm.PicketLinkIDMService;
import org.exoplatform.services.organization.idm.UserImpl;
import org.exoplatform.services.organization.idm.cache.CacheableUserHandlerImpl;

/**
 * How the user cache decides, from the IDM configuration the service parsed,
 * whether it keys an account by its lower-cased login or by the exact one.
 */
@ConfiguredBy({
  @ConfigurationUnit(scope = ContainerScope.ROOT, path = "conf/configuration.xml"),
  @ConfigurationUnit(scope = ContainerScope.PORTAL, path = "org/exoplatform/services/organization/TestOrganization-configuration.xml"),
})
public class TestUserCacheKeyConfiguration extends AbstractKernelTest {// NOSONAR

  private static final String   OPTION          = "allowNotCaseSensitiveSearch";

  private static final String   PROPERTY        = "exo.idm.search.notCaseSensitive";

  private static final String   TEST_CONFIG     = "conf/picketlink/exo.portal.component.identity-picketlink-idm-config.xml";

  private static final String   SHIPPED_CONFIGS = "web/portal/src/main/webapp/WEB-INF/conf/organization/picketlink-idm/";

  private static final String   SHIPPED_DB      = "picketlink-idm-config.xml";

  private static final String[] SHIPPED_LDAP    = { "picketlink-idm-ldap-config.xml", "picketlink-idm-msad-config.xml" };

  private static final String   MODULE_CONFIG   = "src/main/resources/picketlink-idm-config.xml";

  private OrganizationService   organizationService;                                                                // NOSONAR

  @Override
  protected void setUp() throws Exception {
    organizationService = getContainer().getComponentInstanceOfType(OrganizationService.class);
    begin();
  }

  @Override
  protected void tearDown() throws Exception {
    System.clearProperty(PROPERTY);
    end();
  }

  public void testTheServiceKeysByTheLowerCasedLoginWhenItsStoreDeclaresTheOption() {
    assertTrue(keysByTheLowerCasedLogin((CacheableUserHandlerImpl) organizationService.getUserHandler()));
  }

  public void testTheShippedDatabaseConfigurationKeysByTheLowerCasedLogin() throws Exception {
    assertTrue(keysByTheLowerCasedLogin(handlerOver(shipped(SHIPPED_DB))));
  }

  public void testTheShippedDatabaseConfigurationKeysByTheExactLoginWhenItsPropertyTurnsTheOptionOff() throws Exception {
    System.setProperty(PROPERTY, "false");

    assertFalse(keysByTheLowerCasedLogin(handlerOver(shipped(SHIPPED_DB))));
  }

  public void testTheShippedLdapConfigurationsKeyByTheExactLoginWhateverTheirOption() throws Exception {
    for (String config : SHIPPED_LDAP) {
      IdentityConfigurationMetaData configuration = shipped(config);
      assertEquals(config + ": the LDAP store declares the option",
                   "true",
                   store(configuration, "PortalLDAPStore").getOptionSingleValue(OPTION));

      assertFalse(config, keysByTheLowerCasedLogin(handlerOver(configuration)));
    }
  }

  public void testAStoreClassThatDoesNotFoldNamesKeysByTheExactLoginWhateverItsOption() throws Exception {
    IdentityConfigurationMetaData configuration = moduleConfiguration();
    IdentityStoreConfigurationMetaData store = store(configuration, "HibernateStore");
    assertEquals("The module's own configuration declares the option", "true", store.getOptionSingleValue(OPTION));
    assertEquals("Its store reads the option but matches the exact name",
                 "org.picketlink.idm.impl.store.hibernate.HibernateIdentityStoreImpl",
                 store.getClassName());

    assertFalse(keysByTheLowerCasedLogin(handlerOver(configuration)));
  }

  public void testAStoreClassThatCannotBeLoadedKeysByTheExactLogin() throws Exception {
    IdentityConfigurationMetaData configuration = JAXB2IdentityConfiguration.createConfigurationMetaData(TEST_CONFIG);
    assertTrue(keysByTheLowerCasedLogin(handlerOver(configuration)));

    IdentityStoreConfigurationMetaDataImpl store = (IdentityStoreConfigurationMetaDataImpl) store(configuration, "HibernateStore");
    store.setClassName("org.example.NoSuchStore");
    assertFalse(keysByTheLowerCasedLogin(handlerOver(configuration)));

    store.setClassName(null);
    assertFalse(keysByTheLowerCasedLogin(handlerOver(configuration)));
  }

  public void testARealmWhoseUserTypeIsNotUserKeysByTheExactLogin() throws Exception {
    IdentityConfigurationMetaData configuration = JAXB2IdentityConfiguration.createConfigurationMetaData(TEST_CONFIG);
    RealmConfigurationMetaDataImpl realm = (RealmConfigurationMetaDataImpl) configuration.getRealms().get(0);
    realm.setIdentityMapping("user");
    assertTrue("The store compares the type name whatever its case", keysByTheLowerCasedLogin(handlerOver(configuration)));

    realm.setIdentityMapping("PERSON");
    assertFalse(keysByTheLowerCasedLogin(handlerOver(configuration)));

    realm.setIdentityMapping("USER");
    configuration.getRealms().clear();
    assertFalse("No realm tells the type of the users", keysByTheLowerCasedLogin(handlerOver(configuration)));
  }

  public void testTheKeyFoldsTheNameInTheDefaultLocaleAsTheStoresDo() throws Exception {
    Locale previous = Locale.getDefault();
    String name = "TITLE.USER";
    ExoCache<String, User> userCache = cacheHandler().getUserCache();
    String key = name.toLowerCase(Locale.forLanguageTag("tr"));
    try {
      CacheableUserHandlerImpl userHandler = handlerOver(JAXB2IdentityConfiguration.createConfigurationMetaData(TEST_CONFIG));
      Locale.setDefault(Locale.forLanguageTag("tr"));
      assertFalse("The locale makes a difference", key.equals(name.toLowerCase(Locale.ROOT)));
      userCache.put(key, new UserImpl(name));

      userHandler.clearCache(name);

      assertNull("The account is evicted under the key its store's lookup folds the name to", userCache.get(key));
    } finally {
      Locale.setDefault(previous);
      userCache.remove(key);
    }
  }

  public void testAStoreThatDoesNotDeclareTheOptionKeysByTheExactLogin() throws Exception {
    IdentityConfigurationMetaData configuration = JAXB2IdentityConfiguration.createConfigurationMetaData(TEST_CONFIG);
    assertTrue("The store declares the option", keysByTheLowerCasedLogin(handlerOver(configuration)));

    store(configuration, "HibernateStore").getOptions().remove(OPTION);

    assertFalse("The store matches whatever the case when the option is absent, yet the key stays exact",
                keysByTheLowerCasedLogin(handlerOver(configuration)));
  }

  public void testAStoreWhoseOptionIsOffKeysByTheExactLogin() throws Exception {
    IdentityConfigurationMetaData configuration = JAXB2IdentityConfiguration.createConfigurationMetaData(TEST_CONFIG);

    store(configuration, "HibernateStore").getOptions().put(OPTION, List.of("false"));

    assertFalse(keysByTheLowerCasedLogin(handlerOver(configuration)));
  }

  public void testEveryStoreThatCanHoldAUserMustMatchWhateverTheCase() throws Exception {
    for (String exactStore : List.of("HibernateStore", "PortalLDAPStore")) {
      IdentityConfigurationMetaData configuration = shipped(SHIPPED_LDAP[0]);
      ((IdentityStoreConfigurationMetaDataImpl) store(configuration, "PortalLDAPStore")).setClassName(store(configuration,
                                                                                                           "HibernateStore").getClassName());
      assertTrue(keysByTheLowerCasedLogin(handlerOver(configuration)));

      store(configuration, exactStore).getOptions().put(OPTION, List.of("false"));

      assertFalse(exactStore + " matches the exact login", keysByTheLowerCasedLogin(handlerOver(configuration)));
    }
  }

  public void testAConfigurationThatCannotBeReadKeysByTheExactLogin() {
    assertFalse(keysByTheLowerCasedLogin(handlerOver(null)));
  }

  @SuppressWarnings("unchecked")
  public void testAnEntryAskedUnderAnotherSpellingIsDroppedWhenTheKeyIsTheExactLogin() throws Exception {
    String userName = UUID.randomUUID().toString();
    createUser(userName);
    try {
      IdentityConfigurationMetaData configuration = JAXB2IdentityConfiguration.createConfigurationMetaData(TEST_CONFIG);
      store(configuration, "HibernateStore").getOptions().remove(OPTION);
      CacheableUserHandlerImpl userHandler = handlerOver(configuration);
      Field userCacheField = CacheableUserHandlerImpl.class.getDeclaredField("userCache");
      userCacheField.setAccessible(true);
      ExoCache<String, User> userCache = (ExoCache<String, User>) userCacheField.get(userHandler);
      List<String> removals = new ArrayList<>();
      ExoCache<String, User> recordingCache =
                                            (ExoCache<String, User>) Proxy.newProxyInstance(getClass().getClassLoader(),
                                                                                            new Class<?>[] { ExoCache.class },
                                                                                            (proxy, method, args) -> {
                                                                                              if (method.getName()
                                                                                                        .startsWith("remove")) {
                                                                                                removals.add(method.getName());
                                                                                              }
                                                                                              return method.invoke(userCache, args);
                                                                                            });
      userCacheField.set(userHandler, recordingCache);

      assertNotNull("The store matches names whatever their case",
                    userHandler.findUserByName(userName.toUpperCase(), UserStatus.ANY));

      assertEquals("A write evicts only the stored login: no entry stays under another spelling",
                   List.of("removeLocal"),
                   removals);
    } finally {
      organizationService.getUserHandler().removeUser(userName, false);
    }
  }

  private void createUser(String userName) throws Exception {
    User user = organizationService.getUserHandler().createUserInstance(userName);
    user.setFirstName("First Name");
    user.setLastName("Last Name");
    user.setEmail(userName + "@test.com");
    organizationService.getUserHandler().createUser(user, true);
    restartTransaction();
  }

  /**
   * A handler built as the organization service builds its own, over the
   * configuration given in place of the one the service parsed
   */
  private CacheableUserHandlerImpl handlerOver(IdentityConfigurationMetaData configuration) {
    PicketLinkIDMService idmService = mock(PicketLinkIDMService.class,
                                           delegatesTo(getContainer().getComponentInstanceOfType(PicketLinkIDMService.class)));
    doReturn(configuration).when(idmService).getConfigMD();
    return new CacheableUserHandlerImpl(cacheHandler(),
                                        getContainer().getComponentInstanceOfType(PicketLinkIDMOrganizationServiceImpl.class),
                                        idmService);
  }

  /**
   * Whether the handler evicts an account whatever the spelling of the name it
   * is given, which only holds when it keys the accounts by their lower-cased
   * login
   */
  private boolean keysByTheLowerCasedLogin(CacheableUserHandlerImpl userHandler) {
    ExoCache<String, User> userCache = cacheHandler().getUserCache();
    userCache.put("probe.user", new UserImpl("probe.user"));
    try {
      userHandler.clearCache("PROBE.USER");
      return userCache.get("probe.user") == null;
    } finally {
      userCache.remove("probe.user");
    }
  }

  private static IdentityConfigurationMetaData moduleConfiguration() throws Exception {
    return JAXB2IdentityConfiguration.createConfigurationMetaData(new File(basedir(), MODULE_CONFIG));
  }

  private static IdentityConfigurationMetaData shipped(String config) throws Exception {
    return JAXB2IdentityConfiguration.createConfigurationMetaData(new File(basedir(), "../../" + SHIPPED_CONFIGS + config));
  }

  private static File basedir() {
    return new File(System.getProperty("basedir", ".")).getAbsoluteFile();
  }

  private static IdentityStoreConfigurationMetaData store(IdentityConfigurationMetaData configuration, String id) {
    return configuration.getIdentityStores()
                        .stream()
                        .filter(store -> id.equals(store.getId()))
                        .findFirst()
                        .orElseThrow(() -> new IllegalStateException("No store " + id));
  }

  private OrganizationCacheHandler cacheHandler() {
    return getContainer().getComponentInstanceOfType(OrganizationCacheHandler.class);
  }
}
