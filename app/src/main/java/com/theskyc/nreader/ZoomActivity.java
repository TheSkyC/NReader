// Modified for NReader by TheSkyC (2026); see NOTICE.
package com.theskyc.nreader;

import android.Manifest;
import android.annotation.SuppressLint;
import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.content.ActivityNotFoundException;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.content.pm.ActivityInfo;
import android.content.res.Configuration;
import android.net.ConnectivityManager;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.graphics.Rect;
import android.graphics.drawable.BitmapDrawable;
import android.graphics.drawable.Drawable;
import android.icu.text.MeasureFormat;
import android.icu.util.Measure;
import android.icu.util.MeasureUnit;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.view.KeyEvent;
import android.view.Menu;
import android.view.MenuItem;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewTreeObserver;
import android.view.WindowManager;
import android.widget.ScrollView;
import android.widget.RadioGroup;
import android.widget.TextView;
import android.widget.ImageButton;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.Toast;

import androidx.activity.OnBackPressedCallback;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.app.ActionBar;
import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.widget.Toolbar;
import androidx.core.content.FileProvider;
import androidx.core.content.ContextCompat;
import androidx.core.graphics.Insets;
import androidx.core.view.AccessibilityDelegateCompat;
import androidx.core.view.OneShotPreDrawListener;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.core.view.accessibility.AccessibilityNodeInfoCompat;
import androidx.core.widget.NestedScrollView;
import androidx.fragment.app.Fragment;
import androidx.recyclerview.widget.GridLayoutManager;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;
import androidx.viewpager2.adapter.FragmentStateAdapter;
import androidx.viewpager2.widget.ViewPager2;

import com.bumptech.glide.Priority;
import com.bumptech.glide.RequestManager;
import com.bumptech.glide.load.engine.DiskCacheStrategy;
import com.bumptech.glide.load.model.GlideUrl;
import com.bumptech.glide.load.model.LazyHeaders;
import com.bumptech.glide.request.FutureTarget;
import com.theskyc.nreader.adapters.ReaderPagePreviewAdapter;
import com.theskyc.nreader.adapters.ReaderBookmarkAdapter;
import com.theskyc.nreader.api.components.GenericGallery;
import com.theskyc.nreader.async.database.Queries;
import com.theskyc.nreader.async.database.ReaderPrefetchStatsStore;
import com.theskyc.nreader.async.database.ReadingProgress;
import com.theskyc.nreader.components.classes.ReadingPosition;
import com.theskyc.nreader.components.classes.ReaderBookmark;
import com.theskyc.nreader.components.activities.GeneralActivity;
import com.theskyc.nreader.components.GlideX;
import com.theskyc.nreader.components.reader.PagedReaderNavigation;
import com.theskyc.nreader.components.reader.PageActions;
import com.theskyc.nreader.components.reader.PageActionTarget;
import com.theskyc.nreader.components.reader.ReaderNavigation;
import com.theskyc.nreader.components.reader.ReaderBoundary;
import com.theskyc.nreader.components.reader.ReaderBoundaryFragment;
import com.theskyc.nreader.components.reader.ContinuousPageAdapter;
import com.theskyc.nreader.components.reader.ContinuousReaderNavigation;
import com.theskyc.nreader.components.reader.ContinuousReaderView;
import com.theskyc.nreader.components.reader.ContinuousZoomViewport;
import com.theskyc.nreader.components.reader.ReaderChoiceDialog;
import com.theskyc.nreader.components.reader.ReaderPageExport;
import com.theskyc.nreader.components.reader.ReaderPageRotations;
import com.theskyc.nreader.components.reader.ReaderStatusOverlayController;
import com.theskyc.nreader.components.reader.ReaderStatusPositionEditor;
import com.theskyc.nreader.components.reader.ReaderStatusSettings;
import com.theskyc.nreader.components.reader.ReaderStatusOverlayView;
import com.theskyc.nreader.components.reader.ReaderScaleMode;
import com.theskyc.nreader.components.reader.ReaderImageFilter;
import com.theskyc.nreader.components.reader.ReaderPrefetchPlan;
import com.theskyc.nreader.components.reader.ReaderPrefetchByteBudget;
import com.theskyc.nreader.components.reader.ReaderPrefetchQueue;
import com.theskyc.nreader.components.reader.ReaderCacheOrigin;
import com.theskyc.nreader.components.reader.ReaderPageLoadState;
import com.theskyc.nreader.components.reader.ReaderVisibleWaitTracker;
import com.theskyc.nreader.components.reader.ReaderTapZonePreview;
import com.theskyc.nreader.components.reader.ReaderTapZones;
import com.theskyc.nreader.components.reader.SpreadReaderNavigation;
import com.theskyc.nreader.components.views.ZoomFragment;
import com.theskyc.nreader.components.views.DoublePageFragment;
import com.theskyc.nreader.files.GalleryFolder;
import com.theskyc.nreader.settings.DefaultDialogs;
import com.theskyc.nreader.settings.Global;
import com.theskyc.nreader.utility.LogUtility;
import com.theskyc.nreader.utility.DebugImageMask;
import com.theskyc.nreader.utility.Utility;
import com.theskyc.nreader.utility.network.NetworkUtil;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.google.android.material.bottomsheet.BottomSheetBehavior;
import com.google.android.material.bottomsheet.BottomSheetDialog;
import com.google.android.material.button.MaterialButtonToggleGroup;
import com.google.android.material.materialswitch.MaterialSwitch;
import com.google.android.material.radiobutton.MaterialRadioButton;
import com.google.android.material.slider.Slider;

import java.io.File;
import java.io.IOException;
import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.Objects;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.IntConsumer;

public class ZoomActivity extends GeneralActivity {
    static final String TAP_ZONE_PREVIEW_SEEN_KEY = "reader_tap_zone_preview_seen";
    private static final String TAP_ZONE_PREVIEW_SCROLL = "tapZonePreviewScroll";
    private static final String READING_TAP_ZONE_PREVIEW = "readingTapZonePreview";
    private static final String TAP_ZONE_PREVIEW_INTRO = "tapZonePreviewIntro";

    private PageActions pageActions;
    private ReaderTapZonePreview tapZonePreview;
    @Nullable private ViewTreeObserver.OnPreDrawListener pendingTapZonePreview;
    @Nullable private Integer tapZoneSettingsScroll;
    private boolean tapZoneIntro;
    private int contentAccessibility;
    private int contentFocusability;
    private final OnBackPressedCallback tapZoneBack = new OnBackPressedCallback(false) {
        @Override
        public void handleOnBackPressed() {
            closeTapZonePreview();
        }
    };

    @Override
    protected boolean supportsFeedback() {
        return false;
    }

    @Override
    protected int getBlackThemeStyle() {
        return R.style.AppTheme_Material3_Black;
    }

    private final static int hideFlags = View.SYSTEM_UI_FLAG_LAYOUT_STABLE
        | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
        | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
        | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
        | View.SYSTEM_UI_FLAG_FULLSCREEN
        | View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY;
    private final static int showFlags = View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
        | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION | View.SYSTEM_UI_FLAG_LAYOUT_STABLE;
    private static final String LEGACY_VOLUME_SIDE_KEY = "volumeSide";
    private static final String REVERSE_VOLUME_PAGE_TURN_KEY = "reader_reverse_volume_page_turn";
    private static final String SCROLL_TYPE_KEY = "zoomScrollType";
    private static final String INSTANT_PAGE_TURN_KEY = "instant_page_turn";
    private static final int READER_SETTINGS_COMPACT_HEIGHT_DP = 480;
    private static final float READER_SETTINGS_HEIGHT_FRACTION = 0.8f;
    private static final String READER_OFFSET_STATE = "readerOffset";
    private static final String CONTINUOUS_MODE_KEY = "reader_continuous_vertical";
    private static final String READER_MODE_KEY_PREFIX = "reader_mode_";
    private static final String DOUBLE_PAGE_MODE_KEY = "reader_double_page";
    private static final String DOUBLE_PAGE_MODE_KEY_PREFIX = "reader_double_page_";
    private static final String SPREAD_MODE_KEY = "reader_spread_mode";
    private static final String SPREAD_MODE_KEY_PREFIX = "reader_spread_mode_";
    private static final int SPREAD_MODE_SINGLE = 0;
    private static final int SPREAD_MODE_DOUBLE = 1;
    private static final int SPREAD_MODE_AUTO = 2;
    private static final String PENDING_CONTINUOUS_SAVE = "pendingContinuousSave";
    private static final String PENDING_CONTINUOUS_SOURCE = "pendingContinuousSource";
    private static final String PENDING_SOURCE_IS_FILE = "pendingContinuousSourceIsFile";
    private static final String AUTO_SCROLL_SPEED_KEY = "reader_auto_scroll_speed";
    private static final String AUTO_SCROLL_SPEED_PIXELS_KEY = "reader_auto_scroll_speed_pixels";
    private static final String READER_CONTROLS_HIDDEN_STATE = "readerControlsHidden";
    private static final String READER_BACKGROUND_KEY = "reader_background";
    private static final String READER_BACKGROUND_KEY_PREFIX = "reader_background_";
    private static final String READER_SCALE_MODE_KEY = "reader_scale_mode";
    private static final String READER_SCALE_MODE_KEY_PREFIX = "reader_scale_mode_";
    private static final String READER_FILTER_KEY = "reader_filter";
    private static final String READER_FILTER_KEY_PREFIX = "reader_filter_";
    private static final String READER_AUTO_CROP_KEY = "reader_auto_crop";
    private static final String READER_AUTO_CROP_KEY_PREFIX = "reader_auto_crop_";
    private static final String READER_BRIGHTNESS_KEY = "reader_brightness";
    private static final String READER_BRIGHTNESS_KEY_PREFIX = "reader_brightness_";
    private static final String READER_CONTRAST_KEY = "reader_contrast";
    private static final String READER_CONTRAST_KEY_PREFIX = "reader_contrast_";
    private static final String READER_SATURATION_KEY = "reader_saturation";
    private static final String READER_SATURATION_KEY_PREFIX = "reader_saturation_";
    private static final String READER_ZOOM_SCALE_KEY = "reader_zoom_scale";
    private static final String READER_ZOOM_SCALE_KEY_PREFIX = "reader_zoom_scale_";
    private static final String READER_ORIENTATION_KEY = "reader_orientation";
    private static final String READER_ORIENTATION_KEY_PREFIX = "reader_orientation_";
    private static final String READER_TAP_ACTION_KEY_PREFIX = "reader_tap_action_";
    private static final int READER_ORIENTATION_SYSTEM = 0;
    private static final int READER_ORIENTATION_PORTRAIT = 1;
    private static final int READER_ORIENTATION_LANDSCAPE = 2;
    private static final int READER_TAP_CONTROLS = ReaderTapZones.READER_TAP_CONTROLS;
    private static final int READER_TAP_EDGE = ReaderTapZones.READER_TAP_EDGE;
    private static final int READER_TAP_NONE = ReaderTapZones.READER_TAP_NONE;
    private static final int READER_BACKGROUND_AUTO = 0;
    private static final int READER_BACKGROUND_BLACK = 1;
    private static final int READER_BACKGROUND_GRAY = 2;
    private static final int READER_BACKGROUND_WHITE = 3;
    private static final int READER_PRESET_DEFAULT = 0;
    private static final int READER_PRESET_NIGHT = 1;
    private static final int READER_PRESET_SCAN = 2;
    private static final int[] AUTO_SCROLL_SPEEDS = {120, 220, 360};
    private static final int STANDARD_AUTO_SCROLL_SPEED = 220;
    private static final ExecutorService PAGE_EXPORT_EXECUTOR = Executors.newSingleThreadExecutor();
    private static final ExecutorService READER_PREFETCH_EXECUTOR = Executors.newFixedThreadPool(
        ReaderPrefetchQueue.MAX_CONCURRENT, runnable -> {
            Thread thread = new Thread(runnable, "reader-prefetch");
            thread.setDaemon(true);
            return thread;
        });
    private GenericGallery gallery;
    private int actualPage = 0;
    private ReadingPosition initialPosition;
    private boolean initializingPager = true;
    private boolean isHidden = true;
    private ViewPager2 mViewPager;
    private ContinuousReaderView continuousReader;
    private ContinuousZoomViewport continuousZoomViewport;
    private boolean continuousMode;
    private boolean doublePageMode;
    private int spreadMode = SPREAD_MODE_SINGLE;
    private boolean switchingReaderMode;
    private ReaderNavigation readerNavigation;
    private final ReaderPageRotations continuousRotations = new ReaderPageRotations();
    private TextView pageManagerLabel;
    @Nullable private ReaderStatusOverlayController readerStatusOverlay;
    private int controlsAnimationGeneration;
    private Slider pageSlider;
    private Toolbar toolbar;
    private View view;
    private ImageButton autoScrollButton;
    private GalleryFolder directory;
    @ViewPager2.Orientation
    private int tmpScrollType;
    private boolean reverseVolumePageTurn;
    private int pendingContinuousSave = -1;
    @Nullable private Object pendingContinuousSource;
    @Nullable private Future<?> pageExportTask;
    private final Handler readerHandler = new Handler(Looper.getMainLooper());
    @Nullable private ConnectivityManager readerConnectivityManager;
    private final ConnectivityManager.NetworkCallback readerNetworkCallback = new ConnectivityManager.NetworkCallback() {
        @Override public void onAvailable(@NonNull Network network) { handleReaderNetworkChange(); }
        @Override public void onCapabilitiesChanged(@NonNull Network network,
                                                   @NonNull NetworkCapabilities capabilities) {
            handleReaderNetworkChange();
        }
        @Override public void onLost(@NonNull Network network) { handleReaderNetworkChange(); }
    };
    private final Runnable readerPrefetchPolicyRefresh = this::refreshReaderPrefetchPolicy;
    private final Runnable visibleWaitRefresh = this::updateVisibleWait;
    private boolean readerResumed;
    private long visibleWaitSamples;
    private long visibleWaitMillis;
    private int visibleWaitTarget = -1;
    private int visibleWaitMode = -1;
    private final ReaderVisibleWaitTracker visibleWaitTracker = new ReaderVisibleWaitTracker(this::accumulateVisibleWait);
    private Global.DataUsageType lastImagePolicy;
    private final java.util.function.Consumer<NetworkUtil.ConnectionType> imageNetworkObserver = this::onImageNetworkChanged;
    private boolean prefetchSuspendedForMemory;
    private boolean readerStorageLow;
    private boolean readerStorageReceiverRegistered;
    private final BroadcastReceiver readerStorageReceiver = new BroadcastReceiver() {
        @Override public void onReceive(Context context, Intent intent) {
            if (Intent.ACTION_DEVICE_STORAGE_LOW.equals(intent.getAction())) {
                readerStorageLow = true;
                if (prefetchQueue != null) prefetchQueue.cancelAll();
            } else if (Intent.ACTION_DEVICE_STORAGE_OK.equals(intent.getAction())) {
                readerStorageLow = false;
                refreshReaderPrefetchPolicy();
            }
        }
    };
    private boolean autoScrolling;
    @Nullable private AlertDialog completionDialog;
    private long autoScrollLastFrame;
    private float autoScrollRemainder;
    private int autoScrollSpeedIndex;
    @Nullable private ReaderPrefetchQueue prefetchQueue;
    private final ReaderPrefetchByteBudget prefetchByteBudget =
        new ReaderPrefetchByteBudget(ReaderPrefetchPlan.DEFAULT_BYTE_BUDGET);
    private int prefetchDirection = 1;
    private int readerScaleMode = ReaderScaleMode.SMART;
    private int readerFilterMode = ReaderImageFilter.NONE;
    private boolean readerAutoCrop;
    private int readerBrightness;
    private int readerContrast;
    private int readerSaturation;
    private float readerZoomScale;
    private int readerTapAction = READER_TAP_CONTROLS;
    private enum AutoScrollPageState { READY, WAITING, ERROR }

    private final Runnable autoScrollTask = new Runnable() {
        @Override
        public void run() {
            if (!autoScrolling || !continuousMode || continuousReader.getVisibility() != View.VISIBLE) return;
            AutoScrollPageState state = autoScrollPageState();
            if (state == AutoScrollPageState.ERROR) {
                stopAutoScroll();
                return;
            }
            if (state == AutoScrollPageState.WAITING) {
                autoScrollLastFrame = 0;
                autoScrollRemainder = 0f;
                readerHandler.postDelayed(this, 100);
                return;
            }
            long now = SystemClock.uptimeMillis();
            long elapsed = autoScrollLastFrame == 0 ? 16 : Math.min(100, Math.max(1, now - autoScrollLastFrame));
            autoScrollLastFrame = now;
            float pixels = AUTO_SCROLL_SPEEDS[autoScrollSpeedIndex] * elapsed / 1000f + autoScrollRemainder;
            int distance = (int) pixels;
            autoScrollRemainder = pixels - distance;
            ContinuousReaderNavigation navigation = (ContinuousReaderNavigation) readerNavigation;
            int remaining = navigation.forwardContentScrollRemaining();
            if (distance > 0 && remaining > 0) continuousReader.scrollBy(0, Math.min(distance, remaining));
            if (navigation.forwardContentScrollRemaining() == 0) {
                stopAutoScroll();
                return;
            }
            readerHandler.postDelayed(this, 16);
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        pageActions = new PageActions(this);
        lastImagePolicy = Global.getDownloadPolicy();
        if (savedInstanceState != null) {
            pendingContinuousSave = savedInstanceState.getInt(PENDING_CONTINUOUS_SAVE, -1);
            String source = savedInstanceState.getString(PENDING_CONTINUOUS_SOURCE);
            if (source != null) pendingContinuousSource = savedInstanceState.getBoolean(PENDING_SOURCE_IS_FILE)
                ? new File(source) : Uri.parse(source);
        }
        //Global.initActivity(this);
        SharedPreferences preferences = getSharedPreferences("Settings", 0);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            WindowManager.LayoutParams attributes = getWindow().getAttributes();
            attributes.layoutInDisplayCutoutMode =
                WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES;
            getWindow().setAttributes(attributes);
        }
        setContentView(R.layout.activity_zoom);

        //read arguments
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            gallery = getIntent().getParcelableExtra(getPackageName() + ".GALLERY", GenericGallery.class);
        } else {
            gallery = getIntent().getParcelableExtra(getPackageName() + ".GALLERY");
        }
        if (gallery == null || gallery.getPageCount() <= 0) {
            finish();
            return;
        }
        getOnBackPressedDispatcher().addCallback(this, tapZoneBack);
        continuousRotations.restore(savedInstanceState, gallery.getPageCount());
        int requestedPage = savedInstanceState == null
            ? getIntent().getIntExtra(getPackageName() + ".PAGE", 1)
            : savedInstanceState.getInt("readerPage", 1);
        float requestedOffset = savedInstanceState == null
            ? getIntent().getFloatExtra(getPackageName() + ".OFFSET", 0f)
            : savedInstanceState.getFloat(READER_OFFSET_STATE, 0f);
        initialPosition = new ReadingPosition(requestedPage, requestedOffset).clamp(gallery.getPageCount());
        final int page = initialPosition.page - 1;
        actualPage = page;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            directory = getIntent().getParcelableExtra(getPackageName() + ".DIRECTORY", GalleryFolder.class);
        } else {
            directory = getIntent().getParcelableExtra(getPackageName() + ".DIRECTORY");
        }
        if (directory == null && !getIntent().getBooleanExtra(getPackageName() + ".PREPARED_SOURCE", false))
            directory = gallery.getGalleryFolder();
        readerScaleMode = getReaderScaleMode(preferences);
        readerFilterMode = getReaderFilterMode(preferences);
        readerAutoCrop = getReaderAutoCrop(preferences);
        readerBrightness = getReaderAdjustment(preferences, READER_BRIGHTNESS_KEY, READER_BRIGHTNESS_KEY_PREFIX);
        readerContrast = getReaderAdjustment(preferences, READER_CONTRAST_KEY, READER_CONTRAST_KEY_PREFIX);
        readerSaturation = getReaderAdjustment(preferences, READER_SATURATION_KEY, READER_SATURATION_KEY_PREFIX);
        readerZoomScale = getReaderZoomScale(preferences);
        readerTapAction = getReaderTapAction(preferences);
        applyReaderOrientationLock(preferences);
        spreadMode = getSpreadMode(preferences);
        doublePageMode = isDoublePageEffective();
        //toolbar setup
        toolbar = findViewById(R.id.toolbar);
        setSupportActionBar(toolbar);
        ActionBar actionBar = Objects.requireNonNull(getSupportActionBar());
        actionBar.setDisplayHomeAsUpEnabled(true);
        actionBar.setDisplayShowTitleEnabled(true);
        setTitle(gallery.getTitle());

        isHidden = savedInstanceState == null || savedInstanceState.getBoolean(READER_CONTROLS_HIDDEN_STATE, true);
        applyVisibilityFlag();
        if (Global.isLockScreen())
            getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);


        //find views
        mViewPager = findViewById(R.id.container);
        continuousReader = findViewById(R.id.continuous_reader);
        continuousZoomViewport = (ContinuousZoomViewport) continuousReader;
        mViewPager.setAdapter(createPagedAdapter());
        readerNavigation = createPagedNavigation();
        int orientation;
        try {
            orientation = preferences.getInt(SCROLL_TYPE_KEY, ViewPager2.ORIENTATION_HORIZONTAL);
        } catch (ClassCastException exception) {
            orientation = ViewPager2.ORIENTATION_HORIZONTAL;
        }
        mViewPager.setOrientation(orientation == ViewPager2.ORIENTATION_VERTICAL
            ? ViewPager2.ORIENTATION_VERTICAL : ViewPager2.ORIENTATION_HORIZONTAL);
        updateReaderDirection();
        mViewPager.setOffscreenPageLimit(Global.getOffscreenLimit());
        pageManagerLabel = findViewById(R.id.pages);
        readerStatusOverlay = new ReaderStatusOverlayController(this,
            (ReaderStatusOverlayView) findViewById(R.id.reader_status_overlay));
        pageSlider = findViewById(R.id.page_slider);
        view = findViewById(R.id.view);
        renderReaderControls(false);
        autoScrollButton = findViewById(R.id.reader_auto_scroll);
        autoScrollSpeedIndex = readAutoScrollSpeed(preferences);
        autoScrollButton.setOnClickListener(v -> toggleAutoScroll());
        autoScrollButton.setOnLongClickListener(v -> {
            showAutoScrollSpeedDialog();
            return true;
        });
        autoScrollButton.setVisibility(View.GONE);
        continuousZoomViewport.setOnManualGestureListener(this::stopAutoScroll);
        applyReaderBackground();

        //initial setup for views
        ViewCompat.requestApplyInsets(getWindow().getDecorView());
        mViewPager.setKeepScreenOn(Global.isLockScreen());
        continuousReader.setKeepScreenOn(Global.isLockScreen());
        findViewById(R.id.prev).setOnClickListener(v -> changeClosePage(false));
        findViewById(R.id.next).setOnClickListener(v -> changeClosePage(true));
        View previewButton = findViewById(R.id.reader_page_preview);
        previewButton.setVisibility(View.VISIBLE);
        previewButton.setOnClickListener(v -> showPagePreview());
        View settingsButton = findViewById(R.id.reader_settings);
        settingsButton.setVisibility(View.VISIBLE);
        settingsButton.setOnClickListener(v -> showReaderSettings());
        pageSlider.setValueTo(Math.max(1, gallery.getPageCount() - 1));
        pageSlider.setEnabled(gallery.getPageCount() > 1);
        pageSlider.setLabelFormatter(value -> getString(R.string.display_integer, Math.round(value) + 1));
        if (Global.useRtl()) {
            pageSlider.setRotationY(180);
            mViewPager.setLayoutDirection(ViewPager2.LAYOUT_DIRECTION_RTL);
        }

        //Adding listeners
        mViewPager.registerOnPageChangeCallback(new ViewPager2.OnPageChangeCallback() {
            @Override
            public void onPageScrollStateChanged(int state) {
                if (state == ViewPager2.SCROLL_STATE_DRAGGING) dismissTapZonePreviewForNavigation();
            }

            @Override
            public void onPageSelected(int newPage) {
                if (continuousMode || switchingReaderMode) return;
                if (currentPagedBoundary() != null) {
                    visibleWaitTracker.cancel();
                    visibleWaitTarget = -1;
                    updateReaderCacheStatusMenu();
                    invalidateOptionsMenu();
                    return;
                }
                int oldPage = actualPage;
                actualPage = readerNavigation.currentPage();
                beginVisibleWait();
                if (!initializingPager && initialPosition.page != actualPage + 1) {
                    initialPosition = new ReadingPosition(actualPage + 1, 0f);
                }
                LogUtility.d("Page selected: " + actualPage + " from page " + oldPage);
                setPageText(actualPage + 1);
                pageSlider.setValue(actualPage);
                invalidateOptionsMenu();
                clearFarRequests(oldPage, actualPage);
                makeNearRequests(actualPage);
                if (!initializingPager) savePosition();
                updateReaderPrefetch(oldPage, actualPage);
            }
        });
        pageManagerLabel.setOnClickListener(v -> {
            stopAutoScroll();
            DefaultDialogs.pageChangerDialog(new DefaultDialogs.Builder(this)
                .setActual(actualPage + 1)
                .setMin(1)
                .setMax(gallery.getPageCount())
                .setTitle(R.string.change_page)
                .setDrawable(R.drawable.ic_find_in_page)
                .setDialogs(new DefaultDialogs.CustomDialogResults() {
                    @Override
                    public void positive(int actual) {
                        changePage(actual - 1);
                    }
                }));
        });
        pageManagerLabel.setFocusable(true);
        ViewCompat.setAccessibilityDelegate(pageManagerLabel, new AccessibilityDelegateCompat() {
            @Override
            public void onInitializeAccessibilityNodeInfo(@NonNull View host,
                                                           @NonNull AccessibilityNodeInfoCompat info) {
                super.onInitializeAccessibilityNodeInfo(host, info);
                info.setClassName(Button.class.getName());
            }
        });
        ViewCompat.replaceAccessibilityAction(pageManagerLabel,
            AccessibilityNodeInfoCompat.AccessibilityActionCompat.ACTION_CLICK,
            getString(R.string.change_page), null);
        pageSlider.addOnChangeListener((slider, value, fromUser) -> {
            if (fromUser) setPagePreviewText(Math.round(value) + 1);
        });
        pageSlider.addOnSliderTouchListener(new Slider.OnSliderTouchListener() {
            @Override
            public void onStartTrackingTouch(@NonNull Slider slider) {
                stopAutoScroll();
            }

            @Override
            public void onStopTrackingTouch(@NonNull Slider slider) {
                changePage(Math.round(slider.getValue()));
            }
        });


        readerNavigation.goToPage(page, false);
        initializingPager = false;
        setPageText(page + 1);
        pageSlider.setValue(page);
        boolean continuous = isContinuousModeEnabled(preferences);
        reverseVolumePageTurn = getReverseVolumePageTurn(preferences, continuous);
        if (continuous) setContinuousMode(true, page);
        else {
            prefetchQueue = createPrefetchQueue();
            makeNearRequests(actualPage);
            updateReaderPrefetch(actualPage, actualPage);
        }
        if (savedInstanceState != null && (savedInstanceState.containsKey(TAP_ZONE_PREVIEW_SCROLL)
            || savedInstanceState.getBoolean(READING_TAP_ZONE_PREVIEW))) {
            Integer scroll = savedInstanceState.containsKey(TAP_ZONE_PREVIEW_SCROLL)
                ? savedInstanceState.getInt(TAP_ZONE_PREVIEW_SCROLL) : null;
            mViewPager.post(() -> {
                if (!isFinishing() && !isDestroyed())
                    showTapZonePreview(scroll, savedInstanceState.getBoolean(TAP_ZONE_PREVIEW_INTRO));
            });
        } else if (!preferences.getBoolean(TAP_ZONE_PREVIEW_SEEN_KEY, false)) {
            showReadingTapZonePreviewWhenReady(true);
        }
    }

    private FragmentStateAdapter createPagedAdapter() {
        return doublePageMode ? new DoublePagePagerAdapter(this) : new SectionsPagerAdapter(this);
    }

    private ReaderNavigation createPagedNavigation() {
        return doublePageMode ? new SpreadReaderNavigation(mViewPager, gallery.getPageCount())
            : new PagedReaderNavigation(mViewPager);
    }

    @Nullable
    private ReaderBoundary currentPagedBoundary() {
        if (continuousMode || mViewPager == null || !(mViewPager.getAdapter() instanceof ReaderPagerAdapter)) return null;
        ReaderPagerAdapter adapter = (ReaderPagerAdapter) mViewPager.getAdapter();
        return ReaderBoundary.atPosition(mViewPager.getCurrentItem(), adapter.contentCount());
    }

    private void setContinuousMode(boolean enabled) {
        if (enabled && !continuousMode)
            initialPosition = new ReadingPosition(readerNavigation.currentPage() + 1, 0f);
        setContinuousMode(enabled, readerNavigation.currentPage());
    }

    private void setContinuousMode(boolean enabled, int page) {
        if (continuousMode == enabled) return;
        switchingReaderMode = true;
        continuousMode = enabled;
        if (enabled && prefetchQueue != null) prefetchQueue.cancelAll();
        stopAutoScroll();
        continuousZoomViewport.resetZoom();
        if (enabled) {
            mViewPager.setAdapter(null);
            LinearLayoutManager layout = continuousReader.createLayoutManager();
            continuousReader.setLayoutManager(layout);
            ContinuousPageAdapter adapter = new ContinuousPageAdapter(gallery, directory, (ignored, horizontalPosition) -> {
                if (!autoScrolling) handleReaderPageTap(null, horizontalPosition);
            }, continuousRotations,
                readerFilterMode, readerAutoCrop, readerBrightness, readerContrast, readerSaturation);
            continuousZoomViewport.setOnEmptySpaceTapListener(horizontalPosition -> handleReaderPageTap(null, horizontalPosition));
            adapter.setTilesActive(getLifecycle().getCurrentState().isAtLeast(androidx.lifecycle.Lifecycle.State.STARTED));
            adapter.setOnPageDoubleTapListener((ignored, x, y) -> continuousZoomViewport.toggleDoubleTapZoom(x, y));
            adapter.setOnAccessibilityToggleControls(this::toggleReaderControls);
            adapter.setOnPageLongPress(this::showPageActions);
            adapter.setOnPageLoadInvalidated(this::onReaderPageLoadInvalidated);
            adapter.setOnPageLoadChanged(() -> {
                updateReaderCacheStatusMenu();
                beginVisibleWait();
                updateVisibleWait();
            });
            continuousReader.setAdapter(adapter);
            readerNavigation = new ContinuousReaderNavigation(continuousReader, layout, page, this::onContinuousPageChanged);
            continuousReader.addOnScrollListener(new RecyclerView.OnScrollListener() {
                @Override
                public void onScrollStateChanged(@NonNull RecyclerView recyclerView, int newState) {
                    if (newState == RecyclerView.SCROLL_STATE_DRAGGING) dismissTapZonePreviewForNavigation();
                    if (readerStatusOverlay == null) return;
                    if (newState == RecyclerView.SCROLL_STATE_IDLE)
                        readerStatusOverlay.onInteractionEnded();
                    else readerStatusOverlay.onInteractionStarted();
                }

                @Override
                public void onScrolled(@NonNull RecyclerView recyclerView, int dx, int dy) {
                    beginVisibleWait();
                    if (readerStatusOverlay != null) readerStatusOverlay.onReaderActivity();
                }
            });
            adapter.setImageTransition(((ContinuousReaderNavigation) readerNavigation)::changeImageKeepingPosition,
                ((ContinuousReaderNavigation) readerNavigation)::cancelImageTransition);
            mViewPager.setVisibility(View.GONE);
            continuousZoomViewport.setVisibility(View.VISIBLE);
            continuousReader.setVisibility(View.VISIBLE);
            autoScrollButton.setVisibility(View.VISIBLE);
            ((ContinuousReaderNavigation) readerNavigation).goToPosition(initialPosition);
        } else {
            ((ContinuousReaderNavigation) readerNavigation).dispose();
            initialPosition = new ReadingPosition(page + 1, 0f);
            continuousZoomViewport.setVisibility(View.GONE);
            continuousReader.setVisibility(View.GONE);
            autoScrollButton.setVisibility(View.GONE);
            continuousReader.setAdapter(null);
            continuousReader.clearOnScrollListeners();
            mViewPager.setAdapter(createPagedAdapter());
            readerNavigation = createPagedNavigation();
            mViewPager.setVisibility(View.VISIBLE);
            readerNavigation.goToPage(page, false);
            if (prefetchQueue == null) prefetchQueue = createPrefetchQueue();
        }
        actualPage = page;
        setPageText(page + 1);
        pageSlider.setValue(page);
        switchingReaderMode = false;
        beginVisibleWait();
        if (!continuousMode && prefetchQueue != null) {
            makeNearRequests(page);
            updateReaderPrefetch(page, page);
        }
        getSharedPreferences("Settings", 0).edit().putBoolean(readerModePreferenceKey(), enabled).apply();
    }

    private void setDoublePageMode(boolean enabled) {
        setSpreadMode(enabled ? SPREAD_MODE_DOUBLE : SPREAD_MODE_SINGLE);
    }

    private void setSpreadMode(int mode) {
        if (continuousMode) setContinuousMode(false);
        spreadMode = mode < SPREAD_MODE_SINGLE || mode > SPREAD_MODE_AUTO ? SPREAD_MODE_SINGLE : mode;
        boolean enabled = isDoublePageEffective();
        if (doublePageMode == enabled) {
            getSharedPreferences("Settings", 0).edit().putInt(spreadModePreferenceKey(), spreadMode).apply();
            return;
        }
        applyDoublePageMode(enabled);
        getSharedPreferences("Settings", 0).edit().putInt(spreadModePreferenceKey(), spreadMode).apply();
    }

    private void applyDoublePageMode(boolean enabled) {
        if (doublePageMode == enabled) return;
        switchingReaderMode = true;
        int page = readerNavigation.currentPage();
        doublePageMode = enabled;
        mViewPager.setAdapter(createPagedAdapter());
        readerNavigation = createPagedNavigation();
        readerNavigation.goToPage(page, false);
        actualPage = readerNavigation.currentPage();
        initialPosition = new ReadingPosition(actualPage + 1, 0f);
        mViewPager.setVisibility(View.VISIBLE);
        setPageText(actualPage + 1);
        pageSlider.setValue(actualPage);
        switchingReaderMode = false;
        beginVisibleWait();
        makeNearRequests(actualPage);
        if (prefetchQueue != null) updateReaderPrefetch(actualPage, actualPage);
    }

    private boolean isContinuousModeEnabled(@NonNull SharedPreferences preferences) {
        String key = readerModePreferenceKey();
        if (preferences.contains(key)) {
            try {
                return preferences.getBoolean(key, false);
            } catch (ClassCastException exception) {
                return false;
            }
        }
        try {
            return preferences.getBoolean(CONTINUOUS_MODE_KEY, false);
        } catch (ClassCastException exception) {
            return false;
        }
    }

    private int getSpreadMode(@NonNull SharedPreferences preferences) {
        String key = spreadModePreferenceKey();
        if (preferences.contains(key)) {
            try {
                int value = preferences.getInt(key, SPREAD_MODE_SINGLE);
                return value >= SPREAD_MODE_SINGLE && value <= SPREAD_MODE_AUTO ? value : SPREAD_MODE_SINGLE;
            } catch (ClassCastException exception) {
                return SPREAD_MODE_SINGLE;
            }
        }
        String legacyKey = doublePagePreferenceKey();
        if (preferences.contains(legacyKey)) {
            try {
                return preferences.getBoolean(legacyKey, false) ? SPREAD_MODE_DOUBLE : SPREAD_MODE_SINGLE;
            } catch (ClassCastException exception) {
                return SPREAD_MODE_SINGLE;
            }
        }
        return SPREAD_MODE_SINGLE;
    }

    private boolean isDoublePageEffective() {
        return spreadMode == SPREAD_MODE_DOUBLE
            || (spreadMode == SPREAD_MODE_AUTO
                && getResources().getConfiguration().orientation == Configuration.ORIENTATION_LANDSCAPE);
    }

    @NonNull
    private String spreadModePreferenceKey() {
        return gallery != null && gallery.getId() > 0
            ? SPREAD_MODE_KEY_PREFIX + gallery.getId() : SPREAD_MODE_KEY;
    }

    @NonNull
    private String doublePagePreferenceKey() {
        return gallery != null && gallery.getId() > 0
            ? DOUBLE_PAGE_MODE_KEY_PREFIX + gallery.getId() : DOUBLE_PAGE_MODE_KEY;
    }

    @NonNull
    private String readerModePreferenceKey() {
        return gallery != null && gallery.getId() > 0
            ? READER_MODE_KEY_PREFIX + gallery.getId() : CONTINUOUS_MODE_KEY;
    }

    private void onContinuousPageChanged(int page) {
        if (!continuousMode) return;
        actualPage = page;
        beginVisibleWait();
        setPageText(page + 1);
        pageSlider.setValue(page);
        updateReaderCacheStatusMenu();
        invalidateOptionsMenu();
        if (!switchingReaderMode) savePosition();
    }

    public void onReaderPageTap(ZoomFragment source, float horizontalPosition) {
        if (!isCurrentPagedFragment(source)) return;
        handleReaderPageTap(source, horizontalPosition);
    }

    private boolean isCurrentPagedFragment(@NonNull ZoomFragment source) {
        if (continuousMode || currentPagedBoundary() != null) return false;
        if (!doublePageMode) return source == getActualFragment();
        int spread = SpreadReaderNavigation.spreadForPage(readerNavigation.currentPage(), gallery.getPageCount());
        int page = source.getPageIndex();
        return page == SpreadReaderNavigation.firstPageForSpread(spread, gallery.getPageCount())
            || page == SpreadReaderNavigation.secondPageForSpread(spread, gallery.getPageCount());
    }

    public void onDeferredReaderPageResumed(@NonNull ZoomFragment source) {
        if (!switchingReaderMode && readerNavigation != null && isCurrentPagedFragment(source)
            && getActualFragment(source.getPageIndex()) == source) {
            source.loadImage(Priority.IMMEDIATE);
        }
    }

    private void handleReaderPageTap(@Nullable ZoomFragment source, float horizontalPosition) {
        ReaderTapZones.Action action = ReaderTapZones.actionAt(effectiveReaderTapAction(),
            isHidden || tapZonePreview != null, autoScrolling, !continuousMode && Global.useRtl(), horizontalPosition);
        if (tapZonePreview != null) {
            if (action != ReaderTapZones.Action.PREVIOUS && action != ReaderTapZones.Action.NEXT) {
                closeTapZonePreview();
                return;
            }
            dismissTapZonePreviewForNavigation();
        }
        if (source != null && doublePageMode) {
            SpreadReaderNavigation spread = (SpreadReaderNavigation) readerNavigation;
            spread.selectPage(source.getPageIndex());
            actualPage = readerNavigation.currentPage();
            setPageText(actualPage + 1);
            pageSlider.setValue(actualPage);
            invalidateOptionsMenu();
        }
        switch (action) {
            case PREVIOUS:
                changeLogicalPage(false);
                break;
            case CONTROLS:
                toggleReaderControls();
                break;
            case NEXT:
                changeLogicalPage(true);
                break;
            case NONE:
                break;
        }
    }

    public boolean onReaderAccessibilityToggleControls(@NonNull ZoomFragment source) {
        if (!isCurrentPagedFragment(source)) return false;
        toggleReaderControls();
        return true;
    }

    public void toggleReaderControls() {
        setReaderControlsHidden(!isHidden);
    }

    private void setReaderControlsHidden(boolean hidden) {
        if (isHidden == hidden) return;
        isHidden = hidden;
        applyVisibilityFlag();
        renderReaderControls(true);
    }

    private int effectiveReaderTapAction() {
        return getReaderTapAction(getSharedPreferences("Settings", 0));
    }

    public boolean isVerticalPageTurn() {
        return mViewPager != null && mViewPager.getOrientation() == ViewPager2.ORIENTATION_VERTICAL;
    }

    private void updateReaderDirection() {
        for (Fragment fragment : getSupportFragmentManager().getFragments()) {
            if (fragment instanceof ZoomFragment) {
                ((ZoomFragment) fragment).setVerticalPageTurn(isVerticalPageTurn());
            } else if (fragment instanceof DoublePageFragment) {
                DoublePageFragment spread = (DoublePageFragment) fragment;
                ZoomFragment first = spread.pageFragment(spread.firstPage());
                if (first != null) first.setVerticalPageTurn(isVerticalPageTurn());
                if (spread.secondPage() >= 0) {
                    ZoomFragment second = spread.pageFragment(spread.secondPage());
                    if (second != null) second.setVerticalPageTurn(isVerticalPageTurn());
                }
            }
        }
    }

    private void savePosition() {
        if (gallery != null && readerNavigation != null && initialPosition != null) {
            ReadingPosition position = currentPosition();
            if (position != null) {
                initialPosition = position;
                ReadingProgress.save(gallery.getId(), position);
            }
        }
    }

    @Nullable
    private ReadingPosition currentPosition() {
        if (continuousMode) return ((ContinuousReaderNavigation) readerNavigation).currentPosition();
        int page = readerNavigation.currentPage() + 1;
        return initialPosition.page == page ? initialPosition : new ReadingPosition(page, 0f);
    }

    @Override
    @SuppressLint("UnspecifiedRegisterReceiverFlag")
    protected void onStart() {
        super.onStart();
        NetworkUtil.observe(imageNetworkObserver);
        onImageNetworkChanged(NetworkUtil.getType());
        setContinuousTilesActive(true);
        IntentFilter storageFilter = new IntentFilter(Intent.ACTION_DEVICE_STORAGE_LOW);
        storageFilter.addAction(Intent.ACTION_DEVICE_STORAGE_OK);
        try {
            Intent sticky = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU
                ? ContextCompat.registerReceiver(this, readerStorageReceiver, storageFilter,
                    ContextCompat.RECEIVER_NOT_EXPORTED)
                : registerReceiver(readerStorageReceiver, storageFilter);
            readerStorageReceiverRegistered = true;
            readerStorageLow = sticky != null && Intent.ACTION_DEVICE_STORAGE_LOW.equals(sticky.getAction());
        } catch (RuntimeException error) {
            readerStorageLow = true;
            LogUtility.w("Unable to observe storage pressure for reader prefetch", error);
        }
        ConnectivityManager manager = (ConnectivityManager) getSystemService(Context.CONNECTIVITY_SERVICE);
        if (manager != null && readerConnectivityManager == null) {
            try {
                manager.registerDefaultNetworkCallback(readerNetworkCallback);
                readerConnectivityManager = manager;
            } catch (SecurityException error) {
                LogUtility.w("Unable to observe network changes for reader prefetch", error);
            }
        }
    }

    @Override
    protected void onStop() {
        NetworkUtil.removeObserver(imageNetworkObserver);
        setContinuousTilesActive(false);
        if (readerStorageReceiverRegistered) {
            unregisterReceiver(readerStorageReceiver);
            readerStorageReceiverRegistered = false;
        }
        if (readerConnectivityManager != null) {
            try {
                readerConnectivityManager.unregisterNetworkCallback(readerNetworkCallback);
            } catch (IllegalArgumentException error) {
                LogUtility.w("Unable to unregister reader network callback", error);
            }
            readerConnectivityManager = null;
        }
        readerHandler.removeCallbacks(readerPrefetchPolicyRefresh);
        if (prefetchQueue != null) prefetchQueue.cancelAll();
        super.onStop();
    }

    private void onImageNetworkChanged(NetworkUtil.ConnectionType type) {
        Global.DataUsageType currentPolicy = Global.getDownloadPolicy(type);
        Global.DataUsageType previousPolicy = lastImagePolicy;
        lastImagePolicy = currentPolicy;
        if (previousPolicy != Global.DataUsageType.NONE || currentPolicy == Global.DataUsageType.NONE
            || Global.getDownloadPolicy() == Global.DataUsageType.NONE || readerNavigation == null) return;
        if (continuousMode) {
            ContinuousPageAdapter adapter = continuousReader.getPageAdapter();
            if (adapter != null) adapter.retryAttachedCacheOnlyRequests();
        } else {
            int[] range = visiblePageRange(readerNavigation.currentPage());
            for (int page = range[0]; page <= range[1]; page++) {
                ZoomFragment fragment = getActualFragment(page);
                if (fragment != null) fragment.retryCacheOnlyRequest();
            }
        }
    }

    @Override
    public void onTrimMemory(int level) {
        super.onTrimMemory(level);
        if (level >= android.content.ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW) {
            setContinuousTilesActive(false);
            prefetchSuspendedForMemory = true;
            if (prefetchQueue != null) prefetchQueue.cancelAll();
        }
    }

    @Override
    public void onLowMemory() {
        super.onLowMemory();
        setContinuousTilesActive(false);
        prefetchSuspendedForMemory = true;
        if (prefetchQueue != null) prefetchQueue.cancelAll();
    }

    private void scheduleReaderPrefetchPolicyRefresh() {
        readerHandler.removeCallbacks(readerPrefetchPolicyRefresh);
        readerHandler.postDelayed(readerPrefetchPolicyRefresh, 500);
    }

    private void refreshReaderPrefetchPolicy() {
        if (prefetchQueue != null && !continuousMode && !isFinishing() && !isDestroyed())
            updateReaderPrefetch(actualPage, actualPage);
    }

    private void handleReaderNetworkChange() {
        readerHandler.post(() -> {
            if (readerConnectivityManager == null) return;
            if (prefetchQueue != null) prefetchQueue.cancelAll();
            scheduleReaderPrefetchPolicyRefresh();
        });
    }

    private void setContinuousTilesActive(boolean active) {
        ContinuousPageAdapter adapter = continuousReader == null ? null : continuousReader.getPageAdapter();
        if (adapter != null) adapter.setTilesActive(active);
    }

    @Override
    protected void onPause() {
        readerResumed = false;
        visibleWaitTracker.cancel();
        visibleWaitTarget = -1;
        readerHandler.removeCallbacks(visibleWaitRefresh);
        flushVisibleWaitStats();
        readerHandler.removeCallbacks(readerPrefetchPolicyRefresh);
        stopAutoScroll();
        if (prefetchQueue != null) prefetchQueue.cancelAll();
        savePosition();
        if (readerStatusOverlay != null) readerStatusOverlay.onPause();
        super.onPause();
    }

    @Override
    protected void onResume() {
        super.onResume();
        com.theskyc.nreader.components.GalleryOpenGate.release();
        readerResumed = true;
        beginVisibleWait();
        prefetchSuspendedForMemory = false;
        if (readerStatusOverlay != null) readerStatusOverlay.onResume();
        if (prefetchQueue != null) updateReaderPrefetch(actualPage, actualPage);
    }

    @Override
    protected void onSaveInstanceState(@NonNull Bundle state) {
        continuousRotations.save(state);
        if (tapZonePreview != null) {
            if (tapZoneSettingsScroll == null) state.putBoolean(READING_TAP_ZONE_PREVIEW, true);
            else state.putInt(TAP_ZONE_PREVIEW_SCROLL, tapZoneSettingsScroll);
            state.putBoolean(TAP_ZONE_PREVIEW_INTRO, tapZoneIntro);
        }
        state.putBoolean(READER_CONTROLS_HIDDEN_STATE, isHidden);
        state.putInt(PENDING_CONTINUOUS_SAVE, pendingContinuousSave);
        if (pendingContinuousSource != null) state.putString(PENDING_CONTINUOUS_SOURCE, pendingContinuousSource.toString());
        state.putBoolean(PENDING_SOURCE_IS_FILE, pendingContinuousSource instanceof File);
        if (readerNavigation != null) {
            ReadingPosition position = currentPosition();
            if (position == null) position = initialPosition;
            state.putInt("readerPage", position.page);
            state.putFloat(READER_OFFSET_STATE, position.offset);
        }
        savePosition();
        super.onSaveInstanceState(state);
    }

    @Override
    protected void onDestroy() {
        stopAutoScroll();
        if (readerNavigation instanceof ContinuousReaderNavigation)
            ((ContinuousReaderNavigation) readerNavigation).dispose();
        if (prefetchQueue != null) prefetchQueue.cancelAll();
        long prefetchedBytes = prefetchByteBudget.consumedBytes();
        long cancelledPrefetchRequests = prefetchQueue == null ? 0 : prefetchQueue.cancelledCount();
        Context application = getApplicationContext();
        flushVisibleWaitStats();
        recordReaderPrefetchStats(application, prefetchedBytes, cancelledPrefetchRequests);
        prefetchByteBudget.closeAndNotify(finalBytes -> {
            long unrecordedBytes = finalBytes - prefetchedBytes;
            if (unrecordedBytes > 0) recordReaderPrefetchStats(application, unrecordedBytes, 0);
        });
        continuousZoomViewport.setOnManualGestureListener(null);
        if (pageExportTask != null) pageExportTask.cancel(true);
        if (readerStatusOverlay != null) readerStatusOverlay.close();
        super.onDestroy();
    }

    private void recordReaderPrefetchStats(Context application, long bytes, long cancelledRequests) {
        if (bytes <= 0 && cancelledRequests <= 0) return;
        ReaderPrefetchStatsStore.executeIo(() -> {
            try (ReaderPrefetchStatsStore store = ReaderPrefetchStatsStore.open(application)) {
                store.recordSession(bytes, cancelledRequests);
            } catch (RuntimeException error) {
                LogUtility.w("Unable to save reader prefetch metrics", error);
            }
        });
    }

    @Override
    public void onWindowFocusChanged(boolean hasFocus) {
        super.onWindowFocusChanged(hasFocus);
        if (readerStatusOverlay != null) readerStatusOverlay.setModalVisible(!hasFocus || tapZonePreview != null);
        if (hasFocus && pendingTapZonePreview != null) findViewById(R.id.reader_window).invalidate();
    }

    private void setPageText(int page) {
        pageManagerLabel.setText(getString(R.string.page_format, page, gallery.getPageCount()));
        if (readerStatusOverlay != null) readerStatusOverlay.setProgress(page, gallery.getPageCount());
        updateReaderCacheStatusMenu();
    }

    private void setPagePreviewText(int page) {
        pageManagerLabel.setText(getString(R.string.page_format, page, gallery.getPageCount()));
    }

    @Override
    public boolean dispatchTouchEvent(MotionEvent event) {
        if (tapZonePreview == null && readerStatusOverlay != null && isReaderViewportTouch(event)) {
            if (event.getActionMasked() == MotionEvent.ACTION_DOWN
                || event.getActionMasked() == MotionEvent.ACTION_POINTER_DOWN) {
                readerStatusOverlay.onInteractionStarted();
            } else if (event.getActionMasked() == MotionEvent.ACTION_UP
                || event.getActionMasked() == MotionEvent.ACTION_CANCEL) {
                readerStatusOverlay.onInteractionEnded();
            }
        }
        return super.dispatchTouchEvent(event);
    }

    private boolean isReaderViewportTouch(@NonNull MotionEvent event) {
        View viewport = continuousMode ? continuousReader : mViewPager;
        if (viewport == null || viewport.getVisibility() != View.VISIBLE) return false;
        int[] location = new int[2];
        viewport.getLocationOnScreen(location);
        int x = Math.round(event.getRawX());
        int y = Math.round(event.getRawY());
        if (!new Rect(location[0], location[1], location[0] + viewport.getWidth(),
            location[1] + viewport.getHeight()).contains(x, y)) return false;
        if (!isHidden && (isPointInside(R.id.reader_toolbar_container, x, y)
            || isPointInside(R.id.master_layout, x, y))) return false;
        return true;
    }

    private boolean isPointInside(int viewId, int x, int y) {
        View target = findViewById(viewId);
        if (target == null || target.getVisibility() != View.VISIBLE) return false;
        int[] location = new int[2];
        target.getLocationOnScreen(location);
        return new Rect(location[0], location[1], location[0] + target.getWidth(),
            location[1] + target.getHeight()).contains(x, y);
    }


    @Override
    public boolean dispatchKeyEvent(KeyEvent event) {
        int keyCode = event.getKeyCode();
        if (continuousMode && tapZonePreview == null
            && (keyCode == KeyEvent.KEYCODE_PAGE_UP || keyCode == KeyEvent.KEYCODE_PAGE_DOWN)) {
            // RecyclerView handles these keys as viewport scrolls before Activity.onKeyDown.
            if (event.getAction() == KeyEvent.ACTION_DOWN) return handleExternalReaderKey(keyCode, event);
            if (event.getAction() == KeyEvent.ACTION_UP) return true;
        }
        return super.dispatchKeyEvent(event);
    }

    @Override
    public boolean onKeyUp(int keyCode, KeyEvent event) {
        if (tapZonePreview != null) return super.onKeyUp(keyCode, event);
        if (isExternalReaderKey(keyCode)) return true;
        if (Global.volumeOverride() && isVolumePageTurnKey(keyCode)) {
            return true;
        }
        return super.onKeyUp(keyCode, event);
    }

    @Override
    public boolean onKeyDown(int keyCode, KeyEvent event) {
        if (tapZonePreview != null) return super.onKeyDown(keyCode, event);
        if (handleExternalReaderKey(keyCode, event)) return true;
        if (Global.volumeOverride() && isVolumePageTurnKey(keyCode)) {
            changeLogicalPage((keyCode == KeyEvent.KEYCODE_VOLUME_UP) == reverseVolumePageTurn);
            return true;
        }
        return super.onKeyDown(keyCode, event);
    }

    private boolean handleExternalReaderKey(int keyCode, @NonNull KeyEvent event) {
        if (!isExternalReaderKey(keyCode)) return false;
        if (event.getRepeatCount() > 0) return true;
        switch (keyCode) {
            case KeyEvent.KEYCODE_DPAD_LEFT:
                changeClosePage(false);
                return true;
            case KeyEvent.KEYCODE_DPAD_RIGHT:
                changeClosePage(true);
                return true;
            case KeyEvent.KEYCODE_PAGE_UP:
            case KeyEvent.KEYCODE_MEDIA_PREVIOUS:
            case KeyEvent.KEYCODE_BUTTON_L1:
                changeLogicalPage(false);
                return true;
            case KeyEvent.KEYCODE_PAGE_DOWN:
            case KeyEvent.KEYCODE_MEDIA_NEXT:
            case KeyEvent.KEYCODE_BUTTON_R1:
                changeLogicalPage(true);
                return true;
            case KeyEvent.KEYCODE_SPACE:
                changeLogicalPage(!event.isShiftPressed());
                return true;
            case KeyEvent.KEYCODE_ENTER:
            case KeyEvent.KEYCODE_DPAD_CENTER:
                toggleReaderControls();
                return true;
            default:
                return false;
        }
    }

    private boolean isExternalReaderKey(int keyCode) {
        return keyCode == KeyEvent.KEYCODE_DPAD_LEFT || keyCode == KeyEvent.KEYCODE_DPAD_RIGHT
            || keyCode == KeyEvent.KEYCODE_PAGE_UP || keyCode == KeyEvent.KEYCODE_PAGE_DOWN
            || keyCode == KeyEvent.KEYCODE_MEDIA_PREVIOUS || keyCode == KeyEvent.KEYCODE_MEDIA_NEXT
            || keyCode == KeyEvent.KEYCODE_BUTTON_L1 || keyCode == KeyEvent.KEYCODE_BUTTON_R1
            || keyCode == KeyEvent.KEYCODE_SPACE || keyCode == KeyEvent.KEYCODE_ENTER
            || keyCode == KeyEvent.KEYCODE_DPAD_CENTER;
    }

    private static boolean isVolumePageTurnKey(int keyCode) {
        return keyCode == KeyEvent.KEYCODE_VOLUME_UP || keyCode == KeyEvent.KEYCODE_VOLUME_DOWN;
    }

    public void changeClosePage(boolean next) {
        if (!continuousMode && Global.useRtl()) next = !next;
        changeLogicalPage(next);
    }

    private void changeLogicalPage(boolean next) {
        stopAutoScroll();
        int current = continuousMode ? ((ContinuousReaderNavigation) readerNavigation).pageForStep()
            : readerNavigation.currentPage();
        ReaderBoundary boundary = currentPagedBoundary();
        if (boundary != null) {
            if ((boundary == ReaderBoundary.START) == next) changePage(current);
            else if (boundary == ReaderBoundary.END) showCompletionDialog();
            return;
        }
        if (next && current < readerNavigation.pageCount() - 1) changePage(current + 1);
        if (!next && current > 0) changePage(current - 1);
        if (next && current >= readerNavigation.pageCount() - 1
            && readerNavigation.currentPage() == current) showCompletionDialog();
    }

    private void showCompletionDialog() {
        if (completionDialog != null && completionDialog.isShowing()) return;
        completionDialog = new MaterialAlertDialogBuilder(this)
            .setTitle(R.string.reader_end_title)
            .setMessage(R.string.reader_end_message)
            .setPositiveButton(R.string.reader_end_restart, (dialog, which) -> changePage(0))
            .setNegativeButton(R.string.reader_end_close, (dialog, which) -> finish())
            .create();
        completionDialog.setOnDismissListener(dialog -> completionDialog = null);
        completionDialog.show();
    }

    @Override
    public void onConfigurationChanged(@NonNull Configuration newConfig) {
        stopAutoScroll();
        ReadingPosition position = continuousMode ? currentPosition() : null;
        super.onConfigurationChanged(newConfig);
        ViewCompat.requestApplyInsets(getWindow().getDecorView());
        if (!continuousMode && spreadMode == SPREAD_MODE_AUTO) {
            boolean desiredDoublePage = isDoublePageEffective();
            if (desiredDoublePage != doublePageMode) applyDoublePageMode(desiredDoublePage);
        }
        if (continuousMode) continuousZoomViewport.resetZoom();
        else applyReaderScaleMode();
        if (tapZonePreview != null && !continuousMode) alignTapPreviewPage();
        if (position != null) ((ContinuousReaderNavigation) readerNavigation).goToPosition(position);
    }

    private void alignTapPreviewPage() {
        int item = mViewPager.getCurrentItem();
        OneShotPreDrawListener.add(mViewPager, () -> {
            if (tapZonePreview != null && mViewPager.getChildAt(0) instanceof RecyclerView) {
                RecyclerView pages = (RecyclerView) mViewPager.getChildAt(0);
                if (pages.getLayoutManager() instanceof LinearLayoutManager) {
                    // The RTL anchor must be applied against the resized viewport.
                    ((LinearLayoutManager) pages.getLayoutManager()).scrollToPositionWithOffset(item, 0);
                }
            }
        });
    }

    private void changePage(int newPage) {
        stopAutoScroll();
        boolean instant = isInstantPageTurn(getSharedPreferences("Settings", 0));
        readerNavigation.goToPage(newPage, !instant);
        if (doublePageMode && !continuousMode) {
            actualPage = readerNavigation.currentPage();
            setPageText(actualPage + 1);
            pageSlider.setValue(actualPage);
            invalidateOptionsMenu();
            if (!switchingReaderMode) savePosition();
        }
    }

    private boolean isInstantPageTurn(SharedPreferences preferences) {
        try {
            return preferences.getBoolean(INSTANT_PAGE_TURN_KEY, false);
        } catch (ClassCastException exception) {
            return false;
        }
    }

    private void changeScrollTypeDialog() {
        MaterialAlertDialogBuilder builder = new MaterialAlertDialogBuilder(this);
        int scrollType = mViewPager.getOrientation();
        tmpScrollType = mViewPager.getOrientation();
        boolean wasContinuous = continuousMode;
        builder.setTitle(R.string.change_scroll_type);
        builder.setSingleChoiceItems(R.array.scroll_type, scrollType, (dialog, which) -> tmpScrollType = which);
        builder.setPositiveButton(R.string.ok, (dialog, which) -> {
            if (continuousMode || tmpScrollType != scrollType) {
                setReaderOrientation(tmpScrollType);
            }
        }).setNegativeButton(R.string.cancel, null);
        AlertDialog dialog = builder.create();
        dialog.setOnDismissListener(ignored -> previewTapZonesAfterModeChange(wasContinuous));
        dialog.show();
    }

    private void setReaderOrientation(@ViewPager2.Orientation int orientation) {
        if (continuousMode) setContinuousMode(false);
        if (mViewPager.getOrientation() == orientation) return;
        mViewPager.setOrientation(orientation);
        updateReaderDirection();
        getSharedPreferences("Settings", 0).edit().putInt(SCROLL_TYPE_KEY, orientation).apply();
    }

    private void showPagePreview() {
        stopAutoScroll();
        BottomSheetDialog dialog = new BottomSheetDialog(this);
        dialog.setContentView(R.layout.reader_page_preview_sheet);
        RecyclerView grid = Objects.requireNonNull(dialog.findViewById(R.id.reader_page_grid));
        GridLayoutManager layoutManager = new GridLayoutManager(this, 2);
        grid.setLayoutManager(layoutManager);
        boolean[] firstLayout = {true};
        grid.addOnLayoutChangeListener((view, left, top, right, bottom, oldLeft, oldTop, oldRight, oldBottom) -> {
            int columns = Math.max(2, Math.min(6,
                (int) ((right - left) / getResources().getDisplayMetrics().density / 120)));
            if (columns != layoutManager.getSpanCount()) {
                int first = firstLayout[0] ? readerNavigation.currentPage() : layoutManager.findFirstVisibleItemPosition();
                layoutManager.setSpanCount(columns);
                grid.scrollToPosition(first == RecyclerView.NO_POSITION ? readerNavigation.currentPage() : first);
            }
            firstLayout[0] = false;
        });
        grid.setAdapter(new ReaderPagePreviewAdapter(gallery, directory, readerNavigation.currentPage(), page -> {
            changePage(page);
            dialog.dismiss();
        }));
        grid.scrollToPosition(readerNavigation.currentPage());
        dialog.setOnDismissListener(ignored -> {
            for (int index = 0; index < grid.getChildCount(); index++) {
                View image = grid.getChildAt(index).findViewById(R.id.reader_preview_image);
                com.bumptech.glide.RequestManager glide = GlideX.with(image);
                if (glide != null) glide.clear(image);
            }
            grid.setAdapter(null);
        });
        dialog.setOnShowListener(ignored -> dialog.getBehavior().setState(BottomSheetBehavior.STATE_EXPANDED));
        dialog.show();
    }

    private void showReaderSettings() {
        showReaderSettings(null);
    }

    private void showReaderSettings(@Nullable Integer restoreScroll) {
        stopAutoScroll();
        boolean wasContinuous = continuousMode;
        boolean[] openingManualPreview = {false};
        BottomSheetDialog dialog = new BottomSheetDialog(this);
        dialog.setContentView(R.layout.reader_settings_sheet);
        boolean[] updatingPresetControls = {false};
        String[] directions = getResources().getStringArray(R.array.scroll_type);
        MaterialRadioButton horizontal = Objects.requireNonNull(dialog.findViewById(R.id.reader_horizontal));
        MaterialRadioButton vertical = Objects.requireNonNull(dialog.findViewById(R.id.reader_vertical));
        horizontal.setText(directions[ViewPager2.ORIENTATION_HORIZONTAL]);
        vertical.setText(directions[ViewPager2.ORIENTATION_VERTICAL]);
        RadioGroup direction = Objects.requireNonNull(dialog.findViewById(R.id.reader_direction));
        direction.check(continuousMode ? R.id.reader_continuous
            : isVerticalPageTurn() ? R.id.reader_vertical : R.id.reader_horizontal);
        direction.setOnCheckedChangeListener((group, id) -> {
            if (id == R.id.reader_horizontal) setReaderOrientation(ViewPager2.ORIENTATION_HORIZONTAL);
            else if (id == R.id.reader_vertical) setReaderOrientation(ViewPager2.ORIENTATION_VERTICAL);
            else if (id == R.id.reader_continuous) setContinuousMode(true);
        });

        RadioGroup orientation = Objects.requireNonNull(dialog.findViewById(R.id.reader_orientation));
        orientation.check(readerOrientationId(getReaderOrientation(getSharedPreferences("Settings", 0))));
        orientation.setOnCheckedChangeListener((group, id) -> setReaderOrientationLock(
            id == R.id.reader_orientation_portrait ? READER_ORIENTATION_PORTRAIT
                : id == R.id.reader_orientation_landscape ? READER_ORIENTATION_LANDSCAPE
                : READER_ORIENTATION_SYSTEM));

        MaterialRadioButton spreadSingle = Objects.requireNonNull(dialog.findViewById(R.id.reader_spread_single));
        MaterialRadioButton spreadDouble = Objects.requireNonNull(dialog.findViewById(R.id.reader_spread_double));
        MaterialRadioButton spreadAuto = Objects.requireNonNull(dialog.findViewById(R.id.reader_spread_auto));
        spreadSingle.setText(R.string.reader_spread_single);
        spreadDouble.setText(R.string.reader_spread_double);
        spreadAuto.setText(R.string.reader_spread_auto);
        RadioGroup spread = Objects.requireNonNull(dialog.findViewById(R.id.reader_spread_mode));
        spread.check(spreadId(spreadMode));
        spread.setOnCheckedChangeListener((group, id) -> {
            setSpreadMode(id == R.id.reader_spread_double ? SPREAD_MODE_DOUBLE
                : id == R.id.reader_spread_auto ? SPREAD_MODE_AUTO : SPREAD_MODE_SINGLE);
            direction.check(isVerticalPageTurn() ? R.id.reader_vertical : R.id.reader_horizontal);
        });

        MaterialRadioButton scaleSmart = Objects.requireNonNull(dialog.findViewById(R.id.reader_scale_smart));
        MaterialRadioButton scaleScreen = Objects.requireNonNull(dialog.findViewById(R.id.reader_scale_screen));
        MaterialRadioButton scaleWidth = Objects.requireNonNull(dialog.findViewById(R.id.reader_scale_width));
        MaterialRadioButton scaleHeight = Objects.requireNonNull(dialog.findViewById(R.id.reader_scale_height));
        MaterialRadioButton scaleFill = Objects.requireNonNull(dialog.findViewById(R.id.reader_scale_fill));
        MaterialRadioButton scaleOriginal = Objects.requireNonNull(dialog.findViewById(R.id.reader_scale_original));
        scaleSmart.setText(R.string.reader_scale_smart);
        scaleScreen.setText(R.string.reader_scale_screen);
        scaleWidth.setText(R.string.reader_scale_width);
        scaleHeight.setText(R.string.reader_scale_height);
        scaleFill.setText(R.string.reader_scale_fill);
        scaleOriginal.setText(R.string.reader_scale_original);
        RadioGroup scale = Objects.requireNonNull(dialog.findViewById(R.id.reader_scale));
        scale.check(scaleId(readerScaleMode));
        scale.setOnCheckedChangeListener((group, id) -> setReaderScaleMode(
            id == R.id.reader_scale_screen ? ReaderScaleMode.FIT_SCREEN
                : id == R.id.reader_scale_width ? ReaderScaleMode.FIT_WIDTH
                : id == R.id.reader_scale_height ? ReaderScaleMode.FIT_HEIGHT
                : id == R.id.reader_scale_fill ? ReaderScaleMode.FILL
                : id == R.id.reader_scale_original ? ReaderScaleMode.ORIGINAL : ReaderScaleMode.SMART));

        MaterialRadioButton filterNone = Objects.requireNonNull(dialog.findViewById(R.id.reader_filter_none));
        MaterialRadioButton filterGray = Objects.requireNonNull(dialog.findViewById(R.id.reader_filter_grayscale));
        MaterialRadioButton filterInvert = Objects.requireNonNull(dialog.findViewById(R.id.reader_filter_invert));
        MaterialRadioButton filterSepia = Objects.requireNonNull(dialog.findViewById(R.id.reader_filter_sepia));
        filterNone.setText(R.string.reader_filter_none);
        filterGray.setText(R.string.reader_filter_grayscale);
        filterInvert.setText(R.string.reader_filter_invert);
        filterSepia.setText(R.string.reader_filter_sepia);
        RadioGroup filter = Objects.requireNonNull(dialog.findViewById(R.id.reader_filter));
        filter.check(filterId(readerFilterMode));
        filter.setOnCheckedChangeListener((group, id) -> {
            if (!updatingPresetControls[0]) {
                setReaderFilterMode(id == R.id.reader_filter_grayscale ? ReaderImageFilter.GRAYSCALE
                    : id == R.id.reader_filter_invert ? ReaderImageFilter.INVERT
                    : id == R.id.reader_filter_sepia ? ReaderImageFilter.SEPIA : ReaderImageFilter.NONE);
            }
        });

        MaterialSwitch autoCrop = Objects.requireNonNull(dialog.findViewById(R.id.reader_auto_crop));
        autoCrop.setChecked(readerAutoCrop);
        autoCrop.setOnCheckedChangeListener((button, checked) -> {
            if (!updatingPresetControls[0]) setReaderAutoCrop(checked);
        });

        Slider brightness = Objects.requireNonNull(dialog.findViewById(R.id.reader_brightness));
        Slider contrast = Objects.requireNonNull(dialog.findViewById(R.id.reader_contrast));
        Slider saturation = Objects.requireNonNull(dialog.findViewById(R.id.reader_saturation));
        bindAdjustment(brightness,
            dialog.findViewById(R.id.reader_brightness_value), readerBrightness, this::setReaderBrightness, updatingPresetControls);
        bindAdjustment(contrast,
            dialog.findViewById(R.id.reader_contrast_value), readerContrast, this::setReaderContrast, updatingPresetControls);
        bindAdjustment(saturation,
            dialog.findViewById(R.id.reader_saturation_value), readerSaturation, this::setReaderSaturation, updatingPresetControls);

        MaterialRadioButton backgroundAuto = Objects.requireNonNull(dialog.findViewById(R.id.reader_background_auto));
        MaterialRadioButton backgroundBlack = Objects.requireNonNull(dialog.findViewById(R.id.reader_background_black));
        MaterialRadioButton backgroundGray = Objects.requireNonNull(dialog.findViewById(R.id.reader_background_gray));
        MaterialRadioButton backgroundWhite = Objects.requireNonNull(dialog.findViewById(R.id.reader_background_white));
        backgroundAuto.setText(R.string.reader_background_auto);
        backgroundBlack.setText(R.string.reader_background_black);
        backgroundGray.setText(R.string.reader_background_gray);
        backgroundWhite.setText(R.string.reader_background_white);
        RadioGroup background = Objects.requireNonNull(dialog.findViewById(R.id.reader_background));
        background.check(backgroundId(getReaderBackground()));
        background.setOnCheckedChangeListener((group, id) -> {
            if (updatingPresetControls[0]) return;
            int value = id == R.id.reader_background_black ? READER_BACKGROUND_BLACK
                : id == R.id.reader_background_gray ? READER_BACKGROUND_GRAY
                : id == R.id.reader_background_white ? READER_BACKGROUND_WHITE : READER_BACKGROUND_AUTO;
            getSharedPreferences("Settings", 0).edit().putInt(readerBackgroundPreferenceKey(), value).apply();
            applyReaderBackground();
        });

        View.OnClickListener presetListener = view -> {
            int id = view.getId();
            applyReaderPreset(id == R.id.reader_preset_night ? READER_PRESET_NIGHT
                : id == R.id.reader_preset_scan ? READER_PRESET_SCAN : READER_PRESET_DEFAULT);
            updatingPresetControls[0] = true;
            try {
                filter.check(filterId(readerFilterMode));
                background.check(backgroundId(getReaderBackground()));
                autoCrop.setChecked(readerAutoCrop);
                brightness.setValue(readerBrightness + 100);
                contrast.setValue(readerContrast + 100);
                saturation.setValue(readerSaturation + 100);
            } finally {
                updatingPresetControls[0] = false;
            }
        };
        dialog.findViewById(R.id.reader_preset_default).setOnClickListener(presetListener);
        dialog.findViewById(R.id.reader_preset_night).setOnClickListener(presetListener);
        dialog.findViewById(R.id.reader_preset_scan).setOnClickListener(presetListener);

        readerTapAction = effectiveReaderTapAction();
        RadioGroup tapAction = Objects.requireNonNull(dialog.findViewById(R.id.reader_tap_action));
        tapAction.check(readerTapActionId(readerTapAction));
        tapAction.setOnCheckedChangeListener((group, id) -> {
            int action = id == R.id.reader_tap_action_edge ? READER_TAP_EDGE
                : id == R.id.reader_tap_action_none ? READER_TAP_NONE : READER_TAP_CONTROLS;
            setReaderTapAction(action);
        });
        SharedPreferences preferences = getSharedPreferences("Settings", 0);
        bindVolumePageTurnSettings(dialog, preferences);
        MaterialSwitch instant = Objects.requireNonNull(dialog.findViewById(R.id.reader_instant_turn));
        instant.setChecked(isInstantPageTurn(preferences));
        instant.setOnCheckedChangeListener((button, checked) ->
            preferences.edit().putBoolean(INSTANT_PAGE_TURN_KEY, checked).apply());
        dialog.findViewById(R.id.reader_adjustments_reset).setOnClickListener(view -> {
            brightness.setValue(100f);
            contrast.setValue(100f);
            saturation.setValue(100f);
        });
        bindReaderSettingChoice(dialog, R.id.reader_direction_toggle, R.id.reader_direction_selected, direction,
            R.string.change_scroll_type);
        bindReaderSettingChoice(dialog, R.id.reader_spread_mode_toggle, R.id.reader_spread_mode_selected, spread, R.string.reader_spread_title);
        bindReaderSettingChoice(dialog, R.id.reader_orientation_toggle, R.id.reader_orientation_selected, orientation, R.string.reader_orientation_title);
        bindReaderSettingChoice(dialog, R.id.reader_scale_toggle, R.id.reader_scale_selected, scale, R.string.reader_scale_title);
        bindReaderSettingChoice(dialog, R.id.reader_background_toggle, R.id.reader_background_selected, background, R.string.reader_background_title);
        bindReaderSettingChoice(dialog, R.id.reader_filter_toggle, R.id.reader_filter_selected, filter, R.string.reader_filter_title);
        bindReaderSettingChoice(dialog, R.id.reader_tap_action_toggle, R.id.reader_tap_action_selected, tapAction, R.string.reader_tap_action_title);
        bindReaderSectionDialog(dialog, R.id.reader_presets_toggle, R.id.reader_presets_content, R.string.reader_preset_title);
        bindReaderSectionDialog(dialog, R.id.reader_adjustments_toggle, R.id.reader_adjustments_content,
            R.string.reader_adjustments_title);
        View readerStatusRow = Objects.requireNonNull(dialog.findViewById(R.id.reader_status_toggle));
        readerStatusRow.setContentDescription(getString(R.string.reader_status_title));
        readerStatusRow.setOnClickListener(ignored -> {
            dialog.dismiss();
            showReaderStatusSettings();
        });
        NestedScrollView scroll = Objects.requireNonNull(dialog.findViewById(R.id.reader_settings_scroll));
        View tapZones = Objects.requireNonNull(dialog.findViewById(R.id.reader_show_tap_zones));
        tapZones.setOnClickListener(ignored -> {
            int position = scroll.getScrollY();
            openingManualPreview[0] = true;
            dialog.dismiss();
            showTapZonePreview(position, false);
        });
        configureReaderSettingsSheet(dialog, getWindow().getDecorView(), () -> {
            if (!openingManualPreview[0]) previewTapZonesAfterModeChange(wasContinuous);
        });
        dialog.show();
        if (restoreScroll != null) {
            OneShotPreDrawListener.add(scroll, () -> {
                tapZones.requestFocus();
                scroll.scrollTo(0, restoreScroll);
                tapZones.requestRectangleOnScreen(new Rect(0, 0, tapZones.getWidth(), tapZones.getHeight()), true);
            });
        }
    }

    private void previewTapZonesAfterModeChange(boolean wasContinuous) {
        if (wasContinuous != continuousMode && !isFinishing() && !isDestroyed()) {
            showReadingTapZonePreviewWhenReady(false);
        }
    }

    private void showReadingTapZonePreviewWhenReady(boolean firstEntry) {
        View window = findViewById(R.id.reader_window);
        SharedPreferences preferences = getSharedPreferences("Settings", 0);
        if (pendingTapZonePreview != null) {
            window.getViewTreeObserver().removeOnPreDrawListener(pendingTapZonePreview);
        }
        pendingTapZonePreview = new ViewTreeObserver.OnPreDrawListener() {
            @Override
            public boolean onPreDraw() {
                boolean skip = isFinishing() || isDestroyed() || tapZonePreview != null
                    || (firstEntry && (!isHidden || preferences.getBoolean(TAP_ZONE_PREVIEW_SEEN_KEY, false)));
                if (!skip && (!readerResumed || !hasWindowFocus()
                    || readerTapTargets().stream().noneMatch(ReaderTapZonePreview.Target::isVisible))) return true;
                window.getViewTreeObserver().removeOnPreDrawListener(this);
                pendingTapZonePreview = null;
                if (skip) return true;
                if (!firstEntry) setReaderControlsHidden(true);
                showTapZonePreview(null, firstEntry);
                return false;
            }
        };
        window.getViewTreeObserver().addOnPreDrawListener(pendingTapZonePreview);
        window.invalidate();
    }

    private void showTapZonePreview(@Nullable Integer scroll, boolean showIntroHint) {
        if (tapZonePreview != null) return;
        ViewGroup window = findViewById(R.id.reader_window);
        ViewGroup content = findViewById(R.id.reader_content);
        tapZoneSettingsScroll = scroll;
        tapZoneIntro = showIntroHint;
        contentAccessibility = content.getImportantForAccessibility();
        contentFocusability = content.getDescendantFocusability();
        content.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);
        content.clearFocus();
        content.setDescendantFocusability(ViewGroup.FOCUS_BLOCK_DESCENDANTS);
        tapZonePreview = (ReaderTapZonePreview) getLayoutInflater().inflate(R.layout.reader_tap_zone_preview, window, false);
        window.addView(tapZonePreview);
        readerStatusOverlay.setModalVisible(true);
        renderReaderControls(false);
        tapZoneBack.setEnabled(true);
        tapZonePreview.show(ReaderTapZones.regions(effectiveReaderTapAction(), true, false,
            !continuousMode && Global.useRtl()), this::readerTapTargets, this::isTapZoneBoundary, showIntroHint,
            this::closeTapZonePreview);
        SharedPreferences preferences = getSharedPreferences("Settings", 0);
        if (!preferences.getBoolean(TAP_ZONE_PREVIEW_SEEN_KEY, false)) {
            preferences.edit().putBoolean(TAP_ZONE_PREVIEW_SEEN_KEY, true).apply();
        }
    }

    private void dismissTapZonePreviewForNavigation() {
        if (tapZonePreview == null) return;
        tapZoneSettingsScroll = null;
        setReaderControlsHidden(true);
        closeTapZonePreview();
    }

    private void closeTapZonePreview() {
        if (tapZonePreview == null) return;
        tapZonePreview.close(() -> {
            if (isFinishing() || isDestroyed()) return;
            ViewGroup window = findViewById(R.id.reader_window);
            window.removeView(tapZonePreview);
            tapZonePreview = null;
            tapZoneBack.setEnabled(false);
            ViewGroup content = findViewById(R.id.reader_content);
            content.setImportantForAccessibility(contentAccessibility);
            content.setDescendantFocusability(contentFocusability);
            renderReaderControls(false);
            readerStatusOverlay.setModalVisible(!hasWindowFocus());
            if (tapZoneSettingsScroll != null) showReaderSettings(tapZoneSettingsScroll);
        });
    }

    private List<ReaderTapZonePreview.Target> readerTapTargets() {
        List<ReaderTapZonePreview.Target> result = new ArrayList<>();
        if (continuousMode) {
            boolean lastPage = readerNavigation.currentPage() == readerNavigation.pageCount() - 1;
            for (int index = 0; index < continuousReader.getChildCount(); index++) {
                View child = continuousReader.getChildAt(index);
                result.add(new ReaderTapZonePreview.Target(child, continuousReader, lastPage));
            }
        } else if (currentPagedBoundary() == null) {
            int page = readerNavigation.currentPage();
            if (doublePageMode) {
                int count = gallery.getPageCount();
                int spread = SpreadReaderNavigation.spreadForPage(page, count);
                addTapTarget(result, SpreadReaderNavigation.firstPageForSpread(spread, count));
                addTapTarget(result, SpreadReaderNavigation.secondPageForSpread(spread, count));
            } else addTapTarget(result, page);
        }
        return result;
    }

    private void addTapTarget(List<ReaderTapZonePreview.Target> result, int page) {
        ZoomFragment fragment = page < 0 ? null : getActualFragment(page);
        View target = fragment == null ? null : fragment.getTapTarget();
        if (target != null && target.isShown()) {
            result.add(new ReaderTapZonePreview.Target(target, target, page == gallery.getPageCount() - 1));
        }
    }

    private boolean isTapZoneBoundary() {
        return !continuousMode && currentPagedBoundary() != null;
    }

    static void configureReaderSettingsSheet(@NonNull BottomSheetDialog dialog, @NonNull View readerWindow,
                                             @Nullable Runnable onDismiss) {
        BottomSheetBehavior<?> behavior = dialog.getBehavior();
        behavior.setFitToContents(true);
        behavior.setSkipCollapsed(true);
        updateReaderSettingsSheetHeight(readerWindow, behavior);
        behavior.setState(BottomSheetBehavior.STATE_EXPANDED);

        View.OnLayoutChangeListener resize = (window, left, top, right, bottom, oldLeft, oldTop, oldRight, oldBottom) -> {
            if (right - left == oldRight - oldLeft && bottom - top == oldBottom - oldTop) return;
            if (updateReaderSettingsSheetHeight(window, behavior)) {
                Objects.requireNonNull(dialog.getWindow()).getDecorView().requestLayout();
            }
        };
        readerWindow.addOnLayoutChangeListener(resize);
        dialog.setOnDismissListener(ignored -> {
            readerWindow.removeOnLayoutChangeListener(resize);
            if (onDismiss != null) onDismiss.run();
        });
    }

    private static boolean updateReaderSettingsSheetHeight(View readerWindow, BottomSheetBehavior<?> behavior) {
        Configuration configuration = readerWindow.getResources().getConfiguration();
        float density = readerWindow.getResources().getDisplayMetrics().density;
        WindowInsetsCompat insets = ViewCompat.getRootWindowInsets(readerWindow);
        Insets safe = insets == null ? Insets.NONE : insets.getInsetsIgnoringVisibility(
            WindowInsetsCompat.Type.systemBars() | WindowInsetsCompat.Type.displayCutout());
        int availableHeight = readerWindow.getHeight() > 0
            ? Math.max(1, readerWindow.getHeight() - safe.top - safe.bottom)
            : Math.max(1, Math.round(configuration.screenHeightDp * density));
        boolean compact = configuration.orientation == Configuration.ORIENTATION_LANDSCAPE
            || availableHeight < Math.round(READER_SETTINGS_COMPACT_HEIGHT_DP * density);
        // The sheet extends to the bottom of the window and Material pads its contents for the navigation bar.
        int height = (compact ? availableHeight : Math.round(availableHeight * READER_SETTINGS_HEIGHT_FRACTION))
            + safe.bottom;
        if (behavior.getMaxHeight() == height) return false;
        behavior.setMaxHeight(height);
        // Material can still request the collapsed state through an accessibility action.
        behavior.setPeekHeight(height);
        return true;
    }

    private void showReaderStatusSettings() {
        SharedPreferences preferences = getSharedPreferences("Settings", 0);
        ReaderStatusSettings settings = ReaderStatusSettings.load(preferences);
        BottomSheetDialog dialog = new BottomSheetDialog(this);
        dialog.setContentView(R.layout.reader_status_settings_sheet);

        bindReaderStatusSwitch(dialog, preferences, R.id.reader_status_enabled,
            ReaderStatusSettings.KEY_ENABLED, settings.enabled);
        bindReaderStatusSwitch(dialog, preferences, R.id.reader_status_near_edges,
            ReaderStatusSettings.KEY_NEAR_EDGES, settings.nearEdges);
        bindReaderStatusSwitch(dialog, preferences, R.id.reader_status_time_enabled,
            ReaderStatusSettings.preferenceKey(ReaderStatusSettings.ITEM_TIME, "enabled"), settings.timeEnabled);
        bindReaderStatusSwitch(dialog, preferences, R.id.reader_status_battery_enabled,
            ReaderStatusSettings.preferenceKey(ReaderStatusSettings.ITEM_BATTERY, "enabled"), settings.batteryEnabled);
        bindReaderStatusSwitch(dialog, preferences, R.id.reader_status_progress_enabled,
            ReaderStatusSettings.preferenceKey(ReaderStatusSettings.ITEM_PROGRESS, "enabled"), settings.progressEnabled);
        bindReaderStatusSwitch(dialog, preferences, R.id.reader_status_time_idle,
            ReaderStatusSettings.preferenceKey(ReaderStatusSettings.ITEM_TIME, "visibility"),
            settings.timeVisibility == ReaderStatusSettings.VISIBILITY_IDLE);
        bindReaderStatusSwitch(dialog, preferences, R.id.reader_status_battery_idle,
            ReaderStatusSettings.preferenceKey(ReaderStatusSettings.ITEM_BATTERY, "visibility"),
            settings.batteryVisibility == ReaderStatusSettings.VISIBILITY_IDLE);
        bindReaderStatusSwitch(dialog, preferences, R.id.reader_status_progress_idle,
            ReaderStatusSettings.preferenceKey(ReaderStatusSettings.ITEM_PROGRESS, "visibility"),
            settings.progressVisibility == ReaderStatusSettings.VISIBILITY_IDLE);

        RadioGroup batteryFormat = Objects.requireNonNull(dialog.findViewById(R.id.reader_status_battery_format));
        batteryFormat.check(settings.batteryFormat == ReaderStatusSettings.BATTERY_ICON_ONLY
            ? R.id.reader_status_battery_icon_only
            : settings.batteryFormat == ReaderStatusSettings.BATTERY_PERCENT_ONLY
                ? R.id.reader_status_battery_percent_only : R.id.reader_status_battery_both);
        batteryFormat.setOnCheckedChangeListener((group, checkedId) -> {
            int value = checkedId == R.id.reader_status_battery_icon_only
                ? ReaderStatusSettings.BATTERY_ICON_ONLY
                : checkedId == R.id.reader_status_battery_percent_only
                    ? ReaderStatusSettings.BATTERY_PERCENT_ONLY : ReaderStatusSettings.BATTERY_ICON_AND_PERCENT;
            preferences.edit().putInt(ReaderStatusSettings.KEY_BATTERY_FORMAT, value).apply();
            refreshReaderStatusSettings();
        });

        RadioGroup progressFormat = Objects.requireNonNull(dialog.findViewById(R.id.reader_status_progress_format));
        progressFormat.check(settings.progressFormat == ReaderStatusSettings.PROGRESS_PERCENT
            ? R.id.reader_status_progress_percent : R.id.reader_status_progress_pages);
        progressFormat.setOnCheckedChangeListener((group, checkedId) -> {
            int value = checkedId == R.id.reader_status_progress_percent
                ? ReaderStatusSettings.PROGRESS_PERCENT : ReaderStatusSettings.PROGRESS_COUNT;
            preferences.edit().putInt(ReaderStatusSettings.KEY_PROGRESS_FORMAT, value).apply();
            refreshReaderStatusSettings();
        });

        TextView delayLabel = Objects.requireNonNull(dialog.findViewById(R.id.reader_status_idle_delay_label));
        Slider delay = Objects.requireNonNull(dialog.findViewById(R.id.reader_status_idle_delay));
        MeasureFormat secondsFormat = MeasureFormat.getInstance(getResources().getConfiguration().getLocales().get(0),
            MeasureFormat.FormatWidth.SHORT);
        delay.setValueFrom(ReaderStatusSettings.MIN_IDLE_DELAY_SECONDS);
        delay.setValueTo(ReaderStatusSettings.MAX_IDLE_DELAY_SECONDS);
        delay.setStepSize(1f);
        delay.setLabelFormatter(value -> secondsFormat.format(new Measure(Math.round(value), MeasureUnit.SECOND)));
        delay.setValue(settings.idleDelaySeconds);
        delayLabel.setText(getString(R.string.reader_status_idle_delay_value,
            getString(R.string.reader_status_idle_delay), secondsFormat.format(new Measure(settings.idleDelaySeconds,
                MeasureUnit.SECOND))));
        delay.addOnChangeListener((slider, value, fromUser) -> {
            int seconds = Math.round(value);
            delayLabel.setText(getString(R.string.reader_status_idle_delay_value,
                getString(R.string.reader_status_idle_delay), secondsFormat.format(new Measure(seconds,
                    MeasureUnit.SECOND))));
            if (fromUser) {
                preferences.edit().putInt(ReaderStatusSettings.KEY_IDLE_DELAY, seconds).apply();
                refreshReaderStatusSettings();
            }
        });

        MaterialButtonToggleGroup style = Objects.requireNonNull(dialog.findViewById(R.id.reader_status_style));
        style.check(settings.style == ReaderStatusSettings.STYLE_MINIMAL
            ? R.id.reader_status_style_minimal : R.id.reader_status_style_backed);
        style.addOnButtonCheckedListener((group, checkedId, isChecked) -> {
            if (!isChecked) return;
            int value = checkedId == R.id.reader_status_style_minimal
                ? ReaderStatusSettings.STYLE_MINIMAL : ReaderStatusSettings.STYLE_BACKED;
            preferences.edit().putInt(ReaderStatusSettings.KEY_STYLE, value).apply();
            refreshReaderStatusSettings();
        });

        TextView textSizeLabel = Objects.requireNonNull(dialog.findViewById(R.id.reader_status_text_size_value));
        Slider textSize = Objects.requireNonNull(dialog.findViewById(R.id.reader_status_text_size));
        textSize.setValueFrom(10f);
        textSize.setValueTo(18f);
        textSize.setStepSize(1f);
        textSize.setValue(settings.textSizeSp);
        updateReaderStatusSliderLabel(textSizeLabel, R.string.reader_status_text_size_value, settings.textSizeSp);
        textSize.addOnChangeListener((slider, value, fromUser) -> {
            updateReaderStatusSliderLabel(textSizeLabel, R.string.reader_status_text_size_value, value);
            if (fromUser) {
                preferences.edit().putFloat(ReaderStatusSettings.KEY_TEXT_SIZE, value).apply();
                refreshReaderStatusSettings();
            }
        });

        TextView opacityLabel = Objects.requireNonNull(dialog.findViewById(R.id.reader_status_opacity_value));
        Slider opacity = Objects.requireNonNull(dialog.findViewById(R.id.reader_status_opacity));
        opacity.setValueFrom(30f);
        opacity.setValueTo(90f);
        opacity.setStepSize(1f);
        opacity.setValue(settings.backgroundOpacity);
        updateReaderStatusSliderLabel(opacityLabel, R.string.reader_status_opacity_value,
            settings.backgroundOpacity);
        opacity.addOnChangeListener((slider, value, fromUser) -> {
            updateReaderStatusSliderLabel(opacityLabel, R.string.reader_status_opacity_value, value);
            if (fromUser) {
                preferences.edit().putInt(ReaderStatusSettings.KEY_BACKGROUND_OPACITY, Math.round(value)).apply();
                refreshReaderStatusSettings();
            }
        });

        dialog.findViewById(R.id.reader_status_positions).setOnClickListener(ignored -> {
            dialog.dismiss();
            ReaderStatusPositionEditor.show(this, preferences, readerStatusOverlay, this::refreshReaderStatusSettings);
        });
        dialog.findViewById(R.id.reader_status_reset).setOnClickListener(ignored -> {
            clearReaderStatusPreferences(preferences);
            refreshReaderStatusSettings();
            dialog.dismiss();
            showReaderStatusSettings();
        });
        dialog.setOnShowListener(ignored -> dialog.getBehavior().setState(BottomSheetBehavior.STATE_EXPANDED));
        dialog.show();
    }

    private void bindReaderStatusSwitch(@NonNull BottomSheetDialog dialog,
                                       @NonNull SharedPreferences preferences, int viewId,
                                       @NonNull String key, boolean checked) {
        MaterialSwitch control = Objects.requireNonNull(dialog.findViewById(viewId));
        control.setChecked(checked);
        control.setOnCheckedChangeListener((button, value) -> {
            SharedPreferences.Editor editor = preferences.edit();
            if (key.endsWith("_visibility")) editor.putInt(key, value
                ? ReaderStatusSettings.VISIBILITY_IDLE : ReaderStatusSettings.VISIBILITY_ALWAYS);
            else editor.putBoolean(key, value);
            editor.apply();
            refreshReaderStatusSettings();
        });
    }

    private void updateReaderStatusSliderLabel(@NonNull TextView label, int format, float value) {
        label.setText(getString(format, Math.round(value)));
    }

    private void refreshReaderStatusSettings() {
        if (readerStatusOverlay != null) readerStatusOverlay.refreshSettings();
    }

    private void clearReaderStatusPreferences(@NonNull SharedPreferences preferences) {
        SharedPreferences.Editor editor = preferences.edit()
            .remove(ReaderStatusSettings.KEY_ENABLED)
            .remove(ReaderStatusSettings.KEY_NEAR_EDGES)
            .remove(ReaderStatusSettings.KEY_IDLE_DELAY)
            .remove(ReaderStatusSettings.KEY_BATTERY_FORMAT)
            .remove(ReaderStatusSettings.KEY_PROGRESS_FORMAT)
            .remove(ReaderStatusSettings.KEY_STYLE)
            .remove(ReaderStatusSettings.KEY_TEXT_SIZE)
            .remove(ReaderStatusSettings.KEY_BACKGROUND_OPACITY);
        for (int item = ReaderStatusSettings.ITEM_TIME; item <= ReaderStatusSettings.ITEM_PROGRESS; item++) {
            editor.remove(ReaderStatusSettings.preferenceKey(item, "enabled"))
                .remove(ReaderStatusSettings.preferenceKey(item, "visibility"))
                .remove(ReaderStatusSettings.preferenceKey(item, "position_custom"))
                .remove(ReaderStatusSettings.preferenceKey(item, "position_x"))
                .remove(ReaderStatusSettings.preferenceKey(item, "position_y"));
        }
        editor.apply();
    }

    private void bindReaderSettingChoice(@NonNull BottomSheetDialog dialog, int rowId, int valueId,
                                         @NonNull RadioGroup group, int titleId) {
        View row = Objects.requireNonNull(dialog.findViewById(rowId));
        TextView value = Objects.requireNonNull(dialog.findViewById(valueId));
        Runnable update = () -> {
            MaterialRadioButton selected = group.findViewById(group.getCheckedRadioButtonId());
            if (selected == null) return;
            value.setText(selected.getText());
            row.setContentDescription(getString(R.string.reader_setting_value, getString(titleId), selected.getText()));
        };
        for (int index = 0; index < group.getChildCount(); index++) {
            MaterialRadioButton option = (MaterialRadioButton) group.getChildAt(index);
            option.setOnCheckedChangeListener((ignored, checked) -> {
                if (checked) row.post(update);
            });
        }
        row.setOnClickListener(view ->
            ReaderChoiceDialog.show(this, titleId, group, group::check));
        update.run();
    }

    private void bindReaderSectionDialog(@NonNull BottomSheetDialog dialog, int rowId, int contentId, int titleId) {
        View row = Objects.requireNonNull(dialog.findViewById(rowId));
        View content = Objects.requireNonNull(dialog.findViewById(contentId));
        row.setContentDescription(getString(titleId));
        row.setOnClickListener(view -> {
            ViewGroup parent = (ViewGroup) content.getParent();
            parent.removeView(content);
            content.setVisibility(View.VISIBLE);
            ScrollView scroll = new ScrollView(this);
            int padding = (int) (24 * getResources().getDisplayMetrics().density);
            scroll.setPadding(padding, 0, padding, 0);
            scroll.addView(content);
            AlertDialog section = new MaterialAlertDialogBuilder(this)
                .setTitle(titleId)
                .setView(scroll)
                .setPositiveButton(android.R.string.ok, null)
                .create();
            section.setOnDismissListener(ignored -> {
                scroll.removeView(content);
                content.setVisibility(View.GONE);
                parent.addView(content);
            });
            section.show();
        });
    }

    private int getReaderBackground() {
        SharedPreferences preferences = getSharedPreferences("Settings", 0);
        String key = readerBackgroundPreferenceKey();
        if (preferences.contains(key)) {
            try {
                int value = preferences.getInt(key, READER_BACKGROUND_AUTO);
                return value >= READER_BACKGROUND_AUTO && value <= READER_BACKGROUND_WHITE
                    ? value : READER_BACKGROUND_AUTO;
            } catch (ClassCastException exception) {
                return READER_BACKGROUND_AUTO;
            }
        }
        try {
            int value = preferences.getInt(READER_BACKGROUND_KEY, READER_BACKGROUND_AUTO);
            return value >= READER_BACKGROUND_AUTO && value <= READER_BACKGROUND_WHITE ? value : READER_BACKGROUND_AUTO;
        } catch (ClassCastException exception) {
            return READER_BACKGROUND_AUTO;
        }
    }

    @NonNull
    private String readerBackgroundPreferenceKey() {
        return gallery != null && gallery.getId() > 0
            ? READER_BACKGROUND_KEY_PREFIX + gallery.getId() : READER_BACKGROUND_KEY;
    }

    private int getReaderScaleMode(@NonNull SharedPreferences preferences) {
        String key = readerScaleModePreferenceKey();
        if (preferences.contains(key)) {
            try {
                return ReaderScaleMode.sanitize(preferences.getInt(key, ReaderScaleMode.SMART));
            } catch (ClassCastException exception) {
                return ReaderScaleMode.SMART;
            }
        }
        try {
            return ReaderScaleMode.sanitize(preferences.getInt(READER_SCALE_MODE_KEY, ReaderScaleMode.SMART));
        } catch (ClassCastException exception) {
            return ReaderScaleMode.SMART;
        }
    }

    @NonNull
    private String readerScaleModePreferenceKey() {
        return gallery != null && gallery.getId() > 0
            ? READER_SCALE_MODE_KEY_PREFIX + gallery.getId() : READER_SCALE_MODE_KEY;
    }

    private void setReaderScaleMode(int mode) {
        readerScaleMode = ReaderScaleMode.sanitize(mode);
        getSharedPreferences("Settings", 0).edit()
            .putInt(readerScaleModePreferenceKey(), readerScaleMode).apply();
        applyReaderScaleMode();
    }

    private int getReaderFilterMode(@NonNull SharedPreferences preferences) {
        String key = readerFilterPreferenceKey();
        try {
            int value = preferences.contains(key) ? preferences.getInt(key, ReaderImageFilter.NONE)
                : preferences.getInt(READER_FILTER_KEY, ReaderImageFilter.NONE);
            return ReaderImageFilter.sanitize(value);
        } catch (ClassCastException exception) {
            return ReaderImageFilter.NONE;
        }
    }

    @NonNull
    private String readerFilterPreferenceKey() {
        return gallery != null && gallery.getId() > 0
            ? READER_FILTER_KEY_PREFIX + gallery.getId() : READER_FILTER_KEY;
    }

    private void setReaderFilterMode(int mode) {
        readerFilterMode = ReaderImageFilter.sanitize(mode);
        getSharedPreferences("Settings", 0).edit()
            .putInt(readerFilterPreferenceKey(), readerFilterMode).apply();
        applyReaderFilterMode();
    }

    private boolean getReaderAutoCrop(@NonNull SharedPreferences preferences) {
        String key = readerAutoCropPreferenceKey();
        try {
            if (preferences.contains(key)) return preferences.getBoolean(key, false);
            return preferences.getBoolean(READER_AUTO_CROP_KEY, false);
        } catch (ClassCastException exception) {
            return false;
        }
    }

    @NonNull
    private String readerAutoCropPreferenceKey() {
        return gallery != null && gallery.getId() > 0
            ? READER_AUTO_CROP_KEY_PREFIX + gallery.getId() : READER_AUTO_CROP_KEY;
    }

    private void setReaderAutoCrop(boolean enabled) {
        readerAutoCrop = enabled;
        getSharedPreferences("Settings", 0).edit()
            .putBoolean(readerAutoCropPreferenceKey(), enabled).apply();
        applyReaderAutoCrop();
    }

    private int getReaderAdjustment(@NonNull SharedPreferences preferences, @NonNull String key,
                                    @NonNull String prefix) {
        String scopedKey = gallery != null && gallery.getId() > 0 ? prefix + gallery.getId() : key;
        try {
            int value = preferences.contains(scopedKey) ? preferences.getInt(scopedKey, 0) : preferences.getInt(key, 0);
            return ReaderImageFilter.sanitizeAdjustment(value);
        } catch (ClassCastException exception) {
            return 0;
        }
    }

    private float getReaderZoomScale(@NonNull SharedPreferences preferences) {
        String key = gallery != null && gallery.getId() > 0
            ? READER_ZOOM_SCALE_KEY_PREFIX + gallery.getId() : READER_ZOOM_SCALE_KEY;
        try {
            float value = preferences.getFloat(key, 0f);
            return value >= 0.1f && value <= 8f ? value : 0f;
        } catch (ClassCastException exception) {
            return 0f;
        }
    }

    private int getReaderOrientation(@NonNull SharedPreferences preferences) {
        String key = readerOrientationPreferenceKey();
        try {
            int value = preferences.contains(key)
                ? preferences.getInt(key, READER_ORIENTATION_SYSTEM)
                : preferences.getInt(READER_ORIENTATION_KEY, READER_ORIENTATION_SYSTEM);
            return value >= READER_ORIENTATION_SYSTEM && value <= READER_ORIENTATION_LANDSCAPE
                ? value : READER_ORIENTATION_SYSTEM;
        } catch (ClassCastException exception) {
            return READER_ORIENTATION_SYSTEM;
        }
    }

    @NonNull
    private String readerOrientationPreferenceKey() {
        return gallery != null && gallery.getId() > 0
            ? READER_ORIENTATION_KEY_PREFIX + gallery.getId() : READER_ORIENTATION_KEY;
    }

    private void applyReaderOrientationLock(@NonNull SharedPreferences preferences) {
        int value = getReaderOrientation(preferences);
        setRequestedOrientation(value == READER_ORIENTATION_PORTRAIT ? ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
            : value == READER_ORIENTATION_LANDSCAPE ? ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE
            : ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED);
    }

    private void setReaderOrientationLock(int value) {
        int safe = value >= READER_ORIENTATION_SYSTEM && value <= READER_ORIENTATION_LANDSCAPE
            ? value : READER_ORIENTATION_SYSTEM;
        SharedPreferences preferences = getSharedPreferences("Settings", 0);
        preferences.edit().putInt(readerOrientationPreferenceKey(), safe).apply();
        applyReaderOrientationLock(preferences);
    }

    private boolean getReverseVolumePageTurn(@NonNull SharedPreferences preferences, boolean continuous) {
        if (preferences.contains(REVERSE_VOLUME_PAGE_TURN_KEY) || !preferences.contains(LEGACY_VOLUME_SIDE_KEY)) {
            return preferences.getBoolean(REVERSE_VOLUME_PAGE_TURN_KEY, false);
        }
        // Keep the legacy choice in the first reading mode opened after the update.
        boolean reversed = preferences.getBoolean(LEGACY_VOLUME_SIDE_KEY, true);
        if (!continuous && Global.useRtl()) reversed = !reversed;
        preferences.edit().putBoolean(REVERSE_VOLUME_PAGE_TURN_KEY, reversed).apply();
        return reversed;
    }

    private void bindVolumePageTurnSettings(@NonNull BottomSheetDialog dialog,
                                            @NonNull SharedPreferences preferences) {
        MaterialSwitch volume = Objects.requireNonNull(dialog.findViewById(R.id.reader_volume_turn));
        MaterialSwitch reverse = Objects.requireNonNull(dialog.findViewById(R.id.reader_volume_reverse));
        TextView summary = Objects.requireNonNull(dialog.findViewById(R.id.reader_volume_direction_summary));
        volume.setChecked(Global.volumeOverride());
        reverse.setEnabled(volume.isChecked());
        reverse.setChecked(reverseVolumePageTurn);
        summary.setText(reverseVolumePageTurn ? R.string.next_page_volume_up : R.string.next_page_volume_down);
        volume.setOnCheckedChangeListener((button, checked) -> {
            Global.setVolumeOverride(this, checked);
            reverse.setEnabled(checked);
        });
        reverse.setOnCheckedChangeListener((button, checked) -> {
            reverseVolumePageTurn = checked;
            preferences.edit().putBoolean(REVERSE_VOLUME_PAGE_TURN_KEY, checked).apply();
            summary.setText(checked ? R.string.next_page_volume_up : R.string.next_page_volume_down);
        });
    }

    private int getReaderTapAction(@NonNull SharedPreferences preferences) {
        String key = readerTapActionPreferenceKey();
        try {
            if (!preferences.contains(key) && preferences.contains(Global.READER_TAP_ACTION_KEY)) {
                key = Global.READER_TAP_ACTION_KEY;
            }
            if (preferences.contains(key)) {
                int value = preferences.getInt(key, READER_TAP_CONTROLS);
                return value >= READER_TAP_CONTROLS && value <= READER_TAP_NONE ? value : READER_TAP_CONTROLS;
            }
        } catch (ClassCastException ignored) {
            return READER_TAP_CONTROLS;
        }
        return Global.isButtonChangePage() ? READER_TAP_EDGE : READER_TAP_CONTROLS;
    }

    @NonNull
    private String readerTapActionPreferenceKey() {
        return gallery != null && gallery.getId() > 0
            ? READER_TAP_ACTION_KEY_PREFIX + gallery.getId() : Global.READER_TAP_ACTION_KEY;
    }

    private void setReaderTapAction(int value) {
        readerTapAction = value >= READER_TAP_CONTROLS && value <= READER_TAP_NONE
            ? value : READER_TAP_CONTROLS;
        getSharedPreferences("Settings", 0).edit()
            .putInt(readerTapActionPreferenceKey(), readerTapAction).apply();
        if (gallery == null || gallery.getId() <= 0) {
            Global.setButtonChangePage(this, readerTapAction == READER_TAP_EDGE);
        }
    }

    public void onReaderScaleChanged(float scale) {
        if (continuousMode || gallery == null || gallery.getId() <= 0 || scale < 0.1f || scale > 8f) return;
        readerZoomScale = scale;
        getSharedPreferences("Settings", 0).edit()
            .putFloat(READER_ZOOM_SCALE_KEY_PREFIX + gallery.getId(), scale).apply();
    }

    private void bindAdjustment(@NonNull Slider slider, @NonNull TextView valueView, int value,
                                @NonNull IntConsumer setter, @NonNull boolean[] updatingPresetControls) {
        int safeValue = ReaderImageFilter.sanitizeAdjustment(value);
        slider.setValueTo(200f);
        slider.setValue(safeValue + 100);
        slider.setLabelFormatter(progress -> getString(R.string.display_integer, Math.round(progress) - 100));
        updateAdjustmentLabel(valueView, safeValue);
        slider.addOnChangeListener((changedSlider, progress, fromUser) -> {
            int current = ReaderImageFilter.sanitizeAdjustment(Math.round(progress) - 100);
            updateAdjustmentLabel(valueView, current);
            if (!updatingPresetControls[0]) setter.accept(current);
        });
    }

    private void updateAdjustmentLabel(@NonNull TextView valueView, int value) {
        valueView.setText(getString(R.string.reader_adjustment_value, value));
    }

    private void setReaderBrightness(int value) {
        readerBrightness = ReaderImageFilter.sanitizeAdjustment(value);
        getSharedPreferences("Settings", 0).edit().putInt(readerBrightnessPreferenceKey(), readerBrightness).apply();
        applyReaderAdjustments();
    }

    private void setReaderContrast(int value) {
        readerContrast = ReaderImageFilter.sanitizeAdjustment(value);
        getSharedPreferences("Settings", 0).edit().putInt(readerContrastPreferenceKey(), readerContrast).apply();
        applyReaderAdjustments();
    }

    private void setReaderSaturation(int value) {
        readerSaturation = ReaderImageFilter.sanitizeAdjustment(value);
        getSharedPreferences("Settings", 0).edit().putInt(readerSaturationPreferenceKey(), readerSaturation).apply();
        applyReaderAdjustments();
    }

    private void applyReaderPreset(int preset) {
        int background = READER_BACKGROUND_AUTO;
        int filter = ReaderImageFilter.NONE;
        boolean crop = false;
        int brightness = 0;
        int contrast = 0;
        int saturation = 0;
        if (preset == READER_PRESET_NIGHT) {
            background = READER_BACKGROUND_BLACK;
            brightness = -12;
            contrast = 8;
            saturation = -8;
        } else if (preset == READER_PRESET_SCAN) {
            background = READER_BACKGROUND_WHITE;
            filter = ReaderImageFilter.GRAYSCALE;
            crop = true;
            brightness = 4;
            contrast = 18;
            saturation = -100;
        }
        readerBrightness = brightness;
        readerContrast = contrast;
        readerSaturation = saturation;
        readerFilterMode = filter;
        readerAutoCrop = crop;
        getSharedPreferences("Settings", 0).edit()
            .putInt(readerBrightnessPreferenceKey(), brightness)
            .putInt(readerContrastPreferenceKey(), contrast)
            .putInt(readerSaturationPreferenceKey(), saturation)
            .putInt(readerFilterPreferenceKey(), filter)
            .putBoolean(readerAutoCropPreferenceKey(), crop)
            .putInt(readerBackgroundPreferenceKey(), background)
            .apply();
        applyReaderBackground();
        applyReaderFilterMode();
        applyReaderAutoCrop();
        applyReaderAdjustments();
    }

    @NonNull
    private String readerBrightnessPreferenceKey() {
        return gallery != null && gallery.getId() > 0 ? READER_BRIGHTNESS_KEY_PREFIX + gallery.getId() : READER_BRIGHTNESS_KEY;
    }

    @NonNull
    private String readerContrastPreferenceKey() {
        return gallery != null && gallery.getId() > 0 ? READER_CONTRAST_KEY_PREFIX + gallery.getId() : READER_CONTRAST_KEY;
    }

    @NonNull
    private String readerSaturationPreferenceKey() {
        return gallery != null && gallery.getId() > 0 ? READER_SATURATION_KEY_PREFIX + gallery.getId() : READER_SATURATION_KEY;
    }

    private int backgroundId(int value) {
        return value == READER_BACKGROUND_BLACK ? R.id.reader_background_black
            : value == READER_BACKGROUND_GRAY ? R.id.reader_background_gray
            : value == READER_BACKGROUND_WHITE ? R.id.reader_background_white : R.id.reader_background_auto;
    }

    private int readerOrientationId(int value) {
        return value == READER_ORIENTATION_PORTRAIT ? R.id.reader_orientation_portrait
            : value == READER_ORIENTATION_LANDSCAPE ? R.id.reader_orientation_landscape
            : R.id.reader_orientation_system;
    }

    private int readerTapActionId(int value) {
        return value == READER_TAP_EDGE ? R.id.reader_tap_action_edge
            : value == READER_TAP_NONE ? R.id.reader_tap_action_none : R.id.reader_tap_action_controls;
    }

    private int scaleId(int value) {
        return value == ReaderScaleMode.FIT_SCREEN ? R.id.reader_scale_screen
            : value == ReaderScaleMode.FIT_WIDTH ? R.id.reader_scale_width
            : value == ReaderScaleMode.FIT_HEIGHT ? R.id.reader_scale_height
            : value == ReaderScaleMode.FILL ? R.id.reader_scale_fill
            : value == ReaderScaleMode.ORIGINAL ? R.id.reader_scale_original : R.id.reader_scale_smart;
    }

    private int filterId(int value) {
        return value == ReaderImageFilter.GRAYSCALE ? R.id.reader_filter_grayscale
            : value == ReaderImageFilter.INVERT ? R.id.reader_filter_invert
            : value == ReaderImageFilter.SEPIA ? R.id.reader_filter_sepia : R.id.reader_filter_none;
    }

    private int spreadId(int value) {
        return value == SPREAD_MODE_DOUBLE ? R.id.reader_spread_double
            : value == SPREAD_MODE_AUTO ? R.id.reader_spread_auto : R.id.reader_spread_single;
    }

    public int readerBackgroundColor() {
        int color = getReaderBackground() == READER_BACKGROUND_BLACK ? android.R.color.black
            : getReaderBackground() == READER_BACKGROUND_GRAY ? R.color.theme_reader_gray_background
            : getReaderBackground() == READER_BACKGROUND_WHITE ? android.R.color.white
            : R.color.theme_reader_background;
        return getColor(color);
    }

    private void applyReaderBackground() {
        int resolved = readerBackgroundColor();
        mViewPager.setBackgroundColor(resolved);
        continuousReader.applyReaderBackground(resolved);
        for (Fragment fragment : getSupportFragmentManager().getFragments()) {
            if (fragment instanceof ReaderBoundaryFragment)
                ((ReaderBoundaryFragment) fragment).applyReaderBackground(resolved);
        }
    }

    private void applyReaderScaleMode() {
        for (Fragment fragment : getSupportFragmentManager().getFragments()) {
            if (fragment instanceof ZoomFragment) ((ZoomFragment) fragment).setScaleMode(readerScaleMode);
            else if (fragment instanceof DoublePageFragment) ((DoublePageFragment) fragment).setScaleMode(readerScaleMode);
        }
    }

    private void applyReaderFilterMode() {
        if (continuousMode) {
            ContinuousPageAdapter adapter = continuousReader.getPageAdapter();
            if (adapter != null) adapter.setFilterMode(readerFilterMode);
            return;
        }
        for (Fragment fragment : getSupportFragmentManager().getFragments()) {
            if (fragment instanceof ZoomFragment) {
                ((ZoomFragment) fragment).setFilterMode(readerFilterMode);
            } else if (fragment instanceof DoublePageFragment) {
                ((DoublePageFragment) fragment).setFilterMode(readerFilterMode);
            }
        }
    }

    private void applyReaderAutoCrop() {
        if (continuousMode) {
            ContinuousPageAdapter adapter = continuousReader.getPageAdapter();
            if (adapter != null) adapter.setAutoCrop(readerAutoCrop);
            return;
        }
        for (Fragment fragment : getSupportFragmentManager().getFragments()) {
            if (fragment instanceof ZoomFragment) {
                ((ZoomFragment) fragment).setAutoCrop(readerAutoCrop);
            } else if (fragment instanceof DoublePageFragment) {
                ((DoublePageFragment) fragment).setAutoCrop(readerAutoCrop);
            }
        }
    }

    private void applyReaderAdjustments() {
        if (continuousMode) {
            ContinuousPageAdapter adapter = continuousReader.getPageAdapter();
            if (adapter != null) adapter.setAdjustments(readerBrightness, readerContrast, readerSaturation);
            return;
        }
        for (Fragment fragment : getSupportFragmentManager().getFragments()) {
            if (fragment instanceof ZoomFragment) {
                ((ZoomFragment) fragment).setAdjustments(readerBrightness, readerContrast, readerSaturation);
            } else if (fragment instanceof DoublePageFragment) {
                ((DoublePageFragment) fragment).setAdjustments(
                    readerBrightness, readerContrast, readerSaturation);
            }
        }
    }

    private void toggleAutoScroll() {
        if (!continuousMode) return;
        if (autoScrolling) stopAutoScroll();
        else startAutoScroll();
    }

    private AutoScrollPageState autoScrollPageState() {
        if (!(readerNavigation instanceof ContinuousReaderNavigation)) return AutoScrollPageState.ERROR;
        ContinuousReaderNavigation navigation = (ContinuousReaderNavigation) readerNavigation;
        View page = navigation.firstVisiblePageView();
        if (page == null) return AutoScrollPageState.WAITING;
        View status = page.findViewById(R.id.continuous_page_status);
        android.widget.ImageView image = page.findViewById(R.id.continuous_page_image);
        if (status == null || image == null) return AutoScrollPageState.ERROR;
        if (status.getVisibility() == View.GONE && image.getDrawable() != null) {
            return !navigation.isPositionRestored()
                ? AutoScrollPageState.WAITING : AutoScrollPageState.READY;
        }
        View error = page.findViewById(R.id.continuous_page_error);
        return status.getVisibility() == View.VISIBLE && error != null && error.getVisibility() == View.VISIBLE
            ? AutoScrollPageState.ERROR : AutoScrollPageState.WAITING;
    }

    private void startAutoScroll() {
        if (!continuousMode || autoScrolling) return;
        AutoScrollPageState state = autoScrollPageState();
        if (state == AutoScrollPageState.ERROR || state == AutoScrollPageState.READY
            && ((ContinuousReaderNavigation) readerNavigation).forwardContentScrollRemaining() == 0) return;
        autoScrolling = true;
        autoScrollLastFrame = 0;
        autoScrollRemainder = 0f;
        autoScrollButton.setImageResource(R.drawable.ic_pause);
        autoScrollButton.setContentDescription(getString(R.string.reader_auto_scroll_stop));
        continuousZoomViewport.setOnAutoScrollTapListener(this::toggleReaderControls);
        setReaderControlsHidden(true);
        readerHandler.post(autoScrollTask);
    }

    private void stopAutoScroll() {
        if (!autoScrolling) return;
        autoScrolling = false;
        autoScrollLastFrame = 0;
        autoScrollRemainder = 0f;
        readerHandler.removeCallbacks(autoScrollTask);
        if (continuousZoomViewport != null) continuousZoomViewport.setOnAutoScrollTapListener(null);
        if (autoScrollButton != null) {
            autoScrollButton.setImageResource(R.drawable.ic_play);
            autoScrollButton.setContentDescription(getString(R.string.reader_auto_scroll_start));
        }
    }

    private void showAutoScrollSpeedDialog() {
        new MaterialAlertDialogBuilder(this)
            .setTitle(R.string.reader_auto_scroll_speed)
            .setSingleChoiceItems(R.array.reader_auto_scroll_speeds, autoScrollSpeedIndex, (dialog, which) -> {
                autoScrollSpeedIndex = Math.max(0, Math.min(AUTO_SCROLL_SPEEDS.length - 1, which));
                getSharedPreferences("Settings", 0).edit()
                    .putInt(AUTO_SCROLL_SPEED_PIXELS_KEY, AUTO_SCROLL_SPEEDS[autoScrollSpeedIndex]).apply();
                dialog.dismiss();
            })
            .show();
    }

    private static int readAutoScrollSpeed(SharedPreferences preferences) {
        int speed = STANDARD_AUTO_SCROLL_SPEED;
        try {
            if (preferences.contains(AUTO_SCROLL_SPEED_PIXELS_KEY)) {
                speed = preferences.getInt(AUTO_SCROLL_SPEED_PIXELS_KEY, STANDARD_AUTO_SCROLL_SPEED);
            } else if (preferences.contains(AUTO_SCROLL_SPEED_KEY)) {
                int legacy = preferences.getInt(AUTO_SCROLL_SPEED_KEY, 2);
                speed = legacy == 0 ? 40 : legacy == 1 ? 100 : STANDARD_AUTO_SCROLL_SPEED;
            }
        } catch (ClassCastException ignored) {
            // A malformed preference falls back to the standard speed.
        }
        int nearest = 0;
        for (int index = 1; index < AUTO_SCROLL_SPEEDS.length; index++) {
            if (Math.abs((long) AUTO_SCROLL_SPEEDS[index] - speed)
                < Math.abs((long) AUTO_SCROLL_SPEEDS[nearest] - speed)) nearest = index;
        }
        return nearest;
    }

    @Override
    public boolean onCreateOptionsMenu(Menu menu) {
        // Inflate the menu; this adds items to the action bar if it is present.
        getMenuInflater().inflate(R.menu.menu_zoom, menu);
        Utility.tintMenu(this, menu);
        if (currentPagedBoundary() != null) {
            menu.findItem(R.id.save_page).setVisible(false);
            menu.findItem(R.id.share).setVisible(false);
            menu.findItem(R.id.rotate).setVisible(false);
            menu.findItem(R.id.bookmark).setVisible(false);
        }
        updateBookmarkMenu(menu.findItem(R.id.bookmark));
        updateSavedPositionMenu(menu.findItem(R.id.jump_saved_position));
        updateReaderCacheStatusMenu(menu.findItem(R.id.reader_cache_status));
        return true;
    }

    private void updateSavedPositionMenu(@Nullable MenuItem item) {
        if (item == null || gallery == null || gallery.getId() <= 0 || readerNavigation == null) {
            if (item != null) item.setVisible(false);
            return;
        }
        ReadingPosition saved = Queries.ReadingProgressTable.fromId(gallery.getId());
        if (saved == null) {
            item.setVisible(false);
            return;
        }
        ReadingPosition current = currentPosition();
        boolean different = current == null || saved.page != current.page
            || continuousMode && Math.abs(saved.offset - current.offset) > 0.01f;
        item.setVisible(different);
    }

    private void jumpSavedPosition() {
        if (gallery == null || gallery.getId() <= 0) return;
        ReadingPosition saved = Queries.ReadingProgressTable.fromId(gallery.getId());
        if (saved == null) return;
        if (continuousMode) ((ContinuousReaderNavigation) readerNavigation).goToPosition(saved);
        else changePage(saved.page - 1);
    }

    private void updateBookmarkMenu(@Nullable MenuItem item) {
        if (item == null || gallery == null) return;
        boolean bookmarked = gallery.getId() > 0
            && Queries.ResumeTable.pageFromId(gallery.getId()) == readerNavigation.currentPage() + 1;
        item.setIcon(bookmarked ? R.drawable.ic_bookmark : R.drawable.ic_bookmark_border);
    }

    private void accumulateVisibleWait(long millis) {
        if (visibleWaitSamples < Long.MAX_VALUE) visibleWaitSamples++;
        visibleWaitMillis = visibleWaitMillis > Long.MAX_VALUE - millis
            ? Long.MAX_VALUE : visibleWaitMillis + millis;
    }

    private void flushVisibleWaitStats() {
        long samples = visibleWaitSamples;
        long millis = visibleWaitMillis;
        if (samples == 0) return;
        visibleWaitSamples = 0;
        visibleWaitMillis = 0;
        Context application = getApplicationContext();
        ReaderPrefetchStatsStore.executeIo(() -> {
            try (ReaderPrefetchStatsStore store = ReaderPrefetchStatsStore.open(application)) {
                store.recordVisibleWaitTotals(samples, millis);
            } catch (RuntimeException error) {
                LogUtility.w("Unable to save reader wait metrics", error);
            }
        });
    }

    private int currentWaitMode() {
        return continuousMode ? 2 : doublePageMode ? 1 : 0;
    }

    private int currentWaitTarget() {
        int page = readerNavigation.currentPage();
        return doublePageMode && !continuousMode
            ? SpreadReaderNavigation.firstPageForSpread(
                SpreadReaderNavigation.spreadForPage(page, gallery.getPageCount()), gallery.getPageCount())
            : page;
    }

    private void beginVisibleWait() {
        if (!readerResumed || switchingReaderMode || readerNavigation == null || gallery == null) return;
        if (currentPagedBoundary() != null) return;
        int target = currentWaitTarget();
        if (target < 0 || target >= gallery.getPageCount()) return;
        int mode = currentWaitMode();
        if (mode == 2 && !isContinuousPageVisible(target)) {
            visibleWaitTracker.cancel();
            visibleWaitTarget = -1;
            return;
        }
        if (target == visibleWaitTarget && mode == visibleWaitMode) return;
        visibleWaitTarget = target;
        visibleWaitMode = mode;
        ReaderPageLoadState state = currentVisiblePageState(target, mode);
        visibleWaitTracker.begin(SystemClock.elapsedRealtime(), state == ReaderPageLoadState.READY,
            state == ReaderPageLoadState.FAILED);
    }

    private void updateVisibleWait() {
        if (!readerResumed || switchingReaderMode || readerNavigation == null || gallery == null
            || visibleWaitTarget != currentWaitTarget() || visibleWaitMode != currentWaitMode()) return;
        if (visibleWaitMode == 2 && !isContinuousPageVisible(visibleWaitTarget)) {
            visibleWaitTracker.cancel();
            visibleWaitTarget = -1;
            return;
        }
        ReaderPageLoadState state = currentVisiblePageState(visibleWaitTarget, visibleWaitMode);
        visibleWaitTracker.update(SystemClock.elapsedRealtime(), state == ReaderPageLoadState.READY,
            state == ReaderPageLoadState.FAILED);
    }

    private boolean isContinuousPageVisible(int page) {
        return ((ContinuousReaderNavigation) readerNavigation).isPageVisible(page);
    }

    private ReaderPageLoadState currentVisiblePageState(int page, int mode) {
        if (mode == 2) {
            ContinuousPageAdapter adapter = continuousReader.getPageAdapter();
            RecyclerView.ViewHolder holder = adapter == null ? null : adapter.findPageHolder(page);
            return holder == null ? ReaderPageLoadState.LOADING : adapter.pageLoadState(holder);
        }
        ReaderPageLoadState first = pagedLoadState(page);
        if (mode != 1) return first;
        int spread = SpreadReaderNavigation.spreadForPage(page, gallery.getPageCount());
        int secondPage = SpreadReaderNavigation.secondPageForSpread(spread, gallery.getPageCount());
        if (secondPage < 0) return first;
        ReaderPageLoadState second = pagedLoadState(secondPage);
        if (first == ReaderPageLoadState.FAILED || second == ReaderPageLoadState.FAILED)
            return ReaderPageLoadState.FAILED;
        return first == ReaderPageLoadState.READY && second == ReaderPageLoadState.READY
            ? ReaderPageLoadState.READY : ReaderPageLoadState.LOADING;
    }

    private ReaderPageLoadState pagedLoadState(int page) {
        ZoomFragment fragment = getActualFragment(page);
        return fragment == null ? ReaderPageLoadState.LOADING : fragment.getPageLoadState();
    }

    public void onReaderPageCacheOriginChanged(int page) {
        if (switchingReaderMode) return;
        updateVisibleWait();
        readerHandler.removeCallbacks(visibleWaitRefresh);
        readerHandler.post(visibleWaitRefresh);
        if (readerNavigation == null || page != readerNavigation.currentPage()) return;
        updateReaderCacheStatusMenu();
    }

    public void onReaderPageLoadInvalidated(int page) {
        if (!readerResumed || switchingReaderMode || visibleWaitTarget < 0 || gallery == null) return;
        int secondPage = visibleWaitMode == 1
            ? SpreadReaderNavigation.secondPageForSpread(
                SpreadReaderNavigation.spreadForPage(visibleWaitTarget, gallery.getPageCount()),
                gallery.getPageCount()) : -1;
        if (page == visibleWaitTarget || page == secondPage) visibleWaitTracker.cancel();
    }

    private void updateReaderCacheStatusMenu() {
        if (toolbar == null) return;
        updateReaderCacheStatusMenu(toolbar.getMenu().findItem(R.id.reader_cache_status));
    }

    private void updateReaderCacheStatusMenu(@Nullable MenuItem item) {
        if (item != null) item.setVisible(currentReaderCacheOrigin() != null);
    }

    @Nullable
    private ReaderCacheOrigin currentReaderCacheOrigin() {
        if (gallery == null || readerNavigation == null) return null;
        int page = readerNavigation.currentPage();
        if (page < 0 || page >= gallery.getPageCount()) return null;
        if (continuousMode) {
            ContinuousPageAdapter adapter = continuousReader.getPageAdapter();
            RecyclerView.ViewHolder holder = adapter == null ? null : adapter.findPageHolder(page);
            return holder == null ? null : adapter.cacheOrigin(holder);
        }
        ZoomFragment fragment = getActualFragment();
        return fragment == null ? null : fragment.getCacheOrigin();
    }

    private void showReaderCacheStatus() {
        ReaderCacheOrigin origin = currentReaderCacheOrigin();
        if (origin == null) {
            updateReaderCacheStatusMenu();
            return;
        }
        BottomSheetDialog dialog = new BottomSheetDialog(this);
        dialog.setContentView(R.layout.reader_cache_status_sheet);
        TextView detail = Objects.requireNonNull(dialog.findViewById(R.id.reader_cache_status_detail));
        detail.setText(origin.descriptionResource());
        dialog.setOnShowListener(ignored -> dialog.getBehavior().setState(BottomSheetBehavior.STATE_EXPANDED));
        dialog.show();
    }

    private void toggleCurrentBookmark() {
        if (gallery == null || gallery.getId() <= 0 || readerNavigation == null) return;
        int id = gallery.getId();
        int page = readerNavigation.currentPage() + 1;
        if (Queries.ResumeTable.pageFromId(id) == page) Queries.ResumeTable.remove(id);
        else Queries.ResumeTable.insert(id, page);
        invalidateOptionsMenu();
    }

    private void showReaderBookmarks() {
        if (gallery == null || gallery.getId() <= 0) {
            Toast.makeText(this, R.string.reader_bookmarks_unavailable, Toast.LENGTH_SHORT).show();
            return;
        }
        BottomSheetDialog dialog = new BottomSheetDialog(this);
        dialog.setContentView(R.layout.reader_bookmarks_sheet);
        Button add = Objects.requireNonNull(dialog.findViewById(R.id.reader_bookmark_add));
        View empty = Objects.requireNonNull(dialog.findViewById(R.id.reader_bookmarks_empty));
        RecyclerView list = Objects.requireNonNull(dialog.findViewById(R.id.reader_bookmark_list));
        List<ReaderBookmark> bookmarks = Queries.ReaderBookmarkTable.getForGallery(gallery.getId());
        empty.setVisibility(bookmarks.isEmpty() ? View.VISIBLE : View.GONE);
        list.setLayoutManager(new LinearLayoutManager(this));
        ReaderBookmarkAdapter adapter = new ReaderBookmarkAdapter(bookmarks, bookmark -> {
            changePage(bookmark.page - 1);
            dialog.dismiss();
        }, bookmark -> {
            Queries.ReaderBookmarkTable.delete(bookmark.id);
            int index = bookmarks.indexOf(bookmark);
            if (index >= 0) {
                bookmarks.remove(index);
                list.getAdapter().notifyItemRemoved(index);
            }
            empty.setVisibility(bookmarks.isEmpty() ? View.VISIBLE : View.GONE);
        });
        list.setAdapter(adapter);
        add.setOnClickListener(view -> showAddReaderBookmarkDialog(dialog));
        dialog.setOnShowListener(ignored -> dialog.getBehavior().setState(BottomSheetBehavior.STATE_EXPANDED));
        dialog.show();
    }

    private void showAddReaderBookmarkDialog(@NonNull BottomSheetDialog parent) {
        if (gallery == null || gallery.getId() <= 0) return;
        View fields = getLayoutInflater().inflate(R.layout.dialog_reader_bookmark, null);
        android.widget.EditText title = fields.findViewById(R.id.reader_bookmark_title);
        title.setText(getString(R.string.reader_bookmark_default_title, readerNavigation.currentPage() + 1));
        android.widget.EditText note = fields.findViewById(R.id.reader_bookmark_note);
        new MaterialAlertDialogBuilder(this)
            .setTitle(R.string.reader_bookmark_add)
            .setView(fields)
            .setPositiveButton(R.string.ok, (dialog, which) -> {
                Queries.ReaderBookmarkTable.upsert(gallery.getId(), readerNavigation.currentPage() + 1,
                    title.getText().toString(), note.getText().toString());
                parent.dismiss();
                showReaderBookmarks();
            })
            .setNegativeButton(R.string.cancel, null)
            .show();
    }

    @Override
    public boolean onOptionsItemSelected(MenuItem item) {
        stopAutoScroll();
        // Handle action bar item clicks here. The action bar will
        // automatically handle clicks on the Home/Up button, so long
        // as you specify a parent activity in AndroidManifest.xml.
        int id = item.getItemId();
        if (id == R.id.reader_cache_status) {
            showReaderCacheStatus();
        } else if (id == R.id.rotate) {
            if (continuousMode) {
                int page = readerNavigation.currentPage();
                ContinuousPageAdapter adapter = continuousReader.getPageAdapter();
                RecyclerView.ViewHolder holder = adapter == null ? null : adapter.findPageHolder(page);
                ReadingPosition position = currentPosition();
                if (holder == null || position == null || !adapter.rotate(holder)) showPageUnavailable();
                else ((ContinuousReaderNavigation) readerNavigation).goToPosition(position);
            } else {
                ZoomFragment fragment = getActualFragment();
                if (fragment == null || fragment.getView() == null) showPageUnavailable();
                else fragment.rotate();
            }
        } else if (id == R.id.save_page) {
            if (continuousMode) {
                int page = readerNavigation.currentPage();
                Object source = continuousPageSource(page);
                if (source == null) showPageUnavailable();
                else confirmOriginalExport(page, () -> saveContinuousPage(page, source));
            } else if (getAvailablePageImage() == null) {
                showPageUnavailable();
            } else if (Global.hasStoragePermission(this)) {
                downloadPage();
            } else requestStorage();
        } else if (id == R.id.share) {
            if (continuousMode) {
                int page = readerNavigation.currentPage();
                Object source = continuousPageSource(page);
                if (source == null) showPageUnavailable();
                else confirmOriginalExport(page, () -> {
                    if (gallery.getId() <= 0) exportContinuousPage(page, source, true, false);
                    else openContinuousShareDialog(page, source);
                });
            } else if (getAvailablePageImage() == null) showPageUnavailable();
            else if (gallery.getId() <= 0) sendImage(false);
            else openSendImageDialog();
        } else if (id == android.R.id.home) {
            finish();
            return true;
        } else if (id == R.id.bookmark) {
            toggleCurrentBookmark();
        } else if (id == R.id.scrollType) {
            changeScrollTypeDialog();
        } else if (id == R.id.jump_first_page) {
            changePage(0);
        } else if (id == R.id.jump_last_page) {
            changePage(readerNavigation.pageCount() - 1);
        } else if (id == R.id.jump_saved_position) {
            jumpSavedPosition();
        } else if (id == R.id.reader_bookmarks) {
            showReaderBookmarks();
        }

        return super.onOptionsItemSelected(item);
    }

    private void openSendImageDialog() {
        MaterialAlertDialogBuilder builder = new MaterialAlertDialogBuilder(this);
        builder.setPositiveButton(R.string.yes, (dialog, which) -> sendImage(true))
            .setNegativeButton(R.string.no, (dialog, which) -> sendImage(false))
            .setCancelable(true).setTitle(R.string.send_with_title)
            .setMessage(R.string.caption_send_with_title)
            .show();
    }

    private void confirmOriginalExport(int page, @NonNull Runnable action) {
        if (continuousRotations.angle(page) == 0) {
            action.run();
            return;
        }
        new MaterialAlertDialogBuilder(this)
            .setMessage(R.string.reader_export_original_rotation)
            .setPositiveButton(R.string.yes, (dialog, which) -> action.run())
            .setNegativeButton(R.string.no, null)
            .show();
    }

    private void saveContinuousPage(int page, @NonNull Object source) {
        if (Global.hasStoragePermission(this)) exportContinuousPage(page, source, false, false);
        else {
            pendingContinuousSave = page;
            pendingContinuousSource = source;
            requestStorage();
        }
    }

    private void openContinuousShareDialog(int page, @NonNull Object source) {
        new MaterialAlertDialogBuilder(this)
            .setPositiveButton(R.string.yes, (dialog, which) -> exportContinuousPage(page, source, true, true))
            .setNegativeButton(R.string.no, (dialog, which) -> exportContinuousPage(page, source, true, false))
            .setCancelable(true).setTitle(R.string.send_with_title)
            .setMessage(R.string.caption_send_with_title)
            .show();
    }

    private void requestStorage() {
        requestPermissions(new String[]{Manifest.permission.WRITE_EXTERNAL_STORAGE, Manifest.permission.READ_EXTERNAL_STORAGE}, 1);
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, @NonNull String[] permissions, @NonNull int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        Global.initStorage(this);
        if (requestCode == 1) {
            int page = pendingContinuousSave;
            Object source = pendingContinuousSource;
            pendingContinuousSave = -1;
            pendingContinuousSource = null;
            if (grantResults.length > 0 && grantResults[0] == PackageManager.PERMISSION_GRANTED) {
                if (page >= 0 && source != null) exportContinuousPage(page, source, false, false);
                else if (page >= 0) showPageUnavailable();
                else downloadPage();
            }
        }

    }

    private ZoomFragment getActualFragment() {
        return currentPagedBoundary() == null ? getActualFragment(readerNavigation.currentPage()) : null;
    }

    public void showPageActions(View anchor, int page) {
        if (tapZonePreview != null || gallery == null || page < 0 || page >= gallery.getPageCount()) return;
        stopAutoScroll();
        File localSource = directory == null ? null : directory.getPage(page + 1);
        if (directory != null) {
            ContinuousPageAdapter adapter = continuousMode ? continuousReader.getPageAdapter() : null;
            if (adapter != null) localSource = adapter.localPageSource(page);
            else {
                ZoomFragment fragment = getActualFragment(page);
                if (fragment != null) localSource = fragment.getLocalPageSource();
            }
        }
        pageActions.show(anchor, new PageActionTarget(gallery, directory, page + 1, localSource),
            new PageActions.Renderer() {
                @Override public ReaderPageLoadState state(int selected) {
                    return currentVisiblePageState(selected - 1, continuousMode ? 2 : 0);
                }
                @Override public boolean rotate(int selected) {
                    if (state(selected) != ReaderPageLoadState.READY) return false;
                    if (continuousMode) {
                        ContinuousPageAdapter adapter = continuousReader.getPageAdapter();
                        RecyclerView.ViewHolder holder = adapter == null ? null : adapter.findPageHolder(selected - 1);
                        return holder != null && adapter.rotate(holder);
                    }
                    ZoomFragment fragment = getActualFragment(selected - 1);
                    if (fragment == null) return false;
                    fragment.rotate();
                    return true;
                }
                @Override public void retry(int selected) {
                    if (continuousMode) {
                        ContinuousPageAdapter adapter = continuousReader.getPageAdapter();
                        if (adapter != null) adapter.retryPage(selected - 1);
                    } else {
                        ZoomFragment fragment = getActualFragment(selected - 1);
                        if (fragment != null) fragment.retryPage();
                    }
                }
            }, () -> findViewById(R.id.reader_settings).performClick());
    }

    private void makeNearRequests(int newPage) {
        requestVisiblePages(newPage);
        readerHandler.postDelayed(() -> {
            if (actualPage == newPage && !continuousMode && !switchingReaderMode)
                requestVisiblePages(newPage);
        }, 50);
    }

    private void requestVisiblePages(int newPage) {
        int[] range = visiblePageRange(newPage);
        for (int page = range[0]; page <= range[1]; page++) {
            ZoomFragment fragment = getActualFragment(page);
            if (fragment != null) fragment.loadImage(Priority.IMMEDIATE);
        }
    }

    private void clearFarRequests(int oldPage, int newPage) {
        if (oldPage == newPage) return;
        int[] oldRange = visiblePageRange(oldPage);
        int[] newRange = visiblePageRange(newPage);
        for (int page = oldRange[0]; page <= oldRange[1]; page++) {
            if (page >= newRange[0] && page <= newRange[1]) continue;
            ZoomFragment fragment = getActualFragment(page);
            if (fragment != null) fragment.cancelRequest();
        }
    }

    private int[] visiblePageRange(int page) {
        if (doublePageMode && !continuousMode) {
            int spread = SpreadReaderNavigation.spreadForPage(page, gallery.getPageCount());
            return new int[]{SpreadReaderNavigation.firstPageForSpread(spread, gallery.getPageCount()),
                SpreadReaderNavigation.secondPageForSpread(spread, gallery.getPageCount())};
        }
        return new int[]{page, page};
    }

    @NonNull
    private ReaderPrefetchQueue createPrefetchQueue() {
        return new ReaderPrefetchQueue((page, sourceKey, onComplete) -> {
            if (prefetchByteBudget.remainingBytes() <= 0) {
                onComplete.finish(false);
                return () -> false;
            }
            Object source = prefetchSource(page);
            RequestManager manager = GlideX.with(getApplicationContext());
            if (source == null || manager == null) {
                onComplete.finish(false);
                return () -> false;
            }
            String scheme = Uri.parse(source.toString()).getScheme();
            Object model = source;
            if ("http".equalsIgnoreCase(scheme) || "https".equalsIgnoreCase(scheme)) {
                LazyHeaders headers = new LazyHeaders.Builder()
                    .addHeader(ReaderPrefetchByteBudget.TOKEN_HEADER, prefetchByteBudget.token())
                    .build();
                model = new GlideUrl(source.toString(), headers);
            }
            FutureTarget<File> target = manager.downloadOnly().load(model)
                .diskCacheStrategy(DiskCacheStrategy.DATA).priority(Priority.LOW).submit();
            AtomicBoolean cancelled = new AtomicBoolean();
            Future<?> watcher = READER_PREFETCH_EXECUTOR.submit(() -> {
                boolean successful = false;
                try {
                    target.get();
                    successful = true;
                } catch (Exception ignored) {
                } finally {
                    manager.clear(target);
                    boolean result = successful;
                    if (!cancelled.get()) readerHandler.post(() -> onComplete.finish(result));
                }
            });
            return () -> {
                cancelled.set(true);
                watcher.cancel(true);
                boolean requestCancelled = target.cancel(true);
                manager.clear(target);
                return requestCancelled;
            };
        });
    }

    @Nullable
    private Object prefetchSource(int page) {
        if (gallery == null || page < 0 || page >= gallery.getPageCount()) return null;
        return ContinuousPageAdapter.pageSource(gallery, directory, page);
    }

    private void updateReaderPrefetch(int oldPage, int newPage) {
        if (prefetchQueue == null) return;
        if (newPage != oldPage) prefetchDirection = newPage > oldPage ? 1 : -1;
        if (!readerResumed || prefetchSuspendedForMemory || readerStorageLow || continuousMode
            || isFinishing() || isDestroyed()) {
            prefetchQueue.cancelAll();
            return;
        }
        SharedPreferences preferences = getSharedPreferences("Settings", Context.MODE_PRIVATE);
        String value = preferences.getString(getString(R.string.preference_key_reader_prefetch), "4");
        int pageCount = ReaderPrefetchPlan.pageCountForValue(value);
        String byteBudget = preferences.getString(getString(R.string.preference_key_reader_prefetch_byte_budget), "16");
        prefetchByteBudget.setLimit(ReaderPrefetchPlan.byteBudgetForValue(byteBudget));
        if (prefetchByteBudget.remainingBytes() <= 0) {
            prefetchQueue.cancelAll();
            return;
        }
        boolean allowMetered = preferences.getBoolean(getString(R.string.preference_key_reader_prefetch_metered), false);
        if (!ReaderPrefetchPlan.isAllowed(pageCount, allowMetered, Global.getDownloadPolicy(), NetworkUtil.getType())) {
            prefetchQueue.cancelAll();
            return;
        }
        List<ReaderPrefetchQueue.Request> requests = new java.util.ArrayList<>();
        for (Integer page : ReaderPrefetchPlan.pageWindow(gallery.getPageCount(), newPage,
            prefetchDirection, pageCount, doublePageMode && !continuousMode)) {
            Object source = prefetchSource(page);
            if (source != null) requests.add(new ReaderPrefetchQueue.Request(page, source.toString()));
        }
        prefetchQueue.update(requests);
    }

    private ZoomFragment getActualFragment(int position) {
        if (doublePageMode && !continuousMode) {
            int spread = SpreadReaderNavigation.spreadForPage(position, gallery.getPageCount());
            Fragment fragment = getSupportFragmentManager().findFragmentByTag("f" + spread);
            return fragment instanceof DoublePageFragment
                ? ((DoublePageFragment) fragment).pageFragment(position) : null;
        }
        Fragment fragment = getSupportFragmentManager().findFragmentByTag("f" + position);
        return fragment instanceof ZoomFragment ? (ZoomFragment) fragment : null;
    }

    private void sendImage(boolean withText) {
        Drawable image = getAvailablePageImage();
        if (image == null) {
            showPageUnavailable();
            return;
        }
        int pageNum = readerNavigation.currentPage();
        if (!Utility.sendImage(this, image, withText ? gallery.sharePageUrl(pageNum) : null)) {
            Toast.makeText(this, R.string.send_image_error, Toast.LENGTH_SHORT).show();
        }
    }

    private void downloadPage() {
        Drawable image = getAvailablePageImage();
        if (image == null) {
            showPageUnavailable();
            return;
        }
        final File output = new File(Global.SCREENFOLDER, gallery.getId() + "-" + (readerNavigation.currentPage() + 1) + ".jpg");
        Utility.saveImage(image, output);
    }

    private Drawable getAvailablePageImage() {
        if (continuousMode) return null;
        ZoomFragment fragment = getActualFragment();
        Drawable image = fragment == null ? null : fragment.getDrawable();
        return image instanceof BitmapDrawable ? image : null;
    }

    @Nullable
    private Object continuousPageSource(int page) {
        ContinuousPageAdapter adapter = continuousReader.getPageAdapter();
        RecyclerView.ViewHolder holder = adapter == null ? null : adapter.findPageHolder(page);
        if (holder == null || DebugImageMask.isEnabled(this)) return null;
        return adapter.loadedSource(holder);
    }

    private void exportContinuousPage(int page, @NonNull Object source, boolean share, boolean withText) {
        boolean local = source instanceof File || (source instanceof Uri && "file".equals(((Uri) source).getScheme()));
        if (DebugImageMask.isEnabled(this) || (!local
            && !source.equals(ContinuousPageAdapter.pageSource(gallery, directory, page)))) {
            showPageUnavailable();
            return;
        }
        if (pageExportTask != null && !pageExportTask.isDone()) {
            Toast.makeText(this, R.string.reader_page_loading, Toast.LENGTH_SHORT).show();
            return;
        }
        Context app = getApplicationContext();
        File destination = share ? new File(app.getCacheDir(), "reader-share") : Global.SCREENFOLDER;
        if (destination == null) {
            Toast.makeText(this, R.string.download_error_storage, Toast.LENGTH_SHORT).show();
            return;
        }
        String name = gallery.getId() + "-" + (page + 1);
        boolean unique = share || gallery.getId() <= 0;
        String caption = share && withText ? gallery.sharePageUrl(page) : null;
        WeakReference<ZoomActivity> activity = new WeakReference<>(this);
        Handler main = new Handler(Looper.getMainLooper());
        Toast.makeText(this, R.string.reader_page_loading, Toast.LENGTH_SHORT).show();
        pageExportTask = PAGE_EXPORT_EXECUTOR.submit(() -> {
            try {
                ReaderPageExport.Result result = ReaderPageExport.prepare(app, source, destination, name, unique);
                if (Thread.currentThread().isInterrupted()) return;
                main.post(() -> {
                    ZoomActivity current = activity.get();
                    if (current == null || current.isFinishing() || current.isDestroyed()) return;
                    if (share) current.shareContinuousPage(result, caption);
                    else Toast.makeText(current, R.string.export_finished, Toast.LENGTH_SHORT).show();
                });
            } catch (InterruptedException exception) {
                Thread.currentThread().interrupt();
            } catch (IOException | RuntimeException exception) {
                LogUtility.e("Reader page export failed: " + exception.getClass().getSimpleName());
                main.post(() -> {
                    ZoomActivity current = activity.get();
                    if (current != null && !current.isFinishing() && !current.isDestroyed())
                        Toast.makeText(current, share ? R.string.send_image_error : R.string.download_failed, Toast.LENGTH_SHORT).show();
                });
            }
        });
    }

    private void shareContinuousPage(ReaderPageExport.Result result, @Nullable String caption) {
        try {
            Uri uri = FileProvider.getUriForFile(this, getPackageName() + ".provider", result.file);
            Intent intent = new Intent(Intent.ACTION_SEND).setType(result.mimeType)
                .putExtra(Intent.EXTRA_STREAM, uri).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            if (caption != null) intent.putExtra(Intent.EXTRA_TEXT, caption);
            startActivity(Intent.createChooser(intent, getString(R.string.share_with)));
        } catch (IllegalArgumentException | ActivityNotFoundException exception) {
            LogUtility.e("Reader share failed: " + exception.getClass().getSimpleName());
            Toast.makeText(this, R.string.send_image_error, Toast.LENGTH_SHORT).show();
        }
    }

    private void showPageUnavailable() {
        Toast.makeText(this, R.string.reader_page_unavailable, Toast.LENGTH_SHORT).show();
    }

    private void renderReaderControls(boolean animate) {
        int generation = ++controlsAnimationGeneration;
        View toolbarContainer = findViewById(R.id.reader_toolbar_container);
        View controls = findViewById(R.id.master_layout);
        if (!animate) {
            boolean showControls = !isHidden && tapZonePreview == null;
            int visibility = showControls ? View.VISIBLE : View.GONE;
            float alpha = showControls ? 1f : 0f;
            controls.setVisibility(visibility);
            toolbarContainer.setVisibility(visibility);
            view.setVisibility(visibility);
            controls.setAlpha(alpha);
            toolbarContainer.setAlpha(alpha);
            view.setAlpha(alpha);
            readerStatusOverlay.setControlsVisible(showControls);
            return;
        }
        if (!isHidden && readerStatusOverlay != null) readerStatusOverlay.setControlsVisible(true);
        controls.animate().setListener(null).cancel();
        toolbarContainer.animate().setListener(null).cancel();
        view.animate().setListener(null).cancel();
        AnimatorListenerAdapter adapter = new AnimatorListenerAdapter() {
            @Override
            public void onAnimationEnd(Animator animation) {
                if (generation == controlsAnimationGeneration && isHidden) {
                    controls.setVisibility(View.GONE);
                    toolbarContainer.setVisibility(View.GONE);
                    view.setVisibility(View.GONE);
                    if (readerStatusOverlay != null) readerStatusOverlay.setControlsVisible(false);
                }
            }
        };

        controls.setVisibility(View.VISIBLE);
        toolbarContainer.setVisibility(View.VISIBLE);
        view.setVisibility(View.VISIBLE);

        controls.animate().alpha(isHidden ? 0f : 1f).setDuration(150).start();
        view.animate().alpha(isHidden ? 0f : 1f).setDuration(150).start();
        toolbarContainer.animate().alpha(isHidden ? 0f : 1f).setDuration(150).setListener(adapter).start();
    }

    private void applyVisibilityFlag() {
        View decor = getWindow().getDecorView();
        int appearance = decor.getSystemUiVisibility()
            & (View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR | View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR);
        decor.setSystemUiVisibility((isHidden ? hideFlags : showFlags) | appearance);
    }

    private abstract class ReaderPagerAdapter extends FragmentStateAdapter {
        private static final long START_ID = Long.MAX_VALUE - 1;
        private static final long END_ID = Long.MAX_VALUE;

        ReaderPagerAdapter(ZoomActivity activity) {
            super(activity.getSupportFragmentManager(), activity.getLifecycle());
        }

        @NonNull
        @Override
        public final Fragment createFragment(int position) {
            ReaderBoundary boundary = ReaderBoundary.atPosition(position, contentCount());
            return boundary == null ? createContentFragment(position - 1) : ReaderBoundaryFragment.newInstance(boundary);
        }

        @Override
        public final int getItemCount() {
            return ReaderBoundary.itemCount(contentCount());
        }

        @Override
        public final long getItemId(int position) {
            ReaderBoundary boundary = ReaderBoundary.atPosition(position, contentCount());
            if (boundary == ReaderBoundary.START) return START_ID;
            if (boundary == ReaderBoundary.END) return END_ID;
            return position - 1L;
        }

        @Override
        public final boolean containsItem(long itemId) {
            int count = contentCount();
            return count > 0 && (itemId == START_ID || itemId == END_ID || itemId >= 0 && itemId < count);
        }

        abstract int contentCount();

        @NonNull abstract Fragment createContentFragment(int position);
    }

    public class DoublePagePagerAdapter extends ReaderPagerAdapter {
        public DoublePagePagerAdapter(ZoomActivity activity) {
            super(activity);
        }

        @NonNull
        @Override
        Fragment createContentFragment(int position) {
            int firstPage = SpreadReaderNavigation.firstPageForSpread(position, gallery.getPageCount());
            int secondPage = SpreadReaderNavigation.secondPageForSpread(position, gallery.getPageCount());
            return DoublePageFragment.newDeferredInstance(gallery, firstPage, secondPage, directory,
                readerScaleMode, readerFilterMode, readerAutoCrop,
                readerBrightness, readerContrast, readerSaturation, readerZoomScale);
        }

        @Override
        int contentCount() {
            return SpreadReaderNavigation.spreadCount(gallery.getPageCount());
        }
    }

    public class SectionsPagerAdapter extends ReaderPagerAdapter {
        public SectionsPagerAdapter(ZoomActivity activity) {
            super(activity);
        }

        @NonNull
        @Override
        Fragment createContentFragment(int position) {
            return ZoomFragment.newDeferredInstance(gallery, position, directory, readerScaleMode,
                readerFilterMode, readerAutoCrop, readerBrightness, readerContrast, readerSaturation,
                readerZoomScale);
        }

        @Override
        int contentCount() {
            return gallery.getPageCount();
        }
    }
}
