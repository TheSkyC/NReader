// NReader modifications by TheSkyC (2026); see NOTICE.
package com.theskyc.nreader.components.detail;

import android.content.Context;
import android.os.CancellationSignal;

import androidx.annotation.NonNull;
import androidx.annotation.WorkerThread;

import com.theskyc.nreader.api.source.SourceId;
import com.theskyc.nreader.api.source.WorkDetailContent;
import com.theskyc.nreader.api.source.WorkKey;

import java.io.IOException;
import java.util.Objects;

/** Adapts resolved NH detail records to the shared work-detail model. */
public final class NhentaiWorkDetailLoader implements SourceWorkDetailLoader {
    private final NhentaiGalleryRepository galleries;

    public NhentaiWorkDetailLoader(@NonNull Context context) {
        galleries = new NhentaiGalleryRepository(Objects.requireNonNull(context, "context"));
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
