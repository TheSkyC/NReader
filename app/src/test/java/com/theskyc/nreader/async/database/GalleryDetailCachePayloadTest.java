package com.theskyc.nreader.async.database;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import android.app.Application;

import com.theskyc.nreader.api.components.Gallery;
import com.theskyc.nreader.settings.Global;

import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28, application = Application.class)
public class GalleryDetailCachePayloadTest {
    private JSONObject detail() throws Exception {
        return new JSONObject("{\"id\":117,\"media_id\":\"42\",\"num_pages\":1,"
            + "\"num_favorites\":20,\"upload_date\":123,\"title\":{\"pretty\":\"Title\"},"
            + "\"cover\":{\"path\":\"galleries/42/cover.jpg\"},"
            + "\"thumbnail\":{\"path\":\"galleries/42/thumb.jpg\"},"
            + "\"pages\":[{\"path\":\"galleries/42/1.jpg\",\"thumbnail\":\"galleries/42/1t.jpg\","
            + "\"width\":800,\"height\":1200}],\"tags\":[]}");
    }

    @Test public void keepsRequiredDetailAndDropsAccountAndUnrelatedFields() throws Exception {
        JSONObject source = detail();
        source.put("is_favorited", true);
        source.put("comments", new JSONArray().put("private-comment"));
        source.put("related", new JSONArray().put("unrelated"));
        source.getJSONObject("title").put("extra", "private-title-field");
        String payload = GalleryDetailCachePayload.create(source.toString(), 117);
        assertNotNull(payload);
        assertFalse(payload.contains("is_favorited"));
        assertFalse(payload.contains("private-comment"));
        assertFalse(payload.contains("unrelated"));
        assertFalse(payload.contains("private-title-field"));
        Global.initFromShared(RuntimeEnvironment.getApplication());
        Gallery restored = new Gallery(null, payload, null, null);
        assertEquals(117, restored.getId());
        assertEquals(1, restored.getPageCount());
        assertEquals("/galleries/42/1.jpg", restored.getHighPage(0).getPath());
        assertEquals("/galleries/42/1t.jpg", restored.getGalleryData().getPages().get(0).getThumbnailPath().getPath());
        assertNull(restored.isOnlineFavorite());
    }

    @Test public void rejectsIncompleteInvalidOrOversizedRecords() throws Exception {
        assertNull(GalleryDetailCachePayload.create(detail().toString(), 118));
        JSONObject source = detail();
        source.remove("id");
        assertNull(GalleryDetailCachePayload.create(source.toString(), 1));
        source = detail();
        source.put("num_pages", 2);
        assertNull(GalleryDetailCachePayload.create(source.toString(), 117));
        source = detail();
        source.getJSONArray("pages").getJSONObject(0).put("width", -1);
        assertNull(GalleryDetailCachePayload.create(source.toString(), 117));
        source = detail();
        source.getJSONObject("title").put("pretty", "x".repeat(8193));
        assertNull(GalleryDetailCachePayload.create(source.toString(), 117));
        source = detail();
        JSONArray tags = new JSONArray();
        for (int index = 0; index < 257; index++) tags.put(new JSONObject());
        source.put("tags", tags);
        assertNull(GalleryDetailCachePayload.create(source.toString(), 117));
        assertNull(GalleryDetailCachePayload.create("{", 117));
    }

    @Test public void rejectsExternalOrCredentialBearingImagePaths() throws Exception {
        for (String path : new String[]{"https://example.test/image.jpg", "galleries/43/1.jpg",
            "galleries/42/../1.jpg", "galleries/42/1.jpg?token=secret", "galleries/42/1.jpg#fragment"}) {
            JSONObject source = detail();
            source.getJSONArray("pages").getJSONObject(0).put("path", path);
            assertNull(path, GalleryDetailCachePayload.create(source.toString(), 117));
        }
        JSONObject source = detail();
        source.getJSONArray("pages").getJSONObject(0).put("thumbnail", "galleries/42/1t.jpg?secret");
        assertNull(GalleryDetailCachePayload.create(source.toString(), 117));
        assertTrue(GalleryDetailCachePayload.create(detail().toString(), 117).length() > 0);
    }

    @Test public void boundsInputDepthAndIgnoresBracketsInsideStrings() throws Exception {
        JSONObject source = detail();
        source.getJSONObject("title").put("pretty", "[quoted] { \\\"text\\\" }");
        assertNotNull(GalleryDetailCachePayload.create(source.toString(), 117));
        String deepValue = "[".repeat(64) + "0" + "]".repeat(64);
        String response = detail().toString();
        response = response.substring(0, response.length() - 1) + ",\"unneeded\":" + deepValue + "}";
        assertNull(GalleryDetailCachePayload.create(response, 117));
        assertNull(GalleryDetailCachePayload.create("x".repeat(4 * 1024 * 1024 + 1), 117));
    }
}
