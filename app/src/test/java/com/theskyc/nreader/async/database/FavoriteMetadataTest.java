package com.theskyc.nreader.async.database;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import android.app.Application;
import android.database.DatabaseUtils;
import android.database.sqlite.SQLiteDatabase;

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
public class FavoriteMetadataTest {
    private static final String ITEM = "{\"id\":123,\"media_id\":456,\"english_title\":\"Fixture\","
        + "\"thumbnail\":\"galleries/456/thumb.jpg\"";
    private static final String TAGS = "[{\"id\":56,\"name\":\"Fixture group\",\"type\":\"group\"},"
        + "{\"id\":" + SpecialTagIds.LANGUAGE_ENGLISH + ",\"name\":\"english\",\"type\":\"language\"}]";

    @Test
    public void starringASummaryPreservesCreditsOnReopenAndDetailInsert() throws Exception {
        Application app = RuntimeEnvironment.getApplication();
        app.deleteDatabase("Entries.db");
        try (DatabaseHelper helper = new DatabaseHelper(app)) {
            SQLiteDatabase db = helper.getWritableDatabase();
            db.setForeignKeyConstraintsEnabled(true);
            Global.initFromShared(app);
            SimpleGallery summary = SimpleGallery.fromV2ListItem(app, new JSONObject(ITEM + ",\"num_pages\":1,\"tags\":" + TAGS + "}"));
            Queries.FavoriteTable.addFavorite(summary);
            assertMetadata(app, 1);
            long favoriteTime = DatabaseUtils.longForQuery(db, "SELECT time FROM Favorite WHERE id_gallery=123", null);

            Gallery detail = Gallery.fromCachedDetail(app, "{\"id\":123,\"media_id\":456,\"num_pages\":1,"
                + "\"title\":{\"pretty\":\"Fixture\"},\"cover\":{\"path\":\"galleries/456/cover.png\"},"
                + "\"thumbnail\":{\"path\":\"galleries/456/thumb.png\"},"
                + "\"pages\":[{\"path\":\"galleries/456/1.png\",\"width\":1,\"height\":1}]}");
            Queries.GalleryTable.insert(detail);
            Queries.FavoriteTable.addFavorite(SimpleGallery.fromV2ListItem(app, new JSONObject(ITEM + "}")));
            assertTrue(Queries.FavoriteTable.isFavorite(123));
            assertEquals(favoriteTime, DatabaseUtils.longForQuery(db, "SELECT time FROM Favorite WHERE id_gallery=123", null));
            assertEquals(1, Queries.GalleryTable.completeCachedGalleryFromId(app, 123).getPageCount());
            assertMetadata(app, 1);
        }
    }

    @Test
    public void olderFavoriteBackfillsFromMatchingHistoryAndKeepsMembership() throws Exception {
        Application app = RuntimeEnvironment.getApplication();
        app.deleteDatabase("Entries.db");
        try (DatabaseHelper helper = new DatabaseHelper(app)) {
            helper.getWritableDatabase();
            Global.initFromShared(app);
            Queries.FavoriteTable.addFavorite(SimpleGallery.fromV2ListItem(app, new JSONObject(ITEM + "}")));
            SimpleGallery history = SimpleGallery.fromV2ListItem(app, new JSONObject(ITEM + ",\"num_pages\":27,\"tags\":" + TAGS + "}"));
            Queries.HistoryTable.addGallery(history);
            Queries.FavoriteTable.backfillLocalMetadata(app, 123, () -> true);
            assertMetadata(app, 27);
        }
        try (DatabaseHelper helper = new DatabaseHelper(app)) {
            helper.getWritableDatabase();
            Queries.setDb(helper.getWritableDatabase());
            assertTrue(Queries.FavoriteTable.isFavorite(123));
            assertMetadata(app, 27);
        }
    }

    @Test
    public void refreshedDetailReplacesCachedFavoriteCount() throws Exception {
        Application app = RuntimeEnvironment.getApplication();
        app.deleteDatabase("Entries.db");
        try (DatabaseHelper helper = new DatabaseHelper(app)) {
            helper.getWritableDatabase();
            Global.initFromShared(app);

            Queries.GalleryTable.insert(detailWithFavoriteCount(app, 70));
            Queries.GalleryTable.insert(detailWithFavoriteCount(app, 100));

            assertEquals(100, Queries.GalleryTable.completeCachedGalleryFromId(app, 123).getFavoriteCount());
        }
    }

    private static Gallery detailWithFavoriteCount(Application app, int favoriteCount) throws Exception {
        return Gallery.fromCachedDetail(app, "{\"id\":123,\"media_id\":456,\"num_pages\":1,\"num_favorites\":"
            + favoriteCount + ",\"title\":{\"pretty\":\"Fixture\"},\"cover\":{\"path\":\"galleries/456/cover.png\"},"
            + "\"thumbnail\":{\"path\":\"galleries/456/thumb.png\"},"
            + "\"pages\":[{\"path\":\"galleries/456/1.png\",\"width\":1,\"height\":1}]}");
    }

    private static void assertMetadata(Application app, int pages) {
        Gallery stored = Queries.GalleryTable.galleryFromId(app, 123);
        assertEquals(pages, stored.getPageCount());
        assertEquals(Language.ENGLISH, stored.getLanguage());
        assertEquals("Fixture group", stored.getTags().getTag(TagType.GROUP, 0).getName());
    }
}
