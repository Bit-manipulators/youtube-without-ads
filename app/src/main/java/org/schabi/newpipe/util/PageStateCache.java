/*
 * SPDX-FileCopyrightText: 2026 AdFreeYT contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package org.schabi.newpipe.util;

import android.os.Parcelable;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.collection.LruCache;

import org.schabi.newpipe.extractor.InfoItem;
import org.schabi.newpipe.extractor.ListInfo;
import org.schabi.newpipe.extractor.Page;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.TimeUnit;

/**
 * Bounded in-memory cache of loaded list page snapshots (full scrolled item list,
 * pagination cursor, deduplication URLs, and RecyclerView scroll state).
 *
 * <p>Prevents list screens such as Home, Channel, Playlist, and Kiosk from reloading
 * or showing different random items when navigating away and returning.
 */
public final class PageStateCache {
    private static final int MAX_ENTRIES = 24;
    private static final long DEFAULT_TTL_MS = TimeUnit.MINUTES.toMillis(30);

    private static final PageStateCache INSTANCE = new PageStateCache();

    private final LruCache<String, PageSnapshot> cache = new LruCache<>(MAX_ENTRIES);

    private PageStateCache() {
    }

    public static PageStateCache getInstance() {
        return INSTANCE;
    }

    /**
     * Builds a stable cache key for a list page.
     *
     * @param pageType unique page type/class identifier
     * @param serviceId streaming service id
     * @param identifier page url or logical id (e.g. "home")
     * @return composite cache key, or null if {@code identifier} is blank
     */
    @Nullable
    public static String buildKey(@NonNull final String pageType,
                                  final int serviceId,
                                  @Nullable final String identifier) {
        if (identifier == null || identifier.trim().isEmpty()) {
            return null;
        }
        return pageType + "|" + serviceId + "|" + identifier.trim();
    }

    /**
     * Stores a defensive snapshot of a page's current loaded state.
     *
     * @param key cache key
     * @param info current {@link ListInfo} (page 1 metadata)
     * @param items all loaded items across scrolled pages
     * @param nextPage continuation page cursor
     * @param seenUrls optional deduplication URLs used by home/feed screens
     * @param layoutState optional RecyclerView LayoutManager saved state
     */
    public void put(@Nullable final String key,
                    @Nullable final ListInfo<?> info,
                    @Nullable final List<? extends InfoItem> items,
                    @Nullable final Page nextPage,
                    @Nullable final Set<String> seenUrls,
                    @Nullable final Parcelable layoutState) {
        if (key == null || items == null || items.isEmpty()) {
            return;
        }
        final List<InfoItem> itemsCopy = new ArrayList<>(items);
        final Set<String> seenCopy;
        if (seenUrls == null || seenUrls.isEmpty()) {
            seenCopy = Collections.emptySet();
        } else {
            synchronized (seenUrls) {
                seenCopy = new HashSet<>(seenUrls);
            }
        }
        cache.put(key, new PageSnapshot(
                info,
                itemsCopy,
                nextPage,
                seenCopy,
                layoutState,
                System.currentTimeMillis()));
    }

    /**
     * Returns a non-expired cached snapshot using the default 30-minute TTL.
     *
     * @param key cache key
     * @return snapshot or null if missing/expired
     */
    @Nullable
    public PageSnapshot get(@Nullable final String key) {
        return get(key, DEFAULT_TTL_MS);
    }

    /**
     * Returns a cached snapshot if present and newer than {@code maxAgeMs}.
     *
     * @param key cache key
     * @param maxAgeMs maximum snapshot age in milliseconds
     * @return snapshot or null if missing/expired
     */
    @Nullable
    public PageSnapshot get(@Nullable final String key, final long maxAgeMs) {
        if (key == null) {
            return null;
        }
        final PageSnapshot snapshot = cache.get(key);
        if (snapshot == null) {
            return null;
        }
        if ((System.currentTimeMillis() - snapshot.savedAtMs) > maxAgeMs) {
            cache.remove(key);
            return null;
        }
        return snapshot;
    }

    /**
     * Removes a single cached snapshot (e.g. on explicit pull-to-refresh).
     *
     * @param key cache key
     */
    public void remove(@Nullable final String key) {
        if (key != null) {
            cache.remove(key);
        }
    }

    /**
     * Clears all cached page snapshots.
     */
    public void clear() {
        cache.evictAll();
    }

    /**
     * Immutable-by-convention snapshot of a loaded list screen.
     */
    public static final class PageSnapshot {
        @Nullable
        public final ListInfo<?> info;
        @NonNull
        public final List<InfoItem> items;
        @Nullable
        public final Page nextPage;
        @NonNull
        public final Set<String> seenUrls;
        @Nullable
        public final Parcelable layoutState;
        public final long savedAtMs;

        PageSnapshot(@Nullable final ListInfo<?> info,
                     @NonNull final List<InfoItem> items,
                     @Nullable final Page nextPage,
                     @NonNull final Set<String> seenUrls,
                     @Nullable final Parcelable layoutState,
                     final long savedAtMs) {
            this.info = info;
            this.items = items;
            this.nextPage = nextPage;
            this.seenUrls = seenUrls;
            this.layoutState = layoutState;
            this.savedAtMs = savedAtMs;
        }
    }
}
