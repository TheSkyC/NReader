package com.theskyc.nreader.files;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import android.content.Context;
import android.database.sqlite.SQLiteDatabase;
import android.graphics.Bitmap;

import com.theskyc.nreader.api.source.PageReference;
import com.theskyc.nreader.api.source.SourceId;
import com.theskyc.nreader.api.source.SourcePageManifest;
import com.theskyc.nreader.api.source.UnitKey;
import com.theskyc.nreader.api.source.WorkKey;
import com.theskyc.nreader.async.database.SourceDownloadTask;
import com.theskyc.nreader.async.database.SourceDownloadTaskStore;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;

import java.io.IOException;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.Collections;

@RunWith(RobolectricTestRunner.class)
@org.robolectric.annotation.Config(sdk = 28, application = android.app.Application.class)
public class SourceDownloadFilesTest {
    private static final UnitKey UNIT = UnitKey.nativeUnit(
        new WorkKey(SourceId.JMCOMIC, "files-work"), "chapter-1");
    private static final SourcePageManifest MANIFEST = new SourcePageManifest(
        UNIT, SourcePageManifest.Coverage.COMPLETE,
        Collections.singletonList(new PageReference(1, "page-1")));
    private static final SourcePageManifest THREE_PAGE_MANIFEST = new SourcePageManifest(
        UNIT, SourcePageManifest.Coverage.COMPLETE, Arrays.asList(
            new PageReference(1, "page-1"), new PageReference(2, "page-2"),
            new PageReference(3, "page-3")));
    private static final String FINGERPRINT = "a".repeat(64);
    private static final String OTHER_FINGERPRINT = "b".repeat(64);
    private static final String CLAIM = "0123456789abcdef0123456789abcdef";

    private SQLiteDatabase database;
    private Context context;
    private SourceDownloadTask task;
    private SourceDownloadFiles files;

    @Before
    public void setUp() {
        database = SQLiteDatabase.create(null);
        SourceDownloadTaskStore.createTable(database);
        task = SourceDownloadTaskStore.create(database, UNIT, "Chapter 1", null, 100);
        context = RuntimeEnvironment.getApplication();
        files = new SourceDownloadFiles(context, task);
    }

    @After
    public void tearDown() throws IOException {
        database.close();
        SourceDownloadFiles.recoverInterruptedFiles(context);
        Path directory = context.getFilesDir().toPath().resolve("source-downloads")
            .resolve(SourceId.JMCOMIC.value());
        if (Files.exists(directory)) {
            try (java.nio.file.DirectoryStream<Path> entries = Files.newDirectoryStream(directory)) {
                for (Path entry : entries) SourceDownloadFiles.discardStaging(entry);
            }
        }
    }

    @Test
    public void publishedManifestOpensAsVerifiedOfflineSession() throws Exception {
        Path staging = createStagingWithPage();
        files.publish(staging, MANIFEST);

        assertEquals(MANIFEST.pages(), files.readManifest().pages());
        assertNotNull(files.open("Chapter 1"));
    }

    @Test
    public void incompletePublishKeepsPreviousCompleteCopyReadable() throws Exception {
        files.publish(createStagingWithPage(), MANIFEST);
        Path incomplete = files.prepareStaging();

        assertThrows(IOException.class, () -> files.publish(incomplete, MANIFEST));
        assertEquals(MANIFEST.pages(), files.readManifest().pages());
        assertNotNull(files.open("Chapter 1"));
    }

    @Test
    public void recoveryRestoresInterruptedSwapAndRemovesPartialStaging() throws Exception {
        Path sourceDirectory = context.getFilesDir().toPath().resolve("source-downloads")
            .resolve(SourceId.JMCOMIC.value());
        Files.createDirectories(sourceDirectory);
        Path backup = sourceDirectory.resolve(task.taskId() + ".old-interrupted");
        Path staging = sourceDirectory.resolve(task.taskId() + ".part-interrupted");
        Files.createDirectory(backup);
        writeImage(SourceDownloadFiles.pagePath(backup, 1));
        writeManifest(backup.resolve("manifest.bin"));
        Files.createDirectory(staging);
        Files.write(staging.resolve("partial.page"), new byte[]{1, 2, 3});

        SourceDownloadFiles.recoverInterruptedFiles(context);

        assertEquals(MANIFEST.pages(), files.readManifest().pages());
        assertFalse(Files.exists(staging));
        assertFalse(Files.exists(backup));
    }

    @Test
    public void damagedPageInvalidatesPublishedManifest() throws Exception {
        files.publish(createStagingWithPage(), MANIFEST);
        Path page = context.getFilesDir().toPath().resolve("source-downloads")
            .resolve(SourceId.JMCOMIC.value()).resolve(task.taskId()).resolve("1.page");
        Files.write(page, new byte[0]);

        assertThrows(IOException.class, files::readManifest);
    }

    @Test
    public void verifiedCheckpointCanBeFoundByAnotherClaim() throws Exception {
        Path interrupted = files.prepareStaging(CLAIM, MANIFEST, FINGERPRINT);
        writeImage(SourceDownloadFiles.pagePath(interrupted, 1));
        Path current = files.prepareStaging("fedcba9876543210fedcba9876543210", MANIFEST, FINGERPRINT);

        SourceDownloadFiles.Checkpoint checkpoint = files.findReusableCheckpoint(current, MANIFEST, FINGERPRINT);

        assertNotNull(checkpoint);
        assertEquals(1, checkpoint.completedPages);
        assertEquals(interrupted, checkpoint.directory);
    }

    @Test
    public void checkpointRequiresMatchingPlanAndVerifiedContiguousPages() throws Exception {
        Path interrupted = files.prepareStaging(CLAIM, MANIFEST, FINGERPRINT);
        writeImage(SourceDownloadFiles.pagePath(interrupted, 1));

        assertEquals(1, files.verifiedPagePrefix(interrupted, MANIFEST, FINGERPRINT));
        assertEquals(0, files.verifiedPagePrefix(interrupted, MANIFEST, OTHER_FINGERPRINT));

        Files.write(SourceDownloadFiles.pagePath(interrupted, 1), new byte[0]);
        assertEquals(0, files.verifiedPagePrefix(interrupted, MANIFEST, FINGERPRINT));
    }

    @Test
    public void incomingPageMustVerifyBeforeAtomicPublication() throws Exception {
        Path staging = files.prepareStaging(CLAIM, MANIFEST, FINGERPRINT);
        Path incoming = SourceDownloadFiles.incomingPagePath(staging, 1);
        Files.write(incoming, new byte[0]);

        assertThrows(IOException.class, () -> SourceDownloadFiles.publishVerifiedPage(staging, 1));
        assertFalse(Files.exists(SourceDownloadFiles.pagePath(staging, 1)));

        Files.delete(incoming);
        writeImage(incoming);
        SourceDownloadFiles.publishVerifiedPage(staging, 1);

        assertTrue(Files.isRegularFile(SourceDownloadFiles.pagePath(staging, 1)));
        assertFalse(Files.exists(incoming));
        assertEquals(1, files.verifiedPagePrefix(staging, MANIFEST, FINGERPRINT));
    }

    @Test
    public void startupRecoveryKeepsOnlyRetainedTasksWithValidClaimMarkers() throws Exception {
        Path root = context.getFilesDir().toPath().resolve("source-downloads")
            .resolve(SourceId.JMCOMIC.value());
        Path retained = files.prepareStaging(CLAIM, MANIFEST, FINGERPRINT);
        Path missingMarker = root.resolve(task.taskId() + ".part-fedcba9876543210fedcba9876543210");
        Path invalidClaim = root.resolve(task.taskId() + ".part-invalid");
        Path orphanTask = root.resolve("ffffffffffffffffffffffffffffffff.part-fedcba9876543210fedcba9876543210");
        Files.createDirectory(missingMarker);
        Files.createDirectory(invalidClaim);
        Files.createDirectory(orphanTask);
        Files.copy(retained.resolve("checkpoint.bin"), orphanTask.resolve("checkpoint.bin"));

        SourceDownloadFiles.recoverInterruptedFiles(context, Collections.singleton(task.taskId()));

        assertTrue(Files.isRegularFile(retained.resolve("checkpoint.bin")));
        assertFalse(Files.exists(missingMarker));
        assertFalse(Files.exists(invalidClaim));
        assertFalse(Files.exists(orphanTask));
    }

    @Test
    public void checkpointProgressStopsAtFirstMissingOrDamagedPage() throws Exception {
        Path staging = files.prepareStaging(CLAIM, THREE_PAGE_MANIFEST, FINGERPRINT);
        writeImage(SourceDownloadFiles.pagePath(staging, 1));
        writeImage(SourceDownloadFiles.pagePath(staging, 3));
        writeImage(SourceDownloadFiles.incomingPagePath(staging, 2));

        assertEquals(1, files.verifiedPagePrefix(staging, THREE_PAGE_MANIFEST, FINGERPRINT));

        Files.write(SourceDownloadFiles.pagePath(staging, 2), new byte[0]);
        assertEquals(1, files.verifiedPagePrefix(staging, THREE_PAGE_MANIFEST, FINGERPRINT));

        writeImage(SourceDownloadFiles.pagePath(staging, 2));
        assertEquals(3, files.verifiedPagePrefix(staging, THREE_PAGE_MANIFEST, FINGERPRINT));
    }

    private Path createStagingWithPage() throws IOException {
        Path staging = files.prepareStaging();
        writeImage(SourceDownloadFiles.pagePath(staging, 1));
        return staging;
    }

    private static void writeImage(Path path) throws IOException {
        Bitmap bitmap = Bitmap.createBitmap(2, 2, Bitmap.Config.ARGB_8888);
        try (OutputStream output = Files.newOutputStream(path)) {
            if (!bitmap.compress(Bitmap.CompressFormat.PNG, 100, output)) {
                throw new IOException("Unable to encode image fixture");
            }
        } finally {
            bitmap.recycle();
        }
    }

    private static void writeManifest(Path path) throws IOException {
        try (java.io.DataOutputStream output = new java.io.DataOutputStream(Files.newOutputStream(path))) {
            output.writeInt(1);
            output.writeUTF(UNIT.workKey().sourceId().value());
            output.writeUTF(UNIT.workKey().nativeId());
            output.writeBoolean(false);
            output.writeUTF(UNIT.nativeId());
            output.writeInt(1);
            output.writeBoolean(true);
            output.writeUTF("page-1");
        }
    }
}
