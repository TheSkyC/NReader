// NReader modifications by TheSkyC (2026); see NOTICE.
package com.theskyc.nreader.components;

import androidx.annotation.NonNull;

import com.theskyc.nreader.R;
import com.theskyc.nreader.api.source.SourceDescriptor;
import com.theskyc.nreader.api.source.SourceId;
import com.theskyc.nreader.api.source.SourceRegistry;

import java.util.Arrays;

/** Supplies localized metadata for sources shipped in this application build. */
public final class BundledSources {
    private static final SourceRegistry REGISTRY = createRegistry();

    private BundledSources() { }

    @NonNull
    public static SourceRegistry registry() {
        return REGISTRY;
    }

    @NonNull
    private static SourceRegistry createRegistry() {
        return new SourceRegistry(Arrays.asList(
            new SourceDescriptor(SourceId.NHENTAI, R.string.source_nhentai, true),
            new SourceDescriptor(SourceId.JMCOMIC, R.string.source_jmcomic, true)));
    }
}
