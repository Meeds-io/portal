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
package io.meeds.portal.plugin;

import org.exoplatform.portal.mop.page.PageKey;
import org.exoplatform.services.security.Identity;

/**
 * Answers the page checks of {@link org.exoplatform.portal.config.UserACL} for
 * the pages of the sites it claims, in place of the pages' permission
 * expressions: an administrator is admitted before any plugin is asked, and a
 * site no plugin claims keeps the expressions. A plugin registers itself with
 * {@link org.exoplatform.portal.config.UserACL#addPagePermissionPlugin}.
 */
public interface PagePermissionPlugin {

  /**
   * Called by every page check of the platform: answers without a database
   * read for a site it cannot claim.
   *
   * @param  siteType the page's owner type
   * @param  siteName the page's owner id
   * @return          whether the plugin answers for the pages of that site
   */
  boolean isClaimed(String siteType, String siteName);

  /**
   * @param  pageKey  a page of a claimed site
   * @param  identity the identity to check, null or anonymous for a visitor
   * @return          whether the identity may view the page
   */
  boolean hasAccessPermission(PageKey pageKey, Identity identity);

  /**
   * @param  pageKey  a page of a claimed site
   * @param  identity the identity to check, null or anonymous for a visitor
   * @return          whether the identity holds the page's edit permission
   */
  boolean hasEditPermission(PageKey pageKey, Identity identity);

  /**
   * The answer every write of the page's layout, preferences, permissions or
   * link also needs, administrators included: a claimed page whose edit
   * permission an identity holds may still refuse it the writes.
   *
   * @param  pageKey  a page of a claimed site
   * @param  identity the identity to check, null or anonymous for a visitor
   * @return          whether the identity may write the page now
   */
  boolean hasWritePermission(PageKey pageKey, Identity identity);

  /**
   * The answer for a content an application keeps under a name and records
   * under a page of a claimed site (a text, an image, a list of links): who
   * may write that content now. Asked for an administrator as for anyone
   * else, and answered from the plugin's own records, without reading the
   * page: a page's edit permission does not tell one of its contents from
   * another.
   *
   * @param  pageKey     the page of a claimed site the content is recorded
   *                       under
   * @param  contentType the type the application keys its contents by
   * @param  contentName the content's name
   * @param  identity    the identity to check, null or anonymous for a
   *                       visitor
   * @return             whether the identity may write the content now
   */
  boolean hasContentEditPermission(PageKey pageKey, String contentType, String contentName, Identity identity);

}
