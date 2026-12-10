// NReader modifications by TheSkyC (2026); see NOTICE.
package com.theskyc.nreader.api.source.jm;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertThrows;

import com.theskyc.nreader.api.source.SourcePageManifest;

import org.json.JSONObject;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28, application = android.app.Application.class)
public class JmChapterDecoderTest {
    @Test
    public void validatesParentAndBuildsStableOneBasedPageManifest() throws Exception {
        JSONObject payload = new JSONObject(
            "{\"id\":\"20002\",\"series_id\":\"200\",\"series\":["
                + "{\"id\":\"20001\"},{\"id\":\"20002\"}],"
                + "\"images\":[\"0001.jpg\",\"p_02.webp\"]}");

        JmChapterManifest manifest = JmChapterDecoder.decode(payload, "200", "20002");

        assertEquals("200", manifest.unitKey().workKey().nativeId());
        assertEquals("20002", manifest.unitKey().nativeId());
        assertEquals(SourcePageManifest.Coverage.COMPLETE, manifest.pages().coverage());
        assertEquals(1L, manifest.pages().pages().get(0).ordinal());
        assertEquals("0001.jpg", manifest.pages().pages().get(0).stableId());
        assertEquals(2L, manifest.pages().pages().get(1).ordinal());
    }

    @Test
    public void usesNativePhotoIdentityForStandaloneAndRejectsParentMismatch() throws Exception {
        JSONObject standalone = new JSONObject(
            "{\"id\":\"42\",\"series_id\":\"0\",\"series\":[],\"images\":[\"page.jpg\"]}");
        JSONObject wrongParent = new JSONObject(
            "{\"id\":\"20002\",\"series_id\":\"201\",\"series\":[{\"id\":\"20002\"}],"
                + "\"images\":[\"page.jpg\"]}");

        assertEquals("42", JmChapterDecoder.decode(standalone, "42", "42").unitKey().nativeId());
        assertThrows(IllegalArgumentException.class,
            () -> JmChapterDecoder.decode(wrongParent, "200", "20002"));
        assertThrows(IllegalArgumentException.class,
            () -> JmChapterDecoder.decode(standalone, "43", "42"));
    }

    @Test
    public void rejectsUnsafeDuplicateOrMissingPageFiles() throws Exception {
        JSONObject traversal = new JSONObject(
            "{\"id\":\"42\",\"series_id\":\"0\",\"series\":[],\"images\":[\"../page.jpg\"]}");
        JSONObject duplicate = new JSONObject(
            "{\"id\":\"42\",\"series_id\":\"0\",\"series\":[],\"images\":[\"p.jpg\",\"p.jpg\"]}");
        JSONObject empty = new JSONObject(
            "{\"id\":\"42\",\"series_id\":\"0\",\"series\":[],\"images\":[]}");

        assertThrows(IllegalArgumentException.class, () -> JmChapterDecoder.decode(traversal, "42", "42"));
        assertThrows(IllegalArgumentException.class, () -> JmChapterDecoder.decode(duplicate, "42", "42"));
        assertThrows(IllegalArgumentException.class, () -> JmChapterDecoder.decode(empty, "42", "42"));
    }
}
