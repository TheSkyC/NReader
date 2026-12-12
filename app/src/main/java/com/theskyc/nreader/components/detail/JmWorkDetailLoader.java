// NReader modifications by TheSkyC (2026); see NOTICE.
package com.theskyc.nreader.components.detail;

import android.content.Context;
import android.os.CancellationSignal;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.theskyc.nreader.api.source.SourceId;
import com.theskyc.nreader.api.source.WorkDetailContent;
import com.theskyc.nreader.api.source.WorkKey;
import com.theskyc.nreader.api.source.jm.JmAlbumDetail;
import com.theskyc.nreader.api.source.jm.JmComicSource;
import com.theskyc.nreader.settings.AccountRuntime;
import com.theskyc.nreader.settings.Global;

import java.io.IOException;
import java.util.Objects;

/** Adapts JM provider details to the source-neutral detail model. */
public final class JmWorkDetailLoader implements SourceWorkDetailLoader {
    private final JmComicSource source;

    public JmWorkDetailLoader(@NonNull Context context) {
        Context appContext = Objects.requireNonNull(context, "context").getApplicationContext();
        source = JmComicSource.create(Global.getClient(appContext), AccountRuntime.activeJmSession());
    }

    @NonNull @Override public SourceId sourceId() { return SourceId.JMCOMIC; }

    @Nullable @Override
    public WorkDetailContent load(@NonNull WorkKey workKey,
                                  @NonNull CancellationSignal cancellationSignal) throws IOException {
        if (!SourceId.JMCOMIC.equals(workKey.sourceId())) {
            throw new IllegalArgumentException("JM detail loader received another source");
        }
        JmAlbumDetail detail = source.detail(workKey.nativeId(), cancellationSignal);
        if (detail == null) return null;
        return new WorkDetailContent(detail.workKey(), detail.title(), detail.description(),
            detail.authors(), detail.tags(), detail.views(), detail.likes(), detail.comments(),
            detail.directory());
    }
}
