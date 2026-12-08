// NReader modifications by TheSkyC (2026); see NOTICE.
package com.theskyc.nreader.async.downloader;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import android.app.Application;

import com.theskyc.nreader.api.components.Gallery;
import com.theskyc.nreader.api.enums.TitleType;
import com.theskyc.nreader.settings.Global;

import org.junit.After;
import org.junit.Assume;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.util.ReflectionHelpers;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.util.Base64;
import java.util.Collections;
import java.util.concurrent.atomic.AtomicInteger;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28, application = Application.class)
public class ArchivePublisherTest {
    @Rule public final TemporaryFolder folder = new TemporaryFolder();
    private TitleType previousTitleType;

    private static final byte[] PNG = Base64.getDecoder().decode(
        "iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAQAAAC1HAwCAAAAC0lEQVR42mP8/x8AAwMCAO+/p3sAAAAASUVORK5CYII=");

    @Before
    public void setUp() throws IOException {
        previousTitleType = ReflectionHelpers.getStaticField(Global.class, "titleType");
        ReflectionHelpers.setStaticField(Global.class, "titleType", TitleType.PRETTY);
        Global.DOWNLOADFOLDER = folder.newFolder("downloads");
    }

    @After
    public void tearDown() {
        ReflectionHelpers.setStaticField(Global.class, "titleType", previousTitleType);
        Global.DOWNLOADFOLDER = null;
    }

    @Test
    public void publishesValidatedPagesAndGalleryMarkers() throws Exception {
        Gallery gallery = gallery(RuntimeEnvironment.getApplication(), 401);
        File staging = folder.newFolder("staging");
        File page = page(staging, "1.png");

        File published = ArchivePublisher.publish(gallery, Collections.singletonList(page), 401);

        assertTrue(published.isDirectory());
        assertTrue(new File(published, "1.png").isFile());
        assertTrue(new File(published, ".401").isFile());
        assertTrue(new File(published, ".nomedia").isFile());
        assertFalse(page.exists());
    }

    @Test
    public void writesNonAsciiGalleryMetadataAsUtf8WithoutLeavingTemporaryFiles() throws Exception {
        Gallery gallery = gallery(RuntimeEnvironment.getApplication(), 409, "归档发布测试");
        File staging = folder.newFolder("utf8-staging");
        File page = page(staging, "1.png");

        File published = ArchivePublisher.publish(gallery, Collections.singletonList(page), 409);

        String metadata = new String(java.nio.file.Files.readAllBytes(new File(published, ".nomedia").toPath()),
            java.nio.charset.StandardCharsets.UTF_8);
        assertTrue(metadata.contains("归档发布测试"));
        String[] children = published.list();
        assertNotNull(children);
        assertFalse(java.util.Arrays.stream(children).anyMatch(name -> name.startsWith(".nomedia-") && name.endsWith(".tmp")));
    }

    @Test
    public void reportsProgressAfterEachPageIsPublished() throws Exception {
        Gallery gallery = gallery(RuntimeEnvironment.getApplication(), 403);
        File staging = folder.newFolder("progress-staging");
        File first = page(staging, "1.png");
        File second = page(staging, "2.png");
        java.util.List<Integer> progress = new java.util.ArrayList<>();

        ArchivePublisher.publish(gallery, java.util.Arrays.asList(first, second), 403,
            () -> true, progress::add);

        assertEquals(java.util.Arrays.asList(1, 2), progress);
    }

    @Test
    public void rejectsExistingGalleryPagesBeforeMovingAnyArchivePage() throws Exception {
        Gallery gallery = gallery(RuntimeEnvironment.getApplication(), 404);
        File targetFolder = new File(Global.DOWNLOADFOLDER, gallery.getPathTitle());
        assertTrue(targetFolder.mkdirs());
        assertTrue(new File(targetFolder, ".404").createNewFile());
        File existingPage = page(targetFolder, "1.png");
        File staging = folder.newFolder("conflict-staging");
        File first = page(staging, "1.png");
        File second = page(staging, "2.png");
        java.util.List<Integer> progress = new java.util.ArrayList<>();

        ArchivePublicationException error = assertThrows(ArchivePublicationException.class, () -> ArchivePublisher.publish(gallery,
            java.util.Arrays.asList(first, second), 404, () -> true, progress::add));

        assertEquals(ArchivePublicationException.Kind.CONFLICT, error.kind);
        assertEquals("Archive publication conflicts with existing gallery content", error.getMessage());
        assertArrayEquals(PNG, java.nio.file.Files.readAllBytes(existingPage.toPath()));
        assertTrue(first.isFile());
        assertTrue(second.isFile());
        assertTrue(progress.isEmpty());
        assertFalse(new File(targetFolder, "2.png").exists());
    }

    @Test
    public void publishesIntoFolderContainingOnlyGalleryMetadata() throws Exception {
        Gallery gallery = gallery(RuntimeEnvironment.getApplication(), 405);
        File targetFolder = new File(Global.DOWNLOADFOLDER, gallery.getPathTitle());
        assertTrue(targetFolder.mkdirs());
        assertTrue(new File(targetFolder, ".405").createNewFile());
        File nomedia = new File(targetFolder, ".nomedia");
        try (FileOutputStream output = new FileOutputStream(nomedia)) {
            output.write("existing metadata".getBytes(java.nio.charset.StandardCharsets.UTF_8));
        }
        File staging = folder.newFolder("metadata-staging");
        File page = page(staging, "1.png");

        File published = ArchivePublisher.publish(gallery, Collections.singletonList(page), 405);

        assertEquals(targetFolder.getCanonicalPath(), published.getCanonicalPath());
        assertTrue(new File(published, "1.png").isFile());
        assertTrue(new File(published, ".405").isFile());
        assertTrue(nomedia.isFile());
        assertFalse(page.exists());
    }

    @Test
    public void resumesOnlyTheMatchingInterruptedPublicationMarker() throws Exception {
        Gallery gallery = gallery(RuntimeEnvironment.getApplication(), 408);
        String stagingId = "0123456789abcdef0123456789abcdef";
        File targetFolder = new File(Global.DOWNLOADFOLDER, gallery.getPathTitle());
        assertTrue(targetFolder.mkdirs());
        assertTrue(new File(targetFolder, ".408").createNewFile());
        assertTrue(new File(targetFolder, ".nreader-publish-" + stagingId).createNewFile());
        File staging = folder.newFolder("marker-staging");
        File page = page(staging, "1.png");

        File published = ArchivePublisher.publish(gallery, Collections.singletonList(page), 408,
            () -> true, ignored -> { }, stagingId);

        assertEquals(targetFolder.getCanonicalPath(), published.getCanonicalPath());
        assertTrue(new File(targetFolder, "1.png").isFile());
        assertTrue(new File(targetFolder, ".nreader-publish-" + stagingId).isFile());
    }

    @Test
    public void rejectsMarkerOwnedByAnotherArchiveAttempt() throws Exception {
        Gallery gallery = gallery(RuntimeEnvironment.getApplication(), 410);
        File targetFolder = new File(Global.DOWNLOADFOLDER, gallery.getPathTitle());
        assertTrue(targetFolder.mkdirs());
        assertTrue(new File(targetFolder, ".410").createNewFile());
        String foreignId = "fedcba9876543210fedcba9876543210";
        assertTrue(new File(targetFolder, ".nreader-publish-" + foreignId).createNewFile());
        File staging = folder.newFolder("foreign-marker-staging");
        File page = page(staging, "1.png");

        ArchivePublicationException error = assertThrows(ArchivePublicationException.class, () ->
            ArchivePublisher.publish(gallery, Collections.singletonList(page), 410,
                () -> true, ignored -> { }, "0123456789abcdef0123456789abcdef"));

        assertEquals(ArchivePublicationException.Kind.CONFLICT, error.kind);
        assertTrue(page.isFile());
        assertTrue(new File(targetFolder, ".nreader-publish-" + foreignId).isFile());
    }

    @Test
    public void resumesPagesOwnedByTheInterruptedArchivePublication() throws Exception {
        Gallery gallery = gallery(RuntimeEnvironment.getApplication(), 407);
        String stagingId = "0123456789abcdef0123456789abcdef";
        File targetFolder = new File(Global.DOWNLOADFOLDER, gallery.getPathTitle());
        assertTrue(targetFolder.mkdirs());
        assertTrue(new File(targetFolder, ".nreader-publish-" + stagingId).createNewFile());
        page(targetFolder, "1.png");
        File staging = folder.newFolder("resume-staging");
        File first = page(staging, "1.png");
        File second = page(staging, "2.png");
        java.util.List<Integer> progress = new java.util.ArrayList<>();

        File published = ArchivePublisher.publish(gallery, java.util.Arrays.asList(first, second), 407,
            () -> true, progress::add, stagingId);

        assertEquals(targetFolder.getCanonicalPath(), published.getCanonicalPath());
        assertTrue(new File(published, "1.png").isFile());
        assertTrue(new File(published, "2.png").isFile());
        assertTrue(new File(published, ".407").isFile());
        assertTrue(new File(published, ".nomedia").isFile());
        assertTrue(new File(published, ".nreader-publish-" + stagingId).isFile());
        assertEquals(java.util.Arrays.asList(1, 2), progress);
        assertFalse(first.exists());
        assertFalse(second.exists());
    }

    @Test
    public void rejectsSymlinkedPageDuringPublicationRecovery() throws Exception {
        Gallery gallery = gallery(RuntimeEnvironment.getApplication(), 411);
        String stagingId = "0123456789abcdef0123456789abcdef";
        File targetFolder = new File(Global.DOWNLOADFOLDER, gallery.getPathTitle());
        assertTrue(targetFolder.mkdirs());
        assertTrue(new File(targetFolder, ".nreader-publish-" + stagingId).createNewFile());
        File externalPage = page(folder.getRoot(), "external-page.png");
        try {
            java.nio.file.Files.createSymbolicLink(new File(targetFolder, "1.png").toPath(), externalPage.toPath());
        } catch (UnsupportedOperationException | IOException | SecurityException exception) {
            Assume.assumeTrue("Symbolic links are unavailable", false);
            return;
        }
        File staging = folder.newFolder("symlink-recovery-staging");
        File stagedPage = page(staging, "1.png");

        ArchivePublicationException error = assertThrows(ArchivePublicationException.class, () ->
            ArchivePublisher.publish(gallery, Collections.singletonList(stagedPage), 411,
                () -> true, ignored -> { }, stagingId));

        assertEquals(ArchivePublicationException.Kind.CONFLICT, error.kind);
        assertTrue(java.nio.file.Files.isSymbolicLink(new File(targetFolder, "1.png").toPath()));
        assertArrayEquals(PNG, java.nio.file.Files.readAllBytes(externalPage.toPath()));
        assertTrue(stagedPage.isFile());
    }

    @Test
    public void cancellationAfterMovingPageRollsBackAndRemovesNewFolder() throws Exception {
        Gallery gallery = gallery(RuntimeEnvironment.getApplication(), 402);
        File staging = folder.newFolder("cancel-staging");
        File first = page(staging, "1.png");
        File second = page(staging, "2.png");
        AtomicInteger checks = new AtomicInteger();

        ArchivePublicationException error = assertThrows(ArchivePublicationException.class, () -> ArchivePublisher.publish(gallery,
            java.util.Arrays.asList(first, second), 402, () -> checks.incrementAndGet() < 3));

        File[] children = Global.DOWNLOADFOLDER.listFiles();
        assertNotNull(children);
        assertEquals(0, children.length);
        assertEquals(ArchivePublicationException.Kind.CANCELED, error.kind);
        assertTrue(first.isFile());
        assertTrue(second.isFile());
        assertFalse(new File(Global.DOWNLOADFOLDER, gallery.getPathTitle()).exists());
    }

    @Test
    public void discardIncompleteOnlyRemovesPagesFromItsOwnPublication() throws Exception {
        Gallery gallery = gallery(RuntimeEnvironment.getApplication(), 411);
        String token = "0123456789abcdef0123456789abcdef";
        File existing = new File(Global.DOWNLOADFOLDER, gallery.getPathTitle());
        assertTrue(existing.mkdirs());
        File existingPage = page(existing, "1.png");
        File incomplete = new File(Global.DOWNLOADFOLDER,
            gallery.getPathTitle() + GalleryDownloaderV2.DUPLICATE_EXTENSION + 1);
        assertTrue(incomplete.mkdirs());
        assertTrue(new File(incomplete, "." + gallery.getId()).createNewFile());
        java.nio.file.Files.write(new File(incomplete, ".nreader-publish-" + token).toPath(), new byte[]{2});
        File incompletePage = page(incomplete, "1.png");
        File unrelated = page(incomplete, "notes.png");

        ArchivePublisher.discardIncomplete(gallery.getId(), token);

        assertTrue(existingPage.isFile());
        assertFalse(incompletePage.exists());
        assertTrue(new File(incomplete, "." + gallery.getId()).isFile());
        assertTrue(unrelated.isFile());
    }

    @Test
    public void discardLegacyMarkerPreservesPagesOfUnverifiedOwnership() throws Exception {
        Gallery gallery = gallery(RuntimeEnvironment.getApplication(), 412);
        String token = "0123456789abcdef0123456789abcdef";
        File existing = new File(Global.DOWNLOADFOLDER, gallery.getPathTitle());
        assertTrue(existing.mkdirs());
        File existingPage = page(existing, "1.png");
        File marker = new File(existing, ".nreader-publish-" + token);
        assertTrue(marker.createNewFile());

        ArchivePublisher.discardIncomplete(gallery.getId(), token);

        assertTrue(existingPage.isFile());
        assertFalse(marker.exists());
    }

    @Test
    public void progressCallbackFailureRollsBackPublishedPages() throws Exception {
        Gallery gallery = gallery(RuntimeEnvironment.getApplication(), 406);
        File staging = folder.newFolder("callback-staging");
        File first = page(staging, "1.png");
        File second = page(staging, "2.png");

        ArchivePublicationException error = assertThrows(ArchivePublicationException.class,
            () -> ArchivePublisher.publish(gallery, java.util.Arrays.asList(first, second), 406,
                () -> true, count -> { throw new IllegalStateException("observer failed"); }));

        assertEquals(ArchivePublicationException.Kind.STORAGE, error.kind);
        assertTrue(first.isFile());
        assertTrue(second.isFile());
        assertFalse(new File(Global.DOWNLOADFOLDER, gallery.getPathTitle()).exists());
    }

    private static File page(File directory, String name) throws IOException {
        File page = new File(directory, name);
        try (FileOutputStream output = new FileOutputStream(page)) {
            output.write(PNG);
        }
        return page;
    }

    private static Gallery gallery(Application application, int id) throws IOException {
        return gallery(application, id, "Archive publisher test");
    }

    private static Gallery gallery(Application application, int id, String title) throws IOException {
        return new Gallery(application, "{\"id\":" + id + ",\"num_pages\":2,"
            + "\"title\":{\"pretty\":\"" + title + "\"},"
            + "\"cover\":{\"path\":\"galleries/1/cover.png\"},"
            + "\"thumbnail\":{\"path\":\"galleries/1/thumb.png\"},"
            + "\"pages\":[{\"path\":\"galleries/1/1.png\",\"width\":1,\"height\":1},"
            + "{\"path\":\"galleries/1/2.png\",\"width\":1,\"height\":1}]}", null, false);
    }
}
