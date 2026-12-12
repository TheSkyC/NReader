// NReader modifications by TheSkyC (2026); see NOTICE.
package com.theskyc.nreader.components.detail;

import android.content.Context;
import android.os.CancellationSignal;

import androidx.annotation.NonNull;
import androidx.annotation.WorkerThread;

import com.theskyc.nreader.api.components.Gallery;
import com.theskyc.nreader.api.components.Tag;
import com.theskyc.nreader.api.enums.TagType;
import com.theskyc.nreader.api.source.DirectorySnapshot;
import com.theskyc.nreader.api.source.ReadingUnit;
import com.theskyc.nreader.api.source.SourceId;
import com.theskyc.nreader.api.source.UnitAccess;
import com.theskyc.nreader.api.source.UnitKey;
import com.theskyc.nreader.api.source.WorkDetailContent;
import com.theskyc.nreader.api.source.WorkKey;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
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
        return toContent(workKey, galleries.load(workKey.nativeId(), cancellationSignal));
    }

    @NonNull
    private static WorkDetailContent toContent(WorkKey workKey, Gallery gallery) {
        List<String> contributors = new ArrayList<>();
        for (TagType type : new TagType[]{TagType.ARTIST, TagType.GROUP}) {
            for (Tag tag : gallery.getTags().retrieveForType(type)) contributors.add(tag.getName());
        }
        List<String> tags = new ArrayList<>();
        for (Tag tag : gallery.getTags().getAllTagsList()) tags.add(tag.getName());
        UnitKey defaultUnit = UnitKey.defaultUnit(workKey);
        Long pageCount = gallery.getPageCount() > 0 ? (long) gallery.getPageCount() : null;
        ReadingUnit readingUnit = new ReadingUnit(defaultUnit, null, 0L, UnitAccess.AVAILABLE, pageCount);
        DirectorySnapshot directory = new DirectorySnapshot(workKey, DirectorySnapshot.Coverage.COMPLETE,
            DirectorySnapshot.WorkShape.STANDALONE, Collections.singletonList(readingUnit));
        String coverUrl = gallery.getCover() == null ? null : gallery.getCover().toString();
        return new WorkDetailContent(workKey, gallery.getTitle(), coverUrl, null,
            contributors, tags, null, directory);
    }
}
