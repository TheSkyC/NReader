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
import com.google.android.material.card.MaterialCardView;
import com.google.android.material.color.MaterialColors;
import com.theskyc.nreader.R;
import com.theskyc.nreader.api.source.WorkDetailPreviewPage;
import com.theskyc.nreader.components.GlideX;
import com.theskyc.nreader.utility.DebugImageMask;

import java.util.List;
import java.util.function.LongConsumer;

public final class WorkDetailPreviewAdapter
    extends RecyclerView.Adapter<WorkDetailPreviewAdapter.Holder> {
    private final List<WorkDetailPreviewPage> pages;
    private final LongConsumer onPageSelected;

    public WorkDetailPreviewAdapter(@NonNull List<WorkDetailPreviewPage> pages,
                                    @NonNull LongConsumer onPageSelected) {
        this.pages = pages;
        this.onPageSelected = onPageSelected;
    }

    @NonNull @Override
    public Holder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        return new Holder(LayoutInflater.from(parent.getContext())
            .inflate(R.layout.reader_page_preview_item, parent, false), parent);
    }

    @Override
    public void onBindViewHolder(@NonNull Holder holder, int position) {
        WorkDetailPreviewPage page = pages.get(position);
        String label = holder.itemView.getContext().getString(
            R.string.bookmark_page_format, page.ordinal());
        holder.label.setText(label);
        holder.itemView.setContentDescription(label);
        holder.card.setStrokeColor(MaterialColors.getColor(holder.itemView,
            androidx.appcompat.R.attr.colorPrimary));
        holder.card.setStrokeWidth(0);
        holder.itemView.setOnClickListener(view -> onPageSelected.accept(page.ordinal()));
        RequestManager glide = GlideX.with(holder.image);
        if (glide == null) return;
        glide.clear(holder.image);
        int maxWidth = Math.round(160 * holder.image.getResources().getDisplayMetrics().density);
        int maxHeight = Math.round(144 * holder.image.getResources().getDisplayMetrics().density);
        glide.load(page.imageUri()).override(maxWidth, maxHeight).fitCenter()
            .placeholder(R.drawable.ic_image_placeholder).error(R.drawable.ic_image_placeholder)
            .into(DebugImageMask.target(holder.image));
    }

    @Override
    public void onViewRecycled(@NonNull Holder holder) {
        RequestManager glide = GlideX.with(holder.image);
        if (glide != null) glide.clear(holder.image);
        super.onViewRecycled(holder);
    }

    @Override public int getItemCount() { return pages.size(); }

    static final class Holder extends RecyclerView.ViewHolder {
        final MaterialCardView card;
        final ImageView image;
        final TextView label;

        Holder(View view, ViewGroup parent) {
            super(view);
            card = (MaterialCardView) view;
            card.getLayoutParams().width = Math.round(
                180 * parent.getResources().getDisplayMetrics().density);
            image = view.findViewById(R.id.reader_preview_image);
            label = view.findViewById(R.id.reader_preview_label);
        }
    }
}
