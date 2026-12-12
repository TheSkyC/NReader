// NReader modifications by TheSkyC (2026); see NOTICE.
package com.theskyc.nreader.components.directory;

import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.recyclerview.widget.RecyclerView;

import com.theskyc.nreader.R;

import java.util.Objects;

/** Shared directory row adapter used by source-specific details and the host reader workflow. */
public final class ReadingUnitAdapter extends RecyclerView.Adapter<ReadingUnitAdapter.UnitHolder> {
    private final RowProvider rows;
    private final OnUnitClickListener onUnitClick;
    private final OnDownloadClickListener onDownloadClick;

    public ReadingUnitAdapter(@NonNull RowProvider rows,
                              @NonNull OnUnitClickListener onUnitClick,
                              @NonNull OnDownloadClickListener onDownloadClick) {
        this.rows = Objects.requireNonNull(rows, "rows");
        this.onUnitClick = Objects.requireNonNull(onUnitClick, "onUnitClick");
        this.onDownloadClick = Objects.requireNonNull(onDownloadClick, "onDownloadClick");
    }

    @NonNull
    @Override
    public UnitHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        View item = LayoutInflater.from(parent.getContext()).inflate(R.layout.item_reading_unit, parent, false);
        return new UnitHolder(item);
    }

    @Override
    public void onBindViewHolder(@NonNull UnitHolder holder, int position) {
        ReadingUnitRow row = rows.rowAt(position);
        holder.title.setText(row.title());
        bindOptionalText(holder.progress, row.progress());
        bindOptionalText(holder.downloadState, row.downloadState());
        holder.itemView.setOnClickListener(view -> onUnitClick.onClick(row));

        ReadingUnitRow.DownloadAction action = row.downloadAction();
        boolean visible = action != ReadingUnitRow.DownloadAction.HIDDEN;
        holder.download.setVisibility(visible ? View.VISIBLE : View.GONE);
        holder.download.setEnabled(action == ReadingUnitRow.DownloadAction.DOWNLOAD);
        holder.download.setImportantForAccessibility(action == ReadingUnitRow.DownloadAction.DOWNLOAD
            ? View.IMPORTANT_FOR_ACCESSIBILITY_YES : View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        holder.download.setContentDescription(row.downloadActionLabel());
        holder.download.setImageResource(action == ReadingUnitRow.DownloadAction.COMPLETE
            ? R.drawable.ic_cover_check_circle : R.drawable.ic_cover_download);
        holder.download.setOnClickListener(action == ReadingUnitRow.DownloadAction.DOWNLOAD
            ? view -> onDownloadClick.onClick(row) : null);
    }

    @Override
    public int getItemCount() {
        return rows.size();
    }

    public interface RowProvider {
        int size();
        @NonNull ReadingUnitRow rowAt(int position);
    }

    private static void bindOptionalText(@NonNull TextView view, String text) {
        if (text == null) {
            view.setText(null);
            view.setVisibility(View.GONE);
        } else {
            view.setText(text);
            view.setVisibility(View.VISIBLE);
        }
    }

    public interface OnUnitClickListener {
        void onClick(@NonNull ReadingUnitRow row);
    }

    public interface OnDownloadClickListener {
        void onClick(@NonNull ReadingUnitRow row);
    }

    static final class UnitHolder extends RecyclerView.ViewHolder {
        final TextView title;
        final TextView progress;
        final TextView downloadState;
        final ImageView download;

        UnitHolder(@NonNull View itemView) {
            super(itemView);
            title = itemView.findViewById(R.id.reading_unit_title);
            progress = itemView.findViewById(R.id.reading_unit_progress);
            downloadState = itemView.findViewById(R.id.reading_unit_download_state);
            download = itemView.findViewById(R.id.reading_unit_download);
        }
    }
}
