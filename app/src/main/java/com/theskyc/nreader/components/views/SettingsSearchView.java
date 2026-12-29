package com.theskyc.nreader.components.views;

import android.content.res.Resources;
import android.os.Bundle;
import android.text.Editable;
import android.text.InputFilter;
import android.text.InputType;
import android.text.TextWatcher;
import android.view.MenuItem;
import android.view.View;
import android.view.inputmethod.EditorInfo;
import android.widget.TextView;

import androidx.annotation.Nullable;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.theskyc.nreader.R;
import com.theskyc.nreader.adapters.SettingsSearchAdapter;
import com.theskyc.nreader.components.widgets.InlineSearchBar;
import com.theskyc.nreader.settings.search.SettingsSearchCatalog;
import com.theskyc.nreader.settings.search.SettingsSearchIndex;
import com.theskyc.nreader.utility.LogUtility;

import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.function.Consumer;
import java.util.function.Predicate;

public final class SettingsSearchView {
    private static final ExecutorService INDEX_EXECUTOR = Executors.newSingleThreadExecutor();
    private static final String QUERY = "query";
    private static final String ANCHOR = "anchor";
    private static final String POSITION = "position";
    private static final String OFFSET = "offset";

    private final View root;
    private final InlineSearchBar searchBar;
    private final TextView message;
    private final LinearLayoutManager layout;
    private final SettingsSearchAdapter adapter;
    private final Predicate<SettingsSearchCatalog.Entry> visible;
    @Nullable private SettingsSearchIndex index;
    @Nullable private Future<?> loadTask;
    @Nullable private Bundle pendingAnchor;
    private boolean open;
    private boolean loadFailed;

    public SettingsSearchView(View root, Runnable close, Predicate<SettingsSearchCatalog.Entry> visible,
                              Consumer<SettingsSearchCatalog.Entry> openResult) {
        this.root = root;
        this.visible = visible;
        searchBar = root.findViewById(R.id.settings_search_bar);
        message = root.findViewById(R.id.settings_search_message);
        RecyclerView results = root.findViewById(R.id.settings_search_results);
        layout = new LinearLayoutManager(root.getContext());
        adapter = new SettingsSearchAdapter(openResult);
        results.setLayoutManager(layout);
        results.setAdapter(adapter);
        results.setItemAnimator(null);
        searchBar.setBackAction(close);
        searchBar.inflateMenu(R.menu.menu_settings_search_clear);
        MenuItem clear = searchBar.getMenu().findItem(R.id.clear_settings_search);
        clear.setVisible(false);
        searchBar.setOnMenuItemClickListener(item -> {
            if (item.getItemId() != R.id.clear_settings_search) return false;
            searchBar.setQuery("");
            searchBar.show();
            return true;
        });
        searchBar.getEditText().setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        searchBar.getEditText().setImeOptions(EditorInfo.IME_ACTION_SEARCH | EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING);
        searchBar.getEditText().setFilters(new InputFilter[]{new InputFilter.LengthFilter(SettingsSearchIndex.MAX_QUERY_LENGTH)});
        searchBar.getEditText().setSaveEnabled(false);
        searchBar.getEditText().setOnEditorActionListener((view, actionId, event) -> {
            if (actionId != EditorInfo.IME_ACTION_SEARCH) return false;
            hideKeyboard();
            return true;
        });
        searchBar.getEditText().addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence text, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence text, int start, int before, int count) {
                clear.setVisible(text.length() != 0);
                if (open) {
                    pendingAnchor = null;
                    render(false);
                }
            }
            @Override public void afterTextChanged(Editable text) {}
        });
        root.setVisibility(View.GONE);
    }

    public void show(@Nullable Bundle savedState, boolean focus) {
        searchBar.setQuery(savedState == null ? "" : savedState.getString(QUERY, ""));
        pendingAnchor = savedState;
        open = true;
        root.setVisibility(View.VISIBLE);
        if (focus) searchBar.show();
        if (index == null && loadTask == null) loadIndex();
        render(true);
    }

    public void refresh() {
        if (open) {
            if (index != null && pendingAnchor == null) pendingAnchor = saveState();
            render(true);
        }
    }

    public Bundle saveState() {
        Bundle state = pendingAnchor == null ? new Bundle() : new Bundle(pendingAnchor);
        state.putString(QUERY, searchBar.getQuery().toString());
        if (pendingAnchor == null) {
            int position = layout.findFirstVisibleItemPosition();
            View first = layout.findViewByPosition(position);
            if (first != null && position >= 0 && position < adapter.getItemCount()) {
                state.putString(ANCHOR, adapter.idAt(position));
                state.putInt(POSITION, position);
                state.putInt(OFFSET, layout.getDecoratedTop(first) - layout.getPaddingTop());
            }
        }
        return state;
    }

    public void hideKeyboard() {
        searchBar.hide();
    }

    public void hide() {
        open = false;
        pendingAnchor = null;
        hideKeyboard();
        searchBar.setQuery("");
        root.setVisibility(View.GONE);
    }

    public void destroy() {
        if (loadTask != null) loadTask.cancel(true);
    }

    private void loadIndex() {
        Resources resources = root.getResources();
        loadTask = INDEX_EXECUTOR.submit(() -> {
            try {
                SettingsSearchIndex loaded = new SettingsSearchIndex(SettingsSearchCatalog.load(resources));
                root.post(() -> {
                    index = loaded;
                    loadTask = null;
                    if (open) render(true);
                });
            } catch (RuntimeException error) {
                LogUtility.e("Unable to load settings search", error);
                root.post(() -> {
                    loadFailed = true;
                    loadTask = null;
                    if (open) render(true);
                });
            }
        });
    }

    private void render(boolean restore) {
        String query = searchBar.getQuery().toString();
        List<SettingsSearchIndex.Match> matches = index == null ? List.of() : index.search(query, visible);
        int text = loadFailed ? R.string.settings_search_unavailable
            : query.trim().isEmpty() ? R.string.settings_search_examples
            : index != null && matches.isEmpty() ? R.string.settings_search_empty : 0;
        message.setVisibility(text == 0 ? View.GONE : View.VISIBLE);
        if (text != 0) message.setText(text);
        adapter.show(matches, () -> {
            if (index == null || !open) return;
            if (restore && pendingAnchor != null && adapter.getItemCount() > 0) {
                int position = adapter.positionOf(pendingAnchor.getString(ANCHOR));
                if (position < 0) position = Math.min(pendingAnchor.getInt(POSITION), adapter.getItemCount() - 1);
                layout.scrollToPositionWithOffset(position, pendingAnchor.getInt(OFFSET));
            } else {
                layout.scrollToPositionWithOffset(0, 0);
            }
            pendingAnchor = null;
        });
    }
}
