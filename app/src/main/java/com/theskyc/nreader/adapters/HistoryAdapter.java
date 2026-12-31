package com.theskyc.nreader.adapters;

import android.text.TextUtils;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.constraintlayout.widget.ConstraintLayout;
import androidx.recyclerview.widget.RecyclerView;

import com.theskyc.nreader.CopyToClipboardActivity;
import com.theskyc.nreader.R;
import com.theskyc.nreader.SearchActivity;
import com.theskyc.nreader.api.components.Ranges;
import com.theskyc.nreader.api.components.Tag;
import com.theskyc.nreader.api.enums.SortType;
import com.theskyc.nreader.api.enums.TagStatus;
import com.theskyc.nreader.api.enums.TagType;
import com.theskyc.nreader.async.database.Queries;
import com.theskyc.nreader.async.database.SearchHistoryStore;
import com.theskyc.nreader.components.classes.SearchHistoryEntry;
import com.theskyc.nreader.components.feedback.FeedbackCenter;
import com.theskyc.nreader.components.feedback.FeedbackMessage;
import com.theskyc.nreader.components.views.ContextActionMenu;
import com.theskyc.nreader.components.views.SearchHistorySummaryView;
import com.theskyc.nreader.settings.Global;
import com.theskyc.nreader.settings.TagLanguage;
import com.theskyc.nreader.ui.TagLabel;
import com.theskyc.nreader.utility.LogUtility;

import java.text.NumberFormat;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Map;

public class HistoryAdapter extends RecyclerView.Adapter<HistoryAdapter.ViewHolder> {
    private final List<SearchHistoryEntry> history = new ArrayList<>();
    private final SearchActivity context;
    private Map<Integer, String> displayNames = Collections.emptyMap();
    private int loadGeneration;

    public HistoryAdapter(SearchActivity context) {
        this.context = context;
        if (Global.isKeepHistory()) {
            refresh();
        } else {
            SearchHistoryStore.clear(context);
        }
    }

    @NonNull
    @Override
    public ViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        return new ViewHolder(LayoutInflater.from(parent.getContext()).inflate(R.layout.entry_history, parent, false));
    }

    @Override
    public void onBindViewHolder(@NonNull ViewHolder holder, int position) {
        SearchHistoryEntry historyEntry = history.get(position);
        holder.text.setText(getTitle(historyEntry));
        holder.icon.setImageResource(historyEntry.isAdvanced()
            ? R.drawable.ic_nav_filter : R.drawable.ic_toolbar_search);
        holder.icon.setContentDescription(context.getString(historyEntry.isAdvanced()
            ? R.string.search_filters_title : R.string.search));
        List<String> conditions = createSummaryParts(holder.summary, historyEntry);
        Boolean savedExactMatching = historyEntry.getExactTagMatching();
        boolean exactMatching = savedExactMatching != null ? savedExactMatching : historyEntry.getExactTagId() > 0;
        holder.summary.setConditions(conditions, exactMatching);
        holder.summary.setVisibility(conditions.isEmpty() && !exactMatching ? View.GONE : View.VISIBLE);
        holder.master.setOnClickListener(v -> context.replayHistory(historyEntry));
        ContextActionMenu.clear(holder.imageButton);
        holder.imageButton.setOnClickListener(v -> showActions(v, historyEntry, null));
        ContextActionMenu.bindLongPress(holder.master, R.string.options,
            (view, touchX) -> showActions(view, historyEntry, touchX));
    }

    private String getTitle(SearchHistoryEntry entry) {
        String query = entry.getQuery();
        return query.isEmpty() ? context.getString(R.string.search_filters_title) : query;
    }

    private void showActions(View anchor, SearchHistoryEntry entry, Float touchX) {
        new ContextActionMenu(anchor, getTitle(entry), touchX)
            .action(R.string.context_edit_search,
                () -> context.startActivity(entry.editorIntent(context)))
            .action(R.string.context_copy_search, () -> {
                String copy = entry.getQuery();
                if (copy.isEmpty()) {
                    List<String> conditions = createSummaryParts(anchor, entry);
                    copy = conditions.isEmpty() ? context.getString(R.string.search_filters_title)
                        : TextUtils.join(SearchHistorySummaryView.SEPARATOR, conditions);
                }
                CopyToClipboardActivity.copyTextToClipboard(context, copy);
                FeedbackCenter.show(context, new FeedbackMessage(context.getString(R.string.copied_to_clipboard),
                    FeedbackMessage.Category.SUCCESS, FeedbackMessage.Priority.ROUTINE,
                    "clipboard-copy", 2800, false, null, null));
            })
            .action(R.string.delete, () -> removeHistory(entry)).show();
    }

    private List<String> createSummaryParts(View view, SearchHistoryEntry entry) {
        ArrayList<String> parts = new ArrayList<>();
        for (Tag tag : entry.getTags()) {
            String label = TagLabel.format(view, tag.getName(), displayNames.get(tag.getId()))
                .replace('\n', ' ').replace('\r', ' ').trim();
            if (label.isEmpty()) continue;
            TagType type = tag.getType();
            if (!type.equals(TagType.TAG) && !type.equals(TagType.UNKNOWN)) {
                label = context.getString(R.string.search_selected_filter, context.tagTypeLabel(type), label);
            }
            if (tag.getStatus() == TagStatus.AVOIDED) {
                label = context.getString(R.string.search_selected_filter,
                    context.getString(R.string.search_tag_exclude), label);
            }
            parts.add(label);
        }
        Ranges ranges = entry.getRanges();
        String pages = formatPages(ranges);
        if (pages != null) parts.add(pages);
        String uploadAge = formatUploadRange(ranges);
        if (uploadAge != null) parts.add(uploadAge);
        if (!entry.getSort().isEmpty()) {
            SortType sort = SortType.findFromAddition(entry.getSort());
            parts.add(context.getString(sort.getNameId()));
        }
        if (entry.hasAppliedAccountRules()) parts.add(context.getString(R.string.search_editor_rules));
        return parts;
    }

    private String formatPages(Ranges ranges) {
        int minimum = ranges.getFromPage();
        int maximum = ranges.getToPage();
        if (minimum == Ranges.UNDEFINED && maximum == Ranges.UNDEFINED) return null;
        NumberFormat numbers = NumberFormat.getIntegerInstance(context.getResources().getConfiguration().getLocales().get(0));
        if (minimum == Ranges.UNDEFINED) {
            return context.getString(R.string.search_selected_filter, context.getString(R.string.search_range_max_pages),
                numbers.format(maximum));
        }
        if (maximum == Ranges.UNDEFINED) {
            return context.getString(R.string.search_selected_filter, context.getString(R.string.search_range_min_pages),
                numbers.format(minimum));
        }
        if (minimum == maximum) {
            return context.getString(R.string.search_selected_filter, context.getString(R.string.page_count),
                numbers.format(minimum));
        }
        return context.getString(R.string.search_history_pages, numbers.format(minimum), numbers.format(maximum));
    }

    private String formatUploadRange(Ranges ranges) {
        String lower = ranges.getFromDate() == Ranges.UNDEFINED || ranges.getFromDateUnit() == null ? null
            : context.formatUploadAge(ranges.getFromDate(), ranges.getFromDateUnit());
        String upper = ranges.getToDate() == Ranges.UNDEFINED || ranges.getToDateUnit() == null ? null
            : context.formatUploadAge(ranges.getToDate(), ranges.getToDateUnit());
        if (lower == null && upper == null) return null;
        int label = R.string.search_range_relative_time;
        String age = lower;
        if (lower == null) {
            label = R.string.search_range_to_time;
            age = upper;
        } else if (upper == null) {
            label = R.string.search_range_from_time;
        } else if (!lower.equals(upper)) {
            return context.getString(R.string.search_history_upload_between, lower, upper);
        }
        return context.getString(R.string.search_selected_filter, context.getString(label), age);
    }

    @Override
    public int getItemCount() {
        return history.size();
    }

    public void refresh() {
        if (!Global.isKeepHistory()) return;
        int generation = ++loadGeneration;
        Locale locale = TagLanguage.current(context);
        SearchHistoryStore.load(context, entries -> {
            Map<Integer, String> names = loadDisplayNames(entries, locale);
            context.runOnUiThread(() -> {
                if (generation != loadGeneration || context.isFinishing() || context.isDestroyed()) return;
                displayNames = names;
                history.clear();
                history.addAll(entries);
                notifyDataSetChanged();
                context.invalidateOptionsMenu();
            });
        });
    }

    private Map<Integer, String> loadDisplayNames(List<SearchHistoryEntry> entries, Locale locale) {
        ArrayList<Integer> ids = new ArrayList<>();
        for (SearchHistoryEntry entry : entries) {
            for (Tag tag : entry.getTags()) {
                if (tag.getId() > 0) ids.add(tag.getId());
            }
        }
        if (ids.isEmpty()) return Collections.emptyMap();
        try {
            return Queries.TagTable.getDisplayNames(ids, locale);
        } catch (RuntimeException error) {
            LogUtility.w("Could not load search history translations", error);
            return Collections.emptyMap();
        }
    }

    public void clear() {
        SearchHistoryStore.clear(context);
        loadGeneration++;
        displayNames = Collections.emptyMap();
        int count = history.size();
        history.clear();
        if (count > 0) notifyItemRangeRemoved(0, count);
        context.invalidateOptionsMenu();
    }

    private void removeHistory(SearchHistoryEntry entry) {
        for (int i = 0; i < history.size(); i++) {
            if (history.get(i).getId() == entry.getId()) {
                SearchHistoryStore.delete(entry.getId());
                history.remove(i);
                notifyItemRemoved(i);
                refresh();
                return;
            }
        }
    }

    public static class ViewHolder extends RecyclerView.ViewHolder {
        final ConstraintLayout master;
        final TextView text;
        final SearchHistorySummaryView summary;
        final ImageView icon;
        final ImageButton imageButton;

        public ViewHolder(@NonNull View itemView) {
            super(itemView);
            this.master = itemView.findViewById(R.id.master_layout);
            this.text = itemView.findViewById(R.id.text);
            this.summary = itemView.findViewById(R.id.summary);
            this.icon = itemView.findViewById(R.id.history_icon);
            this.imageButton = itemView.findViewById(R.id.edit);
        }
    }
}
