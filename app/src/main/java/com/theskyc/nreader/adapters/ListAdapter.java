// Modified for NReader by TheSkyC (2026); see NOTICE.
package com.theskyc.nreader.adapters;

import android.content.Intent;
import android.net.Uri;
import android.text.Layout;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.recyclerview.widget.RecyclerView;
import androidx.recyclerview.widget.DiffUtil;
import androidx.recyclerview.widget.LinearLayoutManager;

import com.bumptech.glide.request.Request;
import com.bumptech.glide.request.target.DrawableImageViewTarget;
import com.theskyc.nreader.GalleryActivity;
import com.theskyc.nreader.HistoryActivity;
import com.theskyc.nreader.MainActivity;
import com.theskyc.nreader.R;
import com.theskyc.nreader.api.InspectorV3;
import com.theskyc.nreader.api.SimpleGallery;
import com.theskyc.nreader.api.components.GenericGallery;
import com.theskyc.nreader.files.LocalDownloadState;
import com.theskyc.nreader.async.database.Queries;
import com.theskyc.nreader.components.activities.BaseActivity;
import com.theskyc.nreader.components.GalleryOpenGate;
import com.theskyc.nreader.components.feedback.FeedbackCenter;
import com.theskyc.nreader.components.feedback.FeedbackMessage;
import com.theskyc.nreader.settings.Global;
import com.theskyc.nreader.settings.TagV2;
import com.theskyc.nreader.utility.ImageDownloadUtility;
import com.theskyc.nreader.utility.LogUtility;

import java.io.File;
import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import me.zhanghai.android.fastscroll.PopupTextProvider;

public class ListAdapter extends RecyclerView.Adapter<GenericAdapter.ViewHolder> implements PopupTextProvider {
    private final List<SimpleGallery> mDataset;
    private final List<SimpleGallery> allDataset = new ArrayList<>();
    private final ExecutorService filterExecutor = Executors.newSingleThreadExecutor();
    private final java.util.concurrent.atomic.AtomicLong filterGeneration = new java.util.concurrent.atomic.AtomicLong();
    private final BaseActivity context;
    private RecyclerView attachedRecycler;
    private boolean loadedDownloadedOnly;
    private boolean loadedFavoriteOnly;
    private int loadedReadingFilter;
    private boolean loadedCustomStatusOnly;

    public ListAdapter(BaseActivity cont) {
        this.context = cont;
        this.mDataset = new ArrayList<>() {
            @Override
            public SimpleGallery get(int index) {
                try {
                    return super.get(index);
                } catch (ArrayIndexOutOfBoundsException ignore) {
                    return null;
                }
            }
        };
    }

    @NonNull
    @Override
    public GenericAdapter.ViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        return new GenericAdapter.ViewHolder(LayoutInflater.from(parent.getContext()).inflate(R.layout.entry_layout, parent, false));
    }

    @Override
    public void onAttachedToRecyclerView(@NonNull RecyclerView recycler) {
        super.onAttachedToRecyclerView(recycler);
        attachedRecycler = recycler;
        GenericAdapter.prepareGalleryGrid(recycler);
    }

    @Override
    public void onDetachedFromRecyclerView(@NonNull RecyclerView recycler) {
        if (attachedRecycler == recycler) attachedRecycler = null;
        super.onDetachedFromRecyclerView(recycler);
    }

    private void loadGallery(final GenericAdapter.ViewHolder holder, SimpleGallery ent) {
        if (context.isFinishing()) return;
        try {
            if (Global.isDestroyed(context)) return;

            Uri local = context instanceof HistoryActivity ? ((HistoryActivity) context).getLocalCover(ent) : null;
            ImageDownloadUtility.loadGalleryCover(context, local == null ? ent.getThumbnail() : local, holder.imgView,
                holder.overlay.getVisibility() == View.VISIBLE);
        } catch (VerifyError ignore) {
        }
    }

    public void retryVisibleHistoryMetadata() {
        if (!(context instanceof HistoryActivity) || attachedRecycler == null) return;
        HistoryActivity history = (HistoryActivity) context;
        for (int index = 0; index < attachedRecycler.getChildCount(); index++) {
            int position = attachedRecycler.getChildAdapterPosition(attachedRecycler.getChildAt(index));
            if (position >= 0 && position < mDataset.size()) history.resolveMetadata(mDataset.get(position));
        }
    }

    public void reloadAttachedCovers() {
        RecyclerView recycler = attachedRecycler;
        if (recycler == null || recycler.getAdapter() != this) return;
        for (int index = 0; index < recycler.getChildCount(); index++) {
            RecyclerView.ViewHolder child = recycler.getChildViewHolder(recycler.getChildAt(index));
            if (!(child instanceof GenericAdapter.ViewHolder) || child.getBindingAdapter() != this) continue;
            int position = child.getBindingAdapterPosition();
            if (position < 0 || position >= mDataset.size()) continue;
            GenericAdapter.ViewHolder holder = (GenericAdapter.ViewHolder) child;
            Request request = new DrawableImageViewTarget(holder.imgView).getRequest();
            if (request != null && request.isComplete()) continue;
            SimpleGallery gallery = mDataset.get(position);
            if (gallery != null) loadGallery(holder, gallery);
        }
    }

    @Override
    public void onBindViewHolder(@NonNull final GenericAdapter.ViewHolder holder, int position) {
        int holderPos = position;
        if (holderPos < 0 || holderPos >= mDataset.size()) return;
        final SimpleGallery ent = mDataset.get(holderPos);
        if (ent == null) return;
        if (context instanceof HistoryActivity)
            ((HistoryActivity) context).resolveMetadata(ent);
        if (context instanceof GalleryActivity) {
            ViewGroup.LayoutParams params = holder.layout.getLayoutParams();
            RecyclerView parent = attachedRecycler;
            if (parent != null) {
                float density = parent.getResources().getDisplayMetrics().density;
                int availableWidth = parent.getWidth() - parent.getPaddingLeft() - parent.getPaddingRight();
                if (availableWidth <= 0) availableWidth = parent.getResources().getDisplayMetrics().widthPixels;
                params.width = relatedCardWidth(availableWidth, density);
            }
            params.height = ViewGroup.LayoutParams.WRAP_CONTENT;
            holder.layout.setLayoutParams(params);
        }
        bindCover(holder, ent, ent.isCoverBlurred());
        holder.pages.setVisibility(View.GONE);
        boolean showFlag = !(context instanceof MainActivity) || ((MainActivity) context).showsGalleryLanguageFlags();
        GenericAdapter.bindLanguage(holder.flag, ent.getLanguage(), showFlag);
        holder.title.setOnClickListener(v -> {
            Layout layout = holder.title.getLayout();
            if (layout.getEllipsisCount(layout.getLineCount() - 1) > 0)
                holder.title.setMaxLines(7);
            else if (holder.title.getMaxLines() == 7) holder.title.setMaxLines(3);
            else holder.layout.performClick();
        });
        holder.layout.setOnClickListener(v -> {
            if (holder.overlay.getVisibility() == View.VISIBLE) {
                holder.overlay.performClick();
                return;
            }
            if (!GalleryOpenGate.tryAcquire(ent.getId())) return;
            if (context instanceof MainActivity)
                ((MainActivity) context).setIdOpenedGallery(ent.getId());
            Intent intent = new Intent(context, GalleryActivity.class);
            intent.putExtra(context.getPackageName() + ".GALLERY", ent);
            try {
                context.startActivity(intent);
            } catch (RuntimeException error) {
                GalleryOpenGate.release();
                throw error;
            }
            if (ent.isCoverBlurred()) bindCover(holder, ent, true);
        });
        holder.overlay.setOnClickListener(v -> bindCover(holder, ent, false));
        holder.overlay.setOnLongClickListener(v -> holder.layout.performLongClick());
        holder.stateBadge.bind(ent);
        GalleryActionSheet.bind(holder.layout, ent, holder.title::getText, () -> {
            if (holder.overlay.getVisibility() == View.VISIBLE) return null;
            Uri local = context instanceof HistoryActivity ? ((HistoryActivity) context).getLocalCover(ent) : null;
            return local == null ? ent.getThumbnail() : local;
        });
    }

    private void bindCover(GenericAdapter.ViewHolder holder, SimpleGallery gallery, boolean covered) {
        holder.overlay.setVisibility(covered ? View.VISIBLE : View.GONE);
        holder.imgView.setImportantForAccessibility(covered
            ? View.IMPORTANT_FOR_ACCESSIBILITY_NO : View.IMPORTANT_FOR_ACCESSIBILITY_AUTO);
        holder.title.setText(covered ? context.getText(R.string.blocking_covered_title) : gallery.getTitle());
        loadGallery(holder, gallery);
    }

    static int relatedCardWidth(int availableWidth, float density) {
        int halfWidth = (availableWidth - Math.round(24 * density)) / 2;
        return Math.max(Math.round(116 * density), Math.min(halfWidth, Math.round(200 * density)));
    }

    public void updateColor(int id) {
        if (id < 0) return;
        int position = -1;
        for (int i = 0; i < mDataset.size(); i++) {
            SimpleGallery gallery= mDataset.get(i);
            if (gallery != null && gallery.getId() == id) {
                position = i;
                break;
            }
        }
        if (position >= 0) notifyItemChanged(position);
    }

    private void downloadGallery(final SimpleGallery ent) {
        InspectorV3.galleryInspector(context, ent.getId(), new InspectorV3.DefaultInspectorResponse() {
            @Override
            public void onFailure(Exception e) {
                super.onFailure(e);
                File file = Global.findGalleryFolder(context, ent.getId());
                if (file != null) {
                    LocalAdapter.startGallery(context, file);
                } else if (context.getMasterLayout() != null) {
                    context.runOnUiThread(() -> {
                            WeakReference<ListAdapter> owner = new WeakReference<>(ListAdapter.this);
                            FeedbackCenter.show(context, new FeedbackMessage(
                                context.getString(R.string.unable_to_connect_to_the_site),
                                FeedbackMessage.Category.ERROR, FeedbackMessage.Priority.NORMAL,
                                "open-gallery", 7000, false, context.getString(R.string.retry),
                                activity -> retryGallery(owner, ent)));
                        }
                    );
                }
            }

            @Override
            public void onSuccess(List<GenericGallery> galleries) {
                if (galleries.size() != 1) {
                    if (context.getMasterLayout() != null) {
                        context.runOnUiThread(() -> FeedbackCenter.show(context, new FeedbackMessage(
                            context.getString(R.string.no_entry_found), FeedbackMessage.Category.WARNING,
                            FeedbackMessage.Priority.ROUTINE, "open-gallery-not-found", 3500,
                            false, null, null)));
                    }
                    return;
                }
                Intent intent = new Intent(context, GalleryActivity.class);
                LogUtility.d(galleries.get(0).toString());
                intent.putExtra(context.getPackageName() + ".GALLERY", galleries.get(0));
                context.runOnUiThread(() -> context.startActivity(intent));
            }
        }).start();
    }

    private static void retryGallery(WeakReference<ListAdapter> owner, SimpleGallery gallery) {
        ListAdapter adapter = owner.get();
        if (adapter != null && !adapter.context.isFinishing() && !adapter.context.isDestroyed())
            adapter.downloadGallery(gallery);
    }


    @Override
    public int getItemCount() {
        return mDataset == null ? 0 : mDataset.size();
    }

    @Nullable
    @Override
    public CharSequence getPopupText(@NonNull View view, int position) {
        if (position < 0 || position >= mDataset.size()) return null;
        SimpleGallery gallery = mDataset.get(position);
        return gallery == null ? null : gallery.isCoverBlurred()
            ? context.getText(R.string.blocking_covered_title) : gallery.getTitle();
    }

    public void setLoadedFilters(boolean downloadedOnly, boolean favoriteOnly, int readingFilter, boolean customStatusOnly) {
        loadedDownloadedOnly = downloadedOnly;
        loadedFavoriteOnly = favoriteOnly;
        loadedReadingFilter = readingFilter;
        loadedCustomStatusOnly = customStatusOnly;
        applyLoadedFilters();
    }

    public boolean isLoadedDownloadedOnly() { return loadedDownloadedOnly; }
    public boolean isLoadedFavoriteOnly() { return loadedFavoriteOnly; }
    public int getLoadedReadingFilter() { return loadedReadingFilter; }
    public boolean isLoadedCustomStatusOnly() { return loadedCustomStatusOnly; }

    private void applyLoadedFilters() {
        long generation = filterGeneration.incrementAndGet();
        List<SimpleGallery> snapshot = new ArrayList<>(allDataset);
        filterExecutor.execute(() -> {
            ArrayList<SimpleGallery> result = new ArrayList<>();
            for (SimpleGallery gallery : snapshot) if (matchesLoadedFilters(gallery)) result.add(gallery);
            context.runOnUiThread(() -> {
                if (generation != filterGeneration.get()) return;
                updateVisibleDataset(result);
            });
        });
    }

    private boolean matchesLoadedFilters(SimpleGallery gallery) {
        int id = gallery.getId();
        File folder = Global.findGalleryFolder(context, id);
        if (loadedDownloadedOnly && folder == null) return false;
        if (loadedFavoriteOnly && !Queries.FavoriteTable.isFavorite(id)) return false;
        boolean reading = Queries.ReadingProgressTable.fromId(id) != null;
        if (loadedReadingFilter == 1 && !reading) return false;
        if (loadedReadingFilter == 2 && reading) return false;
        if (loadedCustomStatusOnly && com.theskyc.nreader.components.status.StatusManager.DEFAULT_STATUS
            .equals(Queries.StatusMangaTable.getStatus(id).name)) return false;
        return true;
    }

    public void addGalleries(List<GenericGallery> galleries) {
        if (android.os.Looper.myLooper() != android.os.Looper.getMainLooper()) {
            List<GenericGallery> snapshot = new ArrayList<>(galleries);
            context.runOnUiThread(() -> addGalleries(snapshot));
            return;
        }
        filterGeneration.incrementAndGet();
        int c = mDataset.size();
        for (GenericGallery g : galleries) {
            SimpleGallery gallery = (SimpleGallery) g;
            allDataset.add(gallery);
            if (!loadedDownloadedOnly && !loadedFavoriteOnly && loadedReadingFilter == 0 && !loadedCustomStatusOnly)
                mDataset.add(gallery);

            LogUtility.d("Simple: " + g);
        }
        LogUtility.d(String.format(Locale.US, "%s,old:%d,new:%d,len%d", this, c, mDataset.size(), galleries.size()));
        if (loadedDownloadedOnly || loadedFavoriteOnly || loadedReadingFilter != 0 || loadedCustomStatusOnly) applyLoadedFilters();
        else context.runOnUiThread(() -> notifyItemRangeInserted(c, galleries.size()));
    }

    public void replaceLastGalleries(int previousCount, List<GenericGallery> galleries) {
        if (android.os.Looper.myLooper() != android.os.Looper.getMainLooper()) {
            List<GenericGallery> snapshot = new ArrayList<>(galleries);
            context.runOnUiThread(() -> replaceLastGalleries(previousCount, snapshot));
            return;
        }
        ArrayList<GenericGallery> combined = replaceLastItems(allDataset, previousCount, galleries);
        restartDataset(combined);
    }

    static <T> ArrayList<T> replaceLastItems(List<? extends T> existing, int previousCount,
                                             List<? extends T> replacement) {
        int retainedCount = Math.max(0, existing.size() - Math.max(0, previousCount));
        ArrayList<T> combined = new ArrayList<>(retainedCount + replacement.size());
        combined.addAll(existing.subList(0, retainedCount));
        combined.addAll(replacement);
        return combined;
    }

    public void restartDataset(List<GenericGallery> galleries) {
        if (android.os.Looper.myLooper() != android.os.Looper.getMainLooper()) {
            List<GenericGallery> snapshot = new ArrayList<>(galleries);
            context.runOnUiThread(() -> restartDataset(snapshot));
            return;
        }
        filterGeneration.incrementAndGet();
        allDataset.clear();
        for (GenericGallery g : galleries)
            if (g instanceof SimpleGallery)
                allDataset.add((SimpleGallery) g);
        if (allDataset.isEmpty()) {
            updateVisibleDataset(java.util.Collections.emptyList());
            return;
        }
        if (loadedDownloadedOnly || loadedFavoriteOnly || loadedReadingFilter != 0 || loadedCustomStatusOnly) {
            applyLoadedFilters();
            return;
        }
        updateVisibleDataset(new ArrayList<>(allDataset));
    }

    private void updateVisibleDataset(List<SimpleGallery> updated) {
        List<SimpleGallery> previous = new ArrayList<>(mDataset);
        LinearLayoutManager layout = attachedRecycler != null
            && attachedRecycler.getLayoutManager() instanceof LinearLayoutManager
            ? (LinearLayoutManager) attachedRecycler.getLayoutManager() : null;
        int position = layout == null ? RecyclerView.NO_POSITION : layout.findFirstVisibleItemPosition();
        View anchor = layout == null ? null : layout.findViewByPosition(position);
        int id = position >= 0 && position < previous.size() ? previous.get(position).getId() : -1;
        boolean horizontal = layout != null && layout.getOrientation() == RecyclerView.HORIZONTAL;
        RecyclerView.LayoutParams margins = anchor == null ? null : (RecyclerView.LayoutParams) anchor.getLayoutParams();
        int offset = anchor == null ? 0 : horizontal
            ? layout.getDecoratedLeft(anchor) - margins.leftMargin - attachedRecycler.getPaddingLeft()
            : layout.getDecoratedTop(anchor) - margins.topMargin - attachedRecycler.getPaddingTop();
        DiffUtil.DiffResult diff = DiffUtil.calculateDiff(new DiffUtil.Callback() {
            @Override public int getOldListSize() { return previous.size(); }
            @Override public int getNewListSize() { return updated.size(); }
            @Override public boolean areItemsTheSame(int oldPosition, int newPosition) {
                return previous.get(oldPosition).getId() == updated.get(newPosition).getId();
            }
            @Override public boolean areContentsTheSame(int oldPosition, int newPosition) {
                return sameGallery(previous.get(oldPosition), updated.get(newPosition));
            }
        });
        mDataset.clear();
        mDataset.addAll(updated);
        diff.dispatchUpdatesTo(this);
        if (layout != null && id > 0) {
            int restored = positionOfGallery(updated, id);
            if (restored != RecyclerView.NO_POSITION && restored != position)
                layout.scrollToPositionWithOffset(restored, offset);
            else if (restored == RecyclerView.NO_POSITION && !updated.isEmpty())
                layout.scrollToPositionWithOffset(0, 0);
        }
    }

    static int positionOfGallery(List<SimpleGallery> galleries, int id) {
        for (int index = 0; index < galleries.size(); index++)
            if (galleries.get(index).getId() == id) return index;
        return RecyclerView.NO_POSITION;
    }

    static boolean sameGallery(SimpleGallery left, SimpleGallery right) {
        if (left == right) return true;
        if (left.getId() != right.getId() || left.getMediaId() != right.getMediaId()
            || left.getPageCount() != right.getPageCount() || left.getLanguage() != right.getLanguage()
            || left.isCoverBlurred() != right.isCoverBlurred() || !Objects.equals(left.getTitle(), right.getTitle())
            || !Objects.equals(left.getThumbnail(), right.getThumbnail())
            || !left.getTagIds().equals(right.getTagIds())) return false;
        if (left.getTags() == null || right.getTags() == null) return left.getTags() == right.getTags();
        List<com.theskyc.nreader.api.components.Tag> oldTags = left.getTags().getAllTagsList();
        List<com.theskyc.nreader.api.components.Tag> newTags = right.getTags().getAllTagsList();
        if (oldTags.size() != newTags.size()) return false;
        for (int index = 0; index < oldTags.size(); index++) {
            if (!oldTags.get(index).toString().equals(newTags.get(index).toString())) return false;
        }
        return true;
    }


    public void resetStatuses() {
        com.theskyc.nreader.async.database.GalleryStateRepository.invalidate();
    }

    public void close() {
        filterGeneration.incrementAndGet();
        filterExecutor.shutdownNow();
    }
}
