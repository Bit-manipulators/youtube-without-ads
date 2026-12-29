/*
 * Created by Christian Schabesberger on 02.08.16.
 * <p>
 * Copyright (C) Christian Schabesberger 2016 <chris.schabesberger@mailbox.org>
 * DownloadActivity.java is part of NewPipe.
 * <p>
 * NewPipe is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 * <p>
 * NewPipe is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU General Public License for more details.
 * <p>
 * You should have received a copy of the GNU General Public License
 * along with NewPipe.  If not, see <http://www.gnu.org/licenses/>.
 */

package org.schabi.newpipe;

import android.app.AlertDialog;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.net.Uri;
import android.text.TextUtils;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;
import android.util.TypedValue;
import android.view.KeyEvent;
import android.view.LayoutInflater;
import android.view.Menu;
import android.view.MenuItem;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.webkit.WebView;
import android.widget.AdapterView;
import android.widget.ArrayAdapter;
import android.widget.FrameLayout;
import android.widget.Spinner;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.app.ActionBar;
import androidx.appcompat.app.ActionBarDrawerToggle;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.app.ActivityCompat;
import androidx.core.content.ContextCompat;
import androidx.core.graphics.Insets;
import androidx.core.view.GravityCompat;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.core.view.WindowInsetsControllerCompat;
import androidx.drawerlayout.widget.DrawerLayout;
import androidx.fragment.app.Fragment;
import androidx.fragment.app.FragmentContainerView;
import androidx.fragment.app.FragmentManager;
import androidx.preference.PreferenceManager;

import com.google.android.material.bottomsheet.BottomSheetBehavior;
import com.google.android.material.tabs.TabLayout;

import org.schabi.newpipe.databinding.ActivityMainBinding;
import org.schabi.newpipe.databinding.DrawerHeaderBinding;
import org.schabi.newpipe.databinding.DrawerLayoutBinding;
import org.schabi.newpipe.databinding.InstanceSpinnerLayoutBinding;
import org.schabi.newpipe.databinding.ToolbarLayoutBinding;
import org.schabi.newpipe.error.ErrorUtil;
import org.schabi.newpipe.extractor.NewPipe;
import org.schabi.newpipe.extractor.ServiceList;
import org.schabi.newpipe.extractor.StreamingService;
import org.schabi.newpipe.extractor.comments.CommentsInfoItem;
import org.schabi.newpipe.extractor.exceptions.ExtractionException;
import org.schabi.newpipe.extractor.services.peertube.PeertubeInstance;
import org.schabi.newpipe.fragments.BackPressable;
import org.schabi.newpipe.fragments.MainFragment;
import org.schabi.newpipe.fragments.detail.VideoDetailFragment;
import org.schabi.newpipe.fragments.list.comments.CommentRepliesFragment;
import org.schabi.newpipe.fragments.list.search.SearchFragment;
import org.schabi.newpipe.local.feed.notifications.NotificationWorker;
import org.schabi.newpipe.local.bookmark.BookmarkFragment;
import org.schabi.newpipe.local.history.StatisticsPlaylistFragment;
import org.schabi.newpipe.player.Player;
import org.schabi.newpipe.player.event.OnKeyDownListener;
import org.schabi.newpipe.player.helper.PlayerHolder;
import org.schabi.newpipe.player.playqueue.PlayQueue;
import org.schabi.newpipe.settings.UpdateSettingsFragment;
import org.schabi.newpipe.settings.migration.MigrationManager;
import org.schabi.newpipe.util.Constants;
import org.schabi.newpipe.util.DeviceUtils;
import org.schabi.newpipe.util.KioskTranslator;
import org.schabi.newpipe.util.Localization;
import org.schabi.newpipe.util.NavigationHelper;
import org.schabi.newpipe.util.PeertubeHelper;
import org.schabi.newpipe.util.PermissionHelper;
import org.schabi.newpipe.util.ReleaseVersionUtil;
import org.schabi.newpipe.util.InfoCache;
import org.schabi.newpipe.util.SerializedCache;
import org.schabi.newpipe.util.ServiceHelper;
import org.schabi.newpipe.util.StateSaver;
import org.schabi.newpipe.util.ThemeHelper;
import org.schabi.newpipe.util.external_communication.ShareUtils;
import org.schabi.newpipe.views.FocusOverlayView;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

public class MainActivity extends AppCompatActivity {
    private static final String TAG = "MainActivity";
    @SuppressWarnings("ConstantConditions")
    public static final boolean DEBUG = !BuildConfig.BUILD_TYPE.equals("release");

    private ActivityMainBinding mainBinding;
    private DrawerHeaderBinding drawerHeaderBinding;
    private DrawerLayoutBinding drawerLayoutBinding;
    private ToolbarLayoutBinding toolbarLayoutBinding;

    private ActionBarDrawerToggle toggle;

    private boolean servicesShown = false;

    private BroadcastReceiver broadcastReceiver;

    private static final int ITEM_ID_SUBSCRIPTIONS = -1;
    private static final int ITEM_ID_FEED = -2;
    private static final int ITEM_ID_BOOKMARKS = -3;
    private static final int ITEM_ID_DOWNLOADS = -4;
    private static final int ITEM_ID_HISTORY = -5;
    private static final int ITEM_ID_SETTINGS = 0;
    private static final int ITEM_ID_DONATION = 1;
    private static final int ITEM_ID_ABOUT = 2;

    private static final int ORDER = 0;
    public static final String KEY_IS_IN_BACKGROUND = "is_in_background";

    private SharedPreferences sharedPreferences;
    private SharedPreferences.Editor sharedPrefEditor;
    /*//////////////////////////////////////////////////////////////////////////
    // Activity's LifeCycle
    //////////////////////////////////////////////////////////////////////////*/

    @Override
    protected void onCreate(final Bundle savedInstanceState) {
        if (DEBUG) {
            Log.d(TAG, "onCreate() called with: "
                    + "savedInstanceState = [" + savedInstanceState + "]");
        }

        Localization.migrateAppLanguageSettingIfNecessary(getApplicationContext());
        ThemeHelper.setDayNightMode(this);
        ThemeHelper.setTheme(this, ServiceHelper.getSelectedServiceId(this));

        // Fixes text color turning black in dark/black mode:
        // https://github.com/TeamNewPipe/NewPipe/issues/12016
        // For further reference see: https://issuetracker.google.com/issues/37124582
        if (DeviceUtils.supportsWebView()) {
            try {
                new WebView(this);
            } catch (final Throwable e) {
                if (DEBUG) {
                    Log.e(TAG, "Failed to create WebView", e);
                }
            }
        }

        super.onCreate(savedInstanceState);
        InfoCache.getInstance().init(this);
        applyTransparentSystemBars();
        sharedPreferences = PreferenceManager.getDefaultSharedPreferences(this);
        sharedPrefEditor = sharedPreferences.edit();

        mainBinding = ActivityMainBinding.inflate(getLayoutInflater());
        drawerLayoutBinding = mainBinding.drawerLayout;
        drawerHeaderBinding = DrawerHeaderBinding.bind(drawerLayoutBinding.navigation
                .getHeaderView(0));
        toolbarLayoutBinding = mainBinding.toolbarLayout;
        setContentView(mainBinding.getRoot());

        final int initialSbHeight = getStatusBarHeight();
        if (initialSbHeight > 0 && mainBinding.glassStatusBar != null) {
            final ViewGroup.LayoutParams lp = mainBinding.glassStatusBar.getLayoutParams();
            if (lp != null) {
                lp.height = initialSbHeight;
                mainBinding.glassStatusBar.setLayoutParams(lp);
            }
        }

        ViewCompat.setOnApplyWindowInsetsListener(mainBinding.getRoot(), (v, windowInsets) -> {
            try {
                final Insets statusInsets = windowInsets.getInsets(WindowInsetsCompat.Type.statusBars());
                final Insets navInsets = windowInsets.getInsets(WindowInsetsCompat.Type.navigationBars());
                if (statusInsets != null && statusInsets.top > 0) {
                    statusBarHeight = statusInsets.top;
                }
                if (mainBinding.glassStatusBar != null && statusBarHeight > 0) {
                    final ViewGroup.LayoutParams lp = mainBinding.glassStatusBar.getLayoutParams();
                    if (lp != null && lp.height != statusBarHeight) {
                        lp.height = statusBarHeight;
                        mainBinding.glassStatusBar.setLayoutParams(lp);
                    }
                }
                if (toolbarLayoutBinding != null && toolbarLayoutBinding.getRoot() != null) {
                    toolbarLayoutBinding.getRoot().setPadding(0, statusBarHeight, 0, 0);
                }
                if (mainBinding.bottomDockContainer != null) {
                    final int baseMargin = (int) android.util.TypedValue.applyDimension(
                            android.util.TypedValue.COMPLEX_UNIT_DIP, 12, getResources().getDisplayMetrics());
                    final int navBottom = navInsets != null ? navInsets.bottom : 0;
                    final ViewGroup.MarginLayoutParams lp =
                            (ViewGroup.MarginLayoutParams) mainBinding.bottomDockContainer.getLayoutParams();
                    if (lp != null) {
                        lp.bottomMargin = baseMargin + navBottom;
                        mainBinding.bottomDockContainer.setLayoutParams(lp);
                    }
                    if (mainBinding.inAppFloatingPlayer != null) {
                        final ViewGroup.MarginLayoutParams flp =
                                (ViewGroup.MarginLayoutParams) mainBinding.inAppFloatingPlayer.getLayoutParams();
                        if (flp != null) {
                            final int floatingBaseMargin = (int) android.util.TypedValue.applyDimension(
                                    android.util.TypedValue.COMPLEX_UNIT_DIP, 88, getResources().getDisplayMetrics());
                            flp.bottomMargin = floatingBaseMargin + navBottom;
                            mainBinding.inAppFloatingPlayer.setLayoutParams(flp);
                        }
                    }
                }
            } catch (final Exception e) {
                Log.e(TAG, "Error applying window insets", e);
            }
            return windowInsets;
        });

        if (!DeviceUtils.isTv(this) && savedInstanceState == null) {
            setRequestedOrientation(android.content.pm.ActivityInfo.SCREEN_ORIENTATION_USER_PORTRAIT);
        }

        if (mainBinding.mainTabLayout != null) {
            mainBinding.mainTabLayout.addOnTabSelectedListener(new TabLayout.OnTabSelectedListener() {
                private void handleTabSelection(final TabLayout.Tab tab) {
                    final Fragment currentFrag = getSupportFragmentManager().findFragmentById(R.id.fragment_holder);
                    if (currentFrag instanceof MainFragment) {
                        ((MainFragment) currentFrag).setSelectedTab(tab.getPosition());
                    } else if (currentFrag instanceof SearchFragment) {
                        if (tab.getPosition() == 0) {
                            return;
                        } else if (tab.getPosition() == 1) {
                            NavigationHelper.openBookmarksFragment(getSupportFragmentManager());
                        } else if (tab.getPosition() == 2) {
                            NavigationHelper.openStatisticFragment(getSupportFragmentManager());
                        }
                    } else if (currentFrag instanceof BookmarkFragment || currentFrag instanceof StatisticsPlaylistFragment) {
                        if (tab.getPosition() == 0) {
                            if (NavigationHelper.tryGotoSearchFragment(getSupportFragmentManager())) {
                                return;
                            }
                            NavigationHelper.gotoMainFragment(getSupportFragmentManager());
                        } else if (tab.getPosition() == 1) {
                            if (!(currentFrag instanceof BookmarkFragment)) {
                                getSupportFragmentManager().popBackStack();
                                NavigationHelper.openBookmarksFragment(getSupportFragmentManager());
                            }
                        } else if (tab.getPosition() == 2) {
                            if (!(currentFrag instanceof StatisticsPlaylistFragment)) {
                                getSupportFragmentManager().popBackStack();
                                NavigationHelper.openStatisticFragment(getSupportFragmentManager());
                            }
                        }
                    } else {
                        if (tab.getPosition() == 0) {
                            if (NavigationHelper.tryGotoSearchFragment(getSupportFragmentManager())) {
                                return;
                            }
                        }
                        MainFragment.setPendingTab(tab.getPosition());
                        NavigationHelper.gotoMainFragment(getSupportFragmentManager());
                    }
                }

                @Override
                public void onTabSelected(final TabLayout.Tab tab) {
                    handleTabSelection(tab);
                }

                @Override
                public void onTabUnselected(final TabLayout.Tab tab) { }

                @Override
                public void onTabReselected(final TabLayout.Tab tab) {
                    handleTabSelection(tab);
                }
            });
        }

        updateToolbarBranding(false);

        if (getSupportFragmentManager().getBackStackEntryCount() == 0) {
            initFragments();
        }

        setSupportActionBar(toolbarLayoutBinding.toolbar);
        if (getSupportActionBar() != null) {
            getSupportActionBar().setDisplayShowTitleEnabled(false);
            getSupportActionBar().setTitle(null);
        }
        toolbarLayoutBinding.toolbar.setTitle(null);
        if (toolbarLayoutBinding.toolbarSettingsButton != null) {
            toolbarLayoutBinding.toolbarSettingsButton.setOnClickListener(v ->
                    NavigationHelper.openSettings(this));
        }
        if (toolbarLayoutBinding.toolbarSearchContainer != null) {
            final View searchBackBtn = toolbarLayoutBinding.toolbarSearchContainer.toolbarSearchBack;
            if (searchBackBtn != null) {
                searchBackBtn.setOnClickListener(v -> onHomeButtonPressed());
            }
        }
        getSupportFragmentManager().addOnBackStackChangedListener(this::updateDrawerNavigation);
        try {
            setupDrawer();
        } catch (final Exception e) {
            ErrorUtil.showUiErrorSnackbar(this, "Setting up drawer", e);
        }
        if (DeviceUtils.isTv(this)) {
            FocusOverlayView.setupFocusObserver(this);
        }
        openMiniPlayerUponPlayerStarted();
        setupFloatingPlayer();

        try {
            final BottomSheetBehavior<FragmentContainerView> playerBottomSheetBehavior =
                    BottomSheetBehavior.from(mainBinding.fragmentPlayerHolder);
            playerBottomSheetBehavior.addBottomSheetCallback(
                    new BottomSheetBehavior.BottomSheetCallback() {
                        @Override
                        public void onStateChanged(@NonNull final View bottomSheet, final int newState) {
                            if (newState == BottomSheetBehavior.STATE_EXPANDED) {
                                hideBottomDock();
                                if (toolbarLayoutBinding != null && toolbarLayoutBinding.getRoot() != null) {
                                    toolbarLayoutBinding.getRoot().setVisibility(View.GONE);
                                }
                                setGlassStatusBarVisible(false);
                                setBarsVisible(false);
                            } else if (newState == BottomSheetBehavior.STATE_COLLAPSED
                                    || newState == BottomSheetBehavior.STATE_HIDDEN) {
                                showBottomDock();
                                if (toolbarLayoutBinding != null && toolbarLayoutBinding.getRoot() != null) {
                                    toolbarLayoutBinding.getRoot().setVisibility(View.VISIBLE);
                                    toolbarLayoutBinding.getRoot().setTranslationY(0f);
                                }
                                setBarsVisible(true);
                            }
                        }

                        @Override
                        public void onSlide(@NonNull final View bottomSheet, final float slideOffset) {
                            try {
                                if (Float.isNaN(slideOffset) || Float.isInfinite(slideOffset)) {
                                    return;
                                }
                                if (mainBinding.bottomDockContainer != null && slideOffset >= 0) {
                                    final int bottomMargin = mainBinding.bottomDockContainer.getLayoutParams() instanceof ViewGroup.MarginLayoutParams
                                            ? ((ViewGroup.MarginLayoutParams) mainBinding.bottomDockContainer.getLayoutParams()).bottomMargin : 0;
                                    final int bottomHeight = (mainBinding.bottomDockContainer.getHeight() > 0
                                            ? mainBinding.bottomDockContainer.getHeight()
                                            : (int) android.util.TypedValue.applyDimension(
                                                    android.util.TypedValue.COMPLEX_UNIT_DIP, 56,
                                                    getResources().getDisplayMetrics())) + bottomMargin;
                                    mainBinding.bottomDockContainer.setTranslationY((bottomHeight + 30) * slideOffset);
                                }
                            } catch (final Exception e) {
                                Log.e(TAG, "Error in bottom sheet onSlide", e);
                            }
                        }
                    });
        } catch (final Exception e) {
            Log.e(TAG, "Error setting up player bottom sheet callback", e);
        }

        if (PermissionHelper.checkPostNotificationsPermission(this,
                PermissionHelper.POST_NOTIFICATIONS_REQUEST_CODE)) {
            // Schedule worker for checking for new streams and creating corresponding notifications
            // if this is enabled by the user.
            NotificationWorker.initialize(this);
        }
        if (!UpdateSettingsFragment.wasUserAskedForConsent(this)
                && !App.getInstance().isFirstRun()
                && ReleaseVersionUtil.INSTANCE.isReleaseApk()) {
            UpdateSettingsFragment.askForConsentToUpdateChecks(this);
        }

        // ReleaseVersionUtil.INSTANCE.isReleaseApk() will be true only for main official build
        // We want every release build (nightly, nightly-refactor) to show the popup
        if (!DEBUG) {
            showKeepAndroidDialog();
            showApi23RequirementDialog();
        }

        MigrationManager.showUserInfoIfPresent(this);
    }

    @Override
    protected void onPostCreate(final Bundle savedInstanceState) {
        super.onPostCreate(savedInstanceState);

        final App app = App.getInstance();
        NewVersionWorker.enqueueNewVersionCheckingWork(app, false);
        checkAndShowInAppUpdatePrompt();
    }

    @Override
    protected void onStart() {
        super.onStart();
        sharedPrefEditor.putBoolean(KEY_IS_IN_BACKGROUND, false).apply();
        Log.d(TAG, "App moved to foreground");
        checkAndShowInAppUpdatePrompt();
    }

    private AlertDialog updatePromptDialog;

    public void checkAndShowInAppUpdatePrompt() {
        try {
            if (updatePromptDialog != null && updatePromptDialog.isShowing()) {
                return;
            }
            final SharedPreferences prefs = PreferenceManager.getDefaultSharedPreferences(this);
            final String latestVersion = prefs.getString("latest_available_version", null);
            final String apkUrl = prefs.getString("latest_available_apk_url", null);
            final String dismissedVersion = prefs.getString("dismissed_update_version", null);
            if (!TextUtils.isEmpty(latestVersion)
                    && !TextUtils.equals(latestVersion, dismissedVersion)) {
                if (ReleaseVersionUtil.INSTANCE.isNewerVersion(
                        latestVersion, BuildConfig.VERSION_NAME)) {
                    updatePromptDialog = new AlertDialog.Builder(this)
                            .setTitle("AdFreeYT Update Available")
                            .setMessage("Version " + latestVersion
                                    + " is available with latest bug fixes & improvements.\n\n"
                                    + "Update now with zero data loss.")
                            .setPositiveButton("Update Now", (d, w) -> {
                                final String url = !TextUtils.isEmpty(apkUrl) ? apkUrl
                                        : "https://github.com/Bit-manipulators/youtube-without-ads/releases/latest";
                                final Intent intent =
                                        new Intent(Intent.ACTION_VIEW, Uri.parse(url));
                                intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                                try {
                                    startActivity(intent);
                                } catch (final android.content.ActivityNotFoundException e) {
                                    android.widget.Toast.makeText(this,
                                            R.string.no_app_to_open_intent,
                                            android.widget.Toast.LENGTH_SHORT).show();
                                }
                            })
                            .setNegativeButton("Later", (d, w) -> {
                                prefs.edit()
                                        .putString("dismissed_update_version", latestVersion)
                                        .apply();
                                d.dismiss();
                            })
                            .setOnDismissListener(d -> updatePromptDialog = null)
                            .setCancelable(true)
                            .show();
                }
            }
        } catch (final Exception e) {
            Log.e(TAG, "Error checking in-app update prompt", e);
        }
    }

    @Override
    protected void onStop() {
        super.onStop();
        sharedPrefEditor.putBoolean(KEY_IS_IN_BACKGROUND, true).apply();
        Log.d(TAG, "App moved to background");
    }
    private void setupDrawer() throws ExtractionException {
        addDrawerMenuForCurrentService();

        toggle = new ActionBarDrawerToggle(this, mainBinding.getRoot(),
                toolbarLayoutBinding.toolbar, R.string.drawer_open, R.string.drawer_close);
        toggle.syncState();
        mainBinding.getRoot().addDrawerListener(toggle);
        mainBinding.getRoot().addDrawerListener(new DrawerLayout.SimpleDrawerListener() {
            private int lastService;

            @Override
            public void onDrawerOpened(final View drawerView) {
                lastService = ServiceHelper.getSelectedServiceId(MainActivity.this);
            }

            @Override
            public void onDrawerClosed(final View drawerView) {
                if (servicesShown) {
                    toggleServices();
                }
                if (lastService != ServiceHelper.getSelectedServiceId(MainActivity.this)) {
                    ActivityCompat.recreate(MainActivity.this);
                }
            }
        });

        drawerLayoutBinding.navigation.setNavigationItemSelectedListener(this::drawerItemSelected);
        setupDrawerHeader();
    }

    /**
     * Builds the drawer menu for the current service.
     *
     * @throws ExtractionException if the service didn't provide available kiosks
     */
    private void addDrawerMenuForCurrentService() throws ExtractionException {
        //Tabs
        drawerLayoutBinding.navigation.getMenu()
                .add(R.id.menu_tabs_group, ITEM_ID_SUBSCRIPTIONS, ORDER,
                        R.string.tab_subscriptions)
                .setIcon(R.drawable.ic_tv);
        drawerLayoutBinding.navigation.getMenu()
                .add(R.id.menu_tabs_group, ITEM_ID_FEED, ORDER, R.string.fragment_feed_title)
                .setIcon(R.drawable.ic_subscriptions);
        drawerLayoutBinding.navigation.getMenu()
                .add(R.id.menu_tabs_group, ITEM_ID_BOOKMARKS, ORDER, R.string.tab_bookmarks)
                .setIcon(R.drawable.ic_bookmark);
        drawerLayoutBinding.navigation.getMenu()
                .add(R.id.menu_tabs_group, ITEM_ID_DOWNLOADS, ORDER, R.string.downloads)
                .setIcon(R.drawable.ic_file_download);
        drawerLayoutBinding.navigation.getMenu()
                .add(R.id.menu_tabs_group, ITEM_ID_HISTORY, ORDER, R.string.action_history)
                .setIcon(R.drawable.ic_history);

        //Kiosks
        final int currentServiceId = ServiceHelper.getSelectedServiceId(this);
        final StreamingService service = NewPipe.getService(currentServiceId);

        int kioskMenuItemId = 0;

        for (final String ks : service.getKioskList().getAvailableKiosks()) {
            drawerLayoutBinding.navigation.getMenu()
                    .add(R.id.menu_kiosks_group, kioskMenuItemId, 0, KioskTranslator
                            .getTranslatedKioskName(ks, this))
                    .setIcon(KioskTranslator.getKioskIcon(ks));
            kioskMenuItemId++;
        }

        //Settings and About
        drawerLayoutBinding.navigation.getMenu()
                .add(R.id.menu_options_about_group, ITEM_ID_SETTINGS, ORDER, R.string.settings)
                .setIcon(R.drawable.ic_settings);
        drawerLayoutBinding.navigation.getMenu()
                .add(R.id.menu_options_about_group, ITEM_ID_DONATION, ORDER,
                        R.string.donation_title)
                .setIcon(R.drawable.volunteer_activism_ic);
        drawerLayoutBinding.navigation.getMenu()
                .add(R.id.menu_options_about_group, ITEM_ID_ABOUT, ORDER, R.string.tab_about)
                .setIcon(R.drawable.ic_info_outline);
    }

    private boolean drawerItemSelected(final MenuItem item) {
        final int groupId = item.getGroupId();
        if (groupId == R.id.menu_services_group) {
            changeService(item);
        } else if (groupId == R.id.menu_tabs_group) {
            tabSelected(item);
        } else if (groupId == R.id.menu_kiosks_group) {
            try {
                kioskSelected(item);
            } catch (final Exception e) {
                ErrorUtil.showUiErrorSnackbar(this, "Selecting drawer kiosk", e);
            }
        } else if (groupId == R.id.menu_options_about_group) {
            optionsAboutSelected(item);
        } else {
            return false;
        }

        mainBinding.getRoot().closeDrawers();
        return true;
    }

    private void changeService(final MenuItem item) {
        drawerLayoutBinding.navigation.getMenu()
                .getItem(ServiceHelper.getSelectedServiceId(this))
                .setChecked(false);
        ServiceHelper.setSelectedServiceId(this, item.getItemId());
        drawerLayoutBinding.navigation.getMenu()
                .getItem(ServiceHelper.getSelectedServiceId(this))
                .setChecked(true);
    }

    private void tabSelected(final MenuItem item) {
        switch (item.getItemId()) {
            case ITEM_ID_SUBSCRIPTIONS:
                NavigationHelper.openSubscriptionFragment(getSupportFragmentManager());
                break;
            case ITEM_ID_FEED:
                NavigationHelper.openFeedFragment(getSupportFragmentManager());
                break;
            case ITEM_ID_BOOKMARKS:
                NavigationHelper.openBookmarksFragment(getSupportFragmentManager());
                break;
            case ITEM_ID_DOWNLOADS:
                NavigationHelper.openDownloads(this);
                break;
            case ITEM_ID_HISTORY:
                NavigationHelper.openStatisticFragment(getSupportFragmentManager());
                break;
        }
    }

    private void kioskSelected(final MenuItem item) throws ExtractionException {
        final StreamingService currentService = ServiceHelper.getSelectedService(this);
        int kioskMenuItemId = 0;
        for (final String kioskId : currentService.getKioskList().getAvailableKiosks()) {
            if (kioskMenuItemId == item.getItemId()) {
                NavigationHelper.openKioskFragment(getSupportFragmentManager(),
                        currentService.getServiceId(), kioskId);
                break;
            }
            kioskMenuItemId++;
        }
    }

    private void optionsAboutSelected(final MenuItem item) {
        switch (item.getItemId()) {
            case ITEM_ID_SETTINGS:
                NavigationHelper.openSettings(this);
                break;
            case ITEM_ID_DONATION:
                ShareUtils.openUrlInBrowser(this, getString(R.string.donation_url));
                break;
            case ITEM_ID_ABOUT:
                NavigationHelper.openAbout(this);
                break;
        }
    }

    private void setupDrawerHeader() {
        drawerHeaderBinding.drawerArrow.setVisibility(View.GONE);
        drawerHeaderBinding.drawerHeaderActionButton.setClickable(false);
        drawerHeaderBinding.drawerHeaderActionButton.setFocusable(false);
        drawerHeaderBinding.drawerHeaderActionButton.setOnClickListener(null);

        // If the current app name is bigger than the default "NewPipe" (7 chars),
        // let the text view grow a little more as well.
        if (getString(R.string.app_name).length() > "NewPipe".length()) {
            final ViewGroup.LayoutParams layoutParams =
                    drawerHeaderBinding.drawerHeaderNewpipeTitle.getLayoutParams();
            layoutParams.width = ViewGroup.LayoutParams.WRAP_CONTENT;
            drawerHeaderBinding.drawerHeaderNewpipeTitle.setLayoutParams(layoutParams);
            drawerHeaderBinding.drawerHeaderNewpipeTitle.setMaxLines(2);
            drawerHeaderBinding.drawerHeaderNewpipeTitle.setMinWidth(getResources()
                    .getDimensionPixelSize(R.dimen.drawer_header_newpipe_title_default_width));
            drawerHeaderBinding.drawerHeaderNewpipeTitle.setMaxWidth(getResources()
                    .getDimensionPixelSize(R.dimen.drawer_header_newpipe_title_max_width));
        }
    }

    private void toggleServices() {
        // Disabled: only YouTube is supported
    }

    private void showServices() {
        final StreamingService s = ServiceList.YouTube;
        final String title = s.getServiceInfo().getName();

        drawerLayoutBinding.navigation.getMenu()
                .add(R.id.menu_services_group, s.getServiceId(), ORDER, title)
                .setIcon(ServiceHelper.getIcon(s.getServiceId()));

        drawerLayoutBinding.navigation.getMenu()
                .getItem(ServiceHelper.getSelectedServiceId(this))
                .setChecked(true);
    }

    private void enhancePeertubeMenu(final MenuItem menuItem) {
        final PeertubeInstance currentInstance = PeertubeHelper.getCurrentInstance();
        menuItem.setTitle(currentInstance.getName());
        final Spinner spinner = InstanceSpinnerLayoutBinding.inflate(LayoutInflater.from(this))
                .getRoot();
        final List<PeertubeInstance> instances = PeertubeHelper.getInstanceList(this);
        final List<String> items = new ArrayList<>();
        int defaultSelect = 0;
        for (final PeertubeInstance instance : instances) {
            items.add(instance.getName());
            if (instance.getUrl().equals(currentInstance.getUrl())) {
                defaultSelect = items.size() - 1;
            }
        }
        final ArrayAdapter<String> adapter = new ArrayAdapter<>(this,
                R.layout.instance_spinner_item, items);
        adapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
        spinner.setAdapter(adapter);
        spinner.setSelection(defaultSelect, false);
        spinner.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
            @Override
            public void onItemSelected(final AdapterView<?> parent, final View view,
                                       final int position, final long id) {
                final PeertubeInstance newInstance = instances.get(position);
                if (newInstance.getUrl().equals(PeertubeHelper.getCurrentInstance().getUrl())) {
                    return;
                }
                PeertubeHelper.selectInstance(newInstance, getApplicationContext());
                changeService(menuItem);
                mainBinding.getRoot().closeDrawers();
                new Handler(Looper.getMainLooper()).postDelayed(() -> {
                    getSupportFragmentManager().popBackStack(null,
                            FragmentManager.POP_BACK_STACK_INCLUSIVE);
                    ActivityCompat.recreate(MainActivity.this);
                }, 300);
            }

            @Override
            public void onNothingSelected(final AdapterView<?> parent) {

            }
        });
        menuItem.setActionView(spinner);
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        if (updatePromptDialog != null) {
            if (updatePromptDialog.isShowing()) {
                updatePromptDialog.dismiss();
            }
            updatePromptDialog = null;
        }
        floatingControlsHandler.removeCallbacksAndMessages(null);
        if (!isChangingConfigurations()) {
            StateSaver.clearStateFiles();
        }
        if (broadcastReceiver != null) {
            unregisterReceiver(broadcastReceiver);
        }
    }

    @Override
    protected void onResume() {
        applyTransparentSystemBars();
        // Change the date format to match the selected language on resume
        Localization.initPrettyTime(Localization.resolvePrettyTime());
        super.onResume();

        // Close drawer on return, and don't show animation,
        // so it looks like the drawer isn't open when the user returns to MainActivity
        mainBinding.getRoot().closeDrawer(GravityCompat.START, false);
        try {
            final int selectedServiceId = ServiceHelper.getSelectedServiceId(this);
            final String selectedServiceName = NewPipe.getService(selectedServiceId)
                    .getServiceInfo().getName();
            drawerHeaderBinding.drawerHeaderServiceView.setText(selectedServiceName);
            drawerHeaderBinding.drawerHeaderServiceIcon.setImageResource(ServiceHelper
                    .getIcon(selectedServiceId));

            drawerHeaderBinding.drawerHeaderServiceView.post(() -> drawerHeaderBinding
                    .drawerHeaderServiceView.setSelected(true));
            drawerHeaderBinding.drawerHeaderActionButton.setContentDescription(
                    getString(R.string.drawer_header_description) + selectedServiceName);
        } catch (final Exception e) {
            ErrorUtil.showUiErrorSnackbar(this, "Setting up service toggle", e);
        }

        if (sharedPreferences.getBoolean(Constants.KEY_THEME_CHANGE, false)) {
            if (DEBUG) {
                Log.d(TAG, "Theme has changed, recreating activity...");
            }
            sharedPrefEditor.putBoolean(Constants.KEY_THEME_CHANGE, false).apply();
            ActivityCompat.recreate(this);
        }

        if (sharedPreferences.getBoolean(Constants.KEY_MAIN_PAGE_CHANGE, false)) {
            if (DEBUG) {
                Log.d(TAG, "main page has changed, recreating main fragment...");
            }
            sharedPrefEditor.putBoolean(Constants.KEY_MAIN_PAGE_CHANGE, false).apply();
            NavigationHelper.openMainActivity(this);
        }

        final boolean isHistoryEnabled = sharedPreferences.getBoolean(
                getString(R.string.enable_watch_history_key), true);
        drawerLayoutBinding.navigation.getMenu().findItem(ITEM_ID_HISTORY)
                .setVisible(isHistoryEnabled);
    }

    @Override
    protected void onNewIntent(final Intent intent) {
        if (DEBUG) {
            Log.d(TAG, "onNewIntent() called with: intent = [" + intent + "]");
        }
        if (intent != null) {
            // Return if launched from a launcher (e.g. Nova Launcher, Pixel Launcher ...)
            // to not destroy the already created backstack
            final String action = intent.getAction();
            if ((action != null && action.equals(Intent.ACTION_MAIN))
                    && intent.hasCategory(Intent.CATEGORY_LAUNCHER)) {
                return;
            }
        }

        super.onNewIntent(intent);
        setIntent(intent);
        handleIntent(intent);
    }

    @Override
    public boolean onKeyDown(final int keyCode, final KeyEvent event) {
        final Fragment fragment = getSupportFragmentManager()
                .findFragmentById(R.id.fragment_player_holder);
        if (fragment instanceof OnKeyDownListener
                && !bottomSheetHiddenOrCollapsed()) {
            // Provide keyDown event to fragment which then sends this event
            // to the main player service
            return ((OnKeyDownListener) fragment).onKeyDown(keyCode)
                    || super.onKeyDown(keyCode, event);
        }
        return super.onKeyDown(keyCode, event);
    }

    @Override
    public void onBackPressed() {
        if (DEBUG) {
            Log.d(TAG, "onBackPressed() called");
        }

        if (DeviceUtils.isTv(this)) {
            if (mainBinding.getRoot().isDrawerOpen(drawerLayoutBinding.navigation)) {
                mainBinding.getRoot().closeDrawers();
                return;
            }
        }

        // In case bottomSheet is not visible on the screen or collapsed we can assume that the user
        // interacts with a fragment inside fragment_holder so all back presses should be
        // handled by it
        if (bottomSheetHiddenOrCollapsed()) {
            final FragmentManager fm = getSupportFragmentManager();
            final Fragment fragment = fm.findFragmentById(R.id.fragment_holder);
            // If current fragment implements BackPressable (i.e. can/wanna handle back press)
            // delegate the back press to it
            if (fragment instanceof BackPressable) {
                if (((BackPressable) fragment).onBackPressed()) {
                    return;
                }
            } else if (fragment instanceof CommentRepliesFragment) {
                // expand DetailsFragment if CommentRepliesFragment was opened
                // to show the top level comments again
                // Expand DetailsFragment if CommentRepliesFragment was opened
                // and no other CommentRepliesFragments are on top of the back stack
                // to show the top level comments again.
                openDetailFragmentFromCommentReplies(fm, false);
            }

        } else {
            final Fragment fragmentPlayer = getSupportFragmentManager()
                    .findFragmentById(R.id.fragment_player_holder);
            // If current fragment implements BackPressable (i.e. can/wanna handle back press)
            // delegate the back press to it
            if (fragmentPlayer instanceof BackPressable) {
                if (!((BackPressable) fragmentPlayer).onBackPressed()) {
                    if (fragmentPlayer instanceof VideoDetailFragment) {
                        ((VideoDetailFragment) fragmentPlayer).minimizeToFloatingPlayer();
                    } else {
                        BottomSheetBehavior.from(mainBinding.fragmentPlayerHolder)
                                .setState(BottomSheetBehavior.STATE_HIDDEN);
                    }
                }
                return;
            }
        }

        if (getSupportFragmentManager().getBackStackEntryCount() <= 1) {
            if (isFloatingPlayerActive()) {
                closeFloatingPlayer();
            }
            finish();
        } else {
            try {
                super.onBackPressed();
            } catch (final Exception e) {
                NavigationHelper.gotoMainFragment(getSupportFragmentManager());
            }
        }
    }

    @Override
    public void onRequestPermissionsResult(final int requestCode,
                                           @NonNull final String[] permissions,
                                           @NonNull final int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        for (final int i : grantResults) {
            if (i == PackageManager.PERMISSION_DENIED) {
                return;
            }
        }
        switch (requestCode) {
            case PermissionHelper.DOWNLOADS_REQUEST_CODE:
                NavigationHelper.openDownloads(this);
                break;
            case PermissionHelper.DOWNLOAD_DIALOG_REQUEST_CODE:
                final Fragment fragment = getSupportFragmentManager()
                        .findFragmentById(R.id.fragment_player_holder);
                if (fragment instanceof VideoDetailFragment) {
                    ((VideoDetailFragment) fragment).openDownloadDialog();
                }
                break;
            case PermissionHelper.POST_NOTIFICATIONS_REQUEST_CODE:
                NotificationWorker.initialize(this);
                break;
        }
    }

    /**
     * Implement the following diagram behavior for the up button:
     * <pre>
     *              +---------------+
     *              |  Main Screen  +----+
     *              +-------+-------+    |
     *                      |            |
     *                      ▲ Up         | Search Button
     *                      |            |
     *                 +----+-----+      |
     *    +------------+  Search  |◄-----+
     *    |            +----+-----+
     *    |   Open          |
     *    |  something      ▲ Up
     *    |                 |
     *    |    +------------+-------------+
     *    |    |                          |
     *    |    |  Video    <->  Channel   |
     *    +---►|  Channel  <->  Playlist  |
     *         |  Video    <->  ....      |
     *         |                          |
     *         +--------------------------+
     * </pre>
     */
    private void onHomeButtonPressed() {
        final FragmentManager fm = getSupportFragmentManager();
        final Fragment fragment = fm.findFragmentById(R.id.fragment_holder);

        if (fragment instanceof CommentRepliesFragment) {
            // Expand DetailsFragment if CommentRepliesFragment was opened
            // and no other CommentRepliesFragments are on top of the back stack
            // to show the top level comments again.
            openDetailFragmentFromCommentReplies(fm, true);
        } else if (fragment instanceof SearchFragment) {
            if (!((SearchFragment) fragment).onBackPressed()) {
                NavigationHelper.gotoMainFragment(fm);
            }
        } else if (!NavigationHelper.tryGotoSearchFragment(fm)) {
            // If search fragment wasn't found in the backstack go to the main fragment
            NavigationHelper.gotoMainFragment(fm);
        }
    }

    /*//////////////////////////////////////////////////////////////////////////
    // Menu
    //////////////////////////////////////////////////////////////////////////*/

    @Override
    public boolean onCreateOptionsMenu(final Menu menu) {
        if (DEBUG) {
            Log.d(TAG, "onCreateOptionsMenu() called with: menu = [" + menu + "]");
        }
        super.onCreateOptionsMenu(menu);

        final Fragment fragment =
                getSupportFragmentManager().findFragmentById(R.id.fragment_holder);
        if (!(fragment instanceof SearchFragment)) {
            toolbarLayoutBinding.toolbarSearchContainer.getRoot().setVisibility(View.GONE);
        }

        final ActionBar actionBar = getSupportActionBar();
        if (actionBar != null) {
            actionBar.setDisplayHomeAsUpEnabled(false);
        }

        updateDrawerNavigation();

        return true;
    }

    @Override
    public boolean onOptionsItemSelected(@NonNull final MenuItem item) {
        if (DEBUG) {
            Log.d(TAG, "onOptionsItemSelected() called with: item = [" + item + "]");
        }

        if (item.getItemId() == android.R.id.home) {
            onHomeButtonPressed();
            return true;
        }
        return super.onOptionsItemSelected(item);
    }

    /*//////////////////////////////////////////////////////////////////////////
    // Init
    //////////////////////////////////////////////////////////////////////////*/

    private void initFragments() {
        if (DEBUG) {
            Log.d(TAG, "initFragments() called");
        }
        StateSaver.clearStateFiles();
        if (getIntent() != null && getIntent().hasExtra(Constants.KEY_LINK_TYPE)) {
            // When user watch a video inside popup and then tries to open the video in main player
            // while the app is closed he will see a blank fragment on place of kiosk.
            // Let's open it first
            if (getSupportFragmentManager().getBackStackEntryCount() == 0) {
                NavigationHelper.openMainFragment(getSupportFragmentManager());
            }

            handleIntent(getIntent());
        } else {
            NavigationHelper.gotoMainFragment(getSupportFragmentManager());
        }
    }

    /*//////////////////////////////////////////////////////////////////////////
    // Bars Visibility & Scroll Animation
    //////////////////////////////////////////////////////////////////////////*/

    private boolean areBarsVisible = true;

    public int getActionBarHeight() {
        final android.util.TypedValue tv = new android.util.TypedValue();
        if (getTheme().resolveAttribute(android.R.attr.actionBarSize, tv, true)) {
            return android.util.TypedValue.complexToDimensionPixelSize(tv.data, getResources().getDisplayMetrics());
        }
        return (int) android.util.TypedValue.applyDimension(
                android.util.TypedValue.COMPLEX_UNIT_DIP, 56, getResources().getDisplayMetrics());
    }

    public void setBarsVisible(final boolean visible) {
        if (areBarsVisible == visible) {
            return;
        }
        if (visible && !bottomSheetHiddenOrCollapsed()) {
            return;
        }
        areBarsVisible = visible;

        // Animate Top Bar (Toolbar Layout)
        final View topBar = toolbarLayoutBinding != null ? toolbarLayoutBinding.getRoot() : null;
        if (topBar != null) {
            topBar.animate().cancel();
            final int topHeight = topBar.getHeight() > 0 ? topBar.getHeight() : getActionBarHeight();
            if (visible) {
                topBar.animate()
                        .translationY(0f)
                        .setDuration(250)
                        .setInterpolator(new android.view.animation.DecelerateInterpolator(1.8f))
                        .start();
            } else {
                topBar.animate()
                        .translationY(-topHeight)
                        .setDuration(250)
                        .setInterpolator(new android.view.animation.AccelerateInterpolator(1.5f))
                        .start();
            }
        }

        // Animate Bottom Dock
        if (mainBinding.bottomDockContainer != null) {
            mainBinding.bottomDockContainer.animate().cancel();
            if (!bottomSheetHiddenOrCollapsed()) {
                mainBinding.bottomDockContainer.setVisibility(View.GONE);
            } else {
                final int bottomMargin = mainBinding.bottomDockContainer.getLayoutParams() instanceof ViewGroup.MarginLayoutParams
                        ? ((ViewGroup.MarginLayoutParams) mainBinding.bottomDockContainer.getLayoutParams()).bottomMargin : 0;
                final int bottomHeight = (mainBinding.bottomDockContainer.getHeight() > 0
                        ? mainBinding.bottomDockContainer.getHeight()
                        : (int) android.util.TypedValue.applyDimension(android.util.TypedValue.COMPLEX_UNIT_DIP, 56,
                                getResources().getDisplayMetrics())) + bottomMargin;
                if (visible) {
                    mainBinding.bottomDockContainer.setVisibility(View.VISIBLE);
                    mainBinding.bottomDockContainer.animate()
                            .translationY(0f)
                            .setDuration(250)
                            .setInterpolator(new android.view.animation.DecelerateInterpolator(1.8f))
                            .start();
                } else {
                    mainBinding.bottomDockContainer.animate()
                            .translationY(bottomHeight + 30)
                            .setDuration(250)
                            .setInterpolator(new android.view.animation.AccelerateInterpolator(1.5f))
                            .start();
                }
            }
        }

        final Fragment currentFragment = getSupportFragmentManager().findFragmentById(R.id.fragment_holder);
        if (currentFragment instanceof SearchFragment) {
            ((SearchFragment) currentFragment).onBarsVisibilityChanged(visible);
        }
    }

    public void hideBottomDock() {
        if (mainBinding != null && mainBinding.bottomDockContainer != null) {
            mainBinding.bottomDockContainer.animate().cancel();
            mainBinding.bottomDockContainer.setVisibility(View.GONE);
        }
    }

    public void showBottomDock() {
        if (mainBinding != null && mainBinding.bottomDockContainer != null) {
            if (!bottomSheetHiddenOrCollapsed()) {
                mainBinding.bottomDockContainer.setVisibility(View.GONE);
                return;
            }
            mainBinding.bottomDockContainer.setVisibility(View.VISIBLE);
            mainBinding.bottomDockContainer.setTranslationY(0f);
        }
    }

    @Override
    public void onConfigurationChanged(@NonNull final android.content.res.Configuration newConfig) {
        super.onConfigurationChanged(newConfig);
        final Fragment fragmentPlayer = getSupportFragmentManager()
                .findFragmentById(R.id.fragment_player_holder);
        boolean isFullscreen = false;
        if (fragmentPlayer instanceof VideoDetailFragment) {
            isFullscreen = ((VideoDetailFragment) fragmentPlayer).isFullscreen();
        }
        if (!DeviceUtils.isTv(this) && !isFullscreen) {
            setRequestedOrientation(android.content.pm.ActivityInfo.SCREEN_ORIENTATION_USER_PORTRAIT);
        }
    }

    public org.schabi.newpipe.views.ScrollableTabLayout getMainTabLayout() {
        return mainBinding != null ? mainBinding.mainTabLayout : null;
    }

    public FrameLayout getBottomDockContainer() {
        return mainBinding != null ? mainBinding.bottomDockContainer : null;
    }

    /*//////////////////////////////////////////////////////////////////////////
    // Utils
    //////////////////////////////////////////////////////////////////////////*/

    private void updateDrawerNavigation() {
        if (getSupportActionBar() == null) {
            return;
        }

        final Fragment fragment = getSupportFragmentManager()
                .findFragmentById(R.id.fragment_holder);
        final View holder = findViewById(R.id.fragment_holder);
        if (fragment instanceof MainFragment) {
            if (toolbarLayoutBinding.toolbarSearchContainer != null) {
                toolbarLayoutBinding.toolbarSearchContainer.getRoot().setVisibility(View.GONE);
            }
            if (toolbarLayoutBinding.toolbarTitleContainer != null) {
                toolbarLayoutBinding.toolbarTitleContainer.setVisibility(View.VISIBLE);
            }
            getSupportActionBar().setDisplayShowTitleEnabled(false);
            getSupportActionBar().setTitle(null);
            toolbarLayoutBinding.toolbar.setTitle(null);
            getSupportActionBar().setDisplayHomeAsUpEnabled(false);
            toolbarLayoutBinding.toolbar.setNavigationIcon(null);
            mainBinding.getRoot().setDrawerLockMode(DrawerLayout.LOCK_MODE_UNDEFINED);

            final MainFragment mainFragment = (MainFragment) fragment;
            updateToolbarBranding(mainFragment.isCurrentTabHistory());

            if (holder != null && holder.getLayoutParams() instanceof androidx.coordinatorlayout.widget.CoordinatorLayout.LayoutParams) {
                final var lp = (androidx.coordinatorlayout.widget.CoordinatorLayout.LayoutParams) holder.getLayoutParams();
                if (lp.topMargin != 0) {
                    lp.topMargin = 0;
                    holder.setLayoutParams(lp);
                }
            }
        } else if (fragment instanceof SearchFragment) {
            if (toolbarLayoutBinding.toolbarTitleContainer != null) {
                toolbarLayoutBinding.toolbarTitleContainer.setVisibility(View.GONE);
            }
            if (toolbarLayoutBinding.toolbarSearchContainer != null) {
                toolbarLayoutBinding.toolbarSearchContainer.getRoot().setVisibility(View.VISIBLE);
            }
            getSupportActionBar().setDisplayShowTitleEnabled(false);
            getSupportActionBar().setTitle(null);
            toolbarLayoutBinding.toolbar.setTitle(null);
            getSupportActionBar().setDisplayHomeAsUpEnabled(true);
            toolbarLayoutBinding.toolbar.setNavigationOnClickListener(v -> onHomeButtonPressed());
            mainBinding.getRoot().setDrawerLockMode(DrawerLayout.LOCK_MODE_LOCKED_CLOSED);
            updateToolbarBranding(false);

            if (holder != null && holder.getLayoutParams() instanceof androidx.coordinatorlayout.widget.CoordinatorLayout.LayoutParams) {
                final var lp = (androidx.coordinatorlayout.widget.CoordinatorLayout.LayoutParams) holder.getLayoutParams();
                if (lp.topMargin != 0) {
                    lp.topMargin = 0;
                    holder.setLayoutParams(lp);
                }
            }
        } else if (fragment instanceof StatisticsPlaylistFragment) {
            if (toolbarLayoutBinding.toolbarTitleContainer != null) {
                toolbarLayoutBinding.toolbarTitleContainer.setVisibility(View.VISIBLE);
            }
            updateToolbarBranding(true);
            getSupportActionBar().setDisplayShowTitleEnabled(false);
            mainBinding.getRoot().setDrawerLockMode(DrawerLayout.LOCK_MODE_LOCKED_CLOSED);
            getSupportActionBar().setDisplayHomeAsUpEnabled(true);
            toolbarLayoutBinding.toolbar.setNavigationOnClickListener(v -> onHomeButtonPressed());

            if (holder != null && holder.getLayoutParams() instanceof androidx.coordinatorlayout.widget.CoordinatorLayout.LayoutParams) {
                final var lp = (androidx.coordinatorlayout.widget.CoordinatorLayout.LayoutParams) holder.getLayoutParams();
                final int actionBarHeight = getActionBarHeight();
                if (lp.topMargin != actionBarHeight) {
                    lp.topMargin = actionBarHeight;
                    holder.setLayoutParams(lp);
                }
            }
        } else {
            updateToolbarBranding(false);
            if (toolbarLayoutBinding.toolbarTitleContainer != null) {
                toolbarLayoutBinding.toolbarTitleContainer.setVisibility(View.GONE);
            }
            getSupportActionBar().setDisplayShowTitleEnabled(true);
            mainBinding.getRoot().setDrawerLockMode(DrawerLayout.LOCK_MODE_LOCKED_CLOSED);
            getSupportActionBar().setDisplayHomeAsUpEnabled(true);
            toolbarLayoutBinding.toolbar.setNavigationOnClickListener(v -> onHomeButtonPressed());

            if (holder != null && holder.getLayoutParams() instanceof androidx.coordinatorlayout.widget.CoordinatorLayout.LayoutParams) {
                final var lp = (androidx.coordinatorlayout.widget.CoordinatorLayout.LayoutParams) holder.getLayoutParams();
                final int actionBarHeight = getActionBarHeight();
                if (lp.topMargin != actionBarHeight) {
                    lp.topMargin = actionBarHeight;
                    holder.setLayoutParams(lp);
                }
            }
        }
        if (mainBinding != null && mainBinding.mainTabLayout != null) {
            int targetTab = -1;
            if (fragment instanceof MainFragment) {
                targetTab = ((MainFragment) fragment).getSelectedTab();
            } else if (fragment instanceof SearchFragment) {
                targetTab = 0;
            } else if (fragment instanceof BookmarkFragment) {
                targetTab = 1;
            } else if (fragment instanceof StatisticsPlaylistFragment) {
                targetTab = 2;
            }
            if (targetTab >= 0 && targetTab < mainBinding.mainTabLayout.getTabCount()) {
                final com.google.android.material.tabs.TabLayout.Tab tab =
                        mainBinding.mainTabLayout.getTabAt(targetTab);
                if (tab != null && !tab.isSelected()) {
                    tab.select();
                }
            }
        }
        setBarsVisible(true);
    }

    public void updateToolbarBranding(final boolean isHistoryPage) {
        if (toolbarLayoutBinding == null) {
            return;
        }
        if (toolbarLayoutBinding.toolbarSettingsButton != null) {
            toolbarLayoutBinding.toolbarSettingsButton.setVisibility(
                    isHistoryPage ? View.VISIBLE : View.GONE);
        }
        if (toolbarLayoutBinding.toolbarLogo != null) {
            toolbarLayoutBinding.toolbarLogo.setVisibility(
                    isHistoryPage ? View.VISIBLE : View.GONE);
        }
    }

    public static final int STATUS_BAR_COLOR_70_TRANSPARENT = Color.argb(0x4D, 0x00, 0x00, 0x00);
    private int statusBarHeight = 0;

    public int getStatusBarHeight() {
        if (statusBarHeight > 0) {
            return statusBarHeight;
        }
        final int resId = getResources().getIdentifier("status_bar_height", "dimen", "android");
        return resId > 0 ? getResources().getDimensionPixelSize(resId) : 0;
    }

    public void applyTransparentSystemBars() {
        try {
            WindowCompat.setDecorFitsSystemWindows(getWindow(), false);
            getWindow().setStatusBarColor(Color.TRANSPARENT);
            getWindow().setNavigationBarColor(Color.TRANSPARENT);
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                getWindow().setStatusBarContrastEnforced(false);
                getWindow().setNavigationBarContrastEnforced(false);
            }

            final WindowInsetsControllerCompat insetsController =
                    WindowCompat.getInsetsController(getWindow(), getWindow().getDecorView());
            if (insetsController != null) {
                final boolean isLight = ThemeHelper.isLightThemeSelected(this);
                insetsController.setAppearanceLightStatusBars(isLight);
                insetsController.setAppearanceLightNavigationBars(isLight);
            }
        } catch (final Exception e) {
            Log.e(TAG, "Error applying transparent system bars", e);
        }
    }

    public void setGlassStatusBarVisible(final boolean visible) {
        if (mainBinding != null && mainBinding.glassStatusBar != null) {
            mainBinding.glassStatusBar.setVisibility(visible ? View.VISIBLE : View.GONE);
        }
    }

    private void handleIntent(final Intent intent) {
        try {
            if (DEBUG) {
                Log.d(TAG, "handleIntent() called with: intent = [" + intent + "]");
            }

            if (intent.hasExtra(Constants.KEY_LINK_TYPE)) {
                final String url = intent.getStringExtra(Constants.KEY_URL);
                final int serviceId = intent.getIntExtra(Constants.KEY_SERVICE_ID, 0);
                String title = intent.getStringExtra(Constants.KEY_TITLE);
                if (title == null) {
                    title = "";
                }

                final StreamingService.LinkType linkType = ((StreamingService.LinkType) intent
                        .getSerializableExtra(Constants.KEY_LINK_TYPE));
                assert linkType != null;
                switch (linkType) {
                    case STREAM:
                        final String intentCacheKey = intent.getStringExtra(
                                Player.PLAY_QUEUE_KEY);
                        final PlayQueue playQueue = intentCacheKey != null
                                ? SerializedCache.getInstance()
                                .take(intentCacheKey, PlayQueue.class)
                                : null;

                        final boolean switchingPlayers = intent.getBooleanExtra(
                                VideoDetailFragment.KEY_SWITCHING_PLAYERS, false);
                        NavigationHelper.openVideoDetailFragment(
                                getApplicationContext(), getSupportFragmentManager(),
                                serviceId, url, title, playQueue, switchingPlayers);
                        break;
                    case CHANNEL:
                        NavigationHelper.openChannelFragment(getSupportFragmentManager(),
                                serviceId, url, title);
                        break;
                    case PLAYLIST:
                        NavigationHelper.openPlaylistFragment(getSupportFragmentManager(),
                                serviceId, url, title);
                        break;
                }
            } else if (intent.hasExtra(Constants.KEY_OPEN_SEARCH)) {
                String searchString = intent.getStringExtra(Constants.KEY_SEARCH_STRING);
                if (searchString == null) {
                    searchString = "";
                }
                final int serviceId = intent.getIntExtra(Constants.KEY_SERVICE_ID, 0);
                NavigationHelper.openSearchFragment(
                        getSupportFragmentManager(),
                        serviceId,
                        searchString);

            } else {
                NavigationHelper.gotoMainFragment(getSupportFragmentManager());
            }
        } catch (final Exception e) {
            ErrorUtil.showUiErrorSnackbar(this, "Handling intent", e);
        }
    }

    private void openMiniPlayerIfMissing() {
        // Disabled: do not show bottom mini player panel
    }

    /*//////////////////////////////////////////////////////////////////////////
    // In-App Floating Mini Player
    //////////////////////////////////////////////////////////////////////////*/

    private float floatingPlayerPrevTouchX, floatingPlayerPrevTouchY;
    private float floatingPlayerStartX, floatingPlayerStartY;
    private boolean floatingPlayerIsDragging;
    private boolean isFloatingPlayerActive = false;
    private final Handler floatingControlsHandler = new Handler(Looper.getMainLooper());
    private final Runnable hideFloatingControlsRunnable = () -> hideFloatingPlayerControls();

    private void setupFloatingPlayer() {
        mainBinding.floatingPlayerCloseButton.setOnClickListener(v -> closeFloatingPlayer());
        mainBinding.floatingPlayerPlayPauseButton.setOnClickListener(v -> toggleFloatingPlayerPlayPause());

        final int touchSlop = (int) TypedValue.applyDimension(
                TypedValue.COMPLEX_UNIT_DIP, 8, getResources().getDisplayMetrics());

        mainBinding.floatingPlayerTouchTarget.setOnTouchListener((v, event) -> {
            final View playerView = mainBinding.inAppFloatingPlayer;
            switch (event.getAction()) {
                case MotionEvent.ACTION_DOWN:
                    floatingPlayerPrevTouchX = event.getRawX();
                    floatingPlayerPrevTouchY = event.getRawY();
                    floatingPlayerStartX = event.getRawX();
                    floatingPlayerStartY = event.getRawY();
                    floatingPlayerIsDragging = false;
                    return true;

                case MotionEvent.ACTION_MOVE:
                    final float moveDeltaX = event.getRawX() - floatingPlayerPrevTouchX;
                    final float moveDeltaY = event.getRawY() - floatingPlayerPrevTouchY;
                    floatingPlayerPrevTouchX = event.getRawX();
                    floatingPlayerPrevTouchY = event.getRawY();

                    if (Math.abs(event.getRawX() - floatingPlayerStartX) > touchSlop
                            || Math.abs(event.getRawY() - floatingPlayerStartY) > touchSlop) {
                        floatingPlayerIsDragging = true;
                    }

                    if (floatingPlayerIsDragging) {
                        final View parent = (View) playerView.getParent();
                        if (parent != null) {
                            float newTransX = playerView.getTranslationX() + moveDeltaX;
                            float newTransY = playerView.getTranslationY() + moveDeltaY;

                            final float minTransX = -playerView.getLeft();
                            final float maxTransX = parent.getWidth() - playerView.getRight();
                            final float minTransY = -playerView.getTop();
                            final float maxTransY = parent.getHeight() - playerView.getBottom()
                                    - TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, 92, getResources().getDisplayMetrics());

                            newTransX = Math.max(minTransX, Math.min(newTransX, maxTransX));
                            newTransY = Math.max(minTransY, Math.min(newTransY, maxTransY));

                            playerView.setTranslationX(newTransX);
                            playerView.setTranslationY(newTransY);
                        }
                    }
                    return true;

                case MotionEvent.ACTION_UP:
                    if (!floatingPlayerIsDragging) {
                        if (mainBinding.floatingPlayerControls.getVisibility() != View.VISIBLE
                                || mainBinding.floatingPlayerControls.getAlpha() < 0.5f) {
                            showFloatingPlayerControls();
                        } else {
                            expandFromFloatingPlayer();
                        }
                    }
                    return true;

                default:
                    return false;
            }
        });
    }

    public void showFloatingPlayerControls() {
        if (mainBinding == null) {
            return;
        }
        floatingControlsHandler.removeCallbacks(hideFloatingControlsRunnable);
        mainBinding.floatingPlayerControls.setVisibility(View.VISIBLE);
        mainBinding.floatingPlayerControls.animate()
                .alpha(1.0f)
                .setDuration(150)
                .start();
        floatingControlsHandler.postDelayed(hideFloatingControlsRunnable, 2000);
    }

    public void hideFloatingPlayerControls() {
        if (mainBinding == null) {
            return;
        }
        mainBinding.floatingPlayerControls.animate()
                .alpha(0.0f)
                .setDuration(200)
                .withEndAction(() -> {
                    if (mainBinding != null) {
                        mainBinding.floatingPlayerControls.setVisibility(View.GONE);
                    }
                })
                .start();
    }

    public boolean isFloatingPlayerActive() {
        return isFloatingPlayerActive;
    }

    public void showFloatingPlayer() {
        if (isFloatingPlayerActive) {
            return;
        }
        final Fragment fragmentPlayer = getSupportFragmentManager()
                .findFragmentById(R.id.fragment_player_holder);
        if (!(fragmentPlayer instanceof VideoDetailFragment)) {
            return;
        }
        final VideoDetailFragment detailFragment = (VideoDetailFragment) fragmentPlayer;

        isFloatingPlayerActive = true;
        mainBinding.inAppFloatingPlayer.setTranslationX(0f);
        mainBinding.inAppFloatingPlayer.setTranslationY(0f);
        mainBinding.inAppFloatingPlayer.setVisibility(View.VISIBLE);

        // Hide the full bottom sheet
        try {
            final BottomSheetBehavior<FragmentContainerView> bottomSheetBehavior =
                    BottomSheetBehavior.from(mainBinding.fragmentPlayerHolder);
            bottomSheetBehavior.setState(BottomSheetBehavior.STATE_HIDDEN);
        } catch (final Exception e) {
            Log.e(TAG, "Error hiding bottom sheet", e);
        }

        setBarsVisible(true);

        try {
            final View playerView = detailFragment.detachPlayerViewForFloating();
            if (playerView != null) {
                if (playerView.getParent() instanceof ViewGroup) {
                    ((ViewGroup) playerView.getParent()).removeView(playerView);
                }
                mainBinding.floatingPlayerContainer.removeAllViews();
                mainBinding.floatingPlayerContainer.addView(playerView);
                updateFloatingPlayerPlayPauseButton();
                showFloatingPlayerControls();
            } else {
                isFloatingPlayerActive = false;
                mainBinding.inAppFloatingPlayer.setVisibility(View.GONE);
            }
        } catch (final Exception e) {
            Log.e(TAG, "Error detaching/attaching player view for floating", e);
            isFloatingPlayerActive = false;
            if (mainBinding != null && mainBinding.inAppFloatingPlayer != null) {
                mainBinding.inAppFloatingPlayer.setVisibility(View.GONE);
            }
        }
    }

    public void expandFromFloatingPlayer() {
        floatingControlsHandler.removeCallbacks(hideFloatingControlsRunnable);
        isFloatingPlayerActive = false;
        if (mainBinding != null) {
            mainBinding.inAppFloatingPlayer.setVisibility(View.GONE);
            mainBinding.floatingPlayerContainer.removeAllViews();
        }

        try {
            final Fragment fragmentPlayer = getSupportFragmentManager()
                    .findFragmentById(R.id.fragment_player_holder);
            if (fragmentPlayer instanceof VideoDetailFragment) {
                final VideoDetailFragment detailFragment = (VideoDetailFragment) fragmentPlayer;
                detailFragment.attachPlayerViewFromFloating();
                detailFragment.updateLayoutInsets();
            }
        } catch (final Exception e) {
            Log.e(TAG, "Error attaching player view on expand", e);
        }

        try {
            final BottomSheetBehavior<FragmentContainerView> bottomSheetBehavior =
                    BottomSheetBehavior.from(mainBinding.fragmentPlayerHolder);
            bottomSheetBehavior.setState(BottomSheetBehavior.STATE_EXPANDED);
        } catch (final Exception e) {
            Log.e(TAG, "Error expanding bottom sheet", e);
        }
        setBarsVisible(false);
    }

    public void onExpandingMainPlayer() {
        hideBottomDock();
        if (toolbarLayoutBinding != null && toolbarLayoutBinding.getRoot() != null) {
            toolbarLayoutBinding.getRoot().setVisibility(View.GONE);
        }
        if (isFloatingPlayerActive()) {
            floatingControlsHandler.removeCallbacks(hideFloatingControlsRunnable);
            isFloatingPlayerActive = false;
            if (mainBinding != null) {
                mainBinding.inAppFloatingPlayer.setVisibility(View.GONE);
                mainBinding.floatingPlayerContainer.removeAllViews();
            }
            try {
                final Fragment fragmentPlayer = getSupportFragmentManager()
                        .findFragmentById(R.id.fragment_player_holder);
                if (fragmentPlayer instanceof VideoDetailFragment) {
                    final VideoDetailFragment detailFragment = (VideoDetailFragment) fragmentPlayer;
                    detailFragment.attachPlayerViewFromFloating();
                    detailFragment.updateLayoutInsets();
                }
            } catch (final Exception e) {
                Log.e(TAG, "Error attaching player view on expanding", e);
            }
        }
    }

    public void closeFloatingPlayer() {
        floatingControlsHandler.removeCallbacks(hideFloatingControlsRunnable);
        isFloatingPlayerActive = false;
        if (mainBinding != null) {
            mainBinding.inAppFloatingPlayer.setVisibility(View.GONE);
            mainBinding.floatingPlayerContainer.removeAllViews();
            showBottomDock();
        }
        if (toolbarLayoutBinding != null && toolbarLayoutBinding.getRoot() != null) {
            toolbarLayoutBinding.getRoot().setVisibility(View.VISIBLE);
            toolbarLayoutBinding.getRoot().setTranslationY(0f);
        }

        try {
            final Fragment fragmentPlayer = getSupportFragmentManager()
                    .findFragmentById(R.id.fragment_player_holder);
            if (fragmentPlayer instanceof VideoDetailFragment) {
                final VideoDetailFragment detailFragment = (VideoDetailFragment) fragmentPlayer;
                detailFragment.cleanUp();
            }
        } catch (final Exception e) {
            Log.e(TAG, "Error cleaning up detail fragment on close", e);
        }

        try {
            PlayerHolder.getInstance().stopService();
        } catch (final Exception e) {
            Log.e(TAG, "Error stopping player service", e);
        }
    }

    public void toggleFloatingPlayerPlayPause() {
        final Fragment fragmentPlayer = getSupportFragmentManager()
                .findFragmentById(R.id.fragment_player_holder);
        if (fragmentPlayer instanceof VideoDetailFragment) {
            final VideoDetailFragment detailFragment = (VideoDetailFragment) fragmentPlayer;
            detailFragment.togglePlayPause();
            updateFloatingPlayerPlayPauseButton();
            floatingControlsHandler.removeCallbacks(hideFloatingControlsRunnable);
            floatingControlsHandler.postDelayed(hideFloatingControlsRunnable, 2000);
        }
    }

    public void updateFloatingPlayerPlayPauseButton() {
        if (mainBinding == null) {
            return;
        }
        final Fragment fragmentPlayer = getSupportFragmentManager()
                .findFragmentById(R.id.fragment_player_holder);
        boolean isPlaying = false;
        if (fragmentPlayer instanceof VideoDetailFragment) {
            isPlaying = ((VideoDetailFragment) fragmentPlayer).isPlaying();
        }
        mainBinding.floatingPlayerPlayPauseButton.setImageResource(
                isPlaying ? R.drawable.ic_pause : R.drawable.ic_play_arrow);
    }

    private void openMiniPlayerUponPlayerStarted() {
        if (getIntent().getSerializableExtra(Constants.KEY_LINK_TYPE)
                == StreamingService.LinkType.STREAM) {
            // handleIntent() already takes care of opening video detail fragment
            // due to an intent containing a STREAM link
            return;
        }

        if (PlayerHolder.getInstance().isPlayerOpen()) {
            // if the player is already open, no need for a broadcast receiver
            openMiniPlayerIfMissing();
        } else {
            // listen for player start intent being sent around
            broadcastReceiver = new BroadcastReceiver() {
                @Override
                public void onReceive(final Context context, final Intent intent) {
                    if (Objects.equals(intent.getAction(),
                            VideoDetailFragment.ACTION_PLAYER_STARTED)
                            && PlayerHolder.getInstance().isPlayerOpen()) {
                        openMiniPlayerIfMissing();
                        // At this point the player is added 100%, we can unregister. Other actions
                        // are useless since the fragment will not be removed after that.
                        unregisterReceiver(broadcastReceiver);
                        broadcastReceiver = null;
                    }
                }
            };
            final IntentFilter intentFilter = new IntentFilter();
            intentFilter.addAction(VideoDetailFragment.ACTION_PLAYER_STARTED);
            ContextCompat.registerReceiver(this, broadcastReceiver, intentFilter,
                    ContextCompat.RECEIVER_EXPORTED);

            // If the PlayerHolder is not bound yet, but the service is running, try to bind to it.
            // Once the connection is established, the ACTION_PLAYER_STARTED will be sent.
            PlayerHolder.getInstance().tryBindIfNeeded(this);
        }
    }

    private void openDetailFragmentFromCommentReplies(
            @NonNull final FragmentManager fm,
            final boolean popBackStack
    ) {
        // obtain the name of the fragment under the replies fragment that's going to be popped
        @Nullable final String fragmentUnderEntryName;
        if (fm.getBackStackEntryCount() < 2) {
            fragmentUnderEntryName = null;
        } else {
            fragmentUnderEntryName = fm.getBackStackEntryAt(fm.getBackStackEntryCount() - 2)
                    .getName();
        }

        // the root comment is the comment for which the user opened the replies page
        @Nullable final CommentRepliesFragment repliesFragment =
                (CommentRepliesFragment) fm.findFragmentByTag(CommentRepliesFragment.TAG);
        @Nullable final CommentsInfoItem rootComment =
                repliesFragment == null ? null : repliesFragment.getCommentsInfoItem();

        // sometimes this function pops the backstack, other times it's handled by the system
        if (popBackStack) {
            fm.popBackStackImmediate();
        }

        // only expand the bottom sheet back if there are no more nested comment replies fragments
        // stacked under the one that is currently being popped
        if (CommentRepliesFragment.TAG.equals(fragmentUnderEntryName)) {
            return;
        }

        final BottomSheetBehavior<FragmentContainerView> behavior = BottomSheetBehavior
                .from(mainBinding.fragmentPlayerHolder);
        // do not return to the comment if the details fragment was closed
        if (behavior.getState() == BottomSheetBehavior.STATE_HIDDEN) {
            return;
        }

        // scroll to the root comment once the bottom sheet expansion animation is finished
        behavior.addBottomSheetCallback(new BottomSheetBehavior.BottomSheetCallback() {
            @Override
            public void onStateChanged(@NonNull final View bottomSheet,
                                       final int newState) {
                if (newState == BottomSheetBehavior.STATE_EXPANDED) {
                    final Fragment detailFragment = fm.findFragmentById(
                            R.id.fragment_player_holder);
                    if (detailFragment instanceof VideoDetailFragment && rootComment != null) {
                        // should always be the case
                        ((VideoDetailFragment) detailFragment).scrollToComment(rootComment);
                    }
                    behavior.removeBottomSheetCallback(this);
                }
            }

            @Override
            public void onSlide(@NonNull final View bottomSheet, final float slideOffset) {
                // not needed, listener is removed once the sheet is expanded
            }
        });

        behavior.setState(BottomSheetBehavior.STATE_EXPANDED);
    }

    private boolean bottomSheetHiddenOrCollapsed() {
        final BottomSheetBehavior<FrameLayout> bottomSheetBehavior =
                BottomSheetBehavior.from(mainBinding.fragmentPlayerHolder);

        final int sheetState = bottomSheetBehavior.getState();
        return sheetState == BottomSheetBehavior.STATE_HIDDEN
                || sheetState == BottomSheetBehavior.STATE_COLLAPSED;
    }

    private void showKeepAndroidDialog() {
        final var prefs = PreferenceManager.getDefaultSharedPreferences(this);
        final var lastCheckKey = getString(R.string.kao_last_checked_key);
        final var lastCheck = Instant.ofEpochMilli(prefs.getLong(lastCheckKey, 0));
        final var now = Instant.now();

        if (lastCheck.plus(30, ChronoUnit.DAYS).isBefore(now)) {
            final String detailsUrl = getKeepAndroidOpenDetailsUrl();

            final var dialog = new AlertDialog.Builder(this)
                    .setTitle("Keep Android Open")
                    .setCancelable(false)
                    .setMessage(R.string.kao_dialog_warning)
                    .setPositiveButton(android.R.string.ok, (d, w) -> prefs.edit()
                            .putLong(lastCheckKey, now.toEpochMilli())
                            .apply())
                    .setNeutralButton(R.string.kao_dialog_more_info, null)
                    .show();

            // If we use setNeutralButton/setNegativeButton, dialog will close after pressing the
            // buttons, but we want it to close only when positive button is pressed
            dialog.getButton(AlertDialog.BUTTON_NEUTRAL)
                    .setOnClickListener(v -> ShareUtils.openUrlInBrowser(this, detailsUrl));
        }
    }

    @NonNull
    private static String getKeepAndroidOpenDetailsUrl() {
        final var supportedLanguages = List.of("fr", "de", "ca", "es", "id", "it", "pl",
                "pt", "cs", "sk", "fa", "ar", "tr", "el", "th", "ru", "uk", "ko", "zh", "ja");
        final String kaoBaseUrl = "https://keepandroidopen.org/";
        final var locale = Localization.getAppLocale();
        if (supportedLanguages.contains(locale.getLanguage())) {
            if ("zh".equals(locale.getLanguage())) {
                return kaoBaseUrl + ("TW".equals(locale.getCountry()) ? "zh-TW" : "zh-CN");
            } else {
                return kaoBaseUrl + locale.getLanguage();
            }
        } else {
            return kaoBaseUrl;
        }
    }

    private void showApi23RequirementDialog() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            return; // only show dialog on the devices that will stop being supported
        }

        final var prefs = PreferenceManager.getDefaultSharedPreferences(this);
        final var shownKey = getString(R.string.api23_requirement_dialog_shown_key);
        if (prefs.getBoolean(shownKey, false)) {
            return; // dialog was already shown in the past, no need to show it again
        }

        final var dialog = new AlertDialog.Builder(this)
                .setTitle(R.string.api23_requirement_dialog_title)
                .setCancelable(false)
                .setMessage(R.string.api23_requirement_dialog_message)
                .setPositiveButton(android.R.string.ok, (d, w) -> prefs.edit()
                        .putBoolean(shownKey, true)
                        .apply())
                .setNegativeButton(R.string.api23_requirement_dialog_blogpost, null)
                .show();

        // If we use setNegativeButton, dialog will close after pressing the button,
        // but we want it to close only when positive button is pressed
        final var blogpostUrl = "https://newpipe.net/blog/pinned/announcement/drop-android-5/";
        dialog.getButton(AlertDialog.BUTTON_NEGATIVE)
                .setOnClickListener(v -> ShareUtils.openUrlInBrowser(this, blogpostUrl));
    }
}
