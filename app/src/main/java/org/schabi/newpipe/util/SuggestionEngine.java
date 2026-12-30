/*
 * SPDX-FileCopyrightText: 2026 AdFreeYT contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package org.schabi.newpipe.util;

import android.content.Context;
import android.content.SharedPreferences;
import android.util.Log;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import org.schabi.newpipe.App;
import org.schabi.newpipe.NewPipeDatabase;
import org.schabi.newpipe.database.AppDatabase;
import org.schabi.newpipe.database.feed.model.FeedGroupEntity;
import org.schabi.newpipe.database.stream.StreamStatisticsEntry;
import org.schabi.newpipe.database.stream.StreamWithState;
import org.schabi.newpipe.database.stream.model.StreamEntity;
import org.schabi.newpipe.database.subscription.SubscriptionEntity;
import org.schabi.newpipe.extractor.InfoItem;
import org.schabi.newpipe.extractor.ListExtractor;
import org.schabi.newpipe.extractor.Page;
import org.schabi.newpipe.extractor.kiosk.KioskInfo;
import org.schabi.newpipe.extractor.localization.DateWrapper;
import org.schabi.newpipe.extractor.search.SearchInfo;
import org.schabi.newpipe.extractor.stream.StreamInfo;
import org.schabi.newpipe.extractor.stream.StreamInfoItem;
import org.schabi.newpipe.extractor.stream.StreamType;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.ObjectInputStream;
import java.io.ObjectOutputStream;
import java.time.Duration;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.TimeUnit;

import io.reactivex.rxjava3.core.Single;
import io.reactivex.rxjava3.schedulers.Schedulers;

/**
 * Local, zero-tracking home feed and recommendation engine.
 *
 * <p>Combines multiple candidate sources per service:
 * <ul>
 *     <li>Actual unwatched videos synced from subscribed channels (local Room DB)</li>
 *     <li>Related videos from recently watched streams</li>
 *     <li>Parallel weighted search topics with clean first-page continuation pagination</li>
 *     <li>Curated discovery topics for variety</li>
 *     <li>Non-live trending kiosk items (fetched in parallel on home load)</li>
 * </ul>
 *
 * <p>Applies channel affinity & keyword-overlap scoring, near-duplicate title suppression,
 * persistent user feedback ("Not interested" / "Don't recommend channel"), channel diversity
 * caps, watched-video filtering, and a cold-start disk snapshot fallback.
 */
public final class SuggestionEngine {
    private static final String TAG = "SuggestionEngine";

    private static final String FEED_PREFS_NAME = "feed_engine_prefs";
    private static final String KEY_BLOCKED_URLS = "blocked_urls";
    private static final String KEY_BLOCKED_CHANNELS = "blocked_channels";
    private static final int MAX_BLOCKED_URLS = 500;
    private static final int MAX_BLOCKED_CHANNELS = 200;

    private static final int MAX_BUFFER_SIZE = 120;
    private static final int MAX_TOPIC_PAGES = 100;
    private static final int MAX_PARALLEL_ROUNDS = 2;
    private static final int MAX_ITEMS_PER_CHANNEL = 2;
    private static final int MAX_DISK_HOME_ITEMS = 30;
    private static final int DEFAULT_HISTORY_STAT_LIMIT = 40;
    private static final int DEFAULT_SEARCH_HISTORY_LIMIT = 20;
    private static final int DEFAULT_WATCHED_URL_LIMIT = 250;
    private static final int DEFAULT_LOCAL_SUB_FEED_LIMIT = 30;
    private static final int MIN_BATCH_TARGET = 8;
    private static final long PROFILE_CACHE_TTL_MS = 5 * 60 * 1000L;
    private static final long REQUEST_TIMEOUT_SECONDS = 8L;
    private static final double NEAR_DUP_JACCARD_THRESHOLD = 0.72;

    private static final String[] QUERY_MODIFIERS = {
        "new", "best", "latest", "top", "documentary", "explained", "highlights"
    };

    private static final ConcurrentHashMap<Integer, ServiceFeedState> SERVICE_STATES =
            new ConcurrentHashMap<>();
    private static final ExecutorService DISK_EXECUTOR = Executors.newSingleThreadExecutor();
    private static final Object FEEDBACK_LOCK = new Object();
    private static boolean feedbackLoaded = false;
    private static final Set<String> BLOCKED_URLS = new LinkedHashSet<>();
    private static final Set<String> BLOCKED_CHANNELS = new LinkedHashSet<>();

    /**
     * Curated discovery topics to keep the feed fresh and avoid echo chambers.
     */
    private static final String[] DISCOVERY_TOPICS = {
        "Documentary",
        "Science",
        "Technology",
        "Nature 4K",
        "Gaming",
        "Animation",
        "Space Exploration",
        "World History",
        "Travel Documentary",
        "DIY Engineering",
        "Cooking Street Food",
        "Wildlife",
        "Interesting Facts",
        "Short Film",
        "Physics Experiments",
        "Deep Ocean",
        "Architecture Design"
    };

    private static final Set<String> STOP_WORDS = new HashSet<>(Arrays.asList(
            "the", "and", "for", "with", "that", "this", "from", "your", "about", "what",
            "when", "where", "which", "how", "why", "who", "into", "over", "under", "more",
            "most", "some", "very", "just", "like", "have", "has", "had", "was", "were",
            "are", "not", "but", "can", "will", "out", "all", "new", "best", "top", "full",
            "official", "video", "audio", "music", "song", "lyrics", "lyric", "shorts",
            "short", "viral", "trending", "episode", "part", "watch", "explained", "review",
            "hindi", "english", "tamil", "telugu", "hd", "4k", "uhd", "ft", "feat", "vs",
            "live", "stream", "2024", "2025", "2026", "2027"
    ));

    /**
     * Candidate origin used to weight items during ranking.
     */
    public enum SourceType {
        RELATED(1.4),
        SUBSCRIPTION(1.3),
        HISTORY(1.2),
        DISCOVERY(0.9),
        TRENDING(0.85);

        private final double weight;

        SourceType(final double weight) {
            this.weight = weight;
        }

        public double getWeight() {
            return weight;
        }
    }

    private static final class WeightedTopic {
        final String query;
        final double weight;
        final SourceType sourceType;

        WeightedTopic(final String query, final double weight, final SourceType sourceType) {
            this.query = query;
            this.weight = Math.max(0.1, weight);
            this.sourceType = sourceType;
        }
    }

    private static final class ScoredItem {
        final StreamInfoItem item;
        final double score;
        final Set<String> titleTokens;

        ScoredItem(final StreamInfoItem item,
                   final double score,
                   final Set<String> titleTokens) {
            this.item = item;
            this.score = score;
            this.titleTokens = titleTokens;
        }
    }

    private static final class InterestProfile {
        final List<WeightedTopic> historyTopics;
        final List<WeightedTopic> subscriptionTopics;
        final List<StreamInfoItem> localSubFeedItems;
        final List<String> seedStreamUrls;
        final Set<String> watchedUrls;
        final Map<String, Double> channelAffinity;
        final Set<String> interestKeywords;

        InterestProfile(final List<WeightedTopic> historyTopics,
                        final List<WeightedTopic> subscriptionTopics,
                        final List<StreamInfoItem> localSubFeedItems,
                        final List<String> seedStreamUrls,
                        final Set<String> watchedUrls,
                        final Map<String, Double> channelAffinity,
                        final Set<String> interestKeywords) {
            this.historyTopics = historyTopics;
            this.subscriptionTopics = subscriptionTopics;
            this.localSubFeedItems = localSubFeedItems;
            this.seedStreamUrls = seedStreamUrls;
            this.watchedUrls = watchedUrls;
            this.channelAffinity = channelAffinity;
            this.interestKeywords = interestKeywords;
        }

        static InterestProfile empty() {
            return new InterestProfile(
                    Collections.emptyList(),
                    Collections.emptyList(),
                    Collections.emptyList(),
                    Collections.emptyList(),
                    Collections.emptySet(),
                    Collections.emptyMap(),
                    Collections.emptySet());
        }
    }

    private static final class ServiceFeedState {
        final Object lock = new Object();
        final LinkedHashMap<String, StreamInfoItem> buffer = new LinkedHashMap<>();
        final Set<String> usedTopics = new HashSet<>();
        final Set<String> exhaustedTopics = new HashSet<>();
        final Map<String, Page> topicNextPages = new HashMap<>();
        final Set<String> usedSeedStreamUrls = new HashSet<>();
        final Set<String> failedSeedUrls = new HashSet<>();
        int modifierIndex = 0;
        List<StreamInfoItem> lastHomeItems = Collections.emptyList();
        InterestProfile cachedProfile = null;
        long cachedProfileTimestampMs = 0L;

        void resetForRefresh() {
            synchronized (lock) {
                buffer.clear();
                cachedProfile = null;
                cachedProfileTimestampMs = 0L;
                usedSeedStreamUrls.clear();
                failedSeedUrls.clear();
                exhaustedTopics.clear();
                // Keep topicNextPages so repeated refreshes advance to fresh continuation pages.
            }
        }
    }

    private static ServiceFeedState stateFor(final int serviceId) {
        return SERVICE_STATES.computeIfAbsent(serviceId, id -> new ServiceFeedState());
    }

    private SuggestionEngine() {
    }

    /*//////////////////////////////////////////////////////////////////////////
    // User Feedback ("Not interested" / "Don't recommend channel")
    //////////////////////////////////////////////////////////////////////////*/

    private static void ensureFeedbackLoaded() {
        synchronized (FEEDBACK_LOCK) {
            if (feedbackLoaded) {
                return;
            }
            feedbackLoaded = true;
            try {
                final App app = App.getInstance();
                if (app == null) {
                    return;
                }
                final SharedPreferences prefs =
                        app.getSharedPreferences(FEED_PREFS_NAME, Context.MODE_PRIVATE);
                final Set<String> urls = prefs.getStringSet(KEY_BLOCKED_URLS, null);
                if (urls != null) {
                    BLOCKED_URLS.addAll(urls);
                }
                final Set<String> channels = prefs.getStringSet(KEY_BLOCKED_CHANNELS, null);
                if (channels != null) {
                    BLOCKED_CHANNELS.addAll(channels);
                }
            } catch (final Exception e) {
                safeLogWarn("Could not load feed feedback prefs", e);
            }
        }
    }

    private static void persistFeedbackLocked() {
        try {
            final App app = App.getInstance();
            if (app == null) {
                return;
            }
            final Set<String> urlsCopy = new HashSet<>(BLOCKED_URLS);
            final Set<String> channelsCopy = new HashSet<>(BLOCKED_CHANNELS);
            app.getSharedPreferences(FEED_PREFS_NAME, Context.MODE_PRIVATE)
                    .edit()
                    .putStringSet(KEY_BLOCKED_URLS, urlsCopy)
                    .putStringSet(KEY_BLOCKED_CHANNELS, channelsCopy)
                    .apply();
        } catch (final Exception e) {
            safeLogWarn("Could not persist feed feedback prefs", e);
        }
    }

    private static void trimSet(final Set<String> set, final int maxSize) {
        final Iterator<String> it = set.iterator();
        while (set.size() > maxSize && it.hasNext()) {
            it.next();
            it.remove();
        }
    }

    /**
     * Permanently hides a video URL from Home/recommendation feeds.
     *
     * @param url video URL
     */
    public static void markNotInterested(@Nullable final String url) {
        if (isBlank(url)) {
            return;
        }
        final String clean = normalizeUrl(url);
        ensureFeedbackLoaded();
        synchronized (FEEDBACK_LOCK) {
            BLOCKED_URLS.add(clean);
            trimSet(BLOCKED_URLS, MAX_BLOCKED_URLS);
            persistFeedbackLocked();
        }
        for (final ServiceFeedState state : SERVICE_STATES.values()) {
            synchronized (state.lock) {
                state.buffer.remove(clean);
            }
        }
    }

    /**
     * Permanently suppresses recommendations from a channel.
     *
     * @param item stream item belonging to the channel to block
     */
    public static void blockChannel(@Nullable final StreamInfoItem item) {
        if (item == null) {
            return;
        }
        final String key = getChannelKey(item);
        if (key.isEmpty()) {
            return;
        }
        ensureFeedbackLoaded();
        synchronized (FEEDBACK_LOCK) {
            BLOCKED_CHANNELS.add(key);
            trimSet(BLOCKED_CHANNELS, MAX_BLOCKED_CHANNELS);
            persistFeedbackLocked();
        }
        for (final ServiceFeedState state : SERVICE_STATES.values()) {
            synchronized (state.lock) {
                state.buffer.entrySet().removeIf(
                        e -> key.equals(getChannelKey(e.getValue())));
            }
        }
    }

    public static Set<String> getBlockedUrlsSnapshot() {
        ensureFeedbackLoaded();
        synchronized (FEEDBACK_LOCK) {
            return BLOCKED_URLS.isEmpty() ? Collections.emptySet() : new HashSet<>(BLOCKED_URLS);
        }
    }

    public static Set<String> getBlockedChannelsSnapshot() {
        ensureFeedbackLoaded();
        synchronized (FEEDBACK_LOCK) {
            return BLOCKED_CHANNELS.isEmpty()
                    ? Collections.emptySet() : new HashSet<>(BLOCKED_CHANNELS);
        }
    }

    public static void clearFeedback() {
        ensureFeedbackLoaded();
        synchronized (FEEDBACK_LOCK) {
            BLOCKED_URLS.clear();
            BLOCKED_CHANNELS.clear();
            persistFeedbackLocked();
        }
    }

    /**
     * Checks whether a stream matches the user's blocked channel key.
     *
     * @param item candidate stream
     * @param channelKey normalized channel key from {@link #getChannelKey(StreamInfoItem)}
     * @return true if both match
     */
    public static boolean isSameChannel(@Nullable final StreamInfoItem item,
                                        @Nullable final String channelKey) {
        return item != null && !isBlank(channelKey) && channelKey.equals(getChannelKey(item));
    }

    /**
     * Resets cached interest profile, buffer, and seed rotation for a service.
     *
     * @param serviceId streaming service identifier
     */
    public static void resetSession(final int serviceId) {
        final ServiceFeedState state = SERVICE_STATES.get(serviceId);
        if (state != null) {
            state.resetForRefresh();
        }
    }

    private static boolean isBlank(@Nullable final String value) {
        return value == null || value.trim().isEmpty();
    }

    private static String normalizeUrl(@Nullable final String url) {
        return url == null ? "" : url.trim();
    }

    private static void safeLogWarn(final String message, final Throwable throwable) {
        try {
            Log.w(TAG, message, throwable);
        } catch (final RuntimeException ignored) {
            // Avoid failing pure JVM unit tests where android.util.Log is not mocked.
        }
    }

    /*//////////////////////////////////////////////////////////////////////////
    // Cold-Start Disk Snapshot
    //////////////////////////////////////////////////////////////////////////*/

    @Nullable
    private static File getDiskCacheFile(final int serviceId) {
        try {
            final App app = App.getInstance();
            if (app == null || app.getCacheDir() == null) {
                return null;
            }
            return new File(app.getCacheDir(), "home_feed_cache_" + serviceId + ".ser");
        } catch (final Exception ignored) {
            return null;
        }
    }

    private static void saveHomeSnapshotToDisk(final int serviceId,
                                               final List<StreamInfoItem> items) {
        if (items == null || items.isEmpty()) {
            return;
        }
        final int count = Math.min(MAX_DISK_HOME_ITEMS, items.size());
        final ArrayList<StreamInfoItem> snapshot = new ArrayList<>(items.subList(0, count));
        DISK_EXECUTOR.execute(() -> {
            final File file = getDiskCacheFile(serviceId);
            if (file == null) {
                return;
            }
            try (ObjectOutputStream oos = new ObjectOutputStream(new FileOutputStream(file))) {
                oos.writeObject(snapshot);
            } catch (final Exception e) {
                safeLogWarn("Could not persist home feed snapshot", e);
                // Remove corrupt/partial file.
                try {
                    file.delete();
                } catch (final Exception ignored) {
                }
            }
        });
    }

    @SuppressWarnings("unchecked")
    private static List<StreamInfoItem> loadHomeSnapshotFromDisk(final int serviceId) {
        final File file = getDiskCacheFile(serviceId);
        if (file == null || !file.exists()) {
            return Collections.emptyList();
        }
        try (ObjectInputStream ois = new ObjectInputStream(new FileInputStream(file))) {
            final Object obj = ois.readObject();
            if (obj instanceof List) {
                final List<StreamInfoItem> loaded = (List<StreamInfoItem>) obj;
                final Set<String> blockedUrls = getBlockedUrlsSnapshot();
                final Set<String> blockedChannels = getBlockedChannelsSnapshot();
                final List<StreamInfoItem> clean = new ArrayList<>(loaded.size());
                for (final StreamInfoItem item : loaded) {
                    if (item == null || isBlank(item.getUrl()) || isLiveStreamItem(item)) {
                        continue;
                    }
                    if (blockedUrls.contains(normalizeUrl(item.getUrl()))
                            || blockedChannels.contains(getChannelKey(item))) {
                        continue;
                    }
                    clean.add(item);
                }
                return clean;
            }
        } catch (final Exception e) {
            safeLogWarn("Could not read home feed snapshot", e);
            try {
                file.delete();
            } catch (final Exception ignored) {
            }
        }
        return Collections.emptyList();
    }

    /*//////////////////////////////////////////////////////////////////////////
    // Filtering & Keyword Extraction
    //////////////////////////////////////////////////////////////////////////*/

    /**
     * Determines whether a given StreamInfoItem is a live stream or ended live stream.
     *
     * @param item the item to check
     * @return true if the item is a live stream
     */
    public static boolean isLiveStreamItem(@Nullable final StreamInfoItem item) {
        if (item == null) {
            return false;
        }
        try {
            final StreamType streamType = item.getStreamType();
            if (streamType != null) {
                if (StreamTypeUtil.isLiveStream(streamType)
                        || streamType == StreamType.LIVE_STREAM
                        || streamType == StreamType.AUDIO_LIVE_STREAM
                        || streamType == StreamType.POST_LIVE_STREAM) {
                    return true;
                }
            }

            if (item.getDuration() == 0L) {
                return true;
            }

            final String name = item.getName();
            if (!isBlank(name)) {
                final String lower = name.toLowerCase(Locale.ROOT);
                if (lower.contains("livestream")
                        || lower.contains("live stream")
                        || lower.contains("[live]")
                        || lower.contains("(live)")
                        || lower.contains("🔴")
                        || name.contains("सीधा LIVE")
                        || name.contains("LIVE|")) {
                    return true;
                }
            }

            return false;
        } catch (final Exception e) {
            return false;
        }
    }

    /**
     * Filters out all live stream items from the provided list.
     *
     * @param items original stream items
     * @return non-live stream items
     */
    @NonNull
    public static List<StreamInfoItem> filterLiveStreams(@Nullable final List<StreamInfoItem> items) {
        if (items == null || items.isEmpty()) {
            return Collections.emptyList();
        }

        final List<StreamInfoItem> filtered = new ArrayList<>(items.size());
        for (final StreamInfoItem item : items) {
            if (item != null && !isLiveStreamItem(item)) {
                filtered.add(item);
            }
        }
        return filtered;
    }

    /**
     * Extracts a compact, Unicode-safe search query of 2–3 meaningful keywords from a video title.
     *
     * @param title raw video title
     * @return compact topic query, or empty string if no meaningful keywords remain
     */
    @NonNull
    public static String extractTopicKeywords(@Nullable final String title) {
        if (isBlank(title)) {
            return "";
        }

        final String[] tokens = title.split("[^\\p{L}\\p{M}\\p{N}]+");
        final List<String> keywords = new ArrayList<>(3);
        final Set<String> seenLower = new HashSet<>();

        for (final String raw : tokens) {
            if (raw.length() < 3 || raw.matches("\\p{N}+")) {
                continue;
            }
            final String lower = raw.toLowerCase(Locale.ROOT);
            if (STOP_WORDS.contains(lower) || !seenLower.add(lower)) {
                continue;
            }
            keywords.add(raw);
            if (keywords.size() >= 3) {
                break;
            }
        }

        if (keywords.isEmpty()) {
            return "";
        }
        return String.join(" ", keywords);
    }

    private static Set<String> tokenizeTitle(@Nullable final String title) {
        if (isBlank(title)) {
            return Collections.emptySet();
        }
        final String[] tokens = title.split("[^\\p{L}\\p{M}\\p{N}]+");
        final Set<String> result = new HashSet<>();
        for (final String raw : tokens) {
            if (raw.length() < 3 || raw.matches("\\p{N}+")) {
                continue;
            }
            final String lower = raw.toLowerCase(Locale.ROOT);
            if (!STOP_WORDS.contains(lower)) {
                result.add(lower);
            }
        }
        return result;
    }

    private static double jaccardSimilarity(final Set<String> a, final Set<String> b) {
        if (a.size() < 3 || b.size() < 3) {
            return 0.0;
        }
        int intersection = 0;
        final Set<String> smaller = a.size() <= b.size() ? a : b;
        final Set<String> larger = a.size() <= b.size() ? b : a;
        for (final String token : smaller) {
            if (larger.contains(token)) {
                intersection++;
            }
        }
        final int union = a.size() + b.size() - intersection;
        return union <= 0 ? 0.0 : ((double) intersection) / union;
    }

    /*//////////////////////////////////////////////////////////////////////////
    // Local Interest Profile (with Real Subscription Feed DB Integration)
    //////////////////////////////////////////////////////////////////////////*/

    private static InterestProfile getInterestProfile(final int serviceId,
                                                      final ServiceFeedState state) {
        final long now = System.currentTimeMillis();
        synchronized (state.lock) {
            if (state.cachedProfile != null
                    && (now - state.cachedProfileTimestampMs) < PROFILE_CACHE_TTL_MS) {
                return state.cachedProfile;
            }
        }

        final InterestProfile fresh = loadInterestProfileFromDb(serviceId);
        synchronized (state.lock) {
            state.cachedProfile = fresh;
            state.cachedProfileTimestampMs = System.currentTimeMillis();
        }
        return fresh;
    }

    private static InterestProfile loadInterestProfileFromDb(final int serviceId) {
        final Map<String, WeightedTopic> historyMap = new LinkedHashMap<>();
        final Map<String, WeightedTopic> subMap = new LinkedHashMap<>();
        final List<StreamInfoItem> localSubItems = new ArrayList<>();
        final List<String> seedUrls = new ArrayList<>();
        final Set<String> watchedUrls = new HashSet<>();
        final Map<String, Double> channelAffinity = new HashMap<>();
        final Set<String> interestKeywords = new HashSet<>();

        try {
            final App app = App.getInstance();
            if (app == null) {
                return InterestProfile.empty();
            }
            final AppDatabase db = NewPipeDatabase.getInstance(app);

            // 1. Recent watched URLs for cross-session deduplication (bounded).
            final List<String> recentUrls = db.streamHistoryDAO()
                    .getRecentWatchedUrls(DEFAULT_WATCHED_URL_LIMIT)
                    .firstElement()
                    .onErrorReturnItem(Collections.emptyList())
                    .blockingGet();
            if (recentUrls != null) {
                for (final String url : recentUrls) {
                    if (!isBlank(url)) {
                        watchedUrls.add(normalizeUrl(url));
                    }
                }
            }

            // 2. Search history (bounded, recency-weighted).
            final List<String> searches = db.searchHistoryDAO()
                    .getUniqueEntries(DEFAULT_SEARCH_HISTORY_LIMIT)
                    .firstElement()
                    .onErrorReturnItem(Collections.emptyList())
                    .blockingGet();
            if (searches != null) {
                for (int i = 0; i < searches.size(); i++) {
                    final String s = searches.get(i);
                    if (!isBlank(s)) {
                        final String clean = s.trim();
                        final double recencyWeight = Math.max(0.6, 2.2 - (i * 0.08));
                        putWeightedTopic(historyMap, clean, recencyWeight, SourceType.HISTORY);
                        interestKeywords.addAll(tokenizeTitle(clean));
                    }
                }
            }

            // 3. Engagement-scored watch history statistics (bounded).
            final List<StreamStatisticsEntry> stats = db.streamHistoryDAO()
                    .getRecentStatistics(DEFAULT_HISTORY_STAT_LIMIT)
                    .firstElement()
                    .onErrorReturnItem(Collections.emptyList())
                    .blockingGet();
            if (stats != null) {
                final OffsetDateTime now = OffsetDateTime.now();
                for (final StreamStatisticsEntry entry : stats) {
                    if (entry == null || entry.getStreamEntity() == null) {
                        continue;
                    }
                    final StreamEntity stream = entry.getStreamEntity();
                    if (stream.getServiceId() != serviceId) {
                        continue;
                    }

                    final double engagement = computeEngagementScore(entry, now);
                    final String streamUrl = normalizeUrl(stream.getUrl());
                    if (!streamUrl.isEmpty() && seedUrls.size() < 12) {
                        seedUrls.add(streamUrl);
                    }

                    final String chUrl = normalizeUrl(stream.getUploaderUrl()).toLowerCase(Locale.ROOT);
                    final String chName = normalizeUrl(stream.getUploader()).toLowerCase(Locale.ROOT);
                    if (!chUrl.isEmpty()) {
                        channelAffinity.merge(chUrl, engagement, Double::sum);
                    }
                    if (!chName.isEmpty()) {
                        channelAffinity.merge(chName, engagement, Double::sum);
                        putWeightedTopic(
                                historyMap,
                                stream.getUploader().trim(),
                                engagement,
                                SourceType.HISTORY);
                    }

                    final String keywordTopic = extractTopicKeywords(stream.getTitle());
                    if (!keywordTopic.isEmpty()) {
                        putWeightedTopic(
                                historyMap,
                                keywordTopic,
                                engagement * 0.9,
                                SourceType.HISTORY);
                        interestKeywords.addAll(tokenizeTitle(keywordTopic));
                    }
                }
            }

            // 4. Actual unwatched videos from local synced subscriptions feed (zero network!).
            try {
                final List<StreamWithState> feedRows = db.feedDAO()
                        .getStreams(FeedGroupEntity.GROUP_ALL_ID, false, true, null)
                        .onErrorReturnItem(Collections.emptyList())
                        .blockingGet();
                if (feedRows != null) {
                    for (final StreamWithState row : feedRows) {
                        if (localSubItems.size() >= DEFAULT_LOCAL_SUB_FEED_LIMIT) {
                            break;
                        }
                        if (row == null || row.getStream() == null) {
                            continue;
                        }
                        final StreamEntity s = row.getStream();
                        if (s.getServiceId() != serviceId) {
                            continue;
                        }
                        final StreamInfoItem item = s.toStreamInfoItem();
                        if (!isBlank(item.getUrl()) && !isLiveStreamItem(item)) {
                            localSubItems.add(item);
                        }
                    }
                }
            } catch (final Exception e) {
                safeLogWarn("Could not read local subscription feed", e);
            }

            // 5. Subscription names as fallback discovery topics.
            final List<SubscriptionEntity> subscriptions = db.subscriptionDAO()
                    .listByService(serviceId)
                    .firstElement()
                    .onErrorReturnItem(Collections.emptyList())
                    .blockingGet();
            if (subscriptions != null && !subscriptions.isEmpty()) {
                final List<SubscriptionEntity> copy = new ArrayList<>(subscriptions);
                Collections.shuffle(copy);
                final int maxSubs = Math.min(20, copy.size());
                for (int i = 0; i < maxSubs; i++) {
                    final SubscriptionEntity sub = copy.get(i);
                    if (sub != null && !isBlank(sub.getName())) {
                        putWeightedTopic(
                                subMap,
                                sub.getName().trim(),
                                1.0,
                                SourceType.SUBSCRIPTION);
                    }
                }
            }
        } catch (final Exception e) {
            safeLogWarn("Could not load interest profile for suggestions", e);
        }

        return new InterestProfile(
                new ArrayList<>(historyMap.values()),
                new ArrayList<>(subMap.values()),
                localSubItems,
                seedUrls,
                watchedUrls,
                channelAffinity,
                interestKeywords);
    }

    private static double computeEngagementScore(final StreamStatisticsEntry entry,
                                                 final OffsetDateTime now) {
        final double repeatScore = Math.min(3.0, 1.0 + Math.log1p(Math.max(0L, entry.getWatchCount())));

        double completionBoost = 1.0;
        final long durationSec = entry.getStreamEntity().getDuration();
        if (durationSec > 0 && entry.getProgressMillis() > 0) {
            final double ratio = Math.min(1.0, entry.getProgressMillis() / (durationSec * 1000.0));
            completionBoost = 0.7 + (0.6 * ratio);
        }

        double recencyFactor = 1.0;
        final OffsetDateTime latest = entry.getLatestAccessDate();
        if (latest != null) {
            try {
                final long daysAgo = Math.max(0L, Duration.between(latest, now).toDays());
                recencyFactor = 1.0 / (1.0 + (daysAgo / 14.0));
            } catch (final Exception ignored) {
                recencyFactor = 0.8;
            }
        }

        return Math.max(0.25, repeatScore * completionBoost * (0.4 + 0.6 * recencyFactor));
    }

    private static void putWeightedTopic(final Map<String, WeightedTopic> map,
                                         final String query,
                                         final double weight,
                                         final SourceType sourceType) {
        final String key = query.toLowerCase(Locale.ROOT);
        final WeightedTopic existing = map.get(key);
        if (existing != null) {
            map.put(key, new WeightedTopic(existing.query, existing.weight + weight, sourceType));
        } else {
            map.put(key, new WeightedTopic(query, weight, sourceType));
        }
    }

    public static List<String> getUserInterestQueries() {
        final InterestProfile profile = loadInterestProfileFromDb(0);
        final List<String> queries = new ArrayList<>();
        for (final WeightedTopic topic : profile.historyTopics) {
            queries.add(topic.query);
        }
        return queries;
    }

    public static String getNextSuggestionTopic() {
        final ServiceFeedState state = stateFor(0);
        final InterestProfile profile = getInterestProfile(0, state);
        return pickNextTopic(state, profile, Collections.emptySet()).query;
    }

    private static WeightedTopic pickNextTopic(final ServiceFeedState state,
                                               final InterestProfile profile,
                                               final Set<String> attemptedTopics) {
        final List<WeightedTopic> discoveryTopics = new ArrayList<>(DISCOVERY_TOPICS.length);
        for (final String topic : DISCOVERY_TOPICS) {
            discoveryTopics.add(new WeightedTopic(topic, 1.0, SourceType.DISCOVERY));
        }

        synchronized (state.lock) {
            List<WeightedTopic> unusedHistory =
                    filterUnusedTopics(state, profile.historyTopics, attemptedTopics, true);
            List<WeightedTopic> unusedSubs =
                    filterUnusedTopics(state, profile.subscriptionTopics, attemptedTopics, true);
            List<WeightedTopic> unusedDiscovery =
                    filterUnusedTopics(state, discoveryTopics, attemptedTopics, true);

            if (unusedHistory.isEmpty() && unusedSubs.isEmpty() && unusedDiscovery.isEmpty()) {
                state.usedTopics.clear();
                unusedHistory =
                        filterUnusedTopics(state, profile.historyTopics, attemptedTopics, false);
                unusedSubs =
                        filterUnusedTopics(state, profile.subscriptionTopics, attemptedTopics, false);
                unusedDiscovery =
                        filterUnusedTopics(state, discoveryTopics, attemptedTopics, false);
            }

            final int roll = ThreadLocalRandom.current().nextInt(100);
            final List<WeightedTopic> chosenPool;
            if (!unusedHistory.isEmpty() && roll < 55) {
                chosenPool = unusedHistory;
            } else if (!unusedSubs.isEmpty() && roll < 78) {
                chosenPool = unusedSubs;
            } else if (!unusedDiscovery.isEmpty()) {
                chosenPool = unusedDiscovery;
            } else if (!unusedHistory.isEmpty()) {
                chosenPool = unusedHistory;
            } else if (!unusedSubs.isEmpty()) {
                chosenPool = unusedSubs;
            } else {
                final int idx = ThreadLocalRandom.current().nextInt(DISCOVERY_TOPICS.length);
                return new WeightedTopic(DISCOVERY_TOPICS[idx], 1.0, SourceType.DISCOVERY);
            }

            final WeightedTopic selected = pickWeighted(chosenPool);
            state.usedTopics.add(selected.query.toLowerCase(Locale.ROOT));
            return selected;
        }
    }

    private static List<WeightedTopic> filterUnusedTopics(final ServiceFeedState state,
                                                          final List<WeightedTopic> source,
                                                          final Set<String> attemptedTopics,
                                                          final boolean excludeUsed) {
        final List<WeightedTopic> filtered = new ArrayList<>();
        final Set<String> seenKeys = new HashSet<>();
        for (final WeightedTopic topic : source) {
            if (topic == null || isBlank(topic.query)) {
                continue;
            }
            final String key = topic.query.toLowerCase(Locale.ROOT);
            if (attemptedTopics.contains(key)) {
                continue;
            }
            if (excludeUsed && state.usedTopics.contains(key)) {
                continue;
            }
            if (seenKeys.add(key)) {
                filtered.add(topic);
            }
        }
        return filtered;
    }

    private static WeightedTopic pickWeighted(final List<WeightedTopic> pool) {
        double totalWeight = 0.0;
        for (final WeightedTopic topic : pool) {
            totalWeight += topic.weight;
        }
        if (totalWeight <= 0.0) {
            return pool.get(ThreadLocalRandom.current().nextInt(pool.size()));
        }
        double target = ThreadLocalRandom.current().nextDouble(totalWeight);
        for (final WeightedTopic topic : pool) {
            target -= topic.weight;
            if (target <= 0.0) {
                return topic;
            }
        }
        return pool.get(pool.size() - 1);
    }

    private static String pickNextSeedUrl(final ServiceFeedState state,
                                          final InterestProfile profile) {
        if (profile.seedStreamUrls.isEmpty()) {
            return null;
        }
        synchronized (state.lock) {
            for (final String url : profile.seedStreamUrls) {
                if (!state.usedSeedStreamUrls.contains(url)
                        && !state.failedSeedUrls.contains(url)) {
                    state.usedSeedStreamUrls.add(url);
                    return url;
                }
            }
            state.usedSeedStreamUrls.clear();
            for (final String url : profile.seedStreamUrls) {
                if (!state.failedSeedUrls.contains(url)) {
                    state.usedSeedStreamUrls.add(url);
                    return url;
                }
            }
            return null;
        }
    }

    private static List<StreamInfoItem> extractPlayableVideos(@Nullable final List<InfoItem> items) {
        final List<StreamInfoItem> candidates = new ArrayList<>();
        if (items != null) {
            for (final InfoItem item : items) {
                if (item instanceof StreamInfoItem) {
                    final StreamInfoItem streamItem = (StreamInfoItem) item;
                    if (!isBlank(streamItem.getUrl()) && !isLiveStreamItem(streamItem)) {
                        candidates.add(streamItem);
                    }
                }
            }
        }
        return candidates;
    }

    private static void updateTopicNextPage(final ServiceFeedState state,
                                            final String topic,
                                            @Nullable final Page nextPage) {
        final String key = topic.toLowerCase(Locale.ROOT);
        synchronized (state.lock) {
            if (Page.isValid(nextPage)) {
                if (state.topicNextPages.size() >= MAX_TOPIC_PAGES
                        && !state.topicNextPages.containsKey(key)) {
                    state.topicNextPages.clear();
                }
                state.topicNextPages.put(key, nextPage);
            } else {
                state.topicNextPages.remove(key);
            }
        }
    }

    private static String nextVariedQuery(final ServiceFeedState state, final String baseTopic) {
        final int idx;
        synchronized (state.lock) {
            idx = state.modifierIndex % QUERY_MODIFIERS.length;
            state.modifierIndex++;
        }
        return baseTopic + " " + QUERY_MODIFIERS[idx];
    }

    private static Single<List<StreamInfoItem>> fetchRelatedForSeed(final int serviceId,
                                                                    final ServiceFeedState state,
                                                                    final String seedUrl) {
        return ExtractorHelper.getStreamInfo(serviceId, seedUrl, false)
                .timeout(REQUEST_TIMEOUT_SECONDS, TimeUnit.SECONDS)
                .map((final StreamInfo info) ->
                        extractPlayableVideos(info != null ? info.getRelatedItems() : null))
                .onErrorReturn(throwable -> {
                    synchronized (state.lock) {
                        state.failedSeedUrls.add(seedUrl);
                    }
                    safeLogWarn("Related seed fetch failed for " + seedUrl, throwable);
                    return Collections.emptyList();
                });
    }

    private static Single<List<StreamInfoItem>> fetchFirstPageForTopic(final int serviceId,
                                                                       final ServiceFeedState state,
                                                                       final String topic,
                                                                       final String query) {
        return ExtractorHelper.searchFor(serviceId, query,
                        Collections.singletonList("all"), "")
                .timeout(REQUEST_TIMEOUT_SECONDS, TimeUnit.SECONDS)
                .map((final SearchInfo searchInfo) -> {
                    if (topic.equals(query)) {
                        updateTopicNextPage(
                                state,
                                topic,
                                searchInfo != null ? searchInfo.getNextPage() : null);
                    }
                    return extractPlayableVideos(
                            searchInfo != null ? searchInfo.getRelatedItems() : null);
                })
                .onErrorReturn(throwable -> {
                    safeLogWarn("Search failed for query: " + query, throwable);
                    return Collections.emptyList();
                });
    }

    private static Single<List<StreamInfoItem>> fetchPageForTopic(final int serviceId,
                                                                  final ServiceFeedState state,
                                                                  final String topic) {
        final String key = topic.toLowerCase(Locale.ROOT);
        final Page savedNextPage;
        final boolean isExhausted;
        synchronized (state.lock) {
            savedNextPage = state.topicNextPages.get(key);
            isExhausted = state.exhaustedTopics.contains(key);
        }

        if (Page.isValid(savedNextPage)) {
            return ExtractorHelper.getMoreSearchItems(
                            serviceId,
                            topic,
                            Collections.singletonList("all"),
                            "",
                            savedNextPage)
                    .timeout(REQUEST_TIMEOUT_SECONDS, TimeUnit.SECONDS)
                    .flatMap((final ListExtractor.InfoItemsPage<InfoItem> page) -> {
                        final Page next = page != null ? page.getNextPage() : null;
                        updateTopicNextPage(state, topic, next);
                        if (!Page.isValid(next)) {
                            synchronized (state.lock) {
                                state.exhaustedTopics.add(key);
                            }
                        }
                        final List<StreamInfoItem> videos =
                                extractPlayableVideos(page != null ? page.getItems() : null);
                        if (!videos.isEmpty()) {
                            return Single.just(videos);
                        }
                        synchronized (state.lock) {
                            state.exhaustedTopics.add(key);
                        }
                        return fetchFirstPageForTopic(
                                serviceId, state, topic, nextVariedQuery(state, topic));
                    })
                    .onErrorResumeNext(throwable -> {
                        safeLogWarn("Continuation failed for topic: " + topic, throwable);
                        updateTopicNextPage(state, topic, null);
                        synchronized (state.lock) {
                            state.exhaustedTopics.add(key);
                        }
                        return fetchFirstPageForTopic(
                                serviceId, state, topic, nextVariedQuery(state, topic));
                    })
                    .onErrorReturnItem(Collections.emptyList());
        }

        // Always fetch the clean base query first so its continuation token is saved.
        if (!isExhausted) {
            return fetchFirstPageForTopic(serviceId, state, topic, topic);
        }
        return fetchFirstPageForTopic(serviceId, state, topic, nextVariedQuery(state, topic));
    }

    public static Single<List<StreamInfoItem>> fetchVideosForQuery(final int serviceId,
                                                                   final String query) {
        return ExtractorHelper.searchFor(serviceId, query,
                        Collections.singletonList("all"), "")
                .timeout(REQUEST_TIMEOUT_SECONDS, TimeUnit.SECONDS)
                .map(SearchInfo::getRelatedItems)
                .map(SuggestionEngine::extractPlayableVideos)
                .map(list -> {
                    Collections.shuffle(list);
                    return list;
                })
                .onErrorReturnItem(Collections.emptyList());
    }

    /*//////////////////////////////////////////////////////////////////////////
    // Ranking, Near-Duplicate Suppression, Diversity & Interleaving
    //////////////////////////////////////////////////////////////////////////*/

    /**
     * Backward-compatible ranking helper used by callers and unit tests.
     */
    @NonNull
    public static List<StreamInfoItem> rankAndDiversify(
            @Nullable final List<StreamInfoItem> candidates,
            @NonNull final SourceType sourceType,
            @Nullable final Set<String> seenUrls,
            @Nullable final Set<String> watchedUrls,
            final int maxPerChannel,
            final double jitterSeed) {
        return rankAndDiversify(
                candidates,
                sourceType,
                seenUrls,
                watchedUrls,
                maxPerChannel,
                jitterSeed,
                Collections.emptyMap(),
                Collections.emptySet(),
                Collections.emptySet(),
                Collections.emptySet());
    }

    /**
     * Scores, filters live/blocked/watched videos, suppresses near-duplicate titles, and enforces
     * per-channel diversity. Never mutates {@code seenUrls}.
     */
    @NonNull
    public static List<StreamInfoItem> rankAndDiversify(
            @Nullable final List<StreamInfoItem> candidates,
            @NonNull final SourceType sourceType,
            @Nullable final Set<String> seenUrls,
            @Nullable final Set<String> watchedUrls,
            final int maxPerChannel,
            final double jitterSeed,
            @Nullable final Map<String, Double> channelAffinity,
            @Nullable final Set<String> interestKeywords,
            @Nullable final Set<String> blockedUrls,
            @Nullable final Set<String> blockedChannels) {
        if (candidates == null || candidates.isEmpty()) {
            return Collections.emptyList();
        }

        final OffsetDateTime now = OffsetDateTime.now();
        final List<ScoredItem> strict = new ArrayList<>();
        final List<ScoredItem> watchedFallback = new ArrayList<>();
        final Set<String> localSeen = new HashSet<>();

        for (final StreamInfoItem item : candidates) {
            if (item == null || isBlank(item.getUrl()) || isLiveStreamItem(item)) {
                continue;
            }
            final String url = normalizeUrl(item.getUrl());
            if (!localSeen.add(url)) {
                continue;
            }
            if (seenUrls != null && seenUrls.contains(url)) {
                continue;
            }
            if (blockedUrls != null && blockedUrls.contains(url)) {
                continue;
            }
            final String channelKey = getChannelKey(item);
            if (blockedChannels != null && !channelKey.isEmpty()
                    && blockedChannels.contains(channelKey)) {
                continue;
            }

            final double jitter = jitterSeed > 0.0
                    ? ThreadLocalRandom.current().nextDouble(jitterSeed)
                    : 0.0;
            final Set<String> titleTokens = tokenizeTitle(item.getName());
            final double score = scoreItem(
                    item, sourceType, now, channelAffinity, interestKeywords, titleTokens)
                    + jitter;

            if (watchedUrls != null && watchedUrls.contains(url)) {
                watchedFallback.add(new ScoredItem(item, score * 0.6, titleTokens));
            } else {
                strict.add(new ScoredItem(item, score, titleTokens));
            }
        }

        final List<ScoredItem> pool = !strict.isEmpty() ? strict : watchedFallback;
        pool.sort(Comparator.comparingDouble((final ScoredItem s) -> s.score).reversed());

        final int cap = Math.max(1, maxPerChannel);
        final Map<String, Integer> channelCounts = new HashMap<>();
        final List<StreamInfoItem> primary = new ArrayList<>(pool.size());
        final List<Set<String>> acceptedTitleTokens = new ArrayList<>(pool.size());
        final List<StreamInfoItem> overflow = new ArrayList<>();

        for (final ScoredItem scored : pool) {
            final String channelKey = getChannelKey(scored.item);
            final int count = channelCounts.getOrDefault(channelKey, 0);
            final boolean overChannelCap = !channelKey.isEmpty() && count >= cap;
            final boolean isNearDuplicate = isNearDuplicateTitle(
                    scored.titleTokens, acceptedTitleTokens);

            if (!overChannelCap && !isNearDuplicate) {
                channelCounts.put(channelKey, count + 1);
                primary.add(scored.item);
                if (!scored.titleTokens.isEmpty()) {
                    acceptedTitleTokens.add(scored.titleTokens);
                }
            } else {
                overflow.add(scored.item);
            }
        }

        primary.addAll(overflow);
        return primary;
    }

    private static boolean isNearDuplicateTitle(final Set<String> tokens,
                                                final List<Set<String>> accepted) {
        if (tokens.size() < 3) {
            return false;
        }
        for (final Set<String> existing : accepted) {
            if (jaccardSimilarity(tokens, existing) >= NEAR_DUP_JACCARD_THRESHOLD) {
                return true;
            }
        }
        return false;
    }

    private static double scoreItem(final StreamInfoItem item,
                                    final SourceType sourceType,
                                    final OffsetDateTime now,
                                    @Nullable final Map<String, Double> channelAffinity,
                                    @Nullable final Set<String> interestKeywords,
                                    final Set<String> titleTokens) {
        double score = sourceType.getWeight();

        // Channel affinity boost from watch history.
        if (channelAffinity != null && !channelAffinity.isEmpty()) {
            double affinity = 0.0;
            final String chUrl = normalizeUrl(item.getUploaderUrl()).toLowerCase(Locale.ROOT);
            final String chName = normalizeUrl(item.getUploaderName()).toLowerCase(Locale.ROOT);
            if (!chUrl.isEmpty() && channelAffinity.containsKey(chUrl)) {
                affinity = Math.max(affinity, channelAffinity.get(chUrl));
            }
            if (!chName.isEmpty() && channelAffinity.containsKey(chName)) {
                affinity = Math.max(affinity, channelAffinity.get(chName));
            }
            if (affinity > 0.0) {
                score += Math.min(0.55, Math.log1p(affinity) * 0.25);
            }
        }

        // Title keyword overlap boost against user interests.
        if (interestKeywords != null && !interestKeywords.isEmpty() && !titleTokens.isEmpty()) {
            int hits = 0;
            for (final String token : titleTokens) {
                if (interestKeywords.contains(token)) {
                    hits++;
                    if (hits >= 3) {
                        break;
                    }
                }
            }
            score += hits * 0.12;
        }

        // Gentle view-count boost (log scale so mega-viral videos don't drown niche creators).
        final long views = item.getViewCount();
        if (views > 0) {
            score += Math.min(0.6, Math.log10(views) * 0.08);
        }

        // Gentle freshness boost when upload date metadata is present.
        final DateWrapper uploadDate = item.getUploadDate();
        if (uploadDate != null) {
            try {
                final OffsetDateTime uploadedAt = uploadDate.offsetDateTime();
                if (uploadedAt != null) {
                    final long daysAgo = Math.max(0L, Duration.between(uploadedAt, now).toDays());
                    score += 0.45 / (1.0 + (daysAgo / 30.0));
                }
            } catch (final Exception ignored) {
                // Ignore malformed date metadata.
            }
        }

        // Mild preference for standard-length VODs over ultra-short spam/Shorts.
        if (safeIsShortForm(item)) {
            score -= 0.20;
        }
        final long duration = item.getDuration();
        if (duration > 0 && duration < 15) {
            score -= 0.25;
        } else if (duration >= 180 && duration <= 2400) {
            score += 0.12;
        }

        return score;
    }

    private static boolean safeIsShortForm(final StreamInfoItem item) {
        try {
            return item.isShortFormContent();
        } catch (final Exception ignored) {
            return false;
        }
    }

    public static String getChannelKey(@NonNull final StreamInfoItem item) {
        final String uploaderUrl = item.getUploaderUrl();
        if (!isBlank(uploaderUrl)) {
            return uploaderUrl.trim().toLowerCase(Locale.ROOT);
        }
        final String uploaderName = item.getUploaderName();
        if (!isBlank(uploaderName)) {
            return uploaderName.trim().toLowerCase(Locale.ROOT);
        }
        return "";
    }

    @NonNull
    public static List<StreamInfoItem> interleaveFeeds(
            @Nullable final List<StreamInfoItem> primary,
            @Nullable final List<StreamInfoItem> secondary,
            final int primaryPerSecondary) {
        final List<StreamInfoItem> pList = primary != null ? primary : Collections.emptyList();
        final List<StreamInfoItem> sList = secondary != null ? secondary : Collections.emptyList();
        final int stride = Math.max(1, primaryPerSecondary);

        final List<StreamInfoItem> merged = new ArrayList<>(pList.size() + sList.size());
        final Set<String> seen = new HashSet<>();

        int pi = 0;
        int si = 0;
        while (pi < pList.size() || si < sList.size()) {
            int addedPrimary = 0;
            while (pi < pList.size() && addedPrimary < stride) {
                final StreamInfoItem item = pList.get(pi++);
                if (item != null && !isBlank(item.getUrl())
                        && seen.add(normalizeUrl(item.getUrl()))) {
                    merged.add(item);
                    addedPrimary++;
                }
            }
            while (si < sList.size()) {
                final StreamInfoItem item = sList.get(si++);
                if (item != null && !isBlank(item.getUrl())
                        && seen.add(normalizeUrl(item.getUrl()))) {
                    merged.add(item);
                    break;
                }
            }
        }
        return merged;
    }

    /*//////////////////////////////////////////////////////////////////////////
    // Buffer & Parallel Recommendation Pipeline
    //////////////////////////////////////////////////////////////////////////*/

    private static void addUniqueToBuffer(final ServiceFeedState state,
                                          final List<StreamInfoItem> items,
                                          final Set<String> excludedUrls) {
        if (items == null || items.isEmpty()) {
            return;
        }
        final Set<String> blockedUrls = getBlockedUrlsSnapshot();
        final Set<String> blockedChannels = getBlockedChannelsSnapshot();
        synchronized (state.lock) {
            for (final StreamInfoItem item : items) {
                if (state.buffer.size() >= MAX_BUFFER_SIZE) {
                    break;
                }
                if (item == null || isBlank(item.getUrl()) || isLiveStreamItem(item)) {
                    continue;
                }
                final String url = normalizeUrl(item.getUrl());
                if ((excludedUrls != null && excludedUrls.contains(url))
                        || blockedUrls.contains(url)
                        || blockedChannels.contains(getChannelKey(item))) {
                    continue;
                }
                state.buffer.putIfAbsent(url, item);
            }
        }
    }

    private static List<StreamInfoItem> drainBuffer(final ServiceFeedState state,
                                                    final Set<String> seenUrls,
                                                    final int limit) {
        final List<StreamInfoItem> drained = new ArrayList<>();
        final Set<String> blockedUrls = getBlockedUrlsSnapshot();
        final Set<String> blockedChannels = getBlockedChannelsSnapshot();
        synchronized (state.lock) {
            final Iterator<Map.Entry<String, StreamInfoItem>> it =
                    state.buffer.entrySet().iterator();
            while (it.hasNext() && drained.size() < limit) {
                final Map.Entry<String, StreamInfoItem> entry = it.next();
                it.remove();
                final String url = entry.getKey();
                final StreamInfoItem item = entry.getValue();
                if (item == null || isLiveStreamItem(item)
                        || blockedUrls.contains(url)
                        || blockedChannels.contains(getChannelKey(item))) {
                    continue;
                }
                if (seenUrls == null || seenUrls.add(url)) {
                    drained.add(item);
                }
            }
        }
        return drained;
    }

    public static Single<List<StreamInfoItem>> fetchRecommendations(final int serviceId,
                                                                    @Nullable final Set<String> seenUrls,
                                                                    final int limit) {
        if (limit <= 0) {
            return Single.just(Collections.emptyList());
        }

        final ServiceFeedState state = stateFor(serviceId);
        return Single.fromCallable(() -> {
            final List<StreamInfoItem> drained = drainBuffer(state, seenUrls, limit);
            final InterestProfile profile = getInterestProfile(serviceId, state);
            return new Object[]{drained, profile};
        }).flatMap(bundle -> {
            @SuppressWarnings("unchecked")
            final List<StreamInfoItem> initial = (List<StreamInfoItem>) bundle[0];
            final InterestProfile profile = (InterestProfile) bundle[1];
            final Set<String> blockedUrls = getBlockedUrlsSnapshot();
            final Set<String> blockedChannels = getBlockedChannelsSnapshot();
            final int targetMin = Math.min(limit, MIN_BATCH_TARGET);

            final List<StreamInfoItem> accumulated = new ArrayList<>(initial);
            final Set<String> reservedUrls = new HashSet<>();
            for (final StreamInfoItem item : accumulated) {
                if (item != null && !isBlank(item.getUrl())) {
                    reservedUrls.add(normalizeUrl(item.getUrl()));
                }
            }

            // 1. Seed immediately with local unwatched subscription feed items (zero network!).
            if (!profile.localSubFeedItems.isEmpty() && accumulated.size() < targetMin) {
                final Set<String> exclude = mergeExcluded(seenUrls, reservedUrls);
                final List<StreamInfoItem> rankedSubs = rankAndDiversify(
                        profile.localSubFeedItems,
                        SourceType.SUBSCRIPTION,
                        exclude,
                        profile.watchedUrls,
                        MAX_ITEMS_PER_CHANNEL,
                        0.15,
                        profile.channelAffinity,
                        profile.interestKeywords,
                        blockedUrls,
                        blockedChannels);
                commitBatchAndBuffer(
                        state, rankedSubs, seenUrls, reservedUrls, accumulated, limit);
            }

            if (accumulated.size() >= targetMin) {
                return Single.just(accumulated);
            }

            // 2. Try 1 related-video seed (fast if cached, highest personalization quality).
            final String seedUrl = pickNextSeedUrl(state, profile);
            final Single<List<StreamInfoItem>> afterRelated;
            if (seedUrl != null) {
                afterRelated = fetchRelatedForSeed(serviceId, state, seedUrl)
                        .map(related -> {
                            final Set<String> exclude = mergeExcluded(seenUrls, reservedUrls);
                            final List<StreamInfoItem> ranked = rankAndDiversify(
                                    related,
                                    SourceType.RELATED,
                                    exclude,
                                    profile.watchedUrls,
                                    MAX_ITEMS_PER_CHANNEL,
                                    0.18,
                                    profile.channelAffinity,
                                    profile.interestKeywords,
                                    blockedUrls,
                                    blockedChannels);
                            commitBatchAndBuffer(
                                    state, ranked, seenUrls, reservedUrls, accumulated, limit);
                            return accumulated;
                        });
            } else {
                afterRelated = Single.just(accumulated);
            }

            final Set<String> attemptedTopics = new HashSet<>();
            return afterRelated.flatMap(items -> fetchTopicsParallelRounds(
                    serviceId,
                    state,
                    profile,
                    blockedUrls,
                    blockedChannels,
                    seenUrls,
                    reservedUrls,
                    limit,
                    targetMin,
                    MAX_PARALLEL_ROUNDS,
                    attemptedTopics,
                    items));
        }).onErrorReturn(throwable -> {
            safeLogWarn("Error fetching recommendations", throwable);
            return Collections.emptyList();
        });
    }

    private static Single<List<StreamInfoItem>> fetchTopicsParallelRounds(
            final int serviceId,
            final ServiceFeedState state,
            final InterestProfile profile,
            final Set<String> blockedUrls,
            final Set<String> blockedChannels,
            @Nullable final Set<String> seenUrls,
            final Set<String> reservedUrls,
            final int limit,
            final int targetMin,
            final int roundsRemaining,
            final Set<String> attemptedTopics,
            final List<StreamInfoItem> accumulated) {
        if (roundsRemaining <= 0 || accumulated.size() >= targetMin) {
            return Single.just(accumulated);
        }

        return Single.fromCallable(() -> {
            final WeightedTopic t1 = pickNextTopic(state, profile, attemptedTopics);
            attemptedTopics.add(t1.query.toLowerCase(Locale.ROOT));
            final WeightedTopic t2 = pickNextTopic(state, profile, attemptedTopics);
            attemptedTopics.add(t2.query.toLowerCase(Locale.ROOT));
            return new WeightedTopic[]{t1, t2};
        }).flatMap(topics -> {
            final WeightedTopic t1 = topics[0];
            final WeightedTopic t2 = topics[1];

            final Single<List<StreamInfoItem>> s1 = fetchPageForTopic(serviceId, state, t1.query)
                    .subscribeOn(Schedulers.io())
                    .onErrorReturnItem(Collections.emptyList());
            final Single<List<StreamInfoItem>> s2 = fetchPageForTopic(serviceId, state, t2.query)
                    .subscribeOn(Schedulers.io())
                    .onErrorReturnItem(Collections.emptyList());

            return Single.zip(s1, s2, (list1, list2) -> {
                final Set<String> exclude = mergeExcluded(seenUrls, reservedUrls);
                final List<StreamInfoItem> ranked1 = rankAndDiversify(
                        list1,
                        t1.sourceType,
                        exclude,
                        profile.watchedUrls,
                        MAX_ITEMS_PER_CHANNEL,
                        0.2,
                        profile.channelAffinity,
                        profile.interestKeywords,
                        blockedUrls,
                        blockedChannels);
                final List<StreamInfoItem> ranked2 = rankAndDiversify(
                        list2,
                        t2.sourceType,
                        exclude,
                        profile.watchedUrls,
                        MAX_ITEMS_PER_CHANNEL,
                        0.2,
                        profile.channelAffinity,
                        profile.interestKeywords,
                        blockedUrls,
                        blockedChannels);
                final List<StreamInfoItem> merged = interleaveFeeds(ranked1, ranked2, 1);
                commitBatchAndBuffer(
                        state, merged, seenUrls, reservedUrls, accumulated, limit);
                return accumulated;
            }).flatMap(items -> fetchTopicsParallelRounds(
                    serviceId,
                    state,
                    profile,
                    blockedUrls,
                    blockedChannels,
                    seenUrls,
                    reservedUrls,
                    limit,
                    targetMin,
                    roundsRemaining - 1,
                    attemptedTopics,
                    items));
        });
    }

    private static Set<String> mergeExcluded(@Nullable final Set<String> seenUrls,
                                             final Set<String> reservedUrls) {
        final Set<String> merged = new HashSet<>(reservedUrls);
        if (seenUrls != null) {
            synchronized (seenUrls) {
                merged.addAll(seenUrls);
            }
        }
        return merged;
    }

    private static void commitBatchAndBuffer(final ServiceFeedState state,
                                             final List<StreamInfoItem> ranked,
                                             @Nullable final Set<String> seenUrls,
                                             final Set<String> reservedUrls,
                                             final List<StreamInfoItem> accumulated,
                                             final int limit) {
        final List<StreamInfoItem> overflow = new ArrayList<>();
        for (final StreamInfoItem item : ranked) {
            if (item == null || isBlank(item.getUrl())) {
                continue;
            }
            final String url = normalizeUrl(item.getUrl());
            if (!reservedUrls.add(url)) {
                continue;
            }
            if (accumulated.size() < limit) {
                if (seenUrls == null || seenUrls.add(url)) {
                    accumulated.add(item);
                }
            } else {
                overflow.add(item);
            }
        }

        if (!overflow.isEmpty()) {
            addUniqueToBuffer(state, overflow, seenUrls);
        }
    }

    public static Single<List<StreamInfoItem>> fetchRandomVideos(final int serviceId,
                                                                 final int limit) {
        return fetchRecommendations(serviceId, null, limit);
    }

    public static Single<KioskInfo> loadHomeFeed(final int serviceId,
                                                 final String url,
                                                 final boolean forceReload) {
        final ServiceFeedState state = stateFor(serviceId);
        if (forceReload) {
            state.resetForRefresh();
        }

        final Single<KioskInfo> kioskSingle = ExtractorHelper
                .getKioskInfo(serviceId, url, forceReload)
                .subscribeOn(Schedulers.io());

        final Single<List<StreamInfoItem>> recommendationsSingle =
                fetchRecommendations(serviceId, null, 25)
                        .subscribeOn(Schedulers.io())
                        .onErrorReturnItem(Collections.emptyList());

        return Single.zip(kioskSingle, recommendationsSingle, (kioskInfo, recs) -> {
            final InterestProfile profile = getInterestProfile(serviceId, state);
            final Set<String> blockedUrls = getBlockedUrlsSnapshot();
            final Set<String> blockedChannels = getBlockedChannelsSnapshot();

            final List<StreamInfoItem> cleanTrending = rankAndDiversify(
                    kioskInfo.getRelatedItems(),
                    SourceType.TRENDING,
                    null,
                    profile.watchedUrls,
                    MAX_ITEMS_PER_CHANNEL,
                    0.1,
                    profile.channelAffinity,
                    profile.interestKeywords,
                    blockedUrls,
                    blockedChannels);

            final List<StreamInfoItem> finalFeed = interleaveFeeds(recs, cleanTrending, 3);

            final Set<String> emittedUrls = new LinkedHashSet<>();
            for (final StreamInfoItem item : finalFeed) {
                if (item != null && !isBlank(item.getUrl())) {
                    emittedUrls.add(normalizeUrl(item.getUrl()));
                }
            }

            final List<StreamInfoItem> unusedTrending = new ArrayList<>();
            for (final StreamInfoItem item : cleanTrending) {
                if (item != null && !isBlank(item.getUrl())
                        && !emittedUrls.contains(normalizeUrl(item.getUrl()))) {
                    unusedTrending.add(item);
                }
            }
            if (!unusedTrending.isEmpty()) {
                addUniqueToBuffer(state, unusedTrending, emittedUrls);
            }

            if (finalFeed.isEmpty()) {
                synchronized (state.lock) {
                    if (!state.lastHomeItems.isEmpty()) {
                        kioskInfo.setRelatedItems(new ArrayList<>(state.lastHomeItems));
                        return kioskInfo;
                    }
                }
                final List<StreamInfoItem> diskItems = loadHomeSnapshotFromDisk(serviceId);
                if (!diskItems.isEmpty()) {
                    kioskInfo.setRelatedItems(diskItems);
                    return kioskInfo;
                }
            } else {
                synchronized (state.lock) {
                    state.lastHomeItems = new ArrayList<>(finalFeed);
                }
                saveHomeSnapshotToDisk(serviceId, finalFeed);
            }

            kioskInfo.setRelatedItems(finalFeed);
            return kioskInfo;
        });
    }
}
