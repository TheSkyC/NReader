package com.theskyc.nreader.adapters;

import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.view.ViewCompat;
import androidx.recyclerview.widget.DiffUtil;
import androidx.recyclerview.widget.ListAdapter;
import androidx.recyclerview.widget.RecyclerView;

import com.google.android.material.progressindicator.LinearProgressIndicator;
import com.theskyc.nreader.R;
import com.theskyc.nreader.api.source.SourceDescriptor;
import com.theskyc.nreader.api.source.SourceId;
import com.theskyc.nreader.components.BundledSources;
import com.theskyc.nreader.async.database.SourceDownloadTask;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

public final class SourceDownloadsAdapter extends ListAdapter<SourceDownloadsAdapter.Row, RecyclerView.ViewHolder> {
    private static final int HEADING = 0;
    private static final int MESSAGE = 1;
    private static final int TASK = 2;

    private final Listener listener;

    public interface Listener {
        void onOpen(SourceDownloadTask task);
        void onActions(View anchor, SourceDownloadTask task);
    }

    public SourceDownloadsAdapter(Listener listener) {
        super(new DiffUtil.ItemCallback<Row>() {
            @Override
            public boolean areItemsTheSame(@NonNull Row oldRow, @NonNull Row newRow) {
                if (oldRow.type != newRow.type) return false;
                if (oldRow.task == null || newRow.task == null) return oldRow.text == newRow.text;
                return oldRow.task.taskId().equals(newRow.task.taskId());
            }

            @Override
            public boolean areContentsTheSame(@NonNull Row oldRow, @NonNull Row newRow) {
                if (oldRow.task == null || newRow.task == null) return oldRow.text == newRow.text;
                return oldRow.task.state().equals(newRow.task.state())
                    && oldRow.task.completedPages() == newRow.task.completedPages()
                    && oldRow.task.totalPages() == newRow.task.totalPages()
                    && oldRow.task.title().equals(newRow.task.title())
                    && oldRow.busy == newRow.busy;
            }
        });
        this.listener = listener;
        setStateRestorationPolicy(RecyclerView.Adapter.StateRestorationPolicy.PREVENT_WHEN_EMPTY);
    }

    public void showTasks(List<SourceDownloadTask> tasks, @Nullable String busyTaskId, int message,
                          @Nullable SourceId emptyStateSource) {
        submitList(buildRows(tasks, busyTaskId, message, emptyStateSource));
    }

    static List<Row> buildRows(List<SourceDownloadTask> tasks, @Nullable String busyTaskId, int message,
                               @Nullable SourceId emptyStateSource) {
        List<Row> rows = new ArrayList<>();
        Map<SourceId, List<SourceDownloadTask>> groupedTasks = new LinkedHashMap<>();
        for (SourceDownloadTask task : tasks) {
            SourceId sourceId = task.unitKey().workKey().sourceId();
            if (BundledSources.registry().find(sourceId) == null) continue;
            groupedTasks.computeIfAbsent(sourceId, unused -> new ArrayList<>()).add(task);
        }
        for (Map.Entry<SourceId, List<SourceDownloadTask>> group : groupedTasks.entrySet()) {
            SourceDescriptor source = BundledSources.registry().find(group.getKey());
            rows.add(new Row(HEADING, source.displayNameResource(), null, false));
            for (SourceDownloadTask task : group.getValue())
                rows.add(new Row(TASK, 0, task, task.taskId().equals(busyTaskId)));
        }
        if (tasks.isEmpty() && message != 0) {
            if (emptyStateSource != null) {
                SourceDescriptor source = BundledSources.registry().find(emptyStateSource);
                if (source != null) rows.add(new Row(HEADING, source.displayNameResource(), null, false));
            }
            rows.add(new Row(MESSAGE, message, null, false));
        }
        return rows;
    }

    @Override
    public int getItemViewType(int position) {
        return getItem(position).type;
    }

    @NonNull
    @Override
    public RecyclerView.ViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        LayoutInflater inflater = LayoutInflater.from(parent.getContext());
        if (viewType == TASK) {
            return new TaskHolder(inflater.inflate(R.layout.item_source_download_task, parent, false));
        }
        return new LabelHolder((TextView) inflater.inflate(R.layout.item_download_source_heading, parent, false),
            viewType == HEADING);
    }

    @Override
    public void onBindViewHolder(@NonNull RecyclerView.ViewHolder holder, int position) {
        Row row = getItem(position);
        if (row.task == null) {
            ((LabelHolder) holder).label.setText(row.text);
        } else {
            ((TaskHolder) holder).bind(row.task, row.busy, listener);
        }
    }

    static final class Row {
        final int type;
        final int text;
        @Nullable final SourceDownloadTask task;
        final boolean busy;

        Row(int type, int text, @Nullable SourceDownloadTask task, boolean busy) {
            this.type = type;
            this.text = text;
            this.task = task;
            this.busy = busy;
        }
    }

    public static final class HeadingAdapter extends RecyclerView.Adapter<LabelHolder> {
        @NonNull
        @Override
        public LabelHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
            TextView label = (TextView) LayoutInflater.from(parent.getContext())
                .inflate(R.layout.item_download_source_heading, parent, false);
            return new LabelHolder(label, true);
        }

        @Override
        public void onBindViewHolder(@NonNull LabelHolder holder, int position) {
            holder.label.setText(R.string.source_nhentai);
        }

        @Override
        public int getItemCount() {
            return 1;
        }
    }

    static final class LabelHolder extends RecyclerView.ViewHolder {
        final TextView label;

        LabelHolder(TextView label, boolean heading) {
            super(label);
            this.label = label;
            ViewCompat.setAccessibilityHeading(label, heading);
            if (!heading) label.setTextAppearance(R.style.TextAppearance_Material3_BodyMedium);
        }
    }

    static final class TaskHolder extends RecyclerView.ViewHolder {
        private final View open;
        private final TextView title;
        private final TextView status;
        private final LinearProgressIndicator progress;
        private final View actions;

        TaskHolder(View itemView) {
            super(itemView);
            open = itemView.findViewById(R.id.source_download_open);
            title = itemView.findViewById(R.id.source_download_title);
            status = itemView.findViewById(R.id.source_download_status);
            progress = itemView.findViewById(R.id.source_download_progress);
            actions = itemView.findViewById(R.id.source_download_actions);
        }

        void bind(SourceDownloadTask task, boolean busy, Listener listener) {
            android.content.Context context = itemView.getContext();
            title.setText(task.title());
            status.setText(statusText(context, task));
            boolean downloading = task.state() == SourceDownloadTask.State.DOWNLOADING;
            boolean showProgress = downloading && task.totalPages() > 0;
            progress.setVisibility(showProgress ? View.VISIBLE : View.GONE);
            if (showProgress) {
                progress.setMax(task.totalPages());
                progress.setProgressCompat(task.completedPages(), false);
            }
            boolean openable = task.state() == SourceDownloadTask.State.COMPLETE && !busy;
            open.setOnClickListener(openable ? view -> listener.onOpen(task) : null);
            open.setClickable(openable);
            open.setFocusable(openable);
            open.setContentDescription(openable
                ? context.getString(R.string.source_download_read) + ": " + task.title() : null);
            actions.setEnabled(!busy);
            actions.setContentDescription(context.getString(R.string.source_download_task_actions, task.title()));
            actions.setOnClickListener(view -> listener.onActions(view, task));
        }

        @NonNull
        private static String statusText(android.content.Context context, SourceDownloadTask task) {
            switch (task.state()) {
                case QUEUED: return context.getString(R.string.jmcomic_download_queued);
                case DOWNLOADING:
                    return task.totalPages() == 0 ? context.getString(R.string.jmcomic_download_in_progress)
                        : context.getString(R.string.jmcomic_download_progress, task.completedPages(), task.totalPages());
                case PAUSED: return context.getString(R.string.source_download_paused);
                case FAILED: return context.getString(R.string.download_failed);
                case COMPLETE: return context.getString(R.string.source_download_ready);
                default: throw new IllegalStateException("Unsupported source download state");
            }
        }
    }
}
