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
package org.exoplatform.services.resources;

import org.exoplatform.commons.utils.PropertyManager;
import org.exoplatform.component.test.AbstractKernelTest;
import org.exoplatform.component.test.ConfigurationUnit;
import org.exoplatform.component.test.ConfiguredBy;
import org.exoplatform.component.test.ContainerScope;
import org.exoplatform.container.PortalContainer;
import org.exoplatform.container.xml.InitParams;
import org.exoplatform.container.xml.ValuesParam;
import org.exoplatform.services.cache.CacheService;
import org.exoplatform.services.cache.CachedObjectSelector;
import org.exoplatform.services.cache.concurrent.ConcurrentFIFOExoCache;
import org.exoplatform.services.resources.LocaleConfigService;
import org.exoplatform.services.resources.ResourceBundleData;
import org.exoplatform.services.resources.ResourceBundleService;
import org.exoplatform.services.resources.impl.SimpleResourceBundleService;

import java.io.Serializable;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Locale;
import java.util.ResourceBundle;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;

@ConfiguredBy({
  @ConfigurationUnit(scope = ContainerScope.PORTAL, path = "bundles/resource-bundle-configuration.xml"),
})
public class TestResourceBundleService extends AbstractKernelTest {

    private static String test_res = "bundles.portal.test";

    private ResourceBundleService service_;

    private LocaleConfigService lservice_;

    private Locale localeBK;

    public TestResourceBundleService(String name) {
        super(name);
    }

    public void setUp() throws Exception {
        // Backup the default locale of JVM to be able to restored in tearDown()
        localeBK = Locale.getDefault();

        PortalContainer manager = PortalContainer.getInstance();
        service_ = (ResourceBundleService) manager.getComponentInstanceOfType(ResourceBundleService.class);
        lservice_ = (LocaleConfigService) manager.getComponentInstanceOfType(LocaleConfigService.class);
    }

    @Override
    protected void tearDown() throws Exception {
        super.tearDown();

        // Restore the default locale of JVM from backup
        Locale.setDefault(localeBK);
    }

    public void testDefaultLocale() {
        assertEquals(Locale.FRENCH, lservice_.getDefaultLocaleConfig().getLocale());

        // Set up default locale of JVM is different than PORTAL
        // Make sure that default locale of PORTAL will be used instead of JVM locale
        Locale.setDefault(Locale.ENGLISH);

        // Portal resource bundle
        ResourceBundle res = service_.getResourceBundle(test_res, Locale.GERMAN);
        assertEquals("English", res.getString("language"));

        res = service_.getResourceBundle(test_res, new Locale("vi"));
        assertEquals("TiengViet", res.getString("language"));
        assertEquals("base_vi.xml", res.getString("base_vi"));

        // Portlet resource bundle
        res = service_.getResourceBundle("bundles.portlet.test", Locale.GERMAN);
        assertEquals("English", res.getString("language"));
    }

    public void testXMLResourceBunble() {
        ResourceBundle res = service_.getResourceBundle(test_res, new Locale("vi"));
        assertEquals("base_vi.xml", res.getString("base_vi"));
    }
    
    public void testGetSharedString() {
      assertEquals("Test EN 1", service_.getSharedString("test1", Locale.ENGLISH));
      assertEquals("Test FR 1", service_.getSharedString("test1", Locale.FRENCH));
      assertEquals("Test EN 2", service_.getSharedString("test2", Locale.ENGLISH));
      assertEquals("Test EN 2", service_.getSharedString("test2", Locale.FRENCH));
    }

    public void testGetResourceBundleContent() {
      assertEquals("{\"test2\":\"Test EN 2\",\"test1\":\"Test EN 1\"}", service_.getResourceBundleContent("bundles.portal.shared", Locale.ENGLISH));
      assertEquals("{\"test2\":\"Test EN 2\",\"test1\":\"Test FR 1\"}", service_.getResourceBundleContent("bundles.portal.shared", Locale.FRENCH));
    }

    public void testCachingPortletBundle() {
        String oldValue = PropertyManager.getProperty(PropertyManager.DEVELOPING);
        try {
            PropertyManager.setProperty(PropertyManager.DEVELOPING, "true");
            assertTrue(PropertyManager.isDevelopping());
            ResourceBundle res = service_.getResourceBundle("bundles.portlet.test", Locale.ENGLISH);
            assertNotNull(res);
            assertTrue(res != service_.getResourceBundle("bundles.portlet.test", Locale.ENGLISH));

            PropertyManager.setProperty(PropertyManager.DEVELOPING, "false");
            assertFalse(PropertyManager.isDevelopping());
            res = service_.getResourceBundle("bundles.portlet.test", Locale.ENGLISH);
            assertNotNull(res);
            assertTrue(res == service_.getResourceBundle("bundles.portlet.test", Locale.ENGLISH));
        } finally {
            PropertyManager.setProperty(PropertyManager.DEVELOPING, oldValue);
        }
    }

    public void testPortalFallbackLocale() {
        assertFallback("portal");
    }

    public void testPortletFallbackLocale() {
        assertFallback("portlet");
    }

    private void assertFallback(String app) {
        String baseName = "bundles." + app + ".base";
        ResourceBundle res = service_.getResourceBundle(baseName, Locale.ENGLISH);
        assertEquals("English", res.getString("language"));

        res = service_.getResourceBundle(baseName, Locale.FRENCH);
        assertEquals("English", res.getString("language"));

        res = service_.getResourceBundle(baseName, Locale.GERMAN);
        assertEquals("English", res.getString("language"));

        // Test locale with no base file
        baseName = "bundles." + app + ".no-base";
        res = service_.getResourceBundle(baseName, Locale.ENGLISH);
        assertEquals("English", res.getString("language"));

        res = service_.getResourceBundle(baseName, new Locale("vi"));
        assertEquals("TiengViet", res.getString("language"));
        assertEquals("base_vi.properties", res.getString("base_vi"));

        res = service_.getResourceBundle(baseName, Locale.GERMAN);
        assertEquals("English", res.getString("language"));
        assertEquals("base_en.properties", res.getString("base_en"));

        res = service_.getResourceBundle("NotExistingFile", Locale.ENGLISH);
        assertNull(res);
    }

    public void testMissingBundleIsLoadedOnce() {
        CountingResourceBundleService service = newCountingService();
        String name = "bundles.portal.unknown";

        assertNull(service.getResourceBundle(name, Locale.FRENCH));
        // the default language, then the asked one
        assertEquals(2, service.dbReads.get());
        assertNull(service.getResourceBundle(name, Locale.FRENCH));
        assertEquals(2, service.dbReads.get());

        // another language is another entry
        assertNull(service.getResourceBundle(name, Locale.GERMAN));
        assertEquals(4, service.dbReads.get());
        assertNull(service.getResourceBundle(name, Locale.GERMAN));
        assertNull(service.getResourceBundle(name, Locale.FRENCH));
        assertEquals(4, service.dbReads.get());
    }

    public void testChangedBundleIsSeenByEveryLanguage() throws Exception {
        CountingResourceBundleService service = newCountingService();
        String name = "bundles.portal.added";
        assertNull(service.getResourceBundle(name, Locale.ENGLISH));
        assertNull(service.getResourceBundle(name, Locale.FRENCH));

        save(service, name, Locale.ENGLISH, "language=en");
        assertEquals("en", service.getResourceBundle(name, Locale.ENGLISH).getString("language"));
        assertEquals("en", service.getResourceBundle(name, Locale.FRENCH).getString("language"));

        save(service, name, Locale.ENGLISH, "language=en-updated");
        assertEquals("en-updated", service.getResourceBundle(name, Locale.FRENCH).getString("language"));

        save(service, name, Locale.FRENCH, "language=fr");
        assertEquals("fr", service.getResourceBundle(name, Locale.FRENCH).getString("language"));

        assertEquals("en-updated", service.getResourceBundle(name, Locale.GERMAN).getString("language"));

        service.removeResourceBundleData(name + "_en");
        assertNull(service.getResourceBundle(name, Locale.ENGLISH));
        assertNull(service.getResourceBundle(name, Locale.GERMAN));
        assertEquals("fr", service.getResourceBundle(name, Locale.FRENCH).getString("language"));
        service.removeResourceBundleData(name + "_fr");
        assertNull(service.getResourceBundle(name, Locale.FRENCH));
    }

    public void testMergedBundleFollowsItsBundles() throws Exception {
        CountingResourceBundleService service = newCountingService();
        String name = "bundles.portal.merged";
        String[] names = { name, "bundles.portal.other" };

        ResourceBundle merged = service.getResourceBundle(names, Locale.ENGLISH);
        assertNotNull(merged);
        assertFalse(merged.getKeys().hasMoreElements());
        int reads = service.dbReads.get();
        assertSame(merged, service.getResourceBundle(names, Locale.ENGLISH));
        assertEquals(reads, service.dbReads.get());

        save(service, name, Locale.ENGLISH, "key=first");
        assertEquals("first", service.getResourceBundle(names, Locale.ENGLISH).getString("key"));
        save(service, name, Locale.ENGLISH, "key=second");
        assertEquals("second", service.getResourceBundle(names, Locale.ENGLISH).getString("key"));
        service.removeResourceBundleData(name + "_en");
        assertFalse(service.getResourceBundle(names, Locale.ENGLISH).containsKey("key"));
    }

    public void testMissingClasspathBundleIsLoadedOnce() {
        String developing = PropertyManager.getProperty(PropertyManager.DEVELOPING);
        try {
            PropertyManager.setProperty(PropertyManager.DEVELOPING, "false");
            CountingResourceBundleService service = newCountingService();
            String name = "bundles.portlet.unknown";

            assertNull(service.getResourceBundle(name, Locale.FRENCH));
            assertNull(service.getResourceBundle(name, Locale.FRENCH));
            // the default language, then the asked one
            assertEquals(2, service.fileReads.get());
        } finally {
            PropertyManager.setProperty(PropertyManager.DEVELOPING, developing);
        }
    }

    public void testFailedClasspathBundleIsLoadedAgain() {
        String developing = PropertyManager.getProperty(PropertyManager.DEVELOPING);
        try {
            PropertyManager.setProperty(PropertyManager.DEVELOPING, "false");
            CountingResourceBundleService service = newCountingService();
            service.fileFailure = new IllegalStateException("unreadable");

            for (int i = 0; i < 2; i++) {
                try {
                    service.getResourceBundle("bundles.portlet.broken", Locale.ENGLISH);
                    fail("The load failure is expected at each read");
                } catch (RuntimeException e) {
                    assertSame(service.fileFailure, e.getCause());
                }
            }
        } finally {
            PropertyManager.setProperty(PropertyManager.DEVELOPING, developing);
        }
    }

    public void testFailedLoadIsNotKept() throws Exception {
        CountingResourceBundleService service = newCountingService();
        String name = "bundles.portal.broken";
        save(service, name, Locale.ENGLISH, "language=en");

        service.dbFailure = new IllegalStateException("unreadable");
        assertNull(service.getResourceBundle(name, Locale.ENGLISH));
        service.dbFailure = null;
        assertEquals("en", service.getResourceBundle(name, Locale.ENGLISH).getString("language"));
    }

    public void testBundleSavedWhileLoadingIsSeen() throws Exception {
        CountingResourceBundleService service = newCountingService();
        String name = "bundles.portal.racing";
        CountDownLatch read = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        AtomicReference<ResourceBundle> loaded = new AtomicReference<>();
        Thread loading = new Thread(() -> loaded.set(service.getResourceBundle(name, Locale.FRENCH)));
        // the load stops once it has found nothing
        service.afterDbRead = id -> {
            if (Thread.currentThread() == loading && id.equals(name + "_fr")) {
                read.countDown();
                await(release);
            }
        };
        loading.start();
        await(read);
        // and ends once the save has swept the entries of the bundle
        service.cache.afterSelect = () -> {
            service.cache.afterSelect = null;
            release.countDown();
            join(loading);
        };

        save(service, name, Locale.FRENCH, "language=fr");
        release.countDown();
        join(loading);

        assertNull(loaded.get());
        assertEquals("fr", service.getResourceBundle(name, Locale.FRENCH).getString("language"));
    }

    public void testMergeLoadedWhileABundleChangesIsNotKept() throws Exception {
        CountingResourceBundleService service = newCountingService();
        String name = "bundles.portal.merging";
        String[] names = { name };
        save(service, name, Locale.ENGLISH, "key=first");
        // French has nothing of its own: its entry holds the English content
        assertEquals("first", service.getResourceBundle(name, Locale.FRENCH).getString("key"));

        CountDownLatch read = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        Thread merging = new Thread(() -> service.getResourceBundle(names, Locale.FRENCH));
        // the merge stops once it has read the former entry of the bundle
        service.afterNameRead = () -> {
            if (Thread.currentThread() == merging) {
                read.countDown();
                await(release);
            }
        };
        // it starts while the save is about to remove that entry
        service.cache.beforeRemove = key -> {
            if (key.equals(name + "_fr")) {
                service.cache.beforeRemove = null;
                merging.start();
                await(read);
            }
        };

        save(service, name, Locale.ENGLISH, "key=second");
        release.countDown();
        join(merging);

        assertEquals("second", service.getResourceBundle(names, Locale.FRENCH).getString("key"));
    }

    public void testLoadingALanguageKeepsWhatTheOthersKeep() {
        CountingResourceBundleService service = newCountingService("bundles.portal.shared");
        String name = "bundles.portal.kept";
        String[] names = { name };
        save(service, name, Locale.ENGLISH, "language=en");
        ResourceBundle entry = service.getResourceBundle(name, Locale.ENGLISH);
        ResourceBundle merged = service.getResourceBundle(names, Locale.ENGLISH);

        // the first read of a language loads its files
        ResourceBundle loaded = service.getResourceBundle("bundles.portal.shared", Locale.FRENCH);
        assertEquals("Test FR 1", loaded.getString("test1"));
        int reads = service.dbReads.get();

        assertSame(loaded, service.getResourceBundle("bundles.portal.shared", Locale.FRENCH));
        assertSame(entry, service.getResourceBundle(name, Locale.ENGLISH));
        assertSame(merged, service.getResourceBundle(names, Locale.ENGLISH));
        assertEquals(reads, service.dbReads.get());
    }

    public void testLoadOfDefaultLanguageIsSeenByTheOthers() {
        CountingResourceBundleService service = newUnstartedService("bundles.portal.shared");
        String name = "bundles.portal.shared";
        String[] names = { name };
        // read before the default language is loaded: nothing to fall back on
        assertFalse(service.getResourceBundle(name, Locale.FRENCH).containsKey("test2"));
        assertFalse(service.getResourceBundle(names, Locale.FRENCH).containsKey("test2"));

        // the first read in the default language loads it
        assertEquals("Test EN 2", service.getResourceBundle(name, Locale.ENGLISH).getString("test2"));

        assertEquals("Test EN 2", service.getResourceBundle(name, Locale.FRENCH).getString("test2"));
        assertEquals("Test EN 2", service.getResourceBundle(names, Locale.FRENCH).getString("test2"));
    }

    public void testResourceBundleServiceUpdate() throws Exception {
        // -------getResourceBundle have loaded from property file to database--------
        String bundle = "portal.locale";

        String PROPERTIES = "language=en";

        String PROPERTIES_FR = "language=fr\n" +
                               "property=property";

        String PROPERTIES_EN_UPDATE = "language=en\n" +
	                                  "property=en-property";
        // //------------create ressource bundle in database------------------
        createResourceBundle(bundle, PROPERTIES, Locale.ENGLISH);
        createResourceBundle(bundle, PROPERTIES_FR, Locale.FRENCH);

        ResourceBundle res = service_.getResourceBundle(bundle, Locale.ENGLISH);
        assertEquals("en", res.getString("language"));
        assertFalse(res.containsKey("property"));

        res = service_.getResourceBundle(bundle, Locale.FRENCH);
        assertEquals("fr", res.getString("language"));

        // --------- Update a databseRes resource bundle in database ----------------
        createResourceBundle(bundle, PROPERTIES_EN_UPDATE, Locale.ENGLISH);
        res = service_.getResourceBundle(bundle, Locale.ENGLISH);
        assertEquals("en-property", res.getString("property"));
 
        ResourceBundleData data = service_.getResourceBundleData(bundle + "_en");
        service_.removeResourceBundleData(data.getId());

        assertNull(service_.getResourceBundleData(bundle + "_en"));
    }

    private void createResourceBundle(String name, String datas, Locale locale) throws Exception {
        save(service_, name, locale, datas);
    }

    private void save(ResourceBundleService service, String name, Locale locale, String datas) {
        ResourceBundleData data = service.createResourceBundleDataInstance();
        data.setName(name);
        data.setData(datas);
        data.setLanguage(locale.getLanguage());
        if (locale.getCountry().trim().length() != 0) {
            data.setCountry(locale.getCountry());
        }
        service.saveResourceBundle(data);
    }

    /**
     * A service that has loaded the default language, as at server start
     */
    private CountingResourceBundleService newCountingService(String... initResources) {
        CountingResourceBundleService service = newUnstartedService(initResources);
        service.loadDefaultLanguage();
        return service;
    }

    private CountingResourceBundleService newUnstartedService(String... initResources) {
        PortalContainer container = PortalContainer.getInstance();
        InitParams params = new InitParams();
        params.addParam(valuesParam("classpath.resources", "bundles.portlet"));
        params.addParam(valuesParam("portal.resource.names"));
        params.addParam(valuesParam("init.resources", initResources));
        CacheService cacheService = (CacheService) container.getComponentInstanceOfType(CacheService.class);
        return new CountingResourceBundleService(container, params, cacheService, lservice_);
    }

    private static ValuesParam valuesParam(String name, String... values) {
        ValuesParam param = new ValuesParam();
        param.setName(name);
        param.setValues(new ArrayList<>(Arrays.asList(values)));
        return param;
    }

    private static void await(CountDownLatch latch) {
        try {
            assertTrue(latch.await(10, TimeUnit.SECONDS));
        } catch (InterruptedException e) {
            throw new IllegalStateException(e);
        }
    }

    private static void join(Thread thread) {
        try {
            thread.join(10000);
        } catch (InterruptedException e) {
            throw new IllegalStateException(e);
        }
        assertFalse(thread.isAlive());
    }

    /**
     * A service with a cache of its own, which counts what it reads
     */
    private static class CountingResourceBundleService extends SimpleResourceBundleService {

        private final HookedCache      cache         = new HookedCache();

        private final AtomicInteger    dbReads       = new AtomicInteger();

        private final AtomicInteger    fileReads     = new AtomicInteger();

        private volatile RuntimeException dbFailure;

        private volatile RuntimeException fileFailure;

        private volatile Consumer<String> afterDbRead   = id -> {
        };

        private volatile Runnable      afterNameRead = () -> {
        };

        private CountingResourceBundleService(PortalContainer container,
                                              InitParams params,
                                              CacheService cacheService,
                                              LocaleConfigService localeService) {
            super(container, params, cacheService, localeService);
            cache_ = cache;
        }

        private void loadDefaultLanguage() {
            loadResourcesForLocale(Locale.ENGLISH);
        }

        @Override
        public ResourceBundle getResourceBundle(String name, Locale locale, ClassLoader cl) {
            ResourceBundle bundle = super.getResourceBundle(name, locale, cl);
            afterNameRead.run();
            return bundle;
        }

        @Override
        protected ResourceBundle getResourceBundleFromDb(String id, ResourceBundle parent, Locale locale) throws Exception {
            dbReads.incrementAndGet();
            if (dbFailure != null) {
                throw dbFailure;
            }
            ResourceBundle bundle = super.getResourceBundleFromDb(id, parent, locale);
            afterDbRead.accept(id);
            return bundle;
        }

        @Override
        protected String getResourceBundleContent(String baseName,
                                                  Locale locale,
                                                  Locale defaultLocale,
                                                  ClassLoader cl) throws Exception {
            fileReads.incrementAndGet();
            if (fileFailure != null) {
                throw fileFailure;
            }
            return super.getResourceBundleContent(baseName, locale, defaultLocale, cl);
        }
    }

    private static class HookedCache extends ConcurrentFIFOExoCache<String, ResourceBundle> {

        private volatile Consumer<Serializable> beforeRemove;

        private volatile Runnable               afterSelect;

        private HookedCache() {
            super("test.ResourceBundleData", 100);
        }

        @Override
        public ResourceBundle remove(Serializable key) {
            Consumer<Serializable> hook = beforeRemove;
            if (hook != null) {
                hook.accept(key);
            }
            return super.remove(key);
        }

        @Override
        public void select(CachedObjectSelector<? super String, ? super ResourceBundle> selector) throws Exception {
            super.select(selector);
            Runnable hook = afterSelect;
            if (hook != null) {
                hook.run();
            }
        }
    }
}
