// NReader modifications by TheSkyC (2026); see NOTICE.
package com.theskyc.nreader.components;

import android.content.Context;

import androidx.annotation.NonNull;

import com.theskyc.nreader.R;
import com.theskyc.nreader.api.source.SourceDescriptor;
import com.theskyc.nreader.api.source.SourceId;
import com.theskyc.nreader.api.source.SourceRegistry;
import com.theskyc.nreader.components.detail.NhentaiWorkDetailLoader;
import com.theskyc.nreader.components.detail.JmWorkDetailLoader;
import com.theskyc.nreader.components.detail.SourceWorkDetailLoader;
import com.theskyc.nreader.components.detail.WorkDetailLoaderRegistry;
import com.theskyc.nreader.components.explore.JmExploreProvider;
import com.theskyc.nreader.components.explore.NhentaiExploreProvider;
import com.theskyc.nreader.components.explore.SourceExploreProvider;
import com.theskyc.nreader.components.reader.NhentaiReaderSessionLoader;
import com.theskyc.nreader.components.reader.ReaderSessionLoaderRegistry;
import com.theskyc.nreader.components.reader.JmReaderSessionLoader;
import com.theskyc.nreader.components.reader.SourceReaderSessionLoader;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;

/** Supplies localized metadata for sources shipped in this application build. */
public final class BundledSources {
    private static final SourceRegistry REGISTRY = createRegistry();

    private BundledSources() { }

    @NonNull
    public static SourceRegistry registry() {
        return REGISTRY;
    }

    @NonNull
    public static ReaderSessionLoaderRegistry readerSessionLoaders(@NonNull Context context) {
        return new ReaderSessionLoaderRegistry(Arrays.<SourceReaderSessionLoader>asList(
            new NhentaiReaderSessionLoader(context), new JmReaderSessionLoader(context)));
    }

    @NonNull
    public static WorkDetailLoaderRegistry workDetailLoaders(@NonNull Context context) {
        return new WorkDetailLoaderRegistry(Arrays.<SourceWorkDetailLoader>asList(
            new NhentaiWorkDetailLoader(context), new JmWorkDetailLoader(context)));
    }

    @NonNull
    public static List<SourceExploreProvider> exploreProviders(@NonNull Context context) {
        return Arrays.<SourceExploreProvider>asList(
            new NhentaiExploreProvider(context), new JmExploreProvider(context));
    }

    @NonNull
    private static SourceRegistry createRegistry() {
        return new SourceRegistry(Arrays.asList(
            new SourceDescriptor(SourceId.NHENTAI, R.string.source_nhentai, true, true,
                R.string.source_management_nh_capabilities, R.string.source_management_guest_access,
                R.string.source_management_nh_account),
            new SourceDescriptor(SourceId.JMCOMIC, R.string.source_jmcomic, true, true,
                R.string.source_management_jm_capabilities, R.string.source_management_guest_access,
                R.string.source_management_jm_account)));
    }
}
