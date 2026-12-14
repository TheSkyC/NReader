// NReader modifications by TheSkyC (2026); see NOTICE.
package com.theskyc.nreader.adapters;

import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.recyclerview.widget.RecyclerView;

import com.bumptech.glide.RequestManager;
import com.theskyc.nreader.R;
import com.theskyc.nreader.api.source.SourceWorkSummary;
import com.theskyc.nreader.components.GlideX;

import java.util.List;
import java.util.Objects;

/** Shared card-shell adapter for normalized works from any source. */
public final class SourceWorkAdapter extends RecyclerView.Adapter<SourceWorkAdapter.WorkHolder> {
    private final List<SourceWorkSummary> items;
    private final OnWorkClickListener listener;

    public SourceWorkAdapter(@NonNull List<SourceWorkSummary> items,
                             @NonNull OnWorkClickListener listener) {
        this.items = Objects.requireNonNull(items, "items");
        this.listener = Objects.requireNonNull(listener, "listener");
    }

    @NonNull
    @Override
    public WorkHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        return new WorkHolder(LayoutInflater.from(parent.getContext())
            .inflate(R.layout.entry_layout, parent, false));
    }

    @Override
    public void onBindViewHolder(@NonNull WorkHolder holder, int position) {
        SourceWorkSummary work = items.get(position);
        holder.title.setText(work.title());
        holder.pages.setVisibility(View.GONE);
        holder.overlay.setVisibility(View.GONE);
        holder.flag.setVisibility(View.GONE);
        if (work.subtitle() == null) {
            holder.author.setVisibility(View.GONE);
        } else {
            holder.author.setText(work.subtitle());
            holder.author.setVisibility(View.VISIBLE);
        }
        RequestManager manager = GlideX.with(holder.cover);
        if (manager != null) manager.load(work.cover()).centerCrop()
            .placeholder(R.drawable.ic_image_placeholder)
            .error(R.drawable.ic_image_placeholder)
            .into(holder.cover);
        if (holder.flag.getLayoutParams() instanceof ViewGroup.MarginLayoutParams) {
            ViewGroup.MarginLayoutParams layoutParams =
                (ViewGroup.MarginLayoutParams) holder.flag.getLayoutParams();
            layoutParams.width = 0;
            layoutParams.height = 0;
            holder.flag.setLayoutParams(layoutParams);
        }
        View favorite = holder.layout.findViewById(R.id.gallery_favorite);
        if (favorite != null) favorite.setVisibility(View.GONE);
        View download = holder.layout.findViewById(R.id.gallery_local_files);
        if (download != null) download.setVisibility(View.GONE);
        View actions = holder.layout.findViewById(R.id.gallery_actions);
        if (actions != null) actions.setVisibility(View.GONE);
        holder.layout.setVisibility(View.VISIBLE);
        holder.cover.setVisibility(View.VISIBLE);
        holder.title.setVisibility(View.VISIBLE);
        holder.author.setMaxLines(1);
        holder.layout.setContentDescription(work.subtitle() == null
            ? work.title() : holder.itemView.getContext().getString(
                R.string.accounts_detail_format, work.title(), work.subtitle()));
        holder.layout.setOnClickListener(view -> listener.onWorkClick(work));
        holder.title.setOnClickListener(view -> holder.layout.performClick());
    }

    @Override
    public int getItemCount() {
        return items.size();
    }

    public interface OnWorkClickListener {
        void onWorkClick(@NonNull SourceWorkSummary work);
    }

    static final class WorkHolder extends RecyclerView.ViewHolder {
        final ImageView cover;
        final TextView title;
        final TextView author;
        final TextView pages;
        final View overlay;
        final View flag;
        final View layout;

        WorkHolder(@NonNull View itemView) {
            super(itemView);
            cover = itemView.findViewById(R.id.image);
            title = itemView.findViewById(R.id.title);
            author = itemView.findViewById(R.id.gallery_author);
            pages = itemView.findViewById(R.id.pages);
            overlay = itemView.findViewById(R.id.overlay);
            flag = itemView.findViewById(R.id.flag);
            layout = itemView.findViewById(R.id.master_layout);
        }
    }
}
