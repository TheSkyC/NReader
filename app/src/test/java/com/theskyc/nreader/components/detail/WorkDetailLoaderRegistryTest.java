package com.theskyc.nreader.components.detail;

import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertThrows;

import android.os.CancellationSignal;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.theskyc.nreader.api.source.DirectorySnapshot;
import com.theskyc.nreader.api.source.SourceId;
import com.theskyc.nreader.api.source.WorkDetailContent;
import com.theskyc.nreader.api.source.WorkKey;

import org.junit.Test;

import java.io.IOException;
import java.util.Arrays;
import java.util.Collections;

public class WorkDetailLoaderRegistryTest {
    @Test
    public void dispatchesBySourceAndChecksReturnedIdentity() throws Exception {
        WorkKey key = new WorkKey(SourceId.of("thirdsource"), "opaque-id");
        WorkDetailContent expected = content(key);
        WorkDetailLoaderRegistry registry = new WorkDetailLoaderRegistry(
            Collections.singletonList(new FakeLoader(key.sourceId(), expected)));

        assertSame(expected, registry.load(key, new CancellationSignal()));
        WorkKey wrongKey = new WorkKey(SourceId.of("thirdsource"), "different-id");
        WorkDetailLoaderRegistry mismatched = new WorkDetailLoaderRegistry(
            Collections.singletonList(new FakeLoader(key.sourceId(), expected)));
        assertThrows(IOException.class, () -> mismatched.load(wrongKey, new CancellationSignal()));
        assertThrows(IOException.class, () -> registry.load(
            new WorkKey(SourceId.NHENTAI, "12"), new CancellationSignal()));
    }

    @Test
    public void rejectsDuplicateSourceLoaders() {
        FakeLoader first = new FakeLoader(SourceId.JMCOMIC, null);
        FakeLoader second = new FakeLoader(SourceId.JMCOMIC, null);
        assertThrows(IllegalArgumentException.class,
            () -> new WorkDetailLoaderRegistry(Arrays.asList(first, second)));
    }

    @Test
    public void contentTrimsAndDropsBlankMetadata() {
        WorkKey key = new WorkKey(SourceId.NHENTAI, "12");
        WorkDetailContent content = new WorkDetailContent(key, "Fixture", null,
            Arrays.asList(" Artist ", "  ", null, "Group"),
            Arrays.asList(" Tag ", ""), null, directory(key));

        assertEquals(Arrays.asList("Artist", "Group"), content.contributors());
        assertEquals(Collections.singletonList("Tag"), content.tags());
    }

    private static WorkDetailContent content(WorkKey key) {
        return new WorkDetailContent(key, "Fixture", null, Collections.emptyList(),
            Collections.emptyList(), null, directory(key));
    }

    private static DirectorySnapshot directory(WorkKey key) {
        return new DirectorySnapshot(key, DirectorySnapshot.Coverage.UNKNOWN,
            DirectorySnapshot.WorkShape.UNKNOWN, Collections.emptyList());
    }

    private static final class FakeLoader implements SourceWorkDetailLoader {
        private final SourceId sourceId;
        @Nullable private final WorkDetailContent content;

        FakeLoader(SourceId sourceId, @Nullable WorkDetailContent content) {
            this.sourceId = sourceId;
            this.content = content;
        }

        @NonNull @Override public SourceId sourceId() { return sourceId; }

        @Nullable @Override
        public WorkDetailContent load(@NonNull WorkKey workKey,
                                      @NonNull CancellationSignal cancellationSignal) {
            return content;
        }
    }
}
