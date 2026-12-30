package org.schabi.newpipe.fragments.list.kiosk;

import android.content.Context;
import android.os.Bundle;
import android.widget.Toast;

import androidx.annotation.NonNull;

import org.schabi.newpipe.R;
import org.schabi.newpipe.error.ErrorInfo;
import org.schabi.newpipe.error.UserAction;
import org.schabi.newpipe.extractor.InfoItem;
import org.schabi.newpipe.extractor.ListExtractor;
import org.schabi.newpipe.extractor.NewPipe;
import org.schabi.newpipe.extractor.Page;
import org.schabi.newpipe.extractor.exceptions.ExtractionException;
import org.schabi.newpipe.extractor.kiosk.KioskInfo;
import org.schabi.newpipe.extractor.kiosk.KioskList;
import org.schabi.newpipe.extractor.stream.StreamInfoItem;
import org.schabi.newpipe.info_list.dialog.InfoItemDialog;
import org.schabi.newpipe.info_list.dialog.StreamDialogDefaultEntry;
import org.schabi.newpipe.util.ExtractorHelper;
import org.schabi.newpipe.util.KioskTranslator;
import org.schabi.newpipe.util.Localization;
import org.schabi.newpipe.util.PageStateCache;
import org.schabi.newpipe.util.ServiceHelper;
import org.schabi.newpipe.util.SuggestionEngine;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Set;

import io.reactivex.rxjava3.core.Single;

public class DefaultKioskFragment extends KioskFragment {

    private static final int MAX_CONSECUTIVE_EMPTY_LOADS = 3;
    private static final long EMPTY_RETRY_DELAY_MS = 1200L;

    private int pageCounter = 1;
    private int consecutiveEmptyLoads = 0;
    private final Set<String> seenUrls = Collections.synchronizedSet(new HashSet<>());

    @Override
    protected String getPageCacheKey() {
        return PageStateCache.buildKey("default_kiosk", serviceId, url == null ? "home" : url);
    }

    @Override
    protected Set<String> getExtraSeenUrlsToCache() {
        return seenUrls;
    }

    @Override
    protected void onPageSnapshotRestored(@NonNull final PageStateCache.PageSnapshot snapshot) {
        seenUrls.clear();
        seenUrls.addAll(snapshot.seenUrls);
        for (final InfoItem item : snapshot.items) {
            if (item != null && item.getUrl() != null) {
                final String cleanUrl = item.getUrl().trim();
                if (!cleanUrl.isEmpty()) {
                    seenUrls.add(cleanUrl);
                }
            }
        }
    }

    @Override
    public Single<KioskInfo> loadResult(final boolean forceReload) {
        final Context ctx = getContext();
        if (ctx != null) {
            contentCountry = Localization.getPreferredContentCountry(ctx);
        }
        pageCounter = 1;
        consecutiveEmptyLoads = 0;
        return SuggestionEngine.loadHomeFeed(serviceId, url, forceReload)
                .onErrorResumeNext(throwable -> ExtractorHelper.getKioskInfo(serviceId, url, forceReload))
                .map(kioskInfo -> {
                    if (!Page.isValid(kioskInfo.getNextPage())) {
                        kioskInfo.setNextPage(new Page("home_feed_page_" + pageCounter++));
                    }
                    return kioskInfo;
                });
    }

    @Override
    public void handleResult(@NonNull final KioskInfo result) {
        consecutiveEmptyLoads = 0;
        if (infoListAdapter == null || infoListAdapter.getItemsList().isEmpty()) {
            seenUrls.clear();
            if (result.getRelatedItems() != null) {
                for (final StreamInfoItem item : result.getRelatedItems()) {
                    if (item != null && item.getUrl() != null) {
                        final String cleanUrl = item.getUrl().trim();
                        if (!cleanUrl.isEmpty()) {
                            seenUrls.add(cleanUrl);
                        }
                    }
                }
            }
        }
        super.handleResult(result);
        if (currentNextPage == null || !Page.isValid(currentNextPage)) {
            currentNextPage = new Page("home_feed_page_" + pageCounter++);
        }
        showListFooter(true);
    }

    @Override
    public Single<ListExtractor.InfoItemsPage<StreamInfoItem>> loadMoreItemsLogic() {
        if (currentNextPage != null && currentNextPage.getId() != null
                && !currentNextPage.getId().startsWith("home_feed_page_")) {
            return ExtractorHelper.getMoreKioskItems(serviceId, url, currentNextPage)
                    .flatMap(page -> {
                        final List<StreamInfoItem> ranked = SuggestionEngine.rankAndDiversify(
                                page.getItems(),
                                SuggestionEngine.SourceType.TRENDING,
                                seenUrls,
                                null,
                                2,
                                0.1,
                                Collections.emptyMap(),
                                Collections.emptySet(),
                                SuggestionEngine.getBlockedUrlsSnapshot(),
                                SuggestionEngine.getBlockedChannelsSnapshot());
                        if (ranked.isEmpty()) {
                            return fetchMoreHomeFeedItems();
                        }
                        for (final StreamInfoItem item : ranked) {
                            if (item != null && item.getUrl() != null) {
                                final String cleanUrl = item.getUrl().trim();
                                if (!cleanUrl.isEmpty()) {
                                    seenUrls.add(cleanUrl);
                                }
                            }
                        }
                        final Page nextPage = Page.isValid(page.getNextPage())
                                ? page.getNextPage()
                                : new Page("home_feed_page_" + pageCounter++);
                        return Single.just(new ListExtractor.InfoItemsPage<>(
                                ranked,
                                nextPage,
                                page.getErrors()));
                    })
                    .onErrorResumeNext(throwable -> fetchMoreHomeFeedItems());
        }
        return fetchMoreHomeFeedItems();
    }

    private Single<ListExtractor.InfoItemsPage<StreamInfoItem>> fetchMoreHomeFeedItems() {
        final int nextPageNum = pageCounter++;
        return SuggestionEngine.fetchRecommendations(serviceId, seenUrls, 25)
                .onErrorReturnItem(Collections.emptyList())
                .flatMap(items -> {
                    if (items != null && !items.isEmpty()) {
                        return Single.just(new ListExtractor.InfoItemsPage<>(
                                items,
                                new Page("home_feed_page_" + nextPageNum),
                                Collections.emptyList()
                        ));
                    }
                    return fetchFreshKioskFallback(false, nextPageNum)
                            .flatMap(cachedPage -> {
                                if (cachedPage.getItems() != null
                                        && !cachedPage.getItems().isEmpty()) {
                                    return Single.just(cachedPage);
                                }
                                return fetchFreshKioskFallback(true, nextPageNum);
                            });
                });
    }

    private Single<ListExtractor.InfoItemsPage<StreamInfoItem>> fetchFreshKioskFallback(
            final boolean forceReload,
            final int nextPageNum) {
        return ExtractorHelper.getKioskInfo(serviceId, url, forceReload)
                .map(kioskInfo -> {
                    final List<StreamInfoItem> fallbackItems = new ArrayList<>();
                    final List<StreamInfoItem> ranked =
                            SuggestionEngine.rankAndDiversify(
                                    kioskInfo.getRelatedItems(),
                                    SuggestionEngine.SourceType.TRENDING,
                                    seenUrls,
                                    null,
                                    2,
                                    0.1,
                                    Collections.emptyMap(),
                                    Collections.emptySet(),
                                    SuggestionEngine.getBlockedUrlsSnapshot(),
                                    SuggestionEngine.getBlockedChannelsSnapshot());
                    for (final StreamInfoItem it : ranked) {
                        if (it != null && it.getUrl() != null) {
                            final String cleanUrl = it.getUrl().trim();
                            if (!cleanUrl.isEmpty() && seenUrls.add(cleanUrl)) {
                                fallbackItems.add(it);
                            }
                        }
                    }
                    return new ListExtractor.InfoItemsPage<>(
                            fallbackItems,
                            new Page("home_feed_page_" + nextPageNum),
                            Collections.emptyList()
                    );
                })
                .onErrorReturnItem(new ListExtractor.InfoItemsPage<>(
                        Collections.emptyList(),
                        new Page("home_feed_page_" + nextPageNum),
                        Collections.emptyList()
                ));
    }

    @Override
    public void handleNextItems(final ListExtractor.InfoItemsPage<StreamInfoItem> result) {
        super.handleNextItems(result);
        if (currentNextPage == null || !Page.isValid(currentNextPage)) {
            currentNextPage = new Page("home_feed_page_" + pageCounter++);
        }
        showListFooter(true);

        if (result != null && result.getItems() != null && !result.getItems().isEmpty()) {
            consecutiveEmptyLoads = 0;
            savePageSnapshot();
        } else if (consecutiveEmptyLoads < MAX_CONSECUTIVE_EMPTY_LOADS && itemsList != null) {
            consecutiveEmptyLoads++;
            itemsList.postDelayed(() -> {
                if (isAdded() && !isLoading.get() && hasMoreItems()) {
                    loadMoreItems();
                }
            }, EMPTY_RETRY_DELAY_MS);
        }
    }

    @Override
    protected void showInfoItemDialog(final StreamInfoItem item) {
        try {
            final InfoItemDialog.Builder builder = new InfoItemDialog.Builder(
                    getActivity(), getContext(), this, item);

            builder.addEntry(StreamDialogDefaultEntry.NOT_INTERESTED)
                    .setAction(StreamDialogDefaultEntry.NOT_INTERESTED, (fragment, infoItem) -> {
                        final String cleanUrl = infoItem.getUrl() == null
                                ? "" : infoItem.getUrl().trim();
                        SuggestionEngine.markNotInterested(cleanUrl);
                        if (!cleanUrl.isEmpty()) {
                            seenUrls.add(cleanUrl);
                            removeItemsMatchingUrl(cleanUrl);
                        }
                        final Context ctx = getContext();
                        if (ctx != null) {
                            Toast.makeText(ctx, R.string.not_interested_toast,
                                    Toast.LENGTH_SHORT).show();
                        }
                    });

            final String channelKey = SuggestionEngine.getChannelKey(item);
            if (!channelKey.isEmpty()) {
                builder.addEntry(StreamDialogDefaultEntry.DONT_RECOMMEND_CHANNEL)
                        .setAction(StreamDialogDefaultEntry.DONT_RECOMMEND_CHANNEL,
                                (fragment, infoItem) -> {
                                    SuggestionEngine.blockChannel(infoItem);
                                    removeItemsMatchingChannel(channelKey);
                                    final Context ctx = getContext();
                                    if (ctx != null) {
                                        final String uploader = infoItem.getUploaderName() != null
                                                ? infoItem.getUploaderName() : channelKey;
                                        Toast.makeText(ctx,
                                                getString(R.string.dont_recommend_channel_toast,
                                                        uploader),
                                                Toast.LENGTH_SHORT).show();
                                    }
                                });
            }

            builder.create().show();
        } catch (final IllegalArgumentException e) {
            InfoItemDialog.Builder.reportErrorDuringInitialization(e, item);
        }
    }

    private void removeItemsMatchingUrl(@NonNull final String cleanUrl) {
        if (infoListAdapter == null) {
            return;
        }
        boolean removed = false;
        final Iterator<InfoItem> it = infoListAdapter.getItemsList().iterator();
        while (it.hasNext()) {
            final InfoItem entry = it.next();
            if (entry != null && entry.getUrl() != null
                    && cleanUrl.equals(entry.getUrl().trim())) {
                it.remove();
                removed = true;
            }
        }
        if (removed) {
            infoListAdapter.notifyDataSetChanged();
            savePageSnapshot();
        }
    }

    private void removeItemsMatchingChannel(@NonNull final String channelKey) {
        if (infoListAdapter == null) {
            return;
        }
        boolean removed = false;
        final Iterator<InfoItem> it = infoListAdapter.getItemsList().iterator();
        while (it.hasNext()) {
            final InfoItem entry = it.next();
            if (entry instanceof StreamInfoItem
                    && SuggestionEngine.isSameChannel((StreamInfoItem) entry, channelKey)) {
                it.remove();
                removed = true;
            }
        }
        if (removed) {
            infoListAdapter.notifyDataSetChanged();
            savePageSnapshot();
        }
    }

    @Override
    public boolean hasMoreItems() {
        return true;
    }

    @Override
    public void onCreate(final Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        if (serviceId < 0) {
            updateSelectedDefaultKiosk();
        }
    }

    @Override
    public void onResume() {
        super.onResume();

        if (serviceId != ServiceHelper.getSelectedServiceId(requireContext())) {
            if (currentWorker != null) {
                currentWorker.dispose();
            }
            updateSelectedDefaultKiosk();
            reloadContent();
        }
    }

    private void updateSelectedDefaultKiosk() {
        try {
            serviceId = ServiceHelper.getSelectedServiceId(requireContext());

            final KioskList kioskList = NewPipe.getService(serviceId).getKioskList();
            kioskId = kioskList.getDefaultKioskId();
            url = kioskList.getListLinkHandlerFactoryByType(kioskId).fromId(kioskId).getUrl();

            kioskTranslatedName = KioskTranslator.getTranslatedKioskName(kioskId, requireContext());
            name = kioskTranslatedName;

            currentInfo = null;
            currentNextPage = null;
        } catch (final ExtractionException e) {
            showError(new ErrorInfo(e, UserAction.REQUESTED_KIOSK,
                    "Loading default kiosk for selected service"));
        }
    }
}
