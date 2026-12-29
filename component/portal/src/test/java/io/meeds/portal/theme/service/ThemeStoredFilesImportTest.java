/*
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
package io.meeds.portal.theme.service;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.io.ByteArrayInputStream;
import java.util.Arrays;
import java.util.Date;
import java.util.HashMap;
import java.util.List;
import java.util.concurrent.Callable;

import org.springframework.test.util.ReflectionTestUtils;

import org.exoplatform.commons.file.model.FileItem;
import org.exoplatform.commons.file.resource.RdbmsResourceProvider;
import org.exoplatform.commons.file.services.FileService;
import org.exoplatform.commons.file.services.NameSpaceService;
import org.exoplatform.commons.file.services.impl.FileServiceImpl;
import org.exoplatform.commons.file.storage.DataStorage;
import org.exoplatform.commons.file.storage.dao.FileBinaryDAO;
import org.exoplatform.commons.file.storage.dao.FileInfoDAO;
import org.exoplatform.commons.file.storage.entity.FileInfoEntity;
import org.exoplatform.component.test.AbstractKernelTest;
import org.exoplatform.component.test.ConfigurationUnit;
import org.exoplatform.component.test.ConfiguredBy;
import org.exoplatform.component.test.ContainerScope;
import org.exoplatform.portal.branding.BrandingService;
import org.exoplatform.portal.config.UserACL;
import org.exoplatform.services.listener.ListenerService;

import io.meeds.portal.theme.ThemeReadiness;
import io.meeds.portal.theme.constant.ThemeOrigin;
import io.meeds.portal.theme.model.BrandingState;
import io.meeds.portal.theme.model.ConfigurationSyncResult;
import io.meeds.portal.theme.model.LegacyBranding;
import io.meeds.portal.theme.model.Theme;
import io.meeds.portal.theme.model.ThemeSettings;
import io.meeds.portal.theme.storage.ThemeFileStorage;
import io.meeds.portal.theme.storage.ThemeStorage;

/**
 * The import of the single-theme branding when the files are stored in the
 * database, over the real file tables. No session is open on the thread that
 * starts a node: this test opens none around the synchronisation either.
 */
@ConfiguredBy({
  @ConfigurationUnit(scope = ContainerScope.PORTAL, path = "conf/portal/configuration.xml"),
  @ConfigurationUnit(scope = ContainerScope.PORTAL, path = "conf/exo.portal.component.file-storage-local-configuration.xml"),
})
public class ThemeStoredFilesImportTest extends AbstractKernelTest {

  private static final byte[]            LOGO  = { (byte) 0x89, 'P', 'N', 'G', 1, 2, 3, 4 };

  private final BrandingState            state = new BrandingState();

  private ThemeStorage                   themeStorage;

  private LegacyBrandingImporter         legacyImporter;

  private FileInfoDAO                    fileInfoDAO;

  private FileBinaryDAO                  fileBinaryDAO;

  private FileService                    fileService;

  private ThemeFileStorage               themeFileStorage;

  private LegacyBranding                 formerBranding;

  private ThemeConfigurationSynchronizer synchronizer;

  private Long                           formerLogoId;

  @Override
  protected void setUp() throws Exception {
    fileInfoDAO = service(FileInfoDAO.class);
    fileBinaryDAO = service(FileBinaryDAO.class);
    deleteStoredFiles();
    NameSpaceService nameSpaceService = service(NameSpaceService.class);
    nameSpaceService.createNameSpace(ThemeFileStorage.FILE_NAME_SPACE, "Company Branding files storage");
    fileService = new FileServiceImpl(service(DataStorage.class),
                                      new RdbmsResourceProvider(fileBinaryDAO),
                                      nameSpaceService,
                                      service(ListenerService.class));
    formerLogoId = fileService.writeFile(new FileItem(null,
                                                      "logo.png",
                                                      "image/png",
                                                      ThemeFileStorage.FILE_NAME_SPACE,
                                                      LOGO.length,
                                                      new Date(),
                                                      "root",
                                                      false,
                                                      new ByteArrayInputStream(LOGO)))
                              .getFileInfo()
                              .getId();
    initSynchronizer();
  }

  @Override
  protected void tearDown() throws Exception {
    ThemeReadiness.reset();
    deleteStoredFiles();
  }

  public void testTheFormerLogoIsCopied() throws Exception {
    synchronizer.synchronize();

    assertTrue(state.isLegacyImported());
    assertNotNull(state.getLogoFileId());
    assertEquals(Arrays.asList(formerLogoId, state.getLogoFileId()), getStoredFileIds());
    assertTrue(Arrays.equals(LOGO, inSession(() -> fileService.getFile(state.getLogoFileId()).getAsByte())));
  }

  public void testTheCopiesAreDeletedWhenAnotherNodeImportedFirst() throws Exception {
    state.setLegacyImported(true);

    synchronizer.synchronize();

    assertNull(state.getLogoFileId());
    assertEquals(Arrays.asList(formerLogoId), getStoredFileIds());
  }

  public void testTheCopiesAreDeletedWhenTheImportFails() throws Exception {
    when(themeStorage.lockState()).thenThrow(new IllegalStateException("database down"));

    synchronizer.synchronize();

    assertFalse(state.isLegacyImported());
    assertEquals(Arrays.asList(formerLogoId), getStoredFileIds());
  }

  public void testTheCopiesAreDeletedWhenAnotherFileCannotBeCopied() throws Exception {
    formerBranding.setFaviconFileId(Long.MAX_VALUE);
    doThrow(new IllegalStateException("branding.file.copyError")).when(themeFileStorage).copyFile(Long.MAX_VALUE);

    synchronizer.synchronize();

    verify(themeFileStorage).copyFile(formerLogoId);
    assertFalse(state.isLegacyImported());
    assertEquals(Arrays.asList(formerLogoId), getStoredFileIds());
  }

  public void testTheImportedCopyIsKeptWhenTheCommitHasNoAnswer() throws Exception {
    doAnswer(invocation -> {
      invocation.callRealMethod();
      throw new IllegalStateException("connection lost");
    }).when(synchronizer).importInTransaction(any());

    synchronizer.synchronize();

    assertNotNull(state.getLogoFileId());
    assertEquals(Arrays.asList(formerLogoId, state.getLogoFileId()), getStoredFileIds());
  }

  public void testACopyThatCannotBeDeletedDoesNotStopTheStart() throws Exception {
    state.setLegacyImported(true);
    doThrow(new IllegalStateException("database down")).when(synchronizer).deleteFiles(any());

    synchronizer.synchronize();

    verify(legacyImporter).deleteTertiaryColor();
    verify(themeStorage).evictAll();
    assertTrue(ThemeReadiness.isReady());
  }

  private void initSynchronizer() {
    formerBranding = new LegacyBranding();
    formerBranding.setLogoFileId(formerLogoId);
    legacyImporter = mock(LegacyBrandingImporter.class);
    when(legacyImporter.read()).thenReturn(formerBranding);

    themeStorage = mock(ThemeStorage.class);
    when(themeStorage.lockState()).thenReturn(state);
    when(themeStorage.getDefaultFileSources()).thenReturn(new HashMap<>());
    Theme defaultTheme = new Theme();
    defaultTheme.setOrigin(ThemeOrigin.DEFAULT);
    defaultTheme.setSettings(new ThemeSettings());
    when(themeStorage.getThemeRow(ThemeService.DEFAULT_THEME_ID)).thenReturn(defaultTheme);

    UserACL userAcl = mock(UserACL.class);
    when(userAcl.getSuperUser()).thenReturn("root");
    themeFileStorage = spy(new ThemeFileStorage());
    ReflectionTestUtils.setField(themeFileStorage, "fileService", fileService);
    ReflectionTestUtils.setField(themeFileStorage, "userAcl", userAcl);

    synchronizer = spy(new ThemeConfigurationSynchronizer());
    ReflectionTestUtils.setField(synchronizer, "themeStorage", themeStorage);
    ReflectionTestUtils.setField(synchronizer, "themeFileStorage", themeFileStorage);
    ReflectionTestUtils.setField(synchronizer, "themeService", mock(ThemeService.class));
    ReflectionTestUtils.setField(synchronizer, "brandingService", mock(BrandingService.class));
    ReflectionTestUtils.setField(synchronizer, "legacyImporter", legacyImporter);
    doReturn(new ConfigurationSyncResult()).when(synchronizer).synchronizeConfiguration();
  }

  private List<Long> getStoredFileIds() throws Exception {
    List<Long> fileIds = inSession(() -> fileInfoDAO.findAll().stream().map(FileInfoEntity::getId).sorted().toList());
    assertEquals("Each file has its own content", fileIds.size(), inSession(fileBinaryDAO::count).intValue());
    return fileIds;
  }

  private void deleteStoredFiles() throws Exception {
    inSession(() -> {
      fileInfoDAO.deleteAll();
      fileBinaryDAO.deleteAll();
      return null;
    });
  }

  private <T> T inSession(Callable<T> task) throws Exception {
    begin();
    try {
      return task.call();
    } finally {
      end();
    }
  }

  private <T> T service(Class<T> type) {
    return getContainer().getComponentInstanceOfType(type);
  }

}
