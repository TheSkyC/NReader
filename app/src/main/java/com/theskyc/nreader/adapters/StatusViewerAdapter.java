// Modified for NReader by TheSkyC (2026); see NOTICE.
package com.theskyc.nreader.adapters;

import android.app.Activity;
import android.content.Intent;
import android.database.Cursor;
import android.text.Layout;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.recyclerview.widget.RecyclerView;

import com.theskyc.nreader.GalleryActivity;
import com.theskyc.nreader.R;
import com.theskyc.nreader.api.components.Gallery;
import com.theskyc.nreader.async.database.Queries;
import com.theskyc.nreader.components.GalleryOpenGate;
import com.theskyc.nreader.utility.ImageDownloadUtility;

public class StatusViewerAdapter extends RecyclerView.Adapter<GenericAdapter.ViewHolder> {
    private final String statusName;
    private final Activity context;
    @NonNull
    private String query = "";
    private boolean sortByTitle = false;
    @Nullable
    private Cursor galleries = null;

    public StatusViewerAdapter(Activity context, String statusName) {
        this.statusName = statusName;
        this.context = context;
        reloadGalleries();
    }

    @NonNull
    @Override
    public GenericAdapter.ViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        View view = LayoutInflater.from(context).inflate(R.layout.entry_layout, parent, false);
        return new GenericAdapter.ViewHolder(view);
    }

    @Override
    public void onAttachedToRecyclerView(@NonNull RecyclerView recycler) {
        super.onAttachedToRecyclerView(recycler);
        GenericAdapter.prepareGalleryGrid(recycler);
    }

    @Override
    public void onBindViewHolder(@NonNull GenericAdapter.ViewHolder holder, int position) {
        Gallery ent = positionToGallery(position);
        if (ent == null) return;
        ImageDownloadUtility.loadImage(context, ent.getThumbnail(), holder.imgView);
        holder.pages.setText(holder.itemView.getContext().getString(R.string.display_integer, ent.getPageCount()));
        holder.title.setText(ent.getTitle());
        GenericAdapter.bindLanguage(holder.flag, ent.getLanguage(), true);
        holder.stateBadge.bind(ent);
        holder.title.setOnClickListener(v -> {
            Layout layout = holder.title.getLayout();
            if (layout.getEllipsisCount(layout.getLineCount() - 1) > 0)
                holder.title.setMaxLines(7);
            else if (holder.title.getMaxLines() == 7) holder.title.setMaxLines(3);
            else holder.layout.performClick();
        });
        holder.layout.setOnClickListener(v -> {
            if (!GalleryOpenGate.tryAcquire(ent.getId())) return;
            Intent intent = new Intent(context, GalleryActivity.class);
            intent.putExtra(context.getPackageName() + ".GALLERY", ent);
            try {
                context.startActivity(intent);
            } catch (RuntimeException exception) {
                GalleryOpenGate.release();
                throw exception;
            }
        });
        GalleryActionSheet.bind(holder.layout, ent);
    }

    @Nullable
    private Gallery positionToGallery(int position) {
        if (galleries != null && galleries.moveToPosition(position)) {
            return Queries.GalleryTable.cursorToGallery(context, galleries);
        }
        return null;
    }

    @Override
    public int getItemCount() {
        return galleries != null ? galleries.getCount() : 0;
    }

    public boolean hasQuery() {
        return !query.isEmpty();
    }

    public void setGalleries(@Nullable Cursor galleries) {
        if (this.galleries != null) this.galleries.close();
        this.galleries = galleries;
        context.runOnUiThread(this::notifyDataSetChanged);
    }

    public void reloadGalleries() {
        setGalleries(Queries.StatusMangaTable.getGalleryOfStatus(statusName, query, sortByTitle));
    }

    public void setQuery(@Nullable String newQuery) {
        query = newQuery == null ? "" : newQuery;
        reloadGalleries();
    }

    public void updateSort(boolean byTitle) {
        sortByTitle = byTitle;
        reloadGalleries();
    }

    public void update(String newQuery, boolean byTitle) {
        if (query.equals(newQuery) && byTitle == sortByTitle) return;
        query = newQuery == null ? "" : newQuery;
        sortByTitle = byTitle;
        reloadGalleries();
    }
}
