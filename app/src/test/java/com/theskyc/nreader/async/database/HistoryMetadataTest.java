package com.theskyc.nreader.async.database;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import android.app.Application;
import android.content.ContentValues;
import android.os.Parcel;

import com.theskyc.nreader.api.SimpleGallery;
import com.theskyc.nreader.api.components.Gallery;
import com.theskyc.nreader.api.enums.Language;
import com.theskyc.nreader.api.enums.SpecialTagIds;
import com.theskyc.nreader.api.enums.TagType;
import com.theskyc.nreader.settings.Global;

import org.json.JSONObject;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28, application = Application.class)
public class HistoryMetadataTest {
    @Test
    public void historyRetainsCreditsWhenReopenedWithIncompleteMetadata() throws Exception {
        Application context = RuntimeEnvironment.getApplication();
        context.deleteDatabase("Entries.db");
        try (DatabaseHelper helper = new DatabaseHelper(context)) {
            helper.getWritableDatabase();
            Global.initFromShared(context);
            String base = "{\"id\":123,\"media_id\":\"456\",\"english_title\":\"Title\",\"thumbnail\":\"thumb.jpg\"";
            SimpleGallery complete = SimpleGallery.fromV2ListItem(context, new JSONObject(base
                + ",\"num_pages\":31,\"tags\":[{\"id\":7,\"name\":\"Artist, Name\",\"type\":\"artist\"},"
                + "{\"id\":" + SpecialTagIds.LANGUAGE_CHINESE + ",\"name\":\"chinese\",\"type\":\"language\"}]}"));
            Parcel parcel = Parcel.obtain();
            try {
                complete.writeToParcel(parcel, 0);
                parcel.setDataPosition(0);
                Queries.HistoryTable.addGallery(SimpleGallery.CREATOR.createFromParcel(parcel));
            } finally {
                parcel.recycle();
            }
            Queries.HistoryTable.addGallery(SimpleGallery.fromV2ListItem(context, new JSONObject(base + "}")));
            SimpleGallery restored = Queries.HistoryTable.getHistory().get(0);
            assertEquals(Language.CHINESE, restored.getLanguage());
            assertEquals("Artist, Name", restored.getTags().getTag(TagType.ARTIST, 0).getName());
            assertEquals(31, restored.getPageCount());
        }
    }

    @Test
    public void confirmedEmptyMetadataPersistsAndClearedRowsRejectLateResults() throws Exception {
        Application context = RuntimeEnvironment.getApplication();
        context.deleteDatabase("Entries.db");
        try (DatabaseHelper helper = new DatabaseHelper(context)) {
            helper.getWritableDatabase();
            Global.initFromShared(context);
            SimpleGallery shell = SimpleGallery.fromV2ListItem(context,
                new JSONObject("{\"id\":123,\"media_id\":\"1\",\"english_title\":\"Title\"}"));
            String detail = "{\"id\":123,\"media_id\":1,\"num_pages\":1,\"title\":{\"pretty\":\"Title\"},"
                + "\"cover\":{\"path\":\"galleries/1/cover.png\"},"
                + "\"thumbnail\":{\"path\":\"galleries/1/thumb.png\"},"
                + "\"pages\":[{\"path\":\"galleries/1/1.png\",\"width\":1,\"height\":1}],\"tags\":[]}";
            SimpleGallery confirmed = new Gallery(context, detail, null, false).toSimpleGallery();
            Queries.HistoryTable.addGallery(shell);
            ContentValues legacy = new ContentValues();
            legacy.put(Queries.HistoryTable.TAGS, "[{\"type\":\"history_complete\"}]");
            legacy.put(Queries.HistoryTable.PAGE_COUNT, 1);
            helper.getWritableDatabase().update(Queries.HistoryTable.TABLE_NAME, legacy, null, null);
            long generation = Queries.HistoryTable.generation();
            SimpleGallery oldRow = Queries.HistoryTable.getHistory().get(0);
            assertTrue(oldRow.needsHistoryMetadata());
            assertTrue(Queries.HistoryTable.updateMetadata(confirmed, generation, oldRow.getHistoryOpenedAt()));
            assertTrue(Queries.HistoryTable.getHistory().get(0).hasCompleteHistoryMetadata());
            assertFalse(Queries.HistoryTable.getHistory().get(0).needsHistoryMetadata());
            assertEquals(1, Queries.HistoryTable.getHistory().get(0).getPageCount());
            Queries.HistoryTable.emptyHistory();
            Queries.HistoryTable.addGallery(shell);
            assertFalse(Queries.HistoryTable.updateMetadata(confirmed, generation, oldRow.getHistoryOpenedAt()));
            assertFalse(Queries.HistoryTable.getHistory().get(0).hasCompleteHistoryMetadata());
        }
    }

    @Test
    public void parcelledDetailsAndScopedCacheRepairLegacyMetadata() throws Exception {
        Application context = RuntimeEnvironment.getApplication();
        context.deleteDatabase("Entries.db");
        Global.initFromShared(context);
        SimpleGallery shell = SimpleGallery.fromV2ListItem(context,
            new JSONObject("{\"id\":123,\"media_id\":1,\"english_title\":\"Title\"}"));
        String detail = "{\"id\":123,\"media_id\":1,\"num_pages\":1,\"title\":{\"pretty\":\"Title\"},"
            + "\"cover\":{\"path\":\"galleries/1/cover.png\"},"
            + "\"thumbnail\":{\"path\":\"galleries/1/thumb.png\"},"
            + "\"pages\":[{\"path\":\"galleries/1/1.png\",\"width\":1,\"height\":1}],"
            + "\"tags\":[{\"id\":7,\"name\":\"Artist\",\"type\":\"artist\"},"
            + "{\"id\":8,\"name\":\"Circle\",\"type\":\"group\"},"
            + "{\"id\":" + SpecialTagIds.LANGUAGE_CHINESE + ",\"name\":\"chinese\",\"type\":\"language\"}]}";
        long openedAt;
        try (DatabaseHelper helper = new DatabaseHelper(context)) {
            helper.getWritableDatabase();
            openedAt = Queries.HistoryTable.addGallery(shell);
            ContentValues legacy = new ContentValues();
            legacy.put(Queries.HistoryTable.TAGS, "[{\"type\":\"history_complete\"}]");
            legacy.put(Queries.HistoryTable.PAGE_COUNT, 1);
            helper.getWritableDatabase().update(Queries.HistoryTable.TABLE_NAME, legacy, null, null);
            Gallery gallery = new Gallery(context, detail, null, false);
            Parcel parcel = Parcel.obtain();
            try {
                gallery.writeToParcel(parcel, 0);
                parcel.setDataPosition(0);
                SimpleGallery snapshot = Gallery.CREATOR.createFromParcel(parcel).toSimpleGallery();
                assertEquals("Artist", snapshot.getTags().getTag(TagType.ARTIST, 0).getName());
                assertEquals("Circle", snapshot.getTags().getTag(TagType.GROUP, 0).getName());
                assertEquals(Language.CHINESE, snapshot.getLanguage());
            } finally {
                parcel.recycle();
            }
            String source = "https://history.example";
            GalleryDetailCacheStore.Request write = GalleryDetailCacheStore.beginRequest(source, null, shell.getId());
            try (GalleryDetailCacheStore store = GalleryDetailCacheStore.open(context)) {
                try {
                    assertTrue(store.save(write, detail, System.currentTimeMillis()));
                } finally {
                    GalleryDetailCacheStore.finishRequest(write);
                }
                SimpleGallery oldRow = Queries.HistoryTable.getHistory().get(0);
                assertTrue(oldRow.needsHistoryMetadata());
                assertNull(HistoryMetadata.cached(context, oldRow, "https://other.example"));
                HistoryMetadata.CachedResult cached = HistoryMetadata.cached(context, oldRow, source);
                assertNotNull(cached);
                assertTrue(cached.current.getAsBoolean());
                assertTrue(Queries.HistoryTable.updateMetadata(cached.metadata, Queries.HistoryTable.generation(), openedAt));
                store.clearAll(GalleryDetailCacheStore.markClearPending());
                assertNull(HistoryMetadata.cached(context, oldRow, source));
            }
        }
        try (DatabaseHelper reopened = new DatabaseHelper(context)) {
            reopened.getWritableDatabase();
            SimpleGallery entry = Queries.HistoryTable.getHistory().get(0);
            assertEquals("Artist", entry.getTags().getTag(TagType.ARTIST, 0).getName());
            assertEquals("Circle", entry.getTags().getTag(TagType.GROUP, 0).getName());
            assertEquals(Language.CHINESE, entry.getLanguage());
            assertEquals(1, entry.getPageCount());
            assertEquals(openedAt, entry.getHistoryOpenedAt());
            assertFalse(entry.needsHistoryMetadata());
        }
    }

    @Test
    public void totalOnlyWritePreservesTimeAndRejectsAnOlderOpen() throws Exception {
        Application context = RuntimeEnvironment.getApplication();
        context.deleteDatabase("Entries.db");
        try (DatabaseHelper helper = new DatabaseHelper(context)) {
            helper.getWritableDatabase();
            Global.initFromShared(context);
            String base = "{\"id\":123,\"media_id\":\"456\",\"english_title\":\"Title\"";
            SimpleGallery shell = SimpleGallery.fromV2ListItem(context, new JSONObject(base + "}"));
            SimpleGallery totalOnly = SimpleGallery.fromV2ListItem(context, new JSONObject(base + ",\"num_pages\":35}"));
            long firstOpen = Queries.HistoryTable.addGallery(shell);
            long secondOpen = Queries.HistoryTable.addGallery(shell);
            long generation = Queries.HistoryTable.generation();
            assertTrue(secondOpen > firstOpen);
            assertFalse(Queries.HistoryTable.updateMetadata(totalOnly, generation, firstOpen));
            assertTrue(Queries.HistoryTable.updateMetadata(totalOnly, generation, secondOpen));
            SimpleGallery restored = Queries.HistoryTable.getHistory().get(0);
            assertEquals(35, restored.getPageCount());
            assertEquals(secondOpen, restored.getHistoryOpenedAt());
            assertTrue(restored.needsHistoryMetadata());
        }
    }
}
