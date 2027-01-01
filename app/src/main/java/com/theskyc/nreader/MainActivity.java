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
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.LayoutInflater;
import android.view.Menu;
import android.view.MenuItem;
import android.view.MotionEvent;
import android.view.View;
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
import com.theskyc.nreader.components.widgets.InlineSearchBar;
import com.google.android.material.card.MaterialCardView;
import com.google.android.material.color.MaterialColors;
import com.google.android.material.textfield.TextInputLayout;
import com.theskyc.nreader.adapters.ListAdapter;
import com.theskyc.nreader.adapters.TagActionMenu;
import com.theskyc.nreader.api.AccountSearchTags;
import com.theskyc.nreader.api.InspectorV3;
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
import com.theskyc.nreader.async.UpdateStateRecovery;
import com.theskyc.nreader.async.VersionChecker;
import com.theskyc.nreader.async.update.UpdatePhase;
import com.theskyc.nreader.async.update.UpdateState;
import com.theskyc.nreader.async.update.UpdateStateStore;
import com.theskyc.nreader.loginapi.LoadTags;
import com.theskyc.nreader.async.database.Queries;
import com.theskyc.nreader.async.database.TagRuleEdits;
import com.theskyc.nreader.async.database.TagTranslationCatalog;
import com.theskyc.nreader.async.database.SearchPlanStore;
import com.theskyc.nreader.async.downloader.DownloadGalleryV2;
import com.theskyc.nreader.components.activities.BaseActivity;
import com.theskyc.nreader.components.activities.AccountReauthCoordinator;
import com.theskyc.nreader.components.feedback.FeedbackCenter;
import com.theskyc.nreader.components.feedback.FeedbackMessage;
import com.theskyc.nreader.components.GlideX;
import com.theskyc.nreader.components.views.AccountRecoveryIndicator;
import com.theskyc.nreader.components.views.CacheStatusIndicator;
import com.theskyc.nreader.components.views.DrawerSwipeListener;
import com.theskyc.nreader.components.views.DrawerVersionFooter;
import com.theskyc.nreader.components.views.PageSwitcher;
import com.theskyc.nreader.components.widgets.CustomGridLayoutManager;
import com.theskyc.nreader.components.widgets.GalleryListGrid;
import com.theskyc.nreader.settings.AuthSessionStore;
import com.theskyc.nreader.settings.AuthStore;
import com.theskyc.nreader.settings.AccountRuntime;
import com.theskyc.nreader.settings.AccountVault;
import com.theskyc.nreader.loginapi.NhentaiLoginApi;
import com.theskyc.nreader.settings.Global;
import com.theskyc.nreader.settings.Login;
import com.theskyc.nreader.settings.TagLanguage;
import com.theskyc.nreader.ui.TagLabel;
import com.theskyc.nreader.utility.LocalizedDateTime;
import com.theskyc.nreader.utility.LogUtility;
import com.theskyc.nreader.utility.Utility;
import com.theskyc.nreader.utility.network.NetworkUtil;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.concurrent.Executor;
import java.util.concurrent.Executors;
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
    private static final String ACCOUNT_TAG_FALLBACK_STATE = "accountTagFallback";
    private static final String ACCOUNT_TAG_FALLBACK_ACCEPTED_STATE = "accountTagFallbackAccepted";
    private static final String FALLBACK_BROWSED_TAG_STATE = "fallbackBrowsedTag";
    private static final String STARTUP_UPDATE_PROMPT_STATE = "main.startup_update_prompt";
    private static final String DRAWER_UPDATE_PROMPT_STATE = "main.drawer_update_prompt";
    private static final Executor TAG_RULE_READER = Executors.newSingleThreadExecutor();
    private static boolean firstTime = true;//true only when app starting
    private static boolean startupUpdatePending;
    @Nullable private String restoringUpdatePrompt;
    private StartupUpdateDialog.Origin restoringUpdateOrigin = StartupUpdateDialog.Origin.STARTUP;
    @Nullable private StartupUpdateDialog updatePromptDialog;
    @Nullable private VersionChecker updateActions;
    private UpdateStateStore startupUpdateStore;
    private UpdateMetadataStore updateMetadata;
    private DrawerVersionFooter drawerVersionFooter;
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
            Intent intent = new Intent(MainActivity.this, GalleryActivity.class);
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
                adapter.replaceLastGalleries(cachedAppendCount, galleries);
                if (cachedContentStatus != null
                    && Objects.equals(cachedContentStatus.requestKey, cacheRequestKey()))
                    setCachedContentStatus(null);
                cachedAppendPage = -1;
                cachedAppendCount = 0;
            } else {
                adapter.addGalleries(galleries);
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
    private AccountRecoveryIndicator accountRecoveryIndicator;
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
    private long browseRuleRevision = -1;
    private boolean readingTagRules;
    private Tag browsedTag;
    private InspectorV3 blacklistLoadingInspector;
    private InspectorV3 accountTagsPendingInspector;
    private boolean liveTagBrowse;
    private InspectorV3 staleAccountSearch;
    @Nullable private InspectorV3 recoveringAccountSearch;
    @Nullable private InspectorV3 restoringAccountTags;
    private boolean waitingForAccountTagSync;
    private boolean acceptedAccountTagFallback;
    private final Runnable accountFilterObserver = this::refreshAccountFilter;
    private final Runnable accountSearchTagSyncObserver = this::onAccountSearchTagSyncChanged;
    private final Runnable favoriteIdentityObserver = this::refreshFavoriteIdentity;
    private final Runnable favoritePageInvalidationObserver = this::handleFavoritePageInvalidation;
    private final LinkedHashMap<Integer, DisplayedFavoritePage> displayedFavoritePages = new LinkedHashMap<>();
    @Nullable private InspectorV3 pendingFavoriteUiRequest;
    @Nullable private OnlineFavoritePageStore.Request favoriteMutationRetry;
    private long favoriteMutationRetryGeneration = -1;
    private final Runnable accountHeaderObserver = this::refreshAccountHeader;
    private String headerProfileIdentity;
    private long headerProfileGeneration = -1;
    private long favoriteInspectorGeneration = -1;
    @Nullable private String favoritePasswordAccount;
    @Nullable private android.os.Parcelable recoveryLayout;
    @Nullable private InspectorV3 recoveryLayoutRequest;
    private long favoriteRuleRevision = -1;
    private long favoriteAccountRuleRevision = -1;
    private boolean showingCachedFavoritePage;
    private boolean showingCachedBrowsePage;
    private int cachedAppendPage = -1;
    private int cachedAppendCount;
    private PageSwitcher pageSwitcher;
    private final InspectorV3.InspectorResponse
        resetDataset = new MainInspectorResponse() {
        @Override
        public void onSuccess(List<GenericGallery> galleries) {
            super.onSuccess(galleries);
            adapter.restartDataset(galleries);
            if (recoveryLayoutRequest == inspector) {
                if (!galleries.isEmpty() && recoveryLayout != null && recycler.getLayoutManager() != null)
                    recycler.getLayoutManager().onRestoreInstanceState(recoveryLayout);
                recoveryLayout = null;
                recoveryLayoutRequest = null;
            }
            updatePageSwitcher(galleries.isEmpty());
            if (galleries.isEmpty())
                showContentState(R.string.no_entry_found, R.drawable.ic_search, null);
            else
                runOnUiThread(MainActivity.this::hideContentState);
        }
    };
    final Runnable changeLanguageRunnable = () -> {
        useNormalMode();
        startInspector();
    };
    private DrawerLayout drawerLayout;
    private Toolbar toolbar;
    private boolean setting = false;
    private GalleryListGrid listGrid;
    private List<Uri> pendingSharedLinks;
    private static final Pattern SHARED_GALLERY_LINK = Pattern.compile(
        "https?://nhentai\\.net/g/\\d+(?:/\\d+)?/?", Pattern.CASE_INSENSITIVE);

    @Override
    public boolean dispatchTouchEvent(MotionEvent event) {
        int action = event.getActionMasked();
        if (action == MotionEvent.ACTION_DOWN && accountRecoveryIndicator != null) {
            accountRecoveryIndicator.dismissOnOutsideTouch(event.getRawX(), event.getRawY());
        }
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
            if (savedInstanceState.getBoolean(DRAWER_UPDATE_PROMPT_STATE)) {
                restoringUpdateOrigin = StartupUpdateDialog.Origin.DRAWER;
            }
        }
        startupUpdateStore = new UpdateStateStore(this);
        updateMetadata = new UpdateMetadataStore(this);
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
            if (modeType == ModeType.FAVORITE || recoveringAccountSearch == inspector)
                AccountReauthCoordinator.onAccountNeeded(this);
            inspector = inspector.cloneInspector(MainActivity.this, resetDataset);
            if (Global.isInfiniteScrollMain()) inspector.setPage(1);
            startInspector();
        });

        manageDrawer();
        setActivityTitle();
        TagTranslationCatalog.changes().observe(this, ignored -> {
            if (modeType == ModeType.TAG) setActivityTitle();
        });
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
            startInspector();
        } else {
            LogUtility.e(getIntent().getExtras());
        }

        getOnBackPressedDispatcher().addCallback(this, new OnBackPressedCallback(true) {
            @Override
            public void handleOnBackPressed() {
                if (accountRecoveryIndicator.collapse()) return;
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
        if (updatePromptDialog != null && updatePromptDialog.isShowing()) {
            outState.putString(STARTUP_UPDATE_PROMPT_STATE, updatePromptDialog.getVersion());
            outState.putBoolean(DRAWER_UPDATE_PROMPT_STATE, updatePromptDialog.getOrigin() == StartupUpdateDialog.Origin.DRAWER);
        } else if (restoringUpdatePrompt != null) {
            outState.putString(STARTUP_UPDATE_PROMPT_STATE, restoringUpdatePrompt);
            outState.putBoolean(DRAWER_UPDATE_PROMPT_STATE, restoringUpdateOrigin == StartupUpdateDialog.Origin.DRAWER);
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
        cancelRequestError();
        favoriteMutationRetry = null;
        if (recoveringAccountSearch != null && recoveringAccountSearch != inspector) {
            recoveringAccountSearch = null;
            waitingForAccountTagSync = false;
            renderAccountRecovery();
        }
        if (recoveryLayoutRequest != inspector) {
            recoveryLayout = null;
            recoveryLayoutRequest = null;
        }
        boolean normal = modeType == ModeType.NORMAL;
        boolean defaultBrowseFilters = usesDefaultBrowseFilters();
        if (!normal && !inspector.isAccountTagScopeCurrent()) {
            stopStaleAccountSearch(inspector);
            return;
        }
        hideAccountNotice("initial-account-search");
        if (defaultBrowseFilters && needsInitialOnlineTags()) {
            accountTagsPendingInspector = inspector;
            if (Login.isOnlineTagMutationPending()) refresher.setRefreshing(true);
            else loadInitialOnlineTags(inspector);
        } else {
            accountTagsPendingInspector = null;
            if (defaultBrowseFilters && browseRuleRevision != TagRuleEdits.revision()) {
                refreshTagRules();
                return;
            }
            if (defaultBrowseFilters && !inspector.usesCurrentDefaultAccountTags()) {
                int page = inspector.getPage();
                SortType sort = inspector.getSortType();
                Tag previousTag = browsedTag;
                inspector.cancelRequest();
                InspectorV3.InspectorResponse response = inspector.getResponse();
                inspector = normal ? InspectorV3.searchInspector(this, null, null, page, sort, null, response)
                    : liveTagInspector(page, sort, response);
                if (browsedTag != previousTag) setActivityTitle();
            }
            InspectorV3 request = inspector;
            boolean favorite = modeType == ModeType.FAVORITE;
            pendingFavoriteUiRequest = favorite ? request : null;
            long ruleRevision = favorite ? TagRuleEdits.revision() : browseRuleRevision;
            long accountRuleRevision = enabledAccountRulesRevision();
            if (favorite) {
                favoriteInspectorGeneration = AuthStore.identityGeneration();
                favoritePasswordAccount = AuthSessionStore.storedIdentity(this);
                favoriteRuleRevision = ruleRevision;
                favoriteAccountRuleRevision = accountRuleRevision;
                if (favoritePasswordAccount != null && AuthSessionStore.identity(this) == null) {
                    pendingFavoriteUiRequest = null;
                    inspecting = false;
                    refresher.setRefreshing(false);
                    pageSwitcher.setVisibility(View.GONE);
                    hideContentState();
                    renderAccountRecovery();
                    return;
                }
            }
            if (!request.isAccountTagScopeCurrent()) {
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
                        startActivity(tagSearchEditorIntent(request));
                    });
                return;
            }
            hideAccountNotice("tag-search-conflict");
            java.util.function.BooleanSupplier current = () -> !isFinishing() && !isDestroyed() && inspector == request
                && request.isFavoriteIdentityCurrent() && request.isAccountTagScopeCurrent()
                && (!defaultBrowseFilters || (!needsInitialOnlineTags() && request.usesCurrentDefaultAccountTags()
                    && ruleRevision == TagRuleEdits.revision()))
                && (!favorite || (ruleRevision == TagRuleEdits.revision()
                    && accountRuleRevision == enabledAccountRulesRevision()));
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
                        OnlineFavoritePageStore.Request pageRequest = request.getFavoritePageDeliveryRequest();
                        if (pageRequest != null
                            && OnlineFavoritePageStore.mutationStatus(pageRequest)
                                != OnlineFavoritePageStore.MutationStatus.NONE) return;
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
        if (favoriteInspectorGeneration != AuthStore.identityGeneration()) return;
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
        OnlineFavoritePageStore.MutationStatus mutationStatus = mutationRequest == null
            ? OnlineFavoritePageStore.MutationStatus.NONE
            : OnlineFavoritePageStore.mutationStatus(mutationRequest);
        clearDisplayedFavoritePages();
        inspector.cancelRequest();
        pendingFavoriteUiRequest = null;
        inspector = inspector.cloneInspector(this, resetDataset);
        inspector.setPage(1);
        inspecting = false;
        refresher.setRefreshing(false);
        if (mutationStatus == OnlineFavoritePageStore.MutationStatus.NONE
            || mutationStatus == OnlineFavoritePageStore.MutationStatus.BLOCKED) {
            resetDataset.onFailure(new java.io.IOException("Online favorite page expired"));
        } else {
            hideError();
            if (mutationStatus == OnlineFavoritePageStore.MutationStatus.ACTIVE)
                refresher.setRefreshing(true);
        }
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
        String passwordAccount = AuthSessionStore.storedIdentity(this);
        boolean sameAccount = passwordAccount != null && passwordAccount.equals(favoritePasswordAccount);
        InspectorV3 previous = inspector;
        if (sameAccount) saveRecoveryLayout(previous);
        previous.cancelRequest();
        if (previous.getRequestType() == ApiRequestType.FAVORITE) {
            inspector = inspector.cloneInspector(this, resetDataset);
            if (!sameAccount) inspector.setPage(1);
        } else {
            inspector = InspectorV3.favoriteInspector(this, null, 1, resetDataset);
        }
        recoveryLayoutRequest = sameAccount ? inspector : null;
        clearDisplayedFavoritePages();
        startInspector();
    }

    private boolean usesDefaultBrowseFilters() {
        return modeType == ModeType.NORMAL || (modeType == ModeType.TAG && liveTagBrowse && !acceptedAccountTagFallback);
    }

    private static boolean needsInitialOnlineTags() {
        return Login.wantsAccountTag() && !Login.hasCurrentOnlineTags();
    }

    private static long enabledAccountRulesRevision() {
        return Login.isAccountTagEnabled() ? Login.currentOnlineTagsRevision() : -1;
    }

    private void refreshFavoriteRules() {
        if (inspector == null || isFinishing() || isDestroyed()
            || favoriteInspectorGeneration != AuthStore.identityGeneration()
            || (favoritePasswordAccount != null && AuthSessionStore.identity(this) == null)
            || (favoriteRuleRevision == TagRuleEdits.revision()
                && favoriteAccountRuleRevision == enabledAccountRulesRevision())) return;
        inspector.cancelRequest();
        inspector = inspector.cloneInspector(this, resetDataset);
        displayedFavoritePages.clear();
        adapter.restartDataset(java.util.Collections.emptyList());
        startInspector();
    }

    private void refreshAccountFilter() {
        if (isFinishing() || isDestroyed() || inspector == null) return;
        if (modeType == ModeType.FAVORITE) {
            refreshFavoriteRules();
            return;
        }
        if (modeType != ModeType.NORMAL && !inspector.isAccountTagScopeCurrent()) {
            if (resumeAccountSearch(inspector)) return;
            stopStaleAccountSearch(inspector);
            return;
        }
        staleAccountSearch = null;
        hideAccountNotice("stale-account-search");
        if (!usesDefaultBrowseFilters() || blacklistLoadingInspector == inspector) return;
        boolean needsTags = needsInitialOnlineTags();
        if (accountTagsPendingInspector == inspector) {
            if (needsTags && Login.isOnlineTagMutationPending()) return;
        } else if (!needsTags && inspector.usesCurrentDefaultAccountTags()) {
            return;
        }
        inspector.cancelRequest();
        inspector = inspector.cloneInspector(this, resetDataset);
        adapter.restartDataset(java.util.Collections.emptyList());
        startInspector();
    }

    private void stopStaleAccountSearch(InspectorV3 request) {
        if (inspector != request || staleAccountSearch == request) return;
        staleAccountSearch = request;
        boolean expired = Login.isAccountTagEnabled() && AuthSessionStore.identity(this) == null
            && request.usesAccountTagsFrom(AuthSessionStore.storedIdentity(this));
        if (expired) saveRecoveryLayout(request);
        request.cancelRequest();
        inspecting = false;
        refresher.setRefreshing(false);
        adapter.restartDataset(java.util.Collections.emptyList());
        pageSwitcher.setVisibility(View.GONE);
        hideError();
        if (expired) {
            recoveringAccountSearch = request;
            renderAccountRecovery();
            return;
        }
        recoveringAccountSearch = null;
        showAccountNotice("stale-account-search", R.string.online_blacklist_search_unavailable,
            R.string.online_blacklist_search_without, view -> continueWithoutAccountTags(request, 1));
    }

    private void saveRecoveryLayout(InspectorV3 request) {
        if (recoveryLayoutRequest == request) return;
        recoveryLayoutRequest = request;
        recoveryLayout = request.getResponse() == resetDataset && adapter.getItemCount() > 0
            && recycler.getLayoutManager() != null ? recycler.getLayoutManager().onSaveInstanceState() : null;
    }

    private boolean resumeAccountSearch(InspectorV3 request) {
        if (recoveringAccountSearch != request) return false;
        String account = AuthSessionStore.storedIdentity(this);
        if (!request.usesAccountTagsFrom(account) || !Login.isAccountTagEnabled()) {
            recoveringAccountSearch = null;
            staleAccountSearch = null;
            waitingForAccountTagSync = false;
            recoveryLayoutRequest = null;
            recoveryLayout = null;
            renderAccountRecovery();
            return false;
        }
        if (account == null || !account.equals(AuthSessionStore.identity(this))) return true;
        if (blacklistLoadingInspector == request) return true;
        waitingForAccountTagSync = Login.blacklistSyncStatus().refreshing;
        if (waitingForAccountTagSync) return true;
        if (!Login.hasCurrentOnlineTags()) {
            if (!Login.isOnlineTagMutationPending()) loadInitialOnlineTags(request);
            return true;
        }
        if (restoringAccountTags == request) return true;
        restoringAccountTags = request;
        long generation = AuthStore.identityGeneration();
        long revision = Login.currentOnlineTagsRevision();
        TAG_RULE_READER.execute(() -> {
            InspectorV3 restored = null;
            try {
                restored = request.resumeAccountTags(this, account, resetDataset);
            } catch (RuntimeException error) {
                LogUtility.w("Unable to resume the account tag search", error);
            }
            InspectorV3 resumed = restored;
            runOnUiThread(() -> {
                if (restoringAccountTags == request) restoringAccountTags = null;
                if (isFinishing() || isDestroyed() || inspector != request || recoveringAccountSearch != request) return;
                if (generation != AuthStore.identityGeneration() || revision != Login.currentOnlineTagsRevision()) {
                    refreshAccountFilter();
                } else if (resumed == null) {
                    showContentState(R.string.online_blacklist_load_error, R.drawable.ic_refresh,
                        view -> { if (inspector == request) resumeAccountSearch(request); });
                } else {
                    recoveringAccountSearch = null;
                    staleAccountSearch = null;
                    renderAccountRecovery();
                    hideContentState();
                    recoveryLayoutRequest = resumed;
                    inspector = resumed;
                    startInspector();
                }
            });
        });
        return true;
    }

    private void onAccountSearchTagSyncChanged() {
        if (waitingForAccountTagSync && !Login.blacklistSyncStatus().refreshing) refreshAccountFilter();
    }

    private void continueWithoutAccountTags(InspectorV3 request, int page) {
        if (inspector != request || isFinishing() || isDestroyed()) return;
        staleAccountSearch = null;
        hideAccountNotice("stale-account-search");
        inspector = request.withoutAccountTags().cloneInspector(this, resetDataset);
        inspector.setPage(page);
        acceptedAccountTagFallback = true;
        setActivityTitle();
        invalidateOptionsMenu();
        startInspector();
    }

    @Override
    protected void onStart() {
        super.onStart();
        NetworkUtil.observe(imageNetworkObserver);
        onImageNetworkChanged(NetworkUtil.getType());
        OnlineFavoritePageStore.observeInvalidations(favoritePageInvalidationObserver);
        Login.observeOnlineTags(accountFilterObserver);
        Login.observeBlacklistSync(accountSearchTagSyncObserver);
        AuthStore.observeIdentityChanges(accountFilterObserver);
        AuthStore.observeIdentityChanges(favoriteIdentityObserver);
        AuthStore.observeIdentityChanges(accountHeaderObserver);
        refreshAccountFilter();
        refreshFavoriteIdentity();
        handleFavoritePageInvalidation();
        refreshAccountHeader();
    }

    @Override
    protected void onStop() {
        NetworkUtil.removeObserver(imageNetworkObserver);
        OnlineFavoritePageStore.removeInvalidationObserver(favoritePageInvalidationObserver);
        Login.removeOnlineTagsObserver(accountFilterObserver);
        Login.removeBlacklistSyncObserver(accountSearchTagSyncObserver);
        AuthStore.removeIdentityObserver(accountFilterObserver);
        AuthStore.removeIdentityObserver(favoriteIdentityObserver);
        AuthStore.removeIdentityObserver(accountHeaderObserver);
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
        if (blacklistLoadingInspector == pendingInspector) return;
        hideError();
        blacklistLoadingInspector = pendingInspector;
        long generation = AuthStore.identityGeneration();
        String identity = AuthStore.activeIdentity(this);
        long restoreGeneration = Login.onlineTagsRestoreGeneration();
        refresher.setRefreshing(true);
        new LoadTags(this, identity, generation, restoreGeneration, (successful, rateLimit) -> runOnUiThread(() -> {
            if (blacklistLoadingInspector == pendingInspector) blacklistLoadingInspector = null;
            if (isFinishing() || isDestroyed() || inspector != pendingInspector) return;
            boolean scopedRecovery = recoveringAccountSearch == pendingInspector;
            if (!scopedRecovery && !usesDefaultBrowseFilters()) return;
            refresher.setRefreshing(false);
            long currentGeneration = AuthStore.identityGeneration();
            if (currentGeneration < 0) return;
            if (generation != currentGeneration || restoreGeneration != Login.onlineTagsRestoreGeneration()) {
                if (scopedRecovery) refreshAccountFilter();
                else startInspector();
                return;
            }
            if (scopedRecovery) {
                if (!needsInitialOnlineTags() || Login.isOnlineTagMutationPending()) refreshAccountFilter();
                else showContentState(rateLimitMessage(rateLimit), R.drawable.ic_refresh, view -> {
                    if (inspector == pendingInspector) resumeAccountSearch(pendingInspector);
                });
                return;
            }
            if (Login.wantsAccountTag() && Login.isOnlineTagMutationPending()) {
                accountTagsPendingInspector = pendingInspector;
                refresher.setRefreshing(true);
                return;
            }
            if (!needsInitialOnlineTags()) {
                startInspector();
            } else if (AuthSessionStore.hasStoredSession(this) && AuthSessionStore.identity(this) == null) {
                hideAccountNotice("stale-account-search");
                renderAccountRecovery();
            } else {
                showContentState(rateLimitMessage(rateLimit), R.drawable.ic_refresh, view -> {
                    if (inspector == pendingInspector && usesDefaultBrowseFilters()) startInspector();
                });
                if (modeType == ModeType.TAG) {
                    showAccountNotice("initial-account-search", R.string.online_blacklist_search_unavailable,
                        R.string.online_blacklist_search_without,
                        view -> continueWithoutAccountTags(pendingInspector, pendingInspector.getPage()));
                }
            }
        })).start();
    }

    private String rateLimitMessage(@Nullable com.theskyc.nreader.api.ApiRateLimitException rateLimit) {
        if (rateLimit == null) return getString(R.string.online_blacklist_load_error);
        long wait = rateLimit.getRetryAfterMillis();
        if (wait > 0 && wait <= 7L * 24 * 60 * 60 * 1000) {
            String time = LocalizedDateTime.formatDeadline(this, System.currentTimeMillis() + wait);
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
                if (browsedTag != null) setTagTitle(actionBar, browsedTag);
                break;
            case NORMAL:
                actionBar.setTitle(R.string.app_name);
                break;
            default:
                actionBar.setTitle(R.string.app_name);
                break;
        }
    }

    private void setTagTitle(ActionBar actionBar, Tag tag) {
        actionBar.setTitle(tag.getName());
        if (tag.getId() <= 0) return;
        Locale locale = TagLanguage.current(this);
        TAG_RULE_READER.execute(() -> {
            String translation;
            try {
                translation = Queries.TagTable.getDisplayNames(Collections.singletonList(tag.getId()), locale)
                    .get(tag.getId());
            } catch (RuntimeException error) {
                LogUtility.w("Could not load the browsed tag translation", error);
                return;
            }
            runOnUiThread(() -> {
                if (isFinishing() || isDestroyed() || modeType != ModeType.TAG || browsedTag != tag
                    || !locale.equals(TagLanguage.current(this))) return;
                actionBar.setTitle(TagLabel.format(toolbar, tag.getName(), translation));
            });
        });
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
                boolean resumeAppend = Global.isInfiniteScrollMain()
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
        if (recycler.getItemAnimator() instanceof androidx.recyclerview.widget.SimpleItemAnimator)
            ((androidx.recyclerview.widget.SimpleItemAnimator) recycler.getItemAnimator())
                .setSupportsChangeAnimations(false);
        recycler.setAdapter(adapter);
        //recycler.setItemViewCacheSize(24);
        recycler.addOnScrollListener(new RecyclerView.OnScrollListener() {
            @Override
            public void onScrolled(@NonNull RecyclerView recyclerView, int dx, int dy) {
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
        if (listGrid == null) listGrid = new GalleryListGrid(recycler);
        else listGrid.refresh();
    }

    @Override
    protected void onDestroy() {
        if (updatePromptDialog != null) updatePromptDialog.dismiss();
        if (updateActions != null) updateActions.cancel();
        startupUpdateStore.unregisterListener(startupUpdateListener);
        startupUpdateHandler.removeCallbacks(refreshStartupUpdate);
        if (listGrid != null) listGrid.close();
        if (adapter != null) adapter.close();
        super.onDestroy();
    }

    private void initializeNavigationView() {
        if (modeType == ModeType.FAVORITE) {
            favoriteSearchBar.setBackAction(getOnBackPressedDispatcher()::onBackPressed);
        } else if (modeType != ModeType.NORMAL) {
            toolbar.setNavigationIcon(R.drawable.ic_arrow_back);
            toolbar.setNavigationContentDescription(androidx.appcompat.R.string.abc_action_bar_up_description);
            toolbar.setNavigationOnClickListener(view -> getOnBackPressedDispatcher().onBackPressed());
        }
        navigationView.setNavigationItemSelectedListener(this);
        navigationView.getHeaderView(0).setOnClickListener(view -> startActivity(new Intent(this, AccountsActivity.class)));
        drawerVersionFooter = navigationView.findViewById(R.id.drawer_version_footer);
        drawerVersionFooter.bind(BuildConfig.VERSION_NAME, view -> openDrawerUpdate());
        renderDrawerUpdate(startupUpdateStore.load());
        onlineFavoriteManager.setVisible(AuthStore.hasOnlineIdentity(this));
    }

    public boolean showsGalleryLanguageFlags() {
        return modeType != ModeType.NORMAL || Global.getOnlyLanguage() == Language.ALL;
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
        accountRecoveryIndicator = findViewById(R.id.account_recovery_indicator);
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
            && canRestoreUpdatePrompt(startupUpdateStore.load());
        if (!restoringPrompt && Global.shouldCheckForUpdates(this)) {
            startupUpdatePending = true;
            new VersionChecker(this, this::showStartupUpdate);
        }
        ScrapeTags.startWork(this);
        firstTime = false;
    }

    private boolean showStartupUpdate(@NonNull VersionChecker.GitHubRelease release) {
        UpdateState state = startupUpdateStore.load();
        if (state.getPhase() != UpdatePhase.AVAILABLE || !Objects.equals(state.getVersion(), release.getVersionCode())) {
            return false;
        }
        return showUpdatePrompt(state, release, StartupUpdateDialog.Origin.STARTUP, false);
    }

    private void restoreStartupUpdate() {
        UpdateState current = startupUpdateStore.load();
        renderDrawerUpdate(current);
        if (updatePromptDialog != null && updatePromptDialog.isShowing() && updatePromptDialog.render(current)) {
            if (current.getPhase() == UpdatePhase.AVAILABLE) startupUpdatePending = false;
            return;
        }
        if (restoringUpdatePrompt != null) {
            if (canRestoreUpdatePrompt(current)) {
                showUpdatePrompt(current, updateMetadata.readSelectedRelease(restoringUpdatePrompt), restoringUpdateOrigin, true);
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
            VersionChecker.GitHubRelease release = updateMetadata.readSelectedRelease(state.getVersion());
            if (release != null) showUpdatePrompt(state, release, StartupUpdateDialog.Origin.STARTUP, false);
        });
    }

    private boolean canRestoreUpdatePrompt(UpdateState state) {
        if (restoringUpdatePrompt == null) return false;
        if (restoringUpdateOrigin == StartupUpdateDialog.Origin.DRAWER) {
            DrawerUpdateStatus update = DrawerUpdateStatus.from(state, updateMetadata);
            return update != null && restoringUpdatePrompt.equals(update.version);
        }
        return StartupUpdateDialog.canShow(state, restoringUpdatePrompt);
    }

    private void renderDrawerUpdate(UpdateState state) {
        DrawerUpdateStatus update = DrawerUpdateStatus.from(state, updateMetadata);
        drawerVersionFooter.showUpdate(update == null ? 0 : update.label);
    }

    private void openDrawerUpdate() {
        if (!canOpenUpdatePrompt() || (updatePromptDialog != null && updatePromptDialog.isShowing())) return;
        startupUpdateStore.withCurrentState(state -> {
            DrawerUpdateStatus update = DrawerUpdateStatus.from(state, updateMetadata);
            if (update != null) {
                showUpdatePrompt(state, update.release, StartupUpdateDialog.Origin.DRAWER, false);
                return;
            }
            drawerVersionFooter.showUpdate(0);
            String version = state.getVersion();
            if (state.getPhase() == UpdatePhase.AVAILABLE && version != null && Global.hasUpdateSource()
                && !UpdateStateRecovery.isInstalled(updateMetadata, version)
                && (Global.isEnableBeta() || !version.equals(updateMetadata.getSelectedVersion()) || !updateMetadata.isSelectedBeta())) {
                startActivity(new Intent(this, UpdateCenterActivity.class));
            }
        });
    }

    @Override
    public void onWindowFocusChanged(boolean hasFocus) {
        super.onWindowFocusChanged(hasFocus);
        if (hasFocus && startupUpdateStore != null) startupUpdateHandler.post(refreshStartupUpdate);
    }

    private boolean showUpdatePrompt(UpdateState state, @Nullable VersionChecker.GitHubRelease release,
                                     StartupUpdateDialog.Origin origin, boolean restoring) {
        String version = state.getPhase() == UpdatePhase.CHECKING && release != null
            ? release.getVersionCode() : state.getVersion();
        if (version == null || !canOpenUpdatePrompt()) return false;
        if (updatePromptDialog != null && updatePromptDialog.isShowing()) {
            return version.equals(updatePromptDialog.getVersion());
        }
        Runnable show = () -> {
            String body = release == null ? null : release.getBody();
            long sizeBytes = release == null ? -1L : release.getSizeBytes();
            StartupUpdateDialog prompt = new StartupUpdateDialog(this, getUpdateActions(), startupUpdateStore,
                version, body, sizeBytes, origin);
            if (prompt.show(state, () -> {
                if (updatePromptDialog == prompt) updatePromptDialog = null;
            })) updatePromptDialog = prompt;
        };
        if (restoring || origin == StartupUpdateDialog.Origin.DRAWER) show.run();
        else UpdateNotification.showAvailablePrompt(this, version, show);
        restoringUpdatePrompt = null;
        if (origin == StartupUpdateDialog.Origin.STARTUP || state.getPhase() == UpdatePhase.AVAILABLE) {
            startupUpdatePending = false;
        }
        return true;
    }

    private boolean canOpenUpdatePrompt() {
        return !isFinishing() && !isDestroyed() && hasWindowFocus()
            && getLifecycle().getCurrentState().isAtLeast(Lifecycle.State.RESUMED);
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
        browseRuleRevision = TagRuleEdits.revision();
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
        if (type == ApiRequestType.BYTAG || inspector.getBrowsedTag() != null) {
            browsedTag = inspector.getTag();
            modeType = ModeType.TAG;
        } else if (type == ApiRequestType.BYALL) {
            browseRuleRevision = TagRuleEdits.revision();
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
        int exactTagId = intent.getIntExtra(packageName + SearchActivity.EXACT_TAG_ID_EXTRA, 0);
        if (exactTagId > 0 || SearchActivity.getExactTagMatching(intent, packageName) != null
            || !tryOpenId(query)) createSearchInspector(intent, packageName, query);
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
        SortType sort = intent.hasExtra(packageName + SearchActivity.SORT_EXTRA)
            ? SortType.findFromAddition(intent.getStringExtra(packageName + SearchActivity.SORT_EXTRA))
            : Global.getSortType();
        if (intent.getBooleanExtra(packageName + SearchActivity.SEARCH_SUBMITTED_EXTRA, false)) {
            boolean expectsAccountTags = intent.getBooleanExtra(
                packageName + SearchActivity.ACCOUNT_TAGS_EXPECTED_EXTRA, false);
            IBinder handoff = expectsAccountTags
                ? intent.getExtras().getBinder(packageName + SearchActivity.ACCOUNT_TAGS_EXTRA) : null;
            AccountSearchTags accountTags = handoff instanceof AccountSearchTags ? (AccountSearchTags) handoff : null;
            int[] localRuleIds = intent.getIntArrayExtra(packageName + SearchActivity.LOCAL_RULE_IDS_EXTRA);
            int[] manualTagIds = intent.getIntArrayExtra(packageName + SearchActivity.MANUAL_TAG_IDS_EXTRA);
            inspector = InspectorV3.submittedSearchInspector(this, query, tags, sort, ranges,
                resetDataset, expectsAccountTags, accountTags,
                intent.getIntExtra(packageName + SearchActivity.EXACT_TAG_ID_EXTRA, 0),
                SearchActivity.getExactTagMatching(intent, packageName),
                localRuleIds == null ? new int[0] : localRuleIds, manualTagIds == null ? new int[0] : manualTagIds);
        } else {
            inspector = InspectorV3.searchInspector(this, query, tags, 1, sort, ranges, resetDataset);
        }
        browsedTag = inspector.getBrowsedTag();
        modeType = browsedTag == null ? ModeType.SEARCH : ModeType.TAG;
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
        useLiveTagMode(t, Global.getSortType(), 1);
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
        dataType = TagType.typeByName(datas.get(0));
        if (dataType != TagType.UNKNOWN) useDataTagMode(data, datas, dataType);
        else useDataSearchMode(data, datas);
    }

    private void useDataSearchMode(Uri data, List<String> datas) {
        boolean favorite = "favorites".equals(datas.get(0));
        if (!favorite && !hasSearchLinkQuery(data, datas.get(0))) {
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

    private static boolean hasSearchLinkQuery(Uri data, String route) {
        String query = data.getQueryParameter("q");
        return query != null && (!query.trim().isEmpty()
            || (query.isEmpty() && "search".equalsIgnoreCase(route)
                && SortType.findFromAddition(data.getQueryParameter("sort")) != SortType.RECENT_ALL_TIME));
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
        if ("search".equalsIgnoreCase(route)) return hasSearchLinkQuery(data, route);
        TagType type = TagType.typeByName(route);
        return type != TagType.UNKNOWN && segments.size() > 1 && !segments.get(1).trim().isEmpty();
    }

    static InspectorV3 searchLinkInspector(Context context, Uri data, InspectorV3.InspectorResponse response) {
        return InspectorV3.savedSearchInspector(context, data.getQueryParameter("q"), searchLinkPage(data),
            SortType.findFromAddition(data.getQueryParameter("sort")), response);
    }

    private void useDataTagMode(Uri data, List<String> datas, TagType type) {
        if (datas.size() < 2 || datas.get(1).trim().isEmpty()) {
            useNormalMode();
            return;
        }
        Tag tag = new Tag(datas.get(1), -1, SpecialTagIds.INVALID_ID, type, TagStatus.DEFAULT);
        SortType sortType = SortType.RECENT_ALL_TIME;
        if (datas.size() == 3) {
            sortType = SortType.findFromAddition(datas.get(2));
        }
        useLiveTagMode(tag, sortType, searchLinkPage(data));
    }

    private void useLiveTagMode(Tag tag, SortType sort, int page) {
        liveTagBrowse = true;
        browsedTag = tag;
        browseRuleRevision = TagRuleEdits.revision();
        inspector = liveTagInspector(page, sort, resetDataset);
        modeType = ModeType.TAG;
    }

    private InspectorV3 liveTagInspector(int page, SortType sort, InspectorV3.InspectorResponse response) {
        browsedTag = resolveBrowseTag(browsedTag);
        return InspectorV3.tagInspector(this, browsedTag, page, sort, response);
    }

    private static Tag resolveBrowseTag(Tag tag) {
        if (tag.getId() > 0) return tag;
        Tag resolved = Queries.TagTable.getTagByNameAndType(tag.getName(), tag.getType());
        return resolved == null ? tag : resolved;
    }

    private void updatePageSwitcher(boolean emptyPage) {
        int pageCount = inspector.getPageCount();
        pageSwitcher.displayPages(pageCount, inspector.getPage());
        boolean showPages = pageCount > 1 && (!Global.isInfiniteScrollMain() || emptyPage);
        pageSwitcher.setVisibility(showPages ? View.VISIBLE : View.GONE);
    }
    @SuppressLint("NotifyDataSetChanged")
    @Override
    protected void onResume() {
        super.onResume();
        if (modeType == ModeType.FAVORITE && favoriteSearchExpanded) {
            favoriteSearchBar.show();
            favoriteSearchExpanded = false;
        }
        startupUpdateHandler.post(refreshStartupUpdate);
        Login.initLogin(this);
        refreshAccountHeader();
        renderAccountRecovery();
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

    @Override protected boolean supportsAccountRecovery() {
        return true;
    }

    @Override protected void onAccountRecoveryChanged() {
        renderAccountRecovery();
    }

    private void renderAccountRecovery() {
        if (accountRecoveryIndicator == null) return;
        boolean expired = AuthSessionStore.hasStoredSession(this) && AuthSessionStore.identity(this) == null;
        if (!expired || !(usesDefaultBrowseFilters() || modeType == ModeType.FAVORITE
            || (inspector != null && recoveringAccountSearch == inspector))) {
            accountRecoveryIndicator.hide();
            return;
        }
        AccountVault.Account account = AccountRuntime.activeAccount();
        String accountId = account == null ? null : account.id;
        boolean running = AccountReauthCoordinator.isRunning(accountId);
        if (running && (!AccountReauthCoordinator.showEntry(accountId)
            || AccountReauthCoordinator.isVerificationShowing())) {
            accountRecoveryIndicator.hide();
            return;
        }
        int status = AccountReauthCoordinator.status(accountId);
        if (running) {
            boolean canVerify = AccountReauthCoordinator.canOpenVerification(accountId);
            boolean verifying = status == R.string.account_verify_title;
            accountRecoveryIndicator.show(
                getString(verifying ? R.string.account_recovery_verification_required : status),
                !verifying && !canVerify, canVerify ? R.string.account_verify_title : 0,
                () -> AccountReauthCoordinator.open(this));
            return;
        }
        boolean blacklistUnavailable = status == R.string.account_session_expired && modeType == ModeType.NORMAL
            && Login.isAccountTagEnabled() && !Login.wantsAccountTag();
        int action = AccountReauthCoordinator.isRetryDelayed(accountId) ? 0
            : blacklistUnavailable ? R.string.account_sign_in : R.string.accounts_reauthenticate;
        accountRecoveryIndicator.show(blacklistUnavailable ? getString(R.string.online_blacklist_session_expired)
                : AccountReauthCoordinator.statusText(this, accountId), false, action, () -> {
            if (!AccountReauthCoordinator.open(this)) openAccountSignIn();
        });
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
        showAccountNotice(key, getString(message), actionLabel, action);
    }

    private void showAccountNotice(@NonNull String key, @NonNull CharSequence message,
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
    public void onConfigurationChanged(@NonNull Configuration newConfig) {
        super.onConfigurationChanged(newConfig);
    }

    @Override
    public boolean onCreateOptionsMenu(Menu menu) {
        getMenuInflater().inflate(R.menu.main, menu);
        popularItemDispay(menu.findItem(R.id.by_popular));

        showLanguageIcon(menu.findItem(R.id.only_language));
        listGrid.bindMenu(menu.findItem(R.id.list_columns));

        menu.findItem(R.id.only_language).setVisible(modeType == ModeType.NORMAL);
        menu.findItem(R.id.filter_loaded_results).setVisible(modeType != ModeType.ID);
        menu.findItem(R.id.random_favorite).setVisible(modeType == ModeType.FAVORITE);
        menu.findItem(R.id.save_search_plan).setVisible(canSaveSearchPlan());
        menu.findItem(R.id.search).setVisible(modeType != ModeType.FAVORITE);
        menu.findItem(R.id.search).setTitle((modeType == ModeType.SEARCH || modeType == ModeType.TAG) && inspector != null
            ? R.string.context_edit_this_search : R.string.search);


        menu.findItem(R.id.tag_manager).setVisible(canEditTagPreference());
        if (modeType == ModeType.TAG) {
            menu.findItem(R.id.by_popular).setShowAsAction(MenuItem.SHOW_AS_ACTION_NEVER);
            menu.findItem(R.id.open_browser).setShowAsAction(MenuItem.SHOW_AS_ACTION_NEVER);
            menu.findItem(R.id.add_bookmark).setShowAsAction(MenuItem.SHOW_AS_ACTION_NEVER);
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
            if (modeType == ModeType.SEARCH && inspector != null) {
                i = SearchActivity.editorIntent(this, inspector.getSearchQuery(), inspector.copyPortableTags(),
                    inspector.getSearchRanges(), currentSortType(), inspector.hasCurrentAccountTagScope());
                String manualIdsExtra = getPackageName() + SearchActivity.MANUAL_TAG_IDS_EXTRA;
                i.putExtra(manualIdsExtra, inspector.getManualSearchTagIds());
                String localIdsExtra = getPackageName() + SearchActivity.LOCAL_RULE_IDS_EXTRA;
                i.putExtra(localIdsExtra, inspector.getLocalSearchRuleIds());
                SearchActivity.putExactTagMatching(i, getPackageName(), inspector.getExactTagMatching());
            } else if (modeType == ModeType.TAG && inspector != null && InspectorV3.isSiteQueryTag(browsedTag)) {
                startActivity(tagSearchEditorIntent(inspector));
                return true;
            } else {
                i = new Intent(this, SearchActivity.class);
            }
            i.putExtra(getPackageName() + SearchActivity.FOCUS_SEARCH_EXTRA, true);
            startActivity(i);
            return true;
        } else if (item.getItemId() == R.id.open_browser) {
            if (inspector != null) {
                i = new Intent(Intent.ACTION_VIEW, Uri.parse(inspector.getBrowserUrl()));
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
            if (canEditTagPreference() && !isFinishing() && !isDestroyed())
                TagActionMenu.editPreference(toolbar, browsedTag);
            return true;
        } else if (item.getItemId() == android.R.id.home && modeType != ModeType.NORMAL) {
            getOnBackPressedDispatcher().onBackPressed();
            return true;
        }
        return super.onOptionsItemSelected(item);
    }

    private Intent tagSearchEditorIntent(InspectorV3 request) {
        ArrayList<Tag> tags = request.copyPortableTags();
        Tag tag = browsedTag;
        boolean hasConflict = request.excludesTag(tag);
        if (!hasConflict) {
            tags.remove(tag);
            tags.add(0, new Tag(tag.getName(), tag.getCount(), tag.getId(), tag.getType(), TagStatus.ACCEPTED));
        }
        boolean useAccountRules = request.hasCurrentAccountTagScope() || !request.isAccountTagScopeCurrent()
            || (request == accountTagsPendingInspector && Login.wantsAccountTag());
        Intent editor = SearchActivity.editorIntent(this, request.getSearchQuery(), tags,
            request.getSearchRanges(), request.getSortType(), useAccountRules);
        editor.putExtra(getPackageName() + SearchActivity.EXACT_TAG_ID_EXTRA, tag.getId());
        SearchActivity.putExactTagMatching(editor, getPackageName(), request.getExactTagMatching());
        String manualIdsExtra = getPackageName() + SearchActivity.MANUAL_TAG_IDS_EXTRA;
        String localIdsExtra = getPackageName() + SearchActivity.LOCAL_RULE_IDS_EXTRA;
        editor.putExtra(manualIdsExtra, request.getManualSearchTagIds());
        editor.putExtra(localIdsExtra, request.getLocalSearchRuleIds());
        if (hasConflict) editor.putExtra(getPackageName() + SearchActivity.BROWSED_TAG_EXTRA, tag);
        else editor.putExtra(getPackageName() + SearchActivity.FOCUS_SEARCH_EXTRA, true);
        return editor;
    }

    private void saveSearchPlan() {
        if (!canSaveSearchPlan()) return;
        InspectorV3 portable = inspector.withoutAccountTags();
        ContentValues values = new ContentValues();
        SearchPlanStore.setPortableSearch(values, portable);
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
        InspectorV3 portable = inspector.withoutAccountTags();
        ApiRequestType type = portable.getRequestType();
        return type == ApiRequestType.BYSEARCH || type == ApiRequestType.BYTAG
            || (type == ApiRequestType.BYALL && portable.getSortType() != null
                && portable.getSortType() != SortType.RECENT_ALL_TIME);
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

    private boolean canEditTagPreference() {
        return modeType == ModeType.TAG && InspectorV3.isSiteQueryTag(browsedTag) && browsedTag.getId() > 0;
    }

    private void refreshTagRules() {
        if (modeType == ModeType.FAVORITE) {
            refreshFavoriteRules();
            return;
        }
        if (!usesDefaultBrowseFilters() || readingTagRules || inspector == null || blacklistLoadingInspector != null
            || (modeType == ModeType.TAG && !inspector.isAccountTagScopeCurrent())
            || isFinishing() || isDestroyed()
            || Login.isRestoringTagData()
            || !getLifecycle().getCurrentState().isAtLeast(androidx.lifecycle.Lifecycle.State.STARTED)) return;
        long revision = TagRuleEdits.revision();
        if (browseRuleRevision == revision) return;
        readingTagRules = true;
        InspectorV3 previous = inspector;
        SortType sort = previous.getSortType();
        Tag originalTag = modeType == ModeType.TAG ? browsedTag : null;
        long restore = Login.onlineTagsRestoreGeneration();
        TAG_RULE_READER.execute(() -> {
            InspectorV3 updated = null;
            Tag resolvedTag = originalTag;
            try {
                if (originalTag == null) {
                    updated = InspectorV3.searchInspector(this, null, null, 1, sort, null, resetDataset);
                } else {
                    resolvedTag = resolveBrowseTag(originalTag);
                    updated = InspectorV3.tagInspector(this, resolvedTag, 1, sort, resetDataset);
                }
            } catch (RuntimeException error) {
                LogUtility.w("Could not refresh local tag rules", error);
            }
            InspectorV3 result = updated;
            Tag resultTag = resolvedTag;
            runOnUiThread(() -> {
                readingTagRules = false;
                if (isFinishing() || isDestroyed()
                    || !getLifecycle().getCurrentState().isAtLeast(androidx.lifecycle.Lifecycle.State.STARTED)) return;
                if (Login.isRestoringTagData() || Login.onlineTagsRestoreGeneration() != restore
                    || TagRuleEdits.revision() != revision || inspector != previous) {
                    refreshTagRules();
                    return;
                }
                if (result != null) {
                    previous.cancelRequest();
                    inspector = result;
                    browseRuleRevision = revision;
                    if (resultTag != originalTag) {
                        browsedTag = resultTag;
                        setActivityTitle();
                    }
                    adapter.restartDataset(java.util.Collections.emptyList());
                    startInspector();
                }
            });
        });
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
            AccountReauthCoordinator.onAccountNeeded(this);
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
            if (adapter != null) adapter.resetStatuses();
            if (galleries.isEmpty() && (adapter == null || adapter.getItemCount() == 0))
                showContentState(R.string.no_entry_found, R.drawable.ic_search, null);
            else
                runOnUiThread(MainActivity.this::hideContentState);
        }

        @Override
        public void onCacheHit(List<GenericGallery> galleries, long syncedAt) {
            if (modeType == ModeType.FAVORITE) showingCachedFavoritePage = true;
            if (modeType != ModeType.FAVORITE) showingCachedBrowsePage = true;
            if (adapter != null) {
                adapter.resetStatuses();
                if (this == addDataset) {
                    if (cachedAppendPage == inspector.getPage())
                        adapter.replaceLastGalleries(cachedAppendCount, galleries);
                    else
                        adapter.addGalleries(galleries);
                } else {
                    adapter.restartDataset(galleries);
                }
            }
            updatePageSwitcher(galleries.isEmpty());
            if (galleries.isEmpty() && (adapter == null || adapter.getItemCount() == 0))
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
                renderAccountRecovery();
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
                    String time = LocalizedDateTime.formatDeadline(MainActivity.this,
                        System.currentTimeMillis() + wait);
                    failureMessage = getString(R.string.api_rate_limited_until, time);
                } else failureMessage = getString(R.string.api_rate_limited);
            }
            View.OnClickListener retry = v -> {
                inspector = inspector.cloneInspector(MainActivity.this, inspector.getResponse());
                startInspector();
            };
            if (modeType == ModeType.FAVORITE && showingCachedFavoritePage) {
                setCachedContentRefreshFailure(R.string.online_favorite_cache_refresh_failed, retry);
                if (adapter == null || adapter.getItemCount() == 0)
                    showContentState(R.string.online_favorite_cache_refresh_failed, R.drawable.ic_refresh, retry);
                else
                    hideError();
                return;
            }
            if (modeType != ModeType.FAVORITE && showingCachedBrowsePage) {
                String cachedFailure = e instanceof com.theskyc.nreader.api.ApiRateLimitException
                    ? failureMessage : getString(R.string.search_page_cache_refresh_failed);
                setCachedContentRefreshFailure(cachedFailure, retry);
                if (adapter == null || adapter.getItemCount() == 0)
                    showContentState(cachedFailure, R.drawable.ic_refresh, retry);
                else
                    hideError();
                return;
            }
            if (adapter == null || adapter.getItemCount() == 0)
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
