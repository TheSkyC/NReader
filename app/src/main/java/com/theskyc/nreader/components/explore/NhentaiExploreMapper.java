// NReader modifications by TheSkyC (2026); see NOTICE.
package com.theskyc.nreader.components.explore;

import androidx.annotation.NonNull;

import com.theskyc.nreader.api.components.GenericGallery;
import com.theskyc.nreader.api.SimpleGallery;
import com.theskyc.nreader.api.source.SourceId;
import com.theskyc.nreader.api.source.SourceWorkSummary;
import com.theskyc.nreader.api.source.WorkKey;

import java.util.ArrayList;
import java.util.List;

/** Maps the legacy NH list records to source-qualified shared card summaries. */
public final class NhentaiExploreMapper {
    private NhentaiExploreMapper() { }

    @NonNull
    public static List<SourceWorkSummary> map(@NonNull List<? extends GenericGallery> galleries) {
        List<SourceWorkSummary> works = new ArrayList<>(galleries.size());
        for (GenericGallery gallery : galleries) {
            if (gallery == null || gallery.getId() <= 0 || !gallery.isValid()) continue;
            String id = Integer.toString(gallery.getId());
            android.net.Uri cover = gallery instanceof SimpleGallery
                ? ((SimpleGallery) gallery).getThumbnail() : null;
            works.add(new SourceWorkSummary(new WorkKey(SourceId.NHENTAI, id), gallery.getTitle(),
                null, cover, gallery));
        }
        return works;
    }
}
