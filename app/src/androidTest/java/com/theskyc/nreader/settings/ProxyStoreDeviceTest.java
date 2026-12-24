// NReader modifications by TheSkyC (2026); see NOTICE.
package com.theskyc.nreader.settings;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import android.content.Context;
import android.content.ContextWrapper;
import android.content.SharedPreferences;
import android.database.sqlite.SQLiteDatabase;
import android.net.Uri;

import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;

import org.junit.Test;
import org.junit.runner.RunWith;

import com.theskyc.nreader.async.database.DatabaseHelper;
import com.theskyc.nreader.async.database.export.Exporter;
import com.theskyc.nreader.async.database.export.Importer;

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
import java.util.UUID;
import java.util.Comparator;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

@RunWith(AndroidJUnit4.class)
public class ProxyStoreDeviceTest {
    @Test public void failedWritePreservesCommittedSnapshotAndLegacyBackupRecovers() throws Exception {
        Context base = InstrumentationRegistry.getInstrumentation().getTargetContext();
        File directory = Files.createTempDirectory(base.getCacheDir().toPath(), "proxy-commit-test-").toFile();
        Context context = new ContextWrapper(base) {
            @Override public File getNoBackupFilesDir() { return directory; }
        };
        File pending = new File(directory, "proxy.v1.new");
        File committed = new File(directory, "proxy.v1");
        try {
            ProxyStore store = new ProxyStore(context);
            store.save(ProxyConfiguration.http("proxy.invalid", 8080, "user", "secret", 1L));
            byte[] previous = Files.readAllBytes(committed.toPath());
            assertTrue(pending.mkdir());
            assertTrue(new File(pending, "block-write").createNewFile());
            assertThrows(IOException.class, () -> store.save(ProxyConfiguration.direct(2L)));
            assertTrue(Arrays.equals(previous, Files.readAllBytes(committed.toPath())));
            assertEquals(ProxyConfiguration.Mode.HTTP, store.load().mode);
            Files.delete(new File(pending, "block-write").toPath());
            Files.delete(pending.toPath());
            Files.move(committed.toPath(), new File(directory, "proxy.v1.bak").toPath());
            Files.write(committed.toPath(), new byte[] { 0 });
            assertEquals(1L, new ProxyStore(context).load().version);
            store.save(ProxyConfiguration.direct(2L));
            assertEquals(ProxyConfiguration.Mode.DIRECT, new ProxyStore(context).load().mode);
            Files.delete(committed.toPath());
            assertTrue(committed.mkdir());
            assertTrue(new File(committed, "block-rename").createNewFile());
            assertThrows(IOException.class, () -> store.save(ProxyConfiguration.direct(3L)));
            assertFalse(pending.exists());
        } finally {
            try (java.util.stream.Stream<java.nio.file.Path> paths = Files.walk(directory.toPath())) {
                for (java.nio.file.Path path : (Iterable<java.nio.file.Path>) paths.sorted(Comparator.reverseOrder())::iterator)
                    Files.deleteIfExists(path);
            }
        }
    }

    @Test public void manualRestorePreservesCurrentProxy() throws Exception {
        Context base = InstrumentationRegistry.getInstrumentation().getTargetContext();
        assertTrue(base.getPackageName().endsWith(".tagbenchmark"));
        File directory = Files.createTempDirectory(base.getCacheDir().toPath(), "proxy-restore-test-").toFile();
        String prefix = "proxy-restore-test-" + UUID.randomUUID() + "-";
        Context context = new ContextWrapper(base) {
            @Override public File getCacheDir() { return directory; }
            @Override public File getNoBackupFilesDir() { return directory; }
            @Override public SharedPreferences getSharedPreferences(String name, int mode) {
                return base.getSharedPreferences(prefix + name, mode);
            }
            @Override public Context getApplicationContext() { return this; }
        };
        File backup = new File(directory, "backup.zip");
        try (SQLiteDatabase database = SQLiteDatabase.create(null);
             DatabaseHelper helper = new DatabaseHelper(context)) {
            helper.onCreate(database);
            ProxyStore store = new ProxyStore(context);
            store.save(ProxyConfiguration.http("old-proxy.invalid", 8080, "old-user", "old-password", 1L));
            assertTrue(context.getSharedPreferences("Settings", 0).edit().putString("proxy_test_marker", "before").commit());
            Exporter.exportData(context, Uri.fromFile(backup));

            store.save(ProxyConfiguration.http("current-proxy.invalid", 9090, "current-user", "current-password", 2L));
            assertTrue(context.getSharedPreferences("Settings", 0).edit().putString("proxy_test_marker", "after").commit());
            Importer.importData(context, Uri.fromFile(backup));

            ProxyConfiguration restored = new ProxyStore(context).load();
            assertEquals(ProxyConfiguration.Mode.HTTP, restored.mode);
            assertEquals("current-proxy.invalid", restored.host);
            assertEquals(9090, restored.port);
            assertEquals("current-user", restored.username());
            assertEquals("current-password", restored.password());
            assertEquals(2L, restored.version);
            assertEquals("before", context.getSharedPreferences("Settings", 0).getString("proxy_test_marker", null));
        } finally {
            base.deleteSharedPreferences(prefix + "Settings");
            base.deleteSharedPreferences(prefix + "ScrapedTags");
            try (java.util.stream.Stream<java.nio.file.Path> paths = Files.walk(directory.toPath())) {
                for (java.nio.file.Path path : (Iterable<java.nio.file.Path>) paths.sorted(Comparator.reverseOrder())::iterator)
                    Files.deleteIfExists(path);
            }
        }
    }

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
