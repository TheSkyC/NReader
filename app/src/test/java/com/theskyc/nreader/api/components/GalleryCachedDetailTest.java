package com.theskyc.nreader.api.components;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.fail;

import android.app.Application;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;

import com.theskyc.nreader.async.database.DatabaseHelper;
import com.theskyc.nreader.settings.Global;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

import java.nio.charset.StandardCharsets;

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

    private static String detail(int tagId) {
        return "{\"id\":117,\"media_id\":1,\"num_pages\":1,\"title\":{\"pretty\":\"Test\"},"
            + "\"cover\":{\"path\":\"galleries/1/cover.png\"},"
            + "\"thumbnail\":{\"path\":\"galleries/1/thumb.png\"},"
            + "\"pages\":[{\"path\":\"galleries/1/1.png\"}],"
            + "\"tags\":[{\"id\":" + tagId + ",\"name\":\"cached\",\"type\":\"artist\",\"count\":3}]}";
    }
}
