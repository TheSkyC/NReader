package com.theskyc.nreader.async.database;

import android.content.Context;
import android.net.Uri;

import androidx.annotation.Nullable;

import com.theskyc.nreader.api.SimpleGallery;
import com.theskyc.nreader.api.components.Gallery;
import com.theskyc.nreader.api.components.GalleryData;
import com.theskyc.nreader.files.GalleryFolder;
import com.theskyc.nreader.files.PageFile;
import com.theskyc.nreader.settings.AuthSessionStore;
import com.theskyc.nreader.settings.AuthStore;
import com.theskyc.nreader.utility.LogUtility;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;

/** Reads potential history metadata without writing gallery or tag records. */
public final class HistoryMetadata {
    private HistoryMetadata() {}

    public static boolean matches(SimpleGallery target, SimpleGallery source) {
        return target.getId() == source.getId() && (target.getMediaId() <= 0
            || source.getMediaId() <= 0 || target.getMediaId() == source.getMediaId());
    }

    public static LocalResult local(Context context, SimpleGallery target, boolean needsMetadata) {
        List<SimpleGallery> candidates = new ArrayList<>(2);
        if (needsMetadata) {
            try {
                Gallery saved = Queries.GalleryTable.localMetadataFromId(context, target.getId());
                if (saved != null) {
                    SimpleGallery summary = saved.toSimpleGallery();
                    if (matches(target, summary)) candidates.add(summary);
                }
            } catch (RuntimeException error) {
                LogUtility.w("Unable to read saved history metadata", error);
            }
        }
        Uri cover = readDownload(context, target, needsMetadata ? candidates::add : null);
        return new LocalResult(candidates, cover);
    }

    @Nullable
    static Uri readDownload(Context context, SimpleGallery target, @Nullable Consumer<SimpleGallery> metadata) {
        try {
            GalleryFolder folder = GalleryFolder.fromId(context, target.getId());
            if (folder != null && folder.getId() == target.getId()) {
                GalleryData data = GalleryData.readDownloadMetadata(folder, target.getId(), target.getMediaId());
                if (data != null && metadata != null) {
                    metadata.accept(new SimpleGallery(data, target.getTitle(), target.getThumbnail()));
                }
                PageFile page = folder.getFirstPage();
                if ((data != null || folder.getGalleryDataFile() == null)
                    && page != null && page.isFile() && page.length() > 0) return page.toUri();
            }
        } catch (IOException | RuntimeException error) {
            LogUtility.w("Unable to read downloaded history metadata", error);
        }
        return null;
    }

    @Nullable
    public static CachedResult cached(Context context, SimpleGallery target, String source) {
        String identity = AuthStore.activeIdentity(context);
        if (identity == null && (AuthSessionStore.hasStoredSession(context) || AuthStore.hasCredentials(context)))
            return null;
        GalleryDetailCacheStore.Request read = GalleryDetailCacheStore.beginRead(source, identity, target.getId());
        try (GalleryDetailCacheStore store = GalleryDetailCacheStore.open(context)) {
            GalleryDetailCacheStore.CachedDetail detail = store.load(read, System.currentTimeMillis());
            if (detail != null) {
                SimpleGallery summary = Gallery.fromCachedDetail(context, detail.payload).toSimpleGallery();
                if (matches(target, summary))
                    return new CachedResult(summary, () -> GalleryDetailCacheStore.canDeliverCached(read));
            }
        } catch (IOException | RuntimeException error) {
            LogUtility.w("Unable to read cached history metadata", error);
        }
        return null;
    }

    public static final class LocalResult {
        public final List<SimpleGallery> metadata;
        @Nullable public final Uri cover;

        LocalResult(List<SimpleGallery> metadata, @Nullable Uri cover) {
            this.metadata = metadata;
            this.cover = cover;
        }
    }

    public static final class CachedResult {
        public final SimpleGallery metadata;
        public final BooleanSupplier current;

        CachedResult(SimpleGallery metadata, BooleanSupplier current) {
            this.metadata = metadata;
            this.current = current;
        }
    }
}
