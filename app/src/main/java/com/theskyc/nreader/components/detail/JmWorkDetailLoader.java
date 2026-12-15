// NReader modifications by TheSkyC (2026); see NOTICE.
package com.theskyc.nreader.components.detail;

import android.content.Context;
import android.os.CancellationSignal;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.theskyc.nreader.R;
import com.theskyc.nreader.api.source.DirectorySnapshot;
import com.theskyc.nreader.api.source.SourceId;
import com.theskyc.nreader.api.source.SourceDisabledException;
import com.theskyc.nreader.api.source.WorkDetailContent;
import com.theskyc.nreader.api.source.WorkKey;
import com.theskyc.nreader.api.source.jm.JmAlbumDetail;
import com.theskyc.nreader.api.source.jm.JmComicSource;
import com.theskyc.nreader.settings.AccountRuntime;
import com.theskyc.nreader.settings.Global;
import com.theskyc.nreader.settings.SourceSelectionStore;
import com.theskyc.nreader.components.BundledSources;
import com.theskyc.nreader.utility.LogUtility;

import java.io.IOException;
import java.text.NumberFormat;
import java.util.Objects;

/** Adapts JM provider details to the source-neutral detail model. */
public final class JmWorkDetailLoader implements SourceWorkDetailLoader {
    private final Context context;

    public JmWorkDetailLoader(@NonNull Context context) {
        this.context = Objects.requireNonNull(context, "context").getApplicationContext();
    }

    @NonNull @Override public SourceId sourceId() { return SourceId.JMCOMIC; }

    @Nullable @Override
    public WorkDetailContent load(@NonNull WorkKey workKey,
                                  @NonNull CancellationSignal cancellationSignal) throws IOException {
        if (!SourceId.JMCOMIC.equals(workKey.sourceId())) {
            throw new IllegalArgumentException("JM detail loader received another source");
        }
        com.theskyc.nreader.api.source.SourceDescriptor descriptor =
            BundledSources.registry().find(SourceId.JMCOMIC);
        if (descriptor == null || !SourceSelectionStore.isEnabled(context,
            BundledSources.registry(), descriptor)) {
            throw new SourceDisabledException(context.getString(R.string.source_jmcomic));
        }
        JmComicSource source = JmComicSource.create(Global.getClient(context), AccountRuntime.activeJmSession());
        JmAlbumDetail detail = source.detail(workKey.nativeId(), cancellationSignal);
        if (detail == null) return null;
        String coverUrl = null;
        try {
            coverUrl = source.coverUri(workKey.nativeId(), cancellationSignal).toString();
        } catch (IOException coverFailure) {
            cancellationSignal.throwIfCanceled();
            LogUtility.w("Unable to resolve JM work cover", coverFailure);
        }
        String views = formatCount(detail.views());
        String likes = formatCount(detail.likes());
        String comments = formatCount(detail.comments());
        CharSequence facts = detail.directory().workShape() == DirectorySnapshot.WorkShape.SERIALIZED
            ? context.getString(R.string.jmcomic_stats_format, views, likes, comments,
                detail.directory().units().size())
            : context.getString(R.string.jmcomic_standalone_stats_format, views, likes, comments);
        return new WorkDetailContent(detail.workKey(), detail.title(), coverUrl, detail.description(),
            detail.authors(), detail.tags(), facts,
            detail.directory());
    }

    @NonNull
    private String formatCount(@Nullable Long count) {
        return count == null ? context.getString(R.string.unknown)
            : NumberFormat.getIntegerInstance().format(count);
    }
}
