/*
 * SPDX-FileCopyrightText: 2026 AdFreeYT contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package org.schabi.newpipe.util;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;
import org.schabi.newpipe.extractor.stream.StreamInfoItem;
import org.schabi.newpipe.extractor.stream.StreamType;

import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

public class SuggestionEngineTest {

    private static StreamInfoItem makeVideo(final String url,
                                            final String name,
                                            final String uploader,
                                            final long duration,
                                            final long views,
                                            final StreamType type) {
        final StreamInfoItem item = new StreamInfoItem(0, url, name, type);
        item.setUploaderName(uploader);
        item.setUploaderUrl("https://youtube.com/@" + uploader);
        item.setDuration(duration);
        item.setViewCount(views);
        return item;
    }

    @Test
    public void isLiveStreamItem_respectsTypeDurationAndUnambiguousMarkers() {
        assertTrue(SuggestionEngine.isLiveStreamItem(
                makeVideo("https://yt/1", "News", "Ch", 600, 100, StreamType.LIVE_STREAM)));
        assertTrue(SuggestionEngine.isLiveStreamItem(
                makeVideo("https://yt/2", "Radio", "Ch", -1, 100, StreamType.AUDIO_LIVE_STREAM)));
        assertTrue(SuggestionEngine.isLiveStreamItem(
                makeVideo("https://yt/3", "Stream", "Ch", 600, 100, StreamType.POST_LIVE_STREAM)));
        assertTrue(SuggestionEngine.isLiveStreamItem(
                makeVideo("https://yt/4", "Zero", "Ch", 0, 100, StreamType.VIDEO_STREAM)));
        assertTrue(SuggestionEngine.isLiveStreamItem(
                makeVideo("https://yt/5", "Gaming [LIVE] Now", "Ch", 600, 100,
                        StreamType.VIDEO_STREAM)));

        // Unknown duration (-1) and regular titles containing "live" must NOT be dropped.
        assertFalse(SuggestionEngine.isLiveStreamItem(
                makeVideo("https://yt/6", "Unknown Len", "Ch", -1, 100, StreamType.VIDEO_STREAM)));
        assertFalse(SuggestionEngine.isLiveStreamItem(
                makeVideo("https://yt/7", "How to live in Tokyo", "Ch", 600, 100,
                        StreamType.VIDEO_STREAM)));
        assertFalse(SuggestionEngine.isLiveStreamItem(
                makeVideo("https://yt/8", "Live Acoustic Session", "Ch", 400, 100,
                        StreamType.VIDEO_STREAM)));
    }

    @Test
    public void extractTopicKeywords_preservesUnicodeAndRemovesStopWords() {
        assertEquals("SpaceX Starship Launch",
                SuggestionEngine.extractTopicKeywords("The SpaceX Starship Launch 2026 Full 4K!"));
        assertEquals("भारत अंतरिक्ष मिशन",
                SuggestionEngine.extractTopicKeywords("भारत अंतरिक्ष मिशन 2026"));
        assertEquals("",
                SuggestionEngine.extractTopicKeywords("the and for 2026 4k"));
        assertEquals("", SuggestionEngine.extractTopicKeywords(null));
    }

    @Test
    public void rankAndDiversify_deduplicatesCapsChannelAndFiltersWatched() {
        final StreamInfoItem a1 = makeVideo(
                "https://yt/a1", "A1", "Alpha", 600, 50_000, StreamType.VIDEO_STREAM);
        final StreamInfoItem a1Dup = makeVideo(
                "https://yt/a1", "A1 dup", "Alpha", 600, 50_000, StreamType.VIDEO_STREAM);
        final StreamInfoItem a2 = makeVideo(
                "https://yt/a2", "A2", "Alpha", 600, 40_000, StreamType.VIDEO_STREAM);
        final StreamInfoItem a3 = makeVideo(
                "https://yt/a3", "A3", "Alpha", 600, 35_000, StreamType.VIDEO_STREAM);
        final StreamInfoItem b1 = makeVideo(
                "https://yt/b1", "B1", "Beta", 600, 10_000, StreamType.VIDEO_STREAM);
        final StreamInfoItem watched = makeVideo(
                "https://yt/w1", "W1", "Gamma", 600, 999_999, StreamType.VIDEO_STREAM);

        final Set<String> watchedUrls = new HashSet<>(Collections.singletonList("https://yt/w1"));
        final List<StreamInfoItem> ranked = SuggestionEngine.rankAndDiversify(
                Arrays.asList(a1, a1Dup, a2, a3, b1, watched),
                SuggestionEngine.SourceType.HISTORY,
                null,
                watchedUrls,
                2,
                0.0);

        // Watched video excluded, duplicate removed, a3 pushed behind b1 due to channel cap of 2.
        assertEquals(4, ranked.size());
        assertEquals("https://yt/a1", ranked.get(0).getUrl());
        assertEquals("https://yt/a2", ranked.get(1).getUrl());
        assertEquals("https://yt/b1", ranked.get(2).getUrl());
        assertEquals("https://yt/a3", ranked.get(3).getUrl());
    }

    @Test
    public void rankAndDiversify_relaxesWatchedFilterWhenAllCandidatesAreWatched() {
        final StreamInfoItem w1 = makeVideo(
                "https://yt/w1", "W1", "Alpha", 600, 1000, StreamType.VIDEO_STREAM);
        final Set<String> watchedUrls = new HashSet<>(Collections.singletonList("https://yt/w1"));

        final List<StreamInfoItem> ranked = SuggestionEngine.rankAndDiversify(
                Collections.singletonList(w1),
                SuggestionEngine.SourceType.DISCOVERY,
                null,
                watchedUrls,
                2,
                0.0);

        assertEquals(1, ranked.size());
        assertEquals("https://yt/w1", ranked.get(0).getUrl());
    }

    @Test
    public void interleaveFeeds_mergesInRatioAndDeduplicates() {
        final StreamInfoItem p1 = makeVideo("https://yt/p1", "P1", "A", 300, 100, StreamType.VIDEO_STREAM);
        final StreamInfoItem p2 = makeVideo("https://yt/p2", "P2", "B", 300, 100, StreamType.VIDEO_STREAM);
        final StreamInfoItem p3 = makeVideo("https://yt/p3", "P3", "C", 300, 100, StreamType.VIDEO_STREAM);
        final StreamInfoItem p4 = makeVideo("https://yt/p4", "P4", "D", 300, 100, StreamType.VIDEO_STREAM);
        final StreamInfoItem s1 = makeVideo("https://yt/p2", "P2 dup", "B", 300, 100, StreamType.VIDEO_STREAM);
        final StreamInfoItem s2 = makeVideo("https://yt/s2", "S2", "E", 300, 100, StreamType.VIDEO_STREAM);

        final List<StreamInfoItem> merged = SuggestionEngine.interleaveFeeds(
                Arrays.asList(p1, p2, p3, p4),
                Arrays.asList(s1, s2),
                3);

        assertEquals(5, merged.size());
        assertEquals("https://yt/p1", merged.get(0).getUrl());
        assertEquals("https://yt/p2", merged.get(1).getUrl());
        assertEquals("https://yt/p3", merged.get(2).getUrl());
        assertEquals("https://yt/s2", merged.get(3).getUrl());
        assertEquals("https://yt/p4", merged.get(4).getUrl());
    }
}
