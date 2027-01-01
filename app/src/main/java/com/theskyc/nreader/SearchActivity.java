package com.theskyc.nreader;

import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.res.ColorStateList;
import android.database.sqlite.SQLiteException;
import android.icu.text.MeasureFormat;
import android.icu.util.Measure;
import android.icu.util.MeasureUnit;
import android.os.Bundle;
import android.text.Editable;
import android.text.SpannableString;
import android.text.Spanned;
import android.text.TextWatcher;
import android.text.TextUtils;
import android.text.style.ForegroundColorSpan;
import android.view.KeyEvent;
import android.view.LayoutInflater;
import android.view.Menu;
import android.view.MenuItem;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethodManager;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.Filter;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.activity.OnBackPressedCallback;
import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.widget.AppCompatAutoCompleteTextView;
import androidx.core.graphics.ColorUtils;
import androidx.core.view.ViewCompat;
import androidx.core.widget.NestedScrollView;
import androidx.core.widget.TextViewCompat;
import androidx.recyclerview.widget.DividerItemDecoration;
import androidx.recyclerview.widget.RecyclerView;

import com.theskyc.nreader.adapters.HistoryAdapter;
import com.theskyc.nreader.api.AccountSearchTags;
import com.theskyc.nreader.api.InspectorV3;
import com.theskyc.nreader.api.components.Ranges;
import com.theskyc.nreader.api.components.Tag;
import com.theskyc.nreader.api.components.TagSuggestion;
import com.theskyc.nreader.api.enums.Language;
import com.theskyc.nreader.api.enums.SpecialTagIds;
import com.theskyc.nreader.api.enums.SortType;
import com.theskyc.nreader.api.enums.TagStatus;
import com.theskyc.nreader.api.enums.TagType;
import com.theskyc.nreader.async.database.Queries;
import com.theskyc.nreader.async.database.BlockingRules;
import com.theskyc.nreader.async.database.SearchHistoryStore;
import com.theskyc.nreader.async.database.TagCatalog;
import com.theskyc.nreader.async.database.TagTranslationCatalog;
import com.theskyc.nreader.components.activities.GeneralActivity;
import com.theskyc.nreader.components.classes.SearchHistoryEntry;
import com.theskyc.nreader.components.feedback.FeedbackCenter;
import com.theskyc.nreader.components.feedback.FeedbackMessage;
import com.theskyc.nreader.components.widgets.ChipTag;
import com.theskyc.nreader.components.widgets.CustomLinearLayoutManager;
import com.theskyc.nreader.components.widgets.InlineSearchBar;
import com.theskyc.nreader.loginapi.LoadTags;
import com.theskyc.nreader.settings.DefaultDialogs;
import com.theskyc.nreader.settings.AuthStore;
import com.theskyc.nreader.settings.Global;
import com.theskyc.nreader.settings.Login;
import com.theskyc.nreader.settings.SearchRecommendations;
import com.theskyc.nreader.settings.TagLanguage;
import com.theskyc.nreader.ui.TagLabel;
import com.theskyc.nreader.utility.LocalizedDateTime;
import com.theskyc.nreader.utility.LogUtility;
import com.theskyc.nreader.utility.Utility;
import com.google.android.material.chip.Chip;
import com.google.android.material.chip.ChipGroup;
import com.google.android.material.color.MaterialColors;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.google.android.material.materialswitch.MaterialSwitch;
import com.google.android.material.slider.Slider;
import com.google.android.material.textfield.TextInputLayout;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

public class SearchActivity extends GeneralActivity {
    private static final TagType[] CANDIDATE_TYPES = {
        TagType.TAG, TagType.ARTIST, TagType.CHARACTER, TagType.PARODY, TagType.GROUP
    };
    private static final String HIDDEN_CANDIDATES = "hidden_candidates";
    private static final ConcurrentHashMap<CandidateCacheKey, CandidateSnapshot> CANDIDATE_CACHE =
        new ConcurrentHashMap<>();
    private static final Object CANDIDATE_CACHE_LOCK = new Object();
    private static long candidateCacheGeneration;

    private static final class CandidateCacheKey {
        private final TagType type;
        private final int limit;
        private final Locale locale;

        private CandidateCacheKey(TagType type, int limit, Locale locale) {
            this.type = type;
            this.limit = limit;
            this.locale = locale;
        }

        @Override
        public boolean equals(Object other) {
            if (this == other) return true;
            if (!(other instanceof CandidateCacheKey)) return false;
            CandidateCacheKey key = (CandidateCacheKey) other;
            return limit == key.limit && type.equals(key.type) && locale.equals(key.locale);
        }

        @Override
        public int hashCode() {
            return Objects.hash(type, limit, locale);
        }
    }

    private static final class CandidateSnapshot {
        private final List<Tag> candidates;
        private final Map<Integer, String> displayNames;

        private CandidateSnapshot(List<Tag> candidates, Map<Integer, String> displayNames) {
            this.candidates = copyTags(candidates);
            this.displayNames = Collections.unmodifiableMap(new HashMap<>(displayNames));
        }

        private List<Tag> copyCandidates() {
            return copyTags(candidates);
        }

        private static List<Tag> copyTags(List<Tag> tags) {
            ArrayList<Tag> copies = new ArrayList<>(tags.size());
            for (Tag tag : tags) {
                copies.add(new Tag(tag.getName(), tag.getCount(), tag.getId(), tag.getType(), tag.getStatus()));
            }
            return copies;
        }
    }

    @Override protected int getBlackThemeStyle() {
        return R.style.AppTheme_Material3_Black;
    }

    static final String SEARCH_SUBMITTED_EXTRA = ".SEARCH_SUBMITTED";
    static final String ACCOUNT_TAGS_EXTRA = ".SEARCH_ACCOUNT_TAGS";
    static final String ACCOUNT_TAGS_EXPECTED_EXTRA = ".SEARCH_ACCOUNT_TAGS_EXPECTED";
    static final String INITIAL_QUERY_EXTRA = ".SEARCH_INITIAL_QUERY";
    static final String FOCUS_SEARCH_EXTRA = ".SEARCH_FOCUS";
    static final String BROWSED_TAG_EXTRA = ".SEARCH_BROWSED_TAG";
    static final String EXACT_TAG_ID_EXTRA = ".SEARCH_EXACT_TAG_ID";
    private static final String EXACT_TAG_MATCHING_EXTRA = ".SEARCH_EXACT_TAG_MATCHING";
    static final String INITIAL_TAGS_EXTRA = ".SEARCH_INITIAL_TAGS";
    static final String SORT_EXTRA = ".SEARCH_SORT";
    static final String MANUAL_TAG_IDS_EXTRA = ".SEARCH_MANUAL_TAG_IDS";
    static final String LOCAL_RULE_IDS_EXTRA = ".SEARCH_LOCAL_RULE_IDS";
    private static final String EDIT_SEARCH_EXTRA = ".SEARCH_EDIT";
    private static final String USE_ACCOUNT_RULES_EXTRA = ".SEARCH_USE_ACCOUNT_RULES";
    private static final String STATE_SEARCH_VIEW_EXPANDED = "search.viewExpanded";
    private static final String STATE_EXPANDED_GROUPS = "search.expandedGroups";
    private static final String STATE_EXACT_TAG_ID = "search.exactTagId";
    private static final String STATE_EXACT_TAG_MATCHING = "search.exactTagMatching";
    private static final String STATE_EXACT_TAG_HELP = "search.exactTagHelpExpanded";
    private Ranges ranges = new Ranges();
    private final ArrayList<ChipTag> tags = new ArrayList<>();
    private final Set<ChipTag> selectedTagOrder = new LinkedHashSet<>();
    private int exactTagId;
    private boolean exactTagMatching;
    private boolean exactTagHelpExpanded;
    private final ArrayList<ChipTag> onlineChips = new ArrayList<>();
    private final ArrayList<ChipTag> onlineMergedChips = new ArrayList<>();
    private final Set<Integer> onlineRuleIds = new HashSet<>();
    private final Map<ChipTag, Integer> candidateRanks = new HashMap<>();
    private final Map<ChipTag, Tag> customCandidates = new HashMap<>();
    private SearchRecommendations recommendations;
    @Nullable private TextView customRecommendationCount;
    private final Map<TagType, Integer> requestedCandidateLimits = new HashMap<>();
    private final Map<TagType, Integer> loadedCandidateLimits = new HashMap<>();
    private final Map<CandidateCacheKey, CandidateRequest> candidateRequests = new HashMap<>();
    private final Set<ChipTag> localRuleChips = new HashSet<>();
    private final Set<Integer> localExclusionIds = new HashSet<>();
    private final Set<String> hiddenCandidates = new HashSet<>();
    private final Set<Integer> manualTagDecisions = new HashSet<>();
    private String onlineChipsIdentity;
    private long onlineChipsRevision = -1;
    private String onlineTagsLoadingIdentity;
    private long onlineTagsLoadGeneration;
    private long onlineTagsIdentityGeneration = -1;
    private final Runnable authObserver = () -> runOnUiThread(this::synchronizeOnlineSearchTags);
    private ChipGroup[] groups;
    private TextView[] groupHeaders;
    private InlineSearchBar searchBar;
    private boolean restoreSearchExpanded;
    private HistoryAdapter adapter;
    private int historyReplayGeneration;
    private boolean advanced = false;
    private Ranges.TimeUnit temporaryUnit;
    private InputMethodManager inputMethodManager;
    private TagEntryDialog tagEntry;
    private final ExecutorService tagLoader = Executors.newSingleThreadExecutor();
    private long tagLabelGeneration;
    private boolean restoredDraft;
    private int restoredScrollY;
    private boolean groupsPopulated;
    private boolean filtersVisible;
    private int activeFilterCount;
    private boolean showAllSelected;
    private boolean rulesExpanded;
    private boolean useAccountRules;
    private SortType sortType;
    private TagType candidateType = TagType.TAG;
    private int candidateLimit;

    private static final class CandidateRequest {
        private final long generation;
        private final Future<CandidateSnapshot> future;

        private CandidateRequest(long generation, Future<CandidateSnapshot> future) {
            this.generation = generation;
            this.future = future;
        }
    }

    public static Intent editorIntent(Context context, String query, ArrayList<Tag> tags,
                                      @Nullable Ranges ranges, SortType sort, boolean useAccountRules) {
        String prefix = context.getPackageName();
        return new Intent(context, SearchActivity.class)
            .putExtra(prefix + EDIT_SEARCH_EXTRA, true)
            .putExtra(prefix + INITIAL_QUERY_EXTRA, query)
            .putParcelableArrayListExtra(prefix + INITIAL_TAGS_EXTRA, tags)
            .putExtra(prefix + ".RANGES", ranges)
            .putExtra(prefix + SORT_EXTRA, sort.getUrlAddition())
            .putExtra(prefix + USE_ACCOUNT_RULES_EXTRA, useAccountRules);
    }

    public static Intent historyEditorIntent(Context context, SearchHistoryEntry entry) {
        String prefix = context.getPackageName();
        Intent intent = editorIntent(context, entry.getQuery(), entry.getTags(), entry.getRanges(),
            SortType.findFromAddition(entry.getSort()), entry.usesAccountRules());
        intent.putExtra(prefix + MANUAL_TAG_IDS_EXTRA, entry.getManualTagIds());
        intent.putExtra(prefix + LOCAL_RULE_IDS_EXTRA, entry.getLocalRuleIds());
        intent.putExtra(prefix + EXACT_TAG_ID_EXTRA, entry.getExactTagId());
        putExactTagMatching(intent, prefix, entry.getExactTagMatching());
        intent.putExtra(prefix + FOCUS_SEARCH_EXTRA, true);
        return intent;
    }

    static void putExactTagMatching(Intent intent, String prefix, @Nullable Boolean matching) {
        if (matching != null) intent.putExtra(prefix + EXACT_TAG_MATCHING_EXTRA, matching.booleanValue());
    }

    @Nullable
    static Boolean getExactTagMatching(Intent intent, String prefix) {
        String extra = prefix + EXACT_TAG_MATCHING_EXTRA;
        return intent.hasExtra(extra) ? intent.getBooleanExtra(extra, false) : null;
    }

    public void replayHistory(SearchHistoryEntry entry) {
        if (isFinishing() || !validateSearchRanges(entry.getRanges())) return;
        int generation = ++historyReplayGeneration;
        Login.OnlineTagScope scope = entry.usesAccountRules() ? Login.currentOnlineTagScope() : null;
        if (scope == null) {
            if (entry.usesAccountRules() && Login.wantsAccountTag()) {
                showAccountRulesUnavailable(() -> launchHistorySearch(entry, null, Collections.emptyList()));
            } else {
                launchHistorySearch(entry, null, Collections.emptyList());
            }
            return;
        }
        tagLoader.execute(() -> {
            List<Tag> automatic = readHistoryAccountTags(entry);
            runOnUiThread(() -> {
                if (generation != historyReplayGeneration || isFinishing() || isDestroyed()) return;
                if (automatic == null || !scope.isCurrent()) {
                    showAccountRulesUnavailable(() -> launchHistorySearch(entry, null, Collections.emptyList()));
                } else {
                    launchHistorySearch(entry, scope, automatic);
                }
            });
        });
    }

    @Nullable
    private List<Tag> readHistoryAccountTags(SearchHistoryEntry entry) {
        int[] manualIds = entry.getManualTagIds();
        Set<Tag> selected = new HashSet<>(entry.getTags());
        try {
            List<Tag> automatic = new ArrayList<>(BlockingRules.accountQueryRules(Queries.TagTable.getAllOnlineBlacklisted()));
            automatic.removeIf(tag -> Arrays.binarySearch(manualIds, tag.getId()) >= 0 || selected.contains(tag));
            return automatic;
        } catch (SQLiteException error) {
            LogUtility.w("Unable to load account rules for search history", error);
            return null;
        }
    }

    private void launchHistorySearch(SearchHistoryEntry saved, @Nullable Login.OnlineTagScope scope,
                                     List<Tag> automatic) {
        SearchHistoryEntry submitted = new SearchHistoryEntry(saved.getId(), saved.getQuery().trim(),
            saved.getTags(), saved.getRanges(), SortType.findFromAddition(saved.getSort()).getUrlAddition(),
            saved.usesAccountRules(), !automatic.isEmpty(),
            saved.getManualTagIds(), saved.getLocalRuleIds(), saved.getExactTagId(), saved.getExactTagMatching(),
            System.currentTimeMillis());
        if (Global.isKeepHistory()) {
            SearchHistoryStore.record(submitted);
            adapter.refresh();
        }
        // A saved search supplies its own filters, even when the selection is empty.
        launchSearch(submitted, true, scope, automatic);
    }

    public void setQuery(String str, boolean submit) {
        runOnUiThread(() -> {
            setSearchText(str);
            if (submit) {
                submitSearchFromQuery(str);
            } else {
                searchBar.show();
                searchBar.getEditText().setSelection(searchBar.getEditText().length());
            }
        });
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        //Global.initActivity(this);
        setContentView(R.layout.activity_search);
        String prefix = getPackageName();
        getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
        recommendations = new SearchRecommendations(getPreferences(MODE_PRIVATE));
        loadHiddenCandidates(getPreferences(MODE_PRIVATE));
        candidateLimit = Global.getSearchSuggestionLimit(this);
        useAccountRules = getIntent().getBooleanExtra(prefix + USE_ACCOUNT_RULES_EXTRA, true);
        boolean editingSearch = getIntent().getBooleanExtra(prefix + EDIT_SEARCH_EXTRA, false);
        exactTagId = savedInstanceState == null ? getIntent().getIntExtra(prefix + EXACT_TAG_ID_EXTRA, 0)
            : savedInstanceState.getInt(STATE_EXACT_TAG_ID);
        Boolean initialMatching = getExactTagMatching(getIntent(), prefix);
        exactTagMatching = initialMatching == null ? exactTagId > 0 || Global.isExactTagMatch() : initialMatching;
        if (savedInstanceState != null) {
            exactTagMatching = savedInstanceState.getBoolean(STATE_EXACT_TAG_MATCHING, exactTagMatching);
            exactTagHelpExpanded = savedInstanceState.getBoolean(STATE_EXACT_TAG_HELP);
        }
        boolean pagesExpanded = savedInstanceState != null && savedInstanceState.getBoolean("search.pagesExpanded");
        boolean uploadsExpanded = savedInstanceState != null && savedInstanceState.getBoolean("search.uploadsExpanded");
        sortType = editingSearch
            ? SortType.findFromAddition(getIntent().getStringExtra(prefix + SORT_EXTRA)) : Global.getSortType();
        restoreSearchExpanded = savedInstanceState != null
            ? savedInstanceState.getBoolean(STATE_SEARCH_VIEW_EXPANDED, false)
            : getIntent().getBooleanExtra(getPackageName() + FOCUS_SEARCH_EXTRA, false);
        ArrayList<Tag> restoredTags;
        int[] restoredLocalRuleIds;
        boolean[] restoredExpandedGroups = null;
        if (savedInstanceState != null) {
            Ranges savedRanges = savedInstanceState.getParcelable("search.ranges");
            if (savedRanges != null) ranges = savedRanges;
            restoredTags = savedInstanceState.getParcelableArrayList("search.tags");
            restoredLocalRuleIds = savedInstanceState.getIntArray("search.localRuleIds");
            restoredExpandedGroups = savedInstanceState.getBooleanArray(STATE_EXPANDED_GROUPS);
            restoredScrollY = savedInstanceState.getInt("search.scroll");
            filtersVisible = savedInstanceState.getBoolean("search.filtersVisible");
            showAllSelected = savedInstanceState.getBoolean("search.showAllSelected");
            advanced = savedInstanceState.getBoolean("search.advanced");
            rulesExpanded = savedInstanceState.getBoolean("search.rulesExpanded");
            candidateType = TagType.typeByName(savedInstanceState.getString("search.candidateType", "tag"));
            sortType = SortType.findFromAddition(savedInstanceState.getString("search.sort"));
            int[] manualIds = savedInstanceState.getIntArray("search.manualIds");
            if (manualIds != null) for (int id : manualIds) manualTagDecisions.add(id);
        } else {
            restoredTags = getIntent().getParcelableArrayListExtra(prefix + INITIAL_TAGS_EXTRA);
            restoredLocalRuleIds = getIntent().getIntArrayExtra(prefix + LOCAL_RULE_IDS_EXTRA);
            int[] manualIds = getIntent().getIntArrayExtra(prefix + MANUAL_TAG_IDS_EXTRA);
            if (manualIds != null) for (int id : manualIds) manualTagDecisions.add(id);
            Ranges initialRanges = getIntent().getParcelableExtra(prefix + ".RANGES");
            if (initialRanges != null) ranges = initialRanges;
            filtersVisible = editingSearch;
            advanced = editingSearch;
        }
        restoredDraft = restoredTags != null;
        //init toolbar
        searchBar = findViewById(R.id.toolbar);
        setSupportActionBar(searchBar);
        assert getSupportActionBar() != null;
        getSupportActionBar().setDisplayHomeAsUpEnabled(true);
        getSupportActionBar().setDisplayShowTitleEnabled(false);
        searchBar.setBackAction(getOnBackPressedDispatcher()::onBackPressed);

        inputMethodManager = (InputMethodManager) getSystemService(Context.INPUT_METHOD_SERVICE);

        //find IDs
        searchBar.getEditText().setHint(getString(R.string.search_keyword_hint));
        searchBar.getEditText().setImeOptions(EditorInfo.IME_ACTION_SEARCH);
        getOnBackPressedDispatcher().addCallback(this, new OnBackPressedCallback(true) {
            @Override public void handleOnBackPressed() {
                if (searchBar.isEditing()) searchBar.hide();
                else {
                    setEnabled(false);
                    getOnBackPressedDispatcher().onBackPressed();
                }
            }
        });
        if (savedInstanceState != null)
            setSearchText(savedInstanceState.getString("search.query", ""));
        else {
            String initialQuery = getIntent().getStringExtra(getPackageName() + INITIAL_QUERY_EXTRA);
            if (initialQuery != null) {
                setSearchText(initialQuery);
                searchBar.getEditText().setSelection(searchBar.getEditText().length());
            }
        }
        RecyclerView recyclerView = findViewById(R.id.recycler);
        findViewById(R.id.search_submit).setEnabled(false);
        findViewById(R.id.search_clear_filters).setEnabled(restoredDraft);
        findViewById(R.id.search_submit).setOnClickListener(view -> {
            advanced = true;
            submitSearch(searchBar.getQuery().toString().trim(), false);
        });
        findViewById(R.id.search_selected_more).setOnClickListener(view -> {
            showAllSelected = !showAllSelected;
            updateFilterSummary();
        });
        bindExactTagOptions();
        findViewById(R.id.tag_add).setEnabled(false);
        findViewById(R.id.tag_add).setOnClickListener(view -> loadTag(null));
        findViewById(R.id.search_add_recommendation).setEnabled(false);
        findViewById(R.id.search_add_recommendation).setOnClickListener(view -> {
            if (tagEntry == null) tagEntry = new TagEntryDialog(candidateType, true);
        });
        fitRecommendationHeader();
        findViewById(R.id.search_manage_candidates).setOnClickListener(view -> showCandidateSettings());
        findViewById(R.id.search_account_filters).setOnClickListener(view -> {
            rulesExpanded = !rulesExpanded;
            updateFilterSummary();
        });
        findViewById(R.id.search_sort).setOnClickListener(view -> showSortOptions());
        findViewById(R.id.search_clear_filters).setOnClickListener(view ->
            new MaterialAlertDialogBuilder(this)
                .setTitle(R.string.search_clear_filters)
                .setMessage(R.string.search_clear_filters_message)
                .setPositiveButton(R.string.search_clear_filters, (dialog, which) -> clearSearchFilters())
                .setNegativeButton(R.string.cancel, null)
                .show());

        groups = new ChipGroup[]{
            null,
            findViewById(R.id.parody_group),
            findViewById(R.id.character_group),
            findViewById(R.id.tag_group),
            findViewById(R.id.artist_group),
            findViewById(R.id.group_group),
            findViewById(R.id.language_group),
            findViewById(R.id.category_group),
        };
        groupHeaders = new TextView[]{
            null,
            findViewById(R.id.parody_header),
            findViewById(R.id.character_header),
            findViewById(R.id.tag_header),
            findViewById(R.id.artist_header),
            findViewById(R.id.group_header),
            findViewById(R.id.language_header),
            findViewById(R.id.category_header),
        };
        for (TagType type : TagType.values) {
            if (type == TagType.UNKNOWN) continue;
            ChipGroup group = getGroup(type);
            boolean expanded = restoredExpandedGroups != null
                && restoredExpandedGroups.length == groups.length && restoredExpandedGroups[type.getId()];
            group.setVisibility(expanded ? View.VISIBLE : View.GONE);
            TextView header = groupHeaders[type.getId()];
            header.setOnClickListener(view -> {
                if (header instanceof Chip) {
                    candidateType = type;
                    updateCandidateVisibility();
                    loadCandidates(type);
                } else {
                    toggleSection(header, group);
                }
            });
        }
        bindRangeToggle(R.id.search_pages_toggle, R.id.page_range, pagesExpanded);
        bindRangeToggle(R.id.search_upload_toggle, R.id.upload_range, uploadsExpanded);
        restoreDraftTags(restoredTags, restoredLocalRuleIds);
        bindCustomRecommendations();
        updateFilterSummary();
        applyFilterVisibility();
        initRanges();
        adapter = new HistoryAdapter(this);
        //init recyclerview
        recyclerView.setLayoutManager(new CustomLinearLayoutManager(this));
        recyclerView.setAdapter(adapter);
        recyclerView.addItemDecoration(new DividerItemDecoration(this, DividerItemDecoration.VERTICAL));


        searchBar.getEditText().setOnEditorActionListener((textView, actionId, event) -> {
            if (event != null && event.getKeyCode() == KeyEvent.KEYCODE_ENTER) {
                if (event.getAction() == KeyEvent.ACTION_DOWN && event.getRepeatCount() == 0) {
                    submitSearchFromQuery(textView.getText());
                }
                return true;
            }
            if (actionId == EditorInfo.IME_ACTION_SEARCH || actionId == EditorInfo.IME_ACTION_DONE) {
                submitSearchFromQuery(textView.getText());
                return true;
            }
            return false;
        });

        populateGroup();
        TagTranslationCatalog.changes().observe(this, ignored -> {
            clearCandidateCache();
            for (CandidateRequest request : candidateRequests.values()) request.future.cancel(true);
            candidateRequests.clear();
            requestedCandidateLimits.clear();
            if (tagEntry != null) tagEntry.refreshSuggestions();
            refreshTagLabels();
            adapter.refresh();
            scheduleCandidatePreload();
        });
        AuthStore.observeIdentityChanges(authObserver);
        Login.observeOnlineTags(authObserver);
        synchronizeOnlineSearchTags();
        if (useAccountRules && Login.wantsAccountTag() && !Login.hasCurrentOnlineTags()) loadOnlineSearchTags();
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (restoreSearchExpanded) {
            searchBar.show();
            restoreSearchExpanded = false;
        }
        loadHiddenCandidates(getPreferences(MODE_PRIVATE));
        candidateLimit = Global.getSearchSuggestionLimit(this);
        bindCustomRecommendations();
        updateCandidateVisibility();
        if (groupsPopulated) {
            loadCandidates(candidateType);
            resolveCustomRecommendations();
        }
    }

    @Override
    protected void onPause() {
        historyReplayGeneration++;
        super.onPause();
    }

    private void setSearchText(String query) {
        searchBar.setQuery(query);
    }

    private void submitSearchFromQuery(CharSequence query) {
        if (isResolvingTagEntry()) return;
        String normalized = query.toString().trim();
        if (normalized.isEmpty() && !advanced && !filtersVisible) return;
        submitSearch(normalized, false);
    }

    @Override
    protected void onSaveInstanceState(@NonNull Bundle outState) {
        super.onSaveInstanceState(outState);
        outState.putParcelable("search.ranges", ranges);
        outState.putBoolean("search.advanced", advanced);
        outState.putBoolean("search.filtersVisible", filtersVisible);
        outState.putBoolean(STATE_SEARCH_VIEW_EXPANDED, restoreSearchExpanded || searchBar.isEditing());
        outState.putBoolean("search.showAllSelected", showAllSelected);
        outState.putBoolean("search.rulesExpanded", rulesExpanded);
        outState.putBoolean("search.pagesExpanded", findViewById(R.id.page_range).getVisibility() == View.VISIBLE);
        outState.putBoolean("search.uploadsExpanded", findViewById(R.id.upload_range).getVisibility() == View.VISIBLE);
        outState.putString("search.candidateType", candidateType.getSingle());
        outState.putString("search.sort", sortType.getUrlAddition());
        outState.putString("search.query", searchBar.getQuery().toString());
        outState.putInt(STATE_EXACT_TAG_ID, exactTagId);
        outState.putBoolean(STATE_EXACT_TAG_MATCHING, exactTagMatching);
        outState.putBoolean(STATE_EXACT_TAG_HELP, exactTagHelpExpanded);
        int[] manualIds = new int[manualTagDecisions.size()];
        int index = 0;
        for (int id : manualTagDecisions) manualIds[index++] = id;
        outState.putIntArray("search.manualIds", manualIds);
        if (groupsPopulated || restoredDraft) {
            outState.putParcelableArrayList("search.tags", captureSearchTags());
            outState.putIntArray("search.localRuleIds",
                localRuleChips.stream().mapToInt(chip -> chip.getTag().getId()).toArray());
        }
        boolean[] expanded = new boolean[groups.length];
        for (int i = 1; i < groups.length; i++) expanded[i] = groups[i].getVisibility() == View.VISIBLE;
        outState.putBooleanArray(STATE_EXPANDED_GROUPS, expanded);
        outState.putInt("search.scroll", groupsPopulated
            ? ((NestedScrollView) findViewById(R.id.groups)).getScrollY() : restoredScrollY);
    }

    static boolean onlineTagsReady(String appliedIdentity, long appliedRevision,
                                   String currentIdentity, long currentRevision) {
        return currentIdentity != null && currentRevision >= 0 && currentRevision == appliedRevision
            && currentIdentity.equals(appliedIdentity);
    }

    private void submitSearch(String query, boolean withoutOnlineTags) {
        if (isResolvingTagEntry() || (!groupsPopulated && (advanced || filtersVisible))) return;
        if ((advanced || filtersVisible || withoutOnlineTags)
            && !validateSearchRanges(ranges)) return;
        removeStaleOnlineTags();
        Login.OnlineTagScope scope = withoutOnlineTags || !useAccountRules ? null
            : Login.currentOnlineTagScope(onlineChipsIdentity, onlineChipsRevision);
        if (useAccountRules && !withoutOnlineTags && scope == null && Login.wantsAccountTag()) {
            showAccountRulesUnavailable(() -> submitSearch(query, true));
            return;
        }
        boolean useAdvanced = withoutOnlineTags || advanced || filtersVisible || (scope != null
            && (!onlineChips.isEmpty() || !onlineMergedChips.isEmpty()));
        ArrayList<Tag> historyTags = useAdvanced ? captureSearchTags() : new ArrayList<>();
        ArrayList<Tag> automatic = new ArrayList<>();
        if (scope != null) {
            for (ChipTag chip : tags) {
                Tag tag = chip.getTag();
                if (tag.getStatus() == TagStatus.AVOIDED && (onlineChips.contains(chip)
                    || onlineMergedChips.contains(chip)
                    || (localRuleChips.contains(chip) && onlineRuleIds.contains(tag.getId())))) {
                    automatic.add(tag);
                }
            }
        }
        boolean changedSort = !Objects.equals(sortType.getUrlAddition(), Global.getSortType().getUrlAddition());
        boolean activeAccountRules = !automatic.isEmpty();
        boolean hasExactConditions = useAdvanced && tags.stream().anyMatch(this::isExactTagCondition);
        int includedExactId = exactTagMatching && exactTagId > 0 && historyTags.stream()
            .anyMatch(tag -> tag.getId() == exactTagId && tag.getStatus() == TagStatus.ACCEPTED) ? exactTagId : 0;
        SearchHistoryEntry entry = new SearchHistoryEntry(0, query, historyTags, ranges,
            sortType.getUrlAddition(), useAccountRules, activeAccountRules,
            manualTagDecisions.stream().mapToInt(Integer::intValue).toArray(),
            localRuleChips.stream().mapToInt(chip -> chip.getTag().getId()).toArray(),
            includedExactId, hasExactConditions ? exactTagMatching : null, System.currentTimeMillis());
        if (Global.isKeepHistory() && (!query.isEmpty() || !historyTags.isEmpty() || !ranges.isDefault() || changedSort
            || activeAccountRules || withoutOnlineTags)) {
            SearchHistoryStore.record(entry);
            adapter.refresh();
        }
        launchSearch(entry, useAdvanced, scope, automatic);
        finish();
    }

    private boolean validateSearchRanges(Ranges searchRanges) {
        if (!searchRanges.hasConflictingPageBounds() && !searchRanges.hasConflictingUploadBounds()) return true;
        new MaterialAlertDialogBuilder(this)
            .setMessage(searchRanges.hasConflictingPageBounds()
                ? R.string.search_page_range_conflict : R.string.search_upload_range_conflict)
            .setPositiveButton(R.string.ok, null).show();
        return false;
    }

    private void showAccountRulesUnavailable(Runnable searchWithoutOnlineTags) {
        new MaterialAlertDialogBuilder(this)
            .setMessage(R.string.online_blacklist_search_unavailable)
            .setPositiveButton(R.string.online_blacklist_refresh, (dialog, which) -> loadOnlineSearchTags())
            .setNegativeButton(R.string.online_blacklist_search_without, (dialog, which) -> searchWithoutOnlineTags.run())
            .setNeutralButton(R.string.cancel, null).show();
    }

    private void launchSearch(SearchHistoryEntry entry, boolean useAdvanced, @Nullable Login.OnlineTagScope scope,
                              List<Tag> automatic) {
        String prefix = getPackageName();
        Intent intent = new Intent(this, MainActivity.class);
        intent.putExtra(prefix + ".SEARCHMODE", true);
        intent.putExtra(prefix + SEARCH_SUBMITTED_EXTRA, true);
        intent.putExtra(prefix + ".QUERY", entry.getQuery());
        intent.putExtra(prefix + SORT_EXTRA, SortType.findFromAddition(entry.getSort()).getUrlAddition());
        intent.putExtra(prefix + MANUAL_TAG_IDS_EXTRA, entry.getManualTagIds());
        intent.putExtra(prefix + LOCAL_RULE_IDS_EXTRA, entry.getLocalRuleIds());
        intent.putExtra(prefix + EXACT_TAG_ID_EXTRA, entry.getExactTagId());
        putExactTagMatching(intent, prefix, entry.getExactTagMatching());
        intent.putExtra(prefix + ".ADVANCED", useAdvanced);
        if (useAdvanced) {
            intent.putParcelableArrayListExtra(prefix + ".TAGS", entry.getTags());
            intent.putExtra(prefix + ".RANGES", entry.getRanges());
        }
        if (scope != null) {
            intent.putExtra(prefix + ACCOUNT_TAGS_EXPECTED_EXTRA, true);
            Bundle account = new Bundle();
            account.putBinder(prefix + ACCOUNT_TAGS_EXTRA, new AccountSearchTags(scope, automatic));
            intent.putExtras(account);
        }
        startActivity(intent);
    }

    private void loadOnlineSearchTags() {
        long identityGeneration = AuthStore.identityGeneration();
        if (identityGeneration < 0) return;
        String requestedIdentity = AuthStore.activeIdentity(this);
        if (identityGeneration != AuthStore.identityGeneration()) return;
        if (requestedIdentity == null) {
            FeedbackCenter.show(this, new FeedbackMessage(getString(R.string.online_blacklist_sign_in_required),
                FeedbackMessage.Category.WARNING, FeedbackMessage.Priority.NORMAL,
                "search-tags-sign-in", 7000, false, getString(R.string.account_title),
                activity -> activity.startActivity(new Intent(activity, AccountLoginActivity.class))));
            return;
        }
        if (identityGeneration == onlineTagsIdentityGeneration
            && Objects.equals(requestedIdentity, onlineTagsLoadingIdentity)) return;
        if (onlineTagsIdentityGeneration >= 0 && onlineTagsIdentityGeneration != identityGeneration) {
            FeedbackCenter.cancel(this, "search-tags-load");
        }
        onlineTagsLoadingIdentity = requestedIdentity;
        onlineTagsIdentityGeneration = identityGeneration;
        long generation = ++onlineTagsLoadGeneration;
        new LoadTags(this, (successful, rateLimit) -> {
            runOnUiThread(() -> onOnlineTagsLoaded(requestedIdentity, generation, identityGeneration, successful, rateLimit));
        }).start();
    }

    private void onOnlineTagsLoaded(String requestedIdentity, long generation, long identityGeneration,
                                    boolean successful,
                                    @Nullable com.theskyc.nreader.api.ApiRateLimitException rateLimit) {
        if (generation != onlineTagsLoadGeneration || !Objects.equals(requestedIdentity, onlineTagsLoadingIdentity)) return;
        onlineTagsLoadingIdentity = null;
        if (!successful && !isFinishing() && !isDestroyed() && Login.wantsAccountTag()
            && identityGeneration == AuthStore.identityGeneration()
            && Objects.equals(requestedIdentity, AuthStore.activeIdentity(this))) {
            FeedbackCenter.show(this, new FeedbackMessage(rateLimitMessage(rateLimit),
                FeedbackMessage.Category.ERROR, FeedbackMessage.Priority.ROUTINE,
                "search-tags-load", 4000, false, null, null));
        }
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

    private void synchronizeOnlineSearchTags() {
        if (onlineTagsIdentityGeneration >= 0 && onlineTagsIdentityGeneration != AuthStore.identityGeneration()) {
            FeedbackCenter.cancel(this, "search-tags-load");
        }
        if (!useAccountRules || isFinishing() || isDestroyed() || !groupsPopulated) return;
        removeStaleOnlineTags();
        String identity = Login.currentOnlineTagsIdentity();
        long revision = Login.currentOnlineTagsRevision();
        if (!Login.useAccountTag() || identity == null || revision < 0
            || onlineTagsReady(onlineChipsIdentity, onlineChipsRevision, identity, revision)) return;
        try {
            tagLoader.execute(() -> {
                List<Tag> online = BlockingRules.accountQueryRules(Queries.TagTable.getAllOnlineBlacklisted());
                runOnUiThread(() -> addOnlineSearchTags(identity, revision, online));
            });
        } catch (java.util.concurrent.RejectedExecutionException ignored) {
            // The activity was destroyed before the result was delivered.
        }
    }

    private void addOnlineSearchTags(String identity, long revision, List<Tag> online) {
        if (isFinishing() || isDestroyed() || !Login.useAccountTag()
            || !identity.equals(Login.currentOnlineTagsIdentity())
            || revision != Login.currentOnlineTagsRevision()) return;
        if (onlineTagsReady(onlineChipsIdentity, onlineChipsRevision, identity, revision)) return;
        removeStaleOnlineTags();
        onlineChipsIdentity = identity;
        onlineChipsRevision = revision;
        for (Tag tag : online) {
            onlineRuleIds.add(tag.getId());
            if (manualTagDecisions.contains(tag.getId())) continue;
            ChipTag existing = findTagChip(tag);
            if (existing != null) {
                if (existing.getTag().getStatus() == TagStatus.DEFAULT) {
                    existing.changeStatus(TagStatus.AVOIDED);
                    onlineMergedChips.add(existing);
                }
                continue;
            }
            onlineChips.add(addChipTag(tag, true));
        }
        updateFilterSummary();
        refreshTagLabels();
    }

    private void createPageBuilder(int title, int min, int max, int actual, DefaultDialogs.DialogResults results) {
        min = Math.max(1, min);
        actual = Math.max(actual, min);
        DefaultDialogs.pageChangerDialog(new DefaultDialogs.Builder(this)
            .setTitle(title)
            .setMax(max)
            .setMin(min)
            .setDrawable(R.drawable.ic_search)
            .setActual(actual)
            .setYesbtn(R.string.ok)
            .setNobtn(R.string.cancel)
            .setMaybebtn(R.string.reset)
            .setDialogs(results));
    }

    private void initRanges() {
        LinearLayout pageRangeLayout = findViewById(R.id.page_range);
        LinearLayout uploadRangeLayout = findViewById(R.id.upload_range);
        ((TextView) pageRangeLayout.findViewById(R.id.title)).setText(R.string.page_range);
        ((TextView) uploadRangeLayout.findViewById(R.id.title)).setText(R.string.upload_time);
        ((TextView) pageRangeLayout.findViewById(R.id.from_label)).setText(R.string.search_range_min_pages);
        ((TextView) pageRangeLayout.findViewById(R.id.to_label)).setText(R.string.search_range_max_pages);
        ((TextView) pageRangeLayout.findViewById(R.id.range_error)).setText(R.string.search_page_range_conflict);
        ((TextView) uploadRangeLayout.findViewById(R.id.from_label)).setText(R.string.search_range_from_time);
        ((TextView) uploadRangeLayout.findViewById(R.id.to_label)).setText(R.string.search_range_to_time);
        Button fromPage = pageRangeLayout.findViewById(R.id.fromButton);
        Button toPage = pageRangeLayout.findViewById(R.id.toButton);
        Button fromDate = uploadRangeLayout.findViewById(R.id.fromButton);
        Button toDate = uploadRangeLayout.findViewById(R.id.toButton);
        fromPage.setText(ranges.getFromPage() != Ranges.UNDEFINED
            ? getString(R.string.display_integer, ranges.getFromPage()) : getString(R.string.search_range_any));
        toPage.setText(ranges.getToPage() != Ranges.UNDEFINED
            ? getString(R.string.display_integer, ranges.getToPage()) : getString(R.string.search_range_any));
        fromDate.setText(R.string.search_range_any);
        toDate.setText(R.string.search_range_any);
        if (ranges.getFromDate() != Ranges.UNDEFINED && ranges.getFromDateUnit() != null)
            fromDate.setText(formatUploadAge(ranges.getFromDate(), ranges.getFromDateUnit()));
        if (ranges.getToDate() != Ranges.UNDEFINED && ranges.getToDateUnit() != null)
            toDate.setText(formatUploadAge(ranges.getToDate(), ranges.getToDateUnit()));
        fromPage.setOnClickListener(v -> createPageBuilder(R.string.from_page, 0, 2000, ranges.getFromPage(), new DefaultDialogs.CustomDialogResults() {
            @Override
            public void positive(int actual) {
                ranges.setFromPage(actual);
                fromPage.setText(getString(R.string.display_integer, actual));
                advanced = true;
                updateFilterSummary();
            }

            @Override
            public void neutral() {
                ranges.setFromPage(Ranges.UNDEFINED);
                fromPage.setText(R.string.search_range_any);
                updateFilterSummary();
            }
        }));
        toPage.setOnClickListener(v -> createPageBuilder(R.string.to_page, 1, 2000, ranges.getToPage(), new DefaultDialogs.CustomDialogResults() {
            @Override
            public void positive(int actual) {
                ranges.setToPage(actual);
                toPage.setText(getString(R.string.display_integer, actual));
                advanced = true;
                updateFilterSummary();
            }

            @Override
            public void neutral() {
                ranges.setToPage(Ranges.UNDEFINED);
                toPage.setText(R.string.search_range_any);
                updateFilterSummary();
            }
        }));
        fromDate.setOnClickListener(v -> showUnitDialog(fromDate, true));
        toDate.setOnClickListener(v -> showUnitDialog(toDate, false));
    }

    private void showUnitDialog(Button button, boolean from) {
        int i = 0;
        String[] strings = new String[Ranges.TimeUnit.values().length];
        for (Ranges.TimeUnit unit : Ranges.TimeUnit.values())
            strings[i++] = getString(unit.getString());

        MaterialAlertDialogBuilder builder = new MaterialAlertDialogBuilder(this);
        builder.setTitle(R.string.choose_unit);
        builder.setIcon(R.drawable.ic_search);
        builder.setItems(strings, (dialog, which) -> {
            temporaryUnit = Ranges.TimeUnit.values()[which];
            Ranges.TimeUnit previousUnit = from ? ranges.getFromDateUnit() : ranges.getToDateUnit();
            int previousValue = from ? ranges.getFromDate() : ranges.getToDate();
            int actual = temporaryUnit == previousUnit ? previousValue : 1;
            createPageBuilder(from ? R.string.search_range_from_time : R.string.search_range_to_time, 1, temporaryUnit == Ranges.TimeUnit.YEAR ? 10 : 100, actual, new DefaultDialogs.CustomDialogResults() {
                @Override
                public void positive(int actual) {
                    if (from) {
                        ranges.setFromDateUnit(temporaryUnit);
                        ranges.setFromDate(actual);
                    } else {
                        ranges.setToDateUnit(temporaryUnit);
                        ranges.setToDate(actual);
                    }
                    button.setText(formatUploadAge(actual, temporaryUnit));
                    advanced = true;
                    updateFilterSummary();
                }

                @Override
                public void neutral() {
                    if (from) {
                        ranges.setFromDateUnit(Ranges.UNDEFINED_DATE);
                        ranges.setFromDate(Ranges.UNDEFINED);
                    } else {
                        ranges.setToDateUnit(Ranges.UNDEFINED_DATE);
                        ranges.setToDate(Ranges.UNDEFINED);
                    }
                    button.setText(R.string.search_range_any);
                    updateFilterSummary();
                }
            });
        });
        builder.setNeutralButton(R.string.reset, (dialog, which) -> {
            if (from) {
                ranges.setFromDateUnit(Ranges.UNDEFINED_DATE);
                ranges.setFromDate(Ranges.UNDEFINED);
            } else {
                ranges.setToDateUnit(Ranges.UNDEFINED_DATE);
                ranges.setToDate(Ranges.UNDEFINED);
            }
            button.setText(R.string.search_range_any);
            updateFilterSummary();
        });
        builder.show();
    }

    public String formatUploadAge(int amount, Ranges.TimeUnit unit) {
        MeasureUnit measureUnit;
        switch (unit) {
            case HOUR: measureUnit = MeasureUnit.HOUR; break;
            case DAY: measureUnit = MeasureUnit.DAY; break;
            case WEEK: measureUnit = MeasureUnit.WEEK; break;
            case MONTH: measureUnit = MeasureUnit.MONTH; break;
            case YEAR: measureUnit = MeasureUnit.YEAR; break;
            default: throw new IllegalArgumentException("Unknown upload age unit: " + unit);
        }
        Locale locale = getResources().getConfiguration().getLocales().get(0);
        return MeasureFormat.getInstance(locale, MeasureFormat.FormatWidth.WIDE)
            .formatMeasures(new Measure(amount, measureUnit));
    }

    private void restoreDraftTags(@Nullable List<Tag> restoredTags, @Nullable int[] localRuleIds) {
        if (restoredTags == null) return;
        Set<Integer> localIds = new HashSet<>();
        if (localRuleIds != null) for (int id : localRuleIds) localIds.add(id);
        for (Tag tag : restoredTags) {
            if (tag.getStatus() == TagStatus.DEFAULT
                || (tag.getStatus() == TagStatus.AVOIDED && localIds.contains(tag.getId()))) continue;
            ChipTag chip = upsertChip(new Tag(tag.getName(), tag.getCount(), tag.getId(), tag.getType(), tag.getStatus()));
            if (localIds.contains(tag.getId()) && (tag.getId() != exactTagId || tag.getStatus() != TagStatus.ACCEPTED))
                localRuleChips.add(chip);
            else selectedTagOrder.add(chip);
        }
    }

    private ArrayList<Tag> captureSearchTags() {
        Set<ChipTag> ordered = new LinkedHashSet<>(selectedTagOrder);
        ordered.addAll(tags);
        ArrayList<Tag> captured = new ArrayList<>();
        for (ChipTag chip : ordered) {
            Tag tag = chip.getTag();
            if (tag.getStatus() == TagStatus.DEFAULT || onlineChips.contains(chip)
                || onlineMergedChips.contains(chip)
                || (tag.getStatus() == TagStatus.AVOIDED && localRuleChips.contains(chip))) continue;
            captured.add(new Tag(tag.getName(), tag.getCount(), tag.getId(), tag.getType(), tag.getStatus()));
        }
        return captured;
    }

    private void populateGroup() {
        TagType initialType = candidateType;
        int initialLimit = candidateLimit;
        int loadLimit = initialLimit == 0 ? 0 : getResources().getInteger(R.integer.search_suggestions_max_count);
        Locale tagLocale = TagLanguage.current(this);
        long generation = currentCandidateCacheGeneration();
        if (loadLimit > 0) requestedCandidateLimits.put(initialType, loadLimit);
        tagLoader.execute(() -> {
            CandidateSnapshot top = loadLimit == 0 ? null
                : readCandidateSnapshot(new CandidateCacheKey(initialType, loadLimit, tagLocale), generation);
            List<Tag> filtered = BlockingRules.localQueryRules(restoredDraft
                ? Queries.TagTable.getAllStatus(TagStatus.AVOIDED) : Queries.TagTable.getAllFiltered());
            ArrayList<Tag> categories = new ArrayList<>(Queries.TagTable.getTrueAllType(TagType.CATEGORY));
            ArrayList<Tag> languages = new ArrayList<>(Queries.TagTable.getTrueAllType(TagType.LANGUAGE));
            String identity = useAccountRules && Login.useAccountTag() ? Login.currentOnlineTagsIdentity() : null;
            long revision = Login.currentOnlineTagsRevision();
            ArrayList<Tag> online = identity != null
                ? new ArrayList<>(BlockingRules.accountQueryRules(Queries.TagTable.getAllOnlineBlacklisted()))
                : new ArrayList<>();
            runOnUiThread(() -> {
                if (isFinishing() || isDestroyed()) return;
                boolean currentCandidates = generation == currentCandidateCacheGeneration()
                    && tagLocale.equals(TagLanguage.current(this));
                if (top != null && currentCandidates) {
                    bindCandidates(initialType, loadLimit, top.copyCandidates(), top.displayNames);
                } else if (loadLimit > 0) {
                    requestedCandidateLimits.put(initialType, loadedCandidateLimits.getOrDefault(initialType, 0));
                    if (initialLimit == candidateLimit) loadCandidates(initialType);
                }
                for (Tag tag : categories) {
                    tag.setStatus(TagStatus.DEFAULT);
                    addCatalogChip(tag);
                }
                for (Tag tag : languages) {
                    if (tag.getId() == SpecialTagIds.HIDDEN_LANGUAGE_TAG) continue;
                    boolean included = !restoredDraft && (
                        (tag.getId() == SpecialTagIds.LANGUAGE_ENGLISH && Global.getOnlyLanguage() == Language.ENGLISH)
                        || (tag.getId() == SpecialTagIds.LANGUAGE_JAPANESE && Global.getOnlyLanguage() == Language.JAPANESE)
                        || (tag.getId() == SpecialTagIds.LANGUAGE_CHINESE && Global.getOnlyLanguage() == Language.CHINESE));
                    tag.setStatus(included ? TagStatus.ACCEPTED : TagStatus.DEFAULT);
                    addCatalogChip(tag);
                }
                for (Tag tag : filtered) {
                    if (tag.getStatus() == TagStatus.AVOIDED) localExclusionIds.add(tag.getId());
                    if (manualTagDecisions.contains(tag.getId())) continue;
                    ChipTag existing = restoredDraft ? findTagChip(tag) : null;
                    if (existing != null && existing.getTag().getStatus() != TagStatus.DEFAULT) continue;
                    localRuleChips.add(upsertChip(tag));
                }
                groupsPopulated = true;
                if (initialLimit != candidateLimit) loadCandidates(candidateType);
                findViewById(R.id.tag_add).setEnabled(true);
                findViewById(R.id.search_add_recommendation).setEnabled(true);
                resolveCustomRecommendations();
                findViewById(R.id.search_submit).setEnabled(true);
                findViewById(R.id.search_clear_filters).setEnabled(true);
                if (identity != null) addOnlineSearchTags(identity, revision, online);
                synchronizeOnlineSearchTags();
                Tag browsed = getIntent().getParcelableExtra(getPackageName() + BROWSED_TAG_EXTRA);
                if (browsed != null && com.theskyc.nreader.api.InspectorV3.isSiteQueryTag(browsed)) {
                    getIntent().removeExtra(getPackageName() + BROWSED_TAG_EXTRA);
                    ChipTag target = findTagChip(browsed);
                    boolean editable = !browsed.getType().equals(TagType.LANGUAGE)
                        && !browsed.getType().equals(TagType.CATEGORY);
                    if (target == null) {
                        Tag initial = new Tag(browsed.getName(), browsed.getCount(), browsed.getId(),
                            browsed.getType(), TagStatus.DEFAULT);
                        target = addChipTag(initial, editable);
                    }
                    ChipTag selected = target;
                    advanced = true;
                    setFiltersVisible(true);
                    if (editable) {
                        candidateType = browsed.getType();
                        loadCandidates(candidateType);
                    } else getGroup(browsed.getType()).setVisibility(View.VISIBLE);
                    searchBar.post(() -> {
                        if (!isFinishing() && !isDestroyed() && getLifecycle().getCurrentState()
                            .isAtLeast(androidx.lifecycle.Lifecycle.State.RESUMED))
                            showTagStatusDialog(searchBar, selected, editable);
                    });
                }
                updateFilterSummary();
                refreshTagLabels();
                scheduleCandidatePreload();
                if (restoredScrollY != 0) {
                    NestedScrollView scroll = findViewById(R.id.groups);
                    scroll.post(() -> scroll.scrollTo(0, restoredScrollY));
                }
            });
        });
    }

    private void loadCandidates(TagType type) {
        if (candidateLimit == 0) return;
        int limit = getResources().getInteger(R.integer.search_suggestions_max_count);
        if (requestedCandidateLimits.getOrDefault(type, 0) >= limit) return;
        requestedCandidateLimits.put(type, limit);
        Locale locale = TagLanguage.current(this);
        CandidateCacheKey key = new CandidateCacheKey(type, limit, locale);
        long generation = currentCandidateCacheGeneration();
        CandidateSnapshot cached = CANDIDATE_CACHE.get(key);
        if (cached != null) {
            bindCandidates(type, limit, cached.copyCandidates(), cached.displayNames);
            updateFilterSummary();
            return;
        }
        CandidateRequest request = requestCandidateSnapshot(key, generation);
        if (request == null) {
            requestedCandidateLimits.put(type, loadedCandidateLimits.getOrDefault(type, 0));
            return;
        }
        tagLoader.execute(() -> {
            CandidateSnapshot snapshot;
            try {
                snapshot = request.future.get();
            } catch (Exception error) {
                snapshot = null;
                if (Thread.currentThread().isInterrupted()) Thread.currentThread().interrupt();
            }
            CandidateSnapshot result = snapshot;
            runOnUiThread(() -> {
                if (isFinishing() || isDestroyed() || candidateRequests.get(key) != request) return;
                if (generation != currentCandidateCacheGeneration()
                    || !locale.equals(TagLanguage.current(this))) {
                    requestedCandidateLimits.put(type, loadedCandidateLimits.getOrDefault(type, 0));
                    return;
                }
                if (result == null) {
                    requestedCandidateLimits.put(type, loadedCandidateLimits.getOrDefault(type, 0));
                    return;
                }
                bindCandidates(type, limit, result.copyCandidates(), result.displayNames);
                updateFilterSummary();
                refreshTagLabels();
            });
        });
    }

    private void preloadCandidateSuggestions() {
        if (candidateLimit == 0) return;
        int limit = getResources().getInteger(R.integer.search_suggestions_max_count);
        Locale locale = TagLanguage.current(this);
        long generation = currentCandidateCacheGeneration();
        for (TagType type : CANDIDATE_TYPES) {
            CandidateCacheKey key = new CandidateCacheKey(type, limit, locale);
            if (CANDIDATE_CACHE.containsKey(key)) continue;
            requestCandidateSnapshot(key, generation);
        }
    }

    private void scheduleCandidatePreload() {
        if (!filtersVisible || candidateLimit == 0 || searchBar == null) return;
        searchBar.post(() -> {
            if (!isFinishing() && !isDestroyed() && filtersVisible) preloadCandidateSuggestions();
        });
    }

    @Nullable
    private CandidateRequest requestCandidateSnapshot(CandidateCacheKey key, long generation) {
        CandidateRequest existing = candidateRequests.get(key);
        if (existing != null && existing.generation == generation
            && !existing.future.isCancelled() && !existing.future.isDone()) return existing;
        try {
            Future<CandidateSnapshot> future = tagLoader.submit(() -> readCandidateSnapshot(key, generation));
            CandidateRequest request = new CandidateRequest(generation, future);
            candidateRequests.put(key, request);
            return request;
        } catch (java.util.concurrent.RejectedExecutionException ignored) {
            return null;
        }
    }

    @Nullable
    private CandidateSnapshot readCandidateSnapshot(CandidateCacheKey key, long generation) {
        CandidateSnapshot cached = CANDIDATE_CACHE.get(key);
        if (cached != null) return cached;
        List<Tag> candidates = readCandidates(key.type, key.limit);
        if (candidates == null) return null;
        CandidateSnapshot snapshot = new CandidateSnapshot(candidates, readDisplayNames(candidates, key.locale));
        synchronized (CANDIDATE_CACHE_LOCK) {
            if (generation != candidateCacheGeneration) return null;
            CandidateSnapshot existing = CANDIDATE_CACHE.putIfAbsent(key, snapshot);
            return existing == null ? snapshot : existing;
        }
    }

    private static long currentCandidateCacheGeneration() {
        synchronized (CANDIDATE_CACHE_LOCK) {
            return candidateCacheGeneration;
        }
    }

    private static void clearCandidateCache() {
        synchronized (CANDIDATE_CACHE_LOCK) {
            candidateCacheGeneration++;
            CANDIDATE_CACHE.clear();
        }
    }

    private Map<Integer, String> readDisplayNames(@Nullable List<Tag> candidates, Locale locale) {
        if (candidates == null || candidates.isEmpty()) return Collections.emptyMap();
        ArrayList<Integer> ids = new ArrayList<>();
        for (Tag tag : candidates) {
            if (tag.getId() > 0) ids.add(tag.getId());
        }
        try {
            return Queries.TagTable.getDisplayNames(ids, locale);
        } catch (RuntimeException error) {
            LogUtility.w("Could not load search candidate translations", error);
            return Collections.emptyMap();
        }
    }

    @Nullable
    private List<Tag> readCandidates(TagType type, int limit) {
        try {
            return Queries.TagTable.getTopTags(type, limit);
        } catch (SQLiteException error) {
            LogUtility.w("Could not load search suggestions", error);
            return null;
        }
    }

    private void bindCandidates(TagType type, int limit, @Nullable List<Tag> candidates,
                                Map<Integer, String> displayNames) {
        if (requestedCandidateLimits.getOrDefault(type, 0) != limit) return;
        if (candidates == null) {
            requestedCandidateLimits.put(type, loadedCandidateLimits.getOrDefault(type, 0));
            return;
        }
        candidateRanks.replaceAll((chip, rank) -> chip.getTag().getType().equals(type) ? Integer.MAX_VALUE : rank);
        for (int rank = 0; rank < candidates.size(); rank++) {
            Tag tag = candidates.get(rank);
            if (tag.getStatus() != TagStatus.DEFAULT) continue;
            ChipTag chip = addCatalogChip(tag);
            chip.setText(TagLabel.format(chip, tag.getName(), displayNames.get(tag.getId())));
            candidateRanks.put(chip, rank);
            if (customCandidates.containsKey(chip)) recommendations.resolve(tag);
            if (onlineChips.remove(chip)) onlineMergedChips.add(chip);
        }
        loadedCandidateLimits.put(type, limit);
        bindCustomRecommendations();
    }

    private ChipTag addCatalogChip(Tag tag) {
        ChipTag existing = findTagChip(tag);
        if (existing == null) return addChipTag(tag, canExclude(tag.getType()));
        promoteRecommendationIdentity(existing, tag);
        ChipGroup group = getGroup(tag.getType());
        group.removeView(existing);
        group.addView(existing);
        return existing;
    }

    @Override
    protected void onDestroy() {
        if (tagEntry != null) tagEntry.dismiss();
        AuthStore.removeIdentityObserver(authObserver);
        Login.removeOnlineTagsObserver(authObserver);
        for (CandidateRequest request : candidateRequests.values()) request.future.cancel(true);
        candidateRequests.clear();
        tagLoader.shutdownNow();
        super.onDestroy();
    }

    private ChipTag upsertChip(Tag tag) {
        ChipTag chip = findTagChip(tag);
        if (chip == null) return addChipTag(tag, canExclude(tag.getType()));
        TagStatus status = tag.getStatus();
        chip.refreshTag(tag);
        chip.changeStatus(status);
        return chip;
    }

    private static boolean canExclude(TagType type) {
        return !type.equals(TagType.LANGUAGE) && !type.equals(TagType.CATEGORY);
    }

    private ChipTag findTagChip(Tag tag) {
        for (ChipTag chip : tags) {
            Tag existing = chip.getTag();
            if (SearchRecommendations.matches(existing, tag)) return chip;
        }
        return null;
    }

    private ChipTag addChipTag(Tag t, boolean canBeAvoided) {
        ChipGroup cg = getGroup(t.getType());
        ChipTag c = (ChipTag) getLayoutInflater().inflate(R.layout.chip_layout_entry, cg, false);
        c.init(t, false, canBeAvoided);
        c.setEnsureMinTouchTargetSize(true);
        c.setOnClickListener(v -> {
            if (isRecommendation(c) && c.getTag().getStatus() != TagStatus.DEFAULT) {
                showTagStatusDialog(c, c, canBeAvoided);
                return;
            }
            applyManualTagStatus(c, c.getTag().getStatus() == TagStatus.DEFAULT
                ? TagStatus.ACCEPTED : TagStatus.DEFAULT);
            advanced = true;
            updateFilterSummaryKeepingTagPosition(c);
        });
        c.setOnLongClickListener(v -> {
            Tag custom = customCandidates.get(c);
            if (custom != null) {
                new com.theskyc.nreader.components.views.ContextActionMenu(c, c.getText())
                    .action(R.string.search_remove_recommendation, () -> removeRecommendation(custom))
                    .show();
            } else if (candidateRanks.containsKey(c)) {
                new com.theskyc.nreader.components.views.ContextActionMenu(c, c.getText())
                    .action(R.string.search_hide_candidate, () -> hideCandidate(c))
                    .show();
            } else {
                showTagStatusDialog(c, c, canBeAvoided);
            }
            return true;
        });
        cg.addView(c);
        tags.add(c);
        return c;
    }

    private void showTagStatusDialog(View anchor, ChipTag chip, boolean canBeAvoided) {
        String[] choices = canBeAvoided
            ? new String[]{getString(R.string.search_tag_any), getString(R.string.search_tag_include),
                getString(R.string.search_tag_exclude)}
            : new String[]{getString(R.string.search_tag_any), getString(R.string.search_tag_include)};
        TagStatus current = chip.getTag().getStatus();
        int selected = current == TagStatus.ACCEPTED ? 1 : current == TagStatus.AVOIDED ? 2 : 0;
        boolean accountCondition = onlineChips.contains(chip) || onlineMergedChips.contains(chip);
        Login.OnlineTagScope accountScope = accountCondition
            ? Login.currentOnlineTagScope(onlineChipsIdentity, onlineChipsRevision) : null;
        long accountGeneration = AuthStore.identityGeneration();
        java.util.function.BooleanSupplier valid = () -> tags.contains(chip)
            && (!accountCondition || (accountScope != null && accountScope.isCurrent()
                && accountGeneration == AuthStore.identityGeneration()));
        com.theskyc.nreader.components.views.ContextActionMenu menu =
            new com.theskyc.nreader.components.views.ContextActionMenu(anchor, chip.getText());
        for (int index = 0; index < choices.length; index++) {
            final int which = index;
            menu.action(choices[index], selected == index, () -> {
                if (!valid.getAsBoolean()) return;
                TagStatus desired = which == 1 ? TagStatus.ACCEPTED
                    : which == 2 ? TagStatus.AVOIDED : TagStatus.DEFAULT;
                if (chip.getTag().getStatus() == desired) return;
                applyManualTagStatus(chip, desired);
                advanced = true;
                updateFilterSummaryKeepingTagPosition(chip);
            });
        }
        menu.show();
    }

    private static String candidateKey(Tag tag) {
        return tag.getType().getId() + ":" + tag.getId();
    }

    private void hideCandidate(ChipTag chip) {
        if (!candidateRanks.containsKey(chip) || isAutomaticRule(chip)) return;
        Tag tag = chip.getTag();
        String key = candidateKey(tag);
        TagStatus previous = tag.getStatus();
        boolean manual = manualTagDecisions.contains(tag.getId());
        updateHiddenCandidates(Collections.singleton(key), true);
        clearManualCondition(chip);
        advanced = true;
        updateFilterSummary();
        FeedbackCenter.show(this, new FeedbackMessage(getString(previous == TagStatus.DEFAULT
            ? R.string.search_candidate_hidden : R.string.search_candidate_hidden_and_cleared),
            FeedbackMessage.Category.NEUTRAL, FeedbackMessage.Priority.NORMAL, "hidden-search-candidate",
            5000, false, getString(R.string.search_editor_undo), host -> {
                if (host instanceof SearchActivity) ((SearchActivity) host).undoCandidateHide(key, previous, manual);
            }, true));
    }

    private void undoCandidateHide(String key, TagStatus previous, boolean manual) {
        if (!hiddenCandidates.contains(key)) return;
        updateHiddenCandidates(Collections.singleton(key), false);
        for (ChipTag chip : candidateRanks.keySet()) {
            if (candidateKey(chip.getTag()).equals(key)
                && (chip.getTag().getStatus() == TagStatus.DEFAULT || isAutomaticRule(chip))) {
                if (!manual && previous == TagStatus.DEFAULT) break;
                applyManualTagStatus(chip, previous);
                break;
            }
        }
        updateFilterSummary();
    }

    private void updateHiddenCandidates(Set<String> keys, boolean hide) {
        SharedPreferences preferences = getPreferences(MODE_PRIVATE);
        loadHiddenCandidates(preferences);
        if (hide) hiddenCandidates.addAll(keys);
        else hiddenCandidates.removeAll(keys);
        preferences.edit().putStringSet(HIDDEN_CANDIDATES, new HashSet<>(hiddenCandidates)).apply();
    }

    private void loadHiddenCandidates(SharedPreferences preferences) {
        hiddenCandidates.clear();
        hiddenCandidates.addAll(preferences.getStringSet(HIDDEN_CANDIDATES, Collections.emptySet()));
    }

    private void fitRecommendationHeader() {
        android.content.res.Configuration config = getResources().getConfiguration();
        if (config.screenWidthDp >= 360 && config.fontScale < 1.3f) return;
        android.widget.LinearLayout header = findViewById(R.id.search_recommendation_header);
        header.setOrientation(android.widget.LinearLayout.VERTICAL);
        header.setGravity(android.view.Gravity.START);
        header.getChildAt(0).setLayoutParams(new android.widget.LinearLayout.LayoutParams(
            android.view.ViewGroup.LayoutParams.MATCH_PARENT, android.view.ViewGroup.LayoutParams.WRAP_CONTENT));
        android.widget.LinearLayout.LayoutParams actions = (android.widget.LinearLayout.LayoutParams)
            header.getChildAt(1).getLayoutParams();
        actions.gravity = android.view.Gravity.END;
    }

    private boolean isRecommendation(ChipTag chip) {
        return customCandidates.containsKey(chip) || candidateRanks.containsKey(chip);
    }

    private void bindCustomRecommendations() {
        Set<ChipTag> previousCustom = new HashSet<>(customCandidates.keySet());
        customCandidates.clear();
        List<Tag> saved = recommendations.read();
        for (int index = saved.size() - 1; index >= 0; index--) {
            Tag tag = saved.get(index);
            ChipTag chip = findTagChip(tag);
            if (chip == null) chip = addChipTag(tag, true);
            else promoteRecommendationIdentity(chip, tag);
            customCandidates.put(chip, tag);
            previousCustom.remove(chip);
            ChipGroup group = getGroup(tag.getType());
            if (group.indexOfChild(chip) > 0) {
                group.removeView(chip);
                group.addView(chip, 0);
            }
        }
        for (ChipTag chip : previousCustom) {
            Integer rank = candidateRanks.get(chip);
            if (rank == null) continue;
            ChipGroup group = getGroup(chip.getTag().getType());
            group.removeView(chip);
            int position = 0;
            while (position < group.getChildCount()) {
                View other = group.getChildAt(position);
                if (!customCandidates.containsKey(other)
                    && candidateRanks.getOrDefault(other, Integer.MAX_VALUE) > rank) break;
                position++;
            }
            group.addView(chip, position);
        }
        if (customRecommendationCount != null) {
            setFilterRowSummary(customRecommendationCount, getString(R.string.search_custom_recommendations),
                getString(R.string.display_integer, saved.size()), true);
        }
    }

    private void promoteRecommendationIdentity(ChipTag chip, Tag resolved) {
        if (chip.getTag().getId() > 0 || resolved.getId() <= 0) return;
        if (selectedTagOrder.contains(chip)) manualTagDecisions.add(resolved.getId());
        chip.refreshTag(resolved);
    }

    private void resolveCustomRecommendations() {
        List<Tag> saved = recommendations.read();
        if (saved.isEmpty()) return;
        long generation = currentCandidateCacheGeneration();
        tagLoader.execute(() -> {
            List<Tag> resolved = new ArrayList<>();
            try {
                for (Tag tag : saved) {
                    Tag current = tag.getId() > 0 ? Queries.TagTable.getTagById(tag.getId())
                        : Queries.TagTable.searchTypedName(tag.getName(), tag.getType());
                    if (current != null && SearchRecommendations.matches(tag, current)) resolved.add(current);
                }
            } catch (RuntimeException error) {
                LogUtility.w("Could not resolve custom search suggestions", error);
            }
            runOnUiThread(() -> {
                if (isFinishing() || isDestroyed() || generation != currentCandidateCacheGeneration()) return;
                for (Tag tag : resolved) recommendations.resolve(tag);
                bindCustomRecommendations();
                refreshTagLabels();
                updateFilterSummary();
            });
        });
    }

    private void addRecommendation(Tag tag) {
        loadHiddenCandidates(getPreferences(MODE_PRIVATE));
        if (tag.getId() > 0 && hiddenCandidates.contains(candidateKey(tag))) {
            new MaterialAlertDialogBuilder(this)
                .setTitle(tag.getName())
                .setMessage(R.string.search_restore_add_recommendation_message)
                .setPositiveButton(R.string.search_restore_add_recommendation,
                    (dialog, which) -> saveRecommendation(tag, true))
                .setNegativeButton(R.string.cancel, null)
                .show();
        } else saveRecommendation(tag, false);
    }

    private void saveRecommendation(Tag tag, boolean restoreHidden) {
        SharedPreferences preferences = getPreferences(MODE_PRIVATE);
        loadHiddenCandidates(preferences);
        SharedPreferences.Editor editor = preferences.edit();
        if (restoreHidden && hiddenCandidates.remove(candidateKey(tag)))
            editor.putStringSet(HIDDEN_CANDIDATES, new HashSet<>(hiddenCandidates));
        boolean added = recommendations.add(tag, editor);
        editor.apply();
        bindCustomRecommendations();
        updateFilterSummary();
        refreshTagLabels();
        FeedbackCenter.show(this, new FeedbackMessage(getString(added
            ? R.string.search_recommendation_added : R.string.search_recommendation_duplicate),
            FeedbackMessage.Category.NEUTRAL, FeedbackMessage.Priority.NORMAL,
            "custom-search-recommendation", 3000, false, null, null, true));
    }

    private void removeRecommendation(Tag tag) {
        int position = recommendations.remove(tag);
        if (position < 0) return;
        bindCustomRecommendations();
        updateFilterSummary();
        FeedbackCenter.show(this, new FeedbackMessage(getString(R.string.search_recommendation_removed),
            FeedbackMessage.Category.NEUTRAL, FeedbackMessage.Priority.NORMAL, "custom-search-recommendation",
            5000, false, getString(R.string.search_editor_undo), host -> {
                if (host instanceof SearchActivity) {
                    SearchActivity screen = (SearchActivity) host;
                    screen.recommendations.insert(tag, position);
                    screen.bindCustomRecommendations();
                    screen.updateFilterSummary();
                    screen.refreshTagLabels();
                }
            }, true));
    }

    private void showCustomRecommendations() {
        List<Tag> saved = recommendations.read();
        saved.sort(java.util.Comparator.comparingInt(tag -> tag.getType().getId()));
        MaterialAlertDialogBuilder builder = new MaterialAlertDialogBuilder(this)
            .setTitle(R.string.search_custom_recommendations).setNegativeButton(R.string.cancel, null);
        if (saved.isEmpty()) {
            builder.setMessage(R.string.search_no_custom_recommendations).show();
            return;
        }
        CharSequence[] labels = new CharSequence[saved.size()];
        for (int index = 0; index < labels.length; index++) {
            Tag tag = saved.get(index);
            ChipTag chip = findTagChip(tag);
            labels[index] = getString(R.string.search_editor_label_value, tagTypeLabel(tag.getType()),
                chip == null ? tag.getName() : chip.getText());
        }
        builder.setItems(labels, (dialog, which) -> new MaterialAlertDialogBuilder(this)
            .setTitle(R.string.search_remove_recommendation)
            .setMessage(labels[which])
            .setPositiveButton(R.string.search_remove_recommendation,
                (confirmation, action) -> removeRecommendation(saved.get(which)))
            .setNegativeButton(R.string.cancel, null)
            .show()).show();
    }

    private void showCandidateSettings() {
        if (candidateLimit == 0) return;
        View content = getLayoutInflater().inflate(R.layout.dialog_search_suggestions, null);
        Slider limit = content.findViewById(R.id.search_suggestions_limit);
        TextView count = content.findViewById(R.id.search_suggestions_count);
        TextView hidden = content.findViewById(R.id.search_suggestions_hidden);
        TextView custom = content.findViewById(R.id.search_suggestions_custom);
        limit.setValueTo(getResources().getInteger(R.integer.search_suggestions_max_count));
        limit.setValueFrom(1);
        limit.setStepSize(1);
        limit.setValue(candidateLimit);
        count.setText(getString(R.string.display_integer, candidateLimit));
        limit.addOnChangeListener((slider, value, fromUser) ->
            count.setText(getString(R.string.display_integer, Math.round(value))));

        AlertDialog manager = new MaterialAlertDialogBuilder(this)
            .setTitle(R.string.search_manage_suggestions_title)
            .setView(content)
            .setPositiveButton(R.string.ok, (dialog, which) -> applyCandidateLimit(Math.round(limit.getValue())))
            .setNegativeButton(R.string.cancel, null)
            .create();
        updateHiddenCandidateRow(hidden);
        customRecommendationCount = custom;
        setFilterRowSummary(custom, getString(R.string.search_custom_recommendations),
            getString(R.string.display_integer, recommendations.read().size()), true);
        setFilterRowChevron(custom, false);
        manager.setOnDismissListener(ignored -> {
            if (customRecommendationCount == custom) customRecommendationCount = null;
        });
        custom.setOnClickListener(view -> showCustomRecommendations());
        hidden.setOnClickListener(view -> showHiddenCandidates(manager, hidden));
        content.findViewById(R.id.search_suggestions_disable).setOnClickListener(view ->
            new MaterialAlertDialogBuilder(this)
                .setTitle(R.string.search_suggestions_turn_off)
                .setMessage(getString(R.string.search_suggestions_turn_off_message,
                    getString(R.string.settings), getString(R.string.search_settings),
                    getString(R.string.settings_popular_tags)))
                .setPositiveButton(R.string.search_suggestions_turn_off_confirm, (dialog, which) -> {
                    applyCandidateLimit(0);
                    manager.dismiss();
                })
                .setNegativeButton(R.string.cancel, null)
                .show());
        manager.show();
    }

    private void applyCandidateLimit(int limit) {
        if (candidateLimit == limit) return;
        Global.setSearchSuggestionLimit(this, limit);
        candidateLimit = Global.getSearchSuggestionLimit(this);
        updateCandidateVisibility();
        if (groupsPopulated) loadCandidates(candidateType);
    }

    private void updateHiddenCandidateRow(TextView row) {
        boolean hasHidden = !hiddenCandidates.isEmpty();
        if (hasHidden) {
            String title = getString(R.string.search_view_hidden_candidates);
            String count = getString(R.string.display_integer, hiddenCandidates.size());
            setFilterRowSummary(row, title, count, true);
            setFilterRowChevron(row, false);
        } else {
            row.setText(R.string.search_no_hidden_candidates);
            row.setCompoundDrawablesRelativeWithIntrinsicBounds(0, 0, 0, 0);
        }
        row.setEnabled(hasHidden);
    }

    private void showHiddenCandidates(AlertDialog manager, TextView hidden) {
        if (hiddenCandidates.isEmpty()) return;
        hidden.setEnabled(false);
        Set<String> keys = new HashSet<>(hiddenCandidates);
        Locale locale = TagLanguage.current(this);
        tagLoader.execute(() -> {
            ArrayList<String> ordered = new ArrayList<>(keys);
            Collections.sort(ordered);
            ArrayList<Tag> resolved = new ArrayList<>();
            ArrayList<Integer> ids = new ArrayList<>();
            Map<Integer, String> translations = Collections.emptyMap();
            try {
                for (String key : ordered) {
                    int id = candidateId(key);
                    ids.add(id);
                    resolved.add(Queries.TagTable.getTagById(id));
                }
                translations = Queries.TagTable.getDisplayNames(ids, locale);
            } catch (RuntimeException error) {
                LogUtility.w("Could not load hidden search suggestions", error);
            }
            Map<Integer, String> displayNames = translations;
            runOnUiThread(() -> {
                if (isFinishing() || isDestroyed() || !manager.isShowing()) return;
                updateHiddenCandidateRow(hidden);
                ArrayList<CharSequence> labels = new ArrayList<>();
                for (int index = 0; index < ordered.size(); index++) {
                    String key = ordered.get(index);
                    Tag tag = index < resolved.size() ? resolved.get(index) : null;
                    if (tag != null && candidateKey(tag).equals(key)) {
                        CharSequence label = TagLabel.format(findViewById(R.id.groups), tag.getName(),
                            displayNames.get(tag.getId()));
                        labels.add(getString(R.string.search_editor_label_value, tagTypeLabel(tag.getType()), label));
                    } else {
                        labels.add(getString(R.string.display_integer, candidateId(key)));
                    }
                }
                new MaterialAlertDialogBuilder(this).setTitle(R.string.search_hidden_candidates)
                    .setItems(labels.toArray(new CharSequence[0]), (dialog, which) ->
                        new MaterialAlertDialogBuilder(this)
                            .setTitle(R.string.search_restore_candidate)
                            .setMessage(labels.get(which))
                            .setPositiveButton(R.string.search_restore_candidate, (confirm, action) -> {
                                restoreCandidates(Collections.singleton(ordered.get(which)));
                                updateHiddenCandidateRow(hidden);
                            })
                            .setNegativeButton(R.string.cancel, null).show())
                    .setNeutralButton(R.string.search_restore_candidates, (dialog, which) -> {
                        restoreCandidates(keys);
                        updateHiddenCandidateRow(hidden);
                    })
                    .setNegativeButton(R.string.cancel, null).show();
            });
        });
    }

    private static int candidateId(String key) {
        return Integer.parseInt(key.substring(key.indexOf(':') + 1));
    }

    private void restoreCandidates(Set<String> keys) {
        updateHiddenCandidates(keys, false);
        updateCandidateVisibility();
        updateFilterSummary();
    }

    private boolean isAutomaticRule(ChipTag chip) {
        return localRuleChips.contains(chip) || onlineChips.contains(chip) || onlineMergedChips.contains(chip);
    }

    private boolean isExactTagCondition(ChipTag chip) {
        Tag tag = chip.getTag();
        return tag.getStatus() != TagStatus.DEFAULT && tag.getId() > 0 && !isAutomaticRule(chip)
            && InspectorV3.isSiteQueryTag(tag);
    }

    private void bindExactTagOptions() {
        MaterialSwitch toggle = findViewById(R.id.search_exact_tag_switch);
        toggle.setChecked(exactTagMatching);
        toggle.setOnCheckedChangeListener((button, checked) -> exactTagMatching = checked);
        findViewById(R.id.search_exact_tag_label).setOnClickListener(view -> toggle.toggle());
        findViewById(R.id.search_exact_tag_info).setOnClickListener(view -> {
            exactTagHelpExpanded = !exactTagHelpExpanded;
            updateExactTagHelp();
        });
        updateExactTagHelp();
    }

    private void updateExactTagHelp() {
        findViewById(R.id.search_exact_tag_help).setVisibility(exactTagHelpExpanded ? View.VISIBLE : View.GONE);
        findViewById(R.id.search_exact_tag_info).setContentDescription(getString(exactTagHelpExpanded
            ? R.string.search_exact_tags_hide_help : R.string.search_exact_tags_show_help));
    }

    private void updateChipAppearance(ChipTag chip) {
        TagStatus status = chip.getTag().getStatus();
        int state = status == TagStatus.ACCEPTED ? R.string.search_tag_include
            : status == TagStatus.AVOIDED ? R.string.search_tag_exclude : R.string.search_tag_any;
        if (onlineChips.contains(chip) || onlineMergedChips.contains(chip))
            state = R.string.search_tag_account_exclusion;
        ViewCompat.setStateDescription(chip, getString(state));
        int surface = MaterialColors.getColor(chip, com.google.android.material.R.attr.colorSurface);
        int accent = MaterialColors.getColor(chip, status == TagStatus.AVOIDED
            ? androidx.appcompat.R.attr.colorError : androidx.appcompat.R.attr.colorPrimary);
        int iconColor = status == TagStatus.DEFAULT
            ? ColorUtils.setAlphaComponent(MaterialColors.getColor(chip,
                com.google.android.material.R.attr.colorOnSurface), 0x99)
            : accent;
        if (status == TagStatus.DEFAULT && isRecommendation(chip)) chip.setChipIconResource(R.drawable.ic_add);
        chip.setChipIconTint(ColorStateList.valueOf(iconColor));
        chip.setChipBackgroundColor(ColorStateList.valueOf(MaterialColors.layer(surface, accent,
            status == TagStatus.DEFAULT ? 0.04f : 0.16f)));
    }

    private void updateFilterSummaryKeepingTagPosition(ChipTag chip) {
        NestedScrollView scroll = findViewById(R.id.groups);
        if (!chip.isShown()) {
            updateFilterSummary();
            return;
        }
        int[] position = new int[2];
        chip.getLocationOnScreen(position);
        int originalY = position[1];
        updateFilterSummary();
        androidx.core.view.OneShotPreDrawListener.add(scroll, () -> {
            if (!chip.isShown()) return;
            int[] updatedPosition = new int[2];
            chip.getLocationOnScreen(updatedPosition);
            scroll.scrollBy(0, updatedPosition[1] - originalY);
        });
    }

    private void updateFilterSummary() {
        findViewById(R.id.page_range).findViewById(R.id.range_error)
            .setVisibility(ranges.hasConflictingPageBounds() ? View.VISIBLE : View.GONE);
        findViewById(R.id.upload_range).findViewById(R.id.range_error)
            .setVisibility(ranges.hasConflictingUploadBounds() ? View.VISIBLE : View.GONE);
        int included = 0;
        int excluded = 0;
        ArrayList<ChipTag> selected = new ArrayList<>();
        ArrayList<ChipTag> automaticTags = new ArrayList<>();
        for (ChipTag chip : tags) {
            updateChipAppearance(chip);
            if (chip.getTag().getStatus() != TagStatus.DEFAULT) {
                if (isAutomaticRule(chip)) {
                    automaticTags.add(chip);
                } else {
                    selected.add(chip);
                    if (chip.getTag().getStatus() == TagStatus.ACCEPTED) included++;
                    if (chip.getTag().getStatus() == TagStatus.AVOIDED) excluded++;
                }
            }
        }
        boolean showExactMatching = selected.stream().anyMatch(this::isExactTagCondition);
        findViewById(R.id.search_exact_tag_options).setVisibility(showExactMatching ? View.VISIBLE : View.GONE);
        if (!showExactMatching && exactTagHelpExpanded) {
            exactTagHelpExpanded = false;
            updateExactTagHelp();
        }
        int filterCount = selected.size()
            + (ranges.getFromPage() != Ranges.UNDEFINED ? 1 : 0)
            + (ranges.getToPage() != Ranges.UNDEFINED ? 1 : 0)
            + (ranges.getFromDate() != Ranges.UNDEFINED ? 1 : 0)
            + (ranges.getToDate() != Ranges.UNDEFINED ? 1 : 0);
        if (activeFilterCount != filterCount) {
            activeFilterCount = filterCount;
            if (!filtersVisible) invalidateOptionsMenu();
        }
        TextView summary = findViewById(R.id.search_filter_summary);
        summary.setText(included + excluded == 0 ? getString(R.string.search_filters_none)
            : getString(R.string.search_filters_summary, included, excluded));
        summary.setVisibility(selected.isEmpty() && ranges.isDefault() ? View.VISIBLE : View.GONE);
        TextView automatic = findViewById(R.id.search_account_filters);
        automatic.setVisibility(automaticTags.isEmpty() ? View.GONE : View.VISIBLE);
        automatic.setText(getString(R.string.search_editor_label_value,
            getString(R.string.search_editor_rules), getString(R.string.display_integer, automaticTags.size())));
        ChipGroup rules = findViewById(R.id.search_rule_filters);
        rules.setVisibility(rulesExpanded && !automaticTags.isEmpty() ? View.VISIBLE : View.GONE);
        rules.removeAllViews();
        for (ChipTag original : automaticTags) {
            Chip chip = (Chip) getLayoutInflater().inflate(R.layout.chip_layout, rules, false);
            int source = localRuleChips.contains(original) ? R.string.search_editor_local_rule
                : R.string.search_tag_account_exclusion;
            chip.setText(getString(R.string.search_selected_filter, getString(source), original.getText()));
            chip.setEnsureMinTouchTargetSize(true);
            chip.setOnClickListener(view -> showTagStatusDialog(view, original, canExclude(original.getTag().getType())));
            rules.addView(chip);
        }
        decorateSection(automatic, rulesExpanded);
        ChipGroup selectedGroup = findViewById(R.id.search_selected_filters);
        selectedGroup.removeAllViews();
        String minPages = ranges.getFromPage() == Ranges.UNDEFINED ? null
            : getString(R.string.display_integer, ranges.getFromPage());
        String maxPages = ranges.getToPage() == Ranges.UNDEFINED ? null
            : getString(R.string.display_integer, ranges.getToPage());
        String minAge = ranges.getFromDate() == Ranges.UNDEFINED || ranges.getFromDateUnit() == null ? null
            : formatUploadAge(ranges.getFromDate(), ranges.getFromDateUnit());
        String maxAge = ranges.getToDate() == Ranges.UNDEFINED || ranges.getToDateUnit() == null ? null
            : formatUploadAge(ranges.getToDate(), ranges.getToDateUnit());
        if (minPages != null)
            addRangeSummary(selectedGroup, getString(R.string.search_range_min_pages), minPages,
                () -> ranges.setFromPage(Ranges.UNDEFINED));
        if (maxPages != null)
            addRangeSummary(selectedGroup, getString(R.string.search_range_max_pages), maxPages,
                () -> ranges.setToPage(Ranges.UNDEFINED));
        if (minAge != null)
            addRangeSummary(selectedGroup, getString(R.string.search_range_from_time), minAge, () -> {
                ranges.setFromDate(Ranges.UNDEFINED);
                ranges.setFromDateUnit(Ranges.UNDEFINED_DATE);
            });
        if (maxAge != null)
            addRangeSummary(selectedGroup, getString(R.string.search_range_to_time), maxAge, () -> {
                ranges.setToDate(Ranges.UNDEFINED);
                ranges.setToDateUnit(Ranges.UNDEFINED_DATE);
            });
        int limit = showAllSelected ? selected.size() : Math.min(selected.size(), 6);
        for (int i = 0; i < limit; i++) {
            ChipTag original = selected.get(i);
            Chip summaryChip = (Chip) getLayoutInflater().inflate(R.layout.chip_layout, selectedGroup, false);
            int state = original.getTag().getStatus() == TagStatus.ACCEPTED
                    ? R.string.search_tag_include : R.string.search_tag_exclude;
            TagType type = original.getTag().getType();
            boolean exact = exactTagId > 0 && original.getTag().getId() == exactTagId;
            CharSequence label = type.equals(TagType.TAG) && !exact ? original.getText()
                : getString(R.string.search_editor_label_value, tagTypeLabel(type), original.getText());
            summaryChip.setText(getString(R.string.search_selected_filter, getString(state), label));
            summaryChip.setEnsureMinTouchTargetSize(true);
            summaryChip.setCloseIconVisible(true);
            summaryChip.setCloseIconContentDescription(getString(R.string.search_remove_filter, original.getText()));
            summaryChip.setOnCloseIconClickListener(view -> {
                clearManualCondition(original);
                advanced = true;
                updateFilterSummary();
            });
            summaryChip.setOnClickListener(view -> showTagStatusDialog(view, original, canExclude(type)));
            selectedGroup.addView(summaryChip);
        }
        Button more = findViewById(R.id.search_selected_more);
        more.setVisibility(selected.size() > 6 ? View.VISIBLE : View.GONE);
        if (selected.size() > 6) more.setText(showAllSelected ? getString(R.string.search_selected_show_less)
            : getString(R.string.search_selected_show_all, selected.size()));
        updateCandidateVisibility();
        updateGroupHeader(TagType.LANGUAGE);
        updateGroupHeader(TagType.CATEGORY);
        updateRangeHeader(R.id.search_pages_toggle, R.string.page_range, minPages, maxPages);
        updateRangeHeader(R.id.search_upload_toggle, R.string.upload_time, minAge, maxAge);
        TextView sort = findViewById(R.id.search_sort);
        setFilterRowSummary(sort, getString(R.string.search_editor_sort), getString(sortType.getNameId()), true);
        setFilterRowChevron(sort, false);
    }

    private void addRangeSummary(ChipGroup group, String label, String value, Runnable clear) {
        Chip chip = (Chip) getLayoutInflater().inflate(R.layout.chip_layout, group, false);
        String text = getString(R.string.search_selected_filter, label, value);
        chip.setText(text);
        chip.setEnsureMinTouchTargetSize(true);
        chip.setCloseIconVisible(true);
        chip.setCloseIconContentDescription(getString(R.string.search_remove_filter, text));
        chip.setOnCloseIconClickListener(view -> {
            clear.run();
            advanced = true;
            initRanges();
            updateFilterSummary();
        });
        group.addView(chip);
    }

    private void updateGroupHeader(TagType type) {
        int count = 0;
        for (ChipTag chip : tags) {
            if (chip.getTag().getType().equals(type) && chip.getTag().getStatus() != TagStatus.DEFAULT) count++;
        }
        TextView header = groupHeaders[type.getId()];
        String title = tagTypeLabel(type);
        if (count != 0) {
            header.setText(getString(R.string.search_filter_section_count, title, count));
        } else if (type == TagType.LANGUAGE && !groupsPopulated && !restoredDraft
                && Global.getOnlyLanguage() != Language.ALL) {
            // A preferred language may still be applied when its catalog row arrives.
            header.setText(title);
        } else {
            setFilterRowSummary(header, title, getString(R.string.search_tag_any), true);
        }
        decorateSection(header, getGroup(type).getVisibility() == View.VISIBLE);
    }

    private void updateRangeHeader(int id, int title, @Nullable String minimum, @Nullable String maximum) {
        boolean unrestricted = minimum == null && maximum == null;
        String value;
        if (unrestricted) value = getString(R.string.search_tag_any);
        else if (minimum == null) value = getString(R.string.search_filter_range_maximum, maximum);
        else if (maximum == null) value = getString(R.string.search_filter_range_minimum, minimum);
        else if (minimum.equals(maximum)) value = minimum;
        else value = getString(R.string.search_filter_range_between, minimum, maximum);
        setFilterRowSummary(findViewById(id), getString(title), value, unrestricted);
    }

    private void setFilterRowSummary(TextView row, String title, String value, boolean muted) {
        CharSequence detail = value;
        if (muted) {
            SpannableString secondary = new SpannableString(value);
            secondary.setSpan(new ForegroundColorSpan(
                MaterialColors.getColor(row, com.google.android.material.R.attr.colorOnSurfaceVariant)),
                0, secondary.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            detail = secondary;
        }
        row.setText(TextUtils.expandTemplate(getText(R.string.search_filter_row_summary), title, detail));
    }

    public String tagTypeLabel(TagType type) {
        int[] titles = {R.string.tags, R.string.parodies, R.string.characters, R.string.tags,
            R.string.artists, R.string.groups, R.string.languages, R.string.categories};
        return getString(titles[type.getId()]);
    }

    private void updateCandidateVisibility() {
        findViewById(R.id.search_suggestions_card).setVisibility(candidateLimit == 0 ? View.GONE : View.VISIBLE);
        boolean hasCandidates = false;
        for (TagType type : CANDIDATE_TYPES) {
            boolean selected = candidateType.equals(type);
            getGroup(type).setVisibility(selected ? View.VISIBLE : View.GONE);
            ((Chip) groupHeaders[type.getId()]).setChecked(selected);
        }
        for (ChipTag chip : tags) {
            Tag tag = chip.getTag();
            if (!canExclude(tag.getType())) continue;
            boolean visible = (customCandidates.containsKey(chip)
                || (candidateRanks.getOrDefault(chip, Integer.MAX_VALUE) < candidateLimit && !isAutomaticRule(chip)))
                && !hiddenCandidates.contains(candidateKey(tag));
            chip.setVisibility(visible ? View.VISIBLE : View.GONE);
            if (visible && candidateType.equals(tag.getType())) hasCandidates = true;
        }
        findViewById(R.id.search_no_candidates).setVisibility(
            candidateLimit > 0 && loadedCandidateLimits.getOrDefault(candidateType, 0) >= candidateLimit
                && !hasCandidates ? View.VISIBLE : View.GONE);
    }

    private void bindRangeToggle(int toggleId, int rangeId, boolean expanded) {
        TextView toggle = findViewById(toggleId);
        View range = findViewById(rangeId);
        range.findViewById(R.id.title).setVisibility(View.GONE);
        range.setVisibility(expanded ? View.VISIBLE : View.GONE);
        decorateSection(toggle, expanded);
        toggle.setOnClickListener(view -> toggleSection(toggle, range));
    }

    private void toggleSection(TextView header, View section) {
        boolean expand = section.getVisibility() != View.VISIBLE;
        section.setVisibility(expand ? View.VISIBLE : View.GONE);
        decorateSection(header, expand);
    }

    private void decorateSection(TextView header, boolean expanded) {
        setFilterRowChevron(header, expanded);
        ViewCompat.setStateDescription(header, getString(expanded
            ? R.string.search_filter_expanded : R.string.search_filter_collapsed));
    }

    private void setFilterRowChevron(TextView header, boolean expanded) {
        header.setCompoundDrawablesRelativeWithIntrinsicBounds(0, 0,
            expanded ? R.drawable.ic_comment_chevron_down : R.drawable.ic_keyboard_arrow_right, 0);
        TextViewCompat.setCompoundDrawableTintList(header, ColorStateList.valueOf(
            MaterialColors.getColor(header, com.google.android.material.R.attr.colorOnSurfaceVariant)));
    }

    private void showSortOptions() {
        SortType[] types = SortType.values();
        CharSequence[] labels = new CharSequence[types.length];
        for (int index = 0; index < types.length; index++) labels[index] = getString(types[index].getNameId());
        new MaterialAlertDialogBuilder(this).setTitle(R.string.sort_select_type)
            .setSingleChoiceItems(labels, sortType.ordinal(), (dialog, index) -> {
                sortType = types[index];
                updateFilterSummary();
                dialog.dismiss();
            }).setNegativeButton(R.string.cancel, null).show();
    }

    private void refreshTagLabels() {
        long generation = ++tagLabelGeneration;
        ArrayList<Integer> ids = new ArrayList<>();
        for (ChipTag chip : tags) {
            if (chip.getTag().getId() > 0) ids.add(chip.getTag().getId());
        }
        if (ids.isEmpty()) return;
        Locale locale = TagLanguage.current(this);
        try {
            tagLoader.execute(() -> {
                Map<Integer, String> names;
                try {
                    names = Queries.TagTable.getDisplayNames(ids, locale);
                } catch (RuntimeException error) {
                    LogUtility.w("Could not load search tag translations", error);
                    names = Collections.emptyMap();
                }
                Map<Integer, String> displayNames = names;
                runOnUiThread(() -> {
                    if (isFinishing() || isDestroyed() || generation != tagLabelGeneration
                        || !locale.equals(TagLanguage.current(this))) return;
                    for (ChipTag chip : tags) {
                        Tag tag = chip.getTag();
                        chip.setText(TagLabel.format(chip, tag.getName(), displayNames.get(tag.getId())));
                    }
                    updateFilterSummary();
                });
            });
        } catch (java.util.concurrent.RejectedExecutionException ignored) {
            // The activity was destroyed before the refresh could be scheduled.
        }
    }

    private void applyManualTagStatus(ChipTag chip, TagStatus status) {
        int tagId = chip.getTag().getId();
        if (tagId == exactTagId && status != TagStatus.ACCEPTED) exactTagId = 0;
        if (tagId > 0) manualTagDecisions.add(tagId);
        onlineChips.remove(chip);
        onlineMergedChips.remove(chip);
        localRuleChips.remove(chip);
        chip.changeStatus(status);
        if (status == TagStatus.DEFAULT) selectedTagOrder.remove(chip);
        else selectedTagOrder.add(chip);
    }

    private void clearManualCondition(ChipTag chip) {
        int id = chip.getTag().getId();
        if (id == exactTagId) exactTagId = 0;
        manualTagDecisions.remove(id);
        selectedTagOrder.remove(chip);
        if (localExclusionIds.contains(id)) {
            chip.changeStatus(TagStatus.AVOIDED);
            localRuleChips.add(chip);
            return;
        }
        boolean accountExcludes = onlineRuleIds.contains(id)
            && Login.currentOnlineTagScope(onlineChipsIdentity, onlineChipsRevision) != null;
        chip.changeStatus(accountExcludes ? TagStatus.AVOIDED : TagStatus.DEFAULT);
        if (accountExcludes) onlineMergedChips.add(chip);
    }

    private void clearSearchFilters() {
        for (ChipTag chip : onlineChips) {
            getGroup(chip.getTag().getType()).removeView(chip);
            tags.remove(chip);
        }
        onlineChips.clear();
        onlineMergedChips.clear();
        onlineRuleIds.clear();
        onlineChipsIdentity = null;
        onlineChipsRevision = -1;
        manualTagDecisions.clear();
        exactTagId = 0;
        exactTagMatching = Global.isExactTagMatch();
        MaterialSwitch exactToggle = findViewById(R.id.search_exact_tag_switch);
        exactToggle.setChecked(exactTagMatching);
        selectedTagOrder.clear();
        for (ChipTag chip : tags) {
            if (localExclusionIds.contains(chip.getTag().getId())) {
                chip.changeStatus(TagStatus.AVOIDED);
                localRuleChips.add(chip);
            } else if (!localRuleChips.contains(chip)) chip.changeStatus(TagStatus.DEFAULT);
        }
        ranges = new Ranges();
        initRanges();
        advanced = false;
        showAllSelected = false;
        updateFilterSummary();
        synchronizeOnlineSearchTags();
    }

    private void removeStaleOnlineTags() {
        if (onlineChipsIdentity == null || (Login.isAccountTagEnabled()
            && Objects.equals(onlineChipsIdentity, Login.currentOnlineTagsIdentity())
            && onlineChipsRevision == Login.currentOnlineTagsRevision())) return;
        for (ChipTag chip : onlineChips) {
            getGroup(chip.getTag().getType()).removeView(chip);
            tags.remove(chip);
        }
        for (ChipTag chip : onlineMergedChips) chip.changeStatus(TagStatus.DEFAULT);
        onlineChips.clear();
        onlineMergedChips.clear();
        onlineRuleIds.clear();
        onlineChipsIdentity = null;
        onlineChipsRevision = -1;
        updateFilterSummary();
    }

    private final class TagSuggestionAdapter extends ArrayAdapter<TagSuggestion> {
        private final TagType type;
        private final AppCompatAutoCompleteTextView entry;
        private final Filter filter = new Filter() {
            @Override
            protected FilterResults performFiltering(CharSequence constraint) {
                FilterResults results = new FilterResults();
                Locale locale = TagLanguage.current(SearchActivity.this);
                List<TagSuggestion> suggestions = constraint == null || constraint.length() == 0
                    ? Collections.emptyList() : findSuggestions(constraint.toString(), locale);
                results.values = new TagSuggestionResults(locale, suggestions);
                results.count = suggestions.size();
                return results;
            }

            @Override
            protected void publishResults(CharSequence constraint, FilterResults results) {
                if (!Objects.equals(constraint == null ? "" : constraint.toString(), entry.getText().toString())) return;
                TagSuggestionResults result = (TagSuggestionResults) results.values;
                if (result == null || !result.locale.equals(TagLanguage.current(SearchActivity.this))) return;
                clear();
                addAll(result.suggestions);
                if (results.count > 0) notifyDataSetChanged();
                else notifyDataSetInvalidated();
            }

            @Override
            public CharSequence convertResultToString(Object resultValue) {
                return ((TagSuggestion) resultValue).getTag().getName();
            }

        private List<TagSuggestion> findSuggestions(String query, Locale locale) {
            if (type != null) return Queries.TagTable.getTagSuggestions(type, query, locale);
            ArrayList<TagSuggestion> matches = new ArrayList<>();
            for (TagType candidate : CANDIDATE_TYPES) {
                List<TagSuggestion> typed = Queries.TagTable.getTagSuggestions(candidate, query, locale);
                matches.addAll(typed.subList(0, Math.min(typed.size(), 6)));
            }
            matches.sort(Comparator.<TagSuggestion>comparingInt(suggestion ->
                query.equalsIgnoreCase(suggestion.getTag().getName())
                    || query.equalsIgnoreCase(suggestion.getDisplayName()) ? 0 : 1)
                .thenComparing(Comparator.comparingInt((TagSuggestion suggestion) ->
                    suggestion.getTag().getCount()).reversed()));
            return matches;
        }
        };

        TagSuggestionAdapter(TagType type, AppCompatAutoCompleteTextView entry) {
            super(SearchActivity.this, R.layout.search_tag_suggestion);
            this.type = type;
            this.entry = entry;
        }

        @NonNull
        @Override
        public View getView(int position, View convertView, @NonNull ViewGroup parent) {
            TextView row = convertView == null
                ? (TextView) LayoutInflater.from(getContext()).inflate(R.layout.search_tag_suggestion, parent, false)
                : (TextView) convertView;
            TagSuggestion suggestion = getItem(position);
            if (suggestion == null) {
                row.setText(null);
            } else {
                Tag tag = suggestion.getTag();
                CharSequence label = TagLabel.format(parent, tag.getName(), suggestion.getDisplayName());
                row.setText(type != null ? label
                    : getString(R.string.search_editor_label_value, label, tagTypeLabel(tag.getType())));
            }
            return row;
        }

        @Override
        public Filter getFilter() {
            return filter;
        }
    }

    private static final class TagSuggestionResults {
        final Locale locale;
        final List<TagSuggestion> suggestions;

        TagSuggestionResults(Locale locale, List<TagSuggestion> suggestions) {
            this.locale = locale;
            this.suggestions = suggestions;
        }
    }

    private void loadTag(TagType type) {
        if (tagEntry == null) tagEntry = new TagEntryDialog(type, false);
    }

    private ChipGroup getGroup(TagType type) {
        return groups[type.getId()];
    }

    private boolean isResolvingTagEntry() {
        return tagEntry != null && tagEntry.lookup != null;
    }

    private void addSearchTag(Tag tag, TagStatus status) {
        ChipTag existing = findTagChip(tag);
        if (existing != null) {
            if (tag.getId() > 0) existing.refreshTag(tag);
            applyManualTagStatus(existing, status);
            advanced = true;
            updateFilterSummary();
            refreshTagLabels();
            return;
        }
        tag.setStatus(status);
        ChipTag added = addChipTag(tag, canExclude(tag.getType()));
        applyManualTagStatus(added, status);
        advanced = true;
        updateFilterSummary();
        refreshTagLabels();
    }

    private final class TagEntryDialog {
        private final boolean recommendation;
        private final TagType fallbackType;
        private final AppCompatAutoCompleteTextView entry;
        private final TextInputLayout input;
        private final TagSuggestionAdapter suggestions;
        private final AlertDialog dialog;
        private Tag selected;
        private Future<?> lookup;

        TagEntryDialog(TagType type, boolean recommendation) {
            this.recommendation = recommendation;
            fallbackType = type == null ? (candidateLimit == 0 ? TagType.TAG : candidateType) : type;
            View content = getLayoutInflater().inflate(
                R.layout.autocomplete_entry, findViewById(R.id.appbar), false);
            entry = content.findViewById(R.id.edit);
            input = content.findViewById(R.id.autocomplete_input);
            input.setEndIconMode(TextInputLayout.END_ICON_CLEAR_TEXT);
            if (recommendation) input.setHelperText(tagTypeLabel(type));
            suggestions = new TagSuggestionAdapter(type, entry);
            entry.setAdapter(suggestions);
            entry.addTextChangedListener(new TextWatcher() {
                @Override public void beforeTextChanged(CharSequence text, int start, int count, int after) {}
                @Override public void onTextChanged(CharSequence text, int start, int before, int count) {
                    selected = null;
                    input.setError(null);
                }
                @Override public void afterTextChanged(Editable text) {}
            });
            entry.setOnItemClickListener((parent, view, position, id) -> {
                Object item = parent.getItemAtPosition(position);
                selected = item instanceof TagSuggestion ? ((TagSuggestion) item).getTag() : null;
            });
            entry.setOnEditorActionListener((view, actionId, event) -> {
                if (actionId != EditorInfo.IME_ACTION_SEND) return false;
                resolve(TagStatus.ACCEPTED);
                return true;
            });
            MaterialAlertDialogBuilder builder = new MaterialAlertDialogBuilder(SearchActivity.this)
                .setView(content)
                .setTitle(recommendation ? R.string.search_add_recommendation : R.string.search_add_condition)
                .setPositiveButton(recommendation ? R.string.add : R.string.search_tag_include, null)
                .setNegativeButton(R.string.cancel, null);
            if (!recommendation) builder.setNeutralButton(R.string.search_tag_exclude, null);
            dialog = builder.create();
            Window window = dialog.getWindow();
            if (window != null) {
                window.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_VISIBLE
                    | WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
            }
            entry.requestFocus();
            dialog.show();
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(view -> resolve(TagStatus.ACCEPTED));
            if (!recommendation) dialog.getButton(AlertDialog.BUTTON_NEUTRAL)
                .setOnClickListener(view -> resolve(TagStatus.AVOIDED));
            dialog.getButton(AlertDialog.BUTTON_NEGATIVE).setOnClickListener(view -> dismiss());
            dialog.setOnCancelListener(ignored -> retire());
            dialog.setOnDismissListener(ignored -> retire());
        }

        private void refreshSuggestions() {
            if (lookup != null || !dialog.isShowing() || entry.length() == 0) return;
            String query = entry.getText().toString();
            suggestions.getFilter().filter(query, count -> {
                if (tagEntry == this && lookup == null && dialog.isShowing() && entry.hasFocus()
                    && query.equals(entry.getText().toString()) && count > 0) entry.showDropDown();
            });
        }

        private void resolve(TagStatus status) {
            if (tagEntry != this || lookup != null || isFinishing() || isDestroyed()) return;
            String entered = entry.getText().toString();
            int selectedId = selected != null && selected.getName().equals(entered) ? selected.getId() : 0;
            TagType type = selectedId > 0 ? selected.getType() : fallbackType;
            String name = entered.trim();
            if (!TagCatalog.isCanonicalName(name)) {
                input.setError(getString(R.string.search_tag_invalid_name));
                return;
            }
            input.setError(null);
            entry.dismissDropDown();
            input.setEnabled(false);
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setEnabled(false);
            if (!recommendation) dialog.getButton(AlertDialog.BUTTON_NEUTRAL).setEnabled(false);
            lookup = tagLoader.submit(() -> {
                Tag tag = null;
                boolean failed = false;
                try {
                    tag = selectedId > 0 ? Queries.TagTable.getTagById(selectedId)
                        : Queries.TagTable.searchTypedName(name, type);
                    failed = selectedId > 0 && (tag == null || !tag.getType().equals(type));
                } catch (SQLiteException | IllegalStateException error) {
                    failed = true;
                    LogUtility.w("Could not resolve a search tag", error);
                }
                Tag resolved = tag;
                boolean unavailable = failed;
                runOnUiThread(() -> complete(resolved, name, type, status, unavailable));
            });
        }

        private void complete(Tag tag, String name, TagType type, TagStatus status, boolean unavailable) {
            if (tagEntry != this || lookup == null) return;
            lookup = null;
            if (isFinishing() || isDestroyed() || !dialog.isShowing()) return;
            if (unavailable) {
                input.setEnabled(true);
                dialog.getButton(AlertDialog.BUTTON_POSITIVE).setEnabled(true);
                if (!recommendation) dialog.getButton(AlertDialog.BUTTON_NEUTRAL).setEnabled(true);
                entry.requestFocus();
                input.setError(getString(R.string.search_tag_resolve_failed));
                return;
            }
            Tag resolved = tag != null ? tag
                : new Tag(name.toLowerCase(Locale.US), 0, SpecialTagIds.INVALID_ID, type, status);
            inputMethodManager.hideSoftInputFromWindow(entry.getWindowToken(), InputMethodManager.HIDE_NOT_ALWAYS);
            dismiss();
            if (recommendation) addRecommendation(resolved);
            else addSearchTag(resolved, status);
        }

        private void dismiss() {
            retire();
            entry.dismissDropDown();
            dialog.dismiss();
        }

        private void retire() {
            if (tagEntry == this) tagEntry = null;
            if (lookup != null) lookup.cancel(false);
            lookup = null;
        }
    }

    @Override
    public boolean onCreateOptionsMenu(Menu menu) {
        getMenuInflater().inflate(R.menu.search, menu);
        MenuItem filterItem = menu.findItem(R.id.view_groups);
        menu.findItem(R.id.search_clear_history).setVisible(adapter.getItemCount() > 0);
        if (filtersVisible) {
            filterItem.setIcon(R.drawable.ic_toolbar_close);
            filterItem.setTitle(R.string.search_hide_filters);
        } else if (activeFilterCount > 0) {
            filterItem.setIcon(R.drawable.ic_filter_list_active);
            filterItem.setTitle(getString(R.string.search_filter_section_count,
                getString(R.string.search_show_filters), activeFilterCount));
        } else {
            filterItem.setIcon(R.drawable.ic_nav_filter);
            filterItem.setTitle(R.string.search_show_filters);
        }
        Utility.tintMenu(this, menu);
        return super.onCreateOptionsMenu(menu);

    }

    @Override
    public boolean onPrepareOptionsMenu(Menu menu) {
        MenuItem clearHistory = menu.findItem(R.id.search_clear_history);
        if (clearHistory != null) clearHistory.setVisible(adapter != null && adapter.getItemCount() > 0);
        return super.onPrepareOptionsMenu(menu);
    }

    @Override
    public boolean onOptionsItemSelected(MenuItem item) {
        if (item.getItemId() == android.R.id.home) {
            finish();
            return true;
        } else if (item.getItemId() == R.id.view_groups) {
            setFiltersVisible(!filtersVisible);
            return true;
        } else if (item.getItemId() == R.id.search_saved_plans) {
            startActivity(new Intent(this, BookmarkActivity.class));
            return true;
        } else if (item.getItemId() == R.id.search_clear_history) {
            new MaterialAlertDialogBuilder(this)
                .setTitle(R.string.search_history_clear)
                .setMessage(R.string.clear_this_list)
                .setNegativeButton(R.string.cancel, null)
                .setPositiveButton(R.string.delete, (dialog, which) -> adapter.clear())
                .show();
            return true;
        }
        return super.onOptionsItemSelected(item);
    }

    private void applyFilterVisibility() {
        findViewById(R.id.groups).setVisibility(filtersVisible ? View.VISIBLE : View.GONE);
        findViewById(R.id.search_actions).setVisibility(filtersVisible ? View.VISIBLE : View.GONE);
        findViewById(R.id.recycler).setVisibility(filtersVisible ? View.GONE : View.VISIBLE);
    }

    private void setFiltersVisible(boolean visible) {
        filtersVisible = visible;
        applyFilterVisibility();
        updateFilterSummary();
        invalidateOptionsMenu();
        if (visible) {
            searchBar.hide();
            scheduleCandidatePreload();
        }
    }


}
