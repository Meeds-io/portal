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
package org.exoplatform.commons.cache.future;

import java.io.Serializable;

import org.exoplatform.services.cache.ExoCache;
import org.exoplatform.services.cache.RemoteChangeListener;

public class FutureExoCache<K extends Serializable, V, C> extends FutureCache<K, V, C> {

    /** . */
    private final ExoCache<K, V> cache;

    public FutureExoCache(Loader<K, V, C> loader, ExoCache<K, V> cache) {
        super(loader);

        //
        this.cache = cache;

        // A load in flight holds no entry yet, which a change of another server would
        // remove: it is forgotten instead
        cache.addRemoteChangeListener(new RemoteChangeListener<K>() {
            @Override
            public void onRemoteChange(K key) {
                removeFuture(key);
            }

            @Override
            public void onRemoteClear() {
                clearFutures();
            }
        });
    }

    @Override
    protected String getName() {
        return cache.getName();
    }

    public void clear() {
        cache.clearCache();
    }

    public void remove(K key) {
        cache.remove(key);
    }

    @Override
    public V get(K key) {
        return cache.get(key);
    }

    @Override
    public void put(K key, V entry) {
        cache.put(key, entry);
    }

    @Override
    public void putOnly(K key, V value)
    {
       cache.putLocal(key, value);
    }

    @Override
    protected void removeOnly(K key) {
        cache.removeLocal(key);
    }
}
