// NReader modifications by TheSkyC (2026); see NOTICE.
package com.theskyc.nreader.async.downloader;

import android.app.Application;
import android.content.Context;
import android.provider.Settings;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;

import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28, application = Application.class)
public class RetryClockIdentityTest {
    @Test
    public void installationIdentitySurvivesReadsAndChangesAfterLoss() throws Exception {
        Context context = RuntimeEnvironment.getApplication();
        File file = new File(context.getNoBackupFilesDir(), "download-retry-clock-id");
        Files.deleteIfExists(file.toPath());
        Settings.Global.putInt(context.getContentResolver(), Settings.Global.BOOT_COUNT, 9);
        RetryClockIdentity.Identity first = RetryClockIdentity.read(context);
        assertNotNull(first);
        assertEquals(9, first.boot);
        assertEquals(first.installation, RetryClockIdentity.read(context).installation);
        Files.delete(file.toPath());
        RetryClockIdentity.Identity replaced = RetryClockIdentity.read(context);
        assertNotNull(replaced);
        assertNotEquals(first.installation, replaced.installation);
    }

    @Test
    public void corruptIdentityAndUnavailableBootCountFailClosed() throws Exception {
        Context context = RuntimeEnvironment.getApplication();
        File file = new File(context.getNoBackupFilesDir(), "download-retry-clock-id");
        Settings.Global.putInt(context.getContentResolver(), Settings.Global.BOOT_COUNT, 9);
        Files.write(file.toPath(), "corrupt".getBytes(StandardCharsets.US_ASCII));
        assertNull(RetryClockIdentity.read(context));
        Settings.Global.putInt(context.getContentResolver(), Settings.Global.BOOT_COUNT, -1);
        assertNull(RetryClockIdentity.read(context));
        Files.deleteIfExists(file.toPath());
    }
}
