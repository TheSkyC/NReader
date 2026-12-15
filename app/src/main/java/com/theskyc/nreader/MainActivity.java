// Modified for NReader by TheSkyC (2026); see NOTICE.
package com.theskyc.nreader;

import android.Manifest;
import android.annotation.SuppressLint;
import android.content.Intent;
import android.content.ContentValues;
import android.content.Context;
import android.content.SharedPreferences;
import android.content.res.ColorStateList;
import android.content.pm.PackageManager;
import android.content.res.Configuration;
import android.graphics.Color;
import android.graphics.drawable.Drawable;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.CancellationSignal;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.Parcelable;
import android.text.Editable;
import android.text.Spannable;
import android.text.SpannableString;
import android.text.style.ImageSpan;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.LayoutInflater;
import android.view.Menu;
import android.view.MenuItem;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.inputmethod.EditorInfo;
import android.widget.AdapterView;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import androidx.activity.OnBackPressedCallback;
import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.annotation.DrawableRes;
import androidx.annotation.StringRes;
import androidx.appcompat.app.ActionBar;
import androidx.appcompat.app.ActionBarDrawerToggle;
import androidx.appcompat.app.AppCompatDelegate;
import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.widget.Toolbar;
import androidx.core.os.BundleCompat;
import androidx.core.os.LocaleListCompat;
import androidx.core.view.GravityCompat;
import androidx.drawerlayout.widget.DrawerLayout;
import androidx.lifecycle.Lifecycle;
import androidx.recyclerview.widget.RecyclerView;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.google.android.material.button.MaterialButton;
import com.bumptech.glide.RequestManager;
import com.google.android.material.navigation.NavigationView;
import com.google.android.material.card.MaterialCardView;
import com.google.android.material.color.MaterialColors;
import com.google.android.material.button.MaterialButtonToggleGroup;
import com.google.android.material.snackbar.Snackbar;
import com.google.android.material.textfield.TextInputLayout;
import com.google.android.material.snackbar.Snackbar;
import com.theskyc.nreader.WorkDetailHostActivity;
import com.theskyc.nreader.adapters.ListAdapter;
import com.theskyc.nreader.adapters.SourceWorkAdapter;
import com.theskyc.nreader.components.widgets.InlineSearchBar;
import com.theskyc.nreader.api.AccountSearchTags;
import com.theskyc.nreader.api.InspectorV3;
import com.theskyc.nreader.api.source.SourceId;
import com.theskyc.nreader.api.source.SourcePage;
import com.theskyc.nreader.api.source.SourceWorkSummary;
import com.theskyc.nreader.api.source.SourceDescriptor;
import com.theskyc.nreader.api.source.WorkDetailRoute;
import com.theskyc.nreader.api.source.UnitKey;
import com.theskyc.nreader.api.source.WorkKey;
import com.theskyc.nreader.async.database.OnlineFavoritePageStore;
import com.theskyc.nreader.async.database.SearchPageStore;
import com.theskyc.nreader.api.components.Gallery;
import com.theskyc.nreader.api.components.GenericGallery;
import com.theskyc.nreader.api.components.Ranges;
import com.theskyc.nreader.api.components.Tag;
import com.theskyc.nreader.api.enums.ApiRequestType;
import com.theskyc.nreader.api.enums.Language;
import com.theskyc.nreader.api.enums.SortType;
import com.theskyc.nreader.api.enums.SpecialTagIds;
import com.theskyc.nreader.api.enums.TagStatus;
import com.theskyc.nreader.api.enums.TagType;
import com.theskyc.nreader.async.ScrapeTags;
import com.theskyc.nreader.async.UpdateNotification;
import com.theskyc.nreader.async.UpdateMetadataStore;
import com.theskyc.nreader.async.VersionChecker;
import com.theskyc.nreader.async.update.UpdatePhase;
import com.theskyc.nreader.async.update.UpdateState;
import com.theskyc.nreader.async.update.UpdateStateStore;
import com.theskyc.nreader.loginapi.LoadTags;
import com.theskyc.nreader.async.database.Queries;
import com.theskyc.nreader.async.database.TagRuleEdits;
import com.theskyc.nreader.async.database.SearchPlanStore;
import com.theskyc.nreader.async.downloader.DownloadGalleryV2;
import com.theskyc.nreader.components.activities.BaseActivity;
import com.theskyc.nreader.components.SourcePicker;
import com.theskyc.nreader.components.BundledSources;
import com.theskyc.nreader.components.GlideX;
import com.theskyc.nreader.components.explore.JmExploreProvider;
import com.theskyc.nreader.components.explore.NhentaiExploreMapper;
import com.theskyc.nreader.components.explore.SourceExplorePage;
import com.theskyc.nreader.components.explore.SourceExploreProvider;
import com.theskyc.nreader.components.explore.SourceExploreState;
import com.theskyc.nreader.components.explore.SourceExploreSection;
import com.theskyc.nreader.components.activities.AccountReauthCoordinator;
import com.theskyc.nreader.components.feedback.FeedbackCenter;
import com.theskyc.nreader.components.feedback.FeedbackMessage;
import com.theskyc.nreader.components.views.CacheStatusIndicator;
import com.theskyc.nreader.components.views.DrawerSwipeListener;
import com.theskyc.nreader.components.views.PageSwitcher;
import com.theskyc.nreader.components.widgets.CustomGridLayoutManager;
import com.theskyc.nreader.components.widgets.GalleryListGrid;
import com.theskyc.nreader.settings.AuthSessionStore;
import com.theskyc.nreader.settings.AuthStore;
import com.theskyc.nreader.settings.AccountRuntime;
import com.theskyc.nreader.settings.AccountVault;
import com.theskyc.nreader.settings.Global;
import com.theskyc.nreader.settings.Login;
import com.theskyc.nreader.settings.SourceSelectionStore;
import com.theskyc.nreader.loginapi.NhentaiLoginApi;
import com.theskyc.nreader.utility.LogUtility;
import com.theskyc.nreader.utility.Utility;
import com.theskyc.nreader.utility.network.NetworkUtil;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.Executor;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public class MainActivity extends BaseActivity
    implements NavigationView.OnNavigationItemSelectedListener {

    private static final int CHANGE_LANGUAGE_DELAY = 1000;
    private static final String FAVORITE_SEARCH_QUERY_STATE = "main.favorite.search.query";
    private static final String FAVORITE_SEARCH_EXPANDED_STATE = "main.favorite.search.expanded";
    private static final String FAVORITE_SEARCH_ACTIVE_STATE = "main.favorite.search.active";
    private static final String FAVORITE_SEARCH_PAGE_STATE = "main.favorite.search.page";
    static final String SOURCE_SEARCH_QUERY_EXTRA = "source.search.query";
    static final String SOURCE_SEARCH_ID_EXTRA = "source.search.id";
    private static final String ACCOUNT_TAG_FALLBACK_STATE = "accountTagFallback";
    private static final String ACCOUNT_TAG_FALLBACK_ACCEPTED_STATE = "accountTagFallbackAccepted";
    private static final String FALLBACK_BROWSED_TAG_STATE = "fallbackBrowsedTag";
    private static final String STARTUP_UPDATE_PROMPT_STATE = "main.startup_update_prompt";
    private static final Executor TAG_RULE_READER = Executors.newSingleThreadExecutor();
    private static boolean firstTime = true;//true only when app starting
    private static boolean startupUpdatePending;
    @Nullable private String restoringUpdatePrompt;
    @Nullable private StartupUpdateDialog updatePromptDialog;
    @Nullable private VersionChecker updateActions;
    private UpdateStateStore startupUpdateStore;
    private final Handler startupUpdateHandler = new Handler(Looper.getMainLooper());
    private final Runnable refreshStartupUpdate = this::restoreStartupUpdate;
    private final SharedPreferences.OnSharedPreferenceChangeListener startupUpdateListener = (preferences, key) -> {
        startupUpdateHandler.removeCallbacks(refreshStartupUpdate);
        startupUpdateHandler.post(refreshStartupUpdate);
    };
    private final ActivityResultLauncher<Intent> updateInstallLauncher = registerForActivityResult(
        new ActivityResultContracts.StartActivityForResult(),
        result -> getUpdateActions().onInstallActivityResult(result.getResultCode())
    );
    private final InspectorV3.InspectorResponse startGallery = new MainInspectorResponse() {
        @Override
        public void onSuccess(List<GenericGallery> galleries) {
            Gallery g = galleries.size() == 1 ? (Gallery) galleries.get(0) : Gallery.emptyGallery();
            Intent intent = new Intent(MainActivity.this, WorkDetailHostActivity.class);
            new WorkDetailRoute(new WorkKey(SourceId.NHENTAI, Integer.toString(g.getId())), null, null)
                .writeTo(intent);
            LogUtility.d(g.toString());
            intent.putExtra(getPackageName() + ".GALLERY", g);
            runOnUiThread(() -> {
                startActivity(intent);
                finish();
            });
            LogUtility.d("STARTED");
        }
    };
    private final Handler changeLanguageTimeHandler = new Handler(Objects.requireNonNull(Looper.myLooper()));
    public ListAdapter adapter;
    private Global.DataUsageType lastImagePolicy;
    private final java.util.function.Consumer<NetworkUtil.ConnectionType> imageNetworkObserver = this::onImageNetworkChanged;
    private final InspectorV3.InspectorResponse addDataset = new MainInspectorResponse() {
        @Override
        public void onCacheHit(List<GenericGallery> galleries, long syncedAt) {
            super.onCacheHit(galleries, syncedAt);
            cachedAppendPage = inspector.getPage();
            cachedAppendCount = galleries.size();
        }

        @Override
        public void onSuccess(List<GenericGallery> galleries) {
            if (cachedAppendPage == inspector.getPage()) {
                if (usesSharedNhentaiExplore()) replaceLastNhentaiExploreWorks(cachedAppendCount, galleries);
                else adapter.replaceLastGalleries(cachedAppendCount, galleries);
                if (cachedContentStatus != null
                    && Objects.equals(cachedContentStatus.requestKey, cacheRequestKey()))
                    setCachedContentStatus(null);
                cachedAppendPage = -1;
                cachedAppendCount = 0;
            } else {
                if (usesSharedNhentaiExplore()) addNhentaiExploreWorks(galleries);
                else adapter.addGalleries(galleries);
            }
            if (showingCachedBrowsePage) {
                showingCachedBrowsePage = false;
                hideError();
            }
            updatePageSwitcher(galleries.isEmpty());
        }
    };
    //views
    public MenuItem onlineFavoriteManager;
    private CacheStatusIndicator cachedContentIndicator;
    @Nullable private CachedContentStatus cachedContentStatus;
    private InspectorV3 inspector = null;
    private NavigationView navigationView;
    private InlineSearchBar favoriteSearchBar;
    private String favoriteQuery = "";
    @Nullable private String activeFavoriteQuery;
    private boolean favoriteSearchExpanded;
    private boolean restoreFavoriteSearch;
    private int favoriteSearchPage = 1;
    private ModeType modeType = ModeType.UNKNOWN;
    private int idOpenedGallery = -1;//Position in the recycler of the opened gallery
    private boolean inspecting = false;
    private SortType temporaryType;
    private static final String REQUEST_ERROR_KEY = "home-request-error";
    @Nullable private View.OnClickListener requestErrorRetry;
    private View contentState;
    private ImageView contentStateIcon;
    private TextView contentStateMessage;
    private MaterialButton contentStateAction;
    @Nullable private FrameLayout accountNoticeSlot;
    @Nullable private MaterialCardView accountNoticeCard;
    @Nullable private TextView accountNoticeMessage;
    @Nullable private MaterialButton accountNoticeAction;
    @Nullable private String accountNoticeKey;
    private long normalInspectorRuleRevision = -1;
    private boolean readingTagRules;
    private Tag browsedTag;
    private Tag displayedRuleTag;
    private TagStatus displayedRuleStatus;
    private InspectorV3 blacklistLoadingInspector;
    private InspectorV3 staleAccountSearch;
    private boolean acceptedAccountTagFallback;
    private final Runnable accountFilterObserver = this::refreshAccountFilter;
    private final Runnable favoriteIdentityObserver = this::refreshFavoriteIdentity;
    private final Runnable favoritePageInvalidationObserver = this::handleFavoritePageInvalidation;
    private final LinkedHashMap<Integer, DisplayedFavoritePage> displayedFavoritePages = new LinkedHashMap<>();
    @Nullable private InspectorV3 pendingFavoriteUiRequest;
    @Nullable private OnlineFavoritePageStore.Request favoriteMutationRetry;
    private long favoriteMutationRetryGeneration = -1;
    private final Runnable accountHeaderObserver = this::refreshAccountHeader;
    private final Runnable accountRecoveryObserver = () -> {
        if (isFinishing() || isDestroyed()) return;
        if (!AccountReauthCoordinator.maybeLaunch(this)) showExpiredAccountNoticeIfNeeded();
    };
    private String headerProfileIdentity;
    private long headerProfileGeneration = -1;
    private long favoriteInspectorGeneration = -1;
    private boolean showingCachedFavoritePage;
    private boolean showingCachedBrowsePage;
    private int cachedAppendPage = -1;
    private int cachedAppendCount;
    private PageSwitcher pageSwitcher;
    private static final Executor SOURCE_EXPLORE_REQUESTS = Executors.newSingleThreadExecutor();
    private final LinkedHashMap<SourceId, CancellationSignal> nativeExploreRequests = new LinkedHashMap<>();
    private final LinkedHashMap<SourceId, SourceExploreProvider> exploreProviders = new LinkedHashMap<>();
    private final LinkedHashMap<SourceId, SourceExploreState> exploreStates = new LinkedHashMap<>();
    private final LinkedHashMap<SourceId, SourceWorkAdapter> exploreAdapters = new LinkedHashMap<>();
    private final LinkedHashMap<String, GenericGallery> nhentaiGallerySeeds = new LinkedHashMap<>();
    @Nullable private SourceExploreState nhentaiExploreState;
    @Nullable private InspectorV3 nhentaiInspector;
    private final LinkedHashMap<String, Integer> sectionButtonIds = new LinkedHashMap<>();
    @Nullable private MaterialButtonToggleGroup exploreSections;
    @Nullable private Snackbar explorePageError;
    private String activeJmAccountId;
    private long activeJmAccountGeneration = -1;
    private final Runnable jmAccountObserver = this::refreshJmAccount;
    private final InspectorV3.InspectorResponse
        resetDataset = new MainInspectorResponse() {
        @Override
        public void onSuccess(List<GenericGallery> galleries) {
            super.onSuccess(galleries);
            if (usesSharedNhentaiExplore()) restartNhentaiExploreWorks(galleries);
            else adapter.restartDataset(galleries);
            updatePageSwitcher(galleries.isEmpty());
            if (galleries.isEmpty())
                showContentState(R.string.no_entry_found, R.drawable.ic_search, null);
            else
                runOnUiThread(MainActivity.this::hideContentState);
            runOnUiThread(() -> recycler.smoothScrollToPosition(0));
        }
    };
    final Runnable changeLanguageRunnable = () -> {
        useNormalMode();
        startInspector();
    };
    private DrawerLayout drawerLayout;
    private Toolbar toolbar;
    private SourceId selectedSource = SourceId.NHENTAI;
    private int nhentaiPageSwitcherVisibility = View.GONE;
    private boolean setting = false;
    private GalleryListGrid listGrid;
    private List<Uri> pendingSharedLinks;
    private static final Pattern SHARED_GALLERY_LINK = Pattern.compile(
        "https?://nhentai\\.net/g/\\d+(?:/\\d+)?/?", Pattern.CASE_INSENSITIVE);

    @Override
    public boolean dispatchTouchEvent(MotionEvent event) {
        int action = event.getActionMasked();
        if (cachedContentIndicator != null) {
            if (action == MotionEvent.ACTION_DOWN) cachedContentIndicator.setMultiTouchSequence(false);
            else if (action == MotionEvent.ACTION_POINTER_DOWN) cachedContentIndicator.setMultiTouchSequence(true);
        }
        boolean handled = super.dispatchTouchEvent(event);
        if ((action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) && cachedContentIndicator != null)
            cachedContentIndicator.setMultiTouchSequence(false);
        return handled;
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        selectedSource = SourceSelectionStore.selected(this, BundledSources.registry(), SourceId.NHENTAI);
        lastImagePolicy = Global.getDownloadPolicy();
        TagRuleEdits.changes().observe(this, ignored -> refreshTagRules());
        setContentView(R.layout.activity_main);
        if (savedInstanceState != null) {
            favoriteQuery = savedInstanceState.getString(FAVORITE_SEARCH_QUERY_STATE, "");
            favoriteSearchExpanded = savedInstanceState.getBoolean(FAVORITE_SEARCH_EXPANDED_STATE, false);
            restoreFavoriteSearch = savedInstanceState.containsKey(FAVORITE_SEARCH_ACTIVE_STATE);
            activeFavoriteQuery = savedInstanceState.getString(FAVORITE_SEARCH_ACTIVE_STATE);
            favoriteSearchPage = savedInstanceState.getInt(FAVORITE_SEARCH_PAGE_STATE, 1);
            restoringUpdatePrompt = savedInstanceState.getString(STARTUP_UPDATE_PROMPT_STATE);
        }
        startupUpdateStore = new UpdateStateStore(this);
        startupUpdateStore.registerListener(startupUpdateListener);
        //load inspector
        if (!restoreAccountTagFallback(savedInstanceState)) selectStartMode(getIntent(), getPackageName());
        if (isFirstValidExternalEntry(getIntent())) OnboardingState.complete(this);
        LogUtility.d("Main started with mode " + modeType);
        //init views and actions
        findUsefulViews();
        initializeToolbar();
        initializeNavigationView();
        initializeRecyclerView();
        initializePageSwitcherActions();
        refresher.setOnRefreshListener(() -> {
            if (modeType == ModeType.NORMAL && exploreProviders.containsKey(selectedSource)) {
                refreshExploreSource(selectedSource, true);
                return;
            }
            inspector = inspector.cloneInspector(MainActivity.this, resetDataset);
            if (Global.isInfiniteScrollMain()
                || modeType == ModeType.NORMAL && SourceId.NHENTAI.equals(selectedSource))
                inspector.setPage(1);
            startInspector();
        });

        manageDrawer();
        initializeSourceContent();
        restoreSourceExploreState(savedInstanceState);
        handleSourceSearchIntent(getIntent(), false);
        setActivityTitle();
        if (pendingSharedLinks != null) {
            List<Uri> links = pendingSharedLinks;
            pendingSharedLinks = null;
            String[] labels = new String[links.size()];
            for (int i = 0; i < links.size(); i++) labels[i] = links.get(i).toString();
            new MaterialAlertDialogBuilder(this)
                .setTitle(R.string.title_activity_gallery)
                .setItems(labels, (dialog, which) -> {
                    Intent selected = new Intent(this, MainActivity.class).setData(links.get(which));
                    startActivity(selected);
                    finish();
                })
                .setNegativeButton(R.string.cancel, null)
                .show();
        }
        if (firstTime) checkUpdate();
        if (inspector != null) {
            if (modeType == ModeType.NORMAL && exploreProviders.containsKey(selectedSource)) {
                SourceExploreState state = exploreState(selectedSource);
                if (state.restorePending) restoreExploreSource(selectedSource);
                else refreshExploreSource(selectedSource, false);
            } else if (modeType != ModeType.NORMAL || selectedSource.equals(SourceId.NHENTAI)) {
                startInspector();
            }
        } else {
            LogUtility.e(getIntent().getExtras());
        }

        getOnBackPressedDispatcher().addCallback(this, new OnBackPressedCallback(true) {
            @Override
            public void handleOnBackPressed() {
                if (modeType == ModeType.FAVORITE && favoriteSearchBar.isEditing())
                    hideFavoriteSearch();
                else if (drawerLayout.isDrawerOpen(GravityCompat.START))
                    drawerLayout.closeDrawer(GravityCompat.START);
                else {
                    setEnabled(false);
                    getOnBackPressedDispatcher().onBackPressed();
                    setEnabled(true);
                }
            }
        });
    }

    private boolean isFirstValidExternalEntry(Intent intent) {
        if (!OnboardingState.shouldShow(this)) return false;
        if (Intent.ACTION_VIEW.equals(intent.getAction())) return isValidFirstLaunchLink(intent.getData());
        if (Intent.ACTION_SEND.equals(intent.getAction())) {
            String text = intent.getStringExtra(Intent.EXTRA_TEXT);
            return text != null && !text.trim().isEmpty();
        }
        if (Intent.ACTION_MAIN.equals(intent.getAction())) return false;
        return modeType != ModeType.NORMAL || pendingSharedLinks != null;
    }

    @Override
    protected void onSaveInstanceState(@NonNull Bundle outState) {
        super.onSaveInstanceState(outState);
        if (modeType == ModeType.NORMAL) saveExploreLayoutState(selectedSource);
        saveSourceExploreStates(outState);
        if (updatePromptDialog != null && updatePromptDialog.isShowing()) {
            outState.putString(STARTUP_UPDATE_PROMPT_STATE, updatePromptDialog.getVersion());
        } else if (restoringUpdatePrompt != null) {
            outState.putString(STARTUP_UPDATE_PROMPT_STATE, restoringUpdatePrompt);
        }
        outState.putString(FAVORITE_SEARCH_QUERY_STATE, favoriteQuery);
        outState.putBoolean(FAVORITE_SEARCH_EXPANDED_STATE,
            favoriteSearchExpanded || (favoriteSearchBar != null && favoriteSearchBar.isEditing()));
        if (modeType == ModeType.FAVORITE && inspector != null) {
            outState.putString(FAVORITE_SEARCH_ACTIVE_STATE, activeFavoriteQuery);
            outState.putInt(FAVORITE_SEARCH_PAGE_STATE, inspector.getPage());
        }
        if ((modeType == ModeType.SEARCH || modeType == ModeType.TAG)
            && (acceptedAccountTagFallback || !inspector.isAccountTagScopeCurrent())) {
            // Cloning keeps the request conditions but drops its loaded results.
            outState.putParcelable(ACCOUNT_TAG_FALLBACK_STATE,
                inspector.withoutAccountTags().cloneInspector(this, null));
            outState.putBoolean(ACCOUNT_TAG_FALLBACK_ACCEPTED_STATE, acceptedAccountTagFallback);
            if (modeType == ModeType.TAG) outState.putParcelable(FALLBACK_BROWSED_TAG_STATE, browsedTag);
        }
    }

    private void restoreSourceExploreState(@Nullable Bundle savedInstanceState) {
        if (savedInstanceState == null) return;
        for (SourceExploreState state : exploreStates.values()) {
            String sourceKey = state.sourceId.value();
            state.layoutState = savedInstanceState.getParcelable("main.explore.layout." + sourceKey);
            state.page = Math.max(1, savedInstanceState.getInt("main.explore.page." + sourceKey, 1));
            state.restorePage = state.page;
            state.restorePending = savedInstanceState.getBoolean("main.explore.restore." + sourceKey,
                state.layoutState != null);
            state.query = savedInstanceState.getString("main.explore.query." + sourceKey, "");
            state.sectionId = savedInstanceState.getString("main.explore.section." + sourceKey,
                defaultExploreSection(state.sourceId));
        }
    }

    private void saveSourceExploreStates(@NonNull Bundle outState) {
        for (SourceExploreState state : exploreStates.values()) {
            String sourceKey = state.sourceId.value();
            if (state.layoutState != null)
                outState.putParcelable("main.explore.layout." + sourceKey, state.layoutState);
            outState.putInt("main.explore.page." + sourceKey,
                Math.max(state.restorePage, state.page));
            outState.putBoolean("main.explore.restore." + sourceKey, state.restorePending);
            outState.putString("main.explore.query." + sourceKey, state.query);
            outState.putString("main.explore.section." + sourceKey, state.sectionId);
        }
    }

    private String defaultExploreSection(@NonNull SourceId source) {
        SourceExploreProvider provider = exploreProviders.get(source);
        return provider == null || provider.sections().isEmpty() ? "" : provider.sections().get(0).id();
    }

    @Override
    protected void onNewIntent(@NonNull Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        if (Intent.ACTION_VIEW.equals(intent.getAction()) && intent.getData() != null) {
            WorkDetailRoute route = nhentaiWorkLinkRoute(intent.getData());
            if (route != null) {
                Intent detailIntent = new Intent(this, WorkDetailHostActivity.class);
                route.writeTo(detailIntent);
                startActivity(detailIntent);
                return;
            }
            selectStartMode(intent, getPackageName());
            if (modeType == ModeType.NORMAL) refreshExploreSource(selectedSource, false);
            return;
        }
        if (handleSourceSearchIntent(intent, true)) return;
        selectStartMode(intent, getPackageName());
        if (modeType == ModeType.NORMAL) refreshExploreSource(selectedSource, false);
    }

    private boolean handleSourceSearchIntent(@NonNull Intent intent, boolean refresh) {
        if (!intent.hasExtra(SOURCE_SEARCH_QUERY_EXTRA)
            || !intent.hasExtra(SOURCE_SEARCH_ID_EXTRA) || intent.getStringExtra(SOURCE_SEARCH_QUERY_EXTRA) == null)
            return false;
        SourceId searchSource;
        try {
            searchSource = SourceId.of(intent.getStringExtra(SOURCE_SEARCH_ID_EXTRA));
        } catch (IllegalArgumentException invalidSource) {
            return false;
        }
        if (!searchSource.equals(selectedSource) || !exploreProviders.containsKey(searchSource)) return false;
        String query = intent.getStringExtra(SOURCE_SEARCH_QUERY_EXTRA);
        useNormalMode();
        SourceExploreState state = exploreState(searchSource);
        state.query = query == null ? "" : query;
        resetExplorePosition(state);
        applySelectedSource();
        if (refresh) refreshExploreSource(searchSource, false);
        return true;
    }

    private boolean restoreAccountTagFallback(@Nullable Bundle state) {
        if (state == null) return false;
        InspectorV3 saved = BundleCompat.getParcelable(state, ACCOUNT_TAG_FALLBACK_STATE, InspectorV3.class);
        if (saved == null) return false;
        browsedTag = BundleCompat.getParcelable(state, FALLBACK_BROWSED_TAG_STATE, Tag.class);
        modeType = browsedTag == null ? ModeType.SEARCH : ModeType.TAG;
        inspector = saved.cloneInspector(this, resetDataset);
        acceptedAccountTagFallback = state.getBoolean(ACCOUNT_TAG_FALLBACK_ACCEPTED_STATE);
        if (!acceptedAccountTagFallback) inspector.requireAccountTagFallback();
        return true;
    }

    private void startInspector() {
        if (modeType == ModeType.NORMAL && exploreProviders.containsKey(selectedSource)) {
            refreshExploreSource(selectedSource, false);
            return;
        }
        if (modeType == ModeType.NORMAL && SourceId.NHENTAI.equals(selectedSource))
            nhentaiInspector = inspector;
        cancelRequestError();
        favoriteMutationRetry = null;
        if (modeType == ModeType.NORMAL && Login.wantsAccountTag() && !Login.hasCurrentOnlineTags()) {
            if (Login.isOnlineTagMutationPending()) refresher.setRefreshing(true);
            else loadInitialOnlineTags(inspector);
        } else {
            if (modeType == ModeType.NORMAL && normalInspectorRuleRevision != TagRuleEdits.revision()) {
                refreshTagRules();
                return;
            }
            if (modeType == ModeType.NORMAL && !inspector.usesCurrentDefaultAccountTags()) {
                int page = inspector.getPage();
                SortType sort = inspector.getSortType();
                inspector.cancelRequest();
                inspector = InspectorV3.searchInspector(this, null, null, page, sort, null, inspector.getResponse());
            }
            InspectorV3 request = inspector;
            pendingFavoriteUiRequest = modeType == ModeType.FAVORITE ? request : null;
            long ruleRevision = normalInspectorRuleRevision;
            if (modeType == ModeType.FAVORITE) favoriteInspectorGeneration = AuthStore.identityGeneration();
            boolean normal = modeType == ModeType.NORMAL;
            if (!normal && !request.isAccountTagScopeCurrent()) {
                if (!normal) stopStaleAccountSearch(request);
                return;
            }
            if (modeType == ModeType.TAG && request.excludesTag(browsedTag)) {
                request.cancelRequest();
                inspecting = false;
                refresher.setRefreshing(false);
                adapter.restartDataset(java.util.Collections.emptyList());
                pageSwitcher.setVisibility(View.GONE);
                hideError();
                showAccountNotice("tag-search-conflict", R.string.context_tag_search_conflict,
                    R.string.context_edit_this_search, view -> {
                        if (inspector != request || !request.isAccountTagScopeCurrent()) return;
                        Intent editor = new Intent(this, SearchActivity.class);
                        editor.putExtra(getPackageName() + SearchActivity.BROWSED_TAG_EXTRA, browsedTag);
                        editor.putParcelableArrayListExtra(getPackageName() + SearchActivity.INITIAL_TAGS_EXTRA,
                            request.copyPortableTags());
                        startActivity(editor);
                    });
                return;
            }
            hideAccountNotice("tag-search-conflict");
            java.util.function.BooleanSupplier current = () -> !isFinishing() && !isDestroyed() && inspector == request
                && request.isFavoriteIdentityCurrent() && request.isAccountTagScopeCurrent() && (!normal
                || (ruleRevision == TagRuleEdits.revision() && request.usesCurrentDefaultAccountTags()));
            request.setResultCurrent(current);
            InspectorV3.InspectorResponse delegate = request.getResponse();
            request.setDeliveryResponse(new InspectorV3.InspectorResponse() {
                private boolean failureDelivered;
                private boolean lastDeliveryFromCache;

                private void deliver(Runnable action) {
                    runOnUiThread(() -> { if (current.getAsBoolean()) action.run(); });
                }
                @Override public boolean shouldStart(InspectorV3 value) { return current.getAsBoolean() && delegate.shouldStart(value); }
                @Override public void onStart() { deliver(delegate::onStart); }
                @Override public void onSuccess(List<GenericGallery> galleries) {
                    deliver(() -> {
                        if (request.isFavoritePageDeliveryCurrent()) {
                            delegate.onSuccess(galleries);
                            rememberFavoritePage(request, delegate, false);
                            lastDeliveryFromCache = false;
                        }
                    });
                }
                @Override public void onCacheHit(List<GenericGallery> galleries, long syncedAt) {
                    deliver(() -> {
                        if (request.isFavoritePageCacheDeliveryCurrent()) {
                            delegate.onCacheHit(galleries, syncedAt);
                            rememberFavoritePage(request, delegate, true);
                            lastDeliveryFromCache = true;
                        }
                    });
                }
                @Override public void onFailure(Exception error) {
                    deliver(() -> {
                        failureDelivered = true;
                        delegate.onFailure(error);
                    });
                }
                @Override public void onEnd() {
                    runOnUiThread(() -> {
                        if (isFinishing() || isDestroyed() || inspector != request) return;
                        if (pendingFavoriteUiRequest == request) pendingFavoriteUiRequest = null;
                        boolean invalid = current.getAsBoolean() && (!request.isFavoritePageDeliveryCurrent()
                            || (lastDeliveryFromCache && !request.isFavoritePageCacheDeliveryCurrent()));
                        if (invalid) {
                            DisplayedFavoritePage displayed = displayedFavoritePages.get(request.getPage());
                            if (displayed != null && displayed.request == request.getFavoritePageDeliveryRequest()) {
                                removeInvalidFavoritePages();
                                if (inspector != request) return;
                            }
                            if (modeType == ModeType.FAVORITE && (delegate == resetDataset || delegate == addDataset)) {
                                resetInvalidFavoritePages();
                                return;
                            }
                            if (!failureDelivered) {
                                failureDelivered = true;
                                delegate.onFailure(new java.io.IOException("Online favorite page expired"));
                            }
                        }
                        delegate.onEnd();
                        if (!normal && !request.isAccountTagScopeCurrent()) stopStaleAccountSearch(request);
                    });
                }
            });
            request.start();
        }
    }

    private void rememberFavoritePage(InspectorV3 request, InspectorV3.InspectorResponse delegate,
                                      boolean cached) {
        if (delegate == resetDataset) displayedFavoritePages.clear();
        if (modeType != ModeType.FAVORITE || (delegate != resetDataset && delegate != addDataset)) return;
        OnlineFavoritePageStore.Request token = request.getFavoritePageDeliveryRequest();
        if (token != null) displayedFavoritePages.put(request.getPage(), new DisplayedFavoritePage(token, cached));
    }

    private void handleFavoritePageInvalidation() {
        removeInvalidFavoritePages();
        resumeFavoriteMutationRetry();
    }

    private void removeInvalidFavoritePages() {
        if (isFinishing() || isDestroyed() || modeType != ModeType.FAVORITE || inspector == null || adapter == null)
            return;
        boolean invalid = false;
        for (DisplayedFavoritePage page : displayedFavoritePages.values()) {
            if (!(page.cached
                ? OnlineFavoritePageStore.isCachedDeliveryCurrent(page.request)
                : OnlineFavoritePageStore.isDeliveryCurrent(page.request))) {
                invalid = true;
                break;
            }
        }
        if (!invalid) return;
        if (pendingFavoriteUiRequest == inspector && inspector.getResponse() != resetDataset
            && inspector.getResponse() != addDataset) {
            clearDisplayedFavoritePages();
            return;
        }
        if (inspector.getResponse() == resetDataset && inspector.isFavoritePageDeliveryCurrent()
            && pendingFavoriteUiRequest == inspector) {
            clearDisplayedFavoritePages();
            return;
        }
        resetInvalidFavoritePages();
    }

    private void clearDisplayedFavoritePages() {
        displayedFavoritePages.clear();
        adapter.restartDataset(java.util.Collections.emptyList());
        showingCachedFavoritePage = false;
        setCachedContentStatus(null);
        cachedAppendPage = -1;
        cachedAppendCount = 0;
    }

    private void resetInvalidFavoritePages() {
        OnlineFavoritePageStore.Request mutationRequest = null;
        for (DisplayedFavoritePage page : displayedFavoritePages.values()) {
            if (OnlineFavoritePageStore.mutationStatus(page.request) != OnlineFavoritePageStore.MutationStatus.NONE) {
                mutationRequest = page.request;
                break;
            }
        }
        if (mutationRequest == null) {
            OnlineFavoritePageStore.Request request = inspector.getFavoritePageDeliveryRequest();
            if (request != null
                && OnlineFavoritePageStore.mutationStatus(request) != OnlineFavoritePageStore.MutationStatus.NONE)
                mutationRequest = request;
        }
        clearDisplayedFavoritePages();
        inspector.cancelRequest();
        pendingFavoriteUiRequest = null;
        inspector = inspector.cloneInspector(this, resetDataset);
        inspector.setPage(1);
        inspecting = false;
        refresher.setRefreshing(false);
        resetDataset.onFailure(new java.io.IOException("Online favorite page expired"));
        favoriteMutationRetry = mutationRequest;
        favoriteMutationRetryGeneration = favoriteInspectorGeneration;
        resumeFavoriteMutationRetry();
    }

    private void resumeFavoriteMutationRetry() {
        OnlineFavoritePageStore.Request request = favoriteMutationRetry;
        if (request == null) return;
        if (isFinishing() || isDestroyed() || modeType != ModeType.FAVORITE
            || favoriteMutationRetryGeneration != AuthStore.identityGeneration()) {
            favoriteMutationRetry = null;
            return;
        }
        OnlineFavoritePageStore.MutationStatus status = OnlineFavoritePageStore.mutationStatus(request);
        if (status == OnlineFavoritePageStore.MutationStatus.ACTIVE) return;
        if (!getLifecycle().getCurrentState().isAtLeast(androidx.lifecycle.Lifecycle.State.STARTED)) return;
        favoriteMutationRetry = null;
        if (status == OnlineFavoritePageStore.MutationStatus.READY) startInspector();
    }

    private static final class DisplayedFavoritePage {
        final OnlineFavoritePageStore.Request request;
        final boolean cached;
        DisplayedFavoritePage(OnlineFavoritePageStore.Request request, boolean cached) {
            this.request = request;
            this.cached = cached;
        }
    }

    private void refreshFavoriteIdentity() {
        if (isFinishing() || isDestroyed() || modeType != ModeType.FAVORITE || inspector == null) return;
        long generation = AuthStore.identityGeneration();
        if (generation < 0 || generation == favoriteInspectorGeneration) return;
        favoriteMutationRetry = null;
        if (inspector.getRequestType() == ApiRequestType.FAVORITE) {
            inspector = inspector.cloneInspector(this, resetDataset);
            inspector.setPage(1);
        } else {
            inspector = InspectorV3.favoriteInspector(this, null, 1, resetDataset);
        }
        displayedFavoritePages.clear();
        adapter.restartDataset(java.util.Collections.emptyList());
        startInspector();
    }

    private void refreshAccountFilter() {
        if (isFinishing() || isDestroyed() || inspector == null
            || (modeType == ModeType.NORMAL && exploreProviders.containsKey(selectedSource))) return;
        if (modeType != ModeType.NORMAL) {
            if (!inspector.isAccountTagScopeCurrent()) stopStaleAccountSearch(inspector);
            else {
                staleAccountSearch = null;
                hideAccountNotice("stale-account-search");
            }
            return;
        }
        if (blacklistLoadingInspector != null) return;
        if (inspector.usesCurrentDefaultAccountTags()
            && (!Login.wantsAccountTag() || Login.hasCurrentOnlineTags())) {
            if (Login.hasCurrentOnlineTags()) {
                staleAccountSearch = null;
                hideAccountNotice("stale-account-search");
            }
            return;
        }
        inspector.cancelRequest();
        inspector = inspector.cloneInspector(this, resetDataset);
        adapter.restartDataset(java.util.Collections.emptyList());
        startInspector();
    }

    private void stopStaleAccountSearch(InspectorV3 request) {
        if (staleAccountSearch == request) return;
        staleAccountSearch = request;
        request.cancelRequest();
        inspecting = false;
        refresher.setRefreshing(false);
        adapter.restartDataset(java.util.Collections.emptyList());
        pageSwitcher.setVisibility(View.GONE);
        hideError();
        showAccountNotice("stale-account-search", R.string.online_blacklist_search_unavailable,
            R.string.online_blacklist_search_without, view -> {
                if (inspector != request || isFinishing() || isDestroyed()) return;
                staleAccountSearch = null;
                hideAccountNotice("stale-account-search");
                inspector = request.withoutAccountTags().cloneInspector(this, resetDataset);
                inspector.setPage(1);
                acceptedAccountTagFallback = true;
                setActivityTitle();
                invalidateOptionsMenu();
                startInspector();
            });
    }

    @Override
    protected void onStart() {
        super.onStart();
        NetworkUtil.observe(imageNetworkObserver);
        onImageNetworkChanged(NetworkUtil.getType());
        OnlineFavoritePageStore.observeInvalidations(favoritePageInvalidationObserver);
        Login.observeOnlineTags(accountFilterObserver);
        AuthStore.observeIdentityChanges(accountFilterObserver);
        AuthStore.observeIdentityChanges(favoriteIdentityObserver);
        AuthStore.observeIdentityChanges(accountHeaderObserver);
        AuthStore.observeIdentityChanges(accountRecoveryObserver);
        AuthStore.observeIdentityChanges(jmAccountObserver);
        refreshAccountFilter();
        refreshFavoriteIdentity();
        handleFavoritePageInvalidation();
        refreshAccountHeader();
        refreshJmAccount();
    }

    @Override
    protected void onStop() {
        NetworkUtil.removeObserver(imageNetworkObserver);
        OnlineFavoritePageStore.removeInvalidationObserver(favoritePageInvalidationObserver);
        Login.removeOnlineTagsObserver(accountFilterObserver);
        AuthStore.removeIdentityObserver(accountFilterObserver);
        AuthStore.removeIdentityObserver(favoriteIdentityObserver);
        AuthStore.removeIdentityObserver(accountHeaderObserver);
        AuthStore.removeIdentityObserver(accountRecoveryObserver);
        AuthStore.removeIdentityObserver(jmAccountObserver);
        if (Login.getUser() == null) {
            headerProfileIdentity = null;
            headerProfileGeneration = -1;
        }
        super.onStop();
    }

    private void onImageNetworkChanged(NetworkUtil.ConnectionType type) {
        Global.DataUsageType currentPolicy = Global.getDownloadPolicy(type);
        Global.DataUsageType previousPolicy = lastImagePolicy;
        lastImagePolicy = currentPolicy;
        if (previousPolicy == Global.DataUsageType.NONE && currentPolicy != Global.DataUsageType.NONE
            && Global.getDownloadPolicy() != Global.DataUsageType.NONE && adapter != null) {
            adapter.reloadAttachedCovers();
        }
    }

    private void loadInitialOnlineTags(InspectorV3 pendingInspector) {
        if (exploreProviders.containsKey(selectedSource)) return;
        if (blacklistLoadingInspector == pendingInspector) return;
        hideError();
        blacklistLoadingInspector = pendingInspector;
        long generation = AuthStore.identityGeneration();
        long restoreGeneration = Login.onlineTagsRestoreGeneration();
        refresher.setRefreshing(true);
        new LoadTags(this, (successful, rateLimit) -> runOnUiThread(() -> {
            if (blacklistLoadingInspector == pendingInspector) blacklistLoadingInspector = null;
            if (isFinishing() || isDestroyed() || inspector != pendingInspector || modeType != ModeType.NORMAL) return;
            refresher.setRefreshing(false);
            long currentGeneration = AuthStore.identityGeneration();
            if (currentGeneration < 0) return;
            if (generation != currentGeneration || restoreGeneration != Login.onlineTagsRestoreGeneration()) {
                startInspector();
                return;
            }
            if (Login.wantsAccountTag() && Login.isOnlineTagMutationPending()) {
                refresher.setRefreshing(true);
                return;
            }
            if (!Login.wantsAccountTag() || Login.hasCurrentOnlineTags()) {
                startInspector();
            } else if (AuthSessionStore.hasStoredSession(this) && AuthSessionStore.identity(this) == null) {
                hideAccountNotice("stale-account-search");
                showAccountNotice("expired-account-session", R.string.online_blacklist_session_expired,
                    R.string.account_sign_in, view -> openAccountSignIn());
            } else {
                showContentState(rateLimitMessage(rateLimit), R.drawable.ic_refresh, view -> {
                    if (inspector == pendingInspector && modeType == ModeType.NORMAL) {
                        loadInitialOnlineTags(pendingInspector);
                    }
                });
            }
        })).start();
    }

    private String rateLimitMessage(@Nullable com.theskyc.nreader.api.ApiRateLimitException rateLimit) {
        if (rateLimit == null) return getString(R.string.online_blacklist_load_error);
        long wait = rateLimit.getRetryAfterMillis();
        if (wait > 0 && wait <= 7L * 24 * 60 * 60 * 1000) {
            String time = android.text.format.DateUtils.formatDateTime(this,
                System.currentTimeMillis() + wait, android.text.format.DateUtils.FORMAT_SHOW_DATE
                    | android.text.format.DateUtils.FORMAT_SHOW_TIME);
            return getString(R.string.api_rate_limited_until, time);
        }
        return getString(R.string.api_rate_limited);
    }

    private void manageDrawer() {
        if (modeType != ModeType.NORMAL) {
            drawerLayout.setDrawerLockMode(DrawerLayout.LOCK_MODE_LOCKED_CLOSED);
        } else {
            recycler.addOnItemTouchListener(new DrawerSwipeListener(drawerLayout));
            ActionBarDrawerToggle toggle = new ActionBarDrawerToggle(this, drawerLayout, toolbar, R.string.navigation_drawer_open, R.string.navigation_drawer_close);
            drawerLayout.addDrawerListener(toggle);
            toggle.syncState();
        }
    }

    private void setActivityTitle() {
        ActionBar actionBar = Objects.requireNonNull(getSupportActionBar());
        switch (modeType) {
            case FAVORITE:
                actionBar.setTitle(R.string.favorite_online_manga);
                break;
            case SEARCH:
                String query = inspector.getSearchQuery();
                if (query.isEmpty()) actionBar.setTitle(R.string.search_filters_title);
                else actionBar.setTitle(query);
                break;
            case TAG:
                if (browsedTag != null) actionBar.setTitle(browsedTag.getName());
                break;
            case NORMAL:
                bindSourcePickerTitle(actionBar);
                break;
            default:
                actionBar.setTitle(R.string.app_name);
                break;
        }
    }

    private void bindSourcePickerTitle(@NonNull ActionBar actionBar) {
        SourceDescriptor descriptor = BundledSources.registry().find(selectedSource);
        String sourceName = descriptor == null ? getString(R.string.app_name)
            : getString(descriptor.displayNameResource());
        SpannableString title = new SpannableString(sourceName + " \uFFFC");
        Drawable chevron = androidx.appcompat.content.res.AppCompatResources.getDrawable(
            this, R.drawable.ic_chevron_down);
        if (chevron != null) {
            int size = Math.round(16 * getResources().getDisplayMetrics().density);
            chevron.setBounds(0, 0, size, size);
            chevron.setTint(com.google.android.material.color.MaterialColors.getColor(
                toolbar, com.google.android.material.R.attr.colorOnSurface));
            title.setSpan(new ImageSpan(chevron, ImageSpan.ALIGN_CENTER), sourceName.length() + 1,
                title.length(), Spannable.SPAN_EXCLUSIVE_EXCLUSIVE);
        }
        actionBar.setTitle(title);
        toolbar.post(() -> {
            for (int index = 0; index < toolbar.getChildCount(); index++) {
                View child = toolbar.getChildAt(index);
                if (!(child instanceof TextView)
                    || !((TextView) child).getText().toString().startsWith(sourceName)) continue;
                TextView titleView = (TextView) child;
                titleView.setClickable(true);
                titleView.setFocusable(true);
                titleView.setContentDescription(getString(R.string.source_picker_title));
                titleView.setOnClickListener(view -> SourcePicker.show(this, selectedSource));
                break;
            }
        });
    }

    private void initializeSourceContent() {
        for (SourceExploreProvider provider : BundledSources.exploreProviders(this)) {
            if (exploreProviders.put(provider.sourceId(), provider) != null)
                throw new IllegalStateException("Duplicate Explore provider: " + provider.sourceId());
        }
        nhentaiExploreState = new SourceExploreState(SourceId.NHENTAI);
        exploreStates.put(SourceId.NHENTAI, nhentaiExploreState);
        exploreAdapters.put(SourceId.NHENTAI,
            new SourceWorkAdapter(nhentaiExploreState.works, this::openSourceWork));
        for (SourceExploreProvider provider : exploreProviders.values()) {
            SourceExploreState state = new SourceExploreState(provider.sourceId());
            state.sectionId = defaultExploreSection(provider.sourceId());
            exploreStates.put(provider.sourceId(), state);
            exploreAdapters.put(provider.sourceId(), new SourceWorkAdapter(state.works, this::openSourceWork));
        }
        exploreSections = findViewById(R.id.explore_sections);
        bindExploreSections();
        exploreSections.addOnButtonCheckedListener(this::onExploreSectionChecked);
        applySelectedSource();
    }

    @NonNull
    private SourceExploreState exploreState(@NonNull SourceId source) {
        SourceExploreState state = exploreStates.get(source);
        if (state == null) throw new IllegalStateException("Explore provider is not registered: " + source);
        return state;
    }

    private void bindExploreSections() {
        exploreSections.removeAllViews();
        sectionButtonIds.clear();
        SourceExploreProvider provider = exploreProviders.get(selectedSource);
        boolean hasSections = provider != null && !provider.sections().isEmpty();
        View scroll = findViewById(R.id.explore_sections_scroll);
        scroll.setVisibility(hasSections ? View.VISIBLE : View.GONE);
        if (!hasSections) return;

        for (SourceExploreSection section : provider.sections()) {
            MaterialButton button = new MaterialButton(this, null,
                com.google.android.material.R.attr.materialButtonOutlinedStyle);
            button.setId(View.generateViewId());
            button.setText(section.titleResource());
            button.setMinHeight(Math.round(48 * getResources().getDisplayMetrics().density));
            button.setLayoutParams(new ViewGroup.MarginLayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
            button.setTag(section.id());
            exploreSections.addView(button);
            sectionButtonIds.put(section.id(), button.getId());
        }
        String selectedSection = exploreSectionFor(selectedSource);
        Integer selectedButton = sectionButtonIds.get(selectedSection);
        if (selectedButton != null) exploreSections.check(selectedButton);
    }

    private void onExploreSectionChecked(@NonNull MaterialButtonToggleGroup group, int checkedId,
                                         boolean isChecked) {
        if (!isChecked) return;
        View button = group.findViewById(checkedId);
        if (button == null || !(button.getTag() instanceof String)) return;
        String id = (String) button.getTag();
        if (id.equals(exploreSectionFor(selectedSource))) return;
        setExploreSectionFor(selectedSource, id);
        resetExploreSource(selectedSource);
    }

    private String exploreSectionFor(@NonNull SourceId source) {
        return exploreState(source).sectionId;
    }

    private void setExploreSectionFor(@NonNull SourceId source, @NonNull String sectionId) {
        exploreState(source).sectionId = sectionId;
    }

    private void resetExploreSource(@NonNull SourceId source) {
        resetExplorePosition(exploreState(source));
        refreshExploreSource(source, false);
    }

    private void resetExplorePosition(@NonNull SourceExploreState state) {
        state.layoutState = null;
        state.page = 1;
        state.restorePage = 1;
        state.restorePending = false;
    }

    public void selectSource(@NonNull SourceId source) {
        if (modeType != ModeType.NORMAL || selectedSource.equals(source)) return;
        com.theskyc.nreader.api.source.SourceDescriptor descriptor =
            BundledSources.registry().find(source);
        if (descriptor == null || !descriptor.isAvailable()
            || !SourceSelectionStore.isEnabled(this, BundledSources.registry(), descriptor)) return;
        dismissExplorePageError();
        saveExploreLayoutState(selectedSource);
        if (SourceId.NHENTAI.equals(selectedSource) && modeType == ModeType.NORMAL)
            nhentaiInspector = inspector;
        SourceSelectionStore.select(this, source, BundledSources.registry());
        if (SourceId.NHENTAI.equals(selectedSource) && modeType == ModeType.NORMAL)
            nhentaiPageSwitcherVisibility = pageSwitcher.getVisibility();
        selectedSource = source;
        updateSourceNavigationItems();
        applySelectedSource();
        SourceWorkAdapter sourceAdapter = exploreAdapters.get(source);
        if (sourceAdapter != null) {
            SourceExploreState state = exploreStates.get(source);
            if (inspector != null) inspector.cancelRequest();
            inspector = null;
            if (SourceId.NHENTAI.equals(source)) {
                inspector = nhentaiInspector;
                if (inspector == null) {
                    inspector = InspectorV3.searchInspector(this, null, null, 1,
                        Global.getSortType(), null, resetDataset);
                    nhentaiInspector = inspector;
                }
                inspector = inspector.cloneInspector(this, resetDataset);
                inspector.setPage(Math.max(1, state.page));
                nhentaiInspector = inspector;
                startInspector();
            }
            if (recycler != null) recycler.setAdapter(sourceAdapter);
            pageSwitcher.setVisibility(SourceId.NHENTAI.equals(source)
                ? nhentaiPageSwitcherVisibility : View.GONE);
            cachedContentIndicator.setVisibility(View.GONE);
            if (state.works.isEmpty() && !SourceId.NHENTAI.equals(source)) {
                if (state.restorePending) restoreExploreSource(source);
                else refreshExploreSource(source, false);
            } else {
                restoreExploreLayoutState(source);
                if (state != nhentaiExploreState && state.requestFailed) showExploreError(source, false);
            }
        }
        invalidateOptionsMenu();
    }

    private void applySelectedSource() {
        refresher.setRefreshing(false);
        refresher.setVisibility(View.VISIBLE);
        contentState.setVisibility(View.GONE);
        SourceWorkAdapter sourceAdapter = exploreAdapters.get(selectedSource);
        boolean sourceFeedSelected = modeType == ModeType.NORMAL && sourceAdapter != null;
        cachedContentIndicator.setVisibility(sourceFeedSelected ? View.GONE : View.VISIBLE);
        if (sourceFeedSelected) {
            if (recycler != null && recycler.getAdapter() != sourceAdapter) recycler.setAdapter(sourceAdapter);
            pageSwitcher.setVisibility(SourceId.NHENTAI.equals(selectedSource)
                ? nhentaiPageSwitcherVisibility : View.GONE);
            bindExploreSections();
        } else {
            pageSwitcher.setVisibility(nhentaiPageSwitcherVisibility);
            bindExploreSections();
        }
        setActivityTitle();
    }

    public RecyclerView sourceRecyclerView() {
        return recycler;
    }

    public void restoreNhentaiAdapter() {
        if (recycler != null && adapter != null && SourceId.NHENTAI.equals(selectedSource))
            recycler.setAdapter(adapter);
    }

    public void finishSourceRefresh() {
        if (refresher != null) refresher.setRefreshing(false);
    }

    private void refreshJmAccount() {
        AccountVault.Account account = AccountRuntime.activeAccount(SourceId.JMCOMIC);
        String accountId = account == null ? null : account.id;
        long identityGeneration = AuthStore.identityGeneration();
        if (identityGeneration == activeJmAccountGeneration && Objects.equals(accountId, activeJmAccountId)) return;
        activeJmAccountGeneration = identityGeneration;
        activeJmAccountId = accountId;
        if (modeType == ModeType.NORMAL && SourceId.JMCOMIC.equals(selectedSource))
            refreshExploreSource(SourceId.JMCOMIC, false);
    }

    private void restoreExploreSource(@NonNull SourceId source) {
        refreshExploreSource(source, true);
    }

    private void refreshExploreSource(@NonNull SourceId source, boolean restorePosition) {
        SourceExploreState state = exploreState(source);
        dismissExplorePageError();
        cancelExploreRequest(state);
        SourceWorkAdapter sourceAdapter = exploreAdapters.get(source);
        state.works.clear();
        if (sourceAdapter != null) sourceAdapter.notifyDataSetChanged();
        SourceExploreProvider provider = exploreProviders.get(source);
        state.continuation = provider == null ? null : provider.firstPageToken();
        if (restorePosition) {
            state.page = 0;
            state.restorePage = Math.max(1, state.restorePage);
            state.restorePending = true;
        } else {
            state.page = 0;
            state.restorePage = 1;
            state.restorePending = false;
            state.layoutState = null;
        }
        state.requestFailed = false;
        if (provider != null && provider.usesNativeRefresh()) {
            if (recycler != null && sourceAdapter != null && recycler.getAdapter() != sourceAdapter)
                recycler.setAdapter(sourceAdapter);
            bindExploreSections();
            loadNextExplorePage(source, true);
            return;
        }
        if (recycler != null && sourceAdapter != null && recycler.getAdapter() != sourceAdapter)
            recycler.setAdapter(sourceAdapter);
        bindExploreSections();
        loadNextExplorePage(source, true);
    }

    private void loadNextExplorePage(@NonNull SourceId source, boolean replace) {
        SourceExploreState state = exploreState(source);
        if (state.loading || state.continuation == null || modeType != ModeType.NORMAL
            || !source.equals(selectedSource)) return;
        String continuation = state.continuation;
        int page = state.page + 1;
        int generation = state.generation.incrementAndGet();
        CancellationSignal signal = new CancellationSignal();
        state.requestSignal = signal;
        state.loading = true;
        refresher.setRefreshing(replace);
        SourceExploreProvider provider = exploreProviders.get(source);
        SourceWorkAdapter sourceAdapter = exploreAdapters.get(source);
        if (provider == null) {
            state.loading = false;
            state.requestFailed = true;
            refresher.setRefreshing(false);
            showExploreError(source, state.works.isEmpty());
            return;
        }
        if (provider.usesNativeRefresh()) {
            CancellationSignal previous = nativeExploreRequests.put(source, signal);
            if (previous != null) previous.cancel();
            try {
                provider.refreshNative(continuation, signal,
                    result -> runOnUiThread(() -> applyExplorePage(source, state, sourceAdapter, signal,
                        generation, page, result)),
                    failure -> runOnUiThread(() -> failExplorePage(source, state, signal, generation, failure)));
            } catch (java.io.IOException | RuntimeException failure) {
                failExplorePage(source, state, signal, generation, failure);
            }
            return;
        }
        String query = state.query;
        String sectionId = state.sectionId;
        SOURCE_EXPLORE_REQUESTS.execute(() -> {
            SourceExplorePage result;
            try {
                result = query.isEmpty() ? provider.browse(sectionId, continuation, signal)
                    : provider.search(query, continuation, signal);
            } catch (java.io.IOException | RuntimeException failure) {
                runOnUiThread(() -> {
                    if (generation != state.generation.get() || isFinishing() || isDestroyed()) return;
                    state.loading = false;
                    state.requestSignal = null;
                    if (source.equals(selectedSource)) refresher.setRefreshing(false);
                    state.requestFailed = true;
                    LogUtility.w("Unable to load a source Explore page", failure);
                    if (source.equals(selectedSource)) showExploreError(source, state.works.isEmpty());
                });
                return;
            }
            runOnUiThread(() -> {
                applyExplorePage(source, state, sourceAdapter, signal, generation, page, result);
            });
        });
    }

    private void applyExplorePage(@NonNull SourceId source, @NonNull SourceExploreState state,
                                  @Nullable SourceWorkAdapter sourceAdapter, @NonNull CancellationSignal signal,
                                  int generation, int page, @NonNull SourceExplorePage result) {
        if (generation != state.generation.get() || signal.isCanceled() || isFinishing() || isDestroyed()) return;
        state.loading = false;
        state.requestSignal = null;
        nativeExploreRequests.remove(source, signal);
        if (source.equals(selectedSource)) refresher.setRefreshing(false);
        if (result.directWork() != null) {
            if (source.equals(selectedSource))
                openSourceWork(new SourceWorkSummary(result.directWork(), state.query, null, null));
            return;
        }
        SourcePage<SourceWorkSummary> resultPage = result.page();
        state.continuation = resultPage.continuation();
        state.page = page;
        if (!resultPage.items().isEmpty()) {
            int start = state.works.size();
            state.works.addAll(resultPage.items());
            if (sourceAdapter != null)
                sourceAdapter.notifyItemRangeInserted(start, resultPage.items().size());
        }
        state.requestFailed = false;
        if (!source.equals(selectedSource)) return;
        if (state.works.isEmpty()) showExploreEmpty(source);
        else hideContentState();
        if (page < state.restorePage && state.continuation != null) {
            loadNextExplorePage(source, false);
            return;
        }
        state.restorePage = 1;
        state.restorePending = false;
        if (state.layoutState != null) {
            Parcelable layoutState = state.layoutState;
            state.layoutState = null;
            recycler.post(() -> {
                RecyclerView.LayoutManager currentLayout = recycler.getLayoutManager();
                if (source.equals(selectedSource) && recycler.getAdapter() == sourceAdapter
                    && currentLayout != null) currentLayout.onRestoreInstanceState(layoutState);
            });
        }
        if (page <= state.page && state.continuation != null && recycler.getChildCount() == 0)
            loadNextExplorePage(source, false);
    }

    private void failExplorePage(@NonNull SourceId source, @NonNull SourceExploreState state,
                                 @NonNull CancellationSignal signal, int generation, @NonNull Exception failure) {
        if (generation != state.generation.get() || signal.isCanceled() || isFinishing() || isDestroyed()) return;
        state.loading = false;
        state.requestSignal = null;
        nativeExploreRequests.remove(source, signal);
        if (source.equals(selectedSource)) refresher.setRefreshing(false);
        state.requestFailed = true;
        LogUtility.w("Unable to load a source Explore page", failure);
        if (source.equals(selectedSource)) showExploreError(source, state.works.isEmpty());
    }

    private void loadNextExplorePageIfNeeded(@NonNull SourceId source,
                                             @NonNull RecyclerView recyclerView) {
        SourceExploreState state = exploreState(source);
        if (state.loading || state.continuation == null || state.requestFailed
            || !source.equals(selectedSource) || state.works.isEmpty()) return;
        RecyclerView.LayoutManager layoutManager = recyclerView.getLayoutManager();
        if (!(layoutManager instanceof CustomGridLayoutManager)) return;
        CustomGridLayoutManager manager = (CustomGridLayoutManager) layoutManager;
        if (manager.findLastVisibleItemPosition() >= state.works.size() - 1 - manager.getSpanCount())
            loadNextExplorePage(source, false);
    }

    private void cancelExploreRequest(@NonNull SourceExploreState state) {
        CancellationSignal signal = state.requestSignal;
        if (signal != null) signal.cancel();
        state.requestSignal = null;
        state.generation.incrementAndGet();
        state.loading = false;
        SourceExploreProvider provider = exploreProviders.get(state.sourceId);
        if (provider != null && provider.usesNativeRefresh()) provider.cancelRequests();
        CancellationSignal nativeSignal = nativeExploreRequests.remove(state.sourceId);
        if (nativeSignal != null) nativeSignal.cancel();
        if (refresher != null) refresher.setRefreshing(false);
    }

    private void showExploreError(@NonNull SourceId source, boolean fullScreen) {
        SourceExploreState state = exploreState(source);
        int message = exploreLoadErrorMessage(source);
        if (!fullScreen) {
            hideContentState();
            dismissExplorePageError();
            explorePageError = Snackbar.make(refresher, message, Snackbar.LENGTH_INDEFINITE)
                .setAction(R.string.retry, view -> {
                    dismissExplorePageError();
                    state.requestFailed = false;
                    loadNextExplorePage(source, false);
                });
            explorePageError.addCallback(new Snackbar.Callback() {
                @Override public void onDismissed(Snackbar transientBottomBar, int event) {
                    if (explorePageError == transientBottomBar) explorePageError = null;
                }
            });
            explorePageError.show();
            return;
        }
        contentStateIcon.setImageResource(R.drawable.ic_refresh);
        contentStateMessage.setText(message);
        contentStateAction.setText(R.string.retry);
        contentStateAction.setVisibility(View.VISIBLE);
        contentStateAction.setOnClickListener(view -> {
            if (state.works.isEmpty()) refreshExploreSource(source, false);
            else {
                state.requestFailed = false;
                loadNextExplorePage(source, false);
            }
        });
        contentState.setVisibility(View.VISIBLE);
    }

    private int exploreLoadErrorMessage(@NonNull SourceId source) {
        SourceExploreProvider provider = exploreProviders.get(source);
        return provider == null ? R.string.error_retrieving : provider.loadErrorMessageResource();
    }

    private void dismissExplorePageError() {
        Snackbar error = explorePageError;
        explorePageError = null;
        if (error != null) error.dismiss();
    }

    private void showExploreEmpty(@NonNull SourceId source) {
        contentStateIcon.setImageResource(R.drawable.ic_search);
        contentStateMessage.setText(R.string.no_entry_found);
        contentStateAction.setVisibility(View.GONE);
        contentState.setVisibility(View.VISIBLE);
    }

    private void openSourceWork(@NonNull SourceWorkSummary work) {
        Intent intent = new Intent(this, WorkDetailHostActivity.class);
        new WorkDetailRoute(work.key(), null, null).writeTo(intent);
        intent.putExtra(WorkDetailHostActivity.EXTRA_WORK_ID, work.key().nativeId());
        intent.putExtra(WorkDetailHostActivity.EXTRA_TITLE, work.title());
        intent.putExtra(WorkDetailHostActivity.EXTRA_COVER_URL,
            work.cover() == null ? null : work.cover().toString());
        if (SourceId.NHENTAI.equals(work.key().sourceId())) {
            GenericGallery seed = nhentaiGallerySeeds.get(work.key().nativeId());
            if (seed instanceof Gallery) intent.putExtra(getPackageName() + ".GALLERY", seed);
        }
        startActivity(intent);
    }

    private boolean usesSharedNhentaiExplore() {
        return modeType == ModeType.NORMAL && SourceId.NHENTAI.equals(selectedSource)
            && nhentaiExploreState != null;
    }

    private void restartNhentaiExploreWorks(@NonNull List<GenericGallery> galleries) {
        nhentaiExploreState.works.clear();
        nhentaiGallerySeeds.clear();
        appendNhentaiExploreWorks(galleries);
        exploreAdapters.get(SourceId.NHENTAI).notifyDataSetChanged();
    }

    private void addNhentaiExploreWorks(@NonNull List<GenericGallery> galleries) {
        int start = nhentaiExploreState.works.size();
        appendNhentaiExploreWorks(galleries);
        exploreAdapters.get(SourceId.NHENTAI).notifyItemRangeInserted(start,
            nhentaiExploreState.works.size() - start);
    }

    private void replaceLastNhentaiExploreWorks(int previousCount, @NonNull List<GenericGallery> galleries) {
        int retainedCount = Math.max(0, nhentaiExploreState.works.size() - Math.max(0, previousCount));
        List<SourceWorkSummary> replacement = NhentaiExploreMapper.map(galleries);
        while (nhentaiExploreState.works.size() > retainedCount) {
            SourceWorkSummary removed = nhentaiExploreState.works.remove(nhentaiExploreState.works.size() - 1);
            nhentaiGallerySeeds.remove(removed.key().nativeId());
        }
        nhentaiExploreState.works.addAll(replacement);
        cacheNhentaiGallerySeeds(galleries);
        exploreAdapters.get(SourceId.NHENTAI).notifyDataSetChanged();
    }

    private void appendNhentaiExploreWorks(@NonNull List<GenericGallery> galleries) {
        nhentaiExploreState.works.addAll(NhentaiExploreMapper.map(galleries));
        cacheNhentaiGallerySeeds(galleries);
    }

    private void cacheNhentaiGallerySeeds(@NonNull List<GenericGallery> galleries) {
        for (GenericGallery gallery : galleries) {
            if (gallery != null && gallery.getId() > 0 && gallery.isValid())
                nhentaiGallerySeeds.put(Integer.toString(gallery.getId()), gallery);
        }
    }

    private int displayedBrowseItemCount() {
        if (usesSharedNhentaiExplore()) return nhentaiExploreState.works.size();
        return adapter == null ? 0 : adapter.getItemCount();
    }

    private void initializeToolbar() {
        if (modeType == ModeType.FAVORITE) {
            toolbar.setVisibility(View.GONE);
            favoriteSearchBar.setVisibility(View.VISIBLE);
            favoriteSearchBar.setHint(R.string.favorite_online_manga);
            setSupportActionBar(favoriteSearchBar);
            favoriteSearchBar.getEditText().setHint(R.string.search);
            favoriteSearchBar.getEditText().setImeOptions(EditorInfo.IME_ACTION_SEARCH);
            favoriteSearchBar.getEditText().addTextChangedListener(new TextWatcher() {
                @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) { }
                @Override public void onTextChanged(CharSequence s, int start, int before, int count) {
                    favoriteQuery = s.toString();
                }
                @Override public void afterTextChanged(Editable s) { }
            });
            favoriteSearchBar.getEditText().setOnEditorActionListener((view, actionId, event) -> {
                if (actionId != EditorInfo.IME_ACTION_SEARCH) return false;
                submitFavoriteSearch();
                return true;
            });
            cachedContentIndicator.setContentObscured(false);
            if (restoreFavoriteSearch) {
                inspector = InspectorV3.favoriteInspector(this, activeFavoriteQuery,
                    Math.max(1, favoriteSearchPage), resetDataset);
            } else if (inspector.getRequestType() == ApiRequestType.FAVORITE) {
                activeFavoriteQuery = Uri.parse(inspector.getUrl()).getQueryParameter("q");
                favoriteQuery = activeFavoriteQuery == null ? "" : activeFavoriteQuery;
            }
            favoriteSearchBar.setQuery(favoriteQuery);
        } else {
            favoriteSearchBar.setVisibility(View.GONE);
            toolbar.setVisibility(View.VISIBLE);
            setSupportActionBar(toolbar);
        }
        ActionBar bar = getSupportActionBar();
        assert bar != null;
        bar.setDisplayShowTitleEnabled(modeType != ModeType.FAVORITE);
        bar.setTitle(R.string.app_name);
    }

    private void submitFavoriteSearch() {
        String query = favoriteQuery.trim();
        String normalizedQuery = query.isEmpty() ? null : query;
        activeFavoriteQuery = normalizedQuery;
        inspector = InspectorV3.favoriteInspector(this, normalizedQuery, 1, resetDataset);
        startInspector();
        hideFavoriteSearch();
    }

    private void hideFavoriteSearch() {
        favoriteSearchBar.hide();
        favoriteQuery = activeFavoriteQuery == null ? "" : activeFavoriteQuery;
        favoriteSearchBar.setQuery(favoriteQuery);
    }

    @Override
    protected int getBlackThemeStyle() {
        return R.style.AppTheme_Material3_Black;
    }

    private void initializePageSwitcherActions() {
        pageSwitcher.setChanger(new PageSwitcher.DefaultPageChanger() {
            @Override
            public void pageChanged() {
                int page = pageSwitcher.getActualPage();
                boolean sourcePage = modeType == ModeType.NORMAL
                    && SourceId.NHENTAI.equals(selectedSource);
                if (sourcePage) {
                    pageSwitcher.setVisibility(nhentaiPageSwitcherVisibility);
                    nhentaiExploreState.layoutState = null;
                    nhentaiExploreState.restorePage = 1;
                    nhentaiExploreState.restorePending = false;
                }
                boolean resumeAppend = !sourcePage && Global.isInfiniteScrollMain()
                    && inspector.getResponse() == addDataset && inspector.getGalleries() != null
                    && inspector.getGalleries().isEmpty() && page == inspector.getPage() + 1;
                inspector = inspector.cloneInspector(MainActivity.this, resumeAppend ? addDataset : resetDataset);
                inspector.setPage(page);
                startInspector();
            }
        });
    }

    private void initializeRecyclerView() {
        adapter = new ListAdapter(this);
        recycler.setAdapter(adapter);
        GalleryListGrid grid = new GalleryListGrid(recycler);
        listGrid = grid;
        SourceWorkAdapter selectedExploreAdapter = exploreAdapters.get(selectedSource);
        if (modeType == ModeType.NORMAL && selectedExploreAdapter != null)
            recycler.setAdapter(selectedExploreAdapter);
        else if (modeType == ModeType.NORMAL && SourceId.NHENTAI.equals(selectedSource))
            recycler.setAdapter(exploreAdapters.get(SourceId.NHENTAI));
        //recycler.setItemViewCacheSize(24);
        recycler.addOnScrollListener(new RecyclerView.OnScrollListener() {
            @Override
            public void onScrolled(@NonNull RecyclerView recyclerView, int dx, int dy) {
                SourceWorkAdapter activeExploreAdapter = exploreAdapters.get(selectedSource);
                if (activeExploreAdapter != null && recyclerView.getAdapter() == activeExploreAdapter) {
                    if (dy > 0) loadNextExplorePageIfNeeded(selectedSource, recyclerView);
                    return;
                }
                if (inspecting) return;
                if (!Global.isInfiniteScrollMain()) return;
                if (refresher.isRefreshing()) return;
                if (inspector == null || !inspector.isAccountTagScopeCurrent()
                    || inspector.getGalleries() == null || inspector.getGalleries().isEmpty()) return;

                CustomGridLayoutManager manager = (CustomGridLayoutManager) recycler.getLayoutManager();
                assert manager != null;
                if (inspector.getPage() < inspector.getPageCount() && lastGalleryReached(manager)) {
                    inspecting = true;
                    inspector = inspector.cloneInspector(MainActivity.this, addDataset);
                    inspector.setPage(inspector.getPage() + 1);
                    startInspector();
                }
            }
        });
        changeLayout(getResources().getConfiguration().orientation == Configuration.ORIENTATION_LANDSCAPE);
    }

    /**
     * Check if the last gallery has been shown
     **/
    private boolean lastGalleryReached(CustomGridLayoutManager manager) {
        return recycler.getAdapter() != null && manager.findLastVisibleItemPosition() >= (recycler.getAdapter().getItemCount() - 1 - manager.getSpanCount());
    }

    @Override
    protected void changeLayout(boolean landscape) {
        if (listGrid != null) listGrid.refresh();
    }

    @Override
    protected void onDestroy() {
        dismissExplorePageError();
        for (SourceExploreState state : exploreStates.values()) cancelExploreRequest(state);
        if (updatePromptDialog != null) updatePromptDialog.dismiss();
        if (updateActions != null) updateActions.cancel();
        startupUpdateStore.unregisterListener(startupUpdateListener);
        startupUpdateHandler.removeCallbacks(refreshStartupUpdate);
        if (listGrid != null) listGrid.close();
        if (adapter != null) adapter.close();
        super.onDestroy();
    }

    private void initializeNavigationView() {
        Toolbar activeToolbar = modeType == ModeType.FAVORITE ? favoriteSearchBar : toolbar;
        activeToolbar.setNavigationIcon(R.drawable.ic_arrow_back);
        activeToolbar.setNavigationOnClickListener(v -> finish());
        navigationView.setNavigationItemSelectedListener(this);
        navigationView.getHeaderView(0).setOnClickListener(view -> startActivity(new Intent(this, AccountsActivity.class)));
        onlineFavoriteManager.setVisible(AuthStore.hasOnlineIdentity(this));
        updateSourceNavigationItems();
    }

    private void updateSourceNavigationItems() {
        boolean nhentaiSelected = SourceId.NHENTAI.equals(selectedSource);
        navigationView.getMenu().findItem(R.id.random).setVisible(nhentaiSelected);
        navigationView.getMenu().findItem(R.id.tag_manager).setVisible(nhentaiSelected);
        onlineFavoriteManager.setVisible(nhentaiSelected && AuthStore.hasOnlineIdentity(this));
    }

    private void refreshAccountHeader() {
        if (isFinishing() || isDestroyed() || navigationView == null) return;
        View header = navigationView.getHeaderView(0);
        TextView name = header.findViewById(R.id.nav_account_name);
        TextView action = header.findViewById(R.id.nav_account_action);
        ImageView avatar = header.findViewById(R.id.nav_account_avatar);
        AccountVault.Account account = AccountRuntime.activeAccount();
        name.setText(account == null ? getString(R.string.accounts_guest)
            : account.username.isEmpty() ? getString(R.string.accounts_unnamed_key) : account.username);
        boolean needsSignIn = account != null && (account.rejected
            || (account.type == AccountVault.Type.PASSWORD
            && (account.refreshToken == null || account.refreshExpiry <= System.currentTimeMillis())));
        action.setText(account == null ? R.string.accounts_add
            : needsSignIn ? (account.type == AccountVault.Type.PASSWORD
                ? R.string.accounts_needs_sign_in : R.string.accounts_key_invalid) : R.string.accounts_current);
        if (AccountRuntime.repository() != null && !AccountRuntime.repository().isOpen()) {
            name.setText(AccountRuntime.openError() == null ? R.string.accounts_loading : R.string.account_storage_error);
        }
        header.setContentDescription(getString(R.string.accounts_detail_format,
            getString(R.string.accounts_detail_format, name.getText(), action.getText()), getString(R.string.accounts_switch)));
        RequestManager images = GlideX.with(avatar);
        if (images != null) {
            images.clear(avatar);
            String url = account == null ? null : NhentaiLoginApi.accountAvatarUrl(account.avatarUrl, account.userId);
            if (url == null) avatar.setImageResource(R.drawable.nav_account_placeholder);
            else images.load(url).placeholder(R.drawable.nav_account_placeholder)
                .error(R.drawable.nav_account_placeholder).circleCrop().into(avatar);
        }
        onlineFavoriteManager.setVisible(AuthStore.hasOnlineIdentity(this));
        String identity = AuthStore.activeIdentity(this);
        long generation = AuthStore.identityGeneration();
        if (AccountRuntime.repository() != null && identity != null && generation >= 0
            && (!identity.equals(headerProfileIdentity) || generation != headerProfileGeneration)) {
            headerProfileIdentity = identity;
            headerProfileGeneration = generation;
            if (Login.getUser() == null) com.theskyc.nreader.loginapi.User.createUser(this, null);
        }
    }

    private void saveExploreLayoutState(@NonNull SourceId source) {
        RecyclerView.LayoutManager layoutManager = recycler.getLayoutManager();
        if (layoutManager == null) return;
        Parcelable state = layoutManager.onSaveInstanceState();
        SourceExploreState sourceState = exploreStates.get(source);
        if (sourceState != null) {
            sourceState.layoutState = state;
            sourceState.restorePending = true;
        }
    }

    private void restoreExploreLayoutState(@NonNull SourceId source) {
        RecyclerView.LayoutManager layoutManager = recycler.getLayoutManager();
        if (layoutManager == null) return;
        SourceExploreState sourceState = exploreStates.get(source);
        Parcelable state = sourceState == null ? null : sourceState.layoutState;
        if (state != null && sourceState != null) {
            SourceWorkAdapter sourceAdapter = exploreAdapters.get(source);
            recycler.post(() -> {
                RecyclerView.LayoutManager currentLayout = recycler.getLayoutManager();
                if (source.equals(selectedSource) && recycler.getAdapter() == sourceAdapter
                    && currentLayout != null) currentLayout.onRestoreInstanceState(state);
            });
            sourceState.layoutState = null;
            sourceState.restorePending = false;
        }
    }

    public void setIdOpenedGallery(int idOpenedGallery) {
        this.idOpenedGallery = idOpenedGallery;
    }

    private void findUsefulViews() {
        masterLayout = findViewById(R.id.master_layout);
        toolbar = findViewById(R.id.toolbar);
        favoriteSearchBar = findViewById(R.id.favorite_search_bar);
        navigationView = findViewById(R.id.nav_view);
        recycler = findViewById(R.id.recycler);
        refresher = findViewById(R.id.refresher);
        pageSwitcher = findViewById(R.id.page_switcher);
        contentState = findViewById(R.id.content_state);
        contentStateIcon = findViewById(R.id.content_state_icon);
        contentStateMessage = findViewById(R.id.content_state_message);
        contentStateAction = findViewById(R.id.content_state_action);
        accountNoticeSlot = findViewById(R.id.account_notice_slot);
        cachedContentIndicator = findViewById(R.id.cached_content_indicator);
        cachedContentIndicator.setOnStatusClickListener(view -> showCachedContentStatus());
        drawerLayout = findViewById(R.id.drawer_layout);
        onlineFavoriteManager = navigationView.getMenu().findItem(R.id.online_favorite_manager);
    }

    private void hideError() {
        runOnUiThread(() -> {
            cancelRequestError();
            hideContentState();
        });
    }

    private void cancelRequestError() {
        requestErrorRetry = null;
        FeedbackCenter.cancel(this, REQUEST_ERROR_KEY);
    }

    private void hideContentState() {
        if (contentState == null) return;
        contentStateAction.setVisibility(View.GONE);
        contentState.setVisibility(View.GONE);
    }

    private void setCachedContentStatus(@Nullable CachedContentStatus status) {
        cachedContentStatus = status;
        if (Looper.myLooper() == Looper.getMainLooper()) updateCachedContentIndicator();
        else runOnUiThread(this::updateCachedContentIndicator);
    }

    private void updateCachedContentIndicator() {
        if (cachedContentIndicator == null) return;
        CachedContentStatus status = cachedContentStatus;
        if (status == null) {
            cachedContentIndicator.clearStatus();
        } else {
            cachedContentIndicator.showStatus(status.refreshFailed, getString(status.refreshFailed
                ? R.string.cached_content_status_failed
                : R.string.cached_content_status_refreshing));
        }
    }

    private String cacheRequestKey() {
        return inspector == null ? "" : modeType.name() + ":" + inspector.getUrl() + ":"
            + inspector.getPage() + ":" + AuthStore.identityGeneration();
    }

    private void showCachedContentStatus() {
        CachedContentStatus status = cachedContentStatus;
        if (status == null || isFinishing() || isDestroyed()) return;
        MaterialAlertDialogBuilder dialog = new MaterialAlertDialogBuilder(this)
            .setTitle(R.string.cached_content_status_title)
            .setMessage(status.message);
        if (status.retry != null) {
            dialog.setNegativeButton(R.string.cancel, null)
                .setPositiveButton(R.string.retry, (ignored, which) -> status.retry.onClick(masterLayout));
        } else {
            dialog.setPositiveButton(android.R.string.ok, null);
        }
        cachedContentIndicator.setDialogOpen(true);
        dialog.setOnDismissListener(ignored -> cachedContentIndicator.setDialogOpen(false)).show();
    }

    private void setCachedContentRefreshFailure(@StringRes int failureMessage,
                                                @NonNull View.OnClickListener retry) {
        setCachedContentRefreshFailure(getString(failureMessage), retry);
    }

    private void setCachedContentRefreshFailure(@NonNull String failureMessage,
                                                @NonNull View.OnClickListener retry) {
        CachedContentStatus current = cachedContentStatus;
        if (current == null) return;
        String message = failureMessage + "\n\n"
            + getString(R.string.cached_content_status_saved_at, current.syncedAt);
        setCachedContentStatus(new CachedContentStatus(current.requestKey, message, current.syncedAt, true, retry));
    }

    private void showContentState(@StringRes int message, @DrawableRes int icon,
                                  @Nullable View.OnClickListener action) {
        showContentState(getString(message), icon, action);
    }

    private void showContentState(@NonNull String message, @DrawableRes int icon,
                                  @Nullable View.OnClickListener action) {
        runOnUiThread(() -> {
            cancelRequestError();
            contentStateIcon.setImageResource(icon);
            contentStateMessage.setText(message);
            contentStateAction.setVisibility(action == null ? View.GONE : View.VISIBLE);
            contentStateAction.setOnClickListener(action);
            contentState.setVisibility(View.VISIBLE);
        });
    }

    private void showError(@Nullable String text, @Nullable View.OnClickListener listener) {
        showError(text, listener, false);
    }

    private void showError(@Nullable String text, @Nullable View.OnClickListener listener, boolean atBottom) {
        if (text == null) {
            hideError();
            return;
        }
        runOnUiThread(() -> {
            hideContentState();
            requestErrorRetry = listener;
            FeedbackCenter.show(this, new FeedbackMessage(text, FeedbackMessage.Category.ERROR,
                FeedbackMessage.Priority.IMPORTANT, REQUEST_ERROR_KEY, 8000, false,
                listener == null ? null : getString(R.string.retry),
                listener == null ? null : activity -> ((MainActivity) activity).retryRequestError(),
                atBottom));
        });
    }

    private void retryRequestError() {
        View.OnClickListener retry = requestErrorRetry;
        requestErrorRetry = null;
        if (retry != null) retry.onClick(masterLayout);
    }

    private void showError(@StringRes int text, View.OnClickListener listener) {
        showError(getString(text), listener);
    }

    private void checkUpdate() {
        boolean restoringPrompt = restoringUpdatePrompt != null
            && StartupUpdateDialog.canShow(startupUpdateStore.load(), restoringUpdatePrompt);
        if (!restoringPrompt && Global.shouldCheckForUpdates(this)) {
            startupUpdatePending = true;
            new VersionChecker(this, this::showStartupUpdate);
        }
        ScrapeTags.startWork(this);
        firstTime = false;
    }

    private boolean showStartupUpdate(@NonNull VersionChecker.GitHubRelease release) {
        return showStartupUpdate(startupUpdateStore.load(), release.getBody(), release.getSizeBytes(), false);
    }

    private void restoreStartupUpdate() {
        UpdateState current = startupUpdateStore.load();
        if (updatePromptDialog != null && updatePromptDialog.isShowing()) {
            updatePromptDialog.render(current);
            return;
        }
        if (restoringUpdatePrompt != null) {
            if (StartupUpdateDialog.canShow(current, restoringUpdatePrompt)) {
                UpdateMetadataStore metadata = new UpdateMetadataStore(this);
                boolean matches = restoringUpdatePrompt.equals(metadata.getSelectedVersion());
                showStartupUpdate(current, matches ? metadata.getSelectedBody() : null,
                    matches ? metadata.getSelectedSize() : -1L, true);
                return;
            }
            restoringUpdatePrompt = null;
        }
        if (!startupUpdatePending || !Global.shouldCheckForUpdates(this)) return;
        long revision = startupUpdateStore.revision();
        startupUpdateStore.runIfUnchanged(revision, () -> {
            UpdateState state = startupUpdateStore.load();
            if (state.getPhase() != UpdatePhase.AVAILABLE) {
                if (state.getPhase() != UpdatePhase.CHECKING) {
                    startupUpdatePending = false;
                }
                return;
            }
            UpdateMetadataStore metadata = new UpdateMetadataStore(this);
            if (Objects.equals(state.getVersion(), metadata.getSelectedVersion())) {
                showStartupUpdate(state, metadata.getSelectedBody(), metadata.getSelectedSize(), false);
            }
        });
    }

    @Override
    public void onWindowFocusChanged(boolean hasFocus) {
        super.onWindowFocusChanged(hasFocus);
        if (hasFocus && startupUpdateStore != null) startupUpdateHandler.post(refreshStartupUpdate);
    }

    private boolean showStartupUpdate(UpdateState state, @Nullable String body, long sizeBytes, boolean restoring) {
        String version = state.getVersion();
        if (version == null || isFinishing() || isDestroyed() || !hasWindowFocus()
            || !getLifecycle().getCurrentState().isAtLeast(Lifecycle.State.RESUMED)) return false;
        Runnable show = () -> {
            StartupUpdateDialog prompt = new StartupUpdateDialog(this, getUpdateActions(), startupUpdateStore,
                version, body, sizeBytes);
            updatePromptDialog = prompt;
            prompt.show(state, () -> {
                if (updatePromptDialog == prompt) updatePromptDialog = null;
            });
        };
        if (restoring) show.run();
        else UpdateNotification.showAvailablePrompt(this, version, show);
        restoringUpdatePrompt = null;
        startupUpdatePending = false;
        return true;
    }

    private VersionChecker getUpdateActions() {
        if (updateActions == null) {
            updateActions = new VersionChecker(this, true, null, false);
            updateActions.setInstallLauncher(updateInstallLauncher::launch);
        }
        return updateActions;
    }

    private void selectStartMode(Intent intent, String packageName) {
        try {
            Uri data = intent.getData();
            if (Intent.ACTION_SEND.equals(intent.getAction()))
                useSharedTextMode(intent);
            else if (intent.getBooleanExtra(packageName + ".ISBYTAG", false))
                useTagMode(intent, packageName);
            else if (intent.getBooleanExtra(packageName + ".SEARCHMODE", false))
                useSearchMode(intent, packageName);
            else if (intent.getBooleanExtra(packageName + ".FAVORITE", false)) useFavoriteMode(1);
            else if (intent.getBooleanExtra(packageName + ".BYBOOKMARK", false))
                useBookmarkMode(intent, packageName);
            else if (data != null) manageDataStart(data);
            else useNormalMode();
        } catch (RuntimeException exception) {
            LogUtility.w("Ignoring invalid launch intent", exception);
            useNormalMode();
        }
    }

    private void useNormalMode() {
        acceptedAccountTagFallback = false;
        normalInspectorRuleRevision = TagRuleEdits.revision();
        inspector = InspectorV3.basicInspector(this, 1, resetDataset);
        modeType = ModeType.NORMAL;
    }

    private void useSharedTextMode(Intent intent) {
        String text = intent.getStringExtra(Intent.EXTRA_TEXT);
        List<Uri> links = extractSharedGalleryLinks(text);
        if (links.size() == 1) {
            manageDataStart(links.get(0));
            return;
        }
        if (links.size() > 1) {
            pendingSharedLinks = links;
            useNormalMode();
            return;
        }
        if (text == null || text.trim().isEmpty()) {
            useNormalMode();
            return;
        }
        inspector = InspectorV3.searchInspector(this, text.trim(), null, 1,
            Global.getSortType(), null, resetDataset);
        modeType = ModeType.SEARCH;
    }

    static List<Uri> extractSharedGalleryLinks(String text) {
        LinkedHashSet<String> unique = new LinkedHashSet<>();
        if (text != null) {
            Matcher matcher = SHARED_GALLERY_LINK.matcher(text);
            while (matcher.find()) unique.add(matcher.group());
        }
        ArrayList<Uri> result = new ArrayList<>();
        for (String link : unique) result.add(Uri.parse(link));
        return result;
    }

    private void useBookmarkMode(Intent intent, String packageName) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            inspector = intent.getParcelableExtra(packageName + ".INSPECTOR", InspectorV3.class);
        } else {
            inspector = intent.getParcelableExtra(packageName + ".INSPECTOR");
        }
        if (inspector == null) {
            useNormalMode();
            return;
        }
        inspector.initialize(this, resetDataset);
        modeType = ModeType.BOOKMARK;
        ApiRequestType type = inspector.getRequestType();
        if (type == ApiRequestType.BYTAG) {
            browsedTag = inspector.getTag();
            modeType = ModeType.TAG;
        } else if (type == ApiRequestType.BYALL) {
            normalInspectorRuleRevision = TagRuleEdits.revision();
            inspector = InspectorV3.searchInspector(this, null, null, inspector.getPage(),
                inspector.getSortType(), null, resetDataset);
            modeType = ModeType.NORMAL;
        } else if (type == ApiRequestType.BYSEARCH) modeType = ModeType.SEARCH;
        else if (type == ApiRequestType.FAVORITE) modeType = ModeType.FAVORITE;

    }

    private void useFavoriteMode(int page) {
        //instantiateWebView();
        inspector = InspectorV3.favoriteInspector(this, null, page, resetDataset);
        modeType = ModeType.FAVORITE;
    }

    private void useSearchMode(Intent intent, String packageName) {
        String query = intent.getStringExtra(packageName + ".QUERY");
        if (query == null) {
            useNormalMode();
            return;
        }
        boolean ok = tryOpenId(query);
        if (!ok) createSearchInspector(intent, packageName, query);
    }

    private void createSearchInspector(Intent intent, String packageName, String query) {
        boolean advanced = intent.getBooleanExtra(packageName + ".ADVANCED", false);
        ArrayList<Tag> tagArrayList = intent.getParcelableArrayListExtra(packageName + ".TAGS");
        Ranges ranges;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            ranges = intent.getParcelableExtra(getPackageName() + ".RANGES", Ranges.class);
        } else {
            ranges = intent.getParcelableExtra(getPackageName() + ".RANGES");
        }
        if (query == null) {
            useNormalMode();
            return;
        }
        HashSet<Tag> tags = null;
        query = query.trim();
        if (advanced) {
            if (tagArrayList == null) {
                useNormalMode();
                return;
            }
            tags = new HashSet<>(tagArrayList);
        }
        if (intent.getBooleanExtra(packageName + SearchActivity.SEARCH_SUBMITTED_EXTRA, false)) {
            boolean expectsAccountTags = intent.getBooleanExtra(
                packageName + SearchActivity.ACCOUNT_TAGS_EXPECTED_EXTRA, false);
            IBinder handoff = expectsAccountTags
                ? intent.getExtras().getBinder(packageName + SearchActivity.ACCOUNT_TAGS_EXTRA) : null;
            AccountSearchTags accountTags = handoff instanceof AccountSearchTags ? (AccountSearchTags) handoff : null;
            inspector = InspectorV3.submittedSearchInspector(this, query, tags, Global.getSortType(), ranges,
                resetDataset, expectsAccountTags, accountTags);
        } else {
            inspector = InspectorV3.searchInspector(this, query, tags, 1, Global.getSortType(), ranges, resetDataset);
        }
        modeType = ModeType.SEARCH;
    }

    private boolean tryOpenId(String query) {
        try {
            int id = Integer.parseInt(query);
            if (id <= 0) return false;
            inspector = InspectorV3.galleryInspector(this, id, startGallery);
            modeType = ModeType.ID;
            return true;
        } catch (NumberFormatException ignore) {
        }
        return false;
    }

    private void useTagMode(Intent intent, String packageName) {
        Tag t;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            t = intent.getParcelableExtra(packageName + ".TAG", Tag.class);
        } else {
            t = intent.getParcelableExtra(packageName + ".TAG");
        }
        if (t == null) {
            useNormalMode();
            return;
        }
        browsedTag = t;
        inspector = InspectorV3.tagInspector(this, browsedTag, 1, Global.getSortType(), resetDataset);
        modeType = ModeType.TAG;
    }

    /**
     * Load inspector from an URL, it can be either a tag or a search
     */
    private void manageDataStart(Uri data) {
        if (!isTrustedLink(data)) {
            useNormalMode();
            return;
        }
        List<String> datas = data.getPathSegments();
        TagType dataType;

        LogUtility.d("Datas: " + datas);
        if (datas.isEmpty()) {
            useNormalMode();
            return;
        }
        if ("g".equalsIgnoreCase(datas.get(0))) {
            WorkDetailRoute route = nhentaiWorkLinkRoute(data);
            if (route == null) {
                useNormalMode();
                return;
            }
            Intent intent = new Intent(this, WorkDetailHostActivity.class);
            route.writeTo(intent);
            startActivity(intent);
            finish();
            return;
        }
        dataType = TagType.typeByName(datas.get(0));
        if (dataType != TagType.UNKNOWN) useDataTagMode(datas, dataType);
        else useDataSearchMode(data, datas);
    }

    @Nullable
    static WorkDetailRoute nhentaiWorkLinkRoute(@Nullable Uri data) {
        if (!isTrustedLink(data)) return null;
        List<String> pathSegments = data.getPathSegments();
        if (pathSegments.size() < 2 || !"g".equalsIgnoreCase(pathSegments.get(0))
            || !pathSegments.get(1).matches("[1-9][0-9]{0,8}")) return null;
        int page = 0;
        if (pathSegments.size() > 2) {
            try {
                page = Integer.parseInt(pathSegments.get(2));
            } catch (NumberFormatException invalidPage) {
                return null;
            }
            if (page < 1) return null;
        }
        WorkKey workKey = new WorkKey(SourceId.NHENTAI, pathSegments.get(1));
        UnitKey unitKey = UnitKey.defaultUnit(workKey);
        return new WorkDetailRoute(workKey, page == 0 ? null : unitKey, page == 0 ? null : page);
    }

    private void useDataSearchMode(Uri data, List<String> datas) {
        boolean favorite = "favorites".equals(datas.get(0));
        if (!favorite && (data.getQueryParameter("q") == null || data.getQueryParameter("q").trim().isEmpty())) {
            useNormalMode();
            return;
        }
        int page = searchLinkPage(data);

        if (favorite) {
            if (AuthStore.hasOnlineIdentity(this)) useFavoriteMode(page);
            else {
                Intent intent = new Intent(this, FavoriteActivity.class);
                startActivity(intent);
                finish();
            }
            return;
        }

        inspector = searchLinkInspector(this, data, resetDataset);
        modeType = ModeType.SEARCH;
    }

    static int searchLinkPage(Uri data) {
        try {
            int page = Integer.parseInt(data.getQueryParameter("page"));
            return page > 0 ? page : 1;
        } catch (NumberFormatException exception) {
            return 1;
        }
    }

    static boolean isTrustedLink(Uri data) {
        if (data == null || data.getUserInfo() != null) return false;
        String scheme = data.getScheme();
        if (!"https".equalsIgnoreCase(scheme) && !"http".equalsIgnoreCase(scheme)) return false;
        if (!"nhentai.net".equalsIgnoreCase(data.getHost())) return false;
        int port = data.getPort();
        return port == -1 || ("https".equalsIgnoreCase(scheme) && port == 443)
            || ("http".equalsIgnoreCase(scheme) && port == 80);
    }

    static boolean isValidFirstLaunchLink(Uri data) {
        if (!isTrustedLink(data)) return false;
        List<String> segments = data.getPathSegments();
        if (segments.isEmpty()) return true;
        String route = segments.get(0);
        if ("favorites".equalsIgnoreCase(route)) return true;
        if ("search".equalsIgnoreCase(route)) {
            String query = data.getQueryParameter("q");
            return query != null && !query.trim().isEmpty();
        }
        TagType type = TagType.typeByName(route);
        return type != TagType.UNKNOWN && segments.size() > 1 && !segments.get(1).trim().isEmpty();
    }

    static InspectorV3 searchLinkInspector(Context context, Uri data, InspectorV3.InspectorResponse response) {
        return InspectorV3.savedSearchInspector(context, data.getQueryParameter("q"), searchLinkPage(data),
            SortType.findFromAddition(data.getQueryParameter("sort")), response);
    }

    private void useDataTagMode(List<String> datas, TagType type) {
        if (datas.size() < 2 || datas.get(1).trim().isEmpty()) {
            useNormalMode();
            return;
        }
        String query = datas.get(1);
        Tag tag = Queries.TagTable.getTagByNameAndType(query, type);
        if (tag == null)
            tag = new Tag(query, -1, SpecialTagIds.INVALID_ID, type, TagStatus.DEFAULT);
        SortType sortType = SortType.RECENT_ALL_TIME;
        if (datas.size() == 3) {
            sortType = SortType.findFromAddition(datas.get(2));
        }
        browsedTag = tag;
        inspector = InspectorV3.tagInspector(this, browsedTag, 1, sortType, resetDataset);
        modeType = ModeType.TAG;
    }

    private void updatePageSwitcher(boolean emptyPage) {
        int pageCount = inspector.getPageCount();
        if (modeType == ModeType.NORMAL && SourceId.NHENTAI.equals(selectedSource))
            nhentaiExploreState.page = Math.max(1, inspector.getPage());
        pageSwitcher.displayPages(pageCount, inspector.getPage());
        boolean showPages = pageCount > 1 && (!Global.isInfiniteScrollMain() || emptyPage);
        pageSwitcher.setVisibility(showPages ? View.VISIBLE : View.GONE);
    }
    @SuppressLint("NotifyDataSetChanged")
    @Override
    protected void onResume() {
        super.onResume();
        SourceId persistedSource = SourceSelectionStore.selected(this, BundledSources.registry(), SourceId.NHENTAI);
        if (modeType == ModeType.NORMAL && !persistedSource.equals(selectedSource)) {
            selectSource(persistedSource);
        }
        if (modeType == ModeType.FAVORITE && favoriteSearchExpanded) {
            favoriteSearchBar.show();
            favoriteSearchExpanded = false;
        }
        startupUpdateHandler.post(refreshStartupUpdate);
        Login.initLogin(this);
        refreshAccountHeader();
        showExpiredAccountNoticeIfNeeded();
        if (idOpenedGallery != -1) {
            adapter.updateColor(idOpenedGallery);
            idOpenedGallery = -1;
        }
        onlineFavoriteManager.setVisible(AuthStore.hasOnlineIdentity(this));
        SharedPreferences settings = getSharedPreferences("Settings", 0);
        LocaleListCompat setLocaleList = AppCompatDelegate.getApplicationLocales();
        settings.edit().putString(getString(R.string.preference_key_language),
            setLocaleList.isEmpty() ? getString(R.string.key_default_value) :
                Objects.requireNonNull(setLocaleList.get(0)).toLanguageTag()).apply();
        if (setting) {
            Global.initFromShared(this);//restart all settings
            inspector = inspector.cloneInspector(this, resetDataset);
            startInspector();//restart inspector
            adapter.notifyDataSetChanged();//restart adapter
            adapter.resetStatuses();
            changeLayout(getResources().getConfiguration().orientation == Configuration.ORIENTATION_LANDSCAPE);
            setting = false;
        }
        invalidateOptionsMenu();
        refreshTagRules();
        if (listGrid != null) listGrid.refresh();
    }

    private void showExpiredAccountNoticeIfNeeded() {
        boolean expired = modeType == ModeType.NORMAL && Login.isAccountTagEnabled()
            && !Login.wantsAccountTag() && AuthSessionStore.hasStoredSession(this)
            && AuthSessionStore.identity(this) == null;
        if (expired) {
            showAccountNotice("expired-account-session", R.string.online_blacklist_session_expired,
                R.string.account_sign_in, view -> openAccountSignIn());
        } else {
            hideAccountNotice("expired-account-session");
        }
    }

    private void openAccountSignIn() {
        Intent login = new Intent(this, AccountLoginActivity.class);
        AccountVault.Account account = AccountRuntime.activeAccount();
        if (account != null && account.type == AccountVault.Type.PASSWORD)
            login.putExtra(AccountLoginActivity.EXTRA_ACCOUNT_ID, account.id);
        startActivity(login);
    }

    private void showAccountNotice(@NonNull String key, @StringRes int message,
                                   @StringRes int actionLabel, @NonNull View.OnClickListener action) {
        if (accountNoticeSlot == null) return;
        if (accountNoticeCard == null) {
            MaterialCardView card = new MaterialCardView(this);
            card.setCardBackgroundColor(MaterialColors.getColor(this,
                R.attr.colorSurfaceContainerHigh, Color.BLACK));
            card.setStrokeColor(MaterialColors.getColor(this, R.attr.colorOutlineVariant, Color.GRAY));
            card.setStrokeWidth(dp(1));
            card.setRadius(dp(12));
            card.setCardElevation(dp(1));
            card.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);

            LinearLayout content = new LinearLayout(this);
            content.setOrientation(LinearLayout.VERTICAL);
            content.setPadding(dp(12), dp(8), dp(8), dp(8));

            LinearLayout messageRow = new LinearLayout(this);
            messageRow.setGravity(Gravity.CENTER_VERTICAL);
            ImageView icon = new ImageView(this);
            icon.setImageResource(R.drawable.ic_feedback_warning);
            icon.setImageTintList(ColorStateList.valueOf(MaterialColors.getColor(this,
                R.attr.colorSecondary, Color.DKGRAY)));
            icon.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
            LinearLayout.LayoutParams iconParams = new LinearLayout.LayoutParams(dp(24), dp(24));
            iconParams.setMargins(0, 0, dp(12), 0);
            messageRow.addView(icon, iconParams);

            TextView text = new TextView(this);
            text.setTextColor(MaterialColors.getColor(this, R.attr.colorOnSurface, Color.BLACK));
            text.setTextAppearance(com.google.android.material.R.style.TextAppearance_Material3_BodyMedium);
            messageRow.addView(text, new LinearLayout.LayoutParams(0,
                LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
            content.addView(messageRow);
            accountNoticeMessage = text;

            MaterialButton button = new MaterialButton(this);
            button.setTextColor(MaterialColors.getColor(this, R.attr.colorPrimary, Color.DKGRAY));
            button.setBackgroundTintList(ColorStateList.valueOf(Color.TRANSPARENT));
            button.setMinHeight(dp(48));
            button.setInsetTop(0);
            button.setInsetBottom(0);
            button.setAllCaps(false);
            LinearLayout buttonRow = new LinearLayout(this);
            buttonRow.setGravity(Gravity.END | Gravity.CENTER_VERTICAL);
            buttonRow.addView(button, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, dp(48)));
            content.addView(buttonRow);
            accountNoticeAction = button;

            card.addView(content);
            FrameLayout.LayoutParams cardParams = new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.WRAP_CONTENT);
            cardParams.setMargins(dp(16), dp(8), dp(16), dp(8));
            accountNoticeSlot.addView(card, cardParams);
            accountNoticeCard = card;
        }
        accountNoticeKey = key;
        accountNoticeMessage.setText(message);
        accountNoticeAction.setText(actionLabel);
        accountNoticeAction.setOnClickListener(action);
        accountNoticeSlot.setVisibility(View.VISIBLE);
    }

    private void hideAccountNotice(@NonNull String key) {
        if (!key.equals(accountNoticeKey)) return;
        if (accountNoticeSlot != null) accountNoticeSlot.setVisibility(View.GONE);
        accountNoticeKey = null;
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }

    @Override
    protected void onPostResume() {
        super.onPostResume();
        AccountReauthCoordinator.maybeLaunch(this);
    }


    @Override
    public void onConfigurationChanged(@NonNull Configuration newConfig) {
        super.onConfigurationChanged(newConfig);
    }

    @Override
    public boolean onCreateOptionsMenu(Menu menu) {
        getMenuInflater().inflate(R.menu.main, menu);
        boolean nhentaiSelected = selectedSource.equals(SourceId.NHENTAI);
        popularItemDispay(menu.findItem(R.id.by_popular));

        showLanguageIcon(menu.findItem(R.id.only_language));
        listGrid.bindMenu(menu.findItem(R.id.list_columns));

        menu.findItem(R.id.by_popular).setVisible(modeType == ModeType.NORMAL && nhentaiSelected);
        menu.findItem(R.id.list_columns).setVisible(modeType == ModeType.NORMAL && nhentaiSelected);
        menu.findItem(R.id.open_browser).setVisible(modeType == ModeType.NORMAL && nhentaiSelected);
        menu.findItem(R.id.search).setVisible(modeType != ModeType.FAVORITE);
        menu.findItem(R.id.add_bookmark).setVisible(nhentaiSelected);
        menu.findItem(R.id.download_page).setVisible(nhentaiSelected);
        menu.findItem(R.id.only_language).setVisible(modeType == ModeType.NORMAL && nhentaiSelected);
        menu.findItem(R.id.filter_loaded_results).setVisible(modeType != ModeType.ID && nhentaiSelected);
        menu.findItem(R.id.random_favorite).setVisible(modeType == ModeType.FAVORITE);
        menu.findItem(R.id.save_search_plan).setVisible(canSaveSearchPlan());


        if (modeType == ModeType.TAG) {
            MenuItem item = menu.findItem(R.id.tag_manager);
            Tag tag = browsedTag;
            item.setVisible(tag != null && tag.getId() > 0 && tag == displayedRuleTag);
            if (item.isVisible()) updateTagStatus(item, displayedRuleStatus);
        }
        Utility.tintMenu(this, menu);
        return true;
    }

    private void popularItemDispay(MenuItem item) {
        item.setTitle(getString(R.string.sort_type_title_format, getString(currentSortType().getNameId())));
        Global.setTint(this, item.getIcon());
    }

    private SortType currentSortType() {
        return inspector != null && inspector.getSortType() != null ? inspector.getSortType() : Global.getSortType();
    }

    private void showLanguageIcon(MenuItem item) {
        switch (Global.getOnlyLanguage()) {
            case JAPANESE:
                item.setTitle(R.string.only_japanese);
                item.setIcon(R.drawable.ic_jpbw);
                break;
            case CHINESE:
                item.setTitle(R.string.only_chinese);
                item.setIcon(R.drawable.ic_cnbw);
                break;
            case ENGLISH:
                item.setTitle(R.string.only_english);
                item.setIcon(R.drawable.ic_gbbw);
                break;
            case ALL:
                item.setTitle(R.string.all_languages);
                item.setIcon(R.drawable.ic_world);
                break;
        }
        item.setTitle(getString(R.string.list_language_filter, item.getTitle()));
        Global.setTint(this, item.getIcon());
    }

    @Override
    protected int getPortraitColumnCount() {
        return Global.getColPortMain();
    }

    @Override
    protected int getLandscapeColumnCount() {
        return Global.getColLandMain();
    }

    @Override
    public boolean onOptionsItemSelected(MenuItem item) {
        Intent i;
        LogUtility.d("Pressed item: " + item.getItemId());
        if (item.getItemId() == R.id.by_popular) {
            updateSortType(item);
        } else if (item.getItemId() == R.id.list_columns) {
            listGrid.cycle();
            return true;
        } else if (item.getItemId() == R.id.only_language) {
            updateLanguageAndIcon(item);
        } else if (item.getItemId() == R.id.search) {
            i = new Intent(this, SearchActivity.class);
            i.putExtra(getPackageName() + SearchActivity.FOCUS_SEARCH_EXTRA, true);
            if (modeType == ModeType.NORMAL && SourceId.JMCOMIC.equals(selectedSource)) {
                i.putExtra(SearchActivity.EXTRA_SOURCE_ID, SourceId.JMCOMIC.value());
                i.putExtra(getPackageName() + SearchActivity.INITIAL_QUERY_EXTRA, exploreState(SourceId.JMCOMIC).query);
            }
            if (modeType == ModeType.SEARCH && inspector != null)
                i.putExtra(getPackageName() + SearchActivity.INITIAL_QUERY_EXTRA, inspector.getSearchQuery());
            startActivity(i);
            return true;
        } else if (item.getItemId() == R.id.open_browser) {
            if (inspector != null) {
                i = new Intent(Intent.ACTION_VIEW, Uri.parse(inspector.withoutAccountTags().getUrl()));
                startActivity(i);
            }
        } else if (item.getItemId() == R.id.filter_loaded_results) {
            showLoadedFilterDialog(item);
        } else if (item.getItemId() == R.id.random_favorite) {
            inspector = InspectorV3.randomInspector(this, startGallery, true);
            startInspector();
        } else if (item.getItemId() == R.id.download_page) {
            if (inspector.isAccountTagScopeCurrent() && inspector.getGalleries() != null)
                showDialogDownloadAll();
        } else if (item.getItemId() == R.id.add_bookmark) {
            Queries.BookmarkTable.addBookmark(inspector);
        } else if (item.getItemId() == R.id.save_search_plan) {
            saveSearchPlan();
            return true;
        } else if (item.getItemId() == R.id.tag_manager) {
            Tag tag = browsedTag;
            if (tag == null || !showsTagRule(tag)) return true;
            TagRuleEdits.cycle(tag, false, result -> {
                if (!showsTagRule(tag)) return;
                if (result.outcome != TagRuleEdits.Outcome.SAVED) {
                    FeedbackCenter.show(this, new FeedbackMessage(getString(R.string.local_tag_rule_save_error),
                        FeedbackMessage.Category.ERROR, FeedbackMessage.Priority.ROUTINE,
                        "tag-rule-error", 4000, false, null, null));
                }
            });
            return true;
        } else if (item.getItemId() == android.R.id.home) {
            finish();
        }
        return super.onOptionsItemSelected(item);
    }

    private void saveSearchPlan() {
        if (!canSaveSearchPlan()) return;
        InspectorV3 portable = inspector.withoutAccountTags();
        Uri url = Uri.parse(portable.getUrl());
        String query = url.getQueryParameter("query");
        if (query == null) query = url.getQueryParameter("q");
        String sort = url.getQueryParameter("sort");
        ContentValues values = new ContentValues();
        values.put("query", query == null ? "" : query);
        values.put("sort", sort == null ? "" : sort);
        values.put("page", portable.getPage());
        values.put("pinned", 0);
        View nameInput = LayoutInflater.from(this).inflate(R.layout.search_plan_name_input, null, false);
        EditText name = nameInput.findViewById(R.id.plan_name);
        TextInputLayout nameField = nameInput.findViewById(R.id.plan_name_input);
        androidx.appcompat.app.AlertDialog dialog = new MaterialAlertDialogBuilder(this)
            .setTitle(R.string.save_search_plan).setView(nameInput)
            .setNegativeButton(android.R.string.cancel, null)
            .setPositiveButton(android.R.string.ok, null).create();
        dialog.setOnShowListener(ignored -> dialog.getButton(androidx.appcompat.app.AlertDialog.BUTTON_POSITIVE).setOnClickListener(view -> {
            values.put("name", name.getText().toString().trim());
            if (!SearchPlanStore.isValid(values, false)) {
                nameField.setError(getString(R.string.search_plan_invalid));
                return;
            }
            view.setEnabled(false);
            SearchPlanStore.execute(() -> {
                try {
                    SearchPlanStore.insert(values);
                    runOnUiThread(() -> {
                        if (!isFinishing() && !isDestroyed()) dialog.dismiss();
                    });
                } catch (RuntimeException exception) {
                    LogUtility.e("Unable to save search plan", exception);
                    runOnUiThread(() -> {
                        if (isFinishing() || isDestroyed()) return;
                        view.setEnabled(true);
                        FeedbackCenter.show(this, new FeedbackMessage(getString(R.string.search_plan_storage_error),
                            FeedbackMessage.Category.ERROR, FeedbackMessage.Priority.NORMAL,
                            "search-plan-storage", 5000, false, null, null));
                    });
                }
            });
        }));
        dialog.show();
    }

    private boolean canSaveSearchPlan() {
        if (inspector == null) return false;
        ApiRequestType type = inspector.withoutAccountTags().getRequestType();
        return type == ApiRequestType.BYSEARCH || type == ApiRequestType.BYTAG;
    }

    private void showLoadedFilterDialog(MenuItem item) {
        if (adapter == null) return;
        String[] labels = {
            getString(R.string.filter_downloaded_only), getString(R.string.filter_favorite_only),
            getString(R.string.filter_reading_only), getString(R.string.filter_unread_only),
            getString(R.string.filter_custom_status_only)
        };
        boolean[] checked = {
            adapter.isLoadedDownloadedOnly(), adapter.isLoadedFavoriteOnly(),
            adapter.getLoadedReadingFilter() == 1, adapter.getLoadedReadingFilter() == 2,
            adapter.isLoadedCustomStatusOnly()
        };
        new MaterialAlertDialogBuilder(this)
            .setTitle(R.string.filter_loaded_results)
            .setMultiChoiceItems(labels, checked, (dialog, which, value) -> checked[which] = value)
            .setNegativeButton(R.string.cancel, null)
            .setPositiveButton(R.string.ok, (dialog, which) -> {
                int reading = checked[2] ? 1 : checked[3] ? 2 : 0;
                adapter.setLoadedFilters(checked[0], checked[1], reading, checked[4]);
            }).show();
    }

    private void updateSortType(MenuItem item) {
        SortType[] types = SortType.values();
        String[] labels = new String[types.length];
        for (int index = 0; index < types.length; index++)
            labels[index] = getString(types[index].getNameId());
        MaterialAlertDialogBuilder builder = new MaterialAlertDialogBuilder(this);
        temporaryType = currentSortType();
        builder.setIcon(R.drawable.ic_sort).setTitle(R.string.sort_select_type);
        builder.setSingleChoiceItems(labels, temporaryType.ordinal(), (dialog, which) -> temporaryType = types[which]);
        builder.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
            @Override
            public void onItemSelected(AdapterView<?> parent, View view, int position, long id) {
                temporaryType = types[position];
                parent.setSelection(position);
            }

            @Override
            public void onNothingSelected(AdapterView<?> parent) {
            }
        });
        builder.setPositiveButton(R.string.ok, (dialog, which) -> {
            Global.updateSortType(MainActivity.this, temporaryType);
            inspector = inspector.cloneInspector(MainActivity.this, resetDataset);
            inspector.setSortType(temporaryType);
            popularItemDispay(item);
            startInspector();
        });
        builder.setNegativeButton(R.string.cancel, null);
        builder.show();
    }

    private void updateLanguageAndIcon(MenuItem item) {
        MaterialAlertDialogBuilder builder = new MaterialAlertDialogBuilder(this);

        Language[] languages = Language.getFilteredValuesArray();
        String[] labels = Arrays.stream(languages)
            .map(lang -> getString(lang.getNameResId()))
            .toArray(String[]::new);

        AtomicReference<Language> selectedLanguage = new AtomicReference<>(Global.getOnlyLanguage());
        builder.setIcon(R.drawable.ic_world)
            .setTitle(R.string.change_language)
            .setSingleChoiceItems(labels, Arrays.asList(languages).indexOf(selectedLanguage.get()),
                (dialog, which) -> selectedLanguage.set(languages[which]))
            .setPositiveButton(R.string.ok, (dialog, which) -> {
                Global.updateOnlyLanguage(MainActivity.this, Language.valueOf(selectedLanguage.get().name()));
                // wait 250ms to reduce the requests
                changeLanguageTimeHandler.removeCallbacks(changeLanguageRunnable);
                changeLanguageTimeHandler.postDelayed(changeLanguageRunnable, CHANGE_LANGUAGE_DELAY);
                showLanguageIcon(item);
            })
            .setNegativeButton(R.string.cancel, null)
            .show();
    }

    private void showDialogDownloadAll() {
        InspectorV3 request = inspector;
        MaterialAlertDialogBuilder builder = new MaterialAlertDialogBuilder(this);
        builder
            .setTitle(R.string.download_all_galleries_in_this_page)
            .setIcon(R.drawable.ic_file)
            .setNegativeButton(R.string.cancel, null)
            .setPositiveButton(R.string.ok, (dialog, which) -> {
                if (inspector != request || !request.isAccountTagScopeCurrent()) return;
                for (GenericGallery g : request.getGalleries())
                    DownloadGalleryV2.downloadGallery(MainActivity.this, g);
            });
        builder.show();
    }

    private boolean showsTagRule(Tag tag) {
        return !isFinishing() && !isDestroyed() && modeType == ModeType.TAG
            && browsedTag == tag;
    }

    private void refreshTagRules() {
        if (readingTagRules || inspector == null || isFinishing() || isDestroyed()
            || (modeType == ModeType.NORMAL && exploreProviders.containsKey(selectedSource))
            || Login.isRestoringTagData()
            || !getLifecycle().getCurrentState().isAtLeast(androidx.lifecycle.Lifecycle.State.STARTED)) return;
        long revision = TagRuleEdits.revision();
        boolean home = modeType == ModeType.NORMAL;
        Tag tag = modeType == ModeType.TAG ? browsedTag : null;
        if (home ? normalInspectorRuleRevision == revision || blacklistLoadingInspector != null
            : tag == null || tag.getId() <= 0 || tag.getType() == null) return;
        readingTagRules = true;
        InspectorV3 previous = inspector;
        SortType sort = previous.getSortType();
        long restore = Login.onlineTagsRestoreGeneration();
        TAG_RULE_READER.execute(() -> {
            InspectorV3 updated = null;
            TagStatus status = null;
            try {
                if (home) updated = InspectorV3.searchInspector(this, null, null, 1, sort, null, resetDataset);
                else status = TagRuleEdits.readStoredStatus(tag);
            } catch (RuntimeException error) {
                LogUtility.w("Could not refresh local tag rules", error);
            }
            InspectorV3 result = updated;
            TagStatus saved = status;
            runOnUiThread(() -> {
                readingTagRules = false;
                if (isFinishing() || isDestroyed()
                    || !getLifecycle().getCurrentState().isAtLeast(androidx.lifecycle.Lifecycle.State.STARTED)) return;
                if (Login.isRestoringTagData() || Login.onlineTagsRestoreGeneration() != restore
                    || TagRuleEdits.revision() != revision || (home ? inspector != previous : !showsTagRule(tag))) {
                    refreshTagRules();
                    return;
                }
                if (home && result != null) {
                    inspector = result;
                    normalInspectorRuleRevision = revision;
                    adapter.restartDataset(java.util.Collections.emptyList());
                    startInspector();
                } else if (saved != null) {
                    displayedRuleTag = tag;
                    displayedRuleStatus = saved;
                    invalidateOptionsMenu();
                }
            });
        });
    }

    private void updateTagStatus(MenuItem item, TagStatus ts) {
        switch (ts) {
            case DEFAULT:
                item.setIcon(R.drawable.ic_help);
                break;
            case AVOIDED:
                item.setIcon(R.drawable.ic_close);
                break;
            case ACCEPTED:
                item.setIcon(R.drawable.ic_check);
                break;
        }
        Global.setTint(this, item.getIcon());
    }

    @Override
    public boolean onNavigationItemSelected(@NonNull MenuItem item) {
        Intent intent;
        if (item.getItemId() == R.id.downloaded) {
            if (Global.hasStoragePermission(this)) startLocalActivity();
            else requestStorage();
        } else if (item.getItemId() == R.id.bookmarks) {
            intent = new Intent(this, BookmarkActivity.class);
            startActivity(intent);
        } else if (item.getItemId() == R.id.history) {
            intent = new Intent(this, HistoryActivity.class);
            startActivity(intent);

        } else if (item.getItemId() == R.id.favorite_manager) {
            intent = new Intent(this, FavoriteActivity.class);
            startActivity(intent);
        } else if (item.getItemId() == R.id.action_settings) {
            setting = true;
            intent = new Intent(this, SettingsActivity.class);
            startActivity(intent);
        } else if (item.getItemId() == R.id.online_favorite_manager) {
            intent = new Intent(this, MainActivity.class);
            intent.putExtra(getPackageName() + ".FAVORITE", true);
            startActivity(intent);
        } else if (item.getItemId() == R.id.random) {
            intent = new Intent(this, RandomActivity.class);
            startActivity(intent);
        } else if (item.getItemId() == R.id.tag_manager) {
            intent = new Intent(this, TagFilterActivity.class);
            startActivity(intent);
        } else if (item.getItemId() == R.id.status_manager) {
            intent = new Intent(this, StatusViewerActivity.class);
            startActivity(intent);
        }
        //drawerLayout.closeDrawer(GravityCompat.START);
        return true;
    }

    private void requestStorage() {
        requestPermissions(new String[]{Manifest.permission.WRITE_EXTERNAL_STORAGE, Manifest.permission.READ_EXTERNAL_STORAGE}, 1);
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, @NonNull String[] permissions, @NonNull int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        Global.initStorage(this);
        if (requestCode == 1 && grantResults.length > 0 && grantResults[0] == PackageManager.PERMISSION_GRANTED)
            startLocalActivity();
    }

    private void startLocalActivity() {
        Intent i = new Intent(this, LocalActivity.class);
        startActivity(i);
    }

    /**
     * UNKNOWN in case of error
     * NORMAL when in main page
     * TAG when searching for a specific tag
     * FAVORITE when using online favorite button
     * SEARCH when used SearchActivity
     * BOOKMARK when loaded a bookmark
     * ID when searched for an ID
     */
    private enum ModeType {UNKNOWN, NORMAL, TAG, FAVORITE, SEARCH, BOOKMARK, ID}

    private static final class CachedContentStatus {
        @NonNull final String requestKey;
        @NonNull final String message;
        @NonNull final String syncedAt;
        final boolean refreshFailed;
        @Nullable final View.OnClickListener retry;

        CachedContentStatus(@NonNull String requestKey, @NonNull String message, @NonNull String syncedAt,
                            boolean refreshFailed, @Nullable View.OnClickListener retry) {
            this.requestKey = requestKey;
            this.message = message;
            this.syncedAt = syncedAt;
            this.refreshFailed = refreshFailed;
            this.retry = retry;
        }
    }

    abstract class MainInspectorResponse extends InspectorV3.DefaultInspectorResponse {
        @Override
        public void onSuccess(List<GenericGallery> galleries) {
            if (this == resetDataset) {
                boolean replacingCachedPage = showingCachedFavoritePage || showingCachedBrowsePage;
                showingCachedFavoritePage = false;
                showingCachedBrowsePage = false;
                setCachedContentStatus(null);
                if (replacingCachedPage) hideError();
            }
            super.onSuccess(galleries);
            if (adapter != null && !usesSharedNhentaiExplore()) adapter.resetStatuses();
            if (galleries.isEmpty() && displayedBrowseItemCount() == 0)
                showContentState(R.string.no_entry_found, R.drawable.ic_search, null);
            else
                runOnUiThread(MainActivity.this::hideContentState);
        }

        @Override
        public void onCacheHit(List<GenericGallery> galleries, long syncedAt) {
            if (modeType == ModeType.FAVORITE) showingCachedFavoritePage = true;
            if (modeType != ModeType.FAVORITE) showingCachedBrowsePage = true;
            if (adapter != null && !usesSharedNhentaiExplore()) {
                adapter.resetStatuses();
                if (this == addDataset) adapter.addGalleries(galleries);
                else adapter.restartDataset(galleries);
            } else if (usesSharedNhentaiExplore()) {
                if (this == addDataset) {
                    if (cachedAppendPage == inspector.getPage())
                        replaceLastNhentaiExploreWorks(cachedAppendCount, galleries);
                    else addNhentaiExploreWorks(galleries);
                } else restartNhentaiExploreWorks(galleries);
            }
            updatePageSwitcher(galleries.isEmpty());
            if (galleries.isEmpty() && displayedBrowseItemCount() == 0)
                showContentState(R.string.no_entry_found, R.drawable.ic_search, null);
            else
                runOnUiThread(MainActivity.this::hideContentState);
            java.util.Date syncedDate = new java.util.Date(syncedAt);
            String formattedDate = android.text.format.DateFormat.getDateFormat(MainActivity.this).format(syncedDate)
                + " " + android.text.format.DateFormat.getTimeFormat(MainActivity.this).format(syncedDate);
            boolean fresh = modeType == ModeType.FAVORITE
                ? OnlineFavoritePageStore.isFresh(syncedAt, System.currentTimeMillis())
                : SearchPageStore.isFresh(syncedAt, System.currentTimeMillis());
            int message;
            if (modeType != ModeType.FAVORITE) {
                message = fresh ? R.string.search_page_cache_showing : R.string.search_page_cache_showing_stale;
            } else {
                message = fresh ? R.string.online_favorite_cache_showing : R.string.online_favorite_cache_showing_stale;
            }
            setCachedContentStatus(new CachedContentStatus(cacheRequestKey(),
                getString(message, formattedDate), formattedDate, false, null));
        }

        @Override
        public void onStart() {
            boolean sameCachedRequest = cachedContentStatus != null
                && Objects.equals(cachedContentStatus.requestKey, cacheRequestKey());
            if (this == resetDataset) {
                if (!sameCachedRequest) {
                    showingCachedFavoritePage = false;
                    showingCachedBrowsePage = false;
                    setCachedContentStatus(null);
                }
                cachedAppendPage = -1;
                cachedAppendCount = 0;
            } else if (cachedAppendPage != inspector.getPage()) {
                if (!sameCachedRequest) {
                    showingCachedFavoritePage = false;
                    showingCachedBrowsePage = false;
                    setCachedContentStatus(null);
                }
                cachedAppendPage = -1;
                cachedAppendCount = 0;
            }
            runOnUiThread(() -> refresher.setRefreshing(true));
            hideError();
        }

        @Override
        public void onEnd() {
            runOnUiThread(() -> {
                refresher.setRefreshing(false);
                showExpiredAccountNoticeIfNeeded();
            });
            inspecting = false;
        }

        @Override
        public void onFailure(Exception e) {
            super.onFailure(e);
            String failureMessage = getString(R.string.unable_to_connect_to_the_site);
            if (e instanceof com.theskyc.nreader.api.ApiRateLimitException) {
                long wait = ((com.theskyc.nreader.api.ApiRateLimitException) e).getRetryAfterMillis();
                if (wait > 0 && wait <= 7L * 24 * 60 * 60 * 1000) {
                    String time = android.text.format.DateUtils.formatDateTime(MainActivity.this,
                        System.currentTimeMillis() + wait, android.text.format.DateUtils.FORMAT_SHOW_DATE
                            | android.text.format.DateUtils.FORMAT_SHOW_TIME);
                    failureMessage = getString(R.string.api_rate_limited_until, time);
                } else failureMessage = getString(R.string.api_rate_limited);
            }
            View.OnClickListener retry = v -> {
                inspector = inspector.cloneInspector(MainActivity.this, inspector.getResponse());
                startInspector();
            };
            if (modeType == ModeType.FAVORITE && showingCachedFavoritePage) {
                setCachedContentRefreshFailure(R.string.online_favorite_cache_refresh_failed, retry);
                if (displayedBrowseItemCount() == 0)
                    showContentState(R.string.online_favorite_cache_refresh_failed, R.drawable.ic_refresh, retry);
                else
                    hideError();
                return;
            }
            if (modeType != ModeType.FAVORITE && showingCachedBrowsePage) {
                String cachedFailure = e instanceof com.theskyc.nreader.api.ApiRateLimitException
                    ? failureMessage : getString(R.string.search_page_cache_refresh_failed);
                setCachedContentRefreshFailure(cachedFailure, retry);
                if (displayedBrowseItemCount() == 0)
                    showContentState(cachedFailure, R.drawable.ic_refresh, retry);
                else
                    hideError();
                return;
            }
            if (displayedBrowseItemCount() == 0)
                showContentState(failureMessage, R.drawable.ic_refresh, retry);
            else
                showError(failureMessage, retry, e instanceof com.theskyc.nreader.api.ApiRateLimitException);
        }

        @Override
        public boolean shouldStart(InspectorV3 inspector) {
            return true;
            //loadWebVewUrl(inspector.getUrl());
            //return inspector.canParseDocument();
        }
    }
}
