// NReader modifications by TheSkyC (2026); see NOTICE.
package com.theskyc.nreader;

import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.ActivityInfo;
import android.os.Bundle;
import android.os.CancellationSignal;
import android.view.Menu;
import android.view.MenuItem;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.widget.Toolbar;
import androidx.recyclerview.widget.RecyclerView;
import androidx.viewpager2.widget.ViewPager2;
import androidx.viewpager2.widget.MarginPageTransformer;

import com.google.android.material.button.MaterialButton;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.google.android.material.slider.Slider;
import com.theskyc.nreader.api.source.SourceId;
import com.theskyc.nreader.api.source.SourceDisabledException;
import com.theskyc.nreader.api.source.UnitKey;
import com.theskyc.nreader.api.source.WorkDetailRoute;
import com.theskyc.nreader.api.source.WorkKey;
import com.theskyc.nreader.api.components.GenericGallery;
import com.theskyc.nreader.async.database.Queries;
import com.theskyc.nreader.async.database.SourceDownloadTask;
import com.theskyc.nreader.components.BundledSources;
import com.theskyc.nreader.components.activities.BaseActivity;
import com.theskyc.nreader.components.reader.ReaderPageAdapter;
import com.theskyc.nreader.components.reader.ReaderPreferenceKeys;
import com.theskyc.nreader.components.reader.ReaderSession;
import com.theskyc.nreader.components.reader.ReaderSessionLoaderRegistry;
import com.theskyc.nreader.components.classes.ReadingPosition;
import com.theskyc.nreader.async.database.ReadingProgress;
import com.theskyc.nreader.settings.Global;
import com.theskyc.nreader.utility.LogUtility;

import java.io.IOException;
import java.util.ArrayList;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;

/** Shared paged reader for source-qualified reading units. */
public class ReaderActivity extends BaseActivity {
    public static final String EXTRA_WORK_ID = "jm.reader.work_id";
    public static final String EXTRA_UNIT_ID = "jm.reader.unit_id";
    public static final String EXTRA_UNIT_TITLE = "reader.unit_title";
    public static final String EXTRA_UNIT_IDS = "reader.unit_ids";
    public static final String EXTRA_UNIT_TITLES = "reader.unit_titles";
    public static final String EXTRA_UNIT_INDEX = "reader.unit_index";
    private static final ExecutorService REQUESTS = Executors.newFixedThreadPool(2);
    private static final String PAGE_STATE = "reader.page";
    private static final String UNIT_INDEX_STATE = "reader.unit_index";
    private static final String UNIT_ID_STATE = "reader.unit_id";
    private static final String UNIT_TITLE_STATE = "reader.unit_title";
    public static final String EXTRA_LOCAL_NH_COPY = "com.theskyc.nreader.reader.local_nh_copy";

    @NonNull
    public static Intent createNhentaiIntent(@NonNull Context context, @NonNull GenericGallery gallery,
                                              int page) {
        if (gallery.getId() <= 0) throw new IllegalArgumentException("NH work ID must be positive");
        UnitKey unit = UnitKey.defaultUnit(new WorkKey(SourceId.NHENTAI,
            Integer.toString(gallery.getId())));
        Intent intent = new Intent(context, ReaderActivity.class)
            .putExtra(EXTRA_UNIT_TITLE, gallery.getTitle());
        if (gallery.isLocal()) intent.putExtra(EXTRA_LOCAL_NH_COPY, true);
        return new WorkDetailRoute(unit.workKey(), unit, page).writeTo(intent);
    }

    private final AtomicInteger generation = new AtomicInteger();
    private ReaderSessionLoaderRegistry sessionLoaders;
    @Nullable private UnitKey currentUnit;
    private String unitTitle;
    @Nullable private Integer initialPage;
    private boolean pageProgressReady;
    private ArrayList<String> unitIds;
    private ArrayList<String> unitTitles;
    private int unitIndex;
    private ViewPager2 pager;
    private TextView indicator;
    private MaterialButton nextChapterButton;
    private MaterialButton previousChapterButton;
    private Slider pageSlider;
    private View bottomControls;
    private Toolbar toolbar;
    private boolean controlsHidden;
    private static final int READER_TAP_CONTROLS = 0;
    private static final int READER_TAP_EDGE = 1;
    private static final int READER_TAP_NONE = 2;
    private static final String READER_FILTER_KEY = "reader_filter";
    private static final String READER_BACKGROUND_KEY = "reader_background";
    private static final String READER_SCALE_MODE_KEY = "reader_scale_mode";
    private static final int READER_BACKGROUND_AUTO = 0;
    private static final int READER_BACKGROUND_BLACK = 1;
    private static final int READER_BACKGROUND_GRAY = 2;
    private static final int READER_BACKGROUND_WHITE = 3;
    private static final String READER_BRIGHTNESS_KEY = "reader_brightness";
    private static final String READER_CONTRAST_KEY = "reader_contrast";
    private static final String READER_SATURATION_KEY = "reader_saturation";
    private static final String READER_PAGING_ORIENTATION_KEY = "zoomScrollType";
    private static final String READER_SCREEN_ORIENTATION_KEY = "reader_orientation";
    private static final String READER_AUTO_CROP_KEY = "reader_auto_crop";
    private static final int READER_ORIENTATION_HORIZONTAL = ViewPager2.ORIENTATION_HORIZONTAL;
    private static final int READER_ORIENTATION_VERTICAL = ViewPager2.ORIENTATION_VERTICAL;
    private static final int SCREEN_ORIENTATION_SYSTEM = 0;
    private static final int SCREEN_ORIENTATION_PORTRAIT = 1;
    private static final int SCREEN_ORIENTATION_LANDSCAPE = 2;
    private static final int[] READER_FILTERS = {com.theskyc.nreader.components.reader.ReaderImageFilter.NONE,
        com.theskyc.nreader.components.reader.ReaderImageFilter.GRAYSCALE,
        com.theskyc.nreader.components.reader.ReaderImageFilter.INVERT,
        com.theskyc.nreader.components.reader.ReaderImageFilter.SEPIA};
    private View stateView;
    private ProgressBar stateProgress;
    private TextView stateError;
    private MaterialButton stateRetry;
    private ReaderPageAdapter pageAdapter;
    @Nullable private ReaderSession session;
    @Nullable private CancellationSignal planSignal;

    public static Intent createDownloadIntent(Context context, SourceDownloadTask task) {
        UnitKey unit = task.unitKey();
        Intent intent = new Intent(context, ReaderActivity.class).putExtra(EXTRA_UNIT_TITLE, task.title());
        if (SourceId.JMCOMIC.equals(unit.workKey().sourceId())) {
            intent.putExtra(EXTRA_WORK_ID, unit.workKey().nativeId());
            if (!unit.isDefaultUnit()) intent.putExtra(EXTRA_UNIT_ID, unit.nativeId());
        }
        return new WorkDetailRoute(unit.workKey(), unit, null).writeTo(intent);
    }

    @Override protected int getPortraitColumnCount() { return 1; }
    @Override protected int getLandscapeColumnCount() { return 1; }
    @Override protected void changeLayout(boolean landscape) { }

    @Override
    public boolean onCreateOptionsMenu(Menu menu) {
        getMenuInflater().inflate(R.menu.reader_manual_bookmark, menu);
        menu.add(Menu.NONE, R.id.reader_settings, Menu.NONE, R.string.reader_settings_title)
            .setIcon(R.drawable.ic_settings)
            .setShowAsAction(MenuItem.SHOW_AS_ACTION_IF_ROOM);
        return true;
    }

    @Override
    public boolean onPrepareOptionsMenu(Menu menu) {
        MenuItem bookmark = menu.findItem(R.id.reader_manual_bookmark);
        boolean available = hasManualBookmarkIdentity();
        bookmark.setVisible(available);
        if (available) {
            int savedPage = Queries.ResumeTable.pageFromId(Integer.parseInt(currentUnit.workKey().nativeId()));
            bookmark.setIcon(pageProgressReady && savedPage == pager.getCurrentItem() + 1
                ? R.drawable.ic_bookmark : R.drawable.ic_bookmark_border);
        }
        return super.onPrepareOptionsMenu(menu);
    }

    @Override
    public boolean onOptionsItemSelected(@NonNull MenuItem item) {
        if (item.getItemId() == R.id.reader_manual_bookmark) {
            toggleManualBookmark();
            return true;
        }
        if (item.getItemId() == R.id.reader_settings) {
            showReaderSettings();
            return true;
        }
        return super.onOptionsItemSelected(item);
    }

    private boolean hasManualBookmarkIdentity() {
        return currentUnit != null && currentUnit.isDefaultUnit()
            && SourceId.NHENTAI.equals(currentUnit.workKey().sourceId())
            && currentUnit.workKey().nativeId().matches("[1-9][0-9]{0,8}");
    }

    private void toggleManualBookmark() {
        if (!pageProgressReady || !hasManualBookmarkIdentity()) return;
        toggleManualBookmarkAtPage(pager.getCurrentItem() + 1);
    }

    void toggleManualBookmarkAtPage(int page) {
        if (!hasManualBookmarkIdentity() || page < 1) return;
        int workId = Integer.parseInt(currentUnit.workKey().nativeId());
        if (Queries.ResumeTable.pageFromId(workId) == page) Queries.ResumeTable.remove(workId);
        else Queries.ResumeTable.insert(workId, page);
        invalidateOptionsMenu();
    }

    @Override
    protected void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_reader);
        sessionLoaders = BundledSources.readerSessionLoaders(this);
        WorkDetailRoute detailRoute = WorkDetailRoute.readFrom(getIntent());
        if (detailRoute != null && detailRoute.requestedUnit() != null) {
            currentUnit = detailRoute.requestedUnit();
        } else {
            String legacyWorkId = getIntent().getStringExtra(EXTRA_WORK_ID);
            String legacyUnitId = getIntent().getStringExtra(EXTRA_UNIT_ID);
            if (legacyWorkId != null && legacyUnitId != null) {
                try {
                    currentUnit = UnitKey.nativeUnit(new WorkKey(SourceId.JMCOMIC, legacyWorkId), legacyUnitId);
                } catch (IllegalArgumentException invalidRoute) {
                    currentUnit = null;
                }
            }
        }
        applyReaderScreenOrientation(readerScreenOrientation());
        unitTitle = getIntent().getStringExtra(EXTRA_UNIT_TITLE);
        if (savedInstanceState != null && savedInstanceState.containsKey(PAGE_STATE)) {
            initialPage = savedInstanceState.getInt(PAGE_STATE);
        } else if (detailRoute != null && detailRoute.requestedPage() != null) {
            initialPage = detailRoute.requestedPage() - 1;
        }
        unitIds = getIntent().getStringArrayListExtra(EXTRA_UNIT_IDS);
        unitTitles = getIntent().getStringArrayListExtra(EXTRA_UNIT_TITLES);
        unitIndex = savedInstanceState == null
            ? getIntent().getIntExtra(EXTRA_UNIT_INDEX, 0)
            : savedInstanceState.getInt(UNIT_INDEX_STATE, 0);
        if (unitIds == null || unitTitles == null || unitIds.size() != unitTitles.size()
            || unitIndex < 0 || unitIndex >= unitIds.size()
            || unitIds.get(unitIndex) == null) {
            unitIds = null;
            unitTitles = null;
            unitIndex = 0;
        } else if (savedInstanceState != null) {
            String restoredUnitId = savedInstanceState.getString(UNIT_ID_STATE);
            String indexedUnitId = unitIds.get(unitIndex);
            String selectedUnitId = indexedUnitId.equals(restoredUnitId) ? restoredUnitId : indexedUnitId;
            if (currentUnit != null)
                currentUnit = UnitKey.nativeUnit(currentUnit.workKey(), selectedUnitId);
            String restoredTitle = savedInstanceState.getString(UNIT_TITLE_STATE);
            unitTitle = restoredTitle == null ? unitTitles.get(unitIndex) : restoredTitle;
        } else if (currentUnit == null || currentUnit.isDefaultUnit()
            || !currentUnit.nativeId().equals(unitIds.get(unitIndex))) {
            unitIds = null;
            unitTitles = null;
            unitIndex = 0;
        }
        toolbar = findViewById(R.id.reader_toolbar);
        toolbar.setTitle(unitTitle == null ? "" : unitTitle);
        setSupportActionBar(toolbar);
        if (getSupportActionBar() != null) getSupportActionBar().setDisplayHomeAsUpEnabled(true);
        toolbar.setNavigationOnClickListener(view -> getOnBackPressedDispatcher().onBackPressed());

        pager = findViewById(R.id.reader_pages);
        pager.setOrientation(readerPagingOrientation());
        pager.setPageTransformer(new MarginPageTransformer(Math.round(8 * getResources().getDisplayMetrics().density)));
        indicator = findViewById(R.id.reader_indicator);
        nextChapterButton = findViewById(R.id.reader_next_unit);
        previousChapterButton = findViewById(R.id.reader_previous_unit);
        stateView = findViewById(R.id.reader_state);
        applyReaderBackground();
        stateProgress = findViewById(R.id.reader_progress);
        stateError = findViewById(R.id.reader_error);
        stateRetry = findViewById(R.id.reader_retry);
        recycler = (RecyclerView) pager.getChildAt(0);
        masterLayout = (ViewGroup) stateView;
        bottomControls = findViewById(R.id.reader_bottom_controls);
        pageSlider = findViewById(R.id.reader_page_slider);
        pageSlider.setLabelFormatter(value -> getString(R.string.display_integer, Math.round(value) + 1));
        pageSlider.addOnSliderTouchListener(new Slider.OnSliderTouchListener() {
            @Override
            public void onStartTrackingTouch(@NonNull Slider slider) { }

            @Override
            public void onStopTrackingTouch(@NonNull Slider slider) {
                pager.setCurrentItem(Math.round(slider.getValue()), false);
            }
        });
        pageAdapter = new ReaderPageAdapter(this::handlePageTap,
            () -> Global.getDeviceWidth(this), () -> Global.getDeviceHeight(this), Global::getDefaultZoom,
            this::readerPagingOrientation);
        pageAdapter.setImageFilter(readerImageFilter());
        pageAdapter.setScaleMode(readerScaleMode());
        pageAdapter.setAutoCrop(readerAutoCrop());
        pageAdapter.setImageAdjustments(readerAdjustment(READER_BRIGHTNESS_KEY, ReaderPreferenceKeys::brightness),
            readerAdjustment(READER_CONTRAST_KEY, ReaderPreferenceKeys::contrast),
            readerAdjustment(READER_SATURATION_KEY, ReaderPreferenceKeys::saturation));
        pager.setAdapter(pageAdapter);
        pager.registerOnPageChangeCallback(pageChangeCallback);
        stateRetry.setOnClickListener(view -> resolveManifest());
        nextChapterButton.setOnClickListener(view -> openNextChapter());
        previousChapterButton.setOnClickListener(view -> openPreviousChapter());
        if (currentUnit == null) showPlanError();
        else resolveManifest();
    }

    @Override
    protected void onSaveInstanceState(@NonNull Bundle outState) {
        super.onSaveInstanceState(outState);
        if (pageProgressReady) outState.putInt(PAGE_STATE, pager.getCurrentItem());
        else if (initialPage != null) outState.putInt(PAGE_STATE, initialPage);
        outState.putInt(UNIT_INDEX_STATE, unitIndex);
        if (currentUnit != null && !currentUnit.isDefaultUnit())
            outState.putString(UNIT_ID_STATE, currentUnit.nativeId());
        if (unitTitle != null) outState.putString(UNIT_TITLE_STATE, unitTitle);
    }

    @Override
    protected void onDestroy() {
        generation.incrementAndGet();
        CancellationSignal signal = planSignal;
        if (signal != null) signal.cancel();
        if (pager != null) pager.unregisterOnPageChangeCallback(pageChangeCallback);
        if (pageAdapter != null) pageAdapter.cancelPendingRequests();
        super.onDestroy();
    }

    private final ViewPager2.OnPageChangeCallback pageChangeCallback = new ViewPager2.OnPageChangeCallback() {
        @Override public void onPageSelected(int position) {
            updateIndicator(position);
            if (pageSlider.getValue() != position) pageSlider.setValue(position);
            ReaderSession current = session;
            if (pageProgressReady && current != null)
                ReadingProgress.save(current.unitKey(), new ReadingPosition(position + 1, 0));
            invalidateOptionsMenu();
        }
    };

    private void resolveManifest() {
        UnitKey requestedUnit = currentUnit;
        if (requestedUnit == null) return;
        CancellationSignal previous = planSignal;
        if (previous != null) previous.cancel();
        int requestGeneration = generation.incrementAndGet();
        CancellationSignal signal = new CancellationSignal();
        planSignal = signal;
        String requestUnitTitle = unitTitle;
        pageProgressReady = false;
        session = null;
        pageAdapter.showSession(null);
        updateIndicator(0);
        nextChapterButton.setVisibility(View.GONE);
        previousChapterButton.setVisibility(View.GONE);
        showPlanLoading();
        REQUESTS.execute(() -> {
            ReaderSession loadedSession;
            try {
                com.theskyc.nreader.components.reader.SourceReaderSessionLoader loader =
                    sessionLoaders.require(requestedUnit.workKey().sourceId());
                if (getIntent().getBooleanExtra(EXTRA_LOCAL_NH_COPY, false)
                    && loader instanceof com.theskyc.nreader.components.reader.NhentaiReaderSessionLoader) {
                    loadedSession = ((com.theskyc.nreader.components.reader.NhentaiReaderSessionLoader) loader)
                        .loadLocal(requestedUnit, requestUnitTitle == null ? "" : requestUnitTitle, signal);
                } else {
                    loadedSession = loader.load(requestedUnit, requestUnitTitle == null ? "" : requestUnitTitle, signal);
                }
            } catch (IOException | RuntimeException failure) {
                runOnUiThread(() -> {
                    if (requestGeneration == generation.get() && !isFinishing() && !isDestroyed()) {
                        showPlanError();
                        if (failure instanceof SourceDisabledException) {
                            stateError.setText(R.string.source_disabled_remote_access);
                            stateRetry.setText(R.string.source_management_title);
                            stateRetry.setOnClickListener(view -> startActivity(new Intent(
                                this, com.theskyc.nreader.components.SourceManagementActivity.class)));
                        }
                    }
                });
                LogUtility.w("Unable to resolve the reader manifest", failure);
                return;
            }
            showLoadedSession(requestGeneration, loadedSession);
        });
    }

    private void showLoadedSession(int requestGeneration, ReaderSession resolvedSession) {
        runOnUiThread(() -> {
            if (requestGeneration != generation.get() || isFinishing() || isDestroyed()) return;
            planSignal = null;
            ReadingProgress.loadSnapshot(resolvedSession.unitKey(), snapshot -> runOnUiThread(() -> {
                if (requestGeneration != generation.get() || isFinishing() || isDestroyed()) return;
                int page = initialPage != null ? initialPage : 0;
                if (initialPage == null && snapshot.isCurrent() && snapshot.position != null)
                    page = snapshot.position.page - 1;
                session = resolvedSession;
                pager.setVisibility(View.VISIBLE);
                stateView.setVisibility(View.GONE);
                pageAdapter.showSession(session);
                pager.setCurrentItem(Math.max(0, Math.min(page, session.pageCount() - 1)), false);
                pageProgressReady = true;
                updateIndicator(pager.getCurrentItem());
            }));
        });
    }

    private void showPlanLoading() {
        pager.setVisibility(View.GONE);
        stateView.setVisibility(View.VISIBLE);
        stateProgress.setVisibility(View.VISIBLE);
        stateError.setVisibility(View.GONE);
        stateRetry.setVisibility(View.GONE);
    }

    private void showPlanError() {
        planSignal = null;
        stateView.setVisibility(View.VISIBLE);
        stateProgress.setVisibility(View.GONE);
        stateError.setVisibility(View.VISIBLE);
        stateRetry.setVisibility(View.VISIBLE);
    }

    private void updateIndicator(int position) {
        ReaderSession current = session;
        if (current == null || current.pageCount() == 0) {
            indicator.setText("");
            return;
        }
        indicator.setText(getString(R.string.reader_page_indicator,
            position + 1, current.pageCount()));
        pageSlider.setValueTo(Math.max(1, current.pageCount() - 1));
        pageSlider.setEnabled(current.pageCount() > 1);
        boolean hasChapterNavigation = unitIds != null && unitTitles != null
            && unitIds.size() == unitTitles.size() && unitIndex >= 0 && unitIndex < unitIds.size();
        nextChapterButton.setVisibility(hasChapterNavigation && position == current.pageCount() - 1
            && unitIndex + 1 < unitIds.size() ? View.VISIBLE : View.GONE);
        previousChapterButton.setVisibility(hasChapterNavigation && position == 0 && unitIndex > 0
            ? View.VISIBLE : View.GONE);
    }

    private void toggleReaderControls() {
        controlsHidden = !controlsHidden;
        int flags = View.SYSTEM_UI_FLAG_LAYOUT_STABLE | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
            | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION;
        if (controlsHidden) flags |= View.SYSTEM_UI_FLAG_FULLSCREEN | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
            | View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY;
        getWindow().getDecorView().setSystemUiVisibility(flags);
        toolbar.setVisibility(controlsHidden ? View.GONE : View.VISIBLE);
        bottomControls.setVisibility(controlsHidden ? View.GONE : View.VISIBLE);
    }

    private void showReaderSettings() {
        CharSequence[] sections = {getString(R.string.reader_tap_action_title),
            getString(R.string.change_scroll_type), getString(R.string.reader_orientation_title),
            getString(R.string.reader_filter_title), getString(R.string.reader_auto_crop_title),
            getString(R.string.reader_adjustments_title), getString(R.string.reader_background_title),
            getString(R.string.reader_scale_title)};
        new MaterialAlertDialogBuilder(this)
            .setTitle(R.string.reader_settings_title)
            .setItems(sections, (dialog, which) -> {
                if (which == 0) showTapActionSettings();
                else if (which == 1) showPagingOrientationSettings();
                else if (which == 2) showScreenOrientationSettings();
                else if (which == 3) showImageFilterSettings();
                else if (which == 4) toggleAutoCrop();
                else if (which == 5) showImageAdjustmentSettings();
                else if (which == 6) showReaderBackgroundSettings();
                else if (which == 7) showReaderScaleSettings();
            })
            .show();
    }

    private boolean readerAutoCrop() {
        SharedPreferences preferences = getSharedPreferences("Settings", 0);
        String key = currentUnit == null ? READER_AUTO_CROP_KEY
            : ReaderPreferenceKeys.autoCrop(currentUnit.workKey());
        try {
            if (preferences.contains(key)) return preferences.getBoolean(key, false);
            if (currentUnit == null || SourceId.NHENTAI.equals(currentUnit.workKey().sourceId()))
                return preferences.getBoolean(READER_AUTO_CROP_KEY, false);
            return false;
        } catch (ClassCastException invalidPreference) {
            return false;
        }
    }

    private void toggleAutoCrop() {
        boolean enabled = !readerAutoCrop();
        String key = currentUnit == null ? READER_AUTO_CROP_KEY
            : ReaderPreferenceKeys.autoCrop(currentUnit.workKey());
        getSharedPreferences("Settings", 0).edit().putBoolean(key, enabled).apply();
        pageAdapter.setAutoCrop(enabled);
    }

    private int readerPagingOrientation() {
        SharedPreferences preferences = getSharedPreferences("Settings", 0);
        String key = currentUnit == null ? READER_PAGING_ORIENTATION_KEY
            : ReaderPreferenceKeys.pagingOrientation(currentUnit.workKey());
        try {
            if (preferences.contains(key)) return sanitizePagingOrientation(preferences.getInt(key,
                READER_ORIENTATION_HORIZONTAL));
            boolean nhentaiWork = currentUnit == null
                || SourceId.NHENTAI.equals(currentUnit.workKey().sourceId());
            return nhentaiWork ? sanitizePagingOrientation(preferences.getInt(
                READER_PAGING_ORIENTATION_KEY, READER_ORIENTATION_HORIZONTAL)) : READER_ORIENTATION_HORIZONTAL;
        } catch (ClassCastException invalidPreference) {
            return READER_ORIENTATION_HORIZONTAL;
        }
    }

    private static int sanitizePagingOrientation(int orientation) {
        return orientation == READER_ORIENTATION_VERTICAL
            ? READER_ORIENTATION_VERTICAL : READER_ORIENTATION_HORIZONTAL;
    }

    private void showPagingOrientationSettings() {
        int currentOrientation = readerPagingOrientation();
        String[] choices = getResources().getStringArray(R.array.scroll_type);
        new MaterialAlertDialogBuilder(this)
            .setTitle(R.string.change_scroll_type)
            .setSingleChoiceItems(choices, currentOrientation, (dialog, which) -> {
                int orientation = sanitizePagingOrientation(which);
                String key = currentUnit == null ? READER_PAGING_ORIENTATION_KEY
                    : ReaderPreferenceKeys.pagingOrientation(currentUnit.workKey());
                getSharedPreferences("Settings", 0).edit().putInt(key, orientation).apply();
                pager.setOrientation(orientation);
                pager.setCurrentItem(pager.getCurrentItem(), false);
                dialog.dismiss();
            })
            .show();
    }

    private int readerScreenOrientation() {
        SharedPreferences preferences = getSharedPreferences("Settings", 0);
        String key = readerScreenOrientationPreferenceKey();
        try {
            if (preferences.contains(key)) return sanitizeScreenOrientation(preferences.getInt(key,
                SCREEN_ORIENTATION_SYSTEM));
            if (currentUnit == null || SourceId.NHENTAI.equals(currentUnit.workKey().sourceId())) {
                String legacyWorkKey = currentUnit == null ? null
                    : "reader_orientation_" + currentUnit.workKey().nativeId();
                if (legacyWorkKey != null && preferences.contains(legacyWorkKey))
                    return sanitizeScreenOrientation(preferences.getInt(legacyWorkKey, SCREEN_ORIENTATION_SYSTEM));
                return sanitizeScreenOrientation(preferences.getInt(READER_SCREEN_ORIENTATION_KEY, SCREEN_ORIENTATION_SYSTEM));
            }
            return SCREEN_ORIENTATION_SYSTEM;
        } catch (ClassCastException invalidPreference) {
            return SCREEN_ORIENTATION_SYSTEM;
        }
    }

    private int sanitizeScreenOrientation(int orientation) {
        return orientation >= SCREEN_ORIENTATION_SYSTEM && orientation <= SCREEN_ORIENTATION_LANDSCAPE
            ? orientation : SCREEN_ORIENTATION_SYSTEM;
    }

    private String readerScreenOrientationPreferenceKey() {
        if (currentUnit == null) return READER_SCREEN_ORIENTATION_KEY;
        if (SourceId.NHENTAI.equals(currentUnit.workKey().sourceId())
            && currentUnit.workKey().nativeId().matches("[1-9][0-9]{0,8}")) {
            return "reader_orientation_" + currentUnit.workKey().nativeId();
        }
        return "reader_orientation_source_" + currentUnit.workKey().sourceId().value() + "_"
            + currentUnit.workKey().nativeId();
    }

    private void applyReaderScreenOrientation(int orientation) {
        setRequestedOrientation(orientation == SCREEN_ORIENTATION_PORTRAIT
            ? ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
            : orientation == SCREEN_ORIENTATION_LANDSCAPE
                ? ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE
                : ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED);
    }

    private void showScreenOrientationSettings() {
        int[] values = {SCREEN_ORIENTATION_SYSTEM, SCREEN_ORIENTATION_PORTRAIT, SCREEN_ORIENTATION_LANDSCAPE};
        CharSequence[] labels = {getString(R.string.reader_orientation_system),
            getString(R.string.reader_orientation_portrait), getString(R.string.reader_orientation_landscape)};
        int current = readerScreenOrientation();
        int selected = current >= SCREEN_ORIENTATION_SYSTEM && current <= SCREEN_ORIENTATION_LANDSCAPE ? current : 0;
        new MaterialAlertDialogBuilder(this)
            .setTitle(R.string.reader_orientation_title)
            .setSingleChoiceItems(labels, selected, (dialog, which) -> {
                int orientation = values[which];
                getSharedPreferences("Settings", 0).edit()
                    .putInt(readerScreenOrientationPreferenceKey(), orientation).apply();
                applyReaderScreenOrientation(orientation);
                dialog.dismiss();
            })
            .show();
    }

    private void showTapActionSettings() {
        int currentAction = readerTapAction();
        int selectedItem = currentAction == READER_TAP_EDGE ? 1
            : currentAction == READER_TAP_NONE ? 2 : 0;
        int[] actions = {READER_TAP_CONTROLS, READER_TAP_EDGE, READER_TAP_NONE};
        CharSequence[] labels = {getString(R.string.reader_tap_action_controls),
            getString(R.string.reader_tap_action_edge), getString(R.string.reader_tap_action_none)};
        new MaterialAlertDialogBuilder(this)
            .setTitle(R.string.reader_tap_action_title)
            .setSingleChoiceItems(labels, selectedItem, (dialog, which) -> {
                int action = actions[which];
                SharedPreferences preferences = getSharedPreferences("Settings", 0);
                preferences.edit().putInt(readerTapActionPreferenceKey(), action).apply();
                if (isDefaultReaderTapAction()) Global.setButtonChangePage(this, action == READER_TAP_EDGE);
                dialog.dismiss();
            })
            .show();
    }

    private void showImageFilterSettings() {
        int currentFilter = readerImageFilter();
        CharSequence[] labels = {getString(R.string.reader_filter_none),
            getString(R.string.reader_filter_grayscale), getString(R.string.reader_filter_invert),
            getString(R.string.reader_filter_sepia)};
        int selected = 0;
        for (int index = 0; index < READER_FILTERS.length; index++) {
            if (READER_FILTERS[index] == currentFilter) selected = index;
        }
        new MaterialAlertDialogBuilder(this)
            .setTitle(R.string.reader_filter_title)
            .setSingleChoiceItems(labels, selected, (dialog, which) -> {
                int filter = READER_FILTERS[which];
                SharedPreferences preferences = getSharedPreferences("Settings", 0);
                String key = currentUnit == null ? READER_FILTER_KEY
                    : ReaderPreferenceKeys.imageFilter(currentUnit.workKey());
                preferences.edit().putInt(key, filter).apply();
                pageAdapter.setImageFilter(filter);
                dialog.dismiss();
            })
            .show();
    }

    private int readerImageFilter() {
        SharedPreferences preferences = getSharedPreferences("Settings", 0);
        String key = currentUnit == null ? READER_FILTER_KEY
            : ReaderPreferenceKeys.imageFilter(currentUnit.workKey());
        try {
            if (preferences.contains(key)) return com.theskyc.nreader.components.reader.ReaderImageFilter
                .sanitize(preferences.getInt(key, com.theskyc.nreader.components.reader.ReaderImageFilter.NONE));
            if (currentUnit != null && !SourceId.NHENTAI.equals(currentUnit.workKey().sourceId()))
                return com.theskyc.nreader.components.reader.ReaderImageFilter.NONE;
            return com.theskyc.nreader.components.reader.ReaderImageFilter.sanitize(preferences.getInt(
                READER_FILTER_KEY, com.theskyc.nreader.components.reader.ReaderImageFilter.NONE));
        } catch (ClassCastException invalidPreference) {
            return com.theskyc.nreader.components.reader.ReaderImageFilter.NONE;
        }
    }

    private interface PreferenceKeyFactory {
        String key(WorkKey workKey);
    }

    private int readerAdjustment(String globalKey, PreferenceKeyFactory keyFactory) {
        SharedPreferences preferences = getSharedPreferences("Settings", 0);
        String key = currentUnit == null ? globalKey : keyFactory.key(currentUnit.workKey());
        try {
            if (preferences.contains(key)) return com.theskyc.nreader.components.reader.ReaderImageFilter
                .sanitizeAdjustment(preferences.getInt(key, 0));
            if (currentUnit != null && !SourceId.NHENTAI.equals(currentUnit.workKey().sourceId())) return 0;
            return com.theskyc.nreader.components.reader.ReaderImageFilter
                .sanitizeAdjustment(preferences.getInt(globalKey, 0));
        } catch (ClassCastException invalidPreference) {
            return 0;
        }
    }

    private void showImageAdjustmentSettings() {
        SharedPreferences preferences = getSharedPreferences("Settings", 0);
        String[] keys = {READER_BRIGHTNESS_KEY, READER_CONTRAST_KEY, READER_SATURATION_KEY};
        PreferenceKeyFactory[] keyFactories = {ReaderPreferenceKeys::brightness,
            ReaderPreferenceKeys::contrast, ReaderPreferenceKeys::saturation};
        int[] values = {readerAdjustment(keys[0], keyFactories[0]),
            readerAdjustment(keys[1], keyFactories[1]), readerAdjustment(keys[2], keyFactories[2])};
        int[] labels = {R.string.reader_brightness, R.string.reader_contrast, R.string.reader_saturation};
        TextView[] valueLabels = new TextView[labels.length];
        Slider[] sliders = new Slider[labels.length];
        LinearLayout content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        int horizontalPadding = (int) (24 * getResources().getDisplayMetrics().density);
        content.setPadding(horizontalPadding, 0, horizontalPadding, 0);
        ScrollView scrollView = new ScrollView(this);
        scrollView.addView(content);
        for (int index = 0; index < labels.length; index++) {
            final int adjustmentIndex = index;
            TextView label = new TextView(this);
            valueLabels[index] = label;
            label.setText(getString(R.string.reader_setting_value, getString(labels[index]),
                getString(R.string.reader_adjustment_value, values[index])));
            content.addView(label);
            Slider slider = new Slider(this);
            sliders[index] = slider;
            slider.setValueFrom(-100);
            slider.setValueTo(100);
            slider.setStepSize(1);
            slider.setValue(values[index]);
            content.addView(slider);
            slider.addOnChangeListener((changedSlider, value, fromUser) -> {
                int adjustment = Math.round(value);
                values[adjustmentIndex] = adjustment;
                label.setText(getString(R.string.reader_setting_value, getString(labels[adjustmentIndex]),
                    getString(R.string.reader_adjustment_value, adjustment)));
                String key = currentUnit == null ? keys[adjustmentIndex]
                    : keyFactories[adjustmentIndex].key(currentUnit.workKey());
                preferences.edit().putInt(key, adjustment).apply();
                pageAdapter.setImageAdjustments(values[0], values[1], values[2]);
            });
        }
        AlertDialog dialog = new MaterialAlertDialogBuilder(this)
            .setTitle(R.string.reader_adjustments_title)
            .setView(scrollView)
            .setNeutralButton(R.string.reader_adjustments_reset, null)
            .setPositiveButton(android.R.string.ok, null)
            .create();
        dialog.show();
        dialog.getButton(AlertDialog.BUTTON_NEUTRAL).setOnClickListener(view -> {
                for (int index = 0; index < keys.length; index++) {
                    values[index] = 0;
                    sliders[index].setValue(0);
                    valueLabels[index].setText(getString(R.string.reader_setting_value,
                        getString(labels[index]), getString(R.string.reader_adjustment_value, 0)));
                    String key = currentUnit == null ? keys[index] : keyFactories[index].key(currentUnit.workKey());
                    preferences.edit().putInt(key, 0).apply();
                }
                pageAdapter.setImageAdjustments(0, 0, 0);
            });
    }

    private void showReaderBackgroundSettings() {
        int[] backgrounds = {READER_BACKGROUND_AUTO, READER_BACKGROUND_BLACK,
            READER_BACKGROUND_GRAY, READER_BACKGROUND_WHITE};
        CharSequence[] labels = {getString(R.string.reader_background_auto),
            getString(R.string.reader_background_black), getString(R.string.reader_background_gray),
            getString(R.string.reader_background_white)};
        int selected = readerBackground();
        new MaterialAlertDialogBuilder(this)
            .setTitle(R.string.reader_background_title)
            .setSingleChoiceItems(labels, selected, (dialog, which) -> {
                int background = backgrounds[which];
                String key = currentUnit == null ? READER_BACKGROUND_KEY
                    : ReaderPreferenceKeys.background(currentUnit.workKey());
                getSharedPreferences("Settings", 0).edit().putInt(key, background).apply();
                applyReaderBackground(background);
                dialog.dismiss();
            })
            .show();
    }

    private int readerBackground() {
        SharedPreferences preferences = getSharedPreferences("Settings", 0);
        String key = currentUnit == null ? READER_BACKGROUND_KEY
            : ReaderPreferenceKeys.background(currentUnit.workKey());
        try {
            if (preferences.contains(key)) return sanitizeReaderBackground(preferences.getInt(key, READER_BACKGROUND_AUTO));
            if (currentUnit != null && !SourceId.NHENTAI.equals(currentUnit.workKey().sourceId()))
                return READER_BACKGROUND_AUTO;
            return sanitizeReaderBackground(preferences.getInt(READER_BACKGROUND_KEY, READER_BACKGROUND_AUTO));
        } catch (ClassCastException invalidPreference) {
            return READER_BACKGROUND_AUTO;
        }
    }

    private static int sanitizeReaderBackground(int background) {
        return background >= READER_BACKGROUND_AUTO && background <= READER_BACKGROUND_WHITE
            ? background : READER_BACKGROUND_AUTO;
    }

    private void applyReaderBackground() {
        applyReaderBackground(readerBackground());
    }

    private void applyReaderBackground(int background) {
        int color = background == READER_BACKGROUND_BLACK ? android.R.color.black
            : background == READER_BACKGROUND_GRAY ? R.color.theme_reader_gray_background
            : background == READER_BACKGROUND_WHITE ? android.R.color.white
            : R.color.theme_reader_background;
        int resolved = getColor(color);
        pager.setBackgroundColor(resolved);
        stateView.setBackgroundColor(resolved);
    }

    private void showReaderScaleSettings() {
        int[] modes = {com.theskyc.nreader.components.reader.ReaderScaleMode.SMART,
            com.theskyc.nreader.components.reader.ReaderScaleMode.FIT_SCREEN,
            com.theskyc.nreader.components.reader.ReaderScaleMode.FIT_WIDTH,
            com.theskyc.nreader.components.reader.ReaderScaleMode.FIT_HEIGHT,
            com.theskyc.nreader.components.reader.ReaderScaleMode.ORIGINAL,
            com.theskyc.nreader.components.reader.ReaderScaleMode.FILL};
        CharSequence[] labels = {getString(R.string.reader_scale_smart),
            getString(R.string.reader_scale_screen), getString(R.string.reader_scale_width),
            getString(R.string.reader_scale_height), getString(R.string.reader_scale_original),
            getString(R.string.reader_scale_fill)};
        int currentMode = readerScaleMode();
        int selected = 0;
        for (int index = 0; index < modes.length; index++) {
            if (modes[index] == currentMode) selected = index;
        }
        new MaterialAlertDialogBuilder(this)
            .setTitle(R.string.reader_scale_title)
            .setSingleChoiceItems(labels, selected, (dialog, which) -> {
                int mode = modes[which];
                String key = currentUnit == null ? READER_SCALE_MODE_KEY
                    : ReaderPreferenceKeys.scaleMode(currentUnit.workKey());
                getSharedPreferences("Settings", 0).edit().putInt(key, mode).apply();
                pageAdapter.setScaleMode(mode);
                dialog.dismiss();
            })
            .show();
    }

    private int readerScaleMode() {
        SharedPreferences preferences = getSharedPreferences("Settings", 0);
        String key = currentUnit == null ? READER_SCALE_MODE_KEY
            : ReaderPreferenceKeys.scaleMode(currentUnit.workKey());
        try {
            if (preferences.contains(key)) return com.theskyc.nreader.components.reader.ReaderScaleMode
                .sanitize(preferences.getInt(key, com.theskyc.nreader.components.reader.ReaderScaleMode.SMART));
            if (currentUnit != null && !SourceId.NHENTAI.equals(currentUnit.workKey().sourceId()))
                return com.theskyc.nreader.components.reader.ReaderScaleMode.SMART;
            return com.theskyc.nreader.components.reader.ReaderScaleMode.sanitize(preferences.getInt(
                READER_SCALE_MODE_KEY, com.theskyc.nreader.components.reader.ReaderScaleMode.SMART));
        } catch (ClassCastException invalidPreference) {
            return com.theskyc.nreader.components.reader.ReaderScaleMode.SMART;
        }
    }

    private boolean hasPerWorkReaderTapAction() {
        return currentUnit != null;
    }

    private boolean isDefaultReaderTapAction() {
        return currentUnit == null;
    }

    @NonNull
    private String readerTapActionPreferenceKey() {
        return hasPerWorkReaderTapAction()
            ? ReaderPreferenceKeys.tapAction(currentUnit.workKey())
            : Global.READER_TAP_ACTION_KEY;
    }

    private void handlePageTap(float position) {
        int action = readerTapAction();
        boolean atEdge = position < 0.2f || position > 0.8f;
        if (action == READER_TAP_EDGE && atEdge) {
            boolean next = position > 0.8f;
            if (readerPagingOrientation() == READER_ORIENTATION_HORIZONTAL && !Global.useRtl()) next = !next;
            pager.setCurrentItem(Math.max(0, Math.min(pageAdapter.getItemCount() - 1,
                pager.getCurrentItem() + (next ? 1 : -1))), true);
        } else if (action != READER_TAP_NONE || controlsHidden && !atEdge) {
            toggleReaderControls();
        }
    }

    private int readerTapAction() {
        SharedPreferences preferences = getSharedPreferences("Settings", 0);
        String key = readerTapActionPreferenceKey();
        try {
            boolean nhentaiWork = currentUnit == null
                || SourceId.NHENTAI.equals(currentUnit.workKey().sourceId());
            if (nhentaiWork && !preferences.contains(key)
                && preferences.contains(Global.READER_TAP_ACTION_KEY))
                key = Global.READER_TAP_ACTION_KEY;
            if (!preferences.contains(key))
                return nhentaiWork && Global.isButtonChangePage() ? READER_TAP_EDGE : READER_TAP_CONTROLS;
            int value = preferences.getInt(key, READER_TAP_CONTROLS);
            return value >= READER_TAP_CONTROLS && value <= READER_TAP_NONE
                ? value : READER_TAP_CONTROLS;
        } catch (ClassCastException invalidPreference) {
            return READER_TAP_CONTROLS;
        }
    }

    private void openNextChapter() {
        if (unitIds == null || unitTitles == null || unitIndex + 1 >= unitIds.size()
            || unitIds.size() != unitTitles.size()) return;
        unitIndex++;
        currentUnit = UnitKey.nativeUnit(currentUnit.workKey(), unitIds.get(unitIndex));
        unitTitle = unitTitles.get(unitIndex);
        initialPage = null;
        toolbar.setTitle(unitTitle);
        resolveManifest();
    }

    private void openPreviousChapter() {
        if (unitIds == null || unitTitles == null || unitIndex <= 0
            || unitIds.size() != unitTitles.size()) return;
        unitIndex--;
        currentUnit = UnitKey.nativeUnit(currentUnit.workKey(), unitIds.get(unitIndex));
        unitTitle = unitTitles.get(unitIndex);
        initialPage = null;
        toolbar.setTitle(unitTitle);
        resolveManifest();
    }

}
