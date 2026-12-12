// NReader modifications by TheSkyC (2026); see NOTICE.
package com.theskyc.nreader;

import android.os.Bundle;
import android.os.CancellationSignal;
import android.widget.ProgressBar;
import android.widget.TextView;
import android.view.View;
import android.view.ViewGroup;
import android.view.LayoutInflater;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.fragment.app.Fragment;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.google.android.material.button.MaterialButtonToggleGroup;
import com.theskyc.nreader.api.source.SourcePage;
import com.theskyc.nreader.api.source.SourceId;
import com.theskyc.nreader.api.source.SourceWorkSummary;
import com.theskyc.nreader.api.source.WorkDetailRoute;
import com.theskyc.nreader.api.source.jm.JmBrowseMode;
import com.theskyc.nreader.api.source.jm.JmCataloguePage;
import com.theskyc.nreader.api.source.jm.JmComicSource;
import com.theskyc.nreader.adapters.SourceWorkAdapter;
import com.theskyc.nreader.components.widgets.CustomGridLayoutManager;
import com.theskyc.nreader.settings.Global;
import com.theskyc.nreader.settings.AccountRuntime;
import com.theskyc.nreader.settings.AccountVault;
import com.theskyc.nreader.settings.AuthStore;
import com.theskyc.nreader.utility.LogUtility;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;

/** Public JM catalogue and keyword-search entry point. */
public final class JmExploreFragment extends Fragment {
    public static final String EXTRA_SEARCH_QUERY = "source.jm.search_query";
    private static final String QUERY_STATE = "jm.explore.query";
    private static final String MODE_STATE = "jm.explore.mode";
    private static final String PAGE_COUNT_STATE = "jm.explore.page_count";
    private static final String ANCHOR_WORK_ID_STATE = "jm.explore.anchor_work_id";
    private static final String ANCHOR_POSITION_STATE = "jm.explore.anchor_position";
    private static final String ANCHOR_OFFSET_STATE = "jm.explore.anchor_offset";
    private static final ExecutorService REQUESTS = Executors.newSingleThreadExecutor();

    private final AtomicInteger generation = new AtomicInteger();
    @Nullable private View rootView;
    private RecyclerView recycler;
    private final List<SourceWorkSummary> works = new ArrayList<>();
    private JmComicSource source;
    @Nullable private String activeJmAccountId;
    private long accountIdentityGeneration;
    private SourceWorkAdapter workAdapter;
    private LinearLayoutManager layoutManager;
    private RecyclerView.OnScrollListener scrollListener;
    private MaterialButtonToggleGroup browseModes;
    private android.view.View stateView;
    private TextView stateText;
    private ProgressBar stateProgress;
    private ProgressBar pageProgress;
    @Nullable private CancellationSignal requestSignal;
    @Nullable private String continuation;
    private String query = "";
    private JmBrowseMode browseMode = JmBrowseMode.LATEST;
    private boolean loading;
    private boolean requestFailed;
    private boolean active;
    private boolean accountRefreshPending;
    private boolean pageRequestPendingAfterActivation;
    private int loadedPages;
    private int restorePageCount;
    @Nullable private String restoreWorkId;
    private int restorePosition = RecyclerView.NO_POSITION;
    private int restoreOffset;

    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container,
                             @Nullable Bundle savedInstanceState) {
        rootView = inflater.inflate(R.layout.fragment_jm_explore_controls, container, false);
        source = createSource();
        activeJmAccountId = readActiveJmAccountId();
        accountIdentityGeneration = AuthStore.identityGeneration();

        MainActivity host = (MainActivity) requireActivity();
        recycler = host.sourceRecyclerView();
        browseModes = findViewById(R.id.jm_browse_modes);
        stateView = findViewById(R.id.jm_state);
        stateText = findViewById(R.id.jm_state_text);
        stateProgress = findViewById(R.id.jm_progress);
        pageProgress = findViewById(R.id.jm_page_progress);
        layoutManager = (androidx.recyclerview.widget.LinearLayoutManager) recycler.getLayoutManager();
        workAdapter = new SourceWorkAdapter(works, work -> {
            android.content.Intent intent = new android.content.Intent(requireContext(), WorkDetailHostActivity.class);
            new WorkDetailRoute(work.key(), null, null).writeTo(intent);
            intent.putExtra(WorkDetailHostActivity.EXTRA_WORK_ID, work.key().nativeId());
            intent.putExtra(WorkDetailHostActivity.EXTRA_TITLE, work.title());
            intent.putExtra(WorkDetailHostActivity.EXTRA_COVER_URL,
                work.cover() == null ? null : work.cover().toString());
            startActivity(intent);
        });
        scrollListener = new RecyclerView.OnScrollListener() {
            @Override
            public void onScrolled(@NonNull RecyclerView view, int dx, int dy) {
                if (dy <= 0 || layoutManager == null || loading || continuation == null || requestFailed) return;
                int lastVisible = layoutManager.findLastVisibleItemPosition();
                if (lastVisible >= workAdapter.getItemCount() - 5) loadNextPage(false);
            }
        };
        activate();

        if (savedInstanceState != null) {
            query = savedInstanceState.getString(QUERY_STATE, "");
            browseMode = savedInstanceState.getInt(MODE_STATE, 0) == 1
                ? JmBrowseMode.POPULAR : JmBrowseMode.LATEST;
            restorePageCount = Math.max(1, savedInstanceState.getInt(PAGE_COUNT_STATE, 1));
            restoreWorkId = savedInstanceState.getString(ANCHOR_WORK_ID_STATE);
            restorePosition = savedInstanceState.getInt(ANCHOR_POSITION_STATE, RecyclerView.NO_POSITION);
            restoreOffset = savedInstanceState.getInt(ANCHOR_OFFSET_STATE, 0);
        } else {
            query = requireActivity().getIntent().getStringExtra(EXTRA_SEARCH_QUERY);
            if (query == null) query = "";
        }
        browseModes.check(browseMode == JmBrowseMode.POPULAR ? R.id.jm_popular : R.id.jm_latest);
        browseModes.addOnButtonCheckedListener((group, checkedId, isChecked) -> {
            if (!isChecked) return;
            browseMode = checkedId == R.id.jm_popular ? JmBrowseMode.POPULAR : JmBrowseMode.LATEST;
            refreshCatalogue();
        });
        findViewById(R.id.jm_retry).setOnClickListener(view -> {
            if (works.isEmpty()) refreshCatalogue();
            else {
                requestFailed = false;
                loadNextPage(false);
            }
        });
        refreshCatalogue(savedInstanceState != null);
        return rootView;
    }

    private <T extends View> T findViewById(int id) {
        return rootView.findViewById(id);
    }

    @NonNull
    private JmComicSource createSource() {
        return JmComicSource.create(Global.getClient(requireContext()), AccountRuntime.activeJmSession());
    }

    @Nullable
    private String readActiveJmAccountId() {
        AccountVault.Account account = AccountRuntime.activeAccount(SourceId.JMCOMIC);
        return account == null ? null : account.id;
    }

    private final Runnable accountIdentityObserver = this::syncActiveAccount;

    @Override
    public void onStart() {
        super.onStart();
        AuthStore.observeIdentityChanges(accountIdentityObserver);
        syncActiveAccount();
    }

    @Override
    public void onStop() {
        AuthStore.removeIdentityObserver(accountIdentityObserver);
        super.onStop();
    }

    private void syncActiveAccount() {
        long currentGeneration = AuthStore.identityGeneration();
        if (currentGeneration < 0) return;
        String currentAccountId = readActiveJmAccountId();
        if (currentGeneration == accountIdentityGeneration
            && Objects.equals(currentAccountId, activeJmAccountId)) return;
        accountIdentityGeneration = currentGeneration;
        activeJmAccountId = currentAccountId;
        source = createSource();
        if (rootView != null) {
            if (active) refreshCatalogue();
            else accountRefreshPending = true;
        }
    }

    public void refresh() {
        if (rootView != null) refreshCatalogue();
    }

    public void search(@NonNull String submittedQuery) {
        String normalized = submittedQuery.trim();
        if (normalized.length() > 256) return;
        query = normalized;
        if (rootView != null) refreshCatalogue();
    }

    @NonNull
    public String query() {
        return query;
    }

    @Override
    public void onSaveInstanceState(@NonNull Bundle outState) {
        super.onSaveInstanceState(outState);
        outState.putString(QUERY_STATE, query);
        outState.putInt(MODE_STATE, browseMode == JmBrowseMode.POPULAR ? 1 : 0);
        int firstVisible = layoutManager == null ? RecyclerView.NO_POSITION
            : layoutManager.findFirstVisibleItemPosition();
        View firstView = firstVisible == RecyclerView.NO_POSITION || layoutManager == null
            ? null : layoutManager.findViewByPosition(firstVisible);
        boolean restoringPosition = restorePosition != RecyclerView.NO_POSITION || restoreWorkId != null;
        outState.putInt(PAGE_COUNT_STATE, restoringPosition
            ? Math.max(restorePageCount, loadedPages) : Math.max(1, loadedPages));
        outState.putString(ANCHOR_WORK_ID_STATE, restoringPosition ? restoreWorkId
            : firstVisible >= 0 && firstVisible < works.size()
                ? works.get(firstVisible).key().nativeId() : null);
        outState.putInt(ANCHOR_POSITION_STATE,
            restoringPosition ? restorePosition : firstVisible);
        outState.putInt(ANCHOR_OFFSET_STATE, restoringPosition || firstView == null
            ? restoreOffset : layoutManager.getDecoratedTop(firstView) - recycler.getPaddingTop());
    }

    @Override
    public void onDestroyView() {
        generation.incrementAndGet();
        CancellationSignal signal = requestSignal;
        if (signal != null) signal.cancel();
        requestSignal = null;
        RecyclerView sourceRecycler = recycler;
        rootView = null;
        if (sourceRecycler != null && scrollListener != null) {
            sourceRecycler.removeOnScrollListener(scrollListener);
        }
        active = false;
        accountRefreshPending = false;
        scrollListener = null;
        if (sourceRecycler != null && workAdapter != null && sourceRecycler.getAdapter() == workAdapter
            && isAdded()) ((MainActivity) requireActivity()).restoreNhentaiAdapter();
        recycler = null;
        layoutManager = null;
        super.onDestroyView();
    }

    public void activate() {
        if (recycler != null && workAdapter != null) {
            ((MainActivity) requireActivity()).setRecyclerPaddingForJm(true);
            recycler.setAdapter(workAdapter);
            if (!active && scrollListener != null) recycler.addOnScrollListener(scrollListener);
            active = true;
            if (accountRefreshPending) {
                accountRefreshPending = false;
                pageRequestPendingAfterActivation = false;
                refreshCatalogue();
            } else if (pageRequestPendingAfterActivation) {
                pageRequestPendingAfterActivation = false;
                loadNextPage(works.isEmpty());
            }
        }
    }

    public void deactivate() {
        if (loading) {
            CancellationSignal signal = requestSignal;
            if (signal != null) signal.cancel();
            generation.incrementAndGet();
            requestSignal = null;
            loading = false;
            pageProgress.setVisibility(View.GONE);
            pageRequestPendingAfterActivation = true;
            ((MainActivity) requireActivity()).finishSourceRefresh();
        }
        if (recycler != null && workAdapter != null && recycler.getAdapter() == workAdapter) {
            ((MainActivity) requireActivity()).restoreNhentaiAdapter();
        }
        if (recycler != null && scrollListener != null) recycler.removeOnScrollListener(scrollListener);
        active = false;
    }

    private void refreshCatalogue() {
        refreshCatalogue(false);
    }

    private void refreshCatalogue(boolean restoreSavedPosition) {
        CancellationSignal oldSignal = requestSignal;
        if (oldSignal != null) oldSignal.cancel();
        loading = false;
        int oldSize = works.size();
        works.clear();
        if (oldSize > 0) workAdapter.notifyItemRangeRemoved(0, oldSize);
        continuation = "1";
        loadedPages = 0;
        if (!restoreSavedPosition) {
            restorePageCount = 0;
            restoreWorkId = null;
            restorePosition = RecyclerView.NO_POSITION;
            restoreOffset = 0;
        }
        requestFailed = false;
        ((MainActivity) requireActivity()).finishSourceRefresh();
        loadNextPage(true);
    }

    private void loadNextPage(boolean firstPage) {
        if (loading || continuation == null) return;
        final int page;
        try {
            page = Integer.parseInt(continuation);
        } catch (NumberFormatException invalidContinuation) {
            continuation = null;
            showError();
            return;
        }
        int requestGeneration = generation.incrementAndGet();
        CancellationSignal signal = new CancellationSignal();
        requestSignal = signal;
        loading = true;
        requestFailed = false;
        showLoading(firstPage);
        String requestQuery = query;
        JmBrowseMode requestMode = browseMode;
        JmComicSource requestSource = source;
        REQUESTS.execute(() -> {
            JmCataloguePage result;
            try {
                result = requestQuery.isEmpty()
                    ? requestSource.browse(requestMode, page, signal)
                    : requestSource.search(requestQuery, page, signal);
            } catch (IOException | RuntimeException failure) {
                if (isAdded()) requireActivity().runOnUiThread(() -> onPageFailed(requestGeneration, failure));
                return;
            }
            if (isAdded()) requireActivity().runOnUiThread(() -> onPageLoaded(requestGeneration, result));
        });
    }

    private void onPageLoaded(int requestGeneration, @NonNull JmCataloguePage result) {
        if (requestGeneration != generation.get() || !isAdded()) return;
        loading = false;
        requestSignal = null;
        ((MainActivity) requireActivity()).finishSourceRefresh();
        SourcePage<SourceWorkSummary> page = result.page();
        if (result.redirectWork() != null) {
            android.content.Intent intent = new android.content.Intent(requireContext(), WorkDetailHostActivity.class);
            new WorkDetailRoute(result.redirectWork(), null, null).writeTo(intent);
            intent.putExtra(WorkDetailHostActivity.EXTRA_WORK_ID, result.redirectWork().nativeId());
            startActivity(intent);
            return;
        }
        continuation = page.continuation();
        loadedPages++;
        int start = works.size();
        works.addAll(page.items());
        workAdapter.notifyItemRangeInserted(start, page.items().size());
        requestFailed = false;
        pageProgress.setVisibility(View.GONE);
        if (restorePosition != RecyclerView.NO_POSITION || restoreWorkId != null) {
            if (loadedPages < restorePageCount && continuation != null) {
                loadNextPage(false);
                return;
            }
            int anchorPosition = findWorkPosition(restoreWorkId);
            if (restoreWorkId != null && anchorPosition < 0 && continuation != null
                && loadedPages < restorePageCount + 2) {
                loadNextPage(false);
                return;
            }
            restoreSavedPosition(anchorPosition);
        }
        if (works.isEmpty()) showEmpty();
        else stateView.setVisibility(View.GONE);
    }

    private int findWorkPosition(@Nullable String workId) {
        if (workId == null) return RecyclerView.NO_POSITION;
        for (int position = 0; position < works.size(); position++) {
            if (workId.equals(works.get(position).key().nativeId())) return position;
        }
        return RecyclerView.NO_POSITION;
    }

    private void restoreSavedPosition(int anchorPosition) {
        if (restorePosition == RecyclerView.NO_POSITION && restoreWorkId == null) return;
        int position = anchorPosition >= 0 ? anchorPosition
            : Math.max(0, Math.min(restorePosition, Math.max(0, works.size() - 1)));
        int offset = restoreOffset;
        restoreWorkId = null;
        restorePosition = RecyclerView.NO_POSITION;
        restorePageCount = 0;
        recycler.post(() -> layoutManager.scrollToPositionWithOffset(position, offset));
    }

    private void onPageFailed(int requestGeneration, @NonNull Throwable failure) {
        if (requestGeneration != generation.get() || !isAdded()) return;
        loading = false;
        requestSignal = null;
        ((MainActivity) requireActivity()).finishSourceRefresh();
        requestFailed = true;
        pageProgress.setVisibility(View.GONE);
        LogUtility.w("Unable to load a JM catalogue page", failure);
        showError();
    }

    private void showLoading(boolean firstPage) {
        if (!firstPage && !works.isEmpty()) {
            stateView.setVisibility(View.GONE);
            pageProgress.setVisibility(View.VISIBLE);
            return;
        }
        stateView.setVisibility(View.VISIBLE);
        stateProgress.setVisibility(View.VISIBLE);
        stateText.setText("");
        findViewById(R.id.jm_retry).setVisibility(View.GONE);
    }

    private void showError() {
        stateView.setVisibility(View.VISIBLE);
        stateProgress.setVisibility(View.GONE);
        stateText.setText(R.string.jmcomic_load_failed);
        findViewById(R.id.jm_retry).setVisibility(View.VISIBLE);
    }

    private void showEmpty() {
        stateView.setVisibility(View.VISIBLE);
        stateProgress.setVisibility(View.GONE);
        stateText.setText(R.string.jmcomic_no_results);
        findViewById(R.id.jm_retry).setVisibility(View.GONE);
    }

}
