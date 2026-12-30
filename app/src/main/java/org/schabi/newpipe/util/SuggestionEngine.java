/*
 * SPDX-FileCopyrightText: 2026 AdFreeYT contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package org.schabi.newpipe.util;

import android.util.Log;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import org.schabi.newpipe.App;
import org.schabi.newpipe.NewPipeDatabase;
import org.schabi.newpipe.database.AppDatabase;
import org.schabi.newpipe.database.stream.StreamStatisticsEntry;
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
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.TimeUnit;

import io.reactivex.rxjava3.core.Single;
import io.reactivex.rxjava3.schedulers.Schedulers;

/**
 * Local, zero-tracking home feed and recommendation engine.
 *
 * <p>Combines multiple candidate sources per service:
 * <ul>
 *     <li>Related videos from recently watched streams</li>
 *     <li>Weighted search topics from engagement-scored watch history, search history,
 *     and subscriptions with round-robin rotation and continuation pagination</li>
 *     <li>Curated discovery topics for variety</li>
 *     <li>Non-live trending kiosk items (fetched in parallel on home load)</li>
 * </ul>
 *
 * <p>Results are deduplicated, filtered for live streams and recently watched videos,
 * ranked with lightweight local signals, diversified per channel, and interleaved.
 */
public final class SuggestionEngine {
    private static final String TAG = "SuggestionEngine";

    private static final int MAX_BUFFER_SIZE = 120;
    private static final int MAX_TOPIC_PAGES = 100;
    private static final int MAX_SEARCH_ATTEMPTS = 5;
    private static final int MAX_ITEMS_PER_CHANNEL = 2;
    private static final int DEFAULT_HISTORY_STAT_LIMIT = 40;
    private static final int DEFAULT_SEARCH_HISTORY_LIMIT = 20;
    private static final int DEFAULT_WATCHED_URL_LIMIT = 250;
    private static final int MIN_BATCH_TARGET = 8;
    private static final long PROFILE_CACHE_TTL_MS = 5 * 60 * 1000L;
    private static final long REQUEST_TIMEOUT_SECONDS = 8L;

    private static final String[] QUERY_MODIFIERS = {
        "", "new", "best", "latest", "top", "documentary", "explained", "highlights"
    };

    private static final ConcurrentHashMap<Integer, ServiceFeedState> SERVICE_STATES =
            new ConcurrentHashMap<>();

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
        HISTORY(1.2),
        SUBSCRIPTION(1.15),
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

        ScoredItem(final StreamInfoItem item, final double score) {
            this.item = item;
            this.score = score;
        }
    }

    private static final class InterestProfile {
        final List<WeightedTopic> historyTopics;
        final List<WeightedTopic> subscriptionTopics;
        final List<String> seedStreamUrls;
        final Set<String> watchedUrls;

        InterestProfile(final List<WeightedTopic> historyTopics,
                        final List<WeightedTopic> subscriptionTopics,
                        final List<String> seedStreamUrls,
                        final Set<String> watchedUrls) {
            this.historyTopics = historyTopics;
            this.subscriptionTopics = subscriptionTopics;
            this.seedStreamUrls = seedStreamUrls;
            this.watchedUrls = watchedUrls;
        }

        static InterestProfile empty() {
            return new InterestProfile(
                    Collections.emptyList(),
                    Collections.emptyList(),
                    Collections.emptyList(),
                    Collections.emptySet());
        }
    }

    private static final class ServiceFeedState {
        final Object lock = new Object();
        final LinkedHashMap<String, StreamInfoItem> buffer = new LinkedHashMap<>();
        final Set<String> usedTopics = new HashSet<>();
        final Map<String, Page> topicNextPages = new HashMap<>();
        final Set<String> usedSeedStreamUrls = new HashSet<>();
        final Set<String> failedSeedUrls = new HashSet<>();
        int modifierIndex = 0;
        List<StreamInfoItem> lastHomeItems = Collections.emptyList();
        InterestProfile cachedProfile = null;
        long cachedProfileTimestampMs = 0L;

        void resetForRefresh() {
            synchronized (lock) {
                cachedProfile = null;
                cachedProfileTimestampMs = 0L;
                usedSeedStreamUrls.clear();
                failedSeedUrls.clear();
                // Keep topicNextPages so repeated refreshes advance to fresh pages
                // rather than repeating page 1 of every topic.
            }
        }
    }

    private static ServiceFeedState stateFor(final int serviceId) {
        return SERVICE_STATES.computeIfAbsent(serviceId, id -> new ServiceFeedState());
    }

    private SuggestionEngine() {
    }

    /**
     * Resets cached interest profile and seed rotation for a service (e.g. on pull-to-refresh).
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

    /**
     * Determines whether a given StreamInfoItem is a live stream or ended live stream.
     *
     * <p>Prefers {@link StreamType} metadata over text heuristics, avoids dropping normal
     * videos with unknown duration ({@code -1}), and matches only unambiguous live markers.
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

            // Duration 0 typically indicates an active/unstarted live stream or invalid clip.
            // Unknown duration (-1) is allowed because some extractors omit duration on VODs.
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
     * Preserves non-ASCII scripts (Devanagari, Japanese, Arabic, etc.) while removing stop words,
     * punctuation, and pure numbers.
     *
     * @param title raw video title
     * @return compact topic query, or empty string if no meaningful keywords remain
     */
    @NonNull
    public static String extractTopicKeywords(@Nullable final String title) {
        if (isBlank(title)) {
            return "";
        }

        // Split on anything that is not a Unicode letter, combining mark, or digit.
        final String[] tokens = title.split("[^\\p{L}\\p{M}\\p{N}]+");
        final List<String> keywords = new ArrayList<>(3);
        final Set<String> seenLower = new HashSet<>();

        for (final String raw : tokens) {
            if (raw.length() < 3) {
                continue;
            }
            if (raw.matches("\\p{N}+")) {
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
        final StringBuilder sb = new StringBuilder();
        for (int i = 0; i < keywords.size(); i++) {
            if (i > 0) {
                sb.append(' ');
            }
            sb.append(keywords.get(i));
        }
        return sb.toString();
    }

    /**
     * Loads and caches the user's interest profile for {@code serviceId} using bounded SQL queries.
     */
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
        final List<String> seedUrls = new ArrayList<>();
        final Set<String> watchedUrls = new HashSet<>();

        try {
            final App app = App.getInstance();
            if (app == null) {
                return InterestProfile.empty();
            }
            final AppDatabase db = NewPipeDatabase.getInstance(app);

            // 1. Recent watched URLs for deduplication across sessions (bounded).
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

                    if (!isBlank(stream.getUploader())) {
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
                    }
                }
            }

            // 4. Subscriptions for this service (shuffled sample for breadth).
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
                seedUrls,
                watchedUrls);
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

    /**
     * Extracts interest topics from the user's search history and watch history.
     *
     * @return list of interest search queries
     */
    public static List<String> getUserInterestQueries() {
        final InterestProfile profile = loadInterestProfileFromDb(0);
        final List<String> queries = new ArrayList<>();
        for (final WeightedTopic topic : profile.historyTopics) {
            queries.add(topic.query);
        }
        return queries;
    }

    /**
     * Retrieves the next suggestion topic, balancing user history interests, subscriptions,
     * and curated discovery topics while rotating through unused topics.
     *
     * @return query string
     */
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
            // Retry non-failed seeds from the start; skip seeds already marked failed.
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
        final String mod = QUERY_MODIFIERS[idx];
        return mod.isEmpty() ? baseTopic : (baseTopic + " " + mod);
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
        // Use "all" instead of "videos" because NewPipeExtractor's videos filter can return
        // empty/double-encoded sp= results; extractPlayableVideos filters to VOD streams.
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
        synchronized (state.lock) {
            savedNextPage = state.topicNextPages.get(key);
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
                        updateTopicNextPage(
                                state,
                                topic,
                                page != null ? page.getNextPage() : null);
                        final List<StreamInfoItem> videos =
                                extractPlayableVideos(page != null ? page.getItems() : null);
                        if (!videos.isEmpty()) {
                            return Single.just(videos);
                        }
                        return fetchFirstPageForTopic(
                                serviceId, state, topic, nextVariedQuery(state, topic));
                    })
                    .onErrorResumeNext(throwable -> {
                        safeLogWarn("Continuation failed for topic: " + topic, throwable);
                        updateTopicNextPage(state, topic, null);
                        return fetchFirstPageForTopic(
                                serviceId, state, topic, nextVariedQuery(state, topic));
                    })
                    .onErrorReturnItem(Collections.emptyList());
        }
        return fetchFirstPageForTopic(serviceId, state, topic, nextVariedQuery(state, topic));
    }

    /**
     * Searches YouTube for videos matching the given query and removes live streams.
     *
     * @param serviceId service identifier
     * @param query search query
     * @return single containing non-live stream items
     */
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

    /**
     * Scores, deduplicates, filters watched/live videos, and enforces per-channel diversity.
     *
     * <p>Never mutates {@code seenUrls}; callers control when returned URLs are committed.
     *
     * @param candidates raw candidate items
     * @param sourceType origin source used for ranking weight
     * @param seenUrls already displayed URLs to exclude (may be null)
     * @param watchedUrls recently watched URLs to exclude (may be null)
     * @param maxPerChannel maximum items from the same channel in the primary pass
     * @param jitterSeed optional random jitter multiplier (0.0 for deterministic tests)
     * @return ordered, deduplicated, diversified list of stream items
     */
    @NonNull
    public static List<StreamInfoItem> rankAndDiversify(
            @Nullable final List<StreamInfoItem> candidates,
            @NonNull final SourceType sourceType,
            @Nullable final Set<String> seenUrls,
            @Nullable final Set<String> watchedUrls,
            final int maxPerChannel,
            final double jitterSeed) {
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

            final double jitter = jitterSeed > 0.0
                    ? ThreadLocalRandom.current().nextDouble(jitterSeed)
                    : 0.0;
            final double score = scoreItem(item, sourceType, now) + jitter;

            if (watchedUrls != null && watchedUrls.contains(url)) {
                watchedFallback.add(new ScoredItem(item, score * 0.6));
            } else {
                strict.add(new ScoredItem(item, score));
            }
        }

        final List<ScoredItem> pool = !strict.isEmpty() ? strict : watchedFallback;
        pool.sort(Comparator.comparingDouble((final ScoredItem s) -> s.score).reversed());

        final int cap = Math.max(1, maxPerChannel);
        final Map<String, Integer> channelCounts = new HashMap<>();
        final List<StreamInfoItem> primary = new ArrayList<>(pool.size());
        final List<StreamInfoItem> overflow = new ArrayList<>();

        for (final ScoredItem scored : pool) {
            final String channelKey = getChannelKey(scored.item);
            final int count = channelCounts.getOrDefault(channelKey, 0);
            if (channelKey.isEmpty() || count < cap) {
                channelCounts.put(channelKey, count + 1);
                primary.add(scored.item);
            } else {
                overflow.add(scored.item);
            }
        }

        primary.addAll(overflow);
        return primary;
    }

    private static double scoreItem(final StreamInfoItem item,
                                    final SourceType sourceType,
                                    final OffsetDateTime now) {
        double score = sourceType.getWeight();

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

        // Mild preference for standard-length videos over ultra-short clips (<15s).
        final long duration = item.getDuration();
        if (duration > 0 && duration < 15) {
            score -= 0.25;
        } else if (duration >= 180 && duration <= 2400) {
            score += 0.12;
        }

        return score;
    }

    private static String getChannelKey(final StreamInfoItem item) {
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

    /**
     * Interleaves primary recommendations and secondary trending items in a steady ratio
     * while deduplicating by URL.
     *
     * @param primary personalized recommendations
     * @param secondary trending / fallback items
     * @param primaryPerSecondary number of primary items emitted per secondary item
     * @return merged deduplicated list
     */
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

    private static void addUniqueToBuffer(final ServiceFeedState state,
                                          final List<StreamInfoItem> items,
                                          final Set<String> excludedUrls) {
        if (items == null || items.isEmpty()) {
            return;
        }
        synchronized (state.lock) {
            for (final StreamInfoItem item : items) {
                if (state.buffer.size() >= MAX_BUFFER_SIZE) {
                    break;
                }
                if (item == null || isBlank(item.getUrl()) || isLiveStreamItem(item)) {
                    continue;
                }
                final String url = normalizeUrl(item.getUrl());
                if (excludedUrls != null && excludedUrls.contains(url)) {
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
        synchronized (state.lock) {
            final Iterator<Map.Entry<String, StreamInfoItem>> it =
                    state.buffer.entrySet().iterator();
            while (it.hasNext() && drained.size() < limit) {
                final Map.Entry<String, StreamInfoItem> entry = it.next();
                it.remove();
                final String url = entry.getKey();
                final StreamInfoItem item = entry.getValue();
                if (item == null || isLiveStreamItem(item)) {
                    continue;
                }
                // Only commit to seenUrls when actually emitted into this batch.
                if (seenUrls == null || seenUrls.add(url)) {
                    drained.add(item);
                }
            }
        }
        return drained;
    }

    /**
     * Fetches personalized recommendation videos using cached engagement interests,
     * related-video mining, per-topic pagination, ranking, channel diversity, and a
     * deduplicated overflow buffer.
     *
     * @param serviceId streaming service identifier
     * @param seenUrls set of already displayed video URLs (or null)
     * @param limit maximum number of items to return
     * @return single containing list of stream items
     */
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
            final int targetMin = Math.min(limit, MIN_BATCH_TARGET);

            if (initial.size() >= targetMin) {
                return Single.just(initial);
            }

            final Set<String> attemptedTopics = new HashSet<>();
            final List<StreamInfoItem> accumulated = new ArrayList<>(initial);
            final Set<String> reservedUrls = new HashSet<>();
            for (final StreamInfoItem item : accumulated) {
                if (item != null && !isBlank(item.getUrl())) {
                    reservedUrls.add(normalizeUrl(item.getUrl()));
                }
            }

            // Try 1 related-video seed first (fast if cached, highest personalization quality).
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
                                    0.18);
                            commitBatchAndBuffer(
                                    state, ranked, seenUrls, reservedUrls, accumulated, limit);
                            return accumulated;
                        });
            } else {
                afterRelated = Single.just(accumulated);
            }

            return afterRelated.flatMap(items -> fetchMoreTopicsRecursive(
                    serviceId,
                    state,
                    profile,
                    seenUrls,
                    reservedUrls,
                    limit,
                    targetMin,
                    MAX_SEARCH_ATTEMPTS,
                    attemptedTopics,
                    items));
        }).onErrorReturn(throwable -> {
            safeLogWarn("Error fetching recommendations", throwable);
            return Collections.emptyList();
        });
    }

    private static Single<List<StreamInfoItem>> fetchMoreTopicsRecursive(
            final int serviceId,
            final ServiceFeedState state,
            final InterestProfile profile,
            @Nullable final Set<String> seenUrls,
            final Set<String> reservedUrls,
            final int limit,
            final int targetMin,
            final int attemptsRemaining,
            final Set<String> attemptedTopics,
            final List<StreamInfoItem> accumulated) {
        if (attemptsRemaining <= 0 || accumulated.size() >= targetMin) {
            return Single.just(accumulated);
        }

        return Single.fromCallable(() -> {
            final WeightedTopic topic = pickNextTopic(state, profile, attemptedTopics);
            attemptedTopics.add(topic.query.toLowerCase(Locale.ROOT));
            return topic;
        }).flatMap(topic -> fetchPageForTopic(serviceId, state, topic.query)
                .onErrorReturnItem(Collections.emptyList())
                .flatMap(candidates -> {
                    final Set<String> exclude = mergeExcluded(seenUrls, reservedUrls);
                    final List<StreamInfoItem> ranked = rankAndDiversify(
                            candidates,
                            topic.sourceType,
                            exclude,
                            profile.watchedUrls,
                            MAX_ITEMS_PER_CHANNEL,
                            0.2);
                    commitBatchAndBuffer(
                            state, ranked, seenUrls, reservedUrls, accumulated, limit);

                    return fetchMoreTopicsRecursive(
                            serviceId,
                            state,
                            profile,
                            seenUrls,
                            reservedUrls,
                            limit,
                            targetMin,
                            attemptsRemaining - 1,
                            attemptedTopics,
                            accumulated);
                }));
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
                // Intentionally NOT added to seenUrls yet so it can be served on the next scroll.
                overflow.add(item);
            }
        }

        if (!overflow.isEmpty()) {
            addUniqueToBuffer(state, overflow, seenUrls);
        }
    }

    /**
     * Fetches random non-live videos from YouTube.
     *
     * @param serviceId streaming service identifier
     * @param limit maximum number of random videos to retrieve
     * @return single containing list of random video items
     */
    public static Single<List<StreamInfoItem>> fetchRandomVideos(final int serviceId,
                                                                 final int limit) {
        return fetchRecommendations(serviceId, null, limit);
    }

    /**
     * Loads the Home Feed by fetching trending kiosk items and personalized recommendations
     * in parallel, ranking and interleaving both streams, strictly deduplicating URLs, and
     * caching the last non-empty result as a resilient fallback.
     *
     * @param serviceId service identifier
     * @param url kiosk URL
     * @param forceReload force cache reload
     * @return single containing transformed KioskInfo
     */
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
            final List<StreamInfoItem> cleanTrending = rankAndDiversify(
                    kioskInfo.getRelatedItems(),
                    SourceType.TRENDING,
                    null,
                    profile.watchedUrls,
                    MAX_ITEMS_PER_CHANNEL,
                    0.1);

            final List<StreamInfoItem> finalFeed = interleaveFeeds(recs, cleanTrending, 3);

            // Track emitted URLs so overflow trending items never duplicate finalFeed.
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
            } else {
                synchronized (state.lock) {
                    state.lastHomeItems = new ArrayList<>(finalFeed);
                }
            }

            kioskInfo.setRelatedItems(finalFeed);
            return kioskInfo;
        });
    }
}
