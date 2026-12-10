// NReader modifications by TheSkyC (2026); see NOTICE.
package com.theskyc.nreader.settings;

import android.content.Context;
import android.content.SharedPreferences;

import androidx.annotation.NonNull;

import com.theskyc.nreader.api.source.SourceId;

/** Persists the source selected for Explore. */
public final class SourceSelectionStore {
    private static final String PREFERENCES = "source_selection";
    private static final String SELECTED_SOURCE = "selected_source";

    private SourceSelectionStore() { }

    @NonNull
    public static SourceId selected(@NonNull Context context) {
        String value = preferences(context).getString(SELECTED_SOURCE, SourceId.NHENTAI.value());
        try {
            SourceId sourceId = SourceId.of(value == null ? "" : value);
            return sourceId.equals(SourceId.JMCOMIC) ? sourceId : SourceId.NHENTAI;
        } catch (IllegalArgumentException invalidSource) {
            return SourceId.NHENTAI;
        }
    }

    public static void select(@NonNull Context context, @NonNull SourceId sourceId) {
        if (!sourceId.equals(SourceId.NHENTAI) && !sourceId.equals(SourceId.JMCOMIC)) {
            throw new IllegalArgumentException("Unsupported Explore source");
        }
        preferences(context).edit().putString(SELECTED_SOURCE, sourceId.value()).apply();
    }

    private static SharedPreferences preferences(Context context) {
        return context.getApplicationContext().getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE);
    }
}
