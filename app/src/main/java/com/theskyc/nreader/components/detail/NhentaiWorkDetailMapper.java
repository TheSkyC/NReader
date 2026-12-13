// NReader modifications by TheSkyC (2026); see NOTICE.
package com.theskyc.nreader.components.detail;

import androidx.annotation.NonNull;

import com.theskyc.nreader.api.components.Gallery;
import com.theskyc.nreader.api.components.GenericGallery;
import com.theskyc.nreader.api.local.LocalGallery;
import com.theskyc.nreader.api.components.Tag;
import com.theskyc.nreader.api.enums.TagType;
import com.theskyc.nreader.api.source.DirectorySnapshot;
import com.theskyc.nreader.api.source.ReadingUnit;
import com.theskyc.nreader.api.source.UnitAccess;
import com.theskyc.nreader.api.source.UnitKey;
import com.theskyc.nreader.api.source.WorkDetailContent;
import com.theskyc.nreader.api.source.WorkKey;
import com.theskyc.nreader.api.source.WorkDetailPreviewPage;
import android.net.Uri;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Objects;

/** Maps NH's resolved gallery record to the shared work-detail contract. */
public final class NhentaiWorkDetailMapper {
    private NhentaiWorkDetailMapper() { }

    @NonNull
    public static WorkDetailContent toContent(@NonNull WorkKey workKey, @NonNull Gallery gallery) {
        return map(workKey, gallery);
    }

    @NonNull
    public static WorkDetailContent toContent(@NonNull WorkKey workKey, @NonNull LocalGallery gallery) {
        return map(workKey, gallery);
    }

    @NonNull
    private static WorkDetailContent map(@NonNull WorkKey workKey,
                                         @NonNull GenericGallery gallery) {
        Objects.requireNonNull(workKey, "workKey");
        Objects.requireNonNull(gallery, "gallery");
        if (gallery.getId() <= 0 || !Integer.toString(gallery.getId()).equals(workKey.nativeId())) {
            throw new IllegalArgumentException("Gallery identity does not match the requested work");
        }
        List<String> contributors = new ArrayList<>();
        List<String> tags = new ArrayList<>();
        List<String> categories = new ArrayList<>();
        if (gallery.hasGalleryData()) {
            for (TagType type : new TagType[]{TagType.ARTIST, TagType.GROUP}) {
                for (Tag tag : gallery.getGalleryData().getTags().retrieveForType(type))
                    contributors.add(tag.getName());
            }
            for (Tag tag : gallery.getGalleryData().getTags().getAllTagsList()) {
                if (tag.getType() == TagType.ARTIST || tag.getType() == TagType.GROUP) continue;
                if (tag.getType() == TagType.CATEGORY) categories.add(tag.getName());
                else tags.add(tag.getName());
            }
        }
        UnitKey defaultUnit = UnitKey.defaultUnit(workKey);
        Long pageCount = gallery.getPageCount() > 0 ? (long) gallery.getPageCount() : null;
        ReadingUnit readingUnit = new ReadingUnit(defaultUnit, null, 0L, UnitAccess.AVAILABLE, pageCount);
        DirectorySnapshot directory = new DirectorySnapshot(workKey, DirectorySnapshot.Coverage.COMPLETE,
            DirectorySnapshot.WorkShape.STANDALONE, Collections.singletonList(readingUnit));
        String coverUrl = gallery instanceof Gallery && ((Gallery) gallery).getCover() != null
            ? ((Gallery) gallery).getCover().toString() : null;
        List<WorkDetailPreviewPage> previewPages = new ArrayList<>();
        if (gallery instanceof Gallery && !gallery.getGalleryData().isIncomplete()) {
            List<com.theskyc.nreader.api.components.Page> pages =
                gallery.getGalleryData().getPages();
            int previewCount = Math.min(12, pages.size());
            for (int index = 0; index < previewCount; index++) {
                Uri imageUri = pages.get(index).getThumbnailPath();
                if (imageUri != null && "https".equalsIgnoreCase(imageUri.getScheme()))
                    previewPages.add(new WorkDetailPreviewPage(index + 1L, imageUri));
            }
        }
        return new WorkDetailContent(workKey, gallery.getTitle(), coverUrl, null,
            contributors, tags, categories, null, directory, previewPages);
    }
}
