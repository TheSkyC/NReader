// NReader modifications by TheSkyC (2026); see NOTICE.
package com.theskyc.nreader.settings;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import android.content.Context;
import android.net.Uri;

import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;

import org.junit.Test;
import org.junit.runner.RunWith;

import com.theskyc.nreader.async.database.DatabaseHelper;
import com.theskyc.nreader.async.database.export.Exporter;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.Arrays;
import java.util.HashSet;
import java.util.Set;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

@RunWith(AndroidJUnit4.class)
public class ProxyStoreDeviceTest {
    @Test public void manualBackupExcludesProxySettingsAndCredentials() throws Exception {
        Context context = InstrumentationRegistry.getInstrumentation().getTargetContext();
        assertTrue(context.getPackageName().endsWith(".tagbenchmark"));
        ProxyStore store = new ProxyStore(context);
        ProxyConfiguration previous = store.load();
        String host = "proxy-backup-fixture.invalid";
        String password = "proxy-backup-fixture-secret-59b302";
        File backup = new File(context.getCacheDir(), "proxy-backup-device-test.zip");
        try (DatabaseHelper helper = new DatabaseHelper(context)) {
            Database.setDatabase(helper.getWritableDatabase());
            store.save(ProxyConfiguration.http(host, 8080, "proxy-backup-fixture-user", password, 42L));
            Exporter.exportData(context, Uri.fromFile(backup));
            Set<String> entries = new HashSet<>();
            try (ZipInputStream zip = new ZipInputStream(new FileInputStream(backup))) {
                ZipEntry entry;
                while ((entry = zip.getNextEntry()) != null) {
                    assertTrue(entries.add(entry.getName()));
                    ByteArrayOutputStream contents = new ByteArrayOutputStream();
                    byte[] buffer = new byte[4096];
                    int count;
                    while ((count = zip.read(buffer)) != -1) contents.write(buffer, 0, count);
                    String text = new String(contents.toByteArray(), StandardCharsets.UTF_8);
                    assertFalse(text.contains(host));
                    assertFalse(text.contains(password));
                }
            }
            assertEquals(new HashSet<>(Arrays.asList("Manifest.json", "Database.json", "Settings.json", "ScrapedTags.json")), entries);
            assertEquals(password, new ProxyStore(context).load().password());
        } finally {
            store.save(previous);
            Files.deleteIfExists(backup.toPath());
        }
    }

    @Test public void encryptedSettingsReloadAndCorruptionFailsClosed() throws Exception {
        Context context = InstrumentationRegistry.getInstrumentation().getTargetContext();
        assertTrue(context.getPackageName().endsWith(".tagbenchmark"));
        ProxyStore store = new ProxyStore(context);
        ProxyConfiguration previous = store.load();
        String password = "proxy-test-secret-59b302";
        File file = new File(context.getNoBackupFilesDir(), "proxy.v1");
        try {
            store.save(ProxyConfiguration.http("proxy.example", 8080, "testuser", password, 42L));
            byte[] encrypted = Files.readAllBytes(file.toPath());
            assertFalse(new String(encrypted, StandardCharsets.ISO_8859_1).contains(password));

            ProxyConfiguration restored = new ProxyStore(context).load();
            assertEquals(ProxyConfiguration.Mode.HTTP, restored.mode);
            assertEquals("proxy.example", restored.host);
            assertEquals(8080, restored.port);
            assertEquals("testuser", restored.username());
            assertEquals(password, restored.password());
            assertEquals(42L, restored.version);

            try (FileOutputStream output = new FileOutputStream(file)) {
                output.write(new byte[] { 'N', 'R', 'P', 1, 0 });
            }
            assertThrows(IOException.class, () -> new ProxyStore(context).load());
        } finally {
            store.save(previous);
        }
    }
}
