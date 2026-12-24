// NReader modifications by TheSkyC (2026); see NOTICE.
package com.theskyc.nreader.components.cache;

import android.content.Context;
import android.content.SharedPreferences;

import androidx.annotation.NonNull;

import com.theskyc.nreader.utility.LogUtility;

public final class CacheClearHistory {
    private static final String PREFERENCES = "cache_clear_history";
    private static final String LAST_MANAGED_CLEAR = "last_managed_clear";

    public enum Category {
        IMAGE("image"),
        FAVORITE_PAGES("favorite_pages"),
        BROWSE_PAGES("browse_pages"),
        GALLERY_DETAILS("gallery_details"),
        READER_SNAPSHOTS("reader_snapshots");

        private final String key;

        Category(String key) {
            this.key = key;
        }
    }

    private CacheClearHistory() {
    }

    public static long lastClearedAt(@NonNull Context context, @NonNull Category category) {
        return getTimestamp(context, category.key);
    }

    public static long lastManagedClearAt(@NonNull Context context) {
        return getTimestamp(context, LAST_MANAGED_CLEAR);
    }

    public static void record(@NonNull Context context, @NonNull Category category) {
        record(context, category, System.currentTimeMillis());
    }

    static void recordManagedClear(@NonNull Context context, @NonNull ManagedCacheStorage.ClearResult result,
                                  long timestamp) {
        if (result.imageError == null) record(context, Category.IMAGE, timestamp);
        if (result.favoritePagesCleared) record(context, Category.FAVORITE_PAGES, timestamp);
        if (result.browsePagesCleared) record(context, Category.BROWSE_PAGES, timestamp);
        if (result.galleryDetailsCleared) record(context, Category.GALLERY_DETAILS, timestamp);
        if (result.readerSnapshotsCleared) record(context, Category.READER_SNAPSHOTS, timestamp);

        if (result.imageError == null && result.favoritePagesCleared && result.browsePagesCleared
            && result.galleryDetailsCleared && result.readerSnapshotsCleared && !result.readerSnapshotsSkipped) {
            recordTimestamp(context, LAST_MANAGED_CLEAR, timestamp);
        }
    }

    static void record(@NonNull Context context, @NonNull Category category, long timestamp) {
        recordTimestamp(context, category.key, timestamp);
    }

    private static void recordTimestamp(@NonNull Context context, String key, long timestamp) {
        try {
            preferences(context).edit().putLong(key, Math.max(0L, timestamp)).apply();
        } catch (RuntimeException error) {
            LogUtility.w("Unable to save cache clearing time", error);
        }
    }

    private static long getTimestamp(@NonNull Context context, String key) {
        try {
            return preferences(context).getLong(key, 0L);
        } catch (RuntimeException error) {
            LogUtility.w("Unable to read cache clearing time", error);
            return 0L;
        }
    }

    private static SharedPreferences preferences(Context context) {
        return context.getApplicationContext().getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE);
    }
}
