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
package org.exoplatform.services.organization;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

import org.hibernate.stat.Statistics;
import org.picketlink.idm.api.Attribute;
import org.picketlink.idm.impl.api.SimpleAttribute;

import org.exoplatform.component.test.AbstractKernelTest;
import org.exoplatform.component.test.ConfigurationUnit;
import org.exoplatform.component.test.ConfiguredBy;
import org.exoplatform.component.test.ContainerScope;
import org.exoplatform.services.organization.cache.OrganizationCacheHandler;
import org.exoplatform.services.organization.idm.PicketLinkIDMService;
import org.exoplatform.services.organization.idm.PicketLinkIDMServiceImpl;
import org.exoplatform.services.organization.idm.UserDAOImpl;
import org.exoplatform.services.organization.plugin.NewUserEventListener;

/**
 * How often the last login date saved at a sign-in looks the user up by name on
 * the identity store, and what that save still writes and refreshes
 */
@ConfiguredBy({
  @ConfigurationUnit(scope = ContainerScope.ROOT, path = "conf/configuration.xml"),
  @ConfigurationUnit(scope = ContainerScope.PORTAL, path = "conf/exo.portal.component.identity-configuration-new-user-listener.xml"),
  @ConfigurationUnit(scope = ContainerScope.PORTAL, path = "org/exoplatform/services/organization/TestOrganization-configuration.xml"),
})
public class TestSignInLookups extends AbstractKernelTest {// NOSONAR

  private static final String      BY_NAME_CRITERION = "lower(o.name) = :name";

  private static final String      BY_EXACT_NAME     = "o.name = :name AND o.identityType.name = :typeName";

  private static final String      JOB_TITLE         = "user.jobtitle";

  private static final String      PASSWORD          = "Passw0rd-first";

  private OrganizationService      organizationService;                          // NOSONAR

  private PicketLinkIDMServiceImpl idmService;                                   // NOSONAR

  private Statistics               statistics;                                   // NOSONAR

  private String                   userName;

  private final List<String>       userNames         = new ArrayList<>();

  @Override
  protected void setUp() throws Exception {
    organizationService = getContainer().getComponentInstanceOfType(OrganizationService.class);
    idmService = (PicketLinkIDMServiceImpl) getContainer().getComponentInstanceOfType(PicketLinkIDMService.class);
    begin();
    createUser(UUID.randomUUID().toString());
    statistics = idmService.getHibernateService().getSessionFactory().getStatistics();
    statistics.setStatisticsEnabled(true);
  }

  @Override
  protected void tearDown() throws Exception {
    statistics.setStatisticsEnabled(false);
    for (String name : userNames) {
      organizationService.getUserHandler().removeUser(name, true);
    }
    end();
  }

  public void testASaveLooksTheUserUpOnceToFindItOnceToReadItAndOnceToWriteIt() throws Exception {
    assertEquals(3, lookupsOfALastLoginSave(false));
  }

  public void testTheListenersOfASaveLookAnExistingUserUpNoMore() throws Exception {
    assertTrue("The listener of new users is registered",
               ((UserDAOImpl) organizationService.getUserHandler()).getUserEventListeners()
                                                                   .stream()
                                                                   .anyMatch(NewUserEventListener.class::isInstance));

    long lookupsWithoutListeners = lookupsOfALastLoginSave(false);

    assertTrue(lookupsWithoutListeners > 0);
    assertEquals(lookupsWithoutListeners, lookupsOfALastLoginSave(true));
  }

  @SuppressWarnings("deprecation")
  public void testALastLoginSaveChangesTheDateOnly() throws Exception {
    User before = findUser();
    Set<String> memberships = memberships();
    assertEquals("A new user joins the default group", 1, memberships.size());
    Date lastLogin = new Date(before.getCreatedDate().getTime() + 60000);

    User user = findUser();
    user.setLastLoginTime(lastLogin);
    organizationService.getUserHandler().saveUser(user, true);
    restartTransaction();

    User saved = findUser();
    assertEquals(lastLogin, saved.getLastLoginTime());
    assertEquals(before.getCreatedDate(), saved.getCreatedDate());
    assertEquals("Source1", saved.getCreationSource());
    assertEquals(before.getFirstName(), saved.getFirstName());
    assertEquals(before.getLastName(), saved.getLastName());
    assertEquals(before.getDisplayName(), saved.getDisplayName());
    assertEquals(before.getEmail(), saved.getEmail());
    assertTrue(saved.isEnabled());
    assertEquals("first", jobTitle());
    assertEquals(memberships, memberships());
    assertTrue(organizationService.getUserHandler().authenticate(userName, PASSWORD));
  }

  public void testAPasswordGivenToASaveIsWritten() throws Exception {
    User user = findUser();
    user.setPassword("Passw0rd-second");

    organizationService.getUserHandler().saveUser(user, true);
    restartTransaction();

    assertTrue(organizationService.getUserHandler().authenticate(userName, "Passw0rd-second"));
    assertFalse(organizationService.getUserHandler().authenticate(userName, PASSWORD));
  }

  /**
   * An attribute changed in the store with no write of the profile, as in a
   * directory, is read once its user is saved
   */
  public void testAProfileIsReadFromTheStoreAgainOnceItsUserIsSaved() throws Exception {
    assertProfileIsReadAgainOnceItsUserIsSaved();
  }

  /**
   * The cache of users and the cache of profiles are both keyed by the login as
   * stored
   */
  public void testAProfileOfAMixedCaseLoginIsReadFromTheStoreAgainOnceItsUserIsSaved() throws Exception {
    createUser("John.Doe-" + UUID.randomUUID());
    String lowerName = userName.toLowerCase(Locale.getDefault());
    assertEquals("first", jobTitle());
    assertNotNull(cacheHandler().getUserCache().get(userName));
    assertNotNull(cacheHandler().getUserProfileCache().get(userName));
    assertNull(cacheHandler().getUserProfileCache().get(lowerName));

    assertProfileIsReadAgainOnceItsUserIsSaved();
  }

  @SuppressWarnings("unchecked")
  public void testAProfileCachedAgainBeforeTheCommitOfItsUserIsNotKept() throws Exception {
    assertEquals("first", jobTitle());
    Object cachedProfile = cacheHandler().getUserProfileCache().get(userName);
    assertNotNull(cachedProfile);
    storeJobTitle("second");

    organizationService.getUserHandler().saveUser(findUser(), false);
    // Another thread or node reads the profile before the commit
    cacheHandler().getUserProfileCache().put(userName, cachedProfile);
    restartTransaction();

    assertEquals("second", jobTitle());
  }

  private void assertProfileIsReadAgainOnceItsUserIsSaved() throws Exception {
    assertEquals("first", jobTitle());
    storeJobTitle("second");
    restartTransaction();
    assertEquals("The profile is cached", "first", jobTitle());

    organizationService.getUserHandler().saveUser(findUser(), true);

    assertEquals("second", jobTitle());
  }

  /**
   * Creates the user the test then works on
   */
  private void createUser(String name) throws Exception {
    userName = name;
    userNames.add(name);
    User user = organizationService.getUserHandler().createUserInstance(name);
    user.setFirstName("First Name");
    user.setLastName("Last Name");
    user.setEmail(name + "@test.com");
    user.setCreationSource("Source1");
    user.setPassword(PASSWORD);
    organizationService.getUserHandler().createUser(user, true);
    storeJobTitle("first");
    restartTransaction();
  }

  @SuppressWarnings("deprecation")
  private long lookupsOfALastLoginSave(boolean broadcast) throws Exception {
    User user = findUser();
    user.setLastLoginTime(new Date());
    long before = lookups();
    organizationService.getUserHandler().saveUser(user, broadcast);
    return lookups() - before;
  }

  /**
   * @return the queries sent so far that look a user up by its name, as written
   *         or ignoring its case
   */
  private long lookups() {
    return Arrays.stream(statistics.getQueries())
                 .filter(query -> query.contains(BY_NAME_CRITERION) || query.contains(BY_EXACT_NAME))
                 .mapToLong(query -> statistics.getQueryStatistics(query).getExecutionCount())
                 .sum();
  }

  private User findUser() throws Exception {
    return organizationService.getUserHandler().findUserByName(userName, UserStatus.ANY);
  }

  private String jobTitle() throws Exception {
    return organizationService.getUserProfileHandler().findUserProfileByName(userName).getAttribute(JOB_TITLE);
  }

  private Set<String> memberships() throws Exception {
    Collection<Membership> memberships = organizationService.getMembershipHandler().findMembershipsByUser(userName);
    return memberships.stream().map(Membership::getId).collect(Collectors.toSet());
  }

  private void storeJobTitle(String jobTitle) throws Exception {
    idmService.getIdentitySession()
              .getAttributesManager()
              .updateAttributes(userName, new Attribute[] { new SimpleAttribute(JOB_TITLE, jobTitle) });
  }

  private OrganizationCacheHandler cacheHandler() {
    return getContainer().getComponentInstanceOfType(OrganizationCacheHandler.class);
  }

}
