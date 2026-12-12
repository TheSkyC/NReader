// NReader modifications by TheSkyC (2026); see NOTICE.
package com.theskyc.nreader.settings;

import android.content.Context;
import android.content.SharedPreferences;

import androidx.annotation.NonNull;

import com.theskyc.nreader.api.source.SourceId;
import com.theskyc.nreader.api.source.SourceDescriptor;
import com.theskyc.nreader.api.source.SourceRegistry;

/** Persists the source selected for Explore. */
public final class SourceSelectionStore {
    private static final String PREFERENCES = "source_selection";
    private static final String SELECTED_SOURCE = "selected_source";

    private SourceSelectionStore() { }

    @NonNull
    public static SourceId selected(@NonNull Context context, @NonNull SourceRegistry registry,
                                    @NonNull SourceId fallback) {
        if (!isAvailable(registry, fallback)) throw new IllegalArgumentException("Fallback source is unavailable");
        String value = preferences(context).getString(SELECTED_SOURCE, SourceId.NHENTAI.value());
        try {
            SourceId sourceId = SourceId.of(value == null ? "" : value);
            return isAvailable(registry, sourceId) ? sourceId : fallback;
        } catch (IllegalArgumentException invalidSource) {
            return fallback;
        }
    }

    public static void select(@NonNull Context context, @NonNull SourceId sourceId,
                              @NonNull SourceRegistry registry) {
        if (!isAvailable(registry, sourceId)) throw new IllegalArgumentException("Unsupported Explore source");
        preferences(context).edit().putString(SELECTED_SOURCE, sourceId.value()).apply();
    }

    private static boolean isAvailable(SourceRegistry registry, SourceId sourceId) {
        SourceDescriptor descriptor = registry.find(sourceId);
        return descriptor != null && descriptor.isAvailable();
    }

    private static SharedPreferences preferences(Context context) {
        return context.getApplicationContext().getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE);
    }
}
