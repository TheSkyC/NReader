// Modified for NReader by TheSkyC (2026); see NOTICE.
package com.theskyc.nreader.adapters;

import android.annotation.SuppressLint;
import android.content.Intent;
import android.database.Cursor;
import android.text.Layout;
import android.view.LayoutInflater;
import android.view.ViewGroup;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.recyclerview.widget.RecyclerView;

import com.theskyc.nreader.FavoriteActivity;
import com.theskyc.nreader.GalleryActivity;
import com.theskyc.nreader.R;
import com.theskyc.nreader.api.SimpleGallery;
import com.theskyc.nreader.api.components.Gallery;
import com.theskyc.nreader.api.components.GenericGallery;
import com.theskyc.nreader.async.database.Queries;
import com.theskyc.nreader.async.database.AsyncCursorQuery;
import com.theskyc.nreader.components.GalleryOpenGate;
import com.theskyc.nreader.settings.AuthStore;
import com.theskyc.nreader.settings.Global;
import com.theskyc.nreader.utility.ImageDownloadUtility;
import com.theskyc.nreader.utility.LogUtility;
import com.theskyc.nreader.utility.Utility;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.Locale;
import java.util.List;

public class FavoriteAdapter extends RecyclerView.Adapter<GenericAdapter.ViewHolder> {
    private final int perPage = FavoriteActivity.getEntryPerPage();
    private final FavoriteActivity activity;
    private Gallery[] galleries;
    private String lastQuery;
    private Cursor cursor;
    private final AsyncCursorQuery queryLoader = new AsyncCursorQuery();
    private boolean sortByTitle = false;
    private volatile long loadGeneration;

    public FavoriteAdapter(FavoriteActivity activity) {
        this.activity = activity;
        this.lastQuery = "";
        setHasStableIds(true);
    }

    @SuppressLint("Range")
    @Override
    public long getItemId(int position) {
        cursor.moveToPosition(position);
        return cursor.getInt(cursor.getColumnIndex(Queries.GalleryTable.IDGALLERY));
    }

    @NonNull
    @Override
    public GenericAdapter.ViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        return new GenericAdapter.ViewHolder(LayoutInflater.from(parent.getContext()).inflate(R.layout.entry_layout, parent, false));
    }

    @Override
    public void onAttachedToRecyclerView(@NonNull RecyclerView recycler) {
        super.onAttachedToRecyclerView(recycler);
        GenericAdapter.prepareGalleryGrid(recycler);
    }

    @Nullable
    private Gallery galleryFromPosition(int position) {
        if (galleries[position] != null) return galleries[position];
        cursor.moveToPosition(position);
        Gallery g = Queries.GalleryTable.cursorToGallery(activity, cursor);
        galleries[position] = g;
        if (g.getGalleryData().hasUpdatedInfo()) { // TODO: to be removed in next major version
            if (g.getGalleryData().isDeleted()) {
                LogUtility.w("Deleting Gallery " + g.getTitle() + " with id " + g.getId() + " since not available anymore");
                Queries.GalleryTable.delete(g.getId());
            } else {
                Queries.GalleryTable.insert(g);
            }
        }
        return g;
    }

    @Override
    public void onBindViewHolder(@NonNull final GenericAdapter.ViewHolder holder, int position) {
        final Gallery ent = galleryFromPosition(position);
        if (ent == null) return;
        ImageDownloadUtility.loadImage(activity, ent.getThumbnail(), holder.imgView);
        holder.pages.setText(holder.itemView.getContext().getString(R.string.display_integer, ent.getPageCount()));
        holder.title.setText(ent.getTitle());
        GenericAdapter.bindLanguage(holder.flag, ent.getLanguage(), true);
        holder.title.setOnClickListener(v -> {
            Layout layout = holder.title.getLayout();
            if (layout.getEllipsisCount(layout.getLineCount() - 1) > 0)
                holder.title.setMaxLines(7);
            else if (holder.title.getMaxLines() == 7) holder.title.setMaxLines(3);
            else holder.layout.performClick();
        });
        holder.layout.setOnClickListener(v -> {
            if (ent.getGalleryData().isValid())
                startGallery(ent);
        });
        holder.stateBadge.bind(ent);
        GalleryActionSheet.bind(holder.layout, ent);
    }

    private void startGallery(Gallery ent) {
        if (!GalleryOpenGate.tryAcquire(ent.getId())) return;
        Intent intent = new Intent(activity, GalleryActivity.class);
        LogUtility.d(ent + "");
        intent.putExtra(activity.getPackageName() + ".GALLERY",
            ent.getGalleryData().isIncomplete() ? new SimpleGallery(ent) : ent);
        intent.putExtra(activity.getPackageName() + ".UNKNOWN", true);
        try {
            activity.startActivity(intent);
        } catch (RuntimeException error) {
            GalleryOpenGate.release();
            throw error;
        }
    }

    public void changePage() {
        forceReload();
    }

    @Override
    public int getItemCount() {
        return cursor == null ? 0 : cursor.getCount();
    }

    public void filter(String query) {
        lastQuery = query == null ? "" : query.toLowerCase(Locale.US);
        forceReload();
    }

    public void setSortByTitle(boolean sortByTitle) {
        this.sortByTitle = sortByTitle;
        forceReload();
    }

    public void forceReload() {
        String query = lastQuery;
        boolean sort = sortByTitle;
        int requestedPage = Math.max(1, activity.getActualPage());
        long load = ++loadGeneration;
        long restore = Queries.HistoryTable.generation();
        long identity = AuthStore.identityGeneration();
        long mirror = Global.getMirrorGeneration();
        java.util.function.BooleanSupplier current = () -> load == loadGeneration
            && restore == Queries.HistoryTable.generation() && identity == AuthStore.identityGeneration()
            && mirror == Global.getMirrorGeneration();
        int[] pages = new int[2];
        activity.onFavoritesLoading();
        setRefresh(true);
        queryLoader.load(() -> {
            int count = Queries.FavoriteTable.countFavorite(query);
            pages[0] = Math.max(1, count / perPage + (count % perPage == 0 ? 0 : 1));
            pages[1] = Math.min(requestedPage, pages[0]);
            int offset = (pages[1] - 1) * perPage;
            try (Cursor rows = Queries.FavoriteTable.getAllFavoriteGalleriesCursor(query, sort, perPage, offset)) {
                int idColumn = rows.getColumnIndexOrThrow(Queries.GalleryTable.IDGALLERY);
                while (current.getAsBoolean() && rows.moveToNext()) {
                    try {
                        Queries.FavoriteTable.backfillLocalMetadata(activity.getApplicationContext(), rows.getInt(idColumn), current);
                    } catch (RuntimeException error) {
                        LogUtility.w("Unable to backfill local favorite metadata", error);
                    }
                }
            }
            return Queries.FavoriteTable.getAllFavoriteGalleriesCursor(query, sort, perPage, offset);
        }, result -> {
            int oldSize = getItemCount(), newSize = result.getCount();
            cursor = result;
            galleries = new Gallery[newSize];
            activity.onFavoritesLoaded(pages[0], pages[1], newSize, query);
            if (oldSize > newSize) notifyItemRangeRemoved(newSize, oldSize - newSize);
            else if (newSize > oldSize) notifyItemRangeInserted(oldSize, newSize - oldSize);
            notifyItemRangeChanged(0, Math.min(newSize, oldSize));
            setRefresh(false);
        }, () -> {
            activity.onFavoritesLoadFailed();
            setRefresh(false);
        });
    }

    public void setRefresh(boolean refresh) {
        activity.runOnUiThread(() -> activity.getRefresher().setRefreshing(refresh));
    }

    public void close() {
        loadGeneration++;
        cursor = null;
        galleries = new Gallery[0];
        queryLoader.close();
    }

    public Collection<Gallery> getAllGalleries() {
        if (cursor == null) return Collections.emptyList();
        int count = cursor.getCount();
        ArrayList<Gallery> galleries = new ArrayList<>(count);
        for (int i = 0; i < count; i++) galleries.add(galleryFromPosition(i));
        return galleries;
    }

    public void randomGallery() {
        if (cursor == null || cursor.getCount() < 1) return;
        startGallery(galleryFromPosition(Utility.RANDOM.nextInt(cursor.getCount())));
    }
}
