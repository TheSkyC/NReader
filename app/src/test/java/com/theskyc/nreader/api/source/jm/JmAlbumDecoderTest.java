// NReader modifications by TheSkyC (2026); see NOTICE.
package com.theskyc.nreader.api.source.jm;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertThrows;

import com.theskyc.nreader.api.source.DirectorySnapshot;
import com.theskyc.nreader.api.source.ReadingUnit;
import com.theskyc.nreader.api.source.UnitAccess;

import org.json.JSONException;
import org.json.JSONObject;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28, application = android.app.Application.class)
public class JmAlbumDecoderTest {
    @Test
    public void decodesSeriesUsingNativeIdsAndProviderSortOrder() throws JSONException {
        JSONObject payload = new JSONObject(
            "{\"id\":\"100\",\"name\":\"Series\",\"series_id\":\"0\",\"total_views\":\"0\",\"likes\":17,"
                + "\"description\":\"<p>Summary</p>\",\"author\":[\"Author A\",\"Author B\"],"
                + "\"tags\":[\"tag one\",\"tag two\",\"tag one\"],"
                + "\"series\":[{\"id\":\"10003\",\"name\":\"Special\",\"sort\":\"3\"},"
                + "{\"id\":\"10001\",\"name\":\"First\",\"sort\":\"1\"},"
                + "{\"id\":\"10002\",\"name\":\"Second\",\"sort\":\"2\"}]}");

        JmAlbumDetail detail = JmAlbumDecoder.decode(payload, "100");

        assertEquals(Long.valueOf(0), detail.views());
        assertEquals(Long.valueOf(17), detail.likes());
        assertNull(detail.comments());
        assertEquals("<p>Summary</p>", detail.description());
        assertEquals(java.util.Arrays.asList("Author A", "Author B"), detail.authors());
        assertEquals(java.util.Arrays.asList("tag one", "tag two"), detail.tags());
        assertEquals(DirectorySnapshot.WorkShape.SERIALIZED, detail.directory().workShape());
        assertEquals("10001", detail.directory().units().get(0).key().nativeId());
        assertEquals("10002", detail.directory().units().get(1).key().nativeId());
        assertEquals("10003", detail.directory().units().get(2).key().nativeId());
        assertEquals("First", detail.directory().units().get(0).title());
        assertEquals(ReadingUnit.Kind.CHAPTER, detail.directory().units().get(0).kind());
        assertEquals(UnitAccess.UNKNOWN, detail.directory().units().get(0).access());
    }

    @Test
    public void confirmsStandaloneOnlyFromExplicitEmptySeriesAndZeroParent() throws JSONException {
        JSONObject payload = new JSONObject(
            "{\"id\":\"00042\",\"name\":\"Standalone\",\"series_id\":\"0\",\"series\":[],\"total_views\":0}");

        JmAlbumDetail detail = JmAlbumDecoder.decode(payload, "00042");

        assertEquals(DirectorySnapshot.WorkShape.STANDALONE, detail.directory().workShape());
        assertEquals(1, detail.directory().units().size());
        assertEquals("00042", detail.directory().units().get(0).key().nativeId());
        assertEquals(ReadingUnit.Kind.PAGE_SET, detail.directory().units().get(0).kind());
        assertEquals(Long.valueOf(0), detail.views());
    }

    @Test
    public void rejectsAmbiguousOrMalformedDirectoryEvidence() throws JSONException {
        JSONObject wrongSeriesParent = new JSONObject(
            "{\"id\":\"42\",\"name\":\"x\",\"series_id\":\"99\",\"series\":[]}");
        JSONObject malformedRows = new JSONObject(
            "{\"id\":\"42\",\"name\":\"x\",\"series_id\":\"0\",\"series\":{}}");
        JSONObject duplicateUnits = new JSONObject(
            "{\"id\":\"42\",\"name\":\"x\",\"series_id\":\"0\",\"series\":["
                + "{\"id\":\"9\",\"name\":\"a\",\"sort\":\"1\"},"
                + "{\"id\":\"9\",\"name\":\"b\",\"sort\":\"2\"}]}");

        assertThrows(IllegalArgumentException.class, () -> JmAlbumDecoder.decode(wrongSeriesParent, "42"));
        assertThrows(IllegalArgumentException.class, () -> JmAlbumDecoder.decode(malformedRows, "42"));
        assertThrows(IllegalArgumentException.class, () -> JmAlbumDecoder.decode(duplicateUnits, "42"));
    }

    @Test
    public void rejectsWrongWorkAndInvalidCounts() throws JSONException {
        JSONObject payload = new JSONObject(
            "{\"id\":\"42\",\"name\":\"x\",\"series_id\":\"0\",\"series\":[],\"likes\":-1}");
        assertThrows(IllegalArgumentException.class, () -> JmAlbumDecoder.decode(payload, "43"));
        assertThrows(IllegalArgumentException.class, () -> JmAlbumDecoder.decode(payload, "42"));
    }
}
