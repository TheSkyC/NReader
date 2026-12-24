package com.theskyc.nreader;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNotSame;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

import android.app.Application;
import android.content.ContentProvider;
import android.content.ContentValues;
import android.content.pm.ProviderInfo;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.net.Uri;
import android.os.Looper;
import android.os.ParcelFileDescriptor;
import android.widget.TextView;

import androidx.appcompat.app.AlertDialog;

import com.theskyc.nreader.async.database.DatabaseHelper;
import com.theskyc.nreader.async.database.Queries;
import com.theskyc.nreader.async.database.TagTranslationCatalog;
import com.theskyc.nreader.settings.Database;
import com.theskyc.nreader.settings.Global;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.Shadows;
import org.robolectric.annotation.Config;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.shadows.ShadowContentResolver;
import org.robolectric.shadows.ShadowDialog;
import org.robolectric.util.ReflectionHelpers;

import java.io.ByteArrayInputStream;
import java.io.File;
import java.io.FileNotFoundException;
import java.io.FilterInputStream;
import java.io.IOException;
import java.lang.reflect.Constructor;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28, application = Application.class)
public class TranslationImportRecoveryTest {
    @Test public void removalWhileProviderOpensDocumentPreventsReinstallation() throws Exception {
        Application context = RuntimeEnvironment.getApplication();
        SQLiteDatabase previous = Database.getDatabase();
        File pack = File.createTempFile("tag-translation-provider", ".json", context.getCacheDir());
        CountDownLatch opening = new CountDownLatch(1);
        CountDownLatch resume = new CountDownLatch(1);
        try (DatabaseHelper helper = new DatabaseHelper(context)) {
            SQLiteDatabase database = helper.getWritableDatabase();
            Database.setDatabase(database);
            database.execSQL("INSERT INTO Tags (idTag, name, type, count) VALUES (700003, 'fixture', 3, 1)");
            String json = "{\"schemaVersion\":2,\"locale\":\"ja\",\"revision\":1,"
                + "\"entries\":[{\"id\":700003,\"name\":\"original\"}]}";
            assertTrue(TagTranslationCatalog.apply(database,
                new ByteArrayInputStream(json.getBytes(StandardCharsets.UTF_8)), context.getCacheDir(), () -> false));
            Files.write(pack.toPath(), json.replace("\"revision\":1", "\"revision\":2").getBytes(StandardCharsets.UTF_8));
            BlockingProvider provider = new BlockingProvider(pack, opening, resume);
            ProviderInfo info = new ProviderInfo();
            info.authority = "translation-open-test";
            provider.attachInfo(context, info);
            ShadowContentResolver.registerProviderInternal(info.authority, provider);

            TranslationImportViewModel model = new TranslationImportViewModel();
            TranslationImportViewModel.Result pending = null;
            try {
                assertTrue(model.start(context, Uri.parse("content://translation-open-test/pack")));
                assertTrue(opening.await(10, TimeUnit.SECONDS));
                TagTranslationCatalog.remove(database, "ja");
                resume.countDown();
                long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(10);
                while (model.result().getValue() == null && System.nanoTime() < deadline) {
                    Shadows.shadowOf(Looper.getMainLooper()).idle();
                    Thread.sleep(10);
                }
                TranslationImportViewModel.Result result = model.result().getValue();
                assertNotNull(result);
                assertTrue(result.error instanceof TagTranslationCatalog.ChangedDuringImportException);
                assertFalse(result.changed);
                assertEquals(0, TagTranslationCatalog.installedRevision(database, "ja"));

                pending = result;
                assertTrue(model.start(context, Uri.parse("content://translation-open-test/pack")));
                deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(10);
                while (model.result().getValue() == result && System.nanoTime() < deadline) {
                    Shadows.shadowOf(Looper.getMainLooper()).idle();
                    Thread.sleep(10);
                }
                TranslationImportViewModel.Result retry = model.result().getValue();
                assertNotSame(result, retry);
                assertNotNull(retry);
                assertNull(retry.error);
                assertTrue(retry.changed);
                assertEquals(2, TagTranslationCatalog.installedRevision(database, "ja"));
            } finally {
                resume.countDown();
                long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(10);
                while (model.result().getValue() == pending && System.nanoTime() < deadline) {
                    Shadows.shadowOf(Looper.getMainLooper()).idle();
                    Thread.sleep(10);
                }
            }
        } finally {
            resume.countDown();
            ReflectionHelpers.setStaticField(Database.class, "database", previous);
            Queries.setDb(previous);
            assertTrue(pack.delete());
        }
    }

    private static final class BlockingProvider extends ContentProvider {
        private final File file;
        private final CountDownLatch opening;
        private final CountDownLatch resume;

        private BlockingProvider(File file, CountDownLatch opening, CountDownLatch resume) {
            this.file = file;
            this.opening = opening;
            this.resume = resume;
        }

        @Override public boolean onCreate() { return true; }

        @Override public ParcelFileDescriptor openFile(Uri uri, String mode) throws FileNotFoundException {
            opening.countDown();
            try {
                if (!resume.await(10, TimeUnit.SECONDS)) throw new FileNotFoundException("Provider timed out");
            } catch (InterruptedException error) {
                Thread.currentThread().interrupt();
                throw new FileNotFoundException("Provider interrupted");
            }
            return ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY);
        }

        @Override public Cursor query(Uri uri, String[] projection, String selection, String[] args, String sort) { return null; }
        @Override public String getType(Uri uri) { return "application/json"; }
        @Override public Uri insert(Uri uri, ContentValues values) { throw new UnsupportedOperationException(); }
        @Override public int delete(Uri uri, String selection, String[] args) { throw new UnsupportedOperationException(); }
        @Override public int update(Uri uri, ContentValues values, String selection, String[] args) { throw new UnsupportedOperationException(); }
    }

    @Test public void localImportClosesProviderStreamOnceBeforeReportingSuccess() throws Exception {
        Application context = RuntimeEnvironment.getApplication();
        SQLiteDatabase previous = Database.getDatabase();
        Uri uri = Uri.parse("content://test.invalid/single-close-pack");
        String json = "{\"schemaVersion\":2,\"locale\":\"ja\",\"revision\":1,"
            + "\"entries\":[{\"id\":700002,\"name\":\"translated\"}]}";
        AtomicInteger closes = new AtomicInteger();
        FilterInputStream input = new FilterInputStream(new ByteArrayInputStream(json.getBytes(StandardCharsets.UTF_8))) {
            @Override public void close() throws IOException {
                if (closes.incrementAndGet() > 1) throw new IOException("Stream closed twice");
                super.close();
            }
        };
        Shadows.shadowOf(context.getContentResolver()).registerInputStream(uri, input);
        try (DatabaseHelper helper = new DatabaseHelper(context)) {
            SQLiteDatabase database = helper.getWritableDatabase();
            Database.setDatabase(database);
            database.execSQL("INSERT INTO Tags (idTag, name, type, count) VALUES (700002, 'fixture', 3, 1)");
            TranslationImportViewModel model = new TranslationImportViewModel();
            assertTrue(model.start(context, uri));
            long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(10);
            while (model.result().getValue() == null && System.nanoTime() < deadline) {
                Shadows.shadowOf(Looper.getMainLooper()).idle();
                Thread.sleep(10);
            }
            TranslationImportViewModel.Result result = model.result().getValue();
            assertNotNull(result);
            assertNull(result.error);
            assertTrue(result.changed);
            assertEquals(1, closes.get());
            assertEquals(1, TagTranslationCatalog.installedRevision(database, "ja"));

            Uri failingUri = Uri.parse("content://test.invalid/close-failure-pack");
            String update = json.replace("\"revision\":1", "\"revision\":2");
            FilterInputStream failing = new FilterInputStream(
                new ByteArrayInputStream(update.getBytes(StandardCharsets.UTF_8))) {
                @Override public void close() throws IOException {
                    super.close();
                    throw new IOException("Provider close failed");
                }
            };
            Shadows.shadowOf(context.getContentResolver()).registerInputStream(failingUri, failing);
            assertTrue(model.start(context, failingUri));
            deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(10);
            while (model.result().getValue() == result && System.nanoTime() < deadline) {
                Shadows.shadowOf(Looper.getMainLooper()).idle();
                Thread.sleep(10);
            }
            TranslationImportViewModel.Result failure = model.result().getValue();
            assertNotNull(failure);
            assertTrue(failure.error instanceof IOException);
            assertFalse(failure.changed);
            assertEquals(1, TagTranslationCatalog.installedRevision(database, "ja"));
        } finally {
            ReflectionHelpers.setStaticField(Database.class, "database", previous);
            Queries.setDb(previous);
        }
    }

    @Test public void localDocumentUsesTheRealImporter() throws Exception {
        Application context = RuntimeEnvironment.getApplication();
        SQLiteDatabase previous = Database.getDatabase();
        File pack = File.createTempFile("tag-translation-test", ".json", context.getCacheDir());
        try (DatabaseHelper helper = new DatabaseHelper(context)) {
            SQLiteDatabase database = helper.getWritableDatabase();
            Database.setDatabase(database);
            database.execSQL("INSERT INTO Tags (idTag, name, type, count) VALUES (700001, 'fixture', 3, 1)");
            String json = "{\"schemaVersion\":2,\"locale\":\"ja\",\"revision\":1,"
                + "\"entries\":[{\"id\":700001,\"name\":\"fixture translation\"}]}";
            Files.write(pack.toPath(), json.getBytes(StandardCharsets.UTF_8));
            TranslationImportViewModel model = new TranslationImportViewModel();
            assertTrue(model.start(context, Uri.fromFile(pack)));
            long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(10);
            while (model.result().getValue() == null && System.nanoTime() < deadline) {
                Shadows.shadowOf(Looper.getMainLooper()).idle();
                Thread.sleep(10);
            }
            TranslationImportViewModel.Result result = model.result().getValue();
            assertNotNull(result);
            assertTrue(result.changed);
            assertNull(result.error);
            assertEquals(1, TagTranslationCatalog.installedRevision(database, "ja"));
        } finally {
            ReflectionHelpers.setStaticField(Database.class, "database", previous);
            Queries.setDb(previous);
            assertTrue(pack.delete());
        }
    }

    @Test public void successfulImportReportsOnceAfterRecreation() throws Exception {
        Application context = RuntimeEnvironment.getApplication();
        Global.initFromShared(context);
        CountDownLatch started = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        try (DatabaseHelper database = new DatabaseHelper(context)) {
            database.getWritableDatabase();
            try (ActivityController<SettingsActivity> controller =
                     Robolectric.buildActivity(SettingsActivity.class).setup()) {
                SettingsActivity original = controller.get();
                TranslationImportViewModel model = ReflectionHelpers.getField(original, "translationImport");
                TranslationImportViewModel.ImportOperation operation = (app, uri) -> {
                    started.countDown();
                    try {
                        if (!release.await(10, TimeUnit.SECONDS)) throw new AssertionError("Import timed out");
                    } catch (InterruptedException error) {
                        Thread.currentThread().interrupt();
                        throw new AssertionError(error);
                    }
                    return true;
                };
                ReflectionHelpers.setField(model, "operation", operation);
                assertTrue(model.start(original, Uri.parse("content://test.invalid/pack")));
                assertTrue(started.await(10, TimeUnit.SECONDS));
                controller.recreate();
                SettingsActivity recreated = controller.get();
                assertSame(model, ReflectionHelpers.getField(recreated, "translationImport"));
                release.countDown();
                long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(10);
                while (model.result().getValue() == null && System.nanoTime() < deadline) {
                    Shadows.shadowOf(Looper.getMainLooper()).idle();
                    Thread.sleep(10);
                }
                assertNotNull(model.result().getValue());
                assertNotNull(FeedbackTestSupport.findText(recreated.findViewById(android.R.id.content),
                    recreated.getString(R.string.tag_translation_installed)));
                assertFalse(model.result().getValue().consume());
            }
        } finally {
            release.countDown();
        }
    }

    @Test public void failedImportSurvivesRecreationAndRejectsAnOverlappingImport() throws Exception {
        Application context = RuntimeEnvironment.getApplication();
        Global.initFromShared(context);
        Constructor<TagTranslationCatalog.UnknownTagException> constructor =
            TagTranslationCatalog.UnknownTagException.class.getDeclaredConstructor();
        constructor.setAccessible(true);
        TagTranslationCatalog.UnknownTagException failure = constructor.newInstance();
        CountDownLatch started = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        AtomicInteger calls = new AtomicInteger();
        try (DatabaseHelper database = new DatabaseHelper(context)) {
            database.getWritableDatabase();
            try (ActivityController<SettingsActivity> controller =
                     Robolectric.buildActivity(SettingsActivity.class).setup()) {
                SettingsActivity original = controller.get();
                TranslationImportViewModel model = ReflectionHelpers.getField(original, "translationImport");
                TranslationImportViewModel.ImportOperation operation = (app, uri) -> {
                    calls.incrementAndGet();
                    started.countDown();
                    try {
                        if (!release.await(10, TimeUnit.SECONDS)) throw new AssertionError("Import timed out");
                    } catch (InterruptedException error) {
                        Thread.currentThread().interrupt();
                        throw new AssertionError(error);
                    }
                    throw failure;
                };
                ReflectionHelpers.setField(model, "operation", operation);
                Uri uri = Uri.parse("content://test.invalid/pack");
                ReflectionHelpers.callInstanceMethod(original, "importTranslationPack",
                    ReflectionHelpers.ClassParameter.from(Uri.class, uri));
                assertTrue(started.await(10, TimeUnit.SECONDS));
                controller.recreate();
                SettingsActivity recreated = controller.get();
                assertSame(model, ReflectionHelpers.getField(recreated, "translationImport"));
                ReflectionHelpers.callInstanceMethod(recreated, "importTranslationPack",
                    ReflectionHelpers.ClassParameter.from(Uri.class, uri));
                assertNotNull(FeedbackTestSupport.findText(recreated.findViewById(android.R.id.content),
                    recreated.getString(R.string.tag_translation_import_in_progress)));
                assertEquals(1, calls.get());
                release.countDown();

                long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(10);
                while (model.result().getValue() == null && System.nanoTime() < deadline) {
                    Shadows.shadowOf(Looper.getMainLooper()).idle();
                    Thread.sleep(10);
                }
                assertNotNull(model.result().getValue());
                AlertDialog dialog = (AlertDialog) ShadowDialog.getLatestDialog();
                assertTrue(dialog.isShowing());
                int message = BuildConfig.TAG_CATALOG_MANIFEST_URL.isEmpty()
                    ? R.string.tag_translation_unknown_tags_no_source : R.string.tag_translation_unknown_tags;
                assertEquals(recreated.getString(message),
                    ((TextView) dialog.findViewById(android.R.id.message)).getText().toString());
                controller.pause().stop().start().resume();
                assertSame(dialog, ShadowDialog.getLatestDialog());
                controller.recreate();
                AlertDialog restored = (AlertDialog) ShadowDialog.getLatestDialog();
                assertNotSame(dialog, restored);
                assertTrue(restored.isShowing());
                assertEquals(controller.get().getString(message),
                    ((TextView) restored.findViewById(android.R.id.message)).getText().toString());
                restored.getButton(BuildConfig.TAG_CATALOG_MANIFEST_URL.isEmpty()
                    ? AlertDialog.BUTTON_POSITIVE : AlertDialog.BUTTON_NEGATIVE).performClick();
                Shadows.shadowOf(Looper.getMainLooper()).idle();
                assertFalse(model.result().getValue().consume());
                controller.recreate();
                assertSame(restored, ShadowDialog.getLatestDialog());
                assertFalse(restored.isShowing());
            }
        } finally {
            release.countDown();
        }
    }

    @Test public void cancellingUnknownTagDialogAcknowledgesItsResult() throws Exception {
        Application context = RuntimeEnvironment.getApplication();
        Global.initFromShared(context);
        Constructor<TagTranslationCatalog.UnknownTagException> constructor =
            TagTranslationCatalog.UnknownTagException.class.getDeclaredConstructor();
        constructor.setAccessible(true);
        TranslationImportViewModel.Result result = new TranslationImportViewModel.Result(false, constructor.newInstance());
        try (DatabaseHelper database = new DatabaseHelper(context)) {
            database.getWritableDatabase();
            try (ActivityController<SettingsActivity> controller =
                     Robolectric.buildActivity(SettingsActivity.class).setup()) {
                ReflectionHelpers.callInstanceMethod(controller.get(), "showTranslationImportResult",
                    ReflectionHelpers.ClassParameter.from(TranslationImportViewModel.Result.class, result));
                AlertDialog dialog = (AlertDialog) ShadowDialog.getLatestDialog();
                assertTrue(dialog.isShowing());
                dialog.cancel();
                Shadows.shadowOf(Looper.getMainLooper()).idle();
                assertFalse(result.consume());
            }
        }
    }
}
