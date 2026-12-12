// NReader modifications by TheSkyC (2026); see NOTICE.
package com.theskyc.nreader.components.detail;

import android.content.Context;
import android.os.CancellationSignal;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.theskyc.nreader.api.source.SourceId;
import com.theskyc.nreader.api.source.WorkDetailContent;
import com.theskyc.nreader.api.source.WorkKey;
import com.theskyc.nreader.R;
import com.theskyc.nreader.api.source.jm.JmAlbumDetail;
import com.theskyc.nreader.api.source.jm.JmComicSource;
import com.theskyc.nreader.settings.AccountRuntime;
import com.theskyc.nreader.settings.Global;

import java.io.IOException;
import java.text.NumberFormat;
import java.util.Objects;

/** Adapts JM provider details to the source-neutral detail model. */
public final class JmWorkDetailLoader implements SourceWorkDetailLoader {
    private final JmComicSource source;
    private final Context context;

    public JmWorkDetailLoader(@NonNull Context context) {
        this.context = Objects.requireNonNull(context, "context").getApplicationContext();
        source = JmComicSource.create(Global.getClient(this.context), AccountRuntime.activeJmSession());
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
        int unitCount = detail.directory().units().size();
        CharSequence facts = context.getString(R.string.jmcomic_stats_format,
            formatCount(detail.views()), formatCount(detail.likes()),
            formatCount(detail.comments()), unitCount);
        return new WorkDetailContent(detail.workKey(), detail.title(), detail.description(),
            detail.authors(), detail.tags(), facts,
            detail.directory());
    }

    @NonNull
    private String formatCount(@Nullable Long count) {
        return count == null ? context.getString(R.string.unknown)
            : NumberFormat.getIntegerInstance().format(count);
    }
}
