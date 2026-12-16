// NReader modifications by TheSkyC (2026); see NOTICE.
package com.theskyc.nreader.components.reader;

import android.os.CancellationSignal;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ProgressBar;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.recyclerview.widget.RecyclerView;

import com.bumptech.glide.RequestManager;
import com.theskyc.nreader.R;
import com.theskyc.nreader.components.GlideX;
import com.theskyc.nreader.github.chrisbanes.photoview.PhotoView;
import com.theskyc.nreader.utility.LogUtility;

import java.io.IOException;
import java.util.HashSet;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.Objects;

/** Shared paged reader adapter for source-pinned reader sessions. */
public final class ReaderPageAdapter extends RecyclerView.Adapter<ReaderPageAdapter.PageHolder> {
    private static final ExecutorService PAGE_REQUESTS = Executors.newFixedThreadPool(2);

    private final Set<CancellationSignal> pendingRequests = new HashSet<>();
    private final Set<PageHolder> boundHolders = new HashSet<>();
    @NonNull private final PageInteractionListener pageInteractionListener;
    @Nullable private ReaderSession session;
    private int imageFilter = ReaderImageFilter.NONE;
    private int brightness;
    private int contrast;
    private int saturation;

    public interface PageInteractionListener {
        void onTap(float horizontalPosition);
    }

    public ReaderPageAdapter(@NonNull PageInteractionListener pageInteractionListener) {
        this.pageInteractionListener = Objects.requireNonNull(pageInteractionListener, "pageInteractionListener");
    }

    public void showSession(@Nullable ReaderSession session) {
        cancelPendingRequests();
        this.session = session;
        notifyDataSetChanged();
    }

    public void setImageFilter(int imageFilter) {
        this.imageFilter = ReaderImageFilter.sanitize(imageFilter);
        applyImageAdjustments();
    }

    public void setImageAdjustments(int brightness, int contrast, int saturation) {
        this.brightness = ReaderImageFilter.sanitizeAdjustment(brightness);
        this.contrast = ReaderImageFilter.sanitizeAdjustment(contrast);
        this.saturation = ReaderImageFilter.sanitizeAdjustment(saturation);
        applyImageAdjustments();
    }

    private void applyImageAdjustments() {
        for (PageHolder holder : boundHolders) ReaderImageFilter.apply(
            holder.image, imageFilter, brightness, contrast, saturation);
    }

    public void cancelPendingRequests() {
        for (CancellationSignal request : pendingRequests) request.cancel();
        pendingRequests.clear();
    }

    @NonNull
    @Override
    public PageHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        View page = LayoutInflater.from(parent.getContext()).inflate(R.layout.item_reader_page, parent, false);
        return new PageHolder(page);
    }

    @Override
    public void onBindViewHolder(@NonNull PageHolder holder, int position) {
        boundHolders.add(holder);
        holder.bind(position);
    }

    @Override
    public int getItemCount() {
        ReaderSession current = session;
        return current == null ? 0 : current.pageCount();
    }

    @Override
    public void onViewRecycled(@NonNull PageHolder holder) {
        boundHolders.remove(holder);
        holder.cancelRequest();
        super.onViewRecycled(holder);
    }

    final class PageHolder extends RecyclerView.ViewHolder {
        private final PhotoView image;
        private final ProgressBar progress;
        private final View error;
        private int requestGeneration;
        private int position;
        @Nullable private CancellationSignal signal;

        PageHolder(@NonNull View itemView) {
            super(itemView);
            image = itemView.findViewById(R.id.reader_page_image);
            image.setZoomable(true);
            image.setAllowParentInterceptOnEdge(true);
            image.setParentInterceptVertical(false);
            image.setOnViewTapListener((view, x, y) -> {
                if (view.getWidth() > 0) pageInteractionListener.onTap(x / view.getWidth());
            });
            progress = itemView.findViewById(R.id.reader_page_progress);
            error = itemView.findViewById(R.id.reader_page_error);
            itemView.findViewById(R.id.reader_page_retry).setOnClickListener(view -> bind(position));
        }

        void bind(int pagePosition) {
            cancelRequest();
            position = pagePosition;
            int request = ++requestGeneration;
            ReaderSession current = session;
            if (current == null) return;
            try {
                current.pageAt(pagePosition);
            } catch (IndexOutOfBoundsException invalidPage) {
                showPageError(request);
                return;
            }

            CancellationSignal nextSignal = new CancellationSignal();
            signal = nextSignal;
            pendingRequests.add(nextSignal);
            error.setVisibility(View.GONE);
            progress.setVisibility(View.VISIBLE);
            RequestManager manager = GlideX.with(image);
            if (manager != null) manager.clear(image);
            image.setScale(1f, false);
            image.setImageDrawable(null);
            PAGE_REQUESTS.execute(() -> {
                ReaderPage acquired = null;
                Exception failure = null;
                try {
                    nextSignal.throwIfCanceled();
                    acquired = current.acquirePage(pagePosition, nextSignal);
                } catch (IOException | RuntimeException acquisitionFailure) {
                    failure = acquisitionFailure;
                }
                ReaderPage result = acquired;
                Exception requestFailure = failure;
                itemView.post(() -> {
                    pendingRequests.remove(nextSignal);
                    if (request != requestGeneration || nextSignal.isCanceled() || session != current) return;
                    signal = null;
                    progress.setVisibility(View.GONE);
                    if (requestFailure != null || result == null) {
                        showPageError(request);
                        LogUtility.w("Unable to acquire a reader page", requestFailure);
                        return;
                    }
                    RequestManager requestManager = GlideX.with(image);
                    if (requestManager != null) requestManager.load(result.glideModel()).fitCenter().into(image);
                    ReaderImageFilter.apply(image, imageFilter, brightness, contrast, saturation);
                });
            });
        }

        private void showPageError(int request) {
            if (request != requestGeneration) return;
            progress.setVisibility(View.GONE);
            error.setVisibility(View.VISIBLE);
        }

        void cancelRequest() {
            requestGeneration++;
            CancellationSignal active = signal;
            signal = null;
            if (active != null) {
                pendingRequests.remove(active);
                active.cancel();
            }
            RequestManager manager = GlideX.with(image);
            if (manager != null) manager.clear(image);
            image.setScale(1f, false);
            image.setImageDrawable(null);
            error.setVisibility(View.GONE);
            progress.setVisibility(View.VISIBLE);
        }
    }
}
