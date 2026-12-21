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
package org.exoplatform.portal.test;

import org.gatein.portal.encoder.TestEncoderService;
import org.junit.runner.RunWith;
import org.junit.runners.Suite;
import org.junit.runners.Suite.SuiteClasses;

import org.exoplatform.account.setup.rest.WelcomeScreenRestServiceTest;
import org.exoplatform.account.setup.web.AccountSetupServiceTest;
import org.exoplatform.account.setup.web.AccountSetupTest;
import org.exoplatform.account.setup.web.AccountSetupViewServletTest;
import org.exoplatform.portal.TestJIBXXmlMapping;
import org.exoplatform.portal.TestXSDCorruption;
import org.exoplatform.portal.branding.BrandingApplicationStylingTest;
import org.exoplatform.portal.branding.BrandingEmailPreviewTest;
import org.exoplatform.portal.branding.BrandingRestResourcesTest;
import org.exoplatform.portal.branding.BrandingServiceImplTest;
import org.exoplatform.portal.config.DefaultGroupVisibilityPluginTest;
import org.exoplatform.portal.config.DynamicPortalLayoutMatcherPluginTest;
import org.exoplatform.portal.config.DynamicPortalLayoutMatcherTest;
import org.exoplatform.portal.config.DynamicPortalLayoutServiceTest;
import org.exoplatform.portal.config.NewPortalConfigListenerTest;
import org.exoplatform.portal.config.TestEscape;
import org.exoplatform.portal.config.TestSerialization;
import org.exoplatform.portal.config.TestSiteDataImportConserve;
import org.exoplatform.portal.config.TestSiteDataImportMerge;
import org.exoplatform.portal.config.TestSiteDataImportOverwrite;
import org.exoplatform.portal.config.UserACLPagePermissionTest;
import org.exoplatform.portal.config.UserACLTest;
import org.exoplatform.portal.mop.dao.ContainerDAOTest;
import org.exoplatform.portal.mop.dao.DescriptionDAOTest;
import org.exoplatform.portal.mop.dao.NavigationDAOTest;
import org.exoplatform.portal.mop.dao.PageDAOTest;
import org.exoplatform.portal.mop.dao.PermissionDAOTest;
import org.exoplatform.portal.mop.dao.SiteDAOTest;
import org.exoplatform.portal.mop.dao.WindowDAOTest;
import org.exoplatform.portal.mop.importer.TestNavigationFragmentImporterRestoreDefaults;
import org.exoplatform.portal.mop.rest.EntityBuilderCanEditPageTest;
import org.exoplatform.portal.mop.rest.NavigationRestTest;
import org.exoplatform.portal.mop.storage.LayoutStorageTest;
import org.exoplatform.portal.mop.storage.TestDescriptionService;
import org.exoplatform.portal.mop.storage.TestNavigationInsertAtIndex;
import org.exoplatform.portal.mop.storage.TestNavigationServiceRebase;
import org.exoplatform.portal.mop.storage.TestNavigationService;
import org.exoplatform.portal.mop.storage.TestNavigationServiceSave;
import org.exoplatform.portal.mop.storage.TestNavigationServiceUpdate;
import org.exoplatform.portal.mop.storage.TestNavigationServiceWrapper;
import org.exoplatform.portal.mop.storage.TestPageService;
import org.exoplatform.portal.rest.MembershipTypeRestResourcesTest;
import org.exoplatform.portal.rest.UserFieldValidatorTest;
import org.exoplatform.portal.rest.GroupRestResourcesTest;
import org.exoplatform.portal.rest.UserAccountConfirmationSettingsTest;
import org.exoplatform.portal.rest.UserAccountConfirmationTest;
import org.exoplatform.portal.rest.UserRestResourcesTest;
import org.exoplatform.portal.tree.list.TestListTree;

import io.meeds.portal.mop.plugin.SiteAclPluginTest;
import io.meeds.portal.permlink.service.PermanentLinkServiceTest;
import io.meeds.portal.security.listener.DefaultUserMembershipListenerTest;
import io.meeds.portal.security.listener.PortalRegistrationUpdateListenerTest;
import io.meeds.portal.security.rest.RegistrationSettingRestTest;
import io.meeds.portal.security.service.SecuritySettingServiceTest;
import org.exoplatform.portal.mop.storage.cache.model.TestCacheSelectors;

@RunWith(Suite.class)
@SuiteClasses({
    SecuritySettingServiceTest.class,
    TestCacheSelectors.class,
    PortalRegistrationUpdateListenerTest.class,
    DefaultUserMembershipListenerTest.class,
    PermanentLinkServiceTest.class,
    AccountSetupServiceTest.class,
    AccountSetupTest.class,
    AccountSetupViewServletTest.class,
    WelcomeScreenRestServiceTest.class,
    BrandingServiceImplTest.class,
    BrandingApplicationStylingTest.class,
    DefaultGroupVisibilityPluginTest.class,
    UserACLTest.class,
    UserACLPagePermissionTest.class,
    DynamicPortalLayoutMatcherPluginTest.class,
    DynamicPortalLayoutMatcherTest.class,
    DynamicPortalLayoutServiceTest.class,
    TestEscape.class,
    TestSerialization.class,
    TestSiteDataImportConserve.class,
    TestSiteDataImportMerge.class,
    TestSiteDataImportOverwrite.class,
    ContainerDAOTest.class,
    DescriptionDAOTest.class,
    NavigationDAOTest.class,
    PageDAOTest.class,
    PermissionDAOTest.class,
    SiteDAOTest.class,
    WindowDAOTest.class,
    LayoutStorageTest.class,
    TestDescriptionService.class,
    TestNavigationServiceRebase.class,
    TestNavigationService.class,
    TestNavigationFragmentImporterRestoreDefaults.class,
    TestNavigationInsertAtIndex.class,
    TestNavigationServiceSave.class,
    TestNavigationServiceUpdate.class,
    TestNavigationServiceWrapper.class,
    TestPageService.class,
    BrandingEmailPreviewTest.class,
    BrandingRestResourcesTest.class,
    NavigationRestTest.class,
    EntityBuilderCanEditPageTest.class,
    GroupRestResourcesTest.class,
    MembershipTypeRestResourcesTest.class,
    UserFieldValidatorTest.class,
    UserRestResourcesTest.class,
    UserAccountConfirmationTest.class,
    UserAccountConfirmationSettingsTest.class,
    RegistrationSettingRestTest.class,
    TestJIBXXmlMapping.class,
    TestXSDCorruption.class,
    TestListTree.class,
    TestEncoderService.class,
    NewPortalConfigListenerTest.class,
    SiteAclPluginTest.class,
})
public class InitContainer1TestSuite {

}