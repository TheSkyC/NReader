package com.theskyc.nreader;

import static org.junit.Assert.assertThrows;

import android.app.Application;
import android.os.CancellationSignal;

import com.theskyc.nreader.api.source.SourceDisabledException;
import com.theskyc.nreader.api.source.SourceId;
import com.theskyc.nreader.api.source.UnitKey;
import com.theskyc.nreader.api.source.WorkKey;
import com.theskyc.nreader.components.BundledSources;
import com.theskyc.nreader.components.detail.JmWorkDetailLoader;
import com.theskyc.nreader.components.reader.JmReaderSessionLoader;
import com.theskyc.nreader.settings.SourceSelectionStore;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28, application = Application.class)
public class SourceDisabledRoutingTest {
    private final Application context = RuntimeEnvironment.getApplication();

    @Before
    public void disableJmSource() {
        SourceSelectionStore.setEnabled(context, BundledSources.registry(), SourceId.JMCOMIC, false);
    }

    @After
    public void enableJmSource() {
        SourceSelectionStore.setEnabled(context, BundledSources.registry(), SourceId.JMCOMIC, true);
    }

    @Test
    public void detailRouteDoesNotRequestRemoteMetadataWhenSourceIsDisabled() {
        JmWorkDetailLoader loader = new JmWorkDetailLoader(context);
        WorkKey work = new WorkKey(SourceId.JMCOMIC, "work-1");

        assertThrows(SourceDisabledException.class,
            () -> loader.load(work, new CancellationSignal()));
    }

    @Test
    public void readerRouteDoesNotRequestRemoteManifestWhenSourceIsDisabled() {
        JmReaderSessionLoader loader = new JmReaderSessionLoader(context);
        UnitKey chapter = UnitKey.nativeUnit(new WorkKey(SourceId.JMCOMIC, "work-1"), "chapter-1");

        assertThrows(SourceDisabledException.class,
            () -> loader.load(chapter, "Chapter 1", new CancellationSignal()));
    }
}
