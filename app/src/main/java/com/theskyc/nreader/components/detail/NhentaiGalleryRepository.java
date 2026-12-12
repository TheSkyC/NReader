// NReader modifications by TheSkyC (2026); see NOTICE.
package com.theskyc.nreader.components.detail;

import android.content.Context;
import android.os.CancellationSignal;

import androidx.annotation.NonNull;
import androidx.annotation.WorkerThread;

import com.theskyc.nreader.api.GalleryDetailRequests;
import com.theskyc.nreader.api.components.Gallery;
import com.theskyc.nreader.api.components.GenericGallery;

import java.io.IOException;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.atomic.AtomicReference;

/** Resolves the current or cached NH detail through the existing request coordinator. */
public final class NhentaiGalleryRepository {
    private final Context context;

    public NhentaiGalleryRepository(@NonNull Context context) {
        this.context = Objects.requireNonNull(context, "context").getApplicationContext();
    }

    @NonNull
    @WorkerThread
    public Gallery load(@NonNull String nativeId, @NonNull CancellationSignal cancellationSignal)
        throws IOException {
        final int galleryId;
        try {
            galleryId = Integer.parseInt(nativeId);
        } catch (NumberFormatException invalidId) {
            throw new IOException("Invalid NH work identifier", invalidId);
        }
        if (galleryId <= 0) throw new IOException("Invalid NH work identifier");
        cancellationSignal.throwIfCanceled();

        CountDownLatch completed = new CountDownLatch(1);
        AtomicReference<Gallery> result = new AtomicReference<>();
        AtomicReference<Exception> failure = new AtomicReference<>();
        AtomicReference<GalleryDetailRequests.Subscription> subscription = new AtomicReference<>();
        cancellationSignal.setOnCancelListener(() -> {
            GalleryDetailRequests.Subscription active = subscription.get();
            if (active != null) active.cancelRequest();
            completed.countDown();
        });
        try {
            GalleryDetailRequests.Subscription active = GalleryDetailRequests.open(context, galleryId,
                new GalleryDetailRequests.Callback() {
                    @Override public void onSuccess(List<GenericGallery> galleries) {
                        result.compareAndSet(null, findGallery(galleries, galleryId));
                        completed.countDown();
                    }

                    @Override public void onCacheHit(List<GenericGallery> galleries, long syncedAt,
                                                     java.util.function.BooleanSupplier valid) {
                        if (valid.getAsBoolean()) result.compareAndSet(null, findGallery(galleries, galleryId));
                    }

                    @Override public void onRelated(List<com.theskyc.nreader.api.SimpleGallery> related) { }

                    @Override public void onFailure(Exception error) {
                        failure.set(error);
                        completed.countDown();
                    }

                    @Override public void onEnd() {
                        completed.countDown();
                    }
                });
            subscription.set(active);
            if (cancellationSignal.isCanceled()) active.cancelRequest();
            completed.await();
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            throw new IOException("Interrupted while loading NH work detail", interrupted);
        } finally {
            cancellationSignal.setOnCancelListener(null);
            GalleryDetailRequests.Subscription active = subscription.get();
            if (active != null) active.cancelRequest();
        }
        cancellationSignal.throwIfCanceled();
        Gallery gallery = result.get();
        if (gallery == null) {
            Exception requestFailure = failure.get();
            if (requestFailure != null) throw new IOException("Unable to load NH work detail", requestFailure);
            throw new IOException("NH work detail was not found");
        }
        return gallery;
    }

    private static Gallery findGallery(List<GenericGallery> galleries, int expectedId) {
        for (GenericGallery item : galleries) {
            if (item instanceof Gallery && item.getId() == expectedId && item.isValid())
                return (Gallery) item;
        }
        return null;
    }
}
