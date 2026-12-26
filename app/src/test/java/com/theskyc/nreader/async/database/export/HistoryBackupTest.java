package com.theskyc.nreader.async.database.export;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import android.app.Application;
import android.database.DatabaseUtils;
import android.database.sqlite.SQLiteDatabase;

import com.theskyc.nreader.api.SimpleGallery;
import com.theskyc.nreader.async.database.DatabaseHelper;
import com.theskyc.nreader.async.database.Queries;
import com.theskyc.nreader.settings.Global;

import org.json.JSONObject;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28, application = Application.class)
public class HistoryBackupTest {
    @Test
    public void roundTripKeepsLegacyRowsReadableAndInvalidatesOlderLookups() throws Exception {
        Application context = RuntimeEnvironment.getApplication();
        context.deleteDatabase("Entries.db");
        try (DatabaseHelper helper = new DatabaseHelper(context)) {
            SQLiteDatabase database = helper.getWritableDatabase();
            Global.initFromShared(context);
            String base = "{\"id\":123,\"media_id\":\"456\",\"english_title\":\"Title\"";
            SimpleGallery gallery = SimpleGallery.fromV2ListItem(context, new JSONObject(base + ",\"num_pages\":35}"));
            long openedAt = Queries.HistoryTable.addGallery(gallery);
            long generation = Queries.HistoryTable.generation();
            byte[] exported = Exporter.currentDatabaseBytes();
            JSONObject backup = new JSONObject(new String(exported, StandardCharsets.UTF_8));
            JSONObject row = backup.getJSONArray("History").getJSONObject(0);
            assertEquals(6, row.length());
            assertFalse(row.has("page_count"));
            assertEquals(35, backup.getJSONArray("HistoryPageTotals").getJSONObject(0).getInt("page_count"));

            JSONObject legacy = new JSONObject().put("History", backup.getJSONArray("History"));
            JSONObject invalid = new JSONObject(legacy.toString()).put("HistoryPageTotals",
                new org.json.JSONArray("[{\"id\":999,\"page_count\":12}]"));
            assertThrows(IOException.class, () -> Importer.importDB(stream(invalid)));
            assertEquals(35, DatabaseUtils.longForQuery(database, "SELECT page_count FROM History", null));
            assertEquals(generation, Queries.HistoryTable.generation());

            Importer.importDB(stream(legacy));
            SimpleGallery restored = Queries.HistoryTable.getHistory().get(0);
            assertEquals(openedAt, restored.getHistoryOpenedAt());
            assertEquals(0, restored.getPageCount());
            assertFalse(Queries.HistoryTable.updateMetadata(gallery, generation, openedAt));

            Importer.importDB(new ByteArrayInputStream(exported));
            restored = Queries.HistoryTable.getHistory().get(0);
            assertEquals(openedAt, restored.getHistoryOpenedAt());
            assertEquals(35, restored.getPageCount());
            assertTrue(restored.needsHistoryMetadata());
        }
    }

    private static ByteArrayInputStream stream(JSONObject document) {
        return new ByteArrayInputStream(document.toString().getBytes(StandardCharsets.UTF_8));
    }
}
