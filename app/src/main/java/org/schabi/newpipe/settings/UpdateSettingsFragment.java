package org.schabi.newpipe.settings;

import android.content.ActivityNotFoundException;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.text.TextUtils;
import android.widget.Toast;

import androidx.appcompat.app.AlertDialog;
import androidx.preference.Preference;
import androidx.preference.PreferenceManager;
import androidx.work.WorkInfo;
import androidx.work.WorkManager;

import org.schabi.newpipe.BuildConfig;
import org.schabi.newpipe.NewVersionWorker;
import org.schabi.newpipe.R;
import org.schabi.newpipe.util.ReleaseVersionUtil;

import java.util.UUID;

public class UpdateSettingsFragment extends BasePreferenceFragment {
    private AlertDialog updateDialog;

    private final Preference.OnPreferenceChangeListener updatePreferenceChange = (p, nVal) -> {
        final boolean checkForUpdates = (boolean) nVal;
        defaultPreferences.edit()
                .putBoolean(getString(R.string.update_app_key), checkForUpdates)
                .apply();

        if (checkForUpdates) {
            NewVersionWorker.enqueueNewVersionCheckingWork(requireContext(), true);
        }
        return true;
    };

    private final Preference.OnPreferenceClickListener manualUpdateClick = preference -> {
        final Context context = getContext();
        if (context == null) {
            return true;
        }
        Toast.makeText(context, R.string.checking_updates_toast, Toast.LENGTH_SHORT).show();
        final UUID workId = NewVersionWorker.enqueueNewVersionCheckingWorkWithId(context, true);
        observeManualUpdateCheck(workId);
        return true;
    };

    @Override
    public void onCreatePreferences(final Bundle savedInstanceState, final String rootKey) {
        addPreferencesFromResourceRegistry();

        requirePreference(R.string.update_app_key)
                .setOnPreferenceChangeListener(updatePreferenceChange);
        final Preference manualUpdatePref = requirePreference(R.string.manual_update_key);
        manualUpdatePref.setSummary("v" + BuildConfig.VERSION_NAME + " — "
                + getString(R.string.manual_update_description));
        manualUpdatePref.setOnPreferenceClickListener(manualUpdateClick);
    }

    private void observeManualUpdateCheck(final UUID workId) {
        final Context context = getContext();
        if (context == null) {
            return;
        }
        WorkManager.getInstance(context).getWorkInfoByIdLiveData(workId)
                .observe(getViewLifecycleOwner(), workInfo -> {
                    if (workInfo == null || !workInfo.getState().isFinished()) {
                        return;
                    }
                    if (workInfo.getState() == WorkInfo.State.SUCCEEDED) {
                        maybeShowUpdateAvailableDialog();
                    } else if (workInfo.getState() == WorkInfo.State.FAILED) {
                        final Context ctx = getContext();
                        if (ctx != null) {
                            Toast.makeText(ctx, R.string.network_error, Toast.LENGTH_SHORT).show();
                        }
                    }
                });
    }

    private void maybeShowUpdateAvailableDialog() {
        final Context context = getContext();
        if (context == null || !isAdded()) {
            return;
        }
        if (updateDialog != null && updateDialog.isShowing()) {
            return;
        }
        final String latestVersion = defaultPreferences.getString("latest_available_version", null);
        final String apkUrl = defaultPreferences.getString("latest_available_apk_url", null);
        if (TextUtils.isEmpty(latestVersion) || !ReleaseVersionUtil.INSTANCE.isNewerVersion(
                latestVersion, BuildConfig.VERSION_NAME)) {
            return;
        }
        updateDialog = new AlertDialog.Builder(context)
                .setTitle("AdFreeYT Update Available")
                .setMessage("Version " + latestVersion
                        + " is available with latest bug fixes & improvements.\n\n"
                        + "Update now with zero data loss.")
                .setPositiveButton("Update Now", (d, w) -> {
                    final String url = !TextUtils.isEmpty(apkUrl)
                            ? apkUrl
                            : NewVersionWorker.GITHUB_RELEASES_LATEST_PAGE;
                    final Intent intent = new Intent(Intent.ACTION_VIEW, Uri.parse(url));
                    intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                    try {
                        startActivity(intent);
                    } catch (final ActivityNotFoundException e) {
                        Toast.makeText(context, R.string.no_app_to_open_intent,
                                Toast.LENGTH_SHORT).show();
                    }
                })
                .setNegativeButton("Later", (d, w) -> d.dismiss())
                .setOnDismissListener(d -> updateDialog = null)
                .show();
    }

    public static void askForConsentToUpdateChecks(final Context context) {
        new AlertDialog.Builder(context)
                .setTitle(context.getString(R.string.check_for_updates))
                .setMessage(context.getString(R.string.auto_update_check_description))
                .setPositiveButton(context.getString(R.string.yes), (d, w) -> {
                    d.dismiss();
                    setAutoUpdateCheckEnabled(context, true);
                })
                .setNegativeButton(R.string.no, (d, w) -> {
                    d.dismiss();
                    // set explicitly to false, since the default is true on previous versions
                    setAutoUpdateCheckEnabled(context, false);
                })
                .show();
    }

    private static void setAutoUpdateCheckEnabled(final Context context, final boolean enabled) {
        PreferenceManager.getDefaultSharedPreferences(context)
                .edit()
                .putBoolean(context.getString(R.string.update_app_key), enabled)
                .putBoolean(context.getString(R.string.update_check_consent_key), true)
                .apply();
    }

    /**
     * Whether the user was asked for consent to automatically check for app updates.
     * @param context
     * @return true if the user was asked for consent, false otherwise
     */
    public static boolean wasUserAskedForConsent(final Context context) {
        return PreferenceManager.getDefaultSharedPreferences(context)
                .getBoolean(context.getString(R.string.update_check_consent_key), false);
    }
}
