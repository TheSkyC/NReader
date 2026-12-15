// NReader modifications by TheSkyC (2026); see NOTICE.
package com.theskyc.nreader.settings;

import android.content.Context;
import android.content.SharedPreferences;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.theskyc.nreader.api.source.SourceId;
import com.theskyc.nreader.api.source.SourceDescriptor;
import com.theskyc.nreader.api.source.SourceRegistry;
import com.theskyc.nreader.async.downloader.SourceDownloadScheduler;

/** Persists the source selected for Explore. */
public final class SourceSelectionStore {
    private static final String PREFERENCES = "source_selection";
    private static final String SELECTED_SOURCE = "selected_source";
    private static final String ENABLED_PREFIX = "enabled.";

    private SourceSelectionStore() { }

    @NonNull
    public static SourceId selected(@NonNull Context context, @NonNull SourceRegistry registry,
                                    @NonNull SourceId fallback) {
        SourceId firstEnabled = firstEnabled(registry, context);
        if (firstEnabled == null) throw new IllegalArgumentException("No enabled source is available");
        String value = preferences(context).getString(SELECTED_SOURCE, SourceId.NHENTAI.value());
        try {
            SourceId sourceId = SourceId.of(value == null ? "" : value);
            return isAvailableAndEnabled(context, registry, sourceId) ? sourceId : firstEnabled;
        } catch (IllegalArgumentException invalidSource) {
            return firstEnabled;
        }
    }

    public static boolean isEnabled(@NonNull Context context, @NonNull SourceRegistry registry,
                                    @NonNull SourceDescriptor descriptor) {
        return context.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE)
            .getBoolean(ENABLED_PREFIX + descriptor.id().value(), descriptor.isEnabledByDefault());
    }

    public static void setEnabled(@NonNull Context context, @NonNull SourceRegistry registry,
                                  @NonNull SourceId sourceId, boolean enabled) {
        SourceDescriptor descriptor = registry.find(sourceId);
        if (descriptor == null || !descriptor.isAvailable()) return;
        if (!enabled && enabled(context, registry).size() <= 1) return;
        context.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE).edit()
            .putBoolean(ENABLED_PREFIX + sourceId.value(), enabled).apply();
        reconcileSourceDownloads(context, sourceId, enabled);
        if (!enabled && sourceId.value().equals(
            context.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE)
                .getString(SELECTED_SOURCE, ""))) {
            SourceId replacement = firstEnabled(registry, context);
            if (replacement != null) select(context, replacement, registry);
        }
    }

    private static void reconcileSourceDownloads(Context context, SourceId sourceId, boolean enabled) {
        SourceDownloadScheduler.sourceEnablementChanged(context, sourceId, enabled);
    }

    @NonNull
    public static java.util.List<SourceDescriptor> enabled(@NonNull Context context,
                                                            @NonNull SourceRegistry registry) {
        java.util.List<SourceDescriptor> result = new java.util.ArrayList<>();
        for (SourceDescriptor descriptor : registry.all()) {
            if (descriptor.isAvailable() && isEnabled(context, registry, descriptor)) result.add(descriptor);
        }
        return result;
    }

    public static void select(@NonNull Context context, @NonNull SourceId sourceId,
                              @NonNull SourceRegistry registry) {
        if (!isAvailableAndEnabled(context, registry, sourceId))
            throw new IllegalArgumentException("Unsupported or disabled Explore source");
        preferences(context).edit().putString(SELECTED_SOURCE, sourceId.value()).apply();
    }

    private static boolean isAvailable(SourceRegistry registry, SourceId sourceId) {
        SourceDescriptor descriptor = registry.find(sourceId);
        return descriptor != null && descriptor.isAvailable();
    }

    private static boolean isAvailableAndEnabled(Context context, SourceRegistry registry,
                                                 SourceId sourceId) {
        SourceDescriptor descriptor = registry.find(sourceId);
        return descriptor != null && descriptor.isAvailable() && isEnabled(context, registry, descriptor);
    }

    @Nullable
    private static SourceId firstEnabled(SourceRegistry registry, Context context) {
        for (SourceDescriptor descriptor : registry.all()) {
            if (descriptor.isAvailable() && isEnabled(context, registry, descriptor)) return descriptor.id();
        }
        return null;
    }

    private static SharedPreferences preferences(Context context) {
        return context.getApplicationContext().getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE);
    }
}
