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
package io.meeds.web.security.storage;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import java.net.URL;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.Map;
import java.util.Set;

import org.junit.Test;

import org.exoplatform.container.configuration.ConfigurationUnmarshaller;
import org.exoplatform.container.xml.ComponentPlugin;
import org.exoplatform.container.xml.Configuration;
import org.exoplatform.container.xml.ExternalComponentPlugins;
import org.exoplatform.services.cache.CacheMode;
import org.exoplatform.services.cache.CacheService;
import org.exoplatform.services.cache.ExoCacheConfig;
import org.exoplatform.services.cache.ExoCacheConfigPlugin;

/**
 * The module's configuration unit declares the session revocation caches, and
 * the kernel reads it whole: a unit whose elements break the schema's order,
 * or holding an object it cannot build, is skipped with everything it
 * declares, and nothing fails. Read without a profile and with the cluster
 * one, under which the cache mode is built: the caches are replicated in a
 * cluster, local otherwise.
 */
public class SessionRevocationCacheConfigurationTest {

  private static final Path CONFIGURATION = Path.of("src", "main", "resources", "conf", "portal", "configuration.xml");

  @Test
  public void testTheUnitDeclaresTheCachesReplicatedInACluster() throws Exception {
    URL url = CONFIGURATION.toUri().toURL();
    assertTrue(new ConfigurationUnmarshaller(Set.of("cluster")).isValid(url));

    Map<String, ExoCacheConfig> cluster = getCacheConfigs(url, Set.of("cluster"));
    assertEquals(Set.of(SessionRevocationStorage.USERS_CACHE_NAME, SessionRevocationStorage.SINGLE_SIGN_ONS_CACHE_NAME),
                 cluster.keySet());
    assertCache(cluster, SessionRevocationStorage.USERS_CACHE_NAME, 100000, -1, CacheMode.REPLICATION);
    assertCache(cluster, SessionRevocationStorage.SINGLE_SIGN_ONS_CACHE_NAME, 100000, -1, CacheMode.REPLICATION);

    Map<String, ExoCacheConfig> standalone = getCacheConfigs(url, Set.of());
    assertCache(standalone, SessionRevocationStorage.USERS_CACHE_NAME, 100000, -1, CacheMode.LOCAL);
    assertCache(standalone, SessionRevocationStorage.SINGLE_SIGN_ONS_CACHE_NAME, 100000, -1, CacheMode.LOCAL);
  }

  private static void assertCache(Map<String, ExoCacheConfig> configs,
                                  String name,
                                  int maxSize,
                                  long liveTime,
                                  CacheMode cacheMode) {
    ExoCacheConfig config = configs.get(name);
    assertNotNull(name + " is not declared", config);
    assertEquals(name, maxSize, config.getMaxSize());
    assertEquals(name, liveTime, config.getLiveTime());
    assertEquals(name, cacheMode, config.getCacheMode());
  }

  private static Map<String, ExoCacheConfig> getCacheConfigs(URL url, Set<String> profiles) throws Exception {
    Configuration configuration = new ConfigurationUnmarshaller(profiles).unmarshall(url);
    ExternalComponentPlugins plugins = configuration.getExternalComponentPlugins(CacheService.class.getName());
    assertNotNull("No plugin of the cache service", plugins);
    Map<String, ExoCacheConfig> configs = new HashMap<>();
    for (ComponentPlugin plugin : plugins.getComponentPlugins()) {
      if ("addExoCacheConfig".equals(plugin.getSetMethod()) && ExoCacheConfigPlugin.class.getName().equals(plugin.getType())) {
        plugin.getInitParams().getObjectParamValues(ExoCacheConfig.class).forEach(config -> configs.put(config.getName(), config));
      }
    }
    return configs;
  }

}
