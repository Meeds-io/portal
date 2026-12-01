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
package org.exoplatform.commons.file.resource;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.nio.file.Path;
import java.util.Map;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import org.exoplatform.container.ExoContainer;
import org.exoplatform.container.ExoContainerContext;
import org.exoplatform.container.xml.InitParams;
import org.exoplatform.container.xml.ValueParam;

/**
 * The store selected by the storage type is the one started, stopped and read
 * through {@link BinaryProvider#openStream(String, long)}.
 */
public class BinaryProviderDelegateTest {

  @TempDir
  Path                           directory;

  private ExoContainer           container;

  private RdbmsResourceProvider  rdbmsStore;

  private BinaryProviderDelegate delegate;

  @BeforeEach
  public void setUp() {
    container = mock(ExoContainer.class);
    rdbmsStore = mock(RdbmsResourceProvider.class);
    when(container.getComponentInstanceOfType(RdbmsResourceProvider.class)).thenReturn(rdbmsStore);
    when(container.getComponentInstanceOfType(FileSystemResourceProvider.class)).thenAnswer(invocation -> new FileSystemResourceProvider(directory.toString()));
    ExoContainerContext.setCurrentContainer(container);
  }

  @AfterEach
  public void tearDown() {
    ExoContainerContext.setCurrentContainer(null);
  }

  @Test
  public void theSelectedStoreIsStartedStoppedAndReadByStream() throws Exception {
    InputStream stored = new ByteArrayInputStream(new byte[] { 1 });
    when(rdbmsStore.openStream("sum", 10)).thenReturn(stored);
    delegate = newDelegate("rdbms");

    delegate.start();
    verify(rdbmsStore).start();
    assertSame(stored, delegate.openStream("sum", 10));

    delegate.stop();
    verify(rdbmsStore).stop();
  }

  @Test
  public void theFileSystemStoreStartsNoTaskAndLeavesTheDatabaseStoreStopped() {
    delegate = newDelegate("fs");

    delegate.start();

    verify(rdbmsStore, never()).start();
    assertFalse(Thread.getAllStackTraces()
                      .keySet()
                      .stream()
                      .anyMatch(thread -> thread.isAlive() && "files-binaries-copies-cleaner".equals(thread.getName())));
    delegate.stop();
  }

  private static BinaryProviderDelegate newDelegate(String storageType) {
    InitParams params = new InitParams();
    ValueParam type = new ValueParam();
    type.setName("storageType");
    type.setValue(storageType);
    params.addParameter(type);
    BinaryProviderDelegate delegate = new BinaryProviderDelegate(params);
    delegate.addResourceProviderPlugin(plugin("fs", FileSystemResourceProvider.class));
    delegate.addResourceProviderPlugin(plugin("rdbms", RdbmsResourceProvider.class));
    return delegate;
  }

  private static ResourceProviderPlugin plugin(String storageType, Class<?> providerClass) {
    ResourceProviderPlugin plugin = mock(ResourceProviderPlugin.class);
    when(plugin.getResourceProviderData()).thenReturn(Map.of(storageType, providerClass.getName()));
    return plugin;
  }

}
