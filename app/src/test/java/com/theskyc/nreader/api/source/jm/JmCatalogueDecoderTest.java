// NReader modifications by TheSkyC (2026); see NOTICE.
package com.theskyc.nreader.api.source.jm;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertThrows;

import org.json.JSONException;
import org.json.JSONObject;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

import okhttp3.HttpUrl;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28, application = android.app.Application.class)
public class JmCatalogueDecoderTest {
    private static final HttpUrl IMAGE_ORIGIN = HttpUrl.get("https://images.example/");

    @Test
    public void mapsCardsAndBuildsOpaqueContinuation() throws JSONException {
        JSONObject payload = new JSONObject(
            "{\"total\":81,\"content\":[{\"id\":\"0007\",\"name\":\"Title\",\"author\":\"Artist\"}]}");

        JmCataloguePage result = JmCatalogueDecoder.decode(payload, 1, IMAGE_ORIGIN);

        assertEquals(1, result.page().items().size());
        assertEquals("0007", result.page().items().get(0).key().nativeId());
        assertEquals("Artist", result.page().items().get(0).subtitle());
        assertEquals("https://images.example/media/albums/0007_3x4.jpg",
            result.page().items().get(0).cover().toString());
        assertEquals("2", result.page().continuation());
        assertEquals(Long.valueOf(81), result.page().total());
        assertEquals("https://images.example/media/albums/0007_3x4.jpg",
            JmCatalogueDecoder.coverUri("0007", IMAGE_ORIGIN).toString());
        assertNull(result.redirectWork());
    }

    @Test
    public void rejectsInvalidWorkIdentityOrUntrustedCoverOrigin() {
        assertThrows(IllegalArgumentException.class,
            () -> JmCatalogueDecoder.coverUri("../7", IMAGE_ORIGIN));
        assertThrows(IllegalArgumentException.class,
            () -> JmCatalogueDecoder.coverUri("7", HttpUrl.get("http://images.example/")));
        assertThrows(IllegalArgumentException.class,
            () -> JmCatalogueDecoder.coverUri("7", HttpUrl.get("https://images.example/path/")));
    }

    @Test
    public void preservesDirectIdSearchRedirectWithoutInventingCard() throws JSONException {
        JSONObject payload = new JSONObject("{\"total\":1,\"content\":[],\"redirect_aid\":\"0007\"}");

        JmCataloguePage result = JmCatalogueDecoder.decode(payload, 1, IMAGE_ORIGIN);

        assertEquals("0007", result.redirectWork().nativeId());
        assertEquals(0, result.page().items().size());
        assertNull(result.page().continuation());
    }

    @Test
    public void rejectsMalformedRowsDuplicateIdsAndUntrustedImageOrigin() throws JSONException {
        JSONObject duplicate = new JSONObject(
            "{\"total\":2,\"content\":[{\"id\":\"1\",\"name\":\"a\"},{\"id\":\"1\",\"name\":\"b\"}]}");
        JSONObject malformed = new JSONObject("{\"total\":1,\"content\":[{\"id\":\"1\"}]}");
        JSONObject redirectWithRows = new JSONObject(
            "{\"total\":1,\"redirect_aid\":\"1\",\"content\":[{\"id\":\"1\",\"name\":\"a\"}]}");

        assertThrows(IllegalArgumentException.class, () -> JmCatalogueDecoder.decode(duplicate, 1, IMAGE_ORIGIN));
        assertThrows(IllegalArgumentException.class, () -> JmCatalogueDecoder.decode(malformed, 1, IMAGE_ORIGIN));
        assertThrows(IllegalArgumentException.class, () -> JmCatalogueDecoder.decode(redirectWithRows, 1, IMAGE_ORIGIN));
        assertThrows(IllegalArgumentException.class, () -> JmCatalogueDecoder.decode(
            new JSONObject("{\"total\":0,\"content\":[]}"), 1, HttpUrl.get("http://images.example/")));
    }

    @Test
    public void normalizesControlCharactersInTitlesForSharedCards() throws JSONException {
        JSONObject payload = new JSONObject(
            "{\"total\":1,\"content\":[{\"id\":\"7\",\"name\":\"Title\\nwith line break\"}]}");

        JmCataloguePage result = JmCatalogueDecoder.decode(payload, 1, IMAGE_ORIGIN);

        assertEquals("Title with line break", result.page().items().get(0).title());
    }
}
