package com.theskyc.nreader.adapters;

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
import com.theskyc.nreader.components.classes.SearchHistoryEntry;
import com.theskyc.nreader.components.views.ContextActionMenu;
import com.theskyc.nreader.components.feedback.FeedbackCenter;
import com.theskyc.nreader.components.feedback.FeedbackMessage;
import com.theskyc.nreader.settings.Global;
import com.theskyc.nreader.async.database.SearchHistoryStore;
import com.theskyc.nreader.api.components.Ranges;
import com.theskyc.nreader.api.components.Tag;
import com.theskyc.nreader.api.enums.TagStatus;

import java.util.ArrayList;
import java.util.List;

public class HistoryAdapter extends RecyclerView.Adapter<HistoryAdapter.ViewHolder> {
    private final List<SearchHistoryEntry> history = new ArrayList<>();
    private final SearchActivity context;

    public HistoryAdapter(SearchActivity context) {
        this.context = context;
        if (Global.isKeepHistory()) {
            SearchHistoryStore.load(context, entries -> context.runOnUiThread(() -> {
                if (context.isFinishing() || context.isDestroyed()) return;
                history.clear();
                history.addAll(entries);
                notifyDataSetChanged();
                context.invalidateOptionsMenu();
            }));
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
        holder.text.setText(historyEntry.getQuery().isEmpty()
            ? context.getString(R.string.search_filters_title) : historyEntry.getQuery());
        holder.icon.setImageResource(historyEntry.isAdvanced() ? R.drawable.ic_filter_list_active : R.drawable.ic_search);
        holder.icon.setContentDescription(context.getString(historyEntry.isAdvanced()
            ? R.string.search_filters_title : R.string.search));
        if (historyEntry.isAdvanced()) {
            holder.summary.setVisibility(View.VISIBLE);
            holder.summary.setText(createSummary(historyEntry));
        } else {
            holder.summary.setVisibility(View.GONE);
        }
        holder.master.setOnClickListener(v -> context.startActivity(SearchActivity.historyIntent(context, historyEntry, true)));
        ContextActionMenu.clear(holder.imageButton);
        holder.imageButton.setOnClickListener(v -> showActions(v, historyEntry, null));
        ContextActionMenu.bindLongPress(holder.master, R.string.options,
            (view, touchX) -> showActions(view, historyEntry, touchX));
    }

    private void showActions(View anchor, SearchHistoryEntry entry, Float touchX) {
        new ContextActionMenu(anchor, entry.getQuery(), touchX)
            .action(R.string.context_edit_search,
                () -> context.startActivity(SearchActivity.historyIntent(context, entry, false)))
            .action(R.string.context_copy_search, () -> {
                String copy = entry.getQuery().isEmpty() ? createSummary(entry) : entry.getQuery();
                CopyToClipboardActivity.copyTextToClipboard(context, copy);
                FeedbackCenter.show(context, new FeedbackMessage(context.getString(R.string.copied_to_clipboard),
                    FeedbackMessage.Category.SUCCESS, FeedbackMessage.Priority.ROUTINE,
                    "clipboard-copy", 2800, false, null, null));
            })
            .action(R.string.delete, () -> removeHistory(entry)).show();
    }

    private String createSummary(SearchHistoryEntry entry) {
        ArrayList<String> parts = new ArrayList<>();
        int included = 0;
        int excluded = 0;
        ArrayList<String> labels = new ArrayList<>();
        for (Tag tag : entry.getTags()) {
            if (tag.getStatus() == TagStatus.ACCEPTED) included++;
            if (tag.getStatus() == TagStatus.AVOIDED) excluded++;
            if (labels.size() < 2) {
                labels.add(tag.getType() == com.theskyc.nreader.api.enums.TagType.TAG
                    ? tag.getName() : context.getString(R.string.search_editor_label_value,
                    tag.getType().getSingle(), tag.getName()));
            }
        }
        if (!labels.isEmpty()) {
            String joined = android.text.TextUtils.join(", ", labels);
            int remaining = entry.getTags().size() - labels.size();
            parts.add(remaining > 0 ? context.getString(R.string.search_history_tags_more, joined, remaining) : joined);
        }
        if (included > 0 || excluded > 0)
            parts.add(context.getString(R.string.search_filters_summary, included, excluded));
        Ranges ranges = entry.getRanges();
        if (ranges.getFromPage() != Ranges.UNDEFINED || ranges.getToPage() != Ranges.UNDEFINED) {
            String lower = ranges.getFromPage() == Ranges.UNDEFINED ? "…" : Integer.toString(ranges.getFromPage());
            String upper = ranges.getToPage() == Ranges.UNDEFINED ? "…" : Integer.toString(ranges.getToPage());
            parts.add(context.getString(R.string.search_history_pages, lower, upper));
        }
        if (ranges.getFromDate() != Ranges.UNDEFINED || ranges.getToDate() != Ranges.UNDEFINED) {
            String value = ranges.toQuery();
            int uploaded = value.indexOf("uploaded:");
            if (uploaded >= 0) parts.add(context.getString(R.string.search_history_upload, value.substring(uploaded + 9)));
        }
        if (!entry.getSort().isEmpty()) {
            com.theskyc.nreader.api.enums.SortType sort =
                com.theskyc.nreader.api.enums.SortType.findFromAddition(entry.getSort());
            parts.add(context.getString(R.string.search_editor_label_value,
                context.getString(R.string.search_editor_sort), context.getString(sort.getNameId())));
        }
        if (entry.hasAppliedAccountRules()) parts.add(context.getString(R.string.search_editor_rules));
        if (parts.isEmpty()) parts.add(context.getString(R.string.search_filters_title));
        return android.text.TextUtils.join(" · ", parts);
    }

    @Override
    public int getItemCount() {
        return history.size();
    }

    public void refresh() {
        if (!Global.isKeepHistory()) return;
        SearchHistoryStore.load(context, entries -> context.runOnUiThread(() -> {
            if (context.isFinishing() || context.isDestroyed()) return;
            history.clear();
            history.addAll(entries);
            notifyDataSetChanged();
            context.invalidateOptionsMenu();
        }));
    }

    public void clear() {
        SearchHistoryStore.clear(context);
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
                return;
            }
        }
    }

    public static class ViewHolder extends RecyclerView.ViewHolder {
        final ConstraintLayout master;
        final TextView text;
        final TextView summary;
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
