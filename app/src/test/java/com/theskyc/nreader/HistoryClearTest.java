// NReader modifications by TheSkyC (2026); see NOTICE.
package com.theskyc.nreader;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import android.app.Application;
import android.content.DialogInterface;
import android.os.Looper;
import android.view.Menu;
import android.view.View;

import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.widget.Toolbar;

import com.theskyc.nreader.api.SimpleGallery;
import com.theskyc.nreader.api.enums.Language;
import com.theskyc.nreader.api.enums.SpecialTagIds;
import com.theskyc.nreader.api.enums.TagType;
import com.theskyc.nreader.async.database.BlockingRules;
import com.theskyc.nreader.async.database.DatabaseHelper;
import com.theskyc.nreader.async.database.Queries;
import com.theskyc.nreader.async.database.TagRuleEdits;
import com.theskyc.nreader.settings.Global;

import org.json.JSONObject;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.Shadows;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowDialog;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.BooleanSupplier;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28, application = Application.class)
public class HistoryClearTest {
    @Test
    public void clearRequiresConfirmationAndDisappearsWhenEmpty() throws Exception {
        Application app = RuntimeEnvironment.getApplication();
        app.deleteDatabase("Entries.db");
        try (DatabaseHelper database = new DatabaseHelper(app)) {
            database.getWritableDatabase();
            Global.initFromShared(app);
            SimpleGallery gallery = SimpleGallery.fromV2ListItem(app, new JSONObject(
                "{\"id\":123,\"media_id\":\"456\",\"english_title\":\"Fixture\",\"thumbnail\":\"thumb.jpg\"}"));
            Queries.HistoryTable.addGallery(gallery);

            try (ActivityController<HistoryActivity> controller = Robolectric.buildActivity(HistoryActivity.class).setup()) {
                HistoryActivity activity = controller.get();
                await(() -> activity.adapter.getItemCount() == 1);
                Menu menu = ((Toolbar) activity.findViewById(R.id.toolbar)).getMenu();
                activity.onPrepareOptionsMenu(menu);
                assertTrue(menu.findItem(R.id.cancelAll).isVisible());

                activity.onOptionsItemSelected(menu.findItem(R.id.cancelAll));
                AlertDialog dialog = (AlertDialog) ShadowDialog.getLatestDialog();
                assertNotNull(dialog);
                assertEquals(1, Queries.HistoryTable.getHistory().size());
                dialog.getButton(DialogInterface.BUTTON_NEGATIVE).performClick();
                assertEquals(1, Queries.HistoryTable.getHistory().size());

                activity.onOptionsItemSelected(menu.findItem(R.id.cancelAll));
                dialog = (AlertDialog) ShadowDialog.getLatestDialog();
                dialog.getButton(DialogInterface.BUTTON_POSITIVE).performClick();
                Shadows.shadowOf(Looper.getMainLooper()).idle();
                assertEquals(0, Queries.HistoryTable.getHistory().size());
                assertEquals(View.VISIBLE, activity.findViewById(R.id.history_empty).getVisibility());
                activity.onPrepareOptionsMenu(menu);
                assertFalse(menu.findItem(R.id.cancelAll).isVisible());
            }
        }
    }

    @Test
    public void hiddenRowsStillCountAsStoredHistory() throws Exception {
        Application app = RuntimeEnvironment.getApplication();
        app.deleteDatabase("Entries.db");
        try (DatabaseHelper database = new DatabaseHelper(app)) {
            database.getWritableDatabase();
            Global.initFromShared(app);
            SimpleGallery gallery = SimpleGallery.fromV2ListItem(app, new JSONObject(
                "{\"id\":123,\"media_id\":\"456\",\"english_title\":\"Fixture\",\"thumbnail\":\"thumb.jpg\"}"));
            Queries.HistoryTable.addGallery(gallery);
            AtomicReference<TagRuleEdits.Result> edit = new AtomicReference<>();
            TagRuleEdits.setBlockingKeyword(null, "Fixture", BlockingRules.Action.HIDE, edit::set);
            await(() -> edit.get() != null);
            assertEquals(TagRuleEdits.Outcome.SAVED, edit.get().outcome);

            try (ActivityController<HistoryActivity> controller = Robolectric.buildActivity(HistoryActivity.class).setup()) {
                HistoryActivity activity = controller.get();
                await(() -> activity.findViewById(R.id.history_empty).getVisibility() == View.VISIBLE);
                assertEquals(0, activity.adapter.getItemCount());
                assertEquals(1, Queries.HistoryTable.getHistory().size());

                Menu menu = ((Toolbar) activity.findViewById(R.id.toolbar)).getMenu();
                activity.onPrepareOptionsMenu(menu);
                assertTrue(menu.findItem(R.id.cancelAll).isVisible());
            }
        }
    }

    @Test
    public void emptyStateTracksInsertedAndRemovedHistoryRows() throws Exception {
        Application app = RuntimeEnvironment.getApplication();
        app.deleteDatabase("Entries.db");
        try (DatabaseHelper database = new DatabaseHelper(app)) {
            database.getWritableDatabase();
            Global.initFromShared(app);
            SimpleGallery gallery = SimpleGallery.fromV2ListItem(app, new JSONObject(
                "{\"id\":123,\"media_id\":\"456\",\"english_title\":\"Fixture\",\"thumbnail\":\"thumb.jpg\"}"));
            try (ActivityController<HistoryActivity> controller = Robolectric.buildActivity(HistoryActivity.class).setup()) {
                HistoryActivity activity = controller.get();
                await(() -> activity.findViewById(R.id.history_empty).getVisibility() == View.VISIBLE);
                activity.adapter.restartDataset(java.util.Collections.singletonList(gallery));
                assertEquals(View.GONE, activity.findViewById(R.id.history_empty).getVisibility());
                activity.adapter.restartDataset(java.util.Collections.emptyList());
                assertEquals(View.VISIBLE, activity.findViewById(R.id.history_empty).getVisibility());
            }
        }
    }

    @Test
    public void partialDownloadSuppliesOfflineCreditsButNotAnInferredTotal() throws Exception {
        Application app = RuntimeEnvironment.getApplication();
        app.deleteDatabase("Entries.db");
        try (DatabaseHelper database = new DatabaseHelper(app)) {
            database.getWritableDatabase();
            Global.initFromShared(app);
            SimpleGallery gallery = SimpleGallery.fromV2ListItem(app, new JSONObject(
                "{\"id\":123,\"media_id\":\"456\",\"english_title\":\"Fixture\",\"thumbnail\":\"thumb.jpg\"}"));
            long openedAt = Queries.HistoryTable.addGallery(gallery);
            File library = new File(new File(app.getExternalFilesDir(null), Global.MAINFOLDER_NAME), "Download");
            File folder = new File(library, "Partial offline fixture");
            assertTrue(folder.mkdirs());
            assertTrue(new File(folder, ".123").createNewFile());
            File page = new File(folder, "12.jpg");
            Files.write(page.toPath(), new byte[]{1});
            File metadata = new File(folder, ".nomedia");
            Files.write(metadata.toPath(), ("{\"id\":123,\"media_id\":456,\"tags\":["
                + "{\"id\":56,\"name\":\"Fixture group\",\"type\":\"group\"},"
                + "{\"id\":" + SpecialTagIds.LANGUAGE_ENGLISH + ",\"name\":\"english\",\"type\":\"language\"}]}")
                .getBytes(StandardCharsets.UTF_8));

            try (ActivityController<HistoryActivity> controller = Robolectric.buildActivity(HistoryActivity.class).setup()) {
                HistoryActivity activity = controller.get();
                await(() -> activity.adapter.getItemCount() == 1);
                activity.adapter.bindViewHolder(activity.adapter.createViewHolder(activity.getRecycler(), 0), 0);
                await(() -> activity.getLocalCover(gallery) != null);
                assertEquals(android.net.Uri.fromFile(page), activity.getLocalCover(gallery));
            }
            SimpleGallery restored = Queries.HistoryTable.getHistory().get(0);
            assertEquals(Language.ENGLISH, restored.getLanguage());
            assertEquals("Fixture group", restored.getTags().getTag(TagType.GROUP, 0).getName());
            assertEquals(openedAt, restored.getHistoryOpenedAt());
            assertEquals(0, restored.getPageCount());
        }
    }

    private static void await(BooleanSupplier ready) throws InterruptedException {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
        while (!ready.getAsBoolean() && System.nanoTime() < deadline) {
            Shadows.shadowOf(Looper.getMainLooper()).idle();
            Thread.sleep(10);
        }
        assertTrue(ready.getAsBoolean());
    }
}
