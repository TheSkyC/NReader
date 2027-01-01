package com.theskyc.nreader.components.views;

import android.os.Bundle;
import android.text.BidiFormatter;
import android.text.Editable;
import android.text.InputFilter;
import android.text.InputType;
import android.text.TextWatcher;
import android.view.KeyEvent;
import android.view.LayoutInflater;
import android.view.MenuItem;
import android.view.View;
import android.view.inputmethod.EditorInfo;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.Nullable;
import androidx.appcompat.widget.PopupMenu;
import androidx.core.content.ContextCompat;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.google.android.material.chip.Chip;
import com.google.android.material.chip.ChipGroup;
import com.theskyc.nreader.R;
import com.theskyc.nreader.adapters.SettingsSearchAdapter;
import com.theskyc.nreader.components.widgets.InlineSearchBar;
import com.theskyc.nreader.settings.search.SettingsSearchCatalog;
import com.theskyc.nreader.settings.search.SettingsSearchHistory;
import com.theskyc.nreader.settings.search.SettingsSearchIndex;
import com.theskyc.nreader.settings.search.SettingsSearchLoader;
import com.theskyc.nreader.utility.LogUtility;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.Future;

public final class SettingsSearchView {
    private static final String QUERY = "query";
    private static final String ANCHOR = "anchor";
    private static final String POSITION = "position";
    private static final String OFFSET = "offset";
    private static final int PIN = 1;
    private static final int REMOVE_RECENT = 2;
    private static final int[] EXAMPLE_TITLES = {
        R.string.settings_turning, R.string.change_theme, R.string.settings_cache_management
    };

    public interface Host {
        boolean isSearchResultVisible(SettingsSearchCatalog.Entry entry);
        boolean openSearchResult(SettingsSearchCatalog.Entry entry);
        @Nullable Boolean searchSwitchChecked(SettingsSearchCatalog.Entry entry);
        @Nullable CharSequence searchResultValue(SettingsSearchCatalog.Entry entry);
        boolean toggleSearchSwitch(SettingsSearchCatalog.Entry entry);
    }

    private final View root;
    private final InlineSearchBar searchBar;
    private final TextView message;
    private final TextView suggestion;
    private final View examples;
    private final LinearLayoutManager layout;
    private final SettingsSearchAdapter adapter;
    private final Host host;
    @Nullable private SettingsSearchIndex index;
    @Nullable private SettingsSearchHistory history;
    @Nullable private Future<?> loadTask;
    @Nullable private Bundle pendingAnchor;
    @Nullable private String suggestedQuery;
    private int shownMessage = -1;
    private boolean open;
    private boolean loadFailed;

    public SettingsSearchView(View root, Runnable close, Host host) {
        this.root = root;
        this.host = host;
        searchBar = root.findViewById(R.id.settings_search_bar);
        message = root.findViewById(R.id.settings_search_message);
        suggestion = root.findViewById(R.id.settings_search_suggestion);
        suggestion.setOnClickListener(view -> {
            if (suggestedQuery != null) searchBar.setQuery(suggestedQuery);
        });
        examples = root.findViewById(R.id.settings_search_examples);
        ChipGroup exampleChips = root.findViewById(R.id.settings_search_example_chips);
        LayoutInflater inflater = LayoutInflater.from(root.getContext());
        for (int title : EXAMPLE_TITLES) {
            Chip chip = (Chip) inflater.inflate(R.layout.chip_layout, exampleChips, false);
            chip.setText(title);
            chip.setEnsureMinTouchTargetSize(true);
            chip.setOnClickListener(view -> {
                searchBar.setQuery(chip.getText());
                hideKeyboard();
            });
            exampleChips.addView(chip);
        }
        RecyclerView results = root.findViewById(R.id.settings_search_results);
        layout = new LinearLayoutManager(root.getContext());
        adapter = new SettingsSearchAdapter(this::openResult, this::toggle, this::showActions,
            host::searchSwitchChecked, host::searchResultValue, this::clearRecent);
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
        searchBar.getEditText().setInputType(InputType.TYPE_CLASS_TEXT);
        searchBar.getEditText().setImeOptions(EditorInfo.IME_ACTION_SEARCH | EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING);
        searchBar.getEditText().setFilters(new InputFilter[]{new InputFilter.LengthFilter(SettingsSearchIndex.MAX_QUERY_LENGTH)});
        searchBar.getEditText().setSaveEnabled(false);
        searchBar.getEditText().setOnEditorActionListener((view, actionId, event) -> {
            if (actionId != EditorInfo.IME_ACTION_SEARCH
                && (event == null || event.getKeyCode() != KeyEvent.KEYCODE_ENTER || event.getAction() != KeyEvent.ACTION_DOWN)) {
                return false;
            }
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
        open = false;
        if (loadTask != null) loadTask.cancel(false);
    }

    private void loadIndex() {
        loadFailed = false;
        loadTask = SettingsSearchLoader.prepare(root.getContext()).whenCompleteAsync((data, error) -> {
            loadTask = null;
            loadFailed = error != null;
            if (error == null) {
                index = data.index;
                history = data.history;
            } else {
                LogUtility.e("Unable to load settings search", error);
            }
            if (open) render(true);
        }, ContextCompat.getMainExecutor(root.getContext()));
    }

    private void render(boolean restore) {
        String query = searchBar.getQuery().toString();
        Runnable shown = () -> {
            if (index == null || !open) return;
            if (adapter.getItemCount() > 0) {
                if (restore && pendingAnchor != null) {
                    int position = adapter.positionOf(pendingAnchor.getString(ANCHOR));
                    if (position < 0) position = Math.min(pendingAnchor.getInt(POSITION), adapter.getItemCount() - 1);
                    layout.scrollToPositionWithOffset(position, pendingAnchor.getInt(OFFSET));
                } else {
                    layout.scrollToPositionWithOffset(0, 0);
                }
            }
            pendingAnchor = null;
        };
        String correction = null;
        boolean showExamples = false;
        if (SettingsSearchIndex.isBlankQuery(query) && index != null && history != null) {
            history.prune(id -> index.lookup(id, host::isSearchResultVisible) != null);
            List<String> pinnedIds = history.pinned();
            List<String> recentIds = history.recent();
            boolean hasRecent = !recentIds.isEmpty();
            recentIds.removeAll(pinnedIds);
            List<SettingsSearchIndex.Match> pinned = historyResults(pinnedIds);
            List<SettingsSearchIndex.Match> recent = historyResults(recentIds);
            showExamples = pinned.isEmpty() && recent.isEmpty();
            showMessage(0);
            adapter.showHistory(pinned, recent, hasRecent, shown);
        } else {
            List<SettingsSearchIndex.Match> matches =
                index == null ? List.of() : index.search(query, host::isSearchResultVisible);
            showMessage(loadFailed ? R.string.settings_search_unavailable
                : index != null && matches.isEmpty() ? R.string.settings_search_empty : 0);
            if (index != null && matches.isEmpty()) {
                correction = index.suggest(query, host::isSearchResultVisible);
            }
            adapter.show(matches, shown);
        }
        examples.setVisibility(showExamples ? View.VISIBLE : View.GONE);
        showSuggestion(correction);
    }

    private List<SettingsSearchIndex.Match> historyResults(List<String> ids) {
        List<SettingsSearchIndex.Match> results = new ArrayList<>();
        if (index == null) return results;
        for (String id : ids) {
            SettingsSearchIndex.Match match = index.lookup(id, host::isSearchResultVisible);
            if (match != null) results.add(match);
        }
        return results;
    }

    private void showMessage(int text) {
        if (shownMessage == text) return;
        shownMessage = text;
        message.setVisibility(text == 0 ? View.GONE : View.VISIBLE);
        if (text != 0) message.setText(text);
    }

    private void showSuggestion(@Nullable String query) {
        if (Objects.equals(suggestedQuery, query)) return;
        suggestedQuery = query;
        if (query != null) {
            BidiFormatter bidi = BidiFormatter.getInstance(root.getResources().getConfiguration().getLocales().get(0));
            suggestion.setText(root.getResources().getString(R.string.settings_search_suggestion, bidi.unicodeWrap(query)));
        }
        suggestion.setVisibility(query == null ? View.GONE : View.VISIBLE);
    }

    private void openResult(SettingsSearchCatalog.Entry entry) {
        if (host.openSearchResult(entry) && history != null) history.record(entry.id());
    }

    private void toggle(SettingsSearchCatalog.Entry entry) {
        if (host.toggleSearchSwitch(entry)) {
            if (history != null) history.record(entry.id());
        } else {
            Toast.makeText(root.getContext(), R.string.settings_search_change_failed, Toast.LENGTH_SHORT).show();
        }
        refresh();
    }

    private boolean showActions(View anchor, SettingsSearchCatalog.Entry entry) {
        if (history == null || !host.isSearchResultVisible(entry)) return false;
        String id = entry.id();
        PopupMenu popup = new PopupMenu(anchor.getContext(), anchor);
        boolean pinned = history.pinned().contains(id);
        popup.getMenu().add(0, PIN, 0, pinned ? R.string.settings_search_unpin : R.string.settings_search_pin);
        if (history.recent().contains(id)) popup.getMenu().add(0, REMOVE_RECENT, 1, R.string.settings_search_remove_recent);
        popup.setOnMenuItemClickListener(item -> {
            if (history == null) return false;
            if (item.getItemId() == REMOVE_RECENT) {
                history.removeRecent(id);
            } else if (pinned) {
                history.unpin(id);
            } else if (!history.pin(id)) {
                Toast.makeText(root.getContext(), root.getResources().getString(R.string.settings_search_pin_limit,
                    SettingsSearchHistory.MAX_ENTRIES), Toast.LENGTH_SHORT).show();
            }
            refresh();
            return true;
        });
        popup.show();
        return true;
    }

    private void clearRecent() {
        if (history != null) {
            history.clearRecent();
            refresh();
        }
    }
}
