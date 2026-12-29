// Modified for NReader by TheSkyC (2026); see NOTICE.
package com.theskyc.nreader.components.views;

import static androidx.biometric.BiometricManager.Authenticators.BIOMETRIC_WEAK;
import static androidx.biometric.BiometricManager.Authenticators.DEVICE_CREDENTIAL;

import android.annotation.SuppressLint;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.graphics.drawable.ColorDrawable;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.text.format.DateUtils;
import android.text.format.Formatter;
import android.text.InputType;
import android.text.Editable;
import android.text.TextWatcher;
import android.util.JsonWriter;
import android.view.View;
import android.webkit.CookieManager;
import android.view.Gravity;
import android.widget.ArrayAdapter;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.Spinner;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AppCompatDelegate;
import androidx.appcompat.widget.AppCompatAutoCompleteTextView;
import androidx.biometric.BiometricManager;
import androidx.core.content.ContextCompat;
import androidx.core.graphics.ColorUtils;
import androidx.core.os.LocaleListCompat;
import androidx.core.view.OneShotPreDrawListener;
import androidx.lifecycle.ViewModel;
import androidx.lifecycle.ViewModelProvider;
import androidx.preference.ListPreference;
import androidx.preference.Preference;
import androidx.preference.PreferenceFragmentCompat;
import androidx.preference.PreferenceGroup;
import androidx.preference.PreferenceScreen;
import androidx.preference.SeekBarPreference;
import androidx.preference.SwitchPreferenceCompat;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.google.android.material.color.MaterialColors;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.google.android.material.textfield.TextInputLayout;
import com.theskyc.nreader.BuildConfig;
import com.theskyc.nreader.CopyToClipboardActivity;
import com.theskyc.nreader.AccountLoginActivity;
import com.theskyc.nreader.AccountsActivity;
import com.theskyc.nreader.R;
import com.theskyc.nreader.SettingsActivity;
import com.theskyc.nreader.UpdateCenterActivity;
import com.theskyc.nreader.StatusManagerActivity;
import com.theskyc.nreader.api.OnlineFavoriteClient;
import com.theskyc.nreader.async.database.GalleryDetailCacheStore;
import com.theskyc.nreader.async.database.OnlineFavoritePageStore;
import com.theskyc.nreader.async.database.ReaderPrefetchStatsStore;
import com.theskyc.nreader.async.database.SearchPageStore;
import com.theskyc.nreader.async.MetadataFetcher;
import com.theskyc.nreader.async.VersionChecker;
import com.theskyc.nreader.async.database.export.Importer;
import com.theskyc.nreader.settings.ThemeSettings;
import com.theskyc.nreader.components.cache.CacheClearHistory;
import com.theskyc.nreader.components.cache.ImageCacheManager;
import com.theskyc.nreader.components.cache.ManagedCacheStorage;
import com.theskyc.nreader.components.feedback.FeedbackCenter;
import com.theskyc.nreader.components.feedback.FeedbackMessage;
import com.theskyc.nreader.settings.Global;
import com.theskyc.nreader.settings.ProxyConfiguration;
import com.theskyc.nreader.settings.ProxyConnectionProbe;
import com.theskyc.nreader.settings.DownloadPreferences;
import com.theskyc.nreader.settings.ApiVersionViewModel;
import com.theskyc.nreader.settings.Login;
import com.theskyc.nreader.settings.MainGridSettings;
import com.theskyc.nreader.settings.TagDisplayMode;
import com.theskyc.nreader.utility.LocalizedDateTime;
import com.theskyc.nreader.utility.LogUtility;
import com.theskyc.nreader.utility.DebugImageMask;
import com.theskyc.nreader.utility.Utility;

import org.xmlpull.v1.XmlPullParser;
import org.xmlpull.v1.XmlPullParserException;

import java.io.BufferedReader;
import java.io.File;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.StringWriter;
import java.nio.charset.StandardCharsets;
import java.text.NumberFormat;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.IntConsumer;

import okhttp3.Call;
import okhttp3.Callback;
import okhttp3.HttpUrl;
import okhttp3.Response;

public class GeneralPreferenceFragment extends PreferenceFragmentCompat {
    public static class ProxyDraftModel extends ViewModel {
        boolean open;
        boolean saving;
        boolean failed;
        long dialogGeneration;
        int mode;
        String host;
        String port;
        String username;
        String password;
        boolean clearAuthentication;
        @Nullable Runnable listener;

        void clear() {
            open = false;
            saving = false;
            failed = false;
            host = port = username = password = null;
            listener = null;
        }

        @Override protected void onCleared() { clear(); }
    }

    private static final Handler MAIN_HANDLER = new Handler(Looper.getMainLooper());
    private static final ExecutorService FAVORITE_PAGE_CACHE_WORKER = Executors.newSingleThreadExecutor();
    private SettingsActivity act;
    @Nullable private androidx.appcompat.app.AlertDialog proxyDialog;
    @Nullable private Runnable retainProxyDraft;
    private final AtomicInteger snapshotCheckGeneration = new AtomicInteger();
    private final AtomicInteger favoritePageCacheGeneration = new AtomicInteger();
    private final AtomicInteger favoritePageMetricsGeneration = new AtomicInteger();
    private final AtomicInteger readerPrefetchMetricsGeneration = new AtomicInteger();
    private final AtomicInteger searchPageCacheGeneration = new AtomicInteger();
    private final AtomicInteger searchPageMetricsGeneration = new AtomicInteger();
    private final AtomicInteger galleryDetailCacheGeneration = new AtomicInteger();
    private final AtomicInteger managedCacheGeneration = new AtomicInteger();
    private boolean galleryDetailClearInProgress;
    @Nullable private ManagedCacheStorage.Usage managedCacheUsage;
    private final IntConsumer favoriteCacheObserver = galleryId -> {
        updateFavoriteCacheUsage();
        updateFavoritePageCacheUsage();
    };

    public void setAct(SettingsActivity act) {
        this.act = act;
    }

    public void revealSearchPreference(Preference preference) {
        RecyclerView list = getListView();
        if (list == null) return;
        list.post(() -> OneShotPreDrawListener.add(list, () -> {
            RecyclerView.Adapter<?> adapter = list.getAdapter();
            if (!(adapter instanceof PreferenceGroup.PreferencePositionCallback)) return;
            int position = ((PreferenceGroup.PreferencePositionCallback) adapter)
                .getPreferenceAdapterPosition(preference);
            if (position == RecyclerView.NO_POSITION) return;
            if (list.getLayoutManager() instanceof LinearLayoutManager) {
                int offset = Math.round(12 * list.getResources().getDisplayMetrics().density);
                ((LinearLayoutManager) list.getLayoutManager()).scrollToPositionWithOffset(position, offset);
            } else {
                list.scrollToPosition(position);
            }
            OneShotPreDrawListener.add(list, () -> highlightSearchPreference(list, position, preference.getTitle()));
        }));
    }

    private void highlightSearchPreference(RecyclerView list, int position, CharSequence title) {
        RecyclerView.ViewHolder holder = list.findViewHolderForAdapterPosition(position);
        if (holder == null) return;
        View row = holder.itemView;
        int accent = MaterialColors.getColor(row, androidx.appcompat.R.attr.colorPrimary);
        ColorDrawable highlight = new ColorDrawable(ColorUtils.setAlphaComponent(accent, 32));
        highlight.setBounds(0, 0, row.getWidth(), row.getHeight());
        row.getOverlay().add(highlight);
        row.announceForAccessibility(title);
        View.OnAttachStateChangeListener cleanup = new View.OnAttachStateChangeListener() {
            @Override public void onViewAttachedToWindow(@NonNull View view) {}
            @Override public void onViewDetachedFromWindow(@NonNull View view) {
                view.getOverlay().remove(highlight);
                view.removeOnAttachStateChangeListener(this);
            }
        };
        row.addOnAttachStateChangeListener(cleanup);
        row.postDelayed(() -> {
            row.getOverlay().remove(highlight);
            row.removeOnAttachStateChangeListener(cleanup);
        }, 1000);
    }

    public void setType(SettingsActivity.Type type) {
        switch (type) {
            case MAIN:
                mainMenu();
                break;
            case COLUMN:
                columnMenu();
                break;
            case DATA:
                dataMenu();
                break;
        }
    }

    public void configureApiManagement(ApiVersionViewModel model) {
        Preference check = Objects.requireNonNull(findPreference("api_check"));
        Preference baseline = Objects.requireNonNull(findPreference("api_baseline"));
        Preference policy = Objects.requireNonNull(findPreference("api_policy"));
        Preference status = Objects.requireNonNull(findPreference("api_check_status"));
        Preference history = Objects.requireNonNull(findPreference("api_check_history"));
        SharedPreferences stored = requireContext().getSharedPreferences("api_version_check", 0);
        String savedVersion = stored.getString("version", null);
        long savedAt = stored.getLong("checked_at", 0);
        if (savedVersion != null && savedAt > 0) {
            history.setSummary(getString(R.string.api_history_value, savedVersion,
                android.text.format.DateFormat.getMediumDateFormat(requireContext()).format(new java.util.Date(savedAt)),
                android.text.format.DateFormat.getTimeFormat(requireContext()).format(new java.util.Date(savedAt))));
        }
        check.setOnPreferenceClickListener(preference -> {
            if (model.state().getValue() != null
                && model.state().getValue().status == ApiVersionViewModel.Status.CHECKING) model.cancelNow();
            else model.checkNow();
            return true;
        });
        model.state().observe(act, value -> {
            if (value == null) return;
            baseline.setSummary(value.baseline == null ? getString(R.string.api_unknown) : value.baseline);
            policy.setSummary(value.policyVersion <= 0 ? getString(R.string.api_unknown)
                : String.valueOf(value.policyVersion));
            String storedVersion = stored.getString("version", null);
            long storedAt = stored.getLong("checked_at", 0);
            ApiVersionViewModel.Status effectiveStatus = value.status;
            if (value.baseline != null && storedVersion != null && storedAt > 0
                && value.lastVersion == null) {
                effectiveStatus = value.baseline.equals(storedVersion)
                    ? ApiVersionViewModel.Status.SAME : ApiVersionViewModel.Status.DIFFERENT;
            }
            int message;
            switch (effectiveStatus) {
                case LOADING: message = R.string.api_loading; break;
                case NOT_CHECKED: message = R.string.api_not_checked; break;
                case CHECKING: message = R.string.api_checking; break;
                case SAME: message = R.string.api_same; break;
                case DIFFERENT: message = R.string.api_different; break;
                case INVALID: message = R.string.api_invalid; break;
                case BASELINE_UNAVAILABLE: message = R.string.api_baseline_unavailable; break;
                default:
                    if (effectiveStatus == ApiVersionViewModel.Status.FAILED) {
                        switch (value.failureReason) {
                            case TIMEOUT: message = R.string.api_failed_timeout; break;
                            case HTTP:
                                status.setSummary(getString(R.string.api_failed_http, value.httpStatusCode));
                                message = 0;
                                break;
                            case NETWORK:
                            default: message = R.string.api_failed; break;
                        }
                    } else message = R.string.api_failed;
                    break;
            }
            if (message != 0) status.setSummary(message);
            boolean checking = effectiveStatus == ApiVersionViewModel.Status.CHECKING;
            check.setTitle(checking ? R.string.api_cancel_check : R.string.api_check_title);
            check.setEnabled(effectiveStatus != ApiVersionViewModel.Status.LOADING
                && effectiveStatus != ApiVersionViewModel.Status.BASELINE_UNAVAILABLE);
            String displayedVersion = value.lastVersion;
            long displayedAt = value.lastCheckedAt;
            if (displayedVersion == null) {
                displayedVersion = stored.getString("version", null);
                displayedAt = stored.getLong("checked_at", 0);
            }
            if (displayedVersion == null || displayedAt <= 0) history.setSummary(R.string.api_not_checked);
            else {
                String date = android.text.format.DateFormat.getMediumDateFormat(requireContext())
                    .format(new java.util.Date(displayedAt));
                String time = android.text.format.DateFormat.getTimeFormat(requireContext())
                    .format(new java.util.Date(displayedAt));
                history.setSummary(getString(displayedAt > System.currentTimeMillis()
                    ? R.string.api_history_future : R.string.api_history_value, displayedVersion, date, time));
            }
        });
    }

    private void dataMenu() {
        addPreferencesFromResource(R.xml.settings_data);
        configureDataUsage(Objects.requireNonNull(findPreference(getString(R.string.key_mobile_usage))));
        configureDataUsage(Objects.requireNonNull(findPreference(getString(R.string.key_wifi_usage))));
    }

    private void configureDataUsage(Preference preference) {
        SharedPreferences settings = getPreferenceManager().getSharedPreferences();
        int value = settings.getInt(preference.getKey(), 2);
        preference.setSummary(getDataUsageString(value));
        preference.setOnPreferenceClickListener(clicked -> {
            CharSequence[] options = {
                getText(R.string.data_usage_no),
                getText(R.string.data_usage_thumb),
                getText(R.string.data_usage_full)
            };
            int selected = settings.getInt(preference.getKey(), 2);
            new MaterialAlertDialogBuilder(requireContext())
                .setTitle(preference.getTitle())
                .setSingleChoiceItems(options, selected >= 0 && selected < options.length ? selected : -1,
                    (dialog, which) -> {
                        settings.edit().putInt(preference.getKey(), which).apply();
                        preference.setSummary(getDataUsageString(which));
                        dialog.dismiss();
                    })
                .setNegativeButton(R.string.cancel, null)
                .show();
            return true;
        });
    }

    private int getDataUsageString(int val) {
        switch (val) {
            case 0:
                return R.string.data_usage_no;
            case 1:
                return R.string.data_usage_thumb;
            case 2:
                return R.string.data_usage_full;
        }
        return R.string.data_usage_full;
    }

    private LocaleListCompat getLocaleListFromXml() {
        List<CharSequence> tagsList = new ArrayList<>();
        try {
            @SuppressLint("DiscouragedApi") int id = getResources().getIdentifier(
                "_generated_res_locale_config",
                "xml",
                requireContext().getPackageName()
            );
            XmlPullParser xpp = getResources().getXml(id);
            while (xpp.getEventType() != XmlPullParser.END_DOCUMENT) {
                if (xpp.getEventType() == XmlPullParser.START_TAG) {
                    if (Objects.equals(xpp.getName(), "locale")) {
                        tagsList.add(xpp.getAttributeValue(0));
                    }
                }
                xpp.next();
            }
        } catch (XmlPullParserException | IOException e) {
            LogUtility.w("Problem parsing locales xml", e);
        }
        return LocaleListCompat.forLanguageTags(tagsList.stream()
            .reduce((a, b) -> a + "," + b)
            .orElse("")
            .toString());
    }

    private void populateLanguageOptions() {
        Locale displayLocale = getResources().getConfiguration().getLocales().get(0);
        ListPreference preference = Objects.requireNonNull(findPreference(getString(R.string.preference_key_language)));
        LocaleListCompat localeList = getLocaleListFromXml();

        String[] languagesEntry = new String[localeList.size() + 1];
        String[] languagesNames = new String[localeList.size() + 1];
        // System language
        languagesEntry[0] = getString(R.string.key_default_value);
        languagesNames[0] = getString(R.string.system_default);
        // Other languages
        for (int i = 0; i < localeList.size(); i++) {
            Locale locale = Objects.requireNonNull(localeList.get(i));
            languagesEntry[i + 1] = locale.toLanguageTag();
            String name = locale.getDisplayName(displayLocale);
            languagesNames[i + 1] = name.substring(0, 1).toUpperCase(displayLocale) + name.substring(1);
        }

        preference.setEntryValues(languagesEntry);
        preference.setEntries(languagesNames);

    }

    @SuppressLint("ApplySharedPref")
    private void mainMenu() {
        TagDisplayMode.normalizePreference(requireContext());
        addPreferencesFromResource(R.xml.settings);

        Preference tapTurn = Objects.requireNonNull(findPreference(getString(R.string.preference_key_change_page_buttons)));
        tapTurn.setOnPreferenceChangeListener((preference, value) -> {
            Global.setDefaultButtonChangePage(requireContext(), (Boolean) value);
            return true;
        });
        Preference volume = Objects.requireNonNull(findPreference(getString(R.string.preference_key_override_volume)));
        volume.setOnPreferenceChangeListener((preference, value) -> {
            Global.setVolumeOverride(requireContext(), (Boolean) value);
            return true;
        });
        Preference keepScreenOn = Objects.requireNonNull(findPreference(getString(R.string.preference_key_disable_lock)));
        keepScreenOn.setOnPreferenceChangeListener((preference, value) -> {
            Global.setReaderKeepScreenOn(requireContext(), (Boolean) value);
            return true;
        });

        Preference notifications = Objects.requireNonNull(findPreference(getString(R.string.preference_key_notification_permission)));
        notifications.setOnPreferenceClickListener(preference -> {
            act.manageNotifications();
            return true;
        });

        if (BuildConfig.DEBUG) {
            SwitchPreferenceCompat mask = new SwitchPreferenceCompat(requireContext());
            mask.setTitle(R.string.debug_mask_images);
            mask.setSummary(R.string.debug_mask_images_summary);
            mask.setIconSpaceReserved(false);
            mask.setPersistent(false);
            mask.setChecked(DebugImageMask.isEnabled(requireContext()));
            mask.setOnPreferenceChangeListener((preference, value) -> {
                DebugImageMask.setEnabled(requireContext(), (Boolean) value);
                return true;
            });
            PreferenceScreen maintenance = Objects.requireNonNull(findPreference("settings_screen_data"));
            maintenance.addPreference(mask);
        }

        Preference updateSettings = Objects.requireNonNull(findPreference(getString(R.string.preference_key_update_settings)));
        updateSettings.setVisible(!BuildConfig.UPDATE_REPOSITORY.isEmpty() || !BuildConfig.UPDATE_ENDPOINT.isEmpty());

        populateLanguageOptions();

        Preference accountLogin = Objects.requireNonNull(findPreference(getString(R.string.preference_key_account_login)));
        accountLogin.setOnPreferenceClickListener(preference -> {
            act.startActivity(new Intent(act, AccountsActivity.class));
            return true;
        });
        configureProxyPreference();
        Preference translationPacks = Objects.requireNonNull(findPreference(getString(R.string.preference_key_tag_translation_packs)));
        translationPacks.setOnPreferenceClickListener(preference -> {
            act.manageTranslationPacks();
            return true;
        });
        Preference catalogUpdates = Objects.requireNonNull(findPreference(getString(R.string.preference_key_tag_catalog_updates)));
        catalogUpdates.setOnPreferenceClickListener(preference -> {
            act.checkTagCatalogUpdates();
            return true;
        });
        Preference tagRuleTransfer = Objects.requireNonNull(findPreference(getString(R.string.preference_key_tag_rule_transfer)));
        tagRuleTransfer.setOnPreferenceClickListener(preference -> {
            act.manageTagRules();
            return true;
        });
        Preference tagLanguage = Objects.requireNonNull(findPreference(getString(R.string.preference_key_tag_display_language)));
        tagLanguage.setOnPreferenceClickListener(preference -> {
            act.chooseTagLanguage();
            return true;
        });

        {
            Preference statusScreen = Objects.requireNonNull(findPreference(getString(R.string.preference_key_status_screen)));
            statusScreen.setOnPreferenceClickListener(preference -> {
                Intent i = new Intent(act, StatusManagerActivity.class);
                act.runOnUiThread(() -> act.startActivity(i));
                return false;
            });
        }
        {
            Preference colScreen = Objects.requireNonNull(findPreference(getString(R.string.preference_key_col_screen)));
            colScreen.setOnPreferenceClickListener(preference -> {
                Intent i = new Intent(act, SettingsActivity.class);
                i.putExtra(act.getPackageName() + ".TYPE", SettingsActivity.Type.COLUMN.ordinal());
                act.runOnUiThread(() -> act.startActivity(i));
                return false;
            });
        }
        {
            Preference dataScreen = Objects.requireNonNull(findPreference(getString(R.string.preference_key_data_screen)));
            dataScreen.setOnPreferenceClickListener(preference -> {
                Intent i = new Intent(act, SettingsActivity.class);
                i.putExtra(act.getPackageName() + ".TYPE", SettingsActivity.Type.DATA.ordinal());
                act.runOnUiThread(() -> act.startActivity(i));
                return false;
            });
        }
        {
            Preference fetchMetadata = Objects.requireNonNull(findPreference(getString(R.string.preference_key_fetch_metadata)));
            updateStoragePreferenceVisibility(getPreferenceScreen());
            fetchMetadata.setOnPreferenceClickListener(preference -> {
                new Thread(new MetadataFetcher(act)).start();
                return true;
            });
        }
        {
            Preference fakeIcon = Objects.requireNonNull(findPreference(getString(R.string.preference_key_fake_icon)));
            fakeIcon.setOnPreferenceChangeListener((preference, newValue) -> {
                PackageManager pm = act.getPackageManager();
                ComponentName name1 = new ComponentName(act, "com.maxwai.nclientv3.components.launcher.LauncherReal");
                ComponentName name2 = new ComponentName(act, "com.maxwai.nclientv3.components.launcher.LauncherCalculator");
                if ((boolean) newValue) {
                    changeLauncher(pm, name1, false);
                    changeLauncher(pm, name2, true);
                } else {
                    changeLauncher(pm, name1, true);
                    changeLauncher(pm, name2, false);
                }
                return true;
            });
        }
        {
            Preference useAccountTag = Objects.requireNonNull(findPreference(getString(R.string.preference_key_use_account_tag)));
            updateAccountTagAvailability(useAccountTag);
        }

        {
            Preference themeSelect = Objects.requireNonNull(findPreference(getString(R.string.preference_key_theme_select)));
            themeSelect.setOnPreferenceChangeListener((preference, newValue) -> {
                String newTheme = (String) newValue;
                if (!ThemeSettings.isValid(newTheme)) {
                    return false;
                }
                SharedPreferences settings = act.getSharedPreferences("Settings", 0);
                String oldTheme = ThemeSettings.selected(act);
                boolean black = ThemeSettings.BLACK.equals(newTheme);
                boolean blackChanged = settings.getBoolean(getString(R.string.preference_key_black_theme), false)
                    != black;
                settings
                    .edit()
                    .putString(getString(R.string.preference_key_theme_select), newTheme)
                    .putBoolean(getString(R.string.preference_key_black_theme), black)
                    .apply();
                ThemeSettings.apply(act, newTheme);
                if (blackChanged && !ThemeSettings.LIGHT.equals(oldTheme) && !ThemeSettings.LIGHT.equals(newTheme)) {
                    act.getWindow().getDecorView().post(act::recreate);
                }
                return true;
            });
        }
        {
            Preference keyLanguage = Objects.requireNonNull(findPreference(getString(R.string.preference_key_language)));
            keyLanguage.setOnPreferenceChangeListener((preference, newValue) -> {
                LocaleListCompat newLocale;
                if (newValue.equals(getString(R.string.key_default_value))) {
                    newLocale = LocaleListCompat.getEmptyLocaleList();
                } else {
                    newLocale = LocaleListCompat.forLanguageTags((String) newValue);
                }
                ContextCompat.getMainExecutor(act).execute(() -> AppCompatDelegate.setApplicationLocales(newLocale));
                return true;
            });
        }
        {
            Preference enableBeta = Objects.requireNonNull(findPreference(getString(R.string.preference_key_enable_beta)));
            enableBeta.setOnPreferenceChangeListener((preference, newValue) -> {
                //Instant update to allow search for updates
                Global.setEnableBeta((Boolean) newValue);
                return true;
            });
        }
        {
            Preference hasCredentials = Objects.requireNonNull(findPreference(getString(R.string.preference_key_has_credentials)));
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                hasCredentials.setOnPreferenceChangeListener((preference, newValue) -> {
                    if (newValue.equals(Boolean.TRUE)) {
                        BiometricManager biometricManager = BiometricManager.from(act);
                        switch (biometricManager.canAuthenticate(BIOMETRIC_WEAK | DEVICE_CREDENTIAL)) {
                            case BiometricManager.BIOMETRIC_SUCCESS:
                                break;
                            case BiometricManager.BIOMETRIC_ERROR_NONE_ENROLLED:
                                // Prompts the user to create credentials that your app accepts.
                                final Intent enrollIntent = new Intent(Settings.ACTION_BIOMETRIC_ENROLL);
                                enrollIntent.putExtra(Settings.EXTRA_BIOMETRIC_AUTHENTICATORS_ALLOWED,
                                    BIOMETRIC_WEAK | DEVICE_CREDENTIAL);
                                startActivity(enrollIntent);
                            case BiometricManager.BIOMETRIC_ERROR_NO_HARDWARE:
                            case BiometricManager.BIOMETRIC_ERROR_HW_UNAVAILABLE:
                            case BiometricManager.BIOMETRIC_ERROR_SECURITY_UPDATE_REQUIRED:
                            case BiometricManager.BIOMETRIC_ERROR_UNSUPPORTED:
                            case BiometricManager.BIOMETRIC_STATUS_UNKNOWN:
                                return false;
                        }
                    }
                    return true;
                });
            } else {
                hasCredentials.setEnabled(false);
                hasCredentials.setSummary(R.string.setting_device_credentials_low_sdk);
            }
        }

        {
            Preference about = Objects.requireNonNull(findPreference("settings_screen_about"));
            about.setSummary(getString(R.string.settings_about_summary, BuildConfig.VERSION_NAME));
            Preference keyVersion = Objects.requireNonNull(findPreference(getString(R.string.preference_key_version)));
            keyVersion.setTitle(getString(R.string.app_version_format, BuildConfig.VERSION_NAME));
        }
        {
            SwitchPreferenceCompat downloadOptions = Objects.requireNonNull(
                findPreference(DownloadPreferences.SHOW_OPTIONS));
            downloadOptions.setChecked(DownloadPreferences.showOptions(act));
            downloadOptions.setOnPreferenceChangeListener((preference, newValue) -> {
                DownloadPreferences.setShowOptions(act, (Boolean) newValue);
                return true;
            });
            ListPreference downloadMethod = Objects.requireNonNull(findPreference(DownloadPreferences.DEFAULT_METHOD));
            downloadMethod.setEntries(new CharSequence[] {
                getString(R.string.download_scope_all), getString(R.string.download_mode_archive)
            });
            downloadMethod.setEntryValues(new CharSequence[] { DownloadPreferences.PAGES, DownloadPreferences.ZIP });
            downloadMethod.setValue(DownloadPreferences.defaultMethod(act));
            downloadMethod.setOnPreferenceChangeListener((preference, newValue) -> {
                DownloadPreferences.setDefaultMethod(act, (String) newValue);
                return true;
            });
        }
        {
            ListPreference savePath = Objects.requireNonNull(findPreference(getString(R.string.preference_key_save_path)));
            initStoragePaths(savePath);
            Preference storageCategory = Objects.requireNonNull(findPreference("settings_storage_category"));
            storageCategory.setVisible(savePath.isVisible());
            savePath.setOnPreferenceChangeListener((preference, newValue) -> {
                if (!newValue.equals(getString(R.string.custom_path))) return true;
                manageCustomPath();
                return false;
            });
        }
        {
            ListPreference imageCacheQuota = Objects.requireNonNull(
                findPreference(getString(R.string.preference_key_image_cache_quota)));
            imageCacheQuota.setSummaryProvider(preference -> {
                CharSequence entry = ((ListPreference) preference).getEntry();
                return getString(R.string.summary_image_cache_quota,
                    entry == null ? getString(R.string.image_cache_default_quota) : entry);
            });

            Preference cacheOverview = Objects.requireNonNull(
                findPreference(getString(R.string.preference_key_managed_cache_usage)));
            cacheOverview.setOnPreferenceClickListener(preference -> {
                ManagedCacheStorage.Usage usage = managedCacheUsage;
                if (usage == null) return true;
                new MaterialAlertDialogBuilder(requireContext())
                    .setTitle(R.string.title_managed_cache_usage)
                    .setMessage(getString(R.string.managed_cache_usage_details,
                        formatManagedCacheBytes(usage.imageBytes),
                        formatManagedCacheBytes(usage.favoritePageBytes),
                        formatManagedCacheBytes(usage.searchPageBytes),
                        formatManagedCacheBytes(usage.readerSnapshotBytes),
                        formatManagedCacheBytes(usage.totalBytes()),
                        formatManagedCacheBytes(usage.galleryDetailBytes)))
                    .setPositiveButton(android.R.string.ok, null)
                    .show();
                return true;
            });

            Preference clearManagedCaches = Objects.requireNonNull(
                findPreference(getString(R.string.preference_key_managed_cache_clear)));
            clearManagedCaches.setSummary(cacheClearSummary(CacheClearHistory.lastManagedClearAt(act),
                R.string.summary_managed_cache_last_fully_cleared));
            clearManagedCaches.setOnPreferenceClickListener(preference -> {
                new MaterialAlertDialogBuilder(requireContext())
                    .setTitle(R.string.clear_managed_caches)
                    .setMessage(R.string.message_clear_managed_caches)
                    .setNegativeButton(R.string.no, null)
                    .setPositiveButton(R.string.yes,
                        (dialog, which) -> clearManagedCaches(clearManagedCaches))
                    .show();
                return true;
            });

            Preference clearReaderSnapshots = Objects.requireNonNull(
                findPreference(getString(R.string.preference_key_reader_snapshot_clear)));
            clearReaderSnapshots.setOnPreferenceClickListener(preference -> {
                new MaterialAlertDialogBuilder(requireContext())
                    .setTitle(R.string.clear_reader_snapshots)
                    .setMessage(R.string.message_clear_reader_snapshots)
                    .setNegativeButton(R.string.no, null)
                    .setPositiveButton(R.string.yes,
                        (dialog, which) -> clearReaderSnapshots(clearReaderSnapshots))
                    .show();
                return true;
            });

            ListPreference favoriteStateLimit = Objects.requireNonNull(
                findPreference(getString(R.string.preference_key_online_favorite_state_limit)));
            favoriteStateLimit.setSummaryProvider(preference -> {
                CharSequence entry = ((ListPreference) preference).getEntry();
                return getString(R.string.summary_online_favorite_state_limit,
                    entry == null ? getString(R.string.online_favorite_state_limit_default) : entry);
            });
            favoriteStateLimit.setOnPreferenceChangeListener((preference, newValue) -> {
                OnlineFavoriteClient.applyCacheCapacity(act, String.valueOf(newValue));
                return true;
            });

            ListPreference favoritePageLimit = Objects.requireNonNull(
                findPreference(getString(R.string.preference_key_online_favorite_page_limit)));
            favoritePageLimit.setSummaryProvider(preference -> {
                CharSequence entry = ((ListPreference) preference).getEntry();
                return getString(R.string.summary_online_favorite_page_limit,
                    entry == null ? getString(R.string.online_favorite_page_limit_default) : entry);
            });
            favoritePageLimit.setOnPreferenceChangeListener((preference, newValue) -> {
                scheduleFavoritePageCacheTrim();
                return true;
            });

            ListPreference favoritePageQuota = Objects.requireNonNull(
                findPreference(getString(R.string.preference_key_online_favorite_page_quota)));
            favoritePageQuota.setSummaryProvider(preference -> {
                CharSequence entry = ((ListPreference) preference).getEntry();
                return getString(R.string.summary_online_favorite_page_quota,
                    entry == null ? getString(R.string.online_favorite_page_quota_default) : entry);
            });
            favoritePageQuota.setOnPreferenceChangeListener((preference, newValue) -> {
                scheduleFavoritePageCacheTrim();
                return true;
            });

            Preference favoritePageUsage = Objects.requireNonNull(
                findPreference(getString(R.string.preference_key_online_favorite_page_usage)));
            favoritePageUsage.setSelectable(false);
            Preference favoritePageMetrics = Objects.requireNonNull(
                findPreference(getString(R.string.preference_key_online_favorite_page_metrics)));
            favoritePageMetrics.setSelectable(false);
            Preference clearFavoritePages = Objects.requireNonNull(
                findPreference(getString(R.string.preference_key_online_favorite_pages_clear)));
            clearFavoritePages.setEnabled(false);
            clearFavoritePages.setOnPreferenceClickListener(preference -> {
                String identity = OnlineFavoriteClient.sessionIdentity(requireContext());
                if (identity == null) return true;
                new MaterialAlertDialogBuilder(requireContext())
                    .setTitle(R.string.clear_online_favorite_pages)
                    .setMessage(R.string.message_clear_online_favorite_pages)
                    .setNegativeButton(R.string.no, null)
                    .setPositiveButton(R.string.yes, (dialog, which) -> clearFavoritePages(identity, clearFavoritePages))
                    .show();
                return true;
            });

            ListPreference detailLimit = Objects.requireNonNull(
                findPreference(getString(R.string.preference_key_gallery_detail_limit)));
            detailLimit.setSummaryProvider(preference -> {
                CharSequence entry = detailLimit.getEntry();
                return getString(R.string.summary_gallery_detail_limit,
                    entry == null ? detailLimit.getEntries()[0] : entry);
            });
            detailLimit.setOnPreferenceChangeListener((preference, newValue) -> {
                scheduleGalleryDetailCacheTrim();
                return true;
            });
            ListPreference detailQuota = Objects.requireNonNull(
                findPreference(getString(R.string.preference_key_gallery_detail_quota)));
            detailQuota.setSummaryProvider(preference -> {
                CharSequence entry = ((ListPreference) preference).getEntry();
                return getString(R.string.summary_gallery_detail_quota,
                    entry == null ? getResources().getStringArray(R.array.gallery_detail_quota_entries)[1] : entry);
            });
            detailQuota.setOnPreferenceChangeListener((preference, newValue) -> {
                scheduleGalleryDetailCacheTrim();
                return true;
            });
            Preference detailUsage = Objects.requireNonNull(
                findPreference(getString(R.string.preference_key_gallery_detail_usage)));
            detailUsage.setSelectable(false);
            Preference clearDetails = Objects.requireNonNull(
                findPreference(getString(R.string.preference_key_gallery_detail_clear)));
            clearDetails.setEnabled(false);
            clearDetails.setOnPreferenceClickListener(preference -> {
                new MaterialAlertDialogBuilder(requireContext())
                    .setTitle(R.string.clear_gallery_details)
                    .setMessage(R.string.message_clear_gallery_details)
                    .setNegativeButton(R.string.no, null)
                    .setPositiveButton(R.string.yes, (dialog, which) -> clearGalleryDetails(clearDetails))
                    .show();
                return true;
            });

            ListPreference searchPageQuota = Objects.requireNonNull(
                findPreference(getString(R.string.preference_key_search_page_quota)));
            searchPageQuota.setSummaryProvider(preference -> {
                CharSequence entry = ((ListPreference) preference).getEntry();
                return getString(R.string.summary_search_page_quota,
                    entry == null ? getString(R.string.search_page_quota_default) : entry);
            });
            searchPageQuota.setOnPreferenceChangeListener((preference, newValue) -> {
                scheduleSearchPageCacheTrim();
                return true;
            });

            Preference searchPageUsage = Objects.requireNonNull(
                findPreference(getString(R.string.preference_key_search_page_usage)));
            searchPageUsage.setSelectable(false);
            Preference searchPageMetrics = Objects.requireNonNull(
                findPreference(getString(R.string.preference_key_search_page_metrics)));
            searchPageMetrics.setSelectable(false);
            Preference clearSearchPages = Objects.requireNonNull(
                findPreference(getString(R.string.preference_key_search_pages_clear)));
            clearSearchPages.setEnabled(false);
            clearSearchPages.setOnPreferenceClickListener(preference -> {
                new MaterialAlertDialogBuilder(requireContext())
                    .setTitle(R.string.clear_search_pages)
                    .setMessage(R.string.message_clear_search_pages)
                    .setNegativeButton(R.string.no, null)
                    .setPositiveButton(R.string.yes, (dialog, which) -> clearSearchPages(clearSearchPages))
                    .show();
                return true;
            });

            Preference cache = Objects.requireNonNull(findPreference(getString(R.string.preference_key_cache)));
            cache.setEnabled(false);
            ImageCacheManager.measure(act, (bytes, error) -> {
                if (!isAdded() || act == null || act.isFinishing()) return;
                cache.setEnabled(true);
                updateImageCacheSummary(cache, bytes, error);
            });
            cache.setOnPreferenceClickListener(preference -> {
                MaterialAlertDialogBuilder builder = new MaterialAlertDialogBuilder(act);
                builder.setTitle(R.string.clear_image_cache);
                builder.setMessage(R.string.message_clear_image_cache);
                builder.setPositiveButton(R.string.yes, (dialog, which) -> {
                    cache.setEnabled(false);
                    Context application = act.getApplicationContext();
                    ImageCacheManager.clear(act, (bytes, error) -> {
                        if (error == null) CacheClearHistory.record(application, CacheClearHistory.Category.IMAGE);
                        if (!isAdded() || act == null || act.isFinishing()) return;
                        cache.setEnabled(true);
                        updateImageCacheSummary(cache, bytes, error);
                        updateCacheClearSummaries();
                        updateManagedCacheUsage();
                        showCacheFeedback(act, error == null
                            ? R.string.image_cache_cleared : R.string.image_cache_clear_failed,
                            error == null ? FeedbackMessage.Category.SUCCESS : FeedbackMessage.Category.ERROR,
                            "cache-image-clear", error == null ? 2800 : 4500);
                    });
                }).setNegativeButton(R.string.no, null).setCancelable(true);
                builder.show();

                return true;
            });
        }
        {
            Preference cookie = Objects.requireNonNull(findPreference(getString(R.string.preference_key_cookie)));
            cookie.setOnPreferenceClickListener(preference -> {
                new MaterialAlertDialogBuilder(act)
                    .setTitle(R.string.settings_clear_web_cookies)
                    .setMessage(R.string.settings_clear_web_cookies_summary)
                    .setNegativeButton(R.string.cancel, null)
                    .setPositiveButton(R.string.clear_cookies, (dialog, which) ->
                        CookieManager.getInstance().removeAllCookies(null))
                    .show();
                return true;
            });
        }
        {
            Preference update = Objects.requireNonNull(findPreference(getString(R.string.preference_key_update)));
            update.setOnPreferenceClickListener(preference -> {
                act.startActivity(new Intent(act, UpdateCenterActivity.class));
                return true;
            });
        }
        {
            Preference bug = Objects.requireNonNull(findPreference(getString(R.string.preference_key_bug)));
            bug.setVisible(!BuildConfig.ISSUE_TRACKER_URL.isEmpty());
            bug.setOnPreferenceClickListener(preference -> {
                Intent i = new Intent(Intent.ACTION_VIEW, Uri.parse(BuildConfig.ISSUE_TRACKER_URL));
                startActivity(i);
                return true;
            });
        }
        {
            Preference bug = Objects.requireNonNull(findPreference(getString(R.string.preference_key_copy_logs)));
            bug.setOnPreferenceClickListener(preference -> {
                act.exportLogs();
                return true;
            });
        }
        {
            Preference credits = Objects.requireNonNull(findPreference(getString(R.string.preference_key_credits)));
            credits.setOnPreferenceClickListener(preference -> {
                try {
                    new MaterialAlertDialogBuilder(act)
                        .setTitle(R.string.app_name)
                        .setMessage(readLegalAsset("NOTICE") + "\n\n" + readLegalAsset("LICENSE"))
                        .setPositiveButton(R.string.ok, null)
                        .show();
                } catch (IOException e) {
                    LogUtility.e("Error reading legal notices", e);
                    FeedbackCenter.show(act, new FeedbackMessage(getString(R.string.error_retrieving),
                        FeedbackMessage.Category.ERROR, FeedbackMessage.Priority.ROUTINE,
                        "settings-legal-text", 4000, false, null, null));
                }
                return true;
            });
        }
        {
            Preference copySettings = Objects.requireNonNull(findPreference(getString(R.string.preference_key_copy_settings)));
            copySettings.setOnPreferenceClickListener(preference -> {
                try {
                    CopyToClipboardActivity.copyTextToClipboard(act, getDataSettings(act));
                } catch (IOException e) {
                    LogUtility.e("Error copying settings into clipboard", e);
                    FeedbackCenter.show(act, new FeedbackMessage(getString(R.string.clipboard_settings_error),
                        FeedbackMessage.Category.ERROR, FeedbackMessage.Priority.ROUTINE,
                        "settings-copy", 4000, false, null, null));
                }
                return true;
            });
        }
        {
            Preference export = Objects.requireNonNull(findPreference(getString(R.string.preference_key_export)));
            export.setOnPreferenceClickListener(preference -> {
                act.exportSettings();
                return true;
            });
        }
        {
            Preference _import = Objects.requireNonNull(findPreference(getString(R.string.preference_key_import)));
            _import.setOnPreferenceClickListener(preference -> {
                act.importSettings();
                return true;
            });
        }
        {
            Preference restore = Objects.requireNonNull(findPreference(getString(R.string.preference_key_restore_snapshot)));
            restore.setEnabled(false);
            restore.setSummary(R.string.restore_snapshot_checking);
            restore.setOnPreferenceClickListener(preference -> {
                act.restoreLastSnapshot();
                return true;
            });
            updateSnapshotAvailability(restore);
        }

        {
            ListPreference mirror = Objects.requireNonNull(findPreference(getString(R.string.preference_key_site_mirror)));
            mirror.setSummary(
                act.getSharedPreferences("Settings", Context.MODE_PRIVATE)
                    .getString(getString(R.string.preference_key_site_mirror), Utility.ORIGINAL_URL)
            );
            mirror.setOnPreferenceChangeListener((preference, newValue) -> {
                preference.setSummary(newValue.toString());
                return true;
            });
        }
    }

    public void updateStoragePreferenceVisibility(@Nullable PreferenceScreen root) {
        if (root == null) return;
        Preference fetchMetadata = root.findPreference(getString(R.string.preference_key_fetch_metadata));
        if (fetchMetadata != null) fetchMetadata.setVisible(Global.hasStoragePermission(requireContext()));
    }

    private void configureProxyPreference() {
        Preference preference = Objects.requireNonNull(findPreference(getString(R.string.preference_key_proxy)));
        updateProxySummary(preference);
        preference.setOnPreferenceClickListener(ignored -> {
            showProxyDialog(preference);
            return true;
        });
    }

    private void updateProxySummary(@NonNull Preference preference) {
        ProxyConfiguration configuration = Global.getProxyConfiguration(requireContext());
        switch (configuration.mode) {
            case DIRECT:
                preference.setSummary(R.string.proxy_summary_direct);
                break;
            case HTTP:
                preference.setSummary(getString(R.string.proxy_summary_http, configuration.host, configuration.port));
                break;
            case UNAVAILABLE:
                preference.setSummary(R.string.proxy_configuration_unavailable);
                break;
            case FOLLOW_SYSTEM:
            default:
                preference.setSummary(R.string.proxy_summary_follow_system);
                break;
        }
    }

    private void showProxyDialog(@NonNull Preference preference) {
        Context context = requireContext();
        ProxyDraftModel draftModel = new ViewModelProvider(requireActivity()).get(ProxyDraftModel.class);
        boolean restoring = draftModel.open;
        draftModel.open = true;
        long dialogGeneration = ++draftModel.dialogGeneration;
        ProxyConfiguration current = Global.getProxyConfiguration(context);
        LinearLayout content = new LinearLayout(context);
        content.setOrientation(LinearLayout.VERTICAL);
        int horizontal = (int) (24f * getResources().getDisplayMetrics().density + 0.5f);
        content.setPadding(horizontal, 0, horizontal, 0);

        Spinner mode = new Spinner(context);
        mode.setId(View.generateViewId());
        mode.setPromptId(R.string.proxy_mode);
        List<String> modes = new ArrayList<>(Arrays.asList(getString(R.string.proxy_mode_follow_system),
            getString(R.string.proxy_mode_direct), getString(R.string.proxy_mode_http)));
        if (current.mode == ProxyConfiguration.Mode.UNAVAILABLE)
            modes.add(getString(R.string.proxy_mode_unavailable));
        mode.setAdapter(new ArrayAdapter<>(context, android.R.layout.simple_spinner_dropdown_item,
            modes));
        mode.setSelection(current.mode == ProxyConfiguration.Mode.DIRECT ? 1
            : current.mode == ProxyConfiguration.Mode.HTTP ? 2
            : current.mode == ProxyConfiguration.Mode.UNAVAILABLE ? 3 : 0);
        TextView modeLabel = new TextView(context);
        modeLabel.setText(R.string.proxy_mode);
        modeLabel.setLabelFor(mode.getId());
        content.addView(modeLabel);
        content.addView(mode, new LinearLayout.LayoutParams(-1, -2));

        EditText host = proxyField(context, R.string.proxy_host, InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_URI);
        EditText port = proxyField(context, R.string.proxy_port, InputType.TYPE_CLASS_NUMBER);
        EditText username = proxyField(context, R.string.proxy_username, InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_NORMAL);
        EditText password = proxyField(context, R.string.proxy_password, InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        CheckBox clearAuthentication = new CheckBox(context);
        clearAuthentication.setText(R.string.proxy_clear_authentication);
        clearAuthentication.setVisibility(current.username() == null ? android.view.View.GONE : android.view.View.VISIBLE);
        TextView passwordNotice = new TextView(context);
        passwordNotice.setText(R.string.proxy_password_kept);
        passwordNotice.setTextAppearance(com.google.android.material.R.style.TextAppearance_Material3_BodySmall);
        passwordNotice.setVisibility(current.username() == null ? android.view.View.GONE : android.view.View.VISIBLE);
        Runnable updatePasswordNotice = () -> passwordNotice.setVisibility(
            mode.getSelectedItemPosition() == 2 && !clearAuthentication.isChecked()
                && password.getText().length() == 0
                && canKeepProxyPassword(current, host.getText().toString(), port.getText().toString(),
                    username.getText().toString()) ? View.VISIBLE : View.GONE);
        if (current.mode == ProxyConfiguration.Mode.HTTP) {
            host.setText(current.host);
            port.setText(String.format(Locale.ROOT, "%d", current.port));
            if (current.username() != null) username.setText(current.username());
        }
        if (restoring) {
            mode.setSelection(draftModel.mode);
            host.setText(draftModel.host);
            port.setText(draftModel.port);
            username.setText(draftModel.username);
            password.setText(draftModel.password);
            clearAuthentication.setChecked(draftModel.clearAuthentication);
        }
        content.addView(host);
        content.addView(port);
        content.addView(username);
        content.addView(password);
        content.addView(clearAuthentication);
        content.addView(passwordNotice);
        TextView testStatus = new TextView(context);
        testStatus.setTextAppearance(com.google.android.material.R.style.TextAppearance_Material3_BodySmall);
        testStatus.setVisibility(View.GONE);
        content.addView(testStatus);

        HttpUrl testEndpoint = HttpUrl.parse(BuildConfig.PROXY_TEST_ENDPOINT);
        boolean testAvailable = testEndpoint != null && testEndpoint.isHttps()
            && testEndpoint.username().isEmpty() && testEndpoint.password().isEmpty()
            && testEndpoint.fragment() == null && BuildConfig.PROXY_TEST_STATUS >= 200
            && BuildConfig.PROXY_TEST_STATUS < 300;
        Call[] testCall = { null };
        android.widget.Button[] testButtonRef = { null };
        Runnable cancelTest = () -> {
            Call call = testCall[0];
            testCall[0] = null;
            if (call != null) call.cancel();
            testStatus.setVisibility(View.GONE);
            if (testButtonRef[0] != null) testButtonRef[0].setText(R.string.proxy_test);
        };
        TextWatcher draftWatcher = new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence text, int start, int count, int after) { }
            @Override public void onTextChanged(CharSequence text, int start, int before, int count) {
                cancelTest.run();
                updatePasswordNotice.run();
            }
            @Override public void afterTextChanged(Editable text) { }
        };
        host.addTextChangedListener(draftWatcher);
        port.addTextChangedListener(draftWatcher);
        username.addTextChangedListener(draftWatcher);
        password.addTextChangedListener(draftWatcher);

        boolean[] saving = { draftModel.saving };
        Runnable updateFields = () -> {
            boolean visible = mode.getSelectedItemPosition() == 2;
            int visibility = visible ? android.view.View.VISIBLE : android.view.View.GONE;
            host.setVisibility(visibility);
            port.setVisibility(visibility);
            username.setVisibility(visibility);
            password.setVisibility(visibility);
            clearAuthentication.setVisibility(visible && current.username() != null
                ? android.view.View.VISIBLE : android.view.View.GONE);
            updatePasswordNotice.run();
            username.setEnabled(!saving[0] && !clearAuthentication.isChecked());
            password.setEnabled(!saving[0] && !clearAuthentication.isChecked());
        };
        int[] lastMode = { mode.getSelectedItemPosition() };
        mode.setOnItemSelectedListener(new android.widget.AdapterView.OnItemSelectedListener() {
            @Override public void onItemSelected(android.widget.AdapterView<?> parent, android.view.View view, int position, long id) {
                if (lastMode[0] != position) cancelTest.run();
                lastMode[0] = position;
                updateFields.run();
            }
            @Override public void onNothingSelected(android.widget.AdapterView<?> parent) { updateFields.run(); }
        });
        clearAuthentication.setOnCheckedChangeListener((button, checked) -> {
            cancelTest.run();
            updateFields.run();
        });
        updateFields.run();

        android.widget.ScrollView scroll = new android.widget.ScrollView(context);
        scroll.setFillViewport(true);
        scroll.addView(content);
        MaterialAlertDialogBuilder builder = new MaterialAlertDialogBuilder(context)
            .setTitle(R.string.proxy_dialog_title)
            .setView(scroll)
            .setNegativeButton(R.string.cancel, null)
            .setPositiveButton(R.string.proxy_save, null);
        if (testAvailable) builder.setNeutralButton(R.string.proxy_test, null);
        androidx.appcompat.app.AlertDialog dialog = builder.create();
        proxyDialog = dialog;
        boolean[] preserveDraft = { false };
        Runnable[] dialogListener = { null };
        retainProxyDraft = () -> {
            preserveDraft[0] = true;
            draftModel.mode = mode.getSelectedItemPosition();
            draftModel.host = host.getText().toString();
            draftModel.port = port.getText().toString();
            draftModel.username = username.getText().toString();
            draftModel.password = password.getText().toString();
            draftModel.clearAuthentication = clearAuthentication.isChecked();
        };
        dialog.setOnDismissListener(ignored -> {
            cancelTest.run();
            if (draftModel.listener == dialogListener[0]) draftModel.listener = null;
            if (!preserveDraft[0] && draftModel.dialogGeneration == dialogGeneration) draftModel.clear();
            if (proxyDialog == dialog) {
                proxyDialog = null;
                retainProxyDraft = null;
            }
        });
        dialog.setOnShowListener(ignored -> {
            android.widget.Button testButton = dialog.getButton(android.app.AlertDialog.BUTTON_NEUTRAL);
            testButtonRef[0] = testButton;
            android.widget.Button saveButton = dialog.getButton(android.app.AlertDialog.BUTTON_POSITIVE);
            android.widget.Button cancelButton = dialog.getButton(android.app.AlertDialog.BUTTON_NEGATIVE);
            Runnable updateSaving = () -> {
                saving[0] = draftModel.saving;
                saveButton.setEnabled(!saving[0]);
                cancelButton.setEnabled(!saving[0]);
                if (testButton != null) testButton.setEnabled(!saving[0]);
                mode.setEnabled(!saving[0]);
                host.setEnabled(!saving[0]);
                port.setEnabled(!saving[0]);
                clearAuthentication.setEnabled(!saving[0]);
                updateFields.run();
                dialog.setCancelable(!saving[0]);
            };
            dialogListener[0] = () -> {
                if (!dialog.isShowing()) return;
                updateSaving.run();
                if (!draftModel.open) {
                    updateProxySummary(preference);
                    dialog.dismiss();
                } else if (draftModel.failed) {
                    draftModel.failed = false;
                    Toast.makeText(context, R.string.proxy_save_failed, Toast.LENGTH_LONG).show();
                }
            };
            draftModel.listener = dialogListener[0];
            updateSaving.run();
            if (draftModel.failed) draftModel.listener.run();
            if (testButton != null) testButton.setOnClickListener(view -> {
                if (testCall[0] != null) {
                    cancelTest.run();
                    testButton.setText(R.string.proxy_test);
                    return;
                }
                ProxyConfiguration draft = readProxyDraft(mode, host, port, username, password,
                    clearAuthentication, current);
                if (draft == null) return;
                Call call = ProxyConnectionProbe.newCall(draft, Objects.requireNonNull(testEndpoint));
                testCall[0] = call;
                testStatus.setText(R.string.proxy_test_running);
                testStatus.setVisibility(View.VISIBLE);
                testButton.setText(R.string.proxy_test_cancel);
                call.enqueue(new Callback() {
                    @Override public void onFailure(@NonNull Call completed, @NonNull IOException exception) {
                        MAIN_HANDLER.post(() -> {
                            if (!dialog.isShowing() || testCall[0] != completed) return;
                            testCall[0] = null;
                            testButton.setText(R.string.proxy_test);
                            int message;
                            switch (ProxyConnectionProbe.classifyFailure(exception)) {
                                case TIMEOUT: message = R.string.proxy_test_timeout; break;
                                case DNS: message = R.string.proxy_test_dns_failed; break;
                                case TLS: message = R.string.proxy_test_tls_failed; break;
                                case CONNECT: message = R.string.proxy_test_connect_failed; break;
                                default: message = R.string.proxy_test_failed; break;
                            }
                            testStatus.setText(message);
                        });
                    }

                    @Override public void onResponse(@NonNull Call completed, @NonNull Response response) {
                        int code = response.code();
                        response.close();
                        MAIN_HANDLER.post(() -> {
                            if (!dialog.isShowing() || testCall[0] != completed) return;
                            testCall[0] = null;
                            testButton.setText(R.string.proxy_test);
                            testStatus.setText(code == BuildConfig.PROXY_TEST_STATUS
                                ? R.string.proxy_test_success : R.string.proxy_test_failed);
                        });
                    }
                });
            });
            dialog.getButton(android.app.AlertDialog.BUTTON_POSITIVE).setOnClickListener(view -> {
                ProxyConfiguration draft = readProxyDraft(mode, host, port, username, password,
                    clearAuthentication, current);
                if (draft == null) return;
                cancelTest.run();
                if (testButton != null) {
                    testButton.setText(R.string.proxy_test);
                    testButton.setEnabled(false);
                }
                draftModel.saving = true;
                updateSaving.run();
                Global.saveProxyConfigurationAsync(context.getApplicationContext(), draft, failure -> {
                    draftModel.saving = false;
                    Runnable listener = draftModel.listener;
                    if (failure == null) draftModel.clear();
                    else {
                        LogUtility.w("Unable to save proxy settings", failure);
                        draftModel.failed = true;
                    }
                    if (listener != null) listener.run();
                });
            });
        });
        dialog.show();
    }

    private static boolean canKeepProxyPassword(ProxyConfiguration current, String host, String port, String username) {
        if (current.mode != ProxyConfiguration.Mode.HTTP || current.password() == null
            || !Objects.equals(current.username(), username)) return false;
        try {
            ProxyConfiguration endpoint = ProxyConfiguration.http(host, Integer.parseInt(port.trim()), null, null, 0L);
            return Objects.equals(current.host, endpoint.host) && current.port == endpoint.port;
        } catch (IllegalArgumentException exception) {
            return false;
        }
    }

    @Nullable
    private ProxyConfiguration readProxyDraft(@NonNull Spinner mode, @NonNull EditText host, @NonNull EditText port,
                                              @NonNull EditText username, @NonNull EditText password,
                                              @NonNull CheckBox clearAuthentication,
                                              @NonNull ProxyConfiguration current) {
        long version = current.version + 1L;
        int selected = mode.getSelectedItemPosition();
        if (selected == 0) return ProxyConfiguration.followSystem(version);
        if (selected == 1) return ProxyConfiguration.direct(version);
        if (selected == 3) {
            Toast.makeText(requireContext(), R.string.proxy_choose_mode, Toast.LENGTH_LONG).show();
            return null;
        }
        String hostValue = host.getText().toString();
        int portValue;
        try {
            portValue = Integer.parseInt(port.getText().toString().trim());
        } catch (NumberFormatException exception) {
            port.setError(getString(R.string.proxy_invalid_port));
            port.requestFocus();
            return null;
        }
        String usernameValue = clearAuthentication.isChecked() ? "" : username.getText().toString();
        String passwordValue = clearAuthentication.isChecked() ? "" : password.getText().toString();
        if (!clearAuthentication.isChecked() && passwordValue.isEmpty()
            && canKeepProxyPassword(current, hostValue, port.getText().toString(), usernameValue))
            passwordValue = current.password();
        try {
            return ProxyConfiguration.http(hostValue, portValue,
                usernameValue.isEmpty() ? null : usernameValue,
                passwordValue.isEmpty() ? null : passwordValue, version);
        } catch (ProxyConfiguration.ValidationException exception) {
            EditText invalidField;
            int message;
            switch (exception.field) {
                case PORT:
                    invalidField = port;
                    message = R.string.proxy_invalid_port;
                    break;
                case USERNAME:
                    invalidField = username;
                    message = R.string.proxy_invalid_username_format;
                    break;
                case PASSWORD:
                    invalidField = password;
                    message = R.string.proxy_invalid_password_format;
                    break;
                case CREDENTIALS:
                    invalidField = usernameValue.isEmpty() ? username : password;
                    message = R.string.proxy_invalid_credentials;
                    break;
                default:
                    invalidField = host;
                    message = R.string.proxy_invalid_host;
                    break;
            }
            invalidField.setError(getString(message));
            invalidField.requestFocus();
            return null;
        }
    }

    private EditText proxyField(@NonNull Context context, int hint, int inputType) {
        EditText field = new EditText(context);
        field.setHint(hint);
        field.setSingleLine(true);
        field.setInputType(inputType);
        field.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
        return field;
    }

    private void updateImageCacheSummary(@NonNull Preference cache, long bytes, @Nullable Exception error) {
        String size = error != null
            ? getString(R.string.image_cache_size_unavailable)
            : Formatter.formatFileSize(requireContext(), bytes);
        String lastCleared = cacheClearSummary(
            CacheClearHistory.lastClearedAt(requireContext(), CacheClearHistory.Category.IMAGE),
            R.string.summary_cache_last_cleared);
        cache.setSummary(getString(R.string.image_cache_size, size, lastCleared));
    }

    private String readLegalAsset(String name) throws IOException {
        StringBuilder text = new StringBuilder();
        try (BufferedReader reader = new BufferedReader(new InputStreamReader(
            requireContext().getAssets().open(name), StandardCharsets.UTF_8))) {
            String line;
            while ((line = reader.readLine()) != null) {
                text.append(line).append('\n');
            }
        }
        return text.toString();
    }

    @Override
    public void onResume() {
        super.onResume();
        if (act == null) return;
        ProxyDraftModel proxyDraft = new ViewModelProvider(requireActivity()).get(ProxyDraftModel.class);
        Preference proxyPreference = findPreference(getString(R.string.preference_key_proxy));
        if (proxyPreference != null && proxyDialog == null) {
            updateProxySummary(proxyPreference);
            if (proxyDraft.open) showProxyDialog(proxyPreference);
        }
        updateCacheClearSummaries();
        updateManagedCacheUsage();
        OnlineFavoriteClient.observe(act, favoriteCacheObserver);
        updateFavoriteCacheUsage();
        if (findPreference(getString(R.string.preference_key_online_favorite_page_usage)) != null) {
            scheduleFavoritePageCacheTrim();
            updateFavoritePageCacheUsage();
        }
        if (findPreference(getString(R.string.preference_key_online_favorite_page_metrics)) != null)
            updateFavoritePageCacheMetrics();
        if (findPreference(getString(R.string.preference_key_search_page_usage)) != null) {
            scheduleSearchPageCacheTrim();
            updateSearchPageCacheUsage();
        }
        if (findPreference(getString(R.string.preference_key_search_page_metrics)) != null)
            updateSearchPageCacheMetrics();
        if (findPreference(getString(R.string.preference_key_gallery_detail_usage)) != null) {
            scheduleGalleryDetailCacheTrim();
            updateGalleryDetailCacheUsage();
        }
        if (findPreference(getString(R.string.preference_key_reader_prefetch_metrics)) != null)
            updateReaderPrefetchMetrics();
        Preference accountTags = findPreference(getString(R.string.preference_key_use_account_tag));
        if (accountTags != null) updateAccountTagAvailability(accountTags);
        Preference restore = findPreference(getString(R.string.preference_key_restore_snapshot));
        if (restore != null) updateSnapshotAvailability(restore);
    }

    @Override
    public void onPause() {
        favoritePageCacheGeneration.incrementAndGet();
        favoritePageMetricsGeneration.incrementAndGet();
        searchPageCacheGeneration.incrementAndGet();
        searchPageMetricsGeneration.incrementAndGet();
        readerPrefetchMetricsGeneration.incrementAndGet();
        galleryDetailCacheGeneration.incrementAndGet();
        managedCacheGeneration.incrementAndGet();
        OnlineFavoriteClient.removeObserver(favoriteCacheObserver);
        super.onPause();
    }

    private void updateReaderPrefetchMetrics() {
        SettingsActivity activity = act;
        if (!isAdded() || !isResumed() || activity == null) return;
        Preference metrics = findPreference(getString(R.string.preference_key_reader_prefetch_metrics));
        Preference waits = findPreference(getString(R.string.preference_key_reader_wait_metrics));
        if (metrics == null || waits == null) return;

        int generation = readerPrefetchMetricsGeneration.incrementAndGet();
        metrics.setSummary(R.string.summary_reader_prefetch_metrics_checking);
        waits.setSummary(R.string.summary_reader_wait_metrics_checking);
        Context application = activity.getApplicationContext();
        ReaderPrefetchStatsStore.executeIo(() -> {
            ReaderPrefetchStatsStore.Stats stats = null;
            RuntimeException failure = null;
            try (ReaderPrefetchStatsStore store = ReaderPrefetchStatsStore.open(application)) {
                stats = store.stats();
            } catch (RuntimeException error) {
                failure = error;
            }
            ReaderPrefetchStatsStore.Stats result = stats;
            RuntimeException error = failure;
            MAIN_HANDLER.post(() -> {
                if (!isAdded() || !isResumed() || getActivity() != activity || activity.isFinishing()
                    || readerPrefetchMetricsGeneration.get() != generation) return;
                Locale locale = getResources().getConfiguration().getLocales().get(0);
                NumberFormat integerFormat = NumberFormat.getIntegerInstance(locale);
                if (error != null || result == null) {
                    metrics.setSummary(R.string.summary_reader_prefetch_metrics_unavailable);
                    waits.setSummary(R.string.summary_reader_wait_metrics_unavailable);
                } else if (result.isEmpty()) {
                    metrics.setSummary(R.string.summary_reader_prefetch_metrics_empty);
                } else {
                    metrics.setSummary(getString(R.string.summary_reader_prefetch_metrics,
                        Formatter.formatFileSize(activity, result.responseBodyBytes),
                        integerFormat.format(result.cancelledRequests)));
                }
                if (error == null && result != null) {
                    if (result.visibleWaitSamples == 0) {
                        waits.setSummary(R.string.summary_reader_wait_metrics_empty);
                    } else {
                        NumberFormat format = NumberFormat.getNumberInstance(locale);
                        format.setMaximumFractionDigits(2);
                        String seconds = format.format((double) result.visibleWaitMillis / result.visibleWaitSamples / 1000.0);
                        String samples = integerFormat.format(result.visibleWaitSamples);
                        waits.setSummary(getString(R.string.summary_reader_wait_metrics, seconds, samples));
                    }
                }
            });
        });
    }

    private void updateManagedCacheUsage() {
        SettingsActivity activity = act;
        if (!isAdded() || !isResumed() || activity == null) return;
        Preference overview = findPreference(getString(R.string.preference_key_managed_cache_usage));
        Preference readerSnapshotUsage = findPreference(
            getString(R.string.preference_key_reader_snapshot_usage));
        if (overview == null && readerSnapshotUsage == null) return;
        int generation = managedCacheGeneration.incrementAndGet();
        if (overview != null) {
            overview.setEnabled(false);
            overview.setSummary(R.string.managed_cache_usage_checking);
        }
        if (readerSnapshotUsage != null)
            readerSnapshotUsage.setSummary(R.string.reader_snapshot_usage_checking);
        ManagedCacheStorage.measure(activity, usage -> {
            if (!isAdded() || getActivity() != activity || activity.isFinishing()
                || managedCacheGeneration.get() != generation) return;
            managedCacheUsage = usage;
            if (overview != null) {
                overview.setEnabled(true);
                long total = usage.totalBytes();
                if (total == ManagedCacheStorage.UNAVAILABLE) {
                    overview.setSummary(R.string.managed_cache_usage_unavailable);
                } else {
                    overview.setSummary(getString(R.string.summary_managed_cache_usage,
                        Formatter.formatFileSize(activity, total)));
                }
            }
            if (readerSnapshotUsage != null) {
                String size = formatManagedCacheBytes(usage.readerSnapshotBytes);
                readerSnapshotUsage.setSummary(getString(R.string.summary_reader_snapshot_usage, size));
            }
        });
    }

    @NonNull
    private String formatManagedCacheBytes(long bytes) {
        return bytes == ManagedCacheStorage.UNAVAILABLE
            ? getString(R.string.managed_cache_size_unavailable)
            : Formatter.formatFileSize(requireContext(), bytes);
    }

    private void clearManagedCaches(Preference clearPreference) {
        SettingsActivity activity = act;
        if (activity == null) return;
        clearPreference.setEnabled(false);
        ManagedCacheStorage.clearAll(activity, result -> {
            if (!isAdded() || getActivity() != activity || activity.isFinishing()) return;
            clearPreference.setEnabled(true);
            Preference imageCache = findPreference(getString(R.string.preference_key_cache));
            if (imageCache != null) {
                imageCache.setEnabled(true);
                updateImageCacheSummary(imageCache, result.imageCacheBytes, result.imageError);
            }
            updateFavoritePageCacheUsage();
            updateFavoritePageCacheMetrics();
            updateSearchPageCacheUsage();
            updateSearchPageCacheMetrics();
            updateGalleryDetailCacheUsage();
            updateManagedCacheUsage();
            updateCacheClearSummaries();

            String favoritePages = getString(result.favoritePagesCleared
                ? R.string.managed_cache_clear_cleared : R.string.managed_cache_clear_failed);
            String browsePages = getString(result.browsePagesCleared
                ? R.string.managed_cache_clear_cleared : R.string.managed_cache_clear_failed);
            String galleryDetails = getString(result.galleryDetailsCleared
                ? R.string.managed_cache_clear_cleared : R.string.managed_cache_clear_failed);
            String readerSnapshots = getString(result.readerSnapshotsSkipped
                ? R.string.managed_cache_clear_skipped
                : result.readerSnapshotsCleared
                    ? R.string.managed_cache_clear_cleared : R.string.managed_cache_clear_failed);
            new MaterialAlertDialogBuilder(activity)
                .setTitle(R.string.title_managed_cache_clear_result)
                .setMessage(getString(R.string.managed_cache_clear_result,
                    getString(result.imageError == null
                        ? R.string.managed_cache_clear_cleared : R.string.managed_cache_clear_failed),
                    favoritePages, browsePages, readerSnapshots, galleryDetails))
                .setPositiveButton(android.R.string.ok, null)
                .show();
        });
    }

    private static void showCacheFeedback(SettingsActivity activity, int messageId,
            FeedbackMessage.Category category, String key, long lifetimeMillis) {
        FeedbackCenter.show(activity, new FeedbackMessage(activity.getString(messageId), category,
            category == FeedbackMessage.Category.ERROR
                ? FeedbackMessage.Priority.NORMAL : FeedbackMessage.Priority.ROUTINE,
            key, lifetimeMillis, false, null, null));
    }

    private void clearReaderSnapshots(Preference clearPreference) {
        SettingsActivity activity = act;
        if (activity == null) return;
        clearPreference.setEnabled(false);
        ManagedCacheStorage.clearReaderSnapshots(activity, status -> {
            if (!isAdded() || getActivity() != activity || activity.isFinishing()) return;
            clearPreference.setEnabled(true);
            updateManagedCacheUsage();
            updateCacheClearSummaries();
            int message = status == ManagedCacheStorage.ReaderSnapshotClearStatus.CLEARED
                ? R.string.reader_snapshots_cleared
                : status == ManagedCacheStorage.ReaderSnapshotClearStatus.SKIPPED_ACTIVE
                    ? R.string.reader_snapshots_skipped : R.string.reader_snapshots_clear_failed;
            showCacheFeedback(activity, message,
                status == ManagedCacheStorage.ReaderSnapshotClearStatus.CLEARED
                    ? FeedbackMessage.Category.SUCCESS
                    : status == ManagedCacheStorage.ReaderSnapshotClearStatus.SKIPPED_ACTIVE
                        ? FeedbackMessage.Category.WARNING : FeedbackMessage.Category.ERROR,
                "cache-reader-snapshots", 3500);
        });
    }

    private void updateFavoriteCacheUsage() {
        if (!isAdded() || act == null) return;
        Preference usage = findPreference(getString(R.string.preference_key_online_favorite_state_usage));
        if (usage == null) return;
        OnlineFavoriteClient.getCacheUsage(act, cacheUsage -> {
            if (!isAdded() || !isResumed()) return;
            if (!cacheUsage.available) {
                usage.setSummary(R.string.online_favorite_state_usage_unavailable);
            } else if (!cacheUsage.hasAccount) {
                usage.setSummary(R.string.online_favorite_state_usage_no_account);
            } else {
                usage.setSummary(getString(R.string.summary_online_favorite_state_usage,
                    cacheUsage.memoryEntryCount, cacheUsage.persistedEntryCount,
                    Formatter.formatFileSize(requireContext(), cacheUsage.persistedJsonBytes)));
            }
        });
    }

    private void updateCacheClearSummaries() {
        if (!isAdded() || act == null) return;
        setCacheClearSummary(R.string.preference_key_online_favorite_pages_clear,
            CacheClearHistory.Category.FAVORITE_PAGES);
        setCacheClearSummary(R.string.preference_key_search_pages_clear, CacheClearHistory.Category.BROWSE_PAGES);
        setCacheClearSummary(R.string.preference_key_gallery_detail_clear, CacheClearHistory.Category.GALLERY_DETAILS);
        setCacheClearSummary(R.string.preference_key_reader_snapshot_clear,
            CacheClearHistory.Category.READER_SNAPSHOTS);
        Preference clearAll = findPreference(getString(R.string.preference_key_managed_cache_clear));
        if (clearAll != null) {
            clearAll.setSummary(cacheClearSummary(CacheClearHistory.lastManagedClearAt(act),
                R.string.summary_managed_cache_last_fully_cleared));
        }
    }

    private void setCacheClearSummary(int keyResource, CacheClearHistory.Category category) {
        Preference clear = findPreference(getString(keyResource));
        if (clear != null) {
            clear.setSummary(cacheClearSummary(CacheClearHistory.lastClearedAt(act, category),
                R.string.summary_cache_last_cleared));
        }
    }

    private String cacheClearSummary(long timestamp, int summaryResource) {
        long now = System.currentTimeMillis();
        String time;
        if (timestamp <= 0) {
            time = getString(R.string.cache_clear_never);
        } else if (timestamp <= now && now - timestamp < DateUtils.MINUTE_IN_MILLIS) {
            time = getString(R.string.cache_clear_just_now);
        } else {
            time = LocalizedDateTime.formatRelative(requireContext(), timestamp, now);
        }
        return getString(summaryResource, time);
    }

    private void scheduleGalleryDetailCacheTrim() {
        SettingsActivity activity = act;
        if (activity == null) return;
        Context application = activity.getApplicationContext();
        MAIN_HANDLER.post(() -> FAVORITE_PAGE_CACHE_WORKER.execute(() -> {
            try (GalleryDetailCacheStore store = GalleryDetailCacheStore.open(application)) {
                store.trimToLimits();
            } catch (RuntimeException error) {
                LogUtility.w("Unable to apply gallery detail cache settings", error);
            }
            MAIN_HANDLER.post(() -> {
                updateGalleryDetailCacheUsage();
                updateManagedCacheUsage();
            });
        }));
    }

    private void updateGalleryDetailCacheUsage() {
        SettingsActivity activity = act;
        if (!isAdded() || !isResumed() || activity == null) return;
        Preference usage = findPreference(getString(R.string.preference_key_gallery_detail_usage));
        Preference metrics = findPreference(getString(R.string.preference_key_gallery_detail_metrics));
        Preference clear = findPreference(getString(R.string.preference_key_gallery_detail_clear));
        if (usage == null || clear == null || galleryDetailClearInProgress) return;
        int generation = galleryDetailCacheGeneration.incrementAndGet();
        clear.setEnabled(false);
        Context application = activity.getApplicationContext();
        FAVORITE_PAGE_CACHE_WORKER.execute(() -> {
            GalleryDetailCacheStore.Stats stats = null;
            GalleryDetailCacheStore.CacheMetrics cacheMetrics = null;
            RuntimeException failure = null;
            try (GalleryDetailCacheStore store = GalleryDetailCacheStore.open(application)) {
                stats = store.stats();
                cacheMetrics = store.cacheMetrics();
            } catch (RuntimeException error) {
                failure = error;
            }
            GalleryDetailCacheStore.Stats result = stats;
            GalleryDetailCacheStore.CacheMetrics metricsResult = cacheMetrics;
            RuntimeException error = failure;
            MAIN_HANDLER.post(() -> {
                if (!isAdded() || !isResumed() || getActivity() != activity || activity.isFinishing()
                    || galleryDetailCacheGeneration.get() != generation || galleryDetailClearInProgress) return;
                if (error != null || result == null) {
                    usage.setSummary(R.string.gallery_detail_usage_unavailable);
                    if (metrics != null) metrics.setSummary(R.string.gallery_detail_metrics_unavailable);
                    return;
                }
                String lastAccessed = result.lastAccessedAt <= 0
                    ? getString(R.string.gallery_detail_never_accessed)
                    : LocalizedDateTime.formatRelative(activity,
                        result.lastAccessedAt, System.currentTimeMillis());
                usage.setSummary(getString(R.string.summary_gallery_detail_usage,
                    result.entries, Formatter.formatFileSize(activity, result.bytes), lastAccessed));
                clear.setEnabled(result.entries > 0);
                if (metrics != null) {
                    if (metricsResult == null) {
                        metrics.setSummary(R.string.gallery_detail_metrics_unavailable);
                    } else {
                        long lookups = metricsResult.cacheHits > Long.MAX_VALUE - metricsResult.cacheMisses
                            ? Long.MAX_VALUE : metricsResult.cacheHits + metricsResult.cacheMisses;
                        if (lookups == 0) {
                            metrics.setSummary(withCachedFallbackSummary(getString(R.string.summary_gallery_detail_metrics_empty,
                                metricsResult.refreshSuccesses, metricsResult.refreshFailures,
                                metricsResult.entryEvictions), metricsResult.cachedFallbacks));
                        } else {
                            String hitRate = NumberFormat.getPercentInstance(
                                activity.getResources().getConfiguration().getLocales().get(0))
                                .format((double) metricsResult.cacheHits / lookups);
                            metrics.setSummary(withCachedFallbackSummary(getString(R.string.summary_gallery_detail_metrics,
                                metricsResult.cacheHits, metricsResult.cacheMisses, hitRate,
                                metricsResult.refreshSuccesses, metricsResult.refreshFailures,
                                metricsResult.entryEvictions), metricsResult.cachedFallbacks));
                        }
                    }
                }
            });
        });
    }

    private void clearGalleryDetails(Preference clearPreference) {
        SettingsActivity activity = act;
        if (activity == null || galleryDetailClearInProgress) return;
        galleryDetailClearInProgress = true;
        clearPreference.setEnabled(false);
        galleryDetailCacheGeneration.incrementAndGet();
        GalleryDetailCacheStore.ClearToken token = GalleryDetailCacheStore.markClearPending();
        Context application = activity.getApplicationContext();
        try {
            FAVORITE_PAGE_CACHE_WORKER.execute(() -> {
                RuntimeException failure = null;
                try (GalleryDetailCacheStore store = GalleryDetailCacheStore.open(application)) {
                    store.clearAll(token);
                } catch (RuntimeException error) {
                    failure = error;
                    LogUtility.w("Unable to clear gallery detail cache", error);
                } finally {
                    GalleryDetailCacheStore.cancelPendingClear(token);
                }
                RuntimeException error = failure;
                if (error == null) CacheClearHistory.record(application, CacheClearHistory.Category.GALLERY_DETAILS);
                MAIN_HANDLER.post(() -> {
                    galleryDetailClearInProgress = false;
                    if (!isAdded() || getActivity() != activity || activity.isFinishing()) return;
                    showCacheFeedback(activity, error == null
                        ? R.string.gallery_details_cleared : R.string.gallery_details_clear_failed,
                        error == null ? FeedbackMessage.Category.SUCCESS : FeedbackMessage.Category.ERROR,
                        "cache-gallery-details", error == null ? 2800 : 4500);
                    updateGalleryDetailCacheUsage();
                    updateManagedCacheUsage();
                    updateCacheClearSummaries();
                });
            });
        } catch (RuntimeException error) {
            GalleryDetailCacheStore.cancelPendingClear(token);
            galleryDetailClearInProgress = false;
            clearPreference.setEnabled(true);
            LogUtility.w("Unable to schedule gallery detail cache clear", error);
            showCacheFeedback(activity, R.string.gallery_details_clear_failed,
                FeedbackMessage.Category.ERROR, "cache-gallery-details", 4500);
        }
    }

    private void scheduleSearchPageCacheTrim() {
        SettingsActivity activity = act;
        if (activity == null) return;
        MAIN_HANDLER.post(() -> FAVORITE_PAGE_CACHE_WORKER.execute(() -> {
            SearchPageStore store = null;
            try {
                store = SearchPageStore.open(activity.getApplicationContext());
                store.trimToLimits();
            } catch (RuntimeException error) {
                LogUtility.w("Unable to apply search page cache settings", error);
            } finally {
                if (store != null) store.close();
            }
            MAIN_HANDLER.post(() -> {
                updateSearchPageCacheUsage();
                updateManagedCacheUsage();
            });
        }));
    }

    private void updateSearchPageCacheUsage() {
        SettingsActivity activity = act;
        if (!isAdded() || activity == null) return;
        Preference usage = findPreference(getString(R.string.preference_key_search_page_usage));
        Preference clear = findPreference(getString(R.string.preference_key_search_pages_clear));
        if (usage == null || clear == null) return;

        int generation = searchPageCacheGeneration.incrementAndGet();
        clear.setEnabled(false);
        Context application = activity.getApplicationContext();
        FAVORITE_PAGE_CACHE_WORKER.execute(() -> {
            SearchPageStore.PageStats stats = null;
            RuntimeException failure = null;
            SearchPageStore store = null;
            try {
                store = SearchPageStore.open(application);
                stats = store.stats();
            } catch (RuntimeException error) {
                failure = error;
            } finally {
                if (store != null) {
                    try {
                        store.close();
                    } catch (RuntimeException error) {
                        if (failure == null) failure = error;
                    }
                }
            }
            SearchPageStore.PageStats result = stats;
            RuntimeException error = failure;
            MAIN_HANDLER.post(() -> {
                if (!isAdded() || getActivity() != activity || activity.isFinishing()
                    || searchPageCacheGeneration.get() != generation) return;
                if (error != null || result == null) {
                    usage.setSummary(R.string.search_page_usage_unavailable);
                    clear.setEnabled(false);
                    return;
                }
                String lastSynced = result.lastSyncedAt <= 0
                    ? getString(R.string.search_page_never_synced)
                    : LocalizedDateTime.formatRelative(activity, result.lastSyncedAt, System.currentTimeMillis());
                usage.setSummary(getString(R.string.summary_search_page_usage,
                    result.pageCount, Formatter.formatFileSize(activity, result.bytes), lastSynced));
                clear.setEnabled(result.pageCount > 0);
            });
        });
    }

    private String withCachedFallbackSummary(String summary, long fallbackCount) {
        return summary + "\n" + getString(R.string.summary_cached_fallbacks, fallbackCount);
    }

    private void updateSearchPageCacheMetrics() {
        SettingsActivity activity = act;
        if (!isAdded() || activity == null) return;
        Preference metrics = findPreference(getString(R.string.preference_key_search_page_metrics));
        if (metrics == null) return;

        int generation = searchPageMetricsGeneration.incrementAndGet();
        metrics.setSummary(R.string.search_page_metrics_checking);
        Context application = activity.getApplicationContext();
        FAVORITE_PAGE_CACHE_WORKER.execute(() -> {
            SearchPageStore.CacheMetrics stats = null;
            RuntimeException failure = null;
            SearchPageStore store = null;
            try {
                store = SearchPageStore.open(application);
                stats = store.cacheMetrics();
            } catch (RuntimeException error) {
                failure = error;
            } finally {
                if (store != null) {
                    try {
                        store.close();
                    } catch (RuntimeException error) {
                        if (failure == null) failure = error;
                    }
                }
            }
            SearchPageStore.CacheMetrics result = stats;
            RuntimeException error = failure;
            MAIN_HANDLER.post(() -> {
                if (!isAdded() || getActivity() != activity || activity.isFinishing()
                    || searchPageMetricsGeneration.get() != generation) return;
                if (error != null || result == null) {
                    metrics.setSummary(R.string.search_page_metrics_unavailable);
                    return;
                }
                long lookups = result.cacheHits > Long.MAX_VALUE - result.cacheMisses
                    ? Long.MAX_VALUE : result.cacheHits + result.cacheMisses;
                if (lookups == 0) {
                    metrics.setSummary(withCachedFallbackSummary(getString(R.string.summary_search_page_metrics_empty,
                        result.refreshSuccesses, result.refreshFailures, result.pageEvictions), result.cachedFallbacks));
                    return;
                }
                String hitRate = NumberFormat.getPercentInstance(
                    activity.getResources().getConfiguration().getLocales().get(0))
                    .format((double) result.cacheHits / lookups);
                metrics.setSummary(withCachedFallbackSummary(getString(R.string.summary_search_page_metrics,
                    result.cacheHits, result.cacheMisses, hitRate, result.refreshSuccesses,
                    result.refreshFailures, result.pageEvictions), result.cachedFallbacks));
            });
        });
    }

    private void clearSearchPages(Preference clearPreference) {
        SettingsActivity activity = act;
        if (activity == null) return;
        clearPreference.setEnabled(false);
        int generation = searchPageCacheGeneration.incrementAndGet();
        SearchPageStore.markClearPending();
        Context application = activity.getApplicationContext();
        FAVORITE_PAGE_CACHE_WORKER.execute(() -> {
            RuntimeException failure = null;
            SearchPageStore store = null;
            try {
                store = SearchPageStore.open(application);
                store.clearAll();
            } catch (RuntimeException error) {
                failure = error;
            } finally {
                if (store != null) {
                    try {
                        store.close();
                    } catch (RuntimeException error) {
                        if (failure == null) failure = error;
                    }
                } else {
                    SearchPageStore.cancelPendingClear();
                }
            }
            RuntimeException error = failure;
            if (error == null) CacheClearHistory.record(application, CacheClearHistory.Category.BROWSE_PAGES);
            MAIN_HANDLER.post(() -> {
                if (!isAdded() || getActivity() != activity || activity.isFinishing()
                    || searchPageCacheGeneration.get() != generation) return;
                showCacheFeedback(activity, error == null
                    ? R.string.search_pages_cleared : R.string.search_pages_clear_failed,
                    error == null ? FeedbackMessage.Category.SUCCESS : FeedbackMessage.Category.ERROR,
                    "cache-search-pages", error == null ? 2800 : 4500);
                updateSearchPageCacheUsage();
                updateSearchPageCacheMetrics();
                updateManagedCacheUsage();
                updateCacheClearSummaries();
            });
        });
    }

    private void scheduleFavoritePageCacheTrim() {
        SettingsActivity activity = act;
        if (activity == null) return;
        MAIN_HANDLER.post(() -> FAVORITE_PAGE_CACHE_WORKER.execute(() -> {
            OnlineFavoritePageStore store = null;
            try {
                store = OnlineFavoritePageStore.open(activity.getApplicationContext());
                store.trimToLimits();
            } catch (RuntimeException error) {
                LogUtility.w("Unable to apply favorite page cache settings", error);
            } finally {
                if (store != null) store.close();
            }
            MAIN_HANDLER.post(() -> {
                updateFavoritePageCacheUsage();
                updateManagedCacheUsage();
            });
        }));
    }

    private void updateFavoritePageCacheUsage() {
        SettingsActivity activity = act;
        if (!isAdded() || activity == null) return;
        Preference usage = findPreference(getString(R.string.preference_key_online_favorite_page_usage));
        Preference clear = findPreference(getString(R.string.preference_key_online_favorite_pages_clear));
        if (usage == null || clear == null) return;

        String identity = OnlineFavoriteClient.sessionIdentity(activity);
        int generation = favoritePageCacheGeneration.incrementAndGet();
        clear.setEnabled(false);
        if (identity == null) {
            usage.setSummary(R.string.online_favorite_page_no_account);
            return;
        }

        Context application = activity.getApplicationContext();
        FAVORITE_PAGE_CACHE_WORKER.execute(() -> {
            OnlineFavoritePageStore.PageStats stats = null;
            RuntimeException failure = null;
            OnlineFavoritePageStore store = null;
            try {
                store = OnlineFavoritePageStore.open(application);
                stats = store.stats(identity);
            } catch (RuntimeException error) {
                failure = error;
            } finally {
                if (store != null) {
                    try {
                        store.close();
                    } catch (RuntimeException error) {
                        if (failure == null) failure = error;
                    }
                }
            }
            OnlineFavoritePageStore.PageStats result = stats;
            RuntimeException error = failure;
            MAIN_HANDLER.post(() -> {
                if (!isAdded() || getActivity() != activity || activity.isFinishing()
                    || favoritePageCacheGeneration.get() != generation) return;
                if (!identity.equals(OnlineFavoriteClient.sessionIdentity(activity))) {
                    updateFavoritePageCacheUsage();
                    return;
                }
                if (error != null || result == null) {
                    usage.setSummary(R.string.online_favorite_page_usage_unavailable);
                    clear.setEnabled(false);
                    return;
                }
                String lastSynced = result.lastSyncedAt <= 0
                    ? getString(R.string.online_favorite_page_never_synced)
                    : LocalizedDateTime.formatRelative(activity, result.lastSyncedAt, System.currentTimeMillis());
                usage.setSummary(getString(R.string.summary_online_favorite_page_usage,
                    result.pageCount, Formatter.formatFileSize(activity, result.bytes), lastSynced));
                clear.setEnabled(result.pageCount > 0);
            });
        });
    }

    private void updateFavoritePageCacheMetrics() {
        SettingsActivity activity = act;
        if (!isAdded() || activity == null) return;
        Preference metrics = findPreference(getString(R.string.preference_key_online_favorite_page_metrics));
        if (metrics == null) return;

        int generation = favoritePageMetricsGeneration.incrementAndGet();
        metrics.setSummary(R.string.online_favorite_page_metrics_checking);
        Context application = activity.getApplicationContext();
        FAVORITE_PAGE_CACHE_WORKER.execute(() -> {
            OnlineFavoritePageStore.CacheMetrics stats = null;
            RuntimeException failure = null;
            OnlineFavoritePageStore store = null;
            try {
                store = OnlineFavoritePageStore.open(application);
                stats = store.cacheMetrics();
            } catch (RuntimeException error) {
                failure = error;
            } finally {
                if (store != null) {
                    try {
                        store.close();
                    } catch (RuntimeException error) {
                        if (failure == null) failure = error;
                    }
                }
            }
            OnlineFavoritePageStore.CacheMetrics result = stats;
            RuntimeException error = failure;
            MAIN_HANDLER.post(() -> {
                if (!isAdded() || getActivity() != activity || activity.isFinishing()
                    || favoritePageMetricsGeneration.get() != generation) return;
                if (error != null || result == null) {
                    metrics.setSummary(R.string.online_favorite_page_metrics_unavailable);
                    return;
                }
                long lookups = result.cacheHits > Long.MAX_VALUE - result.cacheMisses
                    ? Long.MAX_VALUE : result.cacheHits + result.cacheMisses;
                if (lookups == 0) {
                    metrics.setSummary(withCachedFallbackSummary(getString(R.string.summary_online_favorite_page_metrics_empty,
                        result.refreshSuccesses, result.refreshFailures, result.pageEvictions), result.cachedFallbacks));
                    return;
                }
                String hitRate = NumberFormat.getPercentInstance(
                    activity.getResources().getConfiguration().getLocales().get(0))
                    .format((double) result.cacheHits / lookups);
                metrics.setSummary(withCachedFallbackSummary(getString(R.string.summary_online_favorite_page_metrics,
                    result.cacheHits, result.cacheMisses, hitRate, result.refreshSuccesses,
                    result.refreshFailures, result.pageEvictions), result.cachedFallbacks));
            });
        });
    }

    private void clearFavoritePages(String identity, Preference clearPreference) {
        SettingsActivity activity = act;
        if (activity == null) return;
        clearPreference.setEnabled(false);
        int generation = favoritePageCacheGeneration.incrementAndGet();
        Context application = activity.getApplicationContext();
        FAVORITE_PAGE_CACHE_WORKER.execute(() -> {
            RuntimeException failure = null;
            OnlineFavoritePageStore store = null;
            try {
                store = OnlineFavoritePageStore.open(application);
                store.clearAccount(identity);
                store.compactAfterMaintenance();
            } catch (RuntimeException error) {
                failure = error;
            } finally {
                if (store != null) {
                    try {
                        store.close();
                    } catch (RuntimeException error) {
                        if (failure == null) failure = error;
                    }
                }
            }
            RuntimeException error = failure;
            if (error == null) CacheClearHistory.record(application, CacheClearHistory.Category.FAVORITE_PAGES);
            MAIN_HANDLER.post(() -> {
                if (!isAdded() || getActivity() != activity || activity.isFinishing()
                    || favoritePageCacheGeneration.get() != generation) return;
                updateCacheClearSummaries();
                if (!identity.equals(OnlineFavoriteClient.sessionIdentity(activity))) {
                    updateFavoritePageCacheUsage();
                    return;
                }
                showCacheFeedback(activity, error == null
                    ? R.string.online_favorite_pages_cleared
                    : R.string.online_favorite_pages_clear_failed,
                    error == null ? FeedbackMessage.Category.SUCCESS : FeedbackMessage.Category.ERROR,
                    "cache-online-favorite-pages", error == null ? 2800 : 4500);
                updateFavoritePageCacheUsage();
                updateManagedCacheUsage();
            });
        });
    }

    private void updateAccountTagAvailability(Preference preference) {
        boolean loggedIn = Login.isLogged();
        preference.setEnabled(loggedIn);
        SwitchPreferenceCompat accountTags = (SwitchPreferenceCompat) preference;
        if (loggedIn) {
            accountTags.setSummaryOn(R.string.setting_on_use_account_tag);
            accountTags.setSummaryOff(R.string.setting_off_use_account_tag);
        } else {
            accountTags.setSummaryOn(R.string.settings_account_tags_unavailable);
            accountTags.setSummaryOff(R.string.settings_account_tags_unavailable);
        }
    }

    @Override
    public void onDestroy() {
        snapshotCheckGeneration.incrementAndGet();
        if (proxyDialog != null) {
            if (requireActivity().isChangingConfigurations() && retainProxyDraft != null) retainProxyDraft.run();
            proxyDialog.dismiss();
        }
        super.onDestroy();
    }

    private void updateSnapshotAvailability(@NonNull Preference restore) {
        SettingsActivity activity = act;
        if (activity == null) return;
        int generation = snapshotCheckGeneration.incrementAndGet();
        restore.setEnabled(false);
        restore.setSummary(R.string.restore_snapshot_checking);
        new Thread(() -> {
            boolean usable = Importer.hasUsableSnapshot(activity.getApplicationContext());
            long age = usable ? Importer.snapshotAgeDays(activity.getApplicationContext()) : -1;
            activity.runOnUiThread(() -> {
                if (!isAdded() || getActivity() != activity || snapshotCheckGeneration.get() != generation) return;
                restore.setEnabled(age >= 0);
                if (age == 0) restore.setSummary(R.string.restore_snapshot_less_than_day);
                else if (age > 0) restore.setSummary(getResources().getQuantityString(
                    R.plurals.restore_snapshot_summary, (int) age, age));
                else restore.setSummary(R.string.restore_snapshot_unavailable);
            });
        }).start();
    }

    public void manageCustomPath() {
        if (!Global.isExternalStorageManager()) {
            act.requestStorageManager();
            return;
        }
        final String key = getString(R.string.preference_key_save_path);
        Preference savePathPreference = Objects.requireNonNull(findPreference(key));
        MaterialAlertDialogBuilder builder = new MaterialAlertDialogBuilder(act);
        View content = View.inflate(act, R.layout.autocomplete_entry, null);
        AppCompatAutoCompleteTextView edit = content.findViewById(R.id.edit);
        TextInputLayout input = content.findViewById(R.id.autocomplete_input);
        input.setHint(R.string.insert_path);
        builder.setView(content);
        builder.setTitle(R.string.insert_path);
        builder.setPositiveButton(R.string.ok, (dialog, which) -> {
            act.getSharedPreferences("Settings", Context.MODE_PRIVATE).edit().putString(key, edit.getText().toString()).apply();
            savePathPreference.setSummary(edit.getText().toString());
        }).setNegativeButton(R.string.cancel, null).show();
    }

    private void changeLauncher(PackageManager pm, ComponentName name, boolean enabled) {
        int enableState = enabled ? PackageManager.COMPONENT_ENABLED_STATE_ENABLED : PackageManager.COMPONENT_ENABLED_STATE_DISABLED;
        pm.setComponentEnabledSetting(name, enableState, PackageManager.DONT_KILL_APP);
    }


    private void initStoragePaths(ListPreference storagePreference) {
        if (!Global.hasStoragePermission(act)) {
            storagePreference.setVisible(false);
            return;
        }
        List<File> files = Global.getUsableFolders(act);
        List<CharSequence> strings = new ArrayList<>(files.size() + 1);
        for (File f : files) {
            if (f != null)
                strings.add(f.getAbsolutePath());
        }
        strings.add(getString(R.string.custom_path));
        storagePreference.setEntries(strings.toArray(new CharSequence[0]));
        storagePreference.setEntryValues(strings.toArray(new CharSequence[0]));
        storagePreference.setSummary(
            act.getSharedPreferences("Settings", Context.MODE_PRIVATE)
                .getString(getString(R.string.preference_key_save_path), Global.MAINFOLDER.getParent())
        );
        storagePreference.setOnPreferenceChangeListener((preference, newValue) -> {
            preference.setSummary(newValue.toString());
            return true;
        });
    }

    private String getDataSettings(Context context) throws IOException {
        String[] names = new String[]{"Settings", "ScrapedTags"};
        try (StringWriter sw = new StringWriter();
             JsonWriter writer = new JsonWriter(sw)) {
            writer.setIndent("\t");

            writer.beginObject();
            for (String name : names)
                processSharedFromName(writer, context, name);
            writer.endObject();

            writer.flush();
            String settings = sw.toString();
            LogUtility.d(settings);
            return settings;
        }
    }

    private void processSharedFromName(JsonWriter writer, Context context, String name) throws IOException {
        writer.name(name);
        writer.beginObject();
        SharedPreferences preferences = context.getSharedPreferences(name, 0);
        for (Map.Entry<String, ?> entry : preferences.getAll().entrySet()) {
            writeEntry(writer, entry);
        }
        writer.endObject();
    }

    private void writeEntry(JsonWriter writer, Map.Entry<String, ?> entry) throws IOException {
        writer.name(entry.getKey());
        if (entry.getValue() instanceof Integer) writer.value((Integer) entry.getValue());
        else if (entry.getValue() instanceof Boolean) writer.value((Boolean) entry.getValue());
        else if (entry.getValue() instanceof String) writer.value((String) entry.getValue());
        else if (entry.getValue() instanceof Long) writer.value((Long) entry.getValue());
    }

    @Override
    public void onCreatePreferences(Bundle savedInstanceState, String rootKey) {
        getPreferenceManager().setSharedPreferencesName("Settings");
    }

    private void columnMenu() {
        new MainGridSettings(requireContext());
        MainGridSettings.forDownloads(requireContext());
        MainGridSettings.forHistory(requireContext());
        MainGridSettings.forLocalFavorites(requireContext());
        MainGridSettings.forStatuses(requireContext());
        addPreferencesFromResource(R.xml.settings_column);
    }

}
