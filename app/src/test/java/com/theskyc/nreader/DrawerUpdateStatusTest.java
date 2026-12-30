package com.theskyc.nreader;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;

import android.app.Application;

import com.theskyc.nreader.async.UpdateMetadataStore;
import com.theskyc.nreader.async.update.UpdateState;
import com.theskyc.nreader.settings.Global;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28, application = Application.class)
public class DrawerUpdateStatusTest {
    private static final String BETA = "99.0.0-beta.12";
    private static final String APK = "/test/update.apk";
    private UpdateMetadataStore metadata;
    private boolean previousBeta;

    @Before
    public void setUp() {
        metadata = new UpdateMetadataStore(RuntimeEnvironment.getApplication());
        previousBeta = Global.isEnableBeta();
        Global.setEnableBeta(true);
        metadata.saveSelectedRelease(BETA, BuildConfig.VERSION_CODE + 1L, "https://example.com/update.apk",
            "Beta release", true, "a".repeat(64), 4000L);
    }

    @After
    public void tearDown() {
        Global.setEnableBeta(previousBeta);
    }

    @Test
    public void checkedReleaseRemainsVisibleDuringRefreshAndRetrievalFailure() {
        assertBadge(UpdateState.available(BETA, 1L), R.string.drawer_update_available);
        assertBadge(UpdateState.checking(2L), R.string.drawer_update_available);
        assertBadge(UpdateState.error(BETA, null, "metadata", 3L), R.string.drawer_update_available);
        assertNull(DrawerUpdateStatus.from(UpdateState.available("99.0.1-beta.1", 4L), metadata));
        assertNull(DrawerUpdateStatus.from(UpdateState.idle(5L), metadata));
    }

    @Test
    public void downloadPhasesFollowTheTaskAcrossChannelChanges() {
        Global.setEnableBeta(false);
        assertNull(DrawerUpdateStatus.from(UpdateState.available(BETA, 1L), metadata));
        assertNull(DrawerUpdateStatus.from(UpdateState.checking(2L), metadata));
        assertBadge(UpdateState.queued(BETA, APK, 4000L, 3L), R.string.drawer_update_downloading);
        assertBadge(UpdateState.downloading(BETA, APK, 2000L, 4000L, 4L), R.string.drawer_update_downloading);
        assertBadge(UpdateState.readyToInstall(BETA, APK, 4000L, 5L), R.string.drawer_update_ready);
        assertNull(DrawerUpdateStatus.from(
            UpdateState.readyToInstall(BuildConfig.VERSION_NAME, APK, 4000L, 6L), metadata));
    }

    private void assertBadge(UpdateState state, int label) {
        DrawerUpdateStatus update = DrawerUpdateStatus.from(state, metadata);
        assertNotNull(update);
        assertEquals(BETA, update.version);
        assertEquals(label, update.label);
    }
}
