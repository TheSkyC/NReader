// NReader modifications by TheSkyC (2026); see NOTICE.
package com.theskyc.nreader.components.reader;

import android.os.CancellationSignal;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ProgressBar;
import android.graphics.drawable.Drawable;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.recyclerview.widget.RecyclerView;

import com.bumptech.glide.load.DataSource;
import com.bumptech.glide.load.engine.GlideException;
import com.bumptech.glide.RequestManager;
import com.bumptech.glide.load.MultiTransformation;
import com.bumptech.glide.load.resource.bitmap.FitCenter;
import com.bumptech.glide.request.RequestListener;
import com.bumptech.glide.request.target.Target;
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
import java.util.function.IntSupplier;

/** Shared paged reader adapter for source-pinned reader sessions. */
public final class ReaderPageAdapter extends RecyclerView.Adapter<ReaderPageAdapter.PageHolder> {
    private static final ExecutorService PAGE_REQUESTS = Executors.newFixedThreadPool(2);

    private final Set<CancellationSignal> pendingRequests = new HashSet<>();
    private final Set<PageHolder> boundHolders = new HashSet<>();
    @NonNull private final PageInteractionListener pageInteractionListener;
    @NonNull private final IntSupplier pageOrientation;
    @Nullable private ReaderSession session;
    private int imageFilter = ReaderImageFilter.NONE;
    private int brightness;
    private int contrast;
    private int saturation;
    private boolean autoCrop;
    private int scaleMode = ReaderScaleMode.SMART;
    @NonNull private final IntSupplier deviceWidth;
    @NonNull private final IntSupplier deviceHeight;
    @NonNull private final java.util.function.DoubleSupplier smartZoom;

    public interface PageInteractionListener {
        void onTap(float horizontalPosition);
    }

    public ReaderPageAdapter(@NonNull PageInteractionListener pageInteractionListener) {
        this(pageInteractionListener, () -> 0, () -> 0, () -> 1d, () -> 0);
    }

    public ReaderPageAdapter(@NonNull PageInteractionListener pageInteractionListener,
                             @NonNull IntSupplier deviceWidth, @NonNull IntSupplier deviceHeight,
                             @NonNull java.util.function.DoubleSupplier smartZoom) {
        this(pageInteractionListener, deviceWidth, deviceHeight, smartZoom, () -> 0);
    }

    public ReaderPageAdapter(@NonNull PageInteractionListener pageInteractionListener,
                             @NonNull IntSupplier deviceWidth, @NonNull IntSupplier deviceHeight,
                             @NonNull java.util.function.DoubleSupplier smartZoom,
                             @NonNull IntSupplier pageOrientation) {
        this.pageInteractionListener = Objects.requireNonNull(pageInteractionListener, "pageInteractionListener");
        this.deviceWidth = Objects.requireNonNull(deviceWidth, "deviceWidth");
        this.deviceHeight = Objects.requireNonNull(deviceHeight, "deviceHeight");
        this.smartZoom = Objects.requireNonNull(smartZoom, "smartZoom");
        this.pageOrientation = Objects.requireNonNull(pageOrientation, "pageOrientation");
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

    public void setScaleMode(int scaleMode) {
        this.scaleMode = ReaderScaleMode.sanitize(scaleMode);
        for (PageHolder holder : boundHolders) holder.scheduleScaleMode();
    }

    public void setAutoCrop(boolean enabled) {
        if (autoCrop == enabled) return;
        autoCrop = enabled;
        for (PageHolder holder : boundHolders) holder.reload();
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
            image.setMaximumScale(8f);
            image.setAllowParentInterceptOnEdge(true);
            image.setParentInterceptVertical(false);
            image.setOnViewTapListener((view, x, y) -> {
                if (pageOrientation.getAsInt() == RecyclerView.VERTICAL && view.getHeight() > 0)
                    pageInteractionListener.onTap(y / view.getHeight());
                else if (view.getWidth() > 0)
                    pageInteractionListener.onTap(x / view.getWidth());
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
            image.setScaleType(android.widget.ImageView.ScaleType.FIT_CENTER);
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
                    if (requestManager != null) requestManager.load(result.glideModel())
                        .transform(autoCrop
                            ? new MultiTransformation<>(new FitCenter(), new ReaderAutoCropTransformation())
                            : new FitCenter())
                        .listener(new RequestListener<Drawable>() {
                            @Override
                            public boolean onLoadFailed(@Nullable GlideException exception, Object model,
                                                        Target<Drawable> target, boolean firstResource) {
                                return false;
                            }

                            @Override
                            public boolean onResourceReady(Drawable resource, Object model,
                                                           Target<Drawable> target, DataSource dataSource,
                                                           boolean firstResource) {
                                image.post(() -> {
                                    ReaderImageFilter.apply(image, imageFilter, brightness, contrast, saturation);
                                    applyScaleMode();
                                });
                                return false;
                            }
                        }).into(image);
                });
            });
        }

        void scheduleScaleMode() {
            image.post(this::applyScaleMode);
        }

        void reload() {
            bind(position);
        }

        void applyScaleMode() {
            Drawable drawable = image.getDrawable();
            if (drawable == null) return;
            int width = image.getWidth();
            int height = image.getHeight();
            float scale = ReaderScaleMode.calculate(scaleMode, drawable.getIntrinsicWidth(),
                drawable.getIntrinsicHeight(), width, height, deviceWidth.getAsInt(), deviceHeight.getAsInt(),
                (float) smartZoom.getAsDouble(), 8f);
            image.setScale(scale, width / 2f, height / 2f, false);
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
