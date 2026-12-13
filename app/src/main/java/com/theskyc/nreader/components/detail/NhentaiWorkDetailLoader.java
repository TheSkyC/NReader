// NReader modifications by TheSkyC (2026); see NOTICE.
package com.theskyc.nreader.components.detail;

import android.content.Context;
import android.content.Intent;
import android.os.Build;
import android.os.CancellationSignal;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.annotation.WorkerThread;

import com.theskyc.nreader.api.source.SourceId;
import com.theskyc.nreader.api.source.WorkDetailContent;
import com.theskyc.nreader.api.source.WorkKey;
import com.theskyc.nreader.api.components.Gallery;
import com.theskyc.nreader.api.local.LocalGallery;

import java.io.IOException;
import java.util.Objects;

/** Adapts resolved NH detail records to the shared work-detail model. */
public final class NhentaiWorkDetailLoader implements SourceWorkDetailLoader {
    private final NhentaiGalleryRepository galleries;
    private final Context context;

    public NhentaiWorkDetailLoader(@NonNull Context context) {
        this.context = Objects.requireNonNull(context, "context").getApplicationContext();
        galleries = new NhentaiGalleryRepository(this.context);
    }

    @Nullable @Override
    public WorkDetailContent load(@NonNull WorkKey workKey, @NonNull CancellationSignal signal,
                                  @Nullable Intent intent) throws IOException {
        if (intent != null) {
            String extra = context.getPackageName() + ".GALLERY";
            Object seeded;
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                seeded = intent.getParcelableExtra(extra, android.os.Parcelable.class);
            } else {
                //noinspection deprecation
                seeded = intent.getParcelableExtra(extra);
            }
            if (seeded instanceof LocalGallery) {
                LocalGallery local = (LocalGallery) seeded;
                if (local.getId() <= 0 || !Integer.toString(local.getId()).equals(workKey.nativeId()))
                    throw new IOException("Seeded NH local identity does not match its route");
                signal.throwIfCanceled();
                return NhentaiWorkDetailMapper.toContent(workKey, local);
            }
            Gallery gallery = seeded instanceof Gallery ? (Gallery) seeded : null;
            if (gallery != null) {
                if (gallery.getId() <= 0 || !Integer.toString(gallery.getId()).equals(workKey.nativeId()))
                    throw new IOException("Seeded NH detail identity does not match its route");
                signal.throwIfCanceled();
                if (!gallery.getGalleryData().isIncomplete() || gallery.getPageCount() > 0)
                    return NhentaiWorkDetailMapper.toContent(workKey, gallery);
            }
        }
        return load(workKey, signal);
    }

    @NonNull @Override public SourceId sourceId() { return SourceId.NHENTAI; }

    @NonNull @Override
    @WorkerThread
    public WorkDetailContent load(@NonNull WorkKey workKey,
                                  @NonNull CancellationSignal cancellationSignal) throws IOException {
        if (!SourceId.NHENTAI.equals(workKey.sourceId())) {
            throw new IllegalArgumentException("NH detail loader received another source");
        }
        return NhentaiWorkDetailMapper.toContent(workKey,
            galleries.load(workKey.nativeId(), cancellationSignal));
    }
}
