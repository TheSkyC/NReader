package com.theskyc.nreader;

import android.Manifest;
import android.app.Dialog;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.database.sqlite.SQLiteDatabase;
import android.graphics.Rect;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.provider.Settings;
import android.view.Menu;
import android.view.MenuItem;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewStub;

import androidx.activity.OnBackPressedCallback;
import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContract;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.annotation.RequiresApi;
import androidx.appcompat.app.ActionBar;
import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.widget.Toolbar;
import androidx.core.content.ContextCompat;
import androidx.core.view.OneShotPreDrawListener;
import androidx.fragment.app.Fragment;
import androidx.fragment.app.FragmentManager;
import androidx.lifecycle.ViewModelProvider;
import androidx.preference.ListPreference;
import androidx.preference.Preference;
import androidx.preference.PreferenceDialogFragmentCompat;
import androidx.preference.PreferenceFragmentCompat;
import androidx.preference.PreferenceScreen;
import androidx.preference.SwitchPreferenceCompat;

import com.google.android.material.dialog.InsetDialogOnTouchListener;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.theskyc.nreader.async.database.TagTranslationCatalog;
import com.theskyc.nreader.async.database.TagRuleTransfer;
import com.theskyc.nreader.async.database.export.BackupPreview;
import com.theskyc.nreader.async.database.export.Exporter;
import com.theskyc.nreader.async.database.export.Importer;
import com.theskyc.nreader.async.database.export.Manager;
import com.theskyc.nreader.components.activities.GeneralActivity;
import com.theskyc.nreader.components.feedback.FeedbackCenter;
import com.theskyc.nreader.components.feedback.FeedbackMessage;
import com.theskyc.nreader.components.views.GeneralPreferenceFragment;
import com.theskyc.nreader.components.views.SettingsSearchView;
import com.theskyc.nreader.settings.Database;
import com.theskyc.nreader.settings.Global;
import com.theskyc.nreader.settings.ApiVersionViewModel;
import com.theskyc.nreader.settings.TagLanguage;
import com.theskyc.nreader.settings.search.SettingsSearchCatalog;
import com.theskyc.nreader.settings.search.SettingsSearchHistory.ClearedHistory;
import com.theskyc.nreader.settings.search.SettingsSearchLoader;
import com.theskyc.nreader.utility.LogUtility;

import java.io.BufferedReader;
import java.io.BufferedWriter;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.io.OutputStreamWriter;
import java.io.Writer;
import java.text.NumberFormat;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.stream.Collectors;

public class SettingsActivity extends GeneralActivity implements PreferenceFragmentCompat.OnPreferenceStartScreenCallback,
        SettingsSearchView.Host {
    @Override protected int getBlackThemeStyle() {
        return R.style.AppTheme_Material3_Settings_Black;
    }

    private static final String SETTINGS_SCREEN = "settings_screen";
    private static final String SETTINGS_TARGET = "settings_target";
    private static final String SEARCH_DESTINATION = "settings_search_destination";
    private static final String OPEN_SEARCH = "open_settings_search";
    private static final String SEARCH_STATE = "settings_search_state";
    private static final String SEARCH_HISTORY_UNDO = "settings-search-history-undo";
    private static final long HISTORY_UNDO_DURATION_MS = 6000;
    static final String EXTRA_CHECK_TAG_CATALOG = "check_tag_catalog";
    private static final String CATALOG_CHECK_ID = "catalog_check_id";
    private static final String EXPORT_LOCALE = "translation_export_locale";
    private static final String EXPORT_REVISION = "translation_export_revision";
    private static final String EXPORT_GENERATION = "translation_export_generation";
    private static final String[] TRANSLATION_PACK_MIME_TYPES = {
        "application/json", "application/octet-stream", "text/*"
    };
    GeneralPreferenceFragment fragment;
    private Type settingsType;
    @Nullable private PreferenceScreen mainSettingsRoot;
    @Nullable private SettingsSearchView settingsSearch;
    private final OnBackPressedCallback searchBack = new OnBackPressedCallback(false) {
        @Override public void handleOnBackPressed() {
            if (settingsSearch != null && settingsSearch.dismissClearHistory()) return;
            closeSettingsSearch();
        }
    };
    private ActivityResultLauncher<String> IMPORT_ZIP;
    private ActivityResultLauncher<String> SAVE_SETTINGS;
    private ActivityResultLauncher<Object> REQUEST_STORAGE_MANAGER;
    private ActivityResultLauncher<String> COPY_LOGS;
    private ActivityResultLauncher<String> notificationPermission;
    private ActivityResultLauncher<String[]> IMPORT_TRANSLATION_PACK;
    private ActivityResultLauncher<String> EXPORT_TRANSLATION_PACK;
    private ActivityResultLauncher<String[]> IMPORT_TAG_RULES;
    private ActivityResultLauncher<String> EXPORT_TAG_RULES;
    private ActivityResultLauncher<Intent> settingsScreenLauncher;
    private final TagTranslationFeedDialog translationFeedDialog = new TagTranslationFeedDialog(this,
        error -> showTranslationFailure(error, R.string.tag_translation_install_failed));
    private AlertDialog catalogCheckDialog;
    private AlertDialog translationImportErrorDialog;
    private AlertDialog translationExportProgress;
    private AlertDialog translationExportResultDialog;
    private CatalogRefreshViewModel catalogRefresh;
    private TranslationImportViewModel translationImport;
    private TranslationExportViewModel translationExport;
    private TranslationExportViewModel.Selection pendingTranslationExport;
    private int selectedItem;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        getSupportFragmentManager().registerFragmentLifecycleCallbacks(new FragmentManager.FragmentLifecycleCallbacks() {
            @Override
            public void onFragmentStarted(@NonNull FragmentManager manager, @NonNull Fragment fragment) {
                if (!(fragment instanceof PreferenceDialogFragmentCompat)) return;
                Dialog dialog = ((PreferenceDialogFragmentCompat) fragment).getDialog();
                if (dialog == null || dialog.getWindow() == null) return;
                int inset = getResources().getDimensionPixelSize(R.dimen.settings_dialog_inset);
                dialog.getWindow().getDecorView().setOnTouchListener(
                    new InsetDialogOnTouchListener(dialog, new Rect(inset, inset, inset, inset)));
            }
        }, false);
        registerActivities();
        //Global.initActivity(this);
        setContentView(R.layout.activity_settings);

        Toolbar toolbar = findViewById(R.id.toolbar);
        setSupportActionBar(toolbar);
        ActionBar actionBar = Objects.requireNonNull(getSupportActionBar());
        actionBar.setTitle(R.string.settings);
        actionBar.setDisplayHomeAsUpEnabled(true);
        actionBar.setDisplayShowTitleEnabled(true);
        fragment = Objects.requireNonNull((GeneralPreferenceFragment) getSupportFragmentManager().findFragmentById(R.id.fragment));
        fragment.setAct(this);
        int typeIndex = getIntent().getIntExtra(getPackageName() + ".TYPE", Type.MAIN.ordinal());
        settingsType = typeIndex >= 0 && typeIndex < Type.values().length ? Type.values()[typeIndex] : Type.MAIN;
        fragment.setType(settingsType);
        boolean unavailableDestination = false;
        if (settingsType == Type.MAIN) {
            mainSettingsRoot = fragment.getPreferenceScreen();
            String screenKey = getIntent().getStringExtra(SETTINGS_SCREEN);
            if (screenKey != null) {
                PreferenceScreen screen = fragment.findPreference(screenKey);
                if (screen == null && fragment.getPreferenceScreen() != null
                    && screenKey.equals(fragment.getPreferenceScreen().getKey())) {
                    screen = fragment.getPreferenceScreen();
                }
                if (getIntent().getBooleanExtra(SEARCH_DESTINATION, false) && !isVisiblePreference(screen)) {
                    unavailableDestination = true;
                    for (Preference parent = screen; parent != null; parent = parent.getParent()) {
                        if (parent instanceof PreferenceScreen && isVisiblePreference(parent)) {
                            screen = (PreferenceScreen) parent;
                            break;
                        }
                    }
                    if (!isVisiblePreference(screen)) screen = null;
                }
                if (screen != null) {
                    fragment.setPreferenceScreen(screen);
                    actionBar.setTitle(screen.getTitle());
                }
            }
            if ("settings_screen_api".equals(screenKey)
                || "settings_screen_api".equals(fragment.getPreferenceScreen().getKey())) {
                fragment.configureApiManagement(new ViewModelProvider(this).get(ApiVersionViewModel.class));
            }
        } else {
            actionBar.setTitle(settingsType == Type.COLUMN ? R.string.settings_list_layout : R.string.settings_network_images);
        }
        getOnBackPressedDispatcher().addCallback(this, searchBack);
        Bundle searchState = savedInstanceState == null ? null : savedInstanceState.getBundle(SEARCH_STATE);
        if (searchState != null || (savedInstanceState == null && getIntent().getBooleanExtra(OPEN_SEARCH, false))) {
            showSettingsSearch(searchState, searchState == null);
        } else if (settingsType == Type.MAIN && !getIntent().hasExtra(SETTINGS_SCREEN)) {
            OneShotPreDrawListener.add(toolbar, () -> toolbar.post(() -> {
                if (!isFinishing() && !isDestroyed() && settingsSearch == null) {
                    SettingsSearchLoader.prepare(this);
                }
            }));
        }
        if (savedInstanceState == null) {
            String target = getIntent().getStringExtra(SETTINGS_TARGET);
            if (unavailableDestination) {
                showUnavailableSearchTarget();
            } else if (target != null) {
                Preference preference = fragment.findPreference(target);
                if (isVisiblePreference(preference)) {
                    fragment.revealSearchPreference(Objects.requireNonNull(preference));
                } else {
                    showUnavailableSearchTarget();
                }
            }
        }
        catalogRefresh = new ViewModelProvider(this).get(CatalogRefreshViewModel.class);
        catalogRefresh.status().observe(this, this::updateCatalogCheckDialog);
        translationImport = new ViewModelProvider(this).get(TranslationImportViewModel.class);
        translationImport.result().observe(this, this::showTranslationImportResult);
        translationExport = new ViewModelProvider(this).get(TranslationExportViewModel.class);
        translationExport.running().observe(this, this::showTranslationExportProgress);
        translationExport.result().observe(this, this::showTranslationExportResult);
        if (savedInstanceState != null) {
            String locale = savedInstanceState.getString(EXPORT_LOCALE);
            int revision = savedInstanceState.getInt(EXPORT_REVISION);
            long generation = savedInstanceState.getLong(EXPORT_GENERATION, -1);
            if (locale != null && revision > 0 && generation >= 0) {
                pendingTranslationExport = new TranslationExportViewModel.Selection(locale, revision, generation);
            }
            String id = savedInstanceState.getString(CATALOG_CHECK_ID);
            if (id != null) {
                showCatalogCheckDialog();
                catalogRefresh.restore(getApplicationContext(), UUID.fromString(id));
                updateCatalogCheckDialog(catalogRefresh.status().getValue());
            }
        }
        if (savedInstanceState == null) {
            if (getIntent().getBooleanExtra(OnboardingActivity.EXTRA_IMPORT_BACKUP, false)) {
                getWindow().getDecorView().post(this::importSettings);
            } else if (getIntent().getBooleanExtra(EXTRA_CHECK_TAG_CATALOG, false)) {
                getWindow().getDecorView().post(this::checkTagCatalogUpdates);
            }
        }
    }

    @Override
    protected void onSaveInstanceState(@NonNull Bundle outState) {
        if (searchBack.isEnabled() && settingsSearch != null) {
            outState.putBundle(SEARCH_STATE, settingsSearch.saveState());
        }
        if (catalogCheckDialog != null && catalogRefresh.requestId() != null) {
            outState.putString(CATALOG_CHECK_ID, catalogRefresh.requestId().toString());
        }
        if (pendingTranslationExport != null) {
            outState.putString(EXPORT_LOCALE, pendingTranslationExport.locale);
            outState.putInt(EXPORT_REVISION, pendingTranslationExport.revision);
            outState.putLong(EXPORT_GENERATION, pendingTranslationExport.generation);
        }
        super.onSaveInstanceState(outState);
    }

    @Override
    protected void onDestroy() {
        if (settingsSearch != null) settingsSearch.destroy();
        translationFeedDialog.close();
        if (translationExportProgress != null) {
            translationExportProgress.dismiss();
            translationExportProgress = null;
        }
        if (translationExportResultDialog != null) {
            translationExportResultDialog.setOnDismissListener(null);
            translationExportResultDialog.dismiss();
            translationExportResultDialog = null;
        }
        if (translationImportErrorDialog != null) {
            translationImportErrorDialog.setOnCancelListener(null);
            translationImportErrorDialog.setOnDismissListener(null);
            translationImportErrorDialog.dismiss();
            translationImportErrorDialog = null;
        }
        if (catalogCheckDialog != null) {
            catalogCheckDialog.setOnDismissListener(null);
            catalogCheckDialog.dismiss();
            catalogCheckDialog = null;
        }
        super.onDestroy();
    }

    private void registerActivities() {
        notificationPermission = registerForActivityResult(new ActivityResultContracts.RequestPermission(), granted -> {
            if (!granted && !isFinishing()) {
                new MaterialAlertDialogBuilder(this)
                    .setMessage(R.string.notification_permission_denied)
                    .setNegativeButton(R.string.cancel, null)
                    .setPositiveButton(R.string.notification_open_settings, (dialog, which) -> openNotificationSettings())
                    .show();
            }
        });
        IMPORT_TRANSLATION_PACK = registerForActivityResult(new ActivityResultContracts.OpenDocument(), selectedFile -> {
            if (selectedFile != null) importTranslationPack(selectedFile);
        });
        EXPORT_TRANSLATION_PACK = registerForActivityResult(new ActivityResultContracts.CreateDocument("application/json"),
            this::handleTranslationExportResult);
        IMPORT_TAG_RULES = registerForActivityResult(new ActivityResultContracts.OpenDocument(), selectedFile -> {
            if (selectedFile != null) importTagRules(selectedFile);
        });
        EXPORT_TAG_RULES = registerForActivityResult(new ActivityResultContracts.CreateDocument("application/json"),
            this::exportTagRules);
        IMPORT_ZIP = registerForActivityResult(new ActivityResultContracts.GetContent(), selectedFile -> {
            if (selectedFile == null) {
                finishCancelledOnboardingImport();
                return;
            }
            importSettings(selectedFile);
        });
        SAVE_SETTINGS = registerForActivityResult(new ActivityResultContracts.CreateDocument("application/zip") {
            @NonNull
            @Override
            public Intent createIntent(@NonNull Context context, @NonNull String input) {
                Intent i = super.createIntent(context, input);
                i.setType("application/zip");
                return i;
            }
        }, selectedFile -> {
            if (selectedFile == null) return;

            exportSettings(selectedFile);

        });
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            REQUEST_STORAGE_MANAGER = registerForActivityResult(new ActivityResultContract<>() {

                @RequiresApi(api = Build.VERSION_CODES.R)
                @NonNull
                @Override
                public Intent createIntent(@NonNull Context context, Object input) {
                    Intent i = new Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION);
                    i.setData(Uri.parse("package:" + getPackageName()));
                    return i;
                }

                @Override
                public Object parseResult(int resultCode, @Nullable Intent intent) {
                    return null;
                }
            }, result -> {
                if (Global.isExternalStorageManager()) {
                    fragment.manageCustomPath();
                }
            });
        }
        COPY_LOGS = registerForActivityResult(new ActivityResultContracts.CreateDocument("text/log") {
            @NonNull
            @Override
            public Intent createIntent(@NonNull Context context, @NonNull String input) {
                Intent i = super.createIntent(context, input);
                i.setType("text/log");
                return i;
            }
        }, selectedFile -> {
            if (selectedFile == null) return;
            try {
                Process process = Runtime.getRuntime().exec(new String[]{"logcat", "-d"});
                try (OutputStream outputStream = getContentResolver().openOutputStream(selectedFile);
                     Writer writer = new BufferedWriter(new OutputStreamWriter(outputStream));
                     BufferedReader in = new BufferedReader(new InputStreamReader(process.getInputStream()))) {
                    String output = in.lines().collect(Collectors.joining("\n"));
                    writer.write(output);
                }
                int exitCode = process.exitValue();
                showSettingsFeedback(exitCode != 0 ? R.string.copy_logs_fail : R.string.export_finished,
                    exitCode != 0 ? FeedbackMessage.Category.ERROR : FeedbackMessage.Category.SUCCESS,
                    "settings-copy-logs", 3500, false);
            } catch (IOException e) {
                LogUtility.e("Error getting logcat", e);
                showSettingsFeedback(R.string.copy_logs_fail, FeedbackMessage.Category.ERROR,
                    "settings-copy-logs", 4500, false);
            }
        });
        settingsScreenLauncher = registerForActivityResult(new ActivityResultContracts.StartActivityForResult(), result -> {
            if (result.getResultCode() == RESULT_OK) finishAfterDataRestore();
        });
    }

    public void chooseTagLanguage(Runnable onSelected) {
        new Thread(() -> {
            try {
                List<String> locales = new ArrayList<>(TagTranslationCatalog.installedPacks(Database.getDatabase()).keySet());
                locales.sort(String::compareTo);
                runOnUiThread(() -> {
                    if (isFinishing() || isDestroyed()) return;
                    String selected = TagLanguage.selected(this);
                    boolean missingSelection = !selected.isEmpty() && !locales.contains(selected);
                    if (missingSelection) locales.add(selected);
                    locales.add(0, "");
                    String[] labels = locales.stream().map(locale -> {
                        if (locale.isEmpty()) return getString(R.string.tag_display_language_follow_app);
                        String name = TagLanguage.displayName(this, locale);
                        return missingSelection && locale.equals(selected)
                            ? getString(R.string.tag_display_language_uninstalled, name) : name;
                    }).toArray(String[]::new);
                    new MaterialAlertDialogBuilder(this)
                        .setTitle(R.string.tag_display_language_title)
                        .setSingleChoiceItems(labels, locales.indexOf(selected), (dialog, which) -> {
                            TagLanguage.select(this, locales.get(which));
                            onSelected.run();
                            dialog.dismiss();
                        })
                        .setNegativeButton(R.string.cancel, null)
                        .show();
                });
            } catch (RuntimeException error) {
                LogUtility.e("Unable to list tag display languages", error);
                runOnUiThread(() -> showSettingsFeedback(R.string.failed, FeedbackMessage.Category.ERROR,
                    "tag-display-language", 4500, false));
            }
        }).start();
    }

    public void manageTagRules() {
        new MaterialAlertDialogBuilder(this)
            .setTitle(R.string.tag_rule_transfer_title)
            .setItems(new CharSequence[]{getText(R.string.tag_rule_export), getText(R.string.tag_rule_import)},
                (dialog, which) -> {
                    if (which == 0) {
                        try {
                            EXPORT_TAG_RULES.launch("nreader-tag-rules.json");
                        } catch (RuntimeException error) {
                            LogUtility.e("Unable to open tag rule export picker", error);
                            showSettingsFeedback(R.string.tag_rule_transfer_failed, FeedbackMessage.Category.ERROR,
                                "tag-rule-transfer", 4500, false);
                        }
                    } else {
                        try {
                            IMPORT_TAG_RULES.launch(new String[]{"application/json", "application/octet-stream", "text/*"});
                        } catch (RuntimeException error) {
                            LogUtility.e("Unable to open tag rule import picker", error);
                            showSettingsFeedback(R.string.tag_rule_transfer_failed, FeedbackMessage.Category.ERROR,
                                "tag-rule-transfer", 4500, false);
                        }
                    }
                })
            .setNegativeButton(R.string.cancel, null)
            .show();
    }

    private void exportTagRules(Uri destination) {
        if (destination == null) return;
        new Thread(() -> {
            try {
                String json = TagRuleTransfer.exportJson(Database.getDatabase());
                try (OutputStream output = getContentResolver().openOutputStream(destination)) {
                    if (output == null) throw new IOException("Unable to open tag rule destination");
                    output.write(json.getBytes(java.nio.charset.StandardCharsets.UTF_8));
                }
                runOnUiThread(() -> showSettingsFeedback(R.string.tag_rule_export_done,
                    FeedbackMessage.Category.SUCCESS, "tag-rule-export", 3500, false));
            } catch (Exception error) {
                LogUtility.e("Unable to export tag rules", error);
                runOnUiThread(() -> showSettingsFeedback(R.string.tag_rule_transfer_failed,
                    FeedbackMessage.Category.ERROR, "tag-rule-export", 4500, false));
            }
        }).start();
    }

    private void importTagRules(Uri source) {
        new Thread(() -> {
            try {
                byte[] bytes = readTagRuleBytes(source);
                TagRuleTransfer.Preview preview = TagRuleTransfer.preview(Database.getDatabase(),
                    new ByteArrayInputStream(bytes));
                runOnUiThread(() -> showTagRulePreview(bytes, preview));
            } catch (Exception error) {
                LogUtility.e("Unable to preview tag rules", error);
                runOnUiThread(() -> showSettingsFeedback(R.string.tag_rule_transfer_failed,
                    FeedbackMessage.Category.ERROR, "tag-rule-import", 4500, false));
            }
        }).start();
    }

    private void showTagRulePreview(byte[] bytes, TagRuleTransfer.Preview preview) {
        if (isFinishing() || isDestroyed()) return;
        MaterialAlertDialogBuilder builder = new MaterialAlertDialogBuilder(this)
            .setTitle(R.string.tag_rule_import)
            .setMessage(getString(R.string.tag_rule_import_preview, preview.total, preview.additions,
                preview.updates, preview.unchanged, preview.conflicts))
            .setNegativeButton(R.string.cancel, null);
        if (preview.conflicts == 0) {
            builder.setPositiveButton(R.string.tag_rule_import_merge,
                (dialog, which) -> applyTagRules(bytes, TagRuleTransfer.Mode.MERGE));
            builder.setNeutralButton(R.string.tag_rule_import_replace,
                (dialog, which) -> applyTagRules(bytes, TagRuleTransfer.Mode.REPLACE));
        } else {
            builder.setPositiveButton(R.string.tag_rule_import_conflict, null);
        }
        builder.show();
    }

    private void applyTagRules(byte[] bytes, TagRuleTransfer.Mode mode) {
        new Thread(() -> {
            try {
                TagRuleTransfer.Result result = TagRuleTransfer.apply(Database.getDatabase(),
                    new ByteArrayInputStream(bytes), mode);
                runOnUiThread(() -> showSettingsFeedback(
                    getString(R.string.tag_rule_import_done, result.affected),
                    FeedbackMessage.Category.SUCCESS, "tag-rule-import", 3500, false));
            } catch (Exception error) {
                LogUtility.e("Unable to import tag rules", error);
                runOnUiThread(() -> showSettingsFeedback(R.string.tag_rule_transfer_failed,
                    FeedbackMessage.Category.ERROR, "tag-rule-import", 4500, false));
            }
        }).start();
    }

    private byte[] readTagRuleBytes(Uri source) throws IOException {
        try (InputStream input = getContentResolver().openInputStream(source);
             ByteArrayOutputStream output = new ByteArrayOutputStream()) {
            if (input == null) throw new IOException("Unable to open tag rule source");
            byte[] buffer = new byte[8192];
            int total = 0;
            int read;
            while ((read = input.read(buffer)) != -1) {
                total += read;
                if (total > TagRuleTransfer.MAX_BYTES) throw new IOException("Tag rule document is too large");
                output.write(buffer, 0, read);
            }
            return output.toByteArray();
        }
    }

    public void manageTranslationPacks() {
        new Thread(() -> {
            try {
                SQLiteDatabase database = Database.getDatabase();
                Map<String, TagTranslationCatalog.PackState> packs = TagTranslationCatalog.installedPackStates(database);
                boolean rebuilding = TagTranslationCatalog.isKeyRebuildPending(database);
                runOnUiThread(() -> {
                    if (isFinishing() || isDestroyed()) return;
                    if (rebuilding) showTranslationRebuildNotice(packs);
                    else showTranslationPacks(packs);
                });
            } catch (RuntimeException error) {
                LogUtility.e("Unable to list tag translation packs", error);
                runOnUiThread(() -> showSettingsFeedback(R.string.failed, FeedbackMessage.Category.ERROR,
                    "translation-packs", 4500, false));
            }
        }).start();
    }

    private void showTranslationRebuildNotice(Map<String, TagTranslationCatalog.PackState> packs) {
        new MaterialAlertDialogBuilder(this)
            .setTitle(R.string.tag_translation_rebuild_title)
            .setMessage(R.string.tag_translation_rebuild_message)
            .setNegativeButton(R.string.cancel, null)
            .setPositiveButton(R.string.tag_translation_rebuild_manage, (dialog, which) -> showTranslationPacks(packs))
            .show();
    }

    private void showTranslationPacks(Map<String, TagTranslationCatalog.PackState> packs) {
        MaterialAlertDialogBuilder builder = new MaterialAlertDialogBuilder(this)
            .setTitle(R.string.tag_translation_packs_title)
            .setNegativeButton(R.string.cancel, null)
            .setPositiveButton(R.string.tag_translation_install, (dialog, which) ->
                IMPORT_TRANSLATION_PACK.launch(TRANSLATION_PACK_MIME_TYPES));
        if (TagTranslationFeedDialog.isAvailable()) {
            builder.setNeutralButton(R.string.tag_translation_browse_online, (dialog, which) -> translationFeedDialog.browse());
        }
        if (packs.isEmpty()) {
            builder.setMessage(R.string.tag_translation_packs_empty);
        } else {
            List<String> locales = new ArrayList<>(packs.keySet());
            String[] labels = locales.stream()
                .map(locale -> getString(R.string.tag_translation_pack_item,
                    TagLanguage.displayName(this, locale), packs.get(locale).revision))
                .toArray(String[]::new);
            builder.setItems(labels, (dialog, which) -> {
                String locale = locales.get(which);
                showTranslationPackActions(locale, packs.get(locale));
            });
        }
        builder.show();
    }

    private void showTranslationPackActions(String locale, TagTranslationCatalog.PackState state) {
        new MaterialAlertDialogBuilder(this)
            .setTitle(getString(R.string.tag_translation_pack_item,
                TagLanguage.displayName(this, locale), state.revision))
            .setItems(new CharSequence[]{getText(R.string.tag_translation_export), getText(R.string.tag_translation_remove)},
                (dialog, which) -> {
                    if (which == 0) beginTranslationExport(locale, state);
                    else confirmRemoveTranslationPack(locale, state);
                })
            .setNegativeButton(R.string.cancel, null)
            .show();
    }

    private void beginTranslationExport(String locale, TagTranslationCatalog.PackState state) {
        if (translationExport.isRunning()) {
            showTranslationExportProgress(true);
            return;
        }
        pendingTranslationExport = new TranslationExportViewModel.Selection(locale, state.revision, state.generation);
        try {
            EXPORT_TRANSLATION_PACK.launch("tag-translations-" + locale + "-" + state.revision + ".json");
        } catch (RuntimeException error) {
            pendingTranslationExport = null;
            LogUtility.e("Unable to open translation export picker", error);
            showSettingsFeedback(R.string.tag_translation_export_picker_failed, FeedbackMessage.Category.ERROR,
                "translation-export", 4500, false);
        }
    }

    private void handleTranslationExportResult(Uri destination) {
        TranslationExportViewModel.Selection selection = pendingTranslationExport;
        pendingTranslationExport = null;
        if (destination == null) return;
        if (selection == null || !translationExport.start(getApplicationContext(), destination, selection)) {
            showSettingsFeedback(R.string.tag_translation_export_picker_failed, FeedbackMessage.Category.ERROR,
                "translation-export", 4500, false);
        }
    }

    private void showTranslationExportProgress(Boolean running) {
        if (!Boolean.TRUE.equals(running)) {
            if (translationExportProgress != null) translationExportProgress.dismiss();
            translationExportProgress = null;
            return;
        }
        if (translationExportProgress != null || isFinishing() || isDestroyed()) return;
        translationExportProgress = new MaterialAlertDialogBuilder(this)
            .setMessage(translationExport.isCancelled() ? R.string.tag_translation_export_cancelling : R.string.tag_translation_exporting)
            .setView(R.layout.dialog_tag_translation_progress)
            .setCancelable(false)
            .setNegativeButton(R.string.cancel, null)
            .setPositiveButton(R.string.tag_catalog_check_close, null)
            .setOnDismissListener(dialog -> {
                if (translationExportProgress == dialog) translationExportProgress = null;
            })
            .show();
        translationExportProgress.getButton(AlertDialog.BUTTON_NEGATIVE).setEnabled(!translationExport.isCancelled());
        translationExportProgress.getButton(AlertDialog.BUTTON_NEGATIVE).setOnClickListener(view -> {
            translationExport.cancel();
            translationExportProgress.setMessage(getString(R.string.tag_translation_export_cancelling));
            translationExportProgress.getButton(AlertDialog.BUTTON_NEGATIVE).setEnabled(false);
        });
    }

    private void showTranslationExportResult(TranslationExportViewModel.Result result) {
        if (result == null || result.isConsumed() || isFinishing() || isDestroyed()) return;
        if (translationExportResultDialog != null && translationExportResultDialog.isShowing()) return;
        int message;
        if (result.error == null) {
            message = R.string.tag_translation_export_done_without_attribution;
        } else if (result.error instanceof TagTranslationCatalog.UnknownAliasOrderException) {
            message = R.string.tag_translation_export_unknown_order;
        } else if (result.error instanceof TagTranslationCatalog.DuplicateExportAliasException) {
            message = R.string.tag_translation_export_duplicate_alias;
        } else if (result.error instanceof TranslationExportViewModel.ChangedSelectionException
            || result.error instanceof TagTranslationCatalog.ChangedDuringExportException) {
            message = R.string.tag_translation_export_changed;
        } else {
            message = R.string.tag_translation_export_failed;
        }
        translationExportResultDialog = new MaterialAlertDialogBuilder(this)
            .setTitle(R.string.tag_translation_export)
            .setMessage(message)
            .setPositiveButton(android.R.string.ok, null)
            .setOnDismissListener(dialog -> {
                if (translationExportResultDialog != dialog) return;
                translationExportResultDialog = null;
                result.consume();
            })
            .show();
    }

    @Override
    protected void onStop() {
        translationFeedDialog.cancelTask();
        super.onStop();
    }

    @Override
    protected void onResume() {
        super.onResume();
        fragment.updateStoragePreferenceVisibility(mainSettingsRoot);
        if (settingsSearch != null) settingsSearch.refresh();
    }

    private void confirmRemoveTranslationPack(String locale, TagTranslationCatalog.PackState state) {
        new MaterialAlertDialogBuilder(this)
            .setTitle(R.string.tag_translation_remove_title)
            .setMessage(getString(R.string.tag_translation_remove_message, TagLanguage.displayName(this, locale)))
            .setNegativeButton(R.string.cancel, null)
            .setPositiveButton(R.string.tag_translation_remove, (dialog, which) -> new Thread(() -> {
                try {
                    boolean removed = TagTranslationCatalog.removeIfUnchanged(Database.getDatabase(), locale, state);
                    runOnUiThread(() -> showSettingsFeedback(removed
                        ? getString(R.string.tag_translation_removed, TagLanguage.displayName(this, locale))
                        : getString(R.string.tag_translation_remove_changed),
                        removed ? FeedbackMessage.Category.SUCCESS : FeedbackMessage.Category.WARNING,
                        "translation-remove", 4500, false));
                } catch (RuntimeException error) {
                    LogUtility.e("Unable to remove tag translation pack", error);
                    runOnUiThread(() -> showSettingsFeedback(R.string.failed, FeedbackMessage.Category.ERROR,
                        "translation-remove", 4500, false));
                }
            }).start())
            .show();
    }

    private void showSettingsFeedback(int messageId, FeedbackMessage.Category category,
            String key, long lifetimeMillis, boolean deliverAfterNavigation) {
        showSettingsFeedback(getString(messageId), category, key, lifetimeMillis, deliverAfterNavigation);
    }

    private void showSettingsFeedback(CharSequence message, FeedbackMessage.Category category,
            String key, long lifetimeMillis, boolean deliverAfterNavigation) {
        if (isFinishing() || isDestroyed()) return;
        FeedbackCenter.show(this, new FeedbackMessage(message.toString(), category,
            category == FeedbackMessage.Category.ERROR
                ? FeedbackMessage.Priority.NORMAL : FeedbackMessage.Priority.ROUTINE,
            key, lifetimeMillis, deliverAfterNavigation, null, null));
    }

    private void showTranslationFailure(Throwable error, int fallbackMessage) {
        showTranslationFailure(error, fallbackMessage, null);
    }

    private void showTranslationFailure(Throwable error, int fallbackMessage,
                                        TranslationImportViewModel.Result pending) {
        if (isFinishing() || isDestroyed()) return;
        if (error instanceof TagTranslationCatalog.UnknownTagException) {
            if (pending != null && translationImportErrorDialog != null
                && translationImportErrorDialog.isShowing()) return;
            MaterialAlertDialogBuilder builder = new MaterialAlertDialogBuilder(this)
                .setTitle(R.string.tag_translation_packs_title);
            if (BuildConfig.TAG_CATALOG_MANIFEST_URL.isEmpty()) {
                builder.setMessage(R.string.tag_translation_unknown_tags_no_source)
                    .setPositiveButton(android.R.string.ok, (dialog, which) -> {
                        if (pending != null) pending.consume();
                    });
            } else {
                builder.setMessage(R.string.tag_translation_unknown_tags)
                    .setNegativeButton(android.R.string.cancel, (dialog, which) -> {
                        if (pending != null) pending.consume();
                    })
                    .setPositiveButton(R.string.tag_catalog_check_updates, (dialog, which) -> {
                        if (pending != null) pending.consume();
                        showCatalogCheckDialog();
                        catalogRefresh.start(getApplicationContext());
                    });
            }
            if (pending == null) {
                builder.show();
            } else {
                builder.setOnCancelListener(dialog -> {
                    if (translationImportErrorDialog == dialog) pending.consume();
                });
                builder.setOnDismissListener(dialog -> {
                    if (translationImportErrorDialog != dialog) return;
                    translationImportErrorDialog = null;
                    pending.consume();
                });
                translationImportErrorDialog = builder.show();
            }
        } else if (error instanceof TagTranslationCatalog.ChangedDuringImportException) {
            showSettingsFeedback(R.string.tag_translation_import_changed, FeedbackMessage.Category.WARNING,
                "translation-import", 5000, false);
        } else {
            showSettingsFeedback(fallbackMessage, FeedbackMessage.Category.ERROR,
                "translation-import", 5000, false);
        }
    }

    public void checkTagCatalogUpdates() {
        showCatalogCheckDialog();
        catalogRefresh.start(getApplicationContext());
    }

    private void showCatalogCheckDialog() {
        if (catalogCheckDialog != null && catalogCheckDialog.isShowing()) return;
        catalogCheckDialog = new MaterialAlertDialogBuilder(this)
            .setTitle(R.string.tag_catalog_check_updates)
            .setMessage(R.string.tag_catalog_check_queued)
            .setPositiveButton(R.string.tag_catalog_check_close, null)
            .setNeutralButton(R.string.tag_catalog_check_retry, null)
            .setOnDismissListener(dialog -> {
                if (catalogCheckDialog != dialog) return;
                catalogCheckDialog = null;
                catalogRefresh.clearRequest();
            })
            .show();
        catalogCheckDialog.getButton(AlertDialog.BUTTON_NEUTRAL).setVisibility(View.GONE);
        catalogCheckDialog.getButton(AlertDialog.BUTTON_NEUTRAL).setOnClickListener(view ->
            catalogRefresh.start(getApplicationContext()));
    }

    private void updateCatalogCheckDialog(CatalogRefreshViewModel.Status status) {
        if (catalogCheckDialog == null || status == null) return;
        int message;
        switch (status) {
            case QUEUED: message = R.string.tag_catalog_check_queued; break;
            case RUNNING: message = R.string.tag_catalog_check_running; break;
            case CHECKED: message = R.string.tag_catalog_check_complete; break;
            case UPDATED: message = R.string.tag_catalog_check_updated; break;
            case NO_SOURCE: message = R.string.tag_catalog_check_no_source; break;
            case CANCELLED: message = R.string.tag_catalog_check_cancelled; break;
            default: message = R.string.tag_catalog_check_failed; break;
        }
        catalogCheckDialog.setMessage(getString(message));
        catalogCheckDialog.getButton(AlertDialog.BUTTON_NEUTRAL).setVisibility(
            status == CatalogRefreshViewModel.Status.FAILED || status == CatalogRefreshViewModel.Status.CANCELLED
                ? View.VISIBLE : View.GONE);
    }

    private void importTranslationPack(Uri uri) {
        if (!translationImport.start(getApplicationContext(), uri)) {
            showSettingsFeedback(R.string.tag_translation_import_in_progress, FeedbackMessage.Category.NEUTRAL,
                "translation-import", 3000, false);
        }
    }

    private void showTranslationImportResult(TranslationImportViewModel.Result result) {
        if (result == null || isFinishing() || isDestroyed() || result.isConsumed()) return;
        if (result.error instanceof TagTranslationCatalog.UnknownTagException) {
            showTranslationFailure(result.error, R.string.tag_translation_install_failed, result);
        } else {
            if (!result.consume()) return;
            if (result.error != null) {
                showTranslationFailure(result.error, R.string.tag_translation_install_failed);
            } else {
                showSettingsFeedback(result.changed ? R.string.tag_translation_installed : R.string.tag_translation_not_newer,
                    result.changed ? FeedbackMessage.Category.SUCCESS : FeedbackMessage.Category.NEUTRAL,
                    "translation-install", 4000, false);
            }
        }
    }

    public void manageNotifications() {
        boolean permissionMissing = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU
            && ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED;
        if (permissionMissing) {
            new MaterialAlertDialogBuilder(this)
                .setTitle(R.string.notification_permission_title)
                .setMessage(R.string.notification_permission_explanation)
                .setNegativeButton(R.string.cancel, null)
                .setPositiveButton(R.string.ok, (dialog, which) -> notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS))
                .setNeutralButton(R.string.notification_open_settings, (dialog, which) -> openNotificationSettings())
                .show();
        } else {
            openNotificationSettings();
        }
    }

    private void openNotificationSettings() {
        Intent intent = new Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
            .putExtra(Settings.EXTRA_APP_PACKAGE, getPackageName());
        try {
            startActivity(intent);
        } catch (android.content.ActivityNotFoundException exception) {
            startActivity(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:" + getPackageName())));
        }
    }

    private void importSettings(Uri selectedFile) {
        new Thread(() -> {
            try {
                BackupPreview.Summary summary = BackupPreview.inspect(this, selectedFile);
                runOnUiThread(() -> new MaterialAlertDialogBuilder(this)
                    .setTitle(R.string.backup_restore_preview)
                    .setMessage(getString(R.string.backup_restore_preview_message, summary.totalRows(),
                        summary.integrityChecked ? getString(R.string.backup_integrity_verified) : getString(R.string.backup_legacy_format)))
                    .setNegativeButton(R.string.cancel, (dialog, which) -> finishCancelledOnboardingImport())
                    .setPositiveButton(R.string.ok, (dialog, which) -> new Manager(selectedFile, this, false, () -> {
                        showSettingsFeedback(R.string.import_finished, FeedbackMessage.Category.SUCCESS,
                            "backup-import-finished", 3000, true);
                        finishAfterDataRestore();
                    }).start())
                    .setOnCancelListener(dialog -> finishCancelledOnboardingImport())
                    .show());
            } catch (IOException exception) {
                LogUtility.e("Unable to preview backup", exception);
                runOnUiThread(() -> showSettingsFeedback(R.string.failed, FeedbackMessage.Category.ERROR,
                    "backup-preview", 4500, false));
            }
        }).start();
    }

    private void exportSettings(Uri selectedFile) {
        new Manager(selectedFile, this, true, () -> showSettingsFeedback(R.string.export_finished,
            FeedbackMessage.Category.SUCCESS, "backup-export-finished", 3000, false)).start();
    }

    public void importSettings() {
        if (IMPORT_ZIP != null) {
            IMPORT_ZIP.launch("application/zip");
        } else {
            importOldVersion();
        }
    }

    public void restoreLastSnapshot() {
        new MaterialAlertDialogBuilder(this)
            .setTitle(R.string.restore_snapshot)
            .setMessage(R.string.restore_snapshot_message)
            .setNegativeButton(R.string.cancel, null)
            .setPositiveButton(R.string.ok, (dialog, which) -> new Thread(() -> {
                try {
                    Importer.restoreLastSnapshot(this);
                    runOnUiThread(() -> {
                        showSettingsFeedback(R.string.import_finished, FeedbackMessage.Category.SUCCESS,
                            "backup-import-finished", 3000, true);
                        finishAfterDataRestore();
                    });
                } catch (IOException exception) {
                    LogUtility.e("Unable to restore backup snapshot", exception);
                    runOnUiThread(() -> showSettingsFeedback(R.string.failed, FeedbackMessage.Category.ERROR,
                        "backup-restore", 4500, false));
                }
            }).start()).show();
    }

    private void importOldVersion() {
        String[] files = Global.BACKUPFOLDER.list();
        if (files == null || files.length == 0) return;
        selectedItem = 0;
        MaterialAlertDialogBuilder builder = new MaterialAlertDialogBuilder(this);
        builder.setSingleChoiceItems(files, 0, (dialog, which) -> {
            LogUtility.d(which);
            selectedItem = which;
        });

        builder.setPositiveButton(R.string.ok, (dialog, which) -> importSettings(Uri.fromFile(new File(Global.BACKUPFOLDER, files[selectedItem])))).setNegativeButton(R.string.cancel, null);
        builder.show();
    }

    public void exportSettings() {
        String name = Exporter.defaultExportName(this);
        if (SAVE_SETTINGS != null)
            SAVE_SETTINGS.launch(name);
        else {
            File f = new File(Global.BACKUPFOLDER, name);
            exportSettings(Uri.fromFile(f));
        }
    }

    public void exportLogs() {
        if (COPY_LOGS == null) {
            showSettingsFeedback(R.string.failed, FeedbackMessage.Category.ERROR,
                "settings-copy-logs", 4500, false);
            return;
        }
        Date actualTime = new Date();
        COPY_LOGS.launch(String.format("NReader_Log_%s.log", new SimpleDateFormat("yyMMdd_HHmmss", Locale.ROOT).format(actualTime)));
    }

    @Override
    public boolean onPreferenceStartScreen(PreferenceFragmentCompat caller, PreferenceScreen screen) {
        Intent intent = new Intent(this, SettingsActivity.class);
        intent.putExtra(SETTINGS_SCREEN, screen.getKey());
        settingsScreenLauncher.launch(intent);
        return true;
    }

    @Override
    public boolean onCreateOptionsMenu(Menu menu) {
        getMenuInflater().inflate(R.menu.menu_settings_search, menu);
        return true;
    }

    @Override
    public boolean dispatchTouchEvent(MotionEvent event) {
        if (settingsSearch != null && event.getActionMasked() == MotionEvent.ACTION_DOWN) {
            settingsSearch.onTouchDown(event);
        }
        return super.dispatchTouchEvent(event);
    }

    private void showSettingsSearch(@Nullable Bundle state, boolean focus) {
        if (settingsType != Type.MAIN) {
            startActivity(new Intent(this, SettingsActivity.class).putExtra(OPEN_SEARCH, true));
            return;
        }
        if (settingsSearch == null) {
            ViewStub stub = findViewById(R.id.settings_search_stub);
            settingsSearch = new SettingsSearchView(stub.inflate(), this::closeSettingsSearch, this);
        }
        findViewById(R.id.toolbar).setVisibility(View.GONE);
        findViewById(R.id.settings_content).setVisibility(View.GONE);
        searchBack.setEnabled(true);
        settingsSearch.show(state, focus);
    }

    private void closeSettingsSearch() {
        if (settingsSearch != null) settingsSearch.hide();
        searchBack.setEnabled(false);
        if (getIntent().getBooleanExtra(OPEN_SEARCH, false)) {
            finish();
            return;
        }
        findViewById(R.id.toolbar).setVisibility(View.VISIBLE);
        findViewById(R.id.settings_content).setVisibility(View.VISIBLE);
    }

    @Override
    public void showHistoryCleared(int messageId, ClearedHistory cleared) {
        FeedbackCenter.show(this, new FeedbackMessage(getString(messageId),
            FeedbackMessage.Category.SUCCESS, FeedbackMessage.Priority.NORMAL, SEARCH_HISTORY_UNDO,
            HISTORY_UNDO_DURATION_MS, false, getString(R.string.search_editor_undo), activity -> {
                if (activity instanceof SettingsActivity) {
                    SettingsSearchView search = ((SettingsActivity) activity).settingsSearch;
                    if (search != null) search.restoreHistory(cleared);
                }
            }, true));
    }

    @Override
    public void dismissHistoryUndo() {
        FeedbackCenter.cancel(this, SEARCH_HISTORY_UNDO);
    }

    @Override
    public boolean isSearchResultVisible(SettingsSearchCatalog.Entry entry) {
        if (mainSettingsRoot == null) return false;
        if (entry.source != SettingsSearchCatalog.Source.MAIN) {
            int link = entry.source == SettingsSearchCatalog.Source.COLUMN
                ? R.string.preference_key_col_screen : R.string.preference_key_data_screen;
            return entry.initiallyVisible && isVisiblePreference(mainSettingsRoot.findPreference(getString(link)));
        }
        return isVisiblePreference(mainSettingsRoot.findPreference(entry.key));
    }

    private static boolean isVisiblePreference(@Nullable Preference preference) {
        if (preference == null) return false;
        for (Preference parent = preference; parent != null; parent = parent.getParent()) {
            if (!parent.isVisible()) return false;
        }
        return true;
    }

    @Override
    public boolean openSearchResult(SettingsSearchCatalog.Entry entry) {
        if (settingsSearch == null) return false;
        if (!isSearchResultVisible(entry)) {
            settingsSearch.refresh();
            showUnavailableSearchTarget();
            return false;
        }
        settingsSearch.hideKeyboard();
        Intent intent = new Intent(this, SettingsActivity.class).putExtra(SEARCH_DESTINATION, true);
        Type destination;
        if (entry.source == SettingsSearchCatalog.Source.COLUMN || entry.key.equals(getString(R.string.preference_key_col_screen))) {
            destination = Type.COLUMN;
        } else if (entry.source == SettingsSearchCatalog.Source.DATA || entry.key.equals(getString(R.string.preference_key_data_screen))) {
            destination = Type.DATA;
        } else {
            destination = Type.MAIN;
            if (entry.screenKey != null) intent.putExtra(SETTINGS_SCREEN, entry.screenKey);
        }
        boolean linkedPage = destination != Type.MAIN && entry.source == SettingsSearchCatalog.Source.MAIN;
        if (!entry.opensScreen && !linkedPage) intent.putExtra(SETTINGS_TARGET, entry.key);
        intent.putExtra(getPackageName() + ".TYPE", destination.ordinal());
        settingsScreenLauncher.launch(intent);
        return true;
    }

    @Nullable
    private SwitchPreferenceCompat searchSwitch(SettingsSearchCatalog.Entry entry) {
        if (entry.source != SettingsSearchCatalog.Source.MAIN || mainSettingsRoot == null) return null;
        if (entry.titleResource != R.string.volume_change_setting && entry.titleResource != R.string.disable_lock_title) {
            return null;
        }
        Preference preference = mainSettingsRoot.findPreference(entry.key);
        return preference instanceof SwitchPreferenceCompat && isVisiblePreference(preference)
            && preference.isEnabled() && preference.isSelectable() ? (SwitchPreferenceCompat) preference : null;
    }

    @Nullable @Override
    public Boolean searchSwitchChecked(SettingsSearchCatalog.Entry entry) {
        SwitchPreferenceCompat preference = searchSwitch(entry);
        return preference == null ? null : readSearchSwitch(preference);
    }

    @Override
    public boolean toggleSearchSwitch(SettingsSearchCatalog.Entry entry) {
        SwitchPreferenceCompat preference = searchSwitch(entry);
        if (preference == null) return false;
        boolean previous = readSearchSwitch(preference);
        if (preference.isChecked() != previous) preference.setChecked(previous);
        preference.performClick();
        return readSearchSwitch(preference) != previous;
    }

    private boolean readSearchSwitch(SwitchPreferenceCompat preference) {
        SharedPreferences preferences = preference.getSharedPreferences();
        if (preferences == null) return preference.isChecked();
        try {
            return preferences.getBoolean(preference.getKey(), preference.isChecked());
        } catch (ClassCastException invalid) {
            return preference.isChecked();
        }
    }

    @Nullable @Override
    public CharSequence searchResultValue(SettingsSearchCatalog.Entry entry) {
        if (entry.source != SettingsSearchCatalog.Source.MAIN || mainSettingsRoot == null) return null;
        if (entry.titleResource == R.string.default_zoom) {
            Preference preference = mainSettingsRoot.findPreference(entry.key);
            SharedPreferences preferences = preference == null ? null : preference.getSharedPreferences();
            if (preferences == null) return null;
            try {
                int value = preferences.getInt(entry.key, 100);
                return NumberFormat.getPercentInstance(getResources().getConfiguration().getLocales().get(0))
                    .format(Math.max(100, Math.min(400, value)) / 100.0);
            } catch (ClassCastException invalid) {
                return null;
            }
        }
        if (entry.titleResource == R.string.title_image_cache_quota) {
            ListPreference preference = mainSettingsRoot.findPreference(entry.key);
            SharedPreferences preferences = preference == null ? null : preference.getSharedPreferences();
            if (preferences == null) return null;
            try {
                int position = preference.findIndexOfValue(preferences.getString(entry.key, preference.getValue()));
                return position < 0 ? getText(R.string.image_cache_default_quota) : preference.getEntries()[position];
            } catch (ClassCastException invalid) {
                return null;
            }
        }
        return null;
    }

    private void showUnavailableSearchTarget() {
        showSettingsFeedback(R.string.settings_search_unavailable, FeedbackMessage.Category.NEUTRAL,
            "settings-search-unavailable", 3500, false);
    }

    void finishAfterDataRestore() {
        if (getIntent().getBooleanExtra(OnboardingActivity.EXTRA_IMPORT_BACKUP, false))
            OnboardingState.complete(this);
        setResult(RESULT_OK);
        finish();
    }

    private void finishCancelledOnboardingImport() {
        if (!getIntent().getBooleanExtra(OnboardingActivity.EXTRA_IMPORT_BACKUP, false)) return;
        setResult(RESULT_CANCELED);
        finish();
    }

    @Override
    public boolean onOptionsItemSelected(MenuItem item) {
        if (item.getItemId() == R.id.open_settings_search) {
            showSettingsSearch(null, true);
            return true;
        }
        if (item.getItemId() == android.R.id.home) {
            finish();
            return true;
        }
        return super.onOptionsItemSelected(item);
    }

    @RequiresApi(Build.VERSION_CODES.R)
    public void requestStorageManager() {
        if (REQUEST_STORAGE_MANAGER == null) {
            showSettingsFeedback(R.string.failed, FeedbackMessage.Category.ERROR,
                "storage-manager", 4500, false);
            return;
        }
        MaterialAlertDialogBuilder builder = new MaterialAlertDialogBuilder(this);
        builder.setIcon(R.drawable.ic_file);
        builder.setTitle(R.string.requesting_storage_access);
        builder.setMessage(R.string.request_storage_manager_summary);
        builder.setPositiveButton(R.string.ok, (dialog, which) -> REQUEST_STORAGE_MANAGER.launch(null)).setNegativeButton(R.string.cancel, null).show();
    }

    public enum Type {MAIN, COLUMN, DATA}

}
