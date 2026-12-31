package com.theskyc.nreader.components.reader;

import android.app.Application;
import android.os.Bundle;
import android.os.Looper;
import android.view.View;
import android.widget.EditText;
import androidx.appcompat.app.AppCompatActivity;
import androidx.appcompat.app.AlertDialog;
import com.google.android.material.button.MaterialButton;
import com.theskyc.nreader.R;
import com.theskyc.nreader.api.components.Gallery;
import com.theskyc.nreader.async.database.DatabaseHelper;
import com.theskyc.nreader.async.database.Queries;
import com.theskyc.nreader.components.classes.ReaderBookmark;
import com.theskyc.nreader.settings.Login;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.Shadows;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.LooperMode;
import org.robolectric.util.ReflectionHelpers;
import java.util.List;
import java.util.function.BooleanSupplier;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28, application = Application.class)
@LooperMode(LooperMode.Mode.PAUSED)
public class PageActionsTest {
    public static class Host extends AppCompatActivity {
        PageActions actions;
        @Override protected void onCreate(Bundle state) {
            setTheme(R.style.AppTheme_Material3);
            super.onCreate(state);
            actions = new PageActions(this);
            setContentView(new View(this));
        }
    }
    private ActivityController<Host> controller;
    private DatabaseHelper database;
    private Gallery gallery;
    private final PageActions.Renderer renderer = new PageActions.Renderer() {
        @Override public ReaderPageLoadState state(int page) { return ReaderPageLoadState.FAILED; }
        @Override public boolean rotate(int page) { return false; }
        @Override public void retry(int page) { }
    };

    @Before public void setUp() throws Exception {
        controller = Robolectric.buildActivity(Host.class).setup().visible();
        database = new DatabaseHelper(controller.get());
        database.getWritableDatabase();
        gallery = new Gallery(null, "{\"id\":43,\"num_pages\":2,\"title\":{\"pretty\":\"Fixture\"},"
            + "\"pages\":[{\"path\":\"1.png\"},{\"path\":\"2.png\"}]}", null, false);
    }

    @After public void tearDown() {
        controller.pause().stop().destroy();
        database.close();
        Queries.setDb(null);
    }

    @Test public void bookmarkUsesCapturedPageWithoutChangingLegacyMarkerOrProgress() throws Exception {
        Host host = controller.get();
        Queries.ResumeTable.insert(43, 1);
        host.actions.show(host.findViewById(android.R.id.content), new PageActionTarget(gallery, null, 2), renderer, null);
        Object session = ReflectionHelpers.getField(host.actions, "session");
        MaterialButton bookmark = ReflectionHelpers.getField(session, "bookmark");
        await(bookmark::isEnabled);
        bookmark.performClick();
        Shadows.shadowOf(Looper.getMainLooper()).idle();
        AlertDialog editor = ReflectionHelpers.getField(session, "editor");
        ((EditText) editor.findViewById(R.id.reader_bookmark_title)).setText("Captured second page");
        editor.getButton(AlertDialog.BUTTON_POSITIVE).performClick();
        await(() -> !Queries.ReaderBookmarkTable.getForGallery(43).isEmpty());
        List<ReaderBookmark> saved = Queries.ReaderBookmarkTable.getForGallery(43);
        assertEquals(1, saved.size());
        assertEquals(2, saved.get(0).page);
        assertEquals("Captured second page", saved.get(0).title);
        assertEquals(1, Queries.ResumeTable.pageFromId(43));
        assertNull(Queries.ReadingProgressTable.fromId(43));
    }

    @Test public void bookmarkWriteRejectsAStaleRestoreEpoch() {
        assertEquals(-1, Queries.ReaderBookmarkTable.upsertIfCurrent(43, 2, "Title", "Note",
            Login.onlineTagsRestoreGeneration() - 1));
        assertTrue(Queries.ReaderBookmarkTable.getForGallery(43).isEmpty());
    }

    @Test
    @Config(qualifiers = "de-rDE")
    public void clearingTheBookmarkTitleUsesTheLocalizedDefault() throws Exception {
        Host host = controller.get();
        host.actions.show(host.findViewById(android.R.id.content), new PageActionTarget(gallery, null, 2), renderer, null);
        Object session = ReflectionHelpers.getField(host.actions, "session");
        MaterialButton bookmark = ReflectionHelpers.getField(session, "bookmark");
        await(bookmark::isEnabled);
        bookmark.performClick();
        Shadows.shadowOf(Looper.getMainLooper()).idle();
        AlertDialog editor = ReflectionHelpers.getField(session, "editor");
        ((EditText) editor.findViewById(R.id.reader_bookmark_title)).setText("  ");
        editor.getButton(AlertDialog.BUTTON_POSITIVE).performClick();
        await(() -> !Queries.ReaderBookmarkTable.getForGallery(43).isEmpty());
        assertEquals("Seite 2", Queries.ReaderBookmarkTable.getForGallery(43).get(0).title);
    }

    @Test public void dismissedBookmarkEditorCannotDismissANewerShareEditor() throws Exception {
        Host host = controller.get();
        host.actions.show(host.findViewById(android.R.id.content), new PageActionTarget(gallery, null, 2), renderer, null);
        Object session = ReflectionHelpers.getField(host.actions, "session");
        MaterialButton bookmark = ReflectionHelpers.getField(session, "bookmark");
        await(bookmark::isEnabled);
        java.util.concurrent.ExecutorService worker = ReflectionHelpers.getStaticField(PageActions.class, "WORKER");
        java.util.concurrent.CountDownLatch occupied = new java.util.concurrent.CountDownLatch(2);
        java.util.concurrent.CountDownLatch release = new java.util.concurrent.CountDownLatch(1);
        for (int index = 0; index < 2; index++) worker.submit(() -> {
            occupied.countDown();
            try { release.await(); }
            catch (InterruptedException error) { Thread.currentThread().interrupt(); }
        });
        assertTrue(occupied.await(10, java.util.concurrent.TimeUnit.SECONDS));
        try {
            bookmark.performClick();
            Shadows.shadowOf(Looper.getMainLooper()).idle();
            AlertDialog submitted = ReflectionHelpers.getField(session, "editor");
            submitted.getButton(AlertDialog.BUTTON_POSITIVE).performClick();
            submitted.dismiss();
            Shadows.shadowOf(Looper.getMainLooper()).idle();
            assertFalse(bookmark.isEnabled());
            ((MaterialButton) ReflectionHelpers.getField(session, "share")).performClick();
            AlertDialog newer = ReflectionHelpers.getField(session, "editor");
            assertNotSame(submitted, newer);
            assertTrue(newer.isShowing());
            release.countDown();
            await(bookmark::isEnabled);
            assertSame(newer, ReflectionHelpers.getField(session, "editor"));
            assertTrue(newer.isShowing());
            assertEquals(1, Queries.ReaderBookmarkTable.getForGallery(43).size());
            newer.dismiss();
            Shadows.shadowOf(Looper.getMainLooper()).idle();
            bookmark.performClick();
            AlertDialog reopened = ReflectionHelpers.getField(session, "editor");
            assertEquals(host.getString(R.string.reader_bookmark_default_title, 2),
                ((EditText) reopened.findViewById(R.id.reader_bookmark_title)).getText().toString());
        } finally { release.countDown(); }
    }

    @Test public void maskedOriginalExportIsRejectedBeforeLoading() {
        Host host = controller.get();
        host.actions.show(host.findViewById(android.R.id.content), new PageActionTarget(gallery, null, 2), renderer, null);
        Object session = ReflectionHelpers.getField(host.actions, "session");
        ((MaterialButton) ReflectionHelpers.getField(session, "save")).performClick();
        assertFalse(ReflectionHelpers.getField(session, "exporting"));
        assertNull(ReflectionHelpers.getField(session, "export"));
    }

    @Test public void aNewPageSelectionRevokesThePreviousPermissionWorkflow() {
        Host host = controller.get();
        View anchor = host.findViewById(android.R.id.content);
        host.actions.show(anchor, new PageActionTarget(gallery, null, 1), renderer, null);
        Object first = ReflectionHelpers.getField(host.actions, "session");
        ReflectionHelpers.setField(host.actions, "permissionSession", first);
        host.actions.show(anchor, new PageActionTarget(gallery, null, 2), renderer, null);
        Object second = ReflectionHelpers.getField(host.actions, "session");
        ReflectionHelpers.setField(host.actions, "permissionResolved", true);
        ReflectionHelpers.callInstanceMethod(host.actions, "resumePermission");
        assertSame(second, ReflectionHelpers.getField(host.actions, "session"));
        assertNull(ReflectionHelpers.getField(host.actions, "permissionSession"));
        assertNull(ReflectionHelpers.getField(second, "export"));
    }

    @Test public void deniedPermissionMessageSurvivesBookmarkLookup() throws Exception {
        Host host = controller.get();
        host.actions.show(host.findViewById(android.R.id.content), new PageActionTarget(gallery, null, 2), renderer, null);
        Object first = ReflectionHelpers.getField(host.actions, "session");
        ReflectionHelpers.setField(host.actions, "permissionSession", first);
        ReflectionHelpers.setField(host.actions, "permissionResolved", true);
        ReflectionHelpers.setField(host.actions, "permissionGranted", false);
        ReflectionHelpers.callInstanceMethod(host.actions, "resumePermission");
        Object resumed = ReflectionHelpers.getField(host.actions, "session");
        MaterialButton bookmark = ReflectionHelpers.getField(resumed, "bookmark");
        await(bookmark::isEnabled);
        com.theskyc.nreader.components.views.ContextActionSheet sheet = ReflectionHelpers.getField(resumed, "sheet");
        assertEquals(host.getString(R.string.download_error_storage),
            ((android.widget.TextView) sheet.findViewById(R.id.sheet_detail)).getText().toString());
    }

    @Test public void queuedEditorDismissCannotReopenAClearedPage() throws Exception {
        Host host = controller.get();
        View anchor = host.findViewById(android.R.id.content);
        host.actions.show(anchor, new PageActionTarget(gallery, null, 1), renderer, null);
        Object session = ReflectionHelpers.getField(host.actions, "session");
        MaterialButton bookmark = ReflectionHelpers.getField(session, "bookmark");
        await(bookmark::isEnabled);
        bookmark.performClick();
        Shadows.shadowOf(Looper.getMainLooper()).idle();
        AlertDialog editor = ReflectionHelpers.getField(session, "editor");
        editor.dismiss();
        host.actions.clear(anchor);
        assertTrue(ReflectionHelpers.getField(session, "closed"));
        Shadows.shadowOf(Looper.getMainLooper()).idle();
        com.theskyc.nreader.components.views.ContextActionSheet sheet = ReflectionHelpers.getField(session, "sheet");
        assertFalse(sheet.isShowing());
    }

    @Test public void consumedPermissionResultDoesNotBecomeInFlightAfterRecreation() {
        Host host = controller.get();
        host.actions.show(host.findViewById(android.R.id.content), new PageActionTarget(gallery, null, 1), renderer, null);
        ReflectionHelpers.setField(host.actions, "permissionSession", ReflectionHelpers.getField(host.actions, "session"));
        ReflectionHelpers.setField(host.actions, "permissionResolved", true);
        ReflectionHelpers.setField(host.actions, "permissionInFlight", false);
        Bundle saved = new Bundle();
        controller.pause().saveInstanceState(saved).stop().destroy();
        controller = Robolectric.buildActivity(Host.class).create(saved).start().restoreInstanceState(saved).resume().visible();
        Shadows.shadowOf(Looper.getMainLooper()).idle();
        assertFalse(ReflectionHelpers.getField(controller.get().actions, "permissionInFlight"));
        assertFalse(ReflectionHelpers.getField(controller.get().actions, "restoredPermission"));
        assertNull(ReflectionHelpers.getField(controller.get().actions, "session"));
    }

    private static void await(BooleanSupplier condition) throws Exception {
        long end = System.nanoTime() + java.util.concurrent.TimeUnit.SECONDS.toNanos(10);
        while (!condition.getAsBoolean() && System.nanoTime() < end) {
            Thread.sleep(20);
            Shadows.shadowOf(Looper.getMainLooper()).idle();
        }
        Shadows.shadowOf(Looper.getMainLooper()).idle();
        assertTrue(condition.getAsBoolean());
    }
}
