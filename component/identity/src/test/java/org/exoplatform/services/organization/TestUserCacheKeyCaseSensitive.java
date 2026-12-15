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

import java.util.UUID;

import org.exoplatform.component.test.AbstractKernelTest;
import org.exoplatform.component.test.ConfigurationUnit;
import org.exoplatform.component.test.ConfiguredBy;
import org.exoplatform.component.test.ContainerScope;
import org.exoplatform.services.cache.ExoCache;
import org.exoplatform.services.organization.cache.OrganizationCacheHandler;

/**
 * Where the identity store matches names exactly, so that "John" and "john"
 * can be two accounts: the user cache keeps one entry for each, under the
 * exact login.
 */
@ConfiguredBy({
  @ConfigurationUnit(scope = ContainerScope.ROOT, path = "conf/configuration.xml"),
  @ConfigurationUnit(scope = ContainerScope.PORTAL, path = "org/exoplatform/services/organization/TestOrganization-configuration.xml"),
  @ConfigurationUnit(scope = ContainerScope.PORTAL, path = "org/exoplatform/services/organization/TestUserCacheKeyCaseSensitive-configuration.xml"),
})
public class TestUserCacheKeyCaseSensitive extends AbstractKernelTest {// NOSONAR

  private OrganizationService organizationService; // NOSONAR

  private String              upperName;

  private String              lowerName;

  @Override
  protected void setUp() throws Exception {
    organizationService = getContainer().getComponentInstanceOfType(OrganizationService.class);
    begin();
    String suffix = UUID.randomUUID().toString();
    upperName = "John-" + suffix;
    lowerName = "john-" + suffix;
    createUser(upperName, "Upper");
    createUser(lowerName, "Lower");
    restartTransaction();
  }

  @Override
  protected void tearDown() throws Exception {
    organizationService.getUserHandler().removeUser(upperName, true);
    organizationService.getUserHandler().removeUser(lowerName, true);
    end();
  }

  public void testTwoAccountsThatDifferByCaseAreNeverServedFromOneEntry() throws Exception {
    UserHandler userHandler = organizationService.getUserHandler();
    ExoCache<String, User> userCache = cacheHandler().getUserCache();
    userCache.clearCache();

    assertEquals(upperName, userHandler.findUserByName(upperName, UserStatus.ANY).getUserName());
    assertEquals(lowerName, userHandler.findUserByName(lowerName, UserStatus.ANY).getUserName());

    assertEquals("Upper", userHandler.findUserByName(upperName, UserStatus.ANY).getFirstName());
    assertEquals("Lower", userHandler.findUserByName(lowerName, UserStatus.ANY).getFirstName());
    assertEquals("One entry for each account", 2, userCache.getCacheSize());
    assertEquals(upperName, userCache.get(upperName).getUserName());
    assertEquals(lowerName, userCache.get(lowerName).getUserName());
    assertNull("No account is asked under a name that is not its own", userHandler.findUserByName(upperName.toUpperCase(), UserStatus.ANY));
  }

  public void testAWriteOfOneAccountLeavesTheOtherOneCached() throws Exception {
    UserHandler userHandler = organizationService.getUserHandler();
    assertTrue(userHandler.findUserByName(upperName, UserStatus.ANY).isEnabled());
    assertTrue(userHandler.findUserByName(lowerName, UserStatus.ANY).isEnabled());

    userHandler.setEnabled(upperName, false, true);

    assertNotNull("The other account stays cached", cacheHandler().getUserCache().get(lowerName));
    assertFalse(userHandler.findUserByName(upperName, UserStatus.ANY).isEnabled());
    assertTrue(userHandler.findUserByName(lowerName, UserStatus.ANY).isEnabled());
  }

  private void createUser(String userName, String firstName) throws Exception {
    User user = organizationService.getUserHandler().createUserInstance(userName);
    user.setFirstName(firstName);
    user.setLastName("Last Name");
    user.setEmail(userName + "@test.com");
    organizationService.getUserHandler().createUser(user, true);
  }

  private OrganizationCacheHandler cacheHandler() {
    return getContainer().getComponentInstanceOfType(OrganizationCacheHandler.class);
  }
}
