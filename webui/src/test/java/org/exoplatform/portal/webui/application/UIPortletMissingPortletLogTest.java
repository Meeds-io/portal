/**
 * This file is part of the Meeds project (https://meeds.io/).
 *
 * Copyright (C) 2026 Meeds Association contact@meeds.io
 *
 * This program is free software; you can redistribute it and/or
 * modify it under the terms of the GNU Lesser General Public
 * License as published by the Free Software Foundation; either
 * version 3 of the License, or (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the GNU
 * Lesser General Public License for more details.
 *
 * You should have received a copy of the GNU Lesser General Public License
 * along with this program; if not, write to the Free Software Foundation,
 * Inc., 51 Franklin Street, Fifth Floor, Boston, MA  02110-1301, USA.
 */
package org.exoplatform.portal.webui.application;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.util.UUID;

import org.gatein.pc.api.NoSuchPortletException;
import org.junit.Test;

import org.exoplatform.portal.mop.SiteKey;

public class UIPortletMissingPortletLogTest {

  private static final NoSuchPortletException EXCEPTION = new NoSuchPortletException("missing");

  @Test
  public void shouldWarnOncePerPortletAndPage() {
    String applicationId = "removed-webapp/" + UUID.randomUUID();
    SiteKey site = SiteKey.portal("dw");

    assertTrue(UIPortlet.logMissingPortlet(applicationId, site, "portal::dw::home", "home", EXCEPTION));
    assertFalse(UIPortlet.logMissingPortlet(applicationId, site, "portal::dw::home", "home", EXCEPTION));
    assertFalse(UIPortlet.logMissingPortlet(applicationId, site, "portal::dw::home", "home", EXCEPTION));
  }

  @Test
  public void shouldWarnAgainForAnotherPageOrSiteOrPortlet() {
    String applicationId = "removed-webapp/" + UUID.randomUUID();
    SiteKey site = SiteKey.portal("dw");

    assertTrue(UIPortlet.logMissingPortlet(applicationId, site, "portal::dw::home", "home", EXCEPTION));
    assertTrue(UIPortlet.logMissingPortlet(applicationId, site, "portal::dw::stream", "home", EXCEPTION));
    assertTrue(UIPortlet.logMissingPortlet(applicationId, SiteKey.group("/spaces/s1"), "portal::dw::home", "home", EXCEPTION));
    assertTrue(UIPortlet.logMissingPortlet("removed-webapp/" + UUID.randomUUID(), site, "portal::dw::home", "home", EXCEPTION));
  }

  @Test
  public void shouldIdentifyPageByItsReferenceRatherThanItsURI() {
    String applicationId = "removed-webapp/" + UUID.randomUUID();
    SiteKey site = SiteKey.portal("dw");

    assertTrue(UIPortlet.logMissingPortlet(applicationId, site, "portal::dw::profile", "profile/john", EXCEPTION));
    assertFalse(UIPortlet.logMissingPortlet(applicationId, site, "portal::dw::profile", "profile/mary", EXCEPTION));
  }

  @Test
  public void shouldIdentifyPageAsRootWhenNoPageIsResolved() {
    String applicationId = "removed-webapp/" + UUID.randomUUID();

    assertTrue(UIPortlet.logMissingPortlet(applicationId, SiteKey.portal("dw"), null, null, EXCEPTION));
    assertFalse(UIPortlet.logMissingPortlet(applicationId, SiteKey.portal("dw"), null, null, EXCEPTION));
    assertFalse(UIPortlet.logMissingPortlet(applicationId, SiteKey.portal("dw"), null, "other/uri", EXCEPTION));
    assertTrue(UIPortlet.logMissingPortlet(applicationId, SiteKey.group("/spaces/s1"), null, null, EXCEPTION));
  }
}
