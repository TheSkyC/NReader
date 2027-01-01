// Modified for NReader by TheSkyC (2026); see NOTICE.
package com.theskyc.nreader;

import android.Manifest;
import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.Rect;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.LayerDrawable;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.Parcelable;
import android.os.SystemClock;
import android.view.Menu;
import android.view.MenuItem;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.view.ViewTreeObserver;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.inputmethod.InputMethodManager;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.CheckedTextView;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ImageView;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.app.ActionBar;
import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.content.res.AppCompatResources;
import androidx.appcompat.widget.Toolbar;
import androidx.recyclerview.widget.RecyclerView;
import androidx.recyclerview.widget.RecyclerViewAccessibilityDelegate;

import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.swiperefreshlayout.widget.SwipeRefreshLayout;

import com.google.android.material.tabs.TabLayout;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.theskyc.nreader.adapters.GalleryAdapter;
import com.theskyc.nreader.adapters.CommentAdapter;
import com.theskyc.nreader.api.OnlineFavoriteClient;
import com.theskyc.nreader.api.SimpleGallery;
import com.theskyc.nreader.api.comments.CommentsFetcher;
import com.theskyc.nreader.api.comments.Comment;
import com.theskyc.nreader.api.InspectorV3;
import com.theskyc.nreader.api.GalleryDetailRequests;
import com.theskyc.nreader.api.components.Gallery;
import com.theskyc.nreader.api.components.GenericGallery;
import com.theskyc.nreader.api.components.Tag;
import com.theskyc.nreader.api.local.LocalGallery;
import com.theskyc.nreader.async.database.Queries;
import com.theskyc.nreader.async.database.ReadingProgress;
import com.theskyc.nreader.async.database.TagTranslationCatalog;
import com.theskyc.nreader.async.downloader.DownloadGalleryV2;
import com.theskyc.nreader.components.GalleryOpenGate;
import com.theskyc.nreader.components.classes.ReadingPosition;
import com.theskyc.nreader.components.activities.BaseActivity;
import com.theskyc.nreader.components.feedback.FeedbackCenter;
import com.theskyc.nreader.components.activities.AccountReauthCoordinator;
import com.theskyc.nreader.components.feedback.FeedbackMessage;
import com.theskyc.nreader.components.reader.PageActions;
import com.theskyc.nreader.components.status.Status;
import com.theskyc.nreader.components.status.StatusColorPickerDialog;
import com.theskyc.nreader.components.status.StatusManager;
import com.theskyc.nreader.components.status.StatusNameInput;
import com.theskyc.nreader.components.views.ContextActionMenu;
import com.theskyc.nreader.components.views.GalleryReadingActions;
import com.theskyc.nreader.components.views.GalleryTitleMenu;
import com.theskyc.nreader.components.views.RangeSelector;
import com.theskyc.nreader.components.widgets.CustomGridLayoutManager;
import com.theskyc.nreader.components.widgets.GalleryTabSwipeLayout;
import com.theskyc.nreader.settings.AuthStore;
import com.theskyc.nreader.settings.AuthSessionStore;
import com.theskyc.nreader.settings.DefaultDialogs;
import com.theskyc.nreader.settings.DownloadPreferences;
import com.theskyc.nreader.settings.Favorites;
import com.theskyc.nreader.settings.Global;
import com.theskyc.nreader.settings.TagLanguage;
import com.theskyc.nreader.utility.LocalizedDateTime;
import com.theskyc.nreader.utility.LogUtility;
import com.theskyc.nreader.utility.Utility;
import com.theskyc.nreader.utility.network.NetworkUtil;

import java.io.IOException;
import java.io.File;
import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import okhttp3.Call;
import okhttp3.Callback;
import okhttp3.Request;
import okhttp3.RequestBody;
import okhttp3.Response;
public class GalleryActivity extends BaseActivity {
    private PageActions pageActions;

    public PageActions pageActions() { return pageActions; }

    @Override protected int getBlackThemeStyle() {
        return R.style.AppTheme_Material3_Black;
    }

    @NonNull
    private GenericGallery gallery = Gallery.emptyGallery();
    @Nullable private String entryTitle;
    private boolean isLocal;
    private GalleryAdapter adapter;
    private int zoom;
    private boolean isLocalFavorite;
    @Nullable private Boolean onlineFavoriteState;
    private Toolbar toolbar;
    private RecyclerView detailsList;
    private GalleryAdapter detailsAdapter;
    private Global.DataUsageType lastImagePolicy;
    private final java.util.function.Consumer<NetworkUtil.ConnectionType> imageNetworkObserver = this::onImageNetworkChanged;
    private final ExecutorService tagLabelLoader = Executors.newSingleThreadExecutor();
    @Nullable private Future<?> tagLabelRequest;
    private long tagLabelGeneration;
    private TabLayout tabs;
    private RecyclerView commentsList;
    private SwipeRefreshLayout commentsRefresher;
    private boolean commentsLoading;
    private int commentsPage;
    private int commentsPages;
    private int commentsRequestedPage = 1;
    private int commentsRefreshThrough;
    @Nullable private ArrayList<Comment> commentsRefresh;
    @Nullable private CharSequence commentsFooterError;
    private final Map<Integer, Comment> confirmedPosts = new LinkedHashMap<>();
    private boolean commentsInitialLoadStarted;
    private boolean skipFirstCommentsPrefetch;
    private boolean commentsWaitingForNetwork;
    private long commentsGeneration;
    private int commentsRestoredPendingPage;
    @Nullable private CommentsFetcher.RequestHandle commentsRequest;
    private CommentAdapter commentsAdapter;
    @Nullable private CommentComposer commentComposer;
    private MenuItem onlineFavoriteItem;
    private boolean onlineFavoritePending;
    @Nullable private Boolean onlineFavoriteIntent;
    @Nullable private String onlineFavoriteAccount;
    private String statusString;
    @Nullable private GalleryDetailRequests.Subscription detailRequest;
    @Nullable private Thread localFallback;
    @Nullable private LocalGallery localFallbackGallery;
    private long localFallbackIdentity;
    private long localFallbackMirrorGeneration;
    private String localFallbackSource;
    private long detailRequestGeneration;
    private boolean detailReady;
    private static final String DETAIL_LOAD_FEEDBACK = "gallery-detail-load";
    private boolean detailLoading;
    private boolean detailRefreshFailed;
    private String detailFailureMessage;
    private long shellStartedAt = -1;
    private boolean activityResumed;
    @Nullable private Gallery pendingDetailRefresh;
    private long pendingDetailIdentity;
    private String pendingDetailSource;
    private long pendingMirrorGeneration;

    private int newStatusColor;
    private ReadingPosition automaticPosition;
    private boolean positionReady;
    private boolean readerOpened;
    private boolean initialReaderLaunched;
    private long historyGeneration;
    private long historyOpenedAt;
    private boolean restoringPosition;
    private ReadingPosition pendingPosition;
    private boolean scrollDirty;
    private int displayedTab;
    private ReadingPosition activeScrollTarget;
    private ViewTreeObserver.OnGlobalLayoutListener restoreListener;

    private static class RetainedComments {
        final List<Comment> comments;
        final int page;
        final int pages;
        final int pendingPage;
        final Parcelable layoutState;
        final ArrayList<Integer> expanded;
        final Map<Integer, Comment> confirmedPosts;
        final CharSequence footerError;

        RetainedComments(List<Comment> comments, int page, int pages, int pendingPage, Parcelable layoutState,
                         ArrayList<Integer> expanded, Map<Integer, Comment> confirmedPosts, CharSequence footerError) {
            this.comments = comments;
            this.page = page;
            this.pages = pages;
            this.pendingPage = pendingPage;
            this.layoutState = layoutState;
            this.expanded = expanded;
            this.confirmedPosts = confirmedPosts;
            this.footerError = footerError;
        }
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        if (savedInstanceState != null && savedInstanceState.containsKey("onlineFavoriteIntent")) {
            onlineFavoriteIntent = savedInstanceState.getBoolean("onlineFavoriteIntent");
            onlineFavoriteAccount = savedInstanceState.getString("onlineFavoriteAccount");
        }
        pageActions = new PageActions(this);
        lastImagePolicy = Global.getDownloadPolicy();
        //Global.initActivity(this);
        setContentView(R.layout.activity_gallery);
        if (Global.isLockScreen())
            getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        toolbar = findViewById(R.id.toolbar);
        setSupportActionBar(toolbar);
        ActionBar actionBar = Objects.requireNonNull(getSupportActionBar());
        actionBar.setDisplayHomeAsUpEnabled(true);
        actionBar.setDisplayShowTitleEnabled(true);
        recycler = findViewById(R.id.recycler);
        refresher = findViewById(R.id.refresher);
        detailsList = findViewById(R.id.gallery_details);
        if (detailsList.getItemAnimator() instanceof androidx.recyclerview.widget.SimpleItemAnimator)
            ((androidx.recyclerview.widget.SimpleItemAnimator) detailsList.getItemAnimator())
                .setSupportsChangeAnimations(false);
        commentsList = findViewById(R.id.comments_list);
        commentsRefresher = findViewById(R.id.comments_refresher);
        tabs = findViewById(R.id.gallery_tabs);
        masterLayout = findViewById(R.id.master_layout);
        GenericGallery gal;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            gal = getIntent().getParcelableExtra(getPackageName() + ".GALLERY", GenericGallery.class);
        } else {
            gal = getIntent().getParcelableExtra(getPackageName() + ".GALLERY");
        }
        if (gal == null) {
            if (!tryLoadFromURL()) finish();
            return;
        }
        this.gallery = gal;
        if (gal instanceof SimpleGallery && !gal.getTitle().trim().isEmpty()) entryTitle = gal.getTitle();
        isLocal = gallery.isLocal() || getIntent().getBooleanExtra(getPackageName() + ".ISLOCAL", false);
        historyGeneration = Queries.HistoryTable.generation();
        if (!isLocal) {
            if (gallery instanceof Gallery)
                historyOpenedAt = Queries.HistoryTable.addGallery(((Gallery) gallery).toSimpleGallery());
            else if (gallery instanceof SimpleGallery)
                historyOpenedAt = Queries.HistoryTable.addGallery((SimpleGallery) gallery);
        }
        LogUtility.d("" + gallery);
        if (Global.useRtl()) {
            recycler.setRotationY(180);
            detailsList.setRotationY(180);
        }
        if (!isLocal && gallery instanceof Gallery) {
            onlineFavoriteState = OnlineFavoriteClient.cachedState(this, gallery.getId());
        }
        zoom = getIntent().getIntExtra(getPackageName() + ".ZOOM", 0);
        initialReaderLaunched = savedInstanceState != null && savedInstanceState.getBoolean("initialReaderLaunched");
        if (initialReaderLaunched) zoom = 0;
        skipFirstCommentsPrefetch = zoom > 0;
        refresher.setEnabled(false);
        recycler.setLayoutManager(new CustomGridLayoutManager(this, Global.getColumnCount()));

        if (gallery instanceof SimpleGallery) loadShell((SimpleGallery) gallery);
        else loadGallery(gallery, zoom, false);//if already has gallery
        setupTabs(savedInstanceState);
        TagTranslationCatalog.changes().observe(this, ignored -> loadTagLabels());
        recycler.addOnScrollListener(new RecyclerView.OnScrollListener() {
            @Override
            public void onScrolled(@NonNull RecyclerView recyclerView, int dx, int dy) {
                if (dy != 0 && displayedTab == 1 && positionReady && !restoringPosition) scrollDirty = true;
            }

            @Override
            public void onScrollStateChanged(@NonNull RecyclerView recyclerView, int newState) {
                if (newState == RecyclerView.SCROLL_STATE_DRAGGING) stopRestoringPosition();
                if (newState == RecyclerView.SCROLL_STATE_IDLE) saveScrollPosition();
            }
        });
        detailsList.addOnScrollListener(new RecyclerView.OnScrollListener() {
            @Override
            public void onScrollStateChanged(@NonNull RecyclerView recyclerView, int newState) {
                if (newState == RecyclerView.SCROLL_STATE_IDLE) applyPendingDetailRefresh();
            }
        });
        recycler.setOnGenericMotionListener((view, event) -> {
            if (event.getAction() == MotionEvent.ACTION_SCROLL) stopRestoringPosition();
            return false;
        });
        recycler.setAccessibilityDelegateCompat(new RecyclerViewAccessibilityDelegate(recycler) {
            @Override
            public boolean performAccessibilityAction(@NonNull View host, int action, @Nullable Bundle args) {
                stopRestoringPosition();
                return super.performAccessibilityAction(host, action, args);
            }
        });
        if (savedInstanceState != null && savedInstanceState.getBoolean("continuousReader", false)) {
            pendingPosition = new ReadingPosition(savedInstanceState.getInt("readerPage", 1),
                savedInstanceState.getFloat("readerOffset", 0f));
            readerOpened = true;
        }
        loadAutomaticPosition();
        if (gallery instanceof SimpleGallery) startDetailRequest();
    }

    static int galleryIdFromLink(@Nullable Uri data) {
        if (!MainActivity.isTrustedLink(data)) return -1;
        List<String> segments = data.getPathSegments();
        if (segments.size() < 2 || !"g".equalsIgnoreCase(segments.get(0))) return -1;
        try {
            int id = Integer.parseInt(segments.get(1));
            return id > 0 ? id : -1;
        } catch (NumberFormatException exception) {
            return -1;
        }
    }

    static int galleryPageFromLink(@Nullable Uri data) {
        if (galleryIdFromLink(data) < 0) return -1;
        List<String> segments = data.getPathSegments();
        if (segments.size() < 3) return 0;
        try {
            int page = Integer.parseInt(segments.get(2));
            return page > 0 ? page : -1;
        } catch (NumberFormatException exception) {
            return -1;
        }
    }

    private boolean tryLoadFromURL() {
        Uri data = getIntent().getData();
        int id = galleryIdFromLink(data);
        int page = galleryPageFromLink(data);
        if (id > 0 && page >= 0) {
            zoom = page;
            InspectorV3.galleryInspector(this, id, new InspectorV3.DefaultInspectorResponse() {
                @Override
                public void onSuccess(List<GenericGallery> galleries) {
                    if (!galleries.isEmpty()) {
                        if (Intent.ACTION_VIEW.equals(getIntent().getAction())
                            && OnboardingState.shouldShow(GalleryActivity.this)) {
                            OnboardingState.complete(GalleryActivity.this);
                        }
                        Intent intent = new Intent(GalleryActivity.this, GalleryActivity.class);
                        intent.putExtra(getPackageName() + ".GALLERY", galleries.get(0));
                        intent.putExtra(getPackageName() + ".ZOOM", zoom);
                        startActivity(intent);
                    }
                    finish();
                }
            }).start();
            return true;
        }
        return false;
    }

    private void lookup() {
        CustomGridLayoutManager manager = (CustomGridLayoutManager) recycler.getLayoutManager();
        GalleryAdapter adapter = (GalleryAdapter) recycler.getAdapter();
        Objects.requireNonNull(manager).setSpanSizeLookup(new CustomGridLayoutManager.SpanSizeLookup() {
            @Override
            public int getSpanSize(int position) {
                return adapter == null ? 0 : (adapter.positionToType(position) == GalleryAdapter.Type.PAGE ? 1 : manager.getSpanCount());
            }
        });
    }

    private void loadGallery(GenericGallery gall, int zoom, boolean refreshPrimaryCache) {
        saveDetailMetadata(gall, refreshPrimaryCache);
        ImageView retainedCover = currentDetailCover();
        this.gallery = gall;
        detailReady = gall instanceof Gallery || gall.isLocal();
        if (getSupportActionBar() != null) {
            applyTitle();
        }
        adapter = new GalleryAdapter(this, gallery, Global.getColumnCount());
        recycler.setAdapter(adapter);
        GalleryAdapter previousDetails = detailsAdapter;
        detailsAdapter = new GalleryAdapter(this, gallery, 1, true);
        detailsAdapter.setInitialCover(retainedCover);
        if (previousDetails != null) detailsAdapter.copyExpandedTagsFrom(previousDetails);
        loadTagLabels();
        detailsList.setLayoutManager(new LinearLayoutManager(this));
        detailsList.setAdapter(detailsAdapter);
        lookup();
        if (shellStartedAt >= 0) {
            LogUtility.d("Gallery shell ready in " + (SystemClock.elapsedRealtime() - shellStartedAt) + " ms");
            shellStartedAt = -1;
        }
        if (zoom > 0) {
            Intent intent = new Intent(this, ZoomActivity.class);
            intent.putExtra(getPackageName() + ".GALLERY", this.gallery);
            intent.putExtra(getPackageName() + ".DIRECTORY", adapter.getDirectory());
            intent.putExtra(getPackageName() + ".PAGE", zoom);
            startActivity(intent);
            initialReaderLaunched = true;
        }
    }

    private void saveDetailMetadata(GenericGallery gall, boolean refreshPrimaryCache) {
        if (gall instanceof Gallery) {
            Gallery detail = (Gallery) gall;
            SimpleGallery summary = ((Gallery) gall).toSimpleGallery();
            if (historyOpenedAt > 0) Queries.HistoryTable.updateMetadata(summary, historyGeneration, historyOpenedAt);
            long generation = Queries.HistoryTable.generation();
            long identity = AuthStore.identityGeneration();
            long mirror = Global.getMirrorGeneration();
            String source = Utility.getBaseUrl();
            tagLabelLoader.execute(() -> {
                try {
                    if (refreshPrimaryCache && !Thread.currentThread().isInterrupted()
                        && !isDestroyed() && generation == Queries.HistoryTable.generation()
                        && isCurrentDetailSource(identity, source, mirror)) {
                        Queries.GalleryTable.insert(detail);
                    }
                    Queries.FavoriteTable.backfillFromDetail(summary, () -> !Thread.currentThread().isInterrupted()
                        && !isDestroyed() && generation == Queries.HistoryTable.generation()
                        && isCurrentDetailSource(identity, source, mirror));
                } catch (RuntimeException error) {
                    LogUtility.w("Unable to save favorite detail metadata", error);
                }
            });
        }
    }

    private void loadTagLabels() {
        long generation = ++tagLabelGeneration;
        if (tagLabelRequest != null) {
            tagLabelRequest.cancel(true);
            tagLabelRequest = null;
        }
        if (!gallery.hasGalleryData() || detailsAdapter == null) return;

        GalleryAdapter requestedAdapter = detailsAdapter;
        List<Integer> siteIds = new ArrayList<>();
        for (Tag tag : gallery.getGalleryData().getTags().getAllTagsList()) {
            if (tag.getId() > 0) siteIds.add(tag.getId());
        }
        if (siteIds.isEmpty()) return;
        Locale locale = TagLanguage.current(this);
        requestedAdapter.beginTagDisplayNames();
        tagLabelRequest = tagLabelLoader.submit(() -> {
            Map<Integer, String> names;
            try {
                names = Queries.TagTable.getDisplayNames(siteIds, locale);
            } catch (RuntimeException exception) {
                if (Thread.currentThread().isInterrupted()) return;
                LogUtility.e("Unable to load gallery tag translations", exception);
                names = Collections.emptyMap();
            }
            if (Thread.currentThread().isInterrupted()) return;
            Map<Integer, String> result = names;
            runOnUiThread(() -> {
                if (generation == tagLabelGeneration && requestedAdapter == detailsAdapter
                    && !isFinishing() && !isDestroyed()) {
                    requestedAdapter.setTagDisplayNames(result);
                }
            });
        });
    }

    @Nullable
    private ImageView currentDetailCover() {
        if (detailsList == null || detailsAdapter == null) return null;
        RecyclerView.ViewHolder holder = detailsList.findViewHolderForAdapterPosition(0);
        if (holder == null) return null;
        ImageView cover = holder.itemView.findViewById(R.id.gallery_cover);
        return cover;
    }

    private void loadShell(SimpleGallery shell) {
        shellStartedAt = SystemClock.elapsedRealtime();
        detailReady = false;
        applyTitle();
        detailsAdapter = new GalleryAdapter(this, shell, 1, true);
        detailsList.setLayoutManager(new LinearLayoutManager(this));
        detailsList.setAdapter(detailsAdapter);
    }

    private void startDetailRequest() {
        if (gallery.getId() <= 0 || isFinishing() || isDestroyed()) return;
        cancelLocalFallback();
        localFallbackGallery = null;
        if (detailRequest != null) detailRequest.cancelRequest();
        pendingDetailRefresh = null;
        detailRefreshFailed = false;
        FeedbackCenter.cancel(this, DETAIL_LOAD_FEEDBACK);
        detailFailureMessage = getString(R.string.unable_to_connect_to_the_site);
        final long requestGeneration = ++detailRequestGeneration;
        final int requestedId = gallery.getId();
        final long requestIdentity = AuthStore.identityGeneration();
        final String requestSource = Utility.getBaseUrl();
        final long requestMirrorGeneration = Global.getMirrorGeneration();
        final long requestStartedAt = SystemClock.elapsedRealtime();
        detailLoadingState(true);
        supportInvalidateOptionsMenu();
        detailRequest = GalleryDetailRequests.open(this, gallery.getId(), new GalleryDetailRequests.Callback() {
            @Override
            public void onCacheHit(List<GenericGallery> galleries, long syncedAt,
                                   java.util.function.BooleanSupplier valid) {
                runOnUiThread(() -> {
                    if (requestGeneration != detailRequestGeneration || isFinishing() || isDestroyed()
                        || !isCurrentDetailSource(requestIdentity, requestSource, requestMirrorGeneration)
                        || !valid.getAsBoolean() || detailReady || !(gallery instanceof SimpleGallery)
                        || galleries.size() != 1 || !(galleries.get(0) instanceof Gallery)) return;
                    GenericGallery cached = galleries.get(0);
                    if (cached.getId() != requestedId || !cached.isValid() || cached.getGalleryData().isIncomplete()
                        || cached.getPageCount() <= 0
                        || zoom > cached.getPageCount()
                        || cached.getPageCount() != cached.getGalleryData().getPages().size()) return;
                    loadGallery(cached, zoom, false);
                    applyLoadedPosition();
                    detailLoadingState(false);
                    supportInvalidateOptionsMenu();
                });
            }

            @Override
            public void onSuccess(List<GenericGallery> galleries) {
                runOnUiThread(() -> {
                    if (requestGeneration != detailRequestGeneration || isFinishing() || isDestroyed()) return;
                    if (!isCurrentDetailSource(requestIdentity, requestSource, requestMirrorGeneration)) {
                        retireDetailRequest();
                        return;
                    }
                    LogUtility.d("Gallery detail request completed in "
                        + (SystemClock.elapsedRealtime() - requestStartedAt) + " ms");
                    if (galleries.size() != 1 || !(galleries.get(0) instanceof Gallery)
                        || galleries.get(0).getId() != requestedId || !galleries.get(0).isValid()
                        || galleries.get(0).getGalleryData().isIncomplete()
                        || galleries.get(0).getPageCount() <= 0
                        || galleries.get(0).getPageCount() != galleries.get(0).getGalleryData().getPages().size()) {
                        retireDetailRequest();
                        if (!detailReady)
                            findLocalFallback(requestedId, requestGeneration, requestIdentity, requestSource, requestMirrorGeneration);
                        return;
                    }
                    Gallery result = (Gallery) galleries.get(0);
                    if (detailReady) {
                        pendingDetailRefresh = result;
                        pendingDetailIdentity = requestIdentity;
                        pendingDetailSource = requestSource;
                        pendingMirrorGeneration = requestMirrorGeneration;
                        applyPendingDetailRefresh();
                    } else {
                        loadGallery(result, zoom, true);
                        applyLoadedPosition();
                        detailLoadingState(false);
                        supportInvalidateOptionsMenu();
                    }
                });
            }

            @Override
            public void onFailure(Exception error) {
                runOnUiThread(() -> {
                    if (requestGeneration != detailRequestGeneration || isFinishing() || isDestroyed()) return;
                    boolean sourceChanged = !isCurrentDetailSource(requestIdentity, requestSource, requestMirrorGeneration);
                    if (!sourceChanged && error instanceof com.theskyc.nreader.api.ApiRateLimitException) {
                        long wait = ((com.theskyc.nreader.api.ApiRateLimitException) error).getRetryAfterMillis();
                        if (wait > 0 && wait <= 7L * 24 * 60 * 60 * 1000) {
                            String time = LocalizedDateTime.formatDeadline(GalleryActivity.this,
                                System.currentTimeMillis() + wait);
                            detailFailureMessage = getString(R.string.api_rate_limited_until, time);
                        } else detailFailureMessage = getString(R.string.api_rate_limited);
                    }
                    if (!sourceChanged) LogUtility.w("Unable to load gallery details", error);
                    LogUtility.d("Gallery detail request failed in "
                        + (SystemClock.elapsedRealtime() - requestStartedAt) + " ms");
                    retireDetailRequest();
                    if (!sourceChanged && !detailReady)
                        findLocalFallback(requestedId, requestGeneration, requestIdentity, requestSource, requestMirrorGeneration);
                });
            }

            @Override
            public void onEnd() {
                runOnUiThread(() -> {
                    if (requestGeneration == detailRequestGeneration) detailRequest = null;
                });
            }
            @Override
            public void onRelated(List<SimpleGallery> related) {
                runOnUiThread(() -> {
                    if (requestGeneration != detailRequestGeneration || isFinishing() || isDestroyed()) return;
                    if (!isCurrentDetailSource(requestIdentity, requestSource, requestMirrorGeneration)) {
                        retireDetailRequest();
                        return;
                    }
                    if (!detailReady || gallery.getId() != requestedId || !(gallery instanceof Gallery)) return;
                    if (pendingDetailRefresh != null) {
                        pendingDetailRefresh.setRelated(related);
                    } else {
                        ((Gallery) gallery).setRelated(related);
                        if (detailsAdapter != null) detailsAdapter.notifyItemChanged(2);
                    }
                });
            }
        });
        if (zoom == 0 && !detailReady)
            loadCachedDetail(requestedId, requestGeneration, requestIdentity, requestSource, requestMirrorGeneration);
    }

    private void retireDetailRequest() {
        if (detailRequest != null) detailRequest.cancelRequest();
        detailRequest = null;
        showDetailLoadFailure();
    }

    private void showDetailLoadFailure() {
        detailRefreshFailed = true;
        detailLoadingState(false);
        supportInvalidateOptionsMenu();
        if (activityResumed && displayedTab == 0) {
            FeedbackCenter.show(this, new FeedbackMessage(detailFailureMessage(),
                FeedbackMessage.Category.WARNING, FeedbackMessage.Priority.NORMAL,
                DETAIL_LOAD_FEEDBACK, 6000, false, null, null));
        }
    }

    private String detailFailureMessage() {
        return detailFailureMessage == null ? getString(R.string.unable_to_connect_to_the_site) : detailFailureMessage;
    }

    private boolean isCurrentDetailSource(long identity, String source, long mirrorGeneration) {
        return identity >= 0 && identity == AuthStore.identityGeneration() && source.equals(Utility.getBaseUrl())
            && mirrorGeneration == Global.getMirrorGeneration();
    }

    private void findLocalFallback(int requestedId, long requestGeneration, long requestIdentity, String requestSource,
                                   long requestMirrorGeneration) {
        android.content.Context context = getApplicationContext();
        localFallback = new Thread(() -> {
            if (!isCurrentDetailSource(requestIdentity, requestSource, requestMirrorGeneration)) return;
            File folder = Global.findGalleryFolder(context, requestedId);
            if (Thread.currentThread().isInterrupted()) return;
            LocalGallery local = folder != null && folder.isDirectory() ? new LocalGallery(folder) : null;
            if (Thread.currentThread().isInterrupted() || local == null || !local.isValid()) return;
            local.calculateSizes(() -> !Thread.currentThread().isInterrupted());
            if (Thread.currentThread().isInterrupted()) return;
            runOnUiThread(() -> {
                if (requestGeneration != detailRequestGeneration || isFinishing() || isDestroyed()
                    || !isCurrentDetailSource(requestIdentity, requestSource, requestMirrorGeneration)
                    || detailReady || !detailRefreshFailed) return;
                localFallbackGallery = local;
                localFallbackIdentity = requestIdentity;
                localFallbackSource = requestSource;
                localFallbackMirrorGeneration = requestMirrorGeneration;
                detailLoadingState(false);
            });
        }, "gallery-local-" + requestedId);
        localFallback.start();
    }

    private void cancelLocalFallback() {
        if (localFallback != null) localFallback.interrupt();
        localFallback = null;
    }

    public boolean hasLocalFallback() {
        return localFallbackGallery != null && !detailReady && detailRefreshFailed
            && isCurrentDetailSource(localFallbackIdentity, localFallbackSource, localFallbackMirrorGeneration);
    }

    public void openLocalFallback() {
        if (!hasLocalFallback() || !GalleryOpenGate.tryAcquire(gallery.getId())) return;
        Intent intent = new Intent(this, GalleryActivity.class);
        intent.putExtra(getPackageName() + ".GALLERY", localFallbackGallery);
        intent.putExtra(getPackageName() + ".ISLOCAL", true);
        try {
            startActivity(intent);
        } catch (RuntimeException error) {
            GalleryOpenGate.release();
            throw error;
        }
    }

    private void applyPendingDetailRefresh() {
        if (pendingDetailRefresh == null || !activityResumed || displayedTab == 1
            || detailsList.getScrollState() != RecyclerView.SCROLL_STATE_IDLE
            || isFinishing() || isDestroyed()) return;
        if (!isCurrentDetailSource(pendingDetailIdentity, pendingDetailSource, pendingMirrorGeneration)) {
            pendingDetailRefresh = null;
            showDetailLoadFailure();
            return;
        }
        Gallery refreshed = pendingDetailRefresh;
        pendingDetailRefresh = null;
        if (gallery instanceof Gallery && ((Gallery) gallery).isRelatedLoaded() && !refreshed.isRelatedLoaded())
            refreshed.setRelated(((Gallery) gallery).getRelated());
        saveDetailMetadata(refreshed, true);
        gallery = refreshed;
        adapter.updateGallery(refreshed);
        detailsAdapter.updateGallery(refreshed);
        loadTagLabels();
        applyTitle();
        applyLoadedPosition();
        detailLoadingState(false);
        supportInvalidateOptionsMenu();
    }

    private void loadCachedDetail(int requestedId, long requestGeneration, long requestIdentity,
                                  String requestSource, long requestMirrorGeneration) {
        new Thread(() -> {
            if (!isCurrentDetailSource(requestIdentity, requestSource, requestMirrorGeneration)) return;
            Gallery cached;
            try {
                cached = Queries.GalleryTable.completeCachedGalleryFromId(getApplicationContext(), requestedId);
            } catch (RuntimeException error) {
                LogUtility.w("Unable to load cached gallery details");
                return;
            }
            if (cached == null || !cached.isValid() || cached.getGalleryData().isIncomplete()
                || cached.getId() != requestedId
                || cached.getPageCount() <= 0
                || cached.getPageCount() != cached.getGalleryData().getPages().size()) return;
            for (com.theskyc.nreader.api.components.Page page : cached.getGalleryData().getPages()) {
                Uri uri = page.getImagePath();
                if (uri == null || !"https".equalsIgnoreCase(uri.getScheme()) || uri.getHost() == null) return;
            }
            runOnUiThread(() -> {
                if (requestGeneration != detailRequestGeneration || isFinishing() || isDestroyed()
                    || !isCurrentDetailSource(requestIdentity, requestSource, requestMirrorGeneration)
                    || detailReady || !(gallery instanceof SimpleGallery)) return;
                loadGallery(cached, 0, false);
                applyLoadedPosition();
                detailLoadingState(false);
                supportInvalidateOptionsMenu();
            });
        }, "gallery-cache-" + requestedId).start();
    }

    public void retryDetailLoading() {
        if (detailRequest == null && (!detailReady || detailRefreshFailed)) startDetailRequest();
    }

    private void detailLoadingState(boolean loading) {
        detailLoading = loading;
        if (detailsAdapter != null) detailsAdapter.updateReadingActions();
        View status = findViewById(R.id.gallery_pages_status);
        status.setVisibility(detailReady ? View.GONE : View.VISIBLE);
        refresher.setVisibility(detailReady ? View.VISIBLE : View.GONE);
        findViewById(R.id.gallery_jump_page).setVisibility(detailReady ? View.VISIBLE : View.GONE);
        findViewById(R.id.gallery_pages_loading).setVisibility(loading ? View.VISIBLE : View.GONE);
        TextView message = findViewById(R.id.gallery_pages_message);
        message.setText(loading ? getString(R.string.gallery_loading_details) : detailFailureMessage);
        View retry = findViewById(R.id.gallery_pages_retry);
        retry.setVisibility(!detailReady && !loading ? View.VISIBLE : View.GONE);
        retry.setOnClickListener(view -> retryDetailLoading());
        View local = findViewById(R.id.gallery_pages_local);
        local.setVisibility(!loading && hasLocalFallback() ? View.VISIBLE : View.GONE);
        local.setOnClickListener(view -> openLocalFallback());
    }

    private void loadAutomaticPosition() {
        ReadingProgress.load(gallery.getId(), position -> runOnUiThread(() -> {
            if (isFinishing() || isDestroyed()) return;
            automaticPosition = position;
            positionReady = true;
            if (detailsAdapter != null) detailsAdapter.updateReadingActions();
            supportInvalidateOptionsMenu();
            applyLoadedPosition();
        }));
    }

    private void applyLoadedPosition() {
        if (!detailReady || !positionReady) return;
        if (automaticPosition != null) automaticPosition = automaticPosition.clamp(gallery.getPageCount());
        if (pendingPosition != null) {
            ReadingPosition pending = pendingPosition;
            pendingPosition = null;
            resumeReading(pending);
        }
    }

    private void resumeReading(ReadingPosition position) {
        if (!detailReady || position == null || gallery.getPageCount() <= 0) return;
        ReadingPosition target = position.clamp(gallery.getPageCount());
        if (Global.getColumnCount() == 1) {
            selectTab(1);
            stopRestoringPosition();
            readerOpened = true;
            restoringPosition = true;
            automaticPosition = target;
            activeScrollTarget = target;
            CustomGridLayoutManager manager = (CustomGridLayoutManager) recycler.getLayoutManager();
            if (manager == null) {
                stopRestoringPosition();
                return;
            }
            final int[] lastHeight = {-1};
            restoreListener = () -> {
                View pageView = manager.findViewByPosition(target.page);
                if (pageView != null && pageView.getHeight() > 0 && lastHeight[0] != pageView.getHeight()) {
                    lastHeight[0] = pageView.getHeight();
                    manager.scrollToPositionWithOffset(target.page, -(int) (lastHeight[0] * target.offset));
                }
            };
            recycler.getViewTreeObserver().addOnGlobalLayoutListener(restoreListener);
            manager.scrollToPositionWithOffset(target.page, 0);
            ReadingProgress.save(gallery.getId(), target);
        } else openPagedReader(target);
    }

    private void stopRestoringPosition() {
        if (restoreListener != null && recycler != null)
            recycler.getViewTreeObserver().removeOnGlobalLayoutListener(restoreListener);
        restoreListener = null;
        activeScrollTarget = null;
        restoringPosition = false;
    }

    @Override
    public boolean dispatchKeyEvent(KeyEvent event) {
        if (event.getAction() == KeyEvent.ACTION_DOWN) stopRestoringPosition();
        return super.dispatchKeyEvent(event);
    }

    @Override
    protected void onStart() {
        super.onStart();
        NetworkUtil.observe(imageNetworkObserver);
        onImageNetworkChanged(NetworkUtil.getType());
        skipFirstCommentsPrefetch = false;
    }

    @Override
    protected void onStop() {
        NetworkUtil.removeObserver(imageNetworkObserver);
        super.onStop();
    }

    private void onImageNetworkChanged(NetworkUtil.ConnectionType type) {
        Global.DataUsageType currentPolicy = Global.getDownloadPolicy(type);
        Global.DataUsageType previousPolicy = lastImagePolicy;
        lastImagePolicy = currentPolicy;
        if (!skipFirstCommentsPrefetch && gallery != null && gallery.getId() > 0
            && currentPolicy != Global.DataUsageType.NONE) {
            if (commentsWaitingForNetwork) loadComments(commentsRequestedPage);
            else loadInitialComments();
        }
        if (previousPolicy != Global.DataUsageType.NONE || currentPolicy == Global.DataUsageType.NONE
            || Global.getDownloadPolicy() == Global.DataUsageType.NONE) return;
        if (detailsAdapter != null) detailsAdapter.reloadAttachedImages(detailsList);
        if (adapter != null) adapter.reloadAttachedImages(recycler);
    }

    @Override
    protected void onDestroy() {
        detailRequestGeneration++;
        tagLabelGeneration++;
        if (tagLabelRequest != null) tagLabelRequest.cancel(true);
        tagLabelLoader.shutdownNow();
        cancelLocalFallback();
        if (detailRequest != null) detailRequest.cancelRequest();
        if (commentsRequest != null) commentsRequest.cancel();
        if (commentComposer != null) commentComposer.destroy();
        stopRestoringPosition();
        super.onDestroy();
    }

    @Nullable
    private ReadingPosition scrollPosition() {
        if (recycler == null || displayedTab != 1 || Global.getColumnCount() != 1 || restoringPosition) return null;
        CustomGridLayoutManager manager = (CustomGridLayoutManager) recycler.getLayoutManager();
        if (manager == null) return null;
        int page = manager.findFirstVisibleItemPosition();
        if (page < 1 || page > gallery.getPageCount()) return null;
        View pageView = manager.findViewByPosition(page);
        if (pageView == null || pageView.getHeight() <= 0) return null;
        return new ReadingPosition(page, Math.max(0, recycler.getPaddingTop() - pageView.getTop()) / (float) pageView.getHeight());
    }

    private void saveScrollPosition() {
        if (!positionReady || !scrollDirty) return;
        ReadingPosition position = scrollPosition();
        if (position == null) return;
        readerOpened = true;
        automaticPosition = position;
        ReadingProgress.save(gallery.getId(), position);
        scrollDirty = false;
        if (detailsAdapter != null) detailsAdapter.updateReadingActions();
    }

    @Override
    protected void onPause() {
        activityResumed = false;
        saveScrollPosition();
        super.onPause();
    }

    @Override
    protected void onSaveInstanceState(@NonNull Bundle state) {
        state.putBoolean("initialReaderLaunched", initialReaderLaunched);
        if (onlineFavoriteIntent != null) {
            state.putBoolean("onlineFavoriteIntent", onlineFavoriteIntent);
            state.putString("onlineFavoriteAccount", onlineFavoriteAccount);
        }
        if (commentComposer != null) commentComposer.save(state);
        saveScrollPosition();
        ReadingPosition currentPosition = pendingPosition != null ? pendingPosition : displayedTab == 1
            ? (activeScrollTarget != null ? activeScrollTarget : scrollPosition()) : null;
        if (readerOpened && currentPosition != null) {
            state.putBoolean("continuousReader", true);
            state.putInt("readerPage", currentPosition.page);
            state.putFloat("readerOffset", currentPosition.offset);
        }
        if (tabs != null) state.putInt("galleryTab", tabs.getSelectedTabPosition());
        if (commentsAdapter != null) state.putIntegerArrayList("expandedComments", commentsAdapter.getExpandedComments());
        super.onSaveInstanceState(state);
    }

    @Nullable
    @Override
    public Object onRetainCustomNonConfigurationInstance() {
        if (commentsAdapter == null || commentsList.getLayoutManager() == null) return null;
        return new RetainedComments(commentsAdapter.getComments(), commentsPage, commentsPages,
            commentsLoading ? commentsRequestedPage : commentsRestoredPendingPage,
            commentsList.getLayoutManager().onSaveInstanceState(), commentsAdapter.getExpandedComments(),
            new LinkedHashMap<>(confirmedPosts), commentsFooterError);
    }

    @NonNull
    public String getDisplayTitle() {
        return entryTitle != null ? entryTitle : gallery.getTitle();
    }

    private void applyTitle() {
        setTitle(getDisplayTitle());
        ContextActionMenu.bindLongPress(toolbar, R.string.context_title_actions, this::showTitleActions);
    }

    private void showTitleActions(View anchor, @Nullable Float touchX) {
        GalleryTitleMenu.show(anchor, getDisplayTitle(), gallery.getId(), touchX,
            gallery.isValid() ? () -> Global.shareGallery(this, gallery) : null);
    }

    public void bindReadingActions(GalleryReadingActions actions) {
        if (!detailReady && detailRefreshFailed) {
            actions.bind(getText(R.string.retry), null, this::retryDetailLoading, false,
                hasLocalFallback() ? Collections.singletonList(GalleryReadingActions.Action.OPEN_LOCAL_COPY)
                    : Collections.emptyList(),
                this::runSecondaryReadingAction);
            return;
        }
        if (!detailReady || !positionReady) {
            actions.bind(getText(R.string.gallery_loading_details), null, null, true, Collections.emptyList(),
                this::runSecondaryReadingAction);
            return;
        }
        boolean hasPosition = automaticPosition != null;
        CharSequence label = hasPosition ? getString(R.string.gallery_continue_page, automaticPosition.page)
            : getText(R.string.gallery_start_reading);
        List<GalleryReadingActions.Action> secondary = new ArrayList<>(2);
        if (detailRefreshFailed) secondary.add(GalleryReadingActions.Action.RETRY_REFRESH);
        if (hasPosition) secondary.add(GalleryReadingActions.Action.START_FROM_BEGINNING);
        actions.bind(label, hasPosition ? getText(R.string.continue_reading) : null,
            gallery.getPageCount() > 0 ? this::openAutomaticReadingPosition : null,
            detailLoading, secondary, this::runSecondaryReadingAction);
    }

    private void openAutomaticReadingPosition() {
        openPagedReader(automaticPosition == null ? new ReadingPosition(1, 0f) : automaticPosition);
    }

    private void runSecondaryReadingAction(GalleryReadingActions.Action action) {
        switch (action) {
            case RETRY_REFRESH: retryDetailLoading(); break;
            case START_FROM_BEGINNING: openPagedReader(1); break;
            case OPEN_LOCAL_COPY: openLocalFallback(); break;
        }
    }

    private void openPagedReader(int page) {
        openPagedReader(new ReadingPosition(page, 0f));
    }

    private void openPagedReader(ReadingPosition position) {
        if (!detailReady || adapter == null || gallery.getPageCount() <= 0) return;
        ReadingPosition target = position.clamp(gallery.getPageCount());
        int page = target.page;
        Intent intent = new Intent(this, ZoomActivity.class);
        saveScrollPosition();
        scrollDirty = false;
        intent.putExtra(getPackageName() + ".GALLERY", gallery);
        intent.putExtra(getPackageName() + ".DIRECTORY", adapter.getDirectory());
        intent.putExtra(getPackageName() + ".PAGE", page);
        intent.putExtra(getPackageName() + ".OFFSET", target.offset);
        startActivity(intent);
    }

    private void setupTabs(@Nullable Bundle state) {
        tabs.addTab(tabs.newTab().setText(R.string.gallery_tab_details));
        tabs.addTab(tabs.newTab().setText(R.string.gallery_tab_pages));
        tabs.addTab(tabs.newTab().setText(R.string.comments));
        commentsList.setLayoutManager(new LinearLayoutManager(this));
        View composer = findViewById(R.id.comment_composer);
        composer.setVisibility(gallery.getId() > 0 ? View.VISIBLE : View.GONE);
        if (gallery.getId() > 0) {
            commentComposer = new CommentComposer(this, gallery.getId(), state, this::showPostedComment,
                this::removeDeletedComment);
        }
        Object retained = getLastCustomNonConfigurationInstance();
        if (retained instanceof RetainedComments) {
            RetainedComments previous = (RetainedComments) retained;
            commentsAdapter = new CommentAdapter(this, previous.comments, true);
            commentsAdapter.restoreExpandedComments(previous.expanded);
            commentsList.setAdapter(commentsAdapter);
            commentsList.getLayoutManager().onRestoreInstanceState(previous.layoutState);
            updateCommentActions();
            commentsInitialLoadStarted = true;
            commentsPage = previous.page;
            commentsPages = previous.pages;
            commentsRestoredPendingPage = previous.pendingPage;
            confirmedPosts.putAll(previous.confirmedPosts);
            commentsFooterError = previous.footerError;
            showCommentsState(previous.comments.isEmpty() ? getText(R.string.gallery_comments_empty) : null,
                false, false);
            updateCommentsFooter();
        } else if (state != null) {
            commentsAdapter = new CommentAdapter(this, null, true);
            commentsAdapter.restoreExpandedComments(state.getIntegerArrayList("expandedComments"));
            commentsList.setAdapter(commentsAdapter);
        }
        findViewById(R.id.gallery_jump_page).setOnClickListener(v -> {
            if (!detailReady || gallery.getPageCount() <= 0) return;
            DefaultDialogs.pageChangerDialog(new DefaultDialogs.Builder(this)
                .setActual(1).setMin(1).setMax(gallery.getPageCount())
                .setTitle(R.string.change_page).setDrawable(R.drawable.ic_find_in_page)
                .setDialogs(new DefaultDialogs.CustomDialogResults() {
                    @Override public void positive(int page) { recycler.scrollToPosition(page); }
                }));
        });
        commentsRefresher.setOnRefreshListener(() -> loadComments(1));
        findViewById(R.id.comments_retry).setOnClickListener(v -> loadComments(commentsRequestedPage));
        tabs.addOnTabSelectedListener(new TabLayout.OnTabSelectedListener() {
            @Override public void onTabSelected(TabLayout.Tab tab) { showTab(tab.getPosition()); }
            @Override public void onTabUnselected(TabLayout.Tab tab) {
                if (tab.getPosition() == 2) hideCommentKeyboard();
                if (tab.getPosition() == 1) {
                    saveScrollPosition();
                    stopRestoringPosition();
                }
            }
            @Override public void onTabReselected(TabLayout.Tab tab) { }
        });
        GalleryTabSwipeLayout swipeLayout = findViewById(R.id.gallery_tab_content);
        swipeLayout.setOnPageSwipeListener(new GalleryTabSwipeLayout.OnPageSwipeListener() {
            @Override public void onPageScrolled(int position, float offset) {
                tabs.setScrollPosition(position, offset, false, true);
            }

            @Override public void onPageSelected(int position) {
                selectTab(position);
            }
        });
        int selected = state == null ? 0 : state.getInt("galleryTab", 0);
        selectTab(Math.max(0, Math.min(2, selected)));
        showTab(tabs.getSelectedTabPosition());
    }

    private void selectTab(int index) {
        TabLayout.Tab tab = tabs == null ? null : tabs.getTabAt(index);
        if (tab != null) tab.select();
    }

    @Override
    public boolean dispatchTouchEvent(MotionEvent event) {
        if (event.getAction() == MotionEvent.ACTION_DOWN) {
            View input = findViewById(R.id.comment_input);
            if (input != null && input.hasFocus()) {
                Rect bounds = new Rect();
                View composer = findViewById(R.id.comment_input_card);
                if (!composer.getGlobalVisibleRect(bounds) || !bounds.contains((int) event.getRawX(), (int) event.getRawY()))
                    hideCommentKeyboard();
            }
        }
        return super.dispatchTouchEvent(event);
    }

    private void hideCommentKeyboard() {
        View input = findViewById(R.id.comment_input);
        if (input == null || !input.hasFocus()) return;
        InputMethodManager keyboard = (InputMethodManager) getSystemService(INPUT_METHOD_SERVICE);
        if (keyboard != null) keyboard.hideSoftInputFromWindow(input.getWindowToken(), 0);
        input.clearFocus();
    }

    private void showTab(int index) {
        displayedTab = index;
        if (index != 0) FeedbackCenter.cancel(this, DETAIL_LOAD_FEEDBACK);
        ((GalleryTabSwipeLayout) findViewById(R.id.gallery_tab_content)).setCurrentPage(index);
        applyPendingDetailRefresh();
        if (index == 2) {
            loadInitialComments();
            if (commentComposer != null && activityResumed) commentComposer.showUncertainFeedback();
        }
        supportInvalidateOptionsMenu();
    }

    private void loadInitialComments() {
        if (commentsLoading) return;
        if (commentsRestoredPendingPage > 0 && displayedTab == 2) {
            int pending = commentsRestoredPendingPage;
            commentsRestoredPendingPage = 0;
            loadComments(pending);
        } else if (!commentsInitialLoadStarted) {
            loadComments(1);
        }
    }

    private void loadComments(int page) {
        if (commentsLoading) return;
        commentsInitialLoadStarted = true;
        commentsWaitingForNetwork = false;
        if (gallery.getId() <= 0) {
            showCommentsState(getText(R.string.gallery_comments_unavailable), false, false);
            commentsRefresher.setEnabled(false);
            return;
        }
        commentsLoading = true;
        commentsRequestedPage = page;
        commentsRefresh = page == 1 ? new ArrayList<>() : null;
        commentsRefreshThrough = Math.max(1, commentsPage);
        boolean hasComments = commentsAdapter != null && commentsAdapter.commentIdAt(0) > 0;
        commentsRefresher.setRefreshing(page == 1 && hasComments);
        if (page == 1) {
            showCommentsState(hasComments ? null : getText(R.string.gallery_comments_loading), !hasComments, false);
        } else commentsFooterError = null;
        updateCommentsFooter();
        commentsGeneration++;
        if (Global.getDownloadPolicy() == Global.DataUsageType.NONE) {
            commentsWaitingForNetwork = true;
            applyCommentsResult(page, java.util.Collections.emptyList(), 0, false, null);
            return;
        }
        requestCommentsPage(page);
    }

    private void requestCommentsPage(int page) {
        commentsRequest = CommentsFetcher.fetch(this, gallery.getId(), page,
            new CommentsResultCallback(this, page, commentsGeneration));
    }

    private static final class CommentsResultCallback implements CommentsFetcher.Callback {
        private final WeakReference<GalleryActivity> activity;
        private final int page;
        private final long generation;

        CommentsResultCallback(GalleryActivity activity, int page, long generation) {
            this.activity = new WeakReference<>(activity);
            this.page = page;
            this.generation = generation;
        }

        @Override
        public void onResult(List<Comment> comments, int pages, boolean success,
                             com.theskyc.nreader.api.ApiRateLimitException rateLimit) {
            new Handler(Looper.getMainLooper()).post(() -> {
                GalleryActivity target = activity.get();
                if (target != null && generation == target.commentsGeneration
                    && !target.isFinishing() && !target.isDestroyed())
                    target.applyCommentsResult(page, comments, pages, success, rateLimit);
            });
        }
    }

    private void applyCommentsResult(int page, List<Comment> comments, int pages, boolean success,
                                     com.theskyc.nreader.api.ApiRateLimitException rateLimit) {
        commentsRequest = null;
        if (success && commentsRefresh != null) {
            commentsRefresh.addAll(comments);
            if (page < Math.min(commentsRefreshThrough, pages)) {
                requestCommentsPage(page + 1);
                return;
            }
            comments = commentsRefresh;
        }
        boolean refresh = commentsRequestedPage == 1;
        commentsRefresh = null;
        commentsLoading = false;
        commentsRefresher.setRefreshing(false);
        if (success) {
            commentsPage = page;
            commentsPages = pages;
            commentsFooterError = null;
            if (refresh) {
                for (Comment comment : comments) confirmedPosts.remove(comment.getId());
                List<Comment> refreshed = new ArrayList<>(confirmedPosts.values());
                Collections.reverse(refreshed);
                refreshed.addAll(comments);
                replaceComments(refreshed);
            } else if (commentsAdapter == null) {
                commentsAdapter = new CommentAdapter(this, comments, true);
                commentsList.setAdapter(commentsAdapter);
            } else {
                commentsAdapter.addComments(comments);
            }
            updateCommentActions();
            showCommentsState(commentsAdapter.commentIdAt(0) <= 0 ? getText(R.string.gallery_comments_empty) : null,
                false, false);
        } else {
            CharSequence failure = commentsFailure(rateLimit);
            if (!refresh) {
                commentsFooterError = failure;
            } else if (commentsAdapter == null || commentsAdapter.commentIdAt(0) <= 0) {
                showCommentsState(failure, false, true);
            } else {
                FeedbackCenter.show(this, new FeedbackMessage(failure.toString(), FeedbackMessage.Category.WARNING,
                    FeedbackMessage.Priority.NORMAL, "comment-refresh", 6000, false, getString(R.string.retry),
                    host -> ((GalleryActivity) host).loadComments(1)));
            }
        }
        updateCommentsFooter();
    }

    private CharSequence commentsFailure(@Nullable com.theskyc.nreader.api.ApiRateLimitException rateLimit) {
        if (commentsWaitingForNetwork) return getText(R.string.gallery_comments_offline);
        if (rateLimit == null) return getText(R.string.gallery_comments_failed);
        long wait = rateLimit.getRetryAfterMillis();
        if (wait <= 0 || wait > 7L * 24 * 60 * 60 * 1000) return getText(R.string.api_rate_limited);
        String time = LocalizedDateTime.formatDeadline(this, System.currentTimeMillis() + wait);
        return getString(R.string.api_rate_limited_until, time);
    }

    private void showCommentsState(@Nullable CharSequence text, boolean loading, boolean retry) {
        TextView message = findViewById(R.id.comments_message);
        message.setText(text);
        message.setVisibility(text != null ? View.VISIBLE : View.GONE);
        findViewById(R.id.comments_progress).setVisibility(loading ? View.VISIBLE : View.GONE);
        findViewById(R.id.comments_retry).setVisibility(retry ? View.VISIBLE : View.GONE);
    }

    private void replaceComments(List<Comment> updated) {
        if (commentsAdapter == null) {
            commentsAdapter = new CommentAdapter(this, updated, true);
            commentsList.setAdapter(commentsAdapter);
            return;
        }
        LinearLayoutManager layout = (LinearLayoutManager) commentsList.getLayoutManager();
        int position = layout.findFirstVisibleItemPosition();
        View anchor = layout.findViewByPosition(position);
        int id = commentsAdapter.commentIdAt(position);
        int offset = anchor == null ? 0 : layout.getDecoratedTop(anchor) - commentsList.getPaddingTop();
        commentsAdapter.replaceComments(updated);
        if (position != RecyclerView.NO_POSITION && commentsAdapter.getItemCount() > 0) {
            int restored = commentsAdapter.positionOfComment(id);
            if (restored == RecyclerView.NO_POSITION) restored = Math.min(position, updated.size() - 1);
            if (restored >= 0) layout.scrollToPositionWithOffset(restored, offset);
        }
    }

    private void showPostedComment(@Nullable Comment comment) {
        if (comment == null) return;
        confirmedPosts.put(comment.getId(), comment);
        if (commentsAdapter == null) {
            commentsAdapter = new CommentAdapter(this, null, true);
            commentsList.setAdapter(commentsAdapter);
        }
        commentsAdapter.revealPostedComment(comment);
        updateCommentActions();
        showCommentsState(null, false, false);
        selectTab(2);
        ((LinearLayoutManager) commentsList.getLayoutManager()).scrollToPositionWithOffset(0, 0);
    }

    void refreshComments() {
        loadComments(1);
    }

    void reauthenticateCommentAccount(@Nullable String accountId) {
        if (commentComposer != null) commentComposer.reauthenticate(accountId);
    }

    private void removeDeletedComment(Comment comment) {
        confirmedPosts.remove(comment.getId());
        if (commentsAdapter != null) commentsAdapter.removeComment(comment.getId());
        if (commentsRequest != null) commentsRequest.cancel();
        commentsRequest = null;
        commentsLoading = false;
        loadComments(1);
    }

    private void updateCommentsFooter() {
        if (commentsAdapter != null) {
            boolean loading = commentsLoading && commentsRequestedPage > 1;
            commentsAdapter.setLoadMore(commentsPage < commentsPages, loading,
                loading ? getText(R.string.gallery_comments_loading) : commentsFooterError,
                () -> loadComments(commentsPage + 1));
        }
    }

    void updateCommentActions() {
        if (commentsAdapter != null && commentComposer != null)
            commentsAdapter.setCommentActions(commentComposer::postingUserId, commentComposer::currentUserId,
                commentComposer::delete);
    }

    @Override
    protected int getPortraitColumnCount() {
        return 0;
    }

    @Override
    protected int getLandscapeColumnCount() {
        return 0;
    }


    public void initFavoriteIcon(Menu menu) {
        if (gallery != null) onlineFavoriteState = OnlineFavoriteClient.cachedState(this, gallery.getId());
        boolean onlineFavorite = !isLocal && Boolean.TRUE.equals(onlineFavoriteState);
        MenuItem item = menu.findItem(R.id.add_online_gallery);

        item.setIcon(onlineFavorite ? R.drawable.ic_toolbar_star_fill : R.drawable.ic_nav_star);
        item.setEnabled(!onlineFavoritePending);
        String expired = expiredFavoriteAccount();
        if (expired != null) item.setTitle(AccountReauthCoordinator.isRunning(expired)
            ? R.string.account_verify_title : R.string.accounts_reauthenticate);
        else if (onlineFavoriteIntent != null && Objects.equals(onlineFavoriteAccount, AuthStore.activeIdentity(this)))
            item.setTitle(onlineFavoriteIntent ? R.string.add_to_online_favorite : R.string.remove_from_online_favorites);
        else if (onlineFavoriteState == null) item.setTitle(R.string.context_online_favorites);
        else if (onlineFavorite) item.setTitle(R.string.remove_from_online_favorites);
        else item.setTitle(R.string.add_to_online_favorite);
    }

    @Override
    public boolean onCreateOptionsMenu(Menu menu) {
        getMenuInflater().inflate(R.menu.gallery, menu);
        isLocalFavorite = Favorites.isFavorite(gallery);

        menu.findItem(R.id.favorite_manager).setIcon(isLocalFavorite ? R.drawable.ic_toolbar_heart_fill : R.drawable.ic_nav_heart);
        menuItemsVisible(menu);
        menu.findItem(R.id.continue_reading).setVisible(detailReady && automaticPosition != null);
        menu.findItem(R.id.manual_bookmark).setVisible(detailReady && Queries.ResumeTable.pageFromId(gallery.getId()) > 0);
        initFavoriteIcon(menu);
        Utility.tintMenu(this, menu);
        updateColumnCount(false);
        return true;
    }

    private void menuItemsVisible(Menu menu) {
        boolean hasValidApiKey = AuthStore.hasOnlineIdentity(this);
        boolean isValidOnline = detailReady && gallery.isValid() && !isLocal;
        onlineFavoriteItem = menu.findItem(R.id.add_online_gallery);
        onlineFavoriteItem.setVisible(isValidOnline && (hasValidApiKey || expiredFavoriteAccount() != null));
        menu.findItem(R.id.favorite_manager).setVisible(isValidOnline);
        menu.findItem(R.id.download_gallery).setVisible(isValidOnline);
        menu.findItem(R.id.download_options).setVisible(isValidOnline && !DownloadPreferences.showOptions(this));
        menu.findItem(R.id.manage_status).setVisible(detailReady && gallery.isValid());
        menu.findItem(R.id.related).setVisible(false);
        menu.findItem(R.id.comments).setVisible(false);
        menu.findItem(R.id.change_view).setVisible(detailReady && tabs != null && tabs.getSelectedTabPosition() == 1);

        menu.findItem(R.id.share).setVisible(gallery.isValid());
        menu.findItem(R.id.open_gallery_browser).setVisible(isValidOnline);
        menu.findItem(R.id.load_internet).setVisible(isLocal && gallery.isValid());
        menu.findItem(R.id.gallery_load_problem).setVisible(displayedTab == 0 && detailRefreshFailed);
    }

    @Override
    protected void onResume() {
        super.onResume();
        activityResumed = true;
        applyPendingDetailRefresh();
        GalleryOpenGate.release();
        if (commentComposer != null) {
            commentComposer.render();
            if (displayedTab == 2) commentComposer.showUncertainFeedback();
        }
        updateColumnCount(false);
        supportInvalidateOptionsMenu();
        if (positionReady && detailReady) {
            ReadingProgress.load(gallery.getId(), position -> runOnUiThread(() -> {
                if (isFinishing() || isDestroyed()) return;
                automaticPosition = position == null ? null : position.clamp(gallery.getPageCount());
                if (detailsAdapter != null) detailsAdapter.updateReadingActions();
                supportInvalidateOptionsMenu();
            }));
        }
    }

    @Override protected boolean supportsAccountRecovery() {
        return true;
    }

    @Override protected void onAccountRecoveryChanged() {
        if (AuthStore.identityGeneration() < 0) return;
        String account = favoriteAccount();
        if (onlineFavoriteIntent != null && !Objects.equals(onlineFavoriteAccount, account)) {
            onlineFavoriteIntent = null;
            onlineFavoriteAccount = null;
        }
        supportInvalidateOptionsMenu();
    }

    @Nullable private String expiredFavoriteAccount() {
        return AuthSessionStore.identity(this) == null ? AuthSessionStore.storedIdentity(this) : null;
    }

    @Nullable private String favoriteAccount() {
        String expired = expiredFavoriteAccount();
        return expired != null ? expired : AuthStore.activeIdentity(this);
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, @Nullable Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == CommentComposer.LOGIN_REQUEST && commentComposer != null)
            commentComposer.onLoginResult(resultCode, data);
    }

    @Override
    public boolean onOptionsItemSelected(final MenuItem item) {
        int id = item.getItemId();
        if (id == R.id.continue_reading) {
            resumeReading(automaticPosition);
        } else if (id == R.id.gallery_load_problem) {
            if (detailRefreshFailed) {
                new MaterialAlertDialogBuilder(this)
                    .setTitle(R.string.gallery_detail_load_issue)
                    .setMessage(detailFailureMessage())
                    .setPositiveButton(android.R.string.ok, null)
                    .show();
            }
            return true;
        } else if (id == R.id.manual_bookmark) {
            resumeReading(new ReadingPosition(Queries.ResumeTable.pageFromId(gallery.getId()), 0f));
        } else if (id == R.id.download_gallery || id == R.id.download_options) {
            if (!detailReady || !(gallery instanceof Gallery)) return true;
            boolean forceOptions = id == R.id.download_options;
            if (Global.hasStoragePermission(this))
                startGalleryDownload(forceOptions);
            else
                requestStorage(forceOptions);
        } else if (id == R.id.add_online_gallery) addToFavorite();
        else if (id == R.id.change_view) updateColumnCount(true);
        else if (id == R.id.load_internet) toInternet();
        else if (id == R.id.manage_status) {
            if (detailReady && gallery.isValid()) updateStatus();
        }
        else if (id == R.id.share) Global.shareGallery(this, gallery);
        else if (id == R.id.open_gallery_browser) {
            Intent intent = Intent.makeMainSelectorActivity(Intent.ACTION_MAIN, Intent.CATEGORY_APP_BROWSER);
            intent.setData(Uri.parse(Utility.getBaseUrl() + "g/" + gallery.getId() + "/"));
            try {
                startActivity(intent);
            } catch (ActivityNotFoundException e) {
                FeedbackCenter.show(this, new FeedbackMessage(getString(R.string.gallery_browser_unavailable),
                    FeedbackMessage.Category.ERROR, FeedbackMessage.Priority.ROUTINE,
                    "gallery-browser-unavailable", 4000, false, null, null));
            }
            return true;
        }
        else if (id == R.id.favorite_manager) {
            if (!(gallery instanceof Gallery)) return true;
            if (isLocalFavorite) {
                Favorites.removeFavorite(gallery);
            } else {
                Favorites.addFavorite((Gallery) gallery);
            }
            isLocalFavorite = !isLocalFavorite;
            item.setIcon(isLocalFavorite ? R.drawable.ic_toolbar_heart_fill : R.drawable.ic_nav_heart);
            Global.setTint(this, item.getIcon());
        } else if (id == android.R.id.home) {
            getOnBackPressedDispatcher().onBackPressed();
            return true;
        }

        return super.onOptionsItemSelected(item);
    }

    private void updateStatus() {
        List<String> statuses = StatusManager.getNames();
        MaterialAlertDialogBuilder builder = new MaterialAlertDialogBuilder(this);
        statusString = Queries.StatusMangaTable.getStatus(gallery.getId()).name;
        ArrayAdapter<String> adapter = new ArrayAdapter<>(this, R.layout.status_choice, statuses) {
            @NonNull
            @Override
            public View getView(int position, @Nullable View convertView, @NonNull ViewGroup parent) {
                CheckedTextView textView = (CheckedTextView) super.getView(position, convertView, parent);
                Drawable color = AppCompatResources.getDrawable(GalleryActivity.this, R.drawable.status_color_swatch).mutate();
                color.setTint(StatusManager.getByName(statuses.get(position)).opaqueColor());
                Drawable outline = AppCompatResources.getDrawable(GalleryActivity.this, R.drawable.status_color_swatch_outline).mutate();
                Drawable swatch = new LayerDrawable(new Drawable[]{color, outline});
                int size = Math.round(24 * getResources().getDisplayMetrics().density);
                swatch.setBounds(0, 0, size, size);
                Drawable[] drawables = textView.getCompoundDrawablesRelative();
                textView.setCompoundDrawablesRelative(drawables[0], drawables[1], swatch, drawables[3]);
                return textView;
            }
        };
        builder.setSingleChoiceItems(adapter, statuses.indexOf(statusString), (dialog, which) -> statusString = statuses.get(which));
        builder
            .setNeutralButton(R.string.add, (dialog, which) -> createNewStatusDialog())
            .setNegativeButton(R.string.remove_status, (dialog, which) -> Queries.StatusMangaTable.remove(gallery.getId()))
            .setPositiveButton(R.string.ok, (dialog, which) -> Queries.StatusMangaTable.insert(gallery, statusString))
            .setTitle(R.string.change_status_title)
            .show();
    }

    private void createNewStatusDialog() {
        MaterialAlertDialogBuilder builder = new MaterialAlertDialogBuilder(this);
        LinearLayout layout = (LinearLayout) View.inflate(this, R.layout.dialog_add_status, null);
        EditText name = layout.findViewById(R.id.name);
        Button btnColor = layout.findViewById(R.id.color);
        View colorSwatch = layout.findViewById(R.id.color_swatch);
        StatusNameInput.clearErrorOnEdit(layout.findViewById(R.id.name_input));
        do {
            newStatusColor = Utility.RANDOM.nextInt() | 0xff000000;
        } while (newStatusColor == Color.BLACK || newStatusColor == Color.WHITE);
        colorSwatch.setBackgroundTintList(ColorStateList.valueOf(newStatusColor));
        btnColor.setOnClickListener(v -> StatusColorPickerDialog.show(GalleryActivity.this, newStatusColor, selectedColor -> {
            if (selectedColor == Color.WHITE || selectedColor == Color.BLACK) {
                FeedbackCenter.show(GalleryActivity.this, new FeedbackMessage(
                    getString(R.string.invalid_color_selected), FeedbackMessage.Category.WARNING,
                    FeedbackMessage.Priority.ROUTINE, "invalid-status-color", 3500, false, null, null));
                return;
            }
            newStatusColor = selectedColor;
            colorSwatch.setBackgroundTintList(ColorStateList.valueOf(selectedColor));
        }));
        builder.setView(layout);
        builder.setTitle(R.string.create_new_status);
        builder.setPositiveButton(R.string.ok, null);
        builder.setNegativeButton(R.string.cancel, (dialog, which) -> updateStatus());
        builder.setOnCancelListener(dialog -> updateStatus());
        AlertDialog dialog = builder.show();
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
            if (!StatusNameInput.validate(layout.findViewById(R.id.name_input), null)) return;
            Status status = StatusManager.add(name.getText().toString(), newStatusColor);
            Queries.StatusMangaTable.insert(gallery, status);
            dialog.dismiss();
        });
    }

    private void updateIcon() {
        GalleryActivity.this.runOnUiThread(() -> {
            if (isFinishing() || isDestroyed() || onlineFavoriteItem == null) return;
            onlineFavoritePending = false;
            onlineFavoriteItem.setEnabled(true);
            supportInvalidateOptionsMenu();
        });
    }

    private void finishOnlineFavoriteRequest() {
        finishOnlineFavoriteRequest(R.string.unable_to_connect_to_the_site, null);
    }

    private void finishOnlineFavoriteRateLimit(long retryAfterMillis) {
        if (retryAfterMillis > 0 && retryAfterMillis <= 7L * 24 * 60 * 60 * 1000) {
            String time = LocalizedDateTime.formatDeadline(this, System.currentTimeMillis() + retryAfterMillis);
            finishOnlineFavoriteRequest(R.string.api_rate_limited_until, time);
        } else finishOnlineFavoriteRequest(R.string.api_rate_limited, null);
    }

    private void finishOnlineFavoriteRequest(int messageId, String argument) {
        finishOnlineFavoriteRequest(messageId, argument, null);
    }

    private void finishOnlineFavoriteRequest(int messageId, String argument, @Nullable String recoveryAccount) {
        runOnUiThread(() -> {
            if (isFinishing() || isDestroyed()) return;
            onlineFavoritePending = false;
            if (onlineFavoriteItem != null) onlineFavoriteItem.setEnabled(true);
            supportInvalidateOptionsMenu();
            String message = argument == null ? getString(messageId) : getString(messageId, argument);
            FeedbackCenter.show(this, new FeedbackMessage(message,
                FeedbackMessage.Category.ERROR, FeedbackMessage.Priority.NORMAL,
                "online-favorite-failure", 5000, false,
                recoveryAccount == null ? null : getString(R.string.accounts_reauthenticate),
                recoveryAccount == null ? null : activity ->
                    AccountReauthCoordinator.openOrSignIn((GalleryActivity) activity, recoveryAccount)));
        });
    }

    private void addToFavorite() {
        if (onlineFavoritePending || onlineFavoriteItem == null || !(gallery instanceof Gallery)) return;
        String expired = expiredFavoriteAccount();
        if (expired != null) {
            AccountReauthCoordinator.openOrSignIn(this, expired);
            return;
        }
        String identity = OnlineFavoriteClient.sessionIdentity(this);
        long generation = AuthStore.identityGeneration();
        if (identity == null || generation < 0) return;
        onlineFavoritePending = true;
        onlineFavoriteItem.setEnabled(false);
        onlineFavoriteState = OnlineFavoriteClient.cachedState(this, gallery.getId());
        if (!identity.equals(onlineFavoriteAccount)) onlineFavoriteIntent = null;
        if (onlineFavoriteIntent == null && onlineFavoriteState != null) onlineFavoriteIntent = !onlineFavoriteState;
        onlineFavoriteAccount = identity;
        Boolean intent = onlineFavoriteIntent;
        OnlineFavoriteClient.Result callback = new OnlineFavoriteClient.Result() {
            @Override
            public void onSuccess(boolean favorited) {
                runOnUiThread(() -> {
                    if (identity.equals(onlineFavoriteAccount) && generation == AuthStore.identityGeneration()) {
                        onlineFavoriteIntent = null;
                        onlineFavoriteAccount = null;
                    }
                    updateIcon();
                });
            }

            @Override
            public void onFailure() {
                finishOnlineFavoriteRequest();
            }

            @Override
            public void onSessionExpired() {
                finishOnlineFavoriteRequest(R.string.account_session_expired, null, identity);
            }

            @Override
            public void onRateLimited(long retryAfterMillis) {
                finishOnlineFavoriteRateLimit(retryAfterMillis);
            }
        };
        if (intent == null) OnlineFavoriteClient.resolve(this, gallery.getId(), identity, generation, callback);
        else OnlineFavoriteClient.setFavorite(this, gallery.getId(), intent, identity, generation, callback);
    }

    private void updateColumnCount(boolean increase) {
        int x = Global.getColumnCount();
        CustomGridLayoutManager manager = (CustomGridLayoutManager) recycler.getLayoutManager();
        if (manager == null) return;
        MenuItem item = ((Toolbar) findViewById(R.id.toolbar)).getMenu().findItem(R.id.change_view);
        if (increase || manager.getSpanCount() != x) {
            if (increase) x = x % 4 + 1;
            int pos = manager.findFirstVisibleItemPosition();
            Global.updateColumnCount(this, x);

            recycler.setLayoutManager(new CustomGridLayoutManager(this, x));
            LogUtility.d("Span count: " + manager.getSpanCount());
            if (adapter != null) {
                adapter.setColCount(Global.getColumnCount());
                recycler.setAdapter(adapter);
                lookup();
                recycler.scrollToPosition(pos);

            }
        }

        if (item != null) {
            switch (x) {
                case 1:
                    item.setIcon(R.drawable.ic_view_1);
                    break;
                case 2:
                    item.setIcon(R.drawable.ic_view_2);
                    break;
                case 3:
                    item.setIcon(R.drawable.ic_view_3);
                    break;
                case 4:
                    item.setIcon(R.drawable.ic_view_4);
                    break;
            }
            Global.setTint(this, item.getIcon());

        }
    }

    private void toInternet() {
        refresher.setEnabled(true);
        InspectorV3.galleryInspector(this, gallery.getId(), new InspectorV3.DefaultInspectorResponse() {
            @Override
            public void onSuccess(List<GenericGallery> galleries) {
                if (galleries.isEmpty()) return;
                Intent intent = new Intent(GalleryActivity.this, GalleryActivity.class);
                LogUtility.d(galleries.get(0).toString());
                intent.putExtra(getPackageName() + ".GALLERY", galleries.get(0));
                runOnUiThread(() -> startActivity(intent));
            }
        }).start();
    }

    private static final int DOWNLOAD_STORAGE_REQUEST = 1;
    private static final int DOWNLOAD_OPTIONS_STORAGE_REQUEST = 2;

    private void requestStorage(boolean forceOptions) {
        requestPermissions(new String[]{Manifest.permission.WRITE_EXTERNAL_STORAGE, Manifest.permission.READ_EXTERNAL_STORAGE},
            forceOptions ? DOWNLOAD_OPTIONS_STORAGE_REQUEST : DOWNLOAD_STORAGE_REQUEST);
    }

    private void startGalleryDownload(boolean forceOptions) {
        if (!detailReady || !(gallery instanceof Gallery)) return;
        if (forceOptions || DownloadPreferences.showOptions(this)) {
            RangeSelector sheet = new RangeSelector(this, (Gallery) gallery);
            sheet.setOnDismissListener(dialog -> supportInvalidateOptionsMenu());
            sheet.show();
        } else {
            DownloadGalleryV2.downloadFullGallery(this, gallery, DownloadPreferences.prefersZip(this));
        }
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, @NonNull String[] permissions, @NonNull int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        Global.initStorage(this);
        if ((requestCode == DOWNLOAD_STORAGE_REQUEST || requestCode == DOWNLOAD_OPTIONS_STORAGE_REQUEST)
            && grantResults.length > 0 && grantResults[0] == PackageManager.PERMISSION_GRANTED)
            startGalleryDownload(requestCode == DOWNLOAD_OPTIONS_STORAGE_REQUEST);
    }
}
