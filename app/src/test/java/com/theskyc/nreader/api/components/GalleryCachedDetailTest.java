package com.theskyc.nreader.api.components;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.fail;

import android.app.Application;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;

import com.theskyc.nreader.async.database.DatabaseHelper;
import com.theskyc.nreader.async.database.Queries;
import com.theskyc.nreader.settings.Global;

import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

import okhttp3.ResponseBody;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28, application = Application.class)
public class GalleryCachedDetailTest {
    @Test public void detailResponseReaderRejectsOversizedBodies() throws Exception {
        byte[] oversized = new byte[2 * 1024 * 1024 + 1];
        try {
            GalleryData.readBoundedDetailResponse(new ResponseBody() {
                private final okio.Buffer source = new okio.Buffer().write(oversized);

                @Override public okhttp3.MediaType contentType() { return null; }
                @Override public long contentLength() { return -1; }
                @Override public okio.BufferedSource source() { return source; }
            });
            fail("Expected oversized gallery response to be rejected");
        } catch (java.io.IOException expected) {
            // Bounded API parsing must fail before materializing an oversized body.
        }
        try {
            GalleryData.readBoundedDetailResponse(null);
            fail("Expected missing gallery response body to be rejected");
        } catch (java.io.IOException expected) {
            // A successful API response must include a body.
        }
        String body = "{\"id\":1}";
        assertEquals(body, GalleryData.readBoundedDetailResponse(
            ResponseBody.create(body.getBytes(StandardCharsets.UTF_8), null)));
    }

    @Test public void cachedTagsAreAvailableWithoutChangingPersistentTagMetadata() throws Exception {
        Application context = RuntimeEnvironment.getApplication();
        context.deleteDatabase("Entries.db");
        try (DatabaseHelper helper = new DatabaseHelper(context)) {
            SQLiteDatabase database = helper.getWritableDatabase();
            Global.initFromShared(context);
            database.execSQL("INSERT INTO Tags (idTag, name, type, count, provisional) VALUES (77, 'newer', 0, 99, 1)");
            Gallery cached = Gallery.fromCachedDetail(context, detail(77));
            assertEquals("cached", cached.getGalleryData().getTags().getAllTagsList().get(0).getName());
            assertNull(cached.isOnlineFavorite());
            try (Cursor cursor = database.rawQuery("SELECT name, type, count, provisional FROM Tags WHERE idTag=77", null)) {
                cursor.moveToFirst();
                assertEquals("newer", cursor.getString(0));
                assertEquals(0, cursor.getInt(1));
                assertEquals(99, cursor.getInt(2));
                assertEquals(1, cursor.getInt(3));
            }
        }
    }

    @Test public void cachedGalleryKeepsRefreshedTagOrderAndMembership() throws Exception {
        Application context = RuntimeEnvironment.getApplication();
        context.deleteDatabase("Entries.db");
        try (DatabaseHelper helper = new DatabaseHelper(context)) {
            SQLiteDatabase database = helper.getWritableDatabase();
            Global.initFromShared(context);
            Gallery first = networkDetail(context, new int[][]{{71, 30}, {73, 20}, {72, 10}});
            Queries.GalleryTable.insert(first);
            assertEquals(List.of(71, 73, 72), cachedTagIds(context));

            database.execSQL("UPDATE Tags SET count = 99 WHERE idTag = 72");
            assertEquals(List.of(71, 73, 72), cachedTagIds(context));

            Gallery refreshed = networkDetail(context, new int[][]{{72, 10}, {74, 40}, {73, 40}});
            Queries.GalleryTable.insert(refreshed);
            assertEquals(List.of(74, 73, 72), tagIds(refreshed));
            assertEquals(tagIds(refreshed), cachedTagIds(context));
            assertEquals(tagIds(refreshed), tagIds(Queries.GalleryTable.galleryFromId(context, 117)));

            Gallery empty = networkDetail(context, new int[0][]);
            Queries.GalleryTable.insert(empty);
            assertEquals(List.of(), cachedTagIds(context));
        }
    }

    @Test public void legacyCachedGallerySortsTagsByLocalCountAndId() throws Exception {
        Application context = RuntimeEnvironment.getApplication();
        context.deleteDatabase("Entries.db");
        try (DatabaseHelper helper = new DatabaseHelper(context)) {
            SQLiteDatabase database = helper.getWritableDatabase();
            Global.initFromShared(context);
            JSONObject response = new JSONObject(detail(77));
            response.remove("tags");
            Queries.GalleryTable.insert(new Gallery(context, response.toString(), null, false));
            Gallery detail = networkDetail(context, new int[][]{{73, 60}, {72, 60}, {71, 30}});
            for (Tag tag : detail.getTags().getAllTagsList()) {
                database.execSQL("INSERT INTO GalleryTags (id_gallery, id_tag) VALUES (117, ?)",
                    new Object[]{tag.getId()});
            }
            assertEquals(List.of(72, 73, 71), cachedTagIds(context));
        }
    }

    private static Gallery networkDetail(Application context, int[][] idAndCount) throws Exception {
        JSONObject response = new JSONObject(detail(77));
        JSONArray tags = new JSONArray();
        for (int[] tag : idAndCount) {
            tags.put(new JSONObject().put("id", tag[0]).put("count", tag[1])
                .put("name", "fixture " + tag[0]).put("type", "tag"));
        }
        return new Gallery(context, response.put("tags", tags).toString(), null, false);
    }

    private static List<Integer> cachedTagIds(Application context) {
        return tagIds(Queries.GalleryTable.completeCachedGalleryFromId(context, 117));
    }

    private static List<Integer> tagIds(Gallery gallery) {
        List<Integer> ids = new ArrayList<>();
        for (Tag tag : gallery.getTags().getAllTagsList()) ids.add(tag.getId());
        return ids;
    }

    private static String detail(int tagId) {
        return "{\"id\":117,\"media_id\":1,\"num_pages\":1,\"title\":{\"pretty\":\"Test\"},"
            + "\"cover\":{\"path\":\"galleries/1/cover.png\"},"
            + "\"thumbnail\":{\"path\":\"galleries/1/thumb.png\"},"
            + "\"pages\":[{\"path\":\"galleries/1/1.png\"}],"
            + "\"tags\":[{\"id\":" + tagId + ",\"name\":\"cached\",\"type\":\"artist\",\"count\":3}]}";
    }
}
