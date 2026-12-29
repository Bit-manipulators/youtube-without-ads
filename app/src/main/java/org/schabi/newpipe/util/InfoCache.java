/*
 * Copyright 2017 Mauricio Colli <mauriciocolli@outlook.com>
 * InfoCache.java is part of NewPipe
 *
 * License: GPL-3.0+
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with this program. If not, see <https://www.gnu.org/licenses/>.
 */

package org.schabi.newpipe.util;

import android.content.Context;
import android.content.SharedPreferences;
import android.net.Uri;
import android.util.Base64;
import android.util.Log;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.collection.LruCache;

import org.schabi.newpipe.MainActivity;
import org.schabi.newpipe.extractor.Info;
import org.schabi.newpipe.extractor.stream.Stream;
import org.schabi.newpipe.extractor.stream.StreamInfo;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.ObjectInputStream;
import java.io.ObjectOutputStream;
import java.io.Serializable;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

/**
 * Cache for extracted info objects (stream, channel, playlist, etc.).
 * <p>
 * The cache is two-tiered:
 * <ul>
 *   <li>In-memory {@link LruCache} for fast access</li>
 *   <li>Persistent disk cache via {@link SharedPreferences} so that
 *       extracted stream info survives app restarts, reducing video
 *       start-up delay on subsequent launches.</li>
 * </ul>
 */
public final class InfoCache {
    private static final String TAG = InfoCache.class.getSimpleName();
    private static final boolean DEBUG = MainActivity.DEBUG;

    private static final InfoCache INSTANCE = new InfoCache();
    /**
     * Maximum number of items kept in the in-memory LruCache.
     * Increased from 60 to 300 to keep more extracted stream info
     * ready for instant playback.
     */
    private static final int MAX_ITEMS_ON_CACHE = 300;
    /**
     * Trim the cache to this size when trimming.
     */
    private static final int TRIM_CACHE_TO = 200;

    private static final LruCache<String, CacheData> LRU_CACHE = new LruCache<>(MAX_ITEMS_ON_CACHE);

    private static final String PREF_NAME = "newpipe_info_cache";
    private static final String PREF_KEY_PREFIX = "cached_info_";
    private static final long STREAM_CACHE_MAX_TTL_MILLIS = TimeUnit.MINUTES.toMillis(15);
    private static final long URL_EXPIRE_SAFETY_MARGIN_MILLIS = TimeUnit.MINUTES.toMillis(2);

    private final ExecutorService diskExecutor = Executors.newSingleThreadExecutor();
    private SharedPreferences diskPrefs;

    private InfoCache() {
        // no instance
    }

    public static InfoCache getInstance() {
        return INSTANCE;
    }

    /**
     * Initialize the disk-backed portion of the cache. Must be called
     * once with a valid {@link Context} (e.g. from Application.onCreate
     * or the first Activity) before {@link #putInfo}/{@link #getFromKey}
     * are used.
     *
     * @param context application or activity context used to open cache preferences
     */
    public void init(@NonNull final Context context) {
        if (diskPrefs == null) {
            diskPrefs = context.getApplicationContext()
                    .getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE);
            diskExecutor.execute(this::loadDiskCacheIntoMemory);
        }
    }

    private static boolean isStreamCacheKey(@NonNull final String cacheKey) {
        final int firstColon = cacheKey.indexOf(':');
        if (firstColon <= 0) {
            return false;
        }
        final int secondColon = cacheKey.indexOf(':', firstColon + 1);
        if (secondColon <= firstColon + 1) {
            return false;
        }
        final String typePart = cacheKey.substring(firstColon + 1, secondColon);
        return String.valueOf(Type.STREAM.ordinal()).equals(typePart);
    }

    private void loadDiskCacheIntoMemory() {
        if (diskPrefs == null) {
            return;
        }
        final Map<String, ?> all = diskPrefs.getAll();
        final SharedPreferences.Editor cleanupEditor = diskPrefs.edit();
        boolean hasCleanup = false;
        int loaded = 0;
        for (final Map.Entry<String, ?> entry : all.entrySet()) {
            final String prefKey = entry.getKey();
            if (!prefKey.startsWith(PREF_KEY_PREFIX)) {
                continue;
            }
            final String cacheKey = prefKey.substring(PREF_KEY_PREFIX.length());
            // Stream URLs are IP-bound and ephemeral; purge any persisted Type.STREAM entries
            // to avoid HTTP 403 playback errors across restarts or network changes.
            if (isStreamCacheKey(cacheKey)) {
                cleanupEditor.remove(prefKey);
                hasCleanup = true;
                continue;
            }
            final Object rawValue = entry.getValue();
            if (!(rawValue instanceof String)) {
                continue;
            }
            final CacheData data = deserialize((String) rawValue);
            if (data != null && !data.isExpired()) {
                synchronized (LRU_CACHE) {
                    if (LRU_CACHE.get(cacheKey) == null) {
                        LRU_CACHE.put(cacheKey, data);
                    }
                }
                loaded++;
            } else {
                cleanupEditor.remove(prefKey);
                hasCleanup = true;
            }
        }
        if (hasCleanup) {
            cleanupEditor.apply();
        }
        if (DEBUG) {
            Log.d(TAG, "loadDiskCacheIntoMemory() loaded " + loaded + " items from disk");
        }
    }

    public enum Type {
        STREAM,
        CHANNEL,
        CHANNEL_TAB,
        COMMENTS,
        PLAYLIST,
        KIOSK,
    }

    @NonNull
    private static String keyOf(final int serviceId,
                                @NonNull final String url,
                                @NonNull final Type cacheType) {
        return serviceId + ":" + cacheType.ordinal() + ":" + url;
    }

    private static void removeStaleCache() {
        for (final Map.Entry<String, CacheData> entry : InfoCache.LRU_CACHE.snapshot().entrySet()) {
            final CacheData data = entry.getValue();
            if (data != null && data.isExpired()) {
                InfoCache.LRU_CACHE.remove(entry.getKey());
            }
        }
    }

    @Nullable
    private static Info getInfo(@NonNull final String key) {
        final CacheData data = InfoCache.LRU_CACHE.get(key);
        if (data == null) {
            return null;
        }

        if (data.isExpired()) {
            InfoCache.LRU_CACHE.remove(key);
            return null;
        }

        return data.info;
    }

    @Nullable
    public Info getFromKey(final int serviceId,
                           @NonNull final String url,
                           @NonNull final Type cacheType) {
        if (DEBUG) {
            Log.d(TAG, "getFromKey() called with: "
                    + "serviceId = [" + serviceId + "], url = [" + url + "]");
        }
        synchronized (LRU_CACHE) {
            return getInfo(keyOf(serviceId, url, cacheType));
        }
    }

    public void putInfo(final int serviceId,
                        @NonNull final String url,
                        @NonNull final Info info,
                        @NonNull final Type cacheType) {
        if (DEBUG) {
            Log.d(TAG, "putInfo() called with: info = [" + info + "]");
        }

        final long expirationMillis = computeExpirationMillis(info, cacheType);
        final CacheData data;
        synchronized (LRU_CACHE) {
            data = new CacheData(info, expirationMillis);
            LRU_CACHE.put(keyOf(serviceId, url, cacheType), data);
        }

        // Persist non-stream metadata to disk asynchronously. StreamInfo URLs are IP-bound
        // and session-bound, so persisting them across restarts causes HTTP 403 errors.
        if (diskPrefs != null && cacheType != Type.STREAM && info instanceof Serializable) {
            final String serialized = serialize(data);
            if (serialized != null) {
                final String prefKey = PREF_KEY_PREFIX + keyOf(serviceId, url, cacheType);
                diskExecutor.execute(() -> {
                    try {
                        diskPrefs.edit().putString(prefKey, serialized).apply();
                    } catch (final Exception e) {
                        if (DEBUG) {
                            Log.w(TAG, "Failed to persist cache to disk", e);
                        }
                    }
                });
            }
        }
    }

    private static long computeExpirationMillis(@NonNull final Info info,
                                                @NonNull final Type cacheType) {
        long expirationMillis = ServiceHelper.getCacheExpirationMillis(info.getServiceId());
        if (cacheType != Type.STREAM) {
            return expirationMillis;
        }
        expirationMillis = Math.min(expirationMillis, STREAM_CACHE_MAX_TTL_MILLIS);
        if (info instanceof StreamInfo) {
            final StreamInfo streamInfo = (StreamInfo) info;
            final long now = System.currentTimeMillis();
            final long earliestUrlExpiry = Math.min(
                    earliestStreamExpiryMillis(streamInfo.getAudioStreams()),
                    Math.min(
                            earliestStreamExpiryMillis(streamInfo.getVideoStreams()),
                            earliestStreamExpiryMillis(streamInfo.getVideoOnlyStreams())));
            if (earliestUrlExpiry != Long.MAX_VALUE) {
                final long remaining = earliestUrlExpiry - now - URL_EXPIRE_SAFETY_MARGIN_MILLIS;
                expirationMillis = Math.max(0L, Math.min(expirationMillis, remaining));
            }
        }
        return expirationMillis;
    }

    private static long earliestStreamExpiryMillis(@Nullable final List<? extends Stream> streams) {
        if (streams == null || streams.isEmpty()) {
            return Long.MAX_VALUE;
        }
        long earliest = Long.MAX_VALUE;
        for (final Stream stream : streams) {
            if (stream == null || !stream.isUrl()) {
                continue;
            }
            final String content = stream.getContent();
            if (content == null || !content.contains("expire=")) {
                continue;
            }
            try {
                final String expireParam = Uri.parse(content).getQueryParameter("expire");
                if (expireParam != null) {
                    final long expireMillis = Long.parseLong(expireParam) * 1000L;
                    if (expireMillis > 0 && expireMillis < earliest) {
                        earliest = expireMillis;
                    }
                }
            } catch (final Exception e) {
                if (DEBUG) {
                    Log.w(TAG, "Failed to parse stream expire parameter", e);
                }
            }
        }
        return earliest;
    }

    public void removeInfo(final int serviceId,
                           @NonNull final String url,
                           @NonNull final Type cacheType) {
        if (DEBUG) {
            Log.d(TAG, "removeInfo() called with: "
                    + "serviceId = [" + serviceId + "], url = [" + url + "]");
        }
        synchronized (LRU_CACHE) {
            LRU_CACHE.remove(keyOf(serviceId, url, cacheType));
        }

        if (diskPrefs != null) {
            final String prefKey = PREF_KEY_PREFIX + keyOf(serviceId, url, cacheType);
            diskExecutor.execute(() -> diskPrefs.edit().remove(prefKey).apply());
        }
    }

    public void clearCache() {
        if (DEBUG) {
            Log.d(TAG, "clearCache() called");
        }
        synchronized (LRU_CACHE) {
            LRU_CACHE.evictAll();
        }

        if (diskPrefs != null) {
            diskExecutor.execute(() -> {
                final SharedPreferences.Editor editor = diskPrefs.edit();
                for (final String key : diskPrefs.getAll().keySet()) {
                    if (key.startsWith(PREF_KEY_PREFIX)) {
                        editor.remove(key);
                    }
                }
                editor.apply();
            });
        }
    }

    /**
     * Evicts all in-memory {@link Type#STREAM} entries while keeping non-stream metadata
     * (channels, playlists, kiosks) intact. Stream URLs are not persisted to disk.
     */
    public void clearStreamCache() {
        if (DEBUG) {
            Log.d(TAG, "clearStreamCache() called");
        }
        synchronized (LRU_CACHE) {
            for (final Map.Entry<String, CacheData> entry : LRU_CACHE.snapshot().entrySet()) {
                if (isStreamCacheKey(entry.getKey())) {
                    LRU_CACHE.remove(entry.getKey());
                }
            }
        }
    }

    public void trimCache() {
        if (DEBUG) {
            Log.d(TAG, "trimCache() called");
        }
        synchronized (LRU_CACHE) {
            removeStaleCache();
            LRU_CACHE.trimToSize(TRIM_CACHE_TO);
        }
    }

    public long getSize() {
        synchronized (LRU_CACHE) {
            return LRU_CACHE.size();
        }
    }

    /*//////////////////////////////////////////////////////////////////////////
    // Disk serialization helpers
    //////////////////////////////////////////////////////////////////////////*/

    @Nullable
    private String serialize(@NonNull final CacheData data) {
        try {
            final ByteArrayOutputStream bos = new ByteArrayOutputStream();
            try (ObjectOutputStream oos = new ObjectOutputStream(bos)) {
                oos.writeObject(data);
            }
            return Base64.encodeToString(bos.toByteArray(), Base64.DEFAULT);
        } catch (final IOException e) {
            if (DEBUG) {
                Log.w(TAG, "serialize() failed", e);
            }
            return null;
        }
    }

    @Nullable
    private CacheData deserialize(@NonNull final String base64) {
        try {
            final byte[] bytes = Base64.decode(base64, Base64.DEFAULT);
            final ByteArrayInputStream bis = new ByteArrayInputStream(bytes);
            try (ObjectInputStream ois = new ObjectInputStream(bis)) {
                //noinspection unchecked
                return (CacheData) ois.readObject();
            }
        } catch (final Exception e) {
            if (DEBUG) {
                Log.w(TAG, "deserialize() failed", e);
            }
            return null;
        }
    }

    private static final class CacheData implements Serializable {
        private static final long serialVersionUID = 1L;

        private final long expireTimestamp;
        private final Info info;

        private CacheData(@NonNull final Info info, final long timeoutMillis) {
            this.expireTimestamp = System.currentTimeMillis() + timeoutMillis;
            this.info = info;
        }

        private boolean isExpired() {
            return System.currentTimeMillis() > expireTimestamp;
        }
    }
}
