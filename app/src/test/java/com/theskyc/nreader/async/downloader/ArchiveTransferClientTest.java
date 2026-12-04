// NReader modifications by TheSkyC (2026); see NOTICE.
package com.theskyc.nreader.async.downloader;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertThrows;

import java.io.File;
import java.io.IOException;
import java.util.Collections;

import okhttp3.HttpUrl;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28)
public class ArchiveTransferClientTest {
    @Rule public final TemporaryFolder folder = new TemporaryFolder();

    @Test public void cancellationHandleStopsTransferBeforeRequestAndRemovesPartialFile() throws Exception {
        File staging = folder.newFolder("staging");
        HttpUrl url = HttpUrl.get("https://archive.example.test/archive.zip");
        ArchiveTransferClient.Policy policy = new ArchiveTransferClient.Policy(
            Collections.singleton("archive.example.test"), 1024, 1000);

        assertThrows(IOException.class, () -> ArchiveTransferClient.download(url, staging, policy,
            () -> true, call -> {
                if (call != null) call.cancel();
            }));

        assertFalse(new File(staging, "archive.zip.part").exists());
        assertFalse(new File(staging, "archive.zip").exists());
    }
}
