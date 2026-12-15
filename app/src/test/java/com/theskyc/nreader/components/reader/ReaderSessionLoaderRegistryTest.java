package com.theskyc.nreader.components.reader;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertThrows;

import android.os.CancellationSignal;

import androidx.annotation.NonNull;

import com.theskyc.nreader.api.source.SourceId;
import com.theskyc.nreader.api.source.UnitKey;

import org.junit.Test;

import java.io.IOException;
import java.util.Arrays;

public class ReaderSessionLoaderRegistryTest {
    @Test
    public void registryPreservesRegistrationOrderAndResolvesAnySourceId() {
        FakeLoader nhentai = new FakeLoader(SourceId.NHENTAI);
        FakeLoader jmcomic = new FakeLoader(SourceId.JMCOMIC);
        FakeLoader thirdSource = new FakeLoader(SourceId.of("thirdsource"));
        ReaderSessionLoaderRegistry registry = new ReaderSessionLoaderRegistry(
            Arrays.asList(nhentai, jmcomic, thirdSource));

        assertEquals(Arrays.asList(nhentai, jmcomic, thirdSource), registry.all());
        assertSame(thirdSource, registry.require(SourceId.of("thirdsource")));
        assertNull(registry.find(SourceId.of("missing")));
        assertThrows(IllegalArgumentException.class, () -> registry.require(SourceId.of("missing")));
    }

    @Test
    public void registryRejectsDuplicateSourceLoaders() {
        assertThrows(IllegalArgumentException.class, () -> new ReaderSessionLoaderRegistry(Arrays.asList(
            new FakeLoader(SourceId.JMCOMIC), new FakeLoader(SourceId.JMCOMIC))));
    }

    @Test
    public void jmComicChapterResolvesThroughTheSameSharedReaderRegistry() {
        FakeLoader jmcomic = new FakeLoader(SourceId.JMCOMIC);
        ReaderSessionLoaderRegistry registry = new ReaderSessionLoaderRegistry(
            Arrays.asList(new FakeLoader(SourceId.NHENTAI), jmcomic));
        UnitKey chapter = UnitKey.nativeUnit(
            new com.theskyc.nreader.api.source.WorkKey(SourceId.JMCOMIC, "1488063"), "24681");

        assertSame(jmcomic, registry.require(chapter.workKey().sourceId()));
    }

    private static final class FakeLoader implements SourceReaderSessionLoader {
        private final SourceId sourceId;

        FakeLoader(SourceId sourceId) {
            this.sourceId = sourceId;
        }

        @NonNull
        @Override
        public SourceId sourceId() {
            return sourceId;
        }

        @NonNull
        @Override
        public ReaderSession load(@NonNull UnitKey unitKey, @NonNull String title,
                                  @NonNull CancellationSignal cancellationSignal) throws IOException {
            throw new UnsupportedOperationException("Registry test does not load pages");
        }
    }
}
