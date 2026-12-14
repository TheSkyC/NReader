// NReader modifications by TheSkyC (2026); see NOTICE.
package com.theskyc.nreader.components.explore;

import android.content.Context;
import android.os.CancellationSignal;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.theskyc.nreader.R;
import com.theskyc.nreader.api.source.SourceId;
import com.theskyc.nreader.api.source.SourcePage;
import com.theskyc.nreader.api.source.WorkKey;
import com.theskyc.nreader.api.source.jm.JmBrowseMode;
import com.theskyc.nreader.api.source.jm.JmCataloguePage;
import com.theskyc.nreader.api.source.jm.JmComicSource;
import com.theskyc.nreader.settings.AccountRuntime;
import com.theskyc.nreader.settings.Global;

import java.io.IOException;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Objects;

/** Adapts the JM catalogue to the shared Explore provider contract. */
public final class JmExploreProvider implements SourceExploreProvider {
    public static final String LATEST_SECTION = "latest";
    public static final String POPULAR_SECTION = "popular";
    private static final List<SourceExploreSection> SECTIONS = Collections.unmodifiableList(Arrays.asList(
        new SourceExploreSection(LATEST_SECTION, R.string.jmcomic_latest),
        new SourceExploreSection(POPULAR_SECTION, R.string.jmcomic_popular)));

    private final Context context;

    public JmExploreProvider(@NonNull Context context) {
        this.context = Objects.requireNonNull(context, "context").getApplicationContext();
    }

    @NonNull @Override public SourceId sourceId() { return SourceId.JMCOMIC; }
    @NonNull @Override public List<SourceExploreSection> sections() { return sectionsForSource(); }
    @Override public int loadErrorMessageResource() { return R.string.jmcomic_load_failed; }

    @NonNull
    static List<SourceExploreSection> sectionsForSource() {
        return SECTIONS;
    }

    @NonNull @Override
    public SourceExplorePage browse(@NonNull String sectionId, @Nullable String continuation,
                                    @NonNull CancellationSignal cancellationSignal) throws IOException {
        return adapt(source().browse(modeForSection(sectionId), pageFor(continuation), cancellationSignal));
    }

    @NonNull
    static JmBrowseMode modeForSection(@NonNull String sectionId) {
        JmBrowseMode mode;
        if (LATEST_SECTION.equals(sectionId)) mode = JmBrowseMode.LATEST;
        else if (POPULAR_SECTION.equals(sectionId)) mode = JmBrowseMode.POPULAR;
        else throw new IllegalArgumentException("Unknown JM Explore section");
        return mode;
    }

    @NonNull @Override
    public SourceExplorePage search(@NonNull String query, @Nullable String continuation,
                                   @NonNull CancellationSignal cancellationSignal) throws IOException {
        return adapt(source().search(query, pageFor(continuation), cancellationSignal));
    }

    static int pageFor(@Nullable String continuation) throws IOException {
        if (continuation == null) throw new IOException("JM catalogue continuation is missing");
        try {
            int page = Integer.parseInt(continuation);
            if (page < 1) throw new NumberFormatException("Page must be positive");
            return page;
        } catch (NumberFormatException invalidContinuation) {
            throw new IOException("Invalid JM catalogue continuation", invalidContinuation);
        }
    }

    @NonNull
    private JmComicSource source() {
        return JmComicSource.create(Global.getClient(context), AccountRuntime.activeJmSession());
    }

    @NonNull
    private static SourceExplorePage adapt(@NonNull JmCataloguePage catalogue) {
        SourcePage<com.theskyc.nreader.api.source.SourceWorkSummary> page = catalogue.page();
        WorkKey directWork = catalogue.redirectWork();
        return new SourceExplorePage(page, directWork);
    }
}
