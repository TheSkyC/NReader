// NReader modifications by TheSkyC (2026); see NOTICE.
package com.theskyc.nreader.api.source.jm;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertThrows;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

import okhttp3.HttpUrl;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28, application = android.app.Application.class)
public class JmChapterTemplateParserTest {
    private static final String TEMPLATE = "<script>"
        + "let result = {\"images\":[\"0001.jpg\",\"page_02.webp\"]};"
        + "const config = {\"imghost\":\"https://img.example\",\"jmid\":\"20002\",\"cache\":\"?v=3\"};"
        + "var aid = 200; let scramble_id = 220980; const speed = '0';"
        + "</script>";

    @Test
    public void parsesRuntimeAccessFactsAndStableChapterManifest() {
        JmChapterAccessPlan plan = parse(TEMPLATE, "200", "20002");

        assertEquals("20002", plan.manifest().unitKey().nativeId());
        assertEquals("0001.jpg", plan.manifest().pages().pages().get(0).stableId());
        assertEquals("https://img.example/", plan.imageOrigin().toString());
        assertEquals("?v=3", plan.cacheSuffix());
        assertEquals(220980, plan.scrambleId());
        assertEquals("https://img.example/media/photos/20002/0001.jpg?v=3",
            plan.imageUrl(plan.manifest().pages().pages().get(0)).toString());
    }

    @Test
    public void rejectsPageReferencesFromAnotherManifest() {
        JmChapterAccessPlan first = parse(TEMPLATE, "200", "20002");
        JmChapterAccessPlan second = parse(TEMPLATE.replace("0001.jpg", "0002.jpg"), "200", "20002");

        assertThrows(IllegalArgumentException.class,
            () -> first.imageUrl(second.manifest().pages().pages().get(0)));
    }

    @Test
    public void rejectsMismatchedParentUnsafeNamesAndCacheSuffix() {
        assertThrows(IllegalArgumentException.class,
            () -> parse(TEMPLATE, "201", "20002"));
        assertThrows(IllegalArgumentException.class,
            () -> parse(TEMPLATE.replace("0001.jpg", "../page.jpg"), "200", "20002"));
        assertThrows(IllegalArgumentException.class,
            () -> parse(TEMPLATE.replace("?v=3", "#fragment"), "200", "20002"));
        assertThrows(IllegalArgumentException.class,
            () -> parse(TEMPLATE.replace("https://img.example", "http://img.example"), "200", "20002"));
        assertThrows(IllegalArgumentException.class,
            () -> JmChapterTemplateParser.parse(TEMPLATE, "200", "20002", HttpUrl.get("https://other.example/")));
    }

    @Test
    public void rejectsMalformedAndOversizedTemplates() {
        assertThrows(IllegalArgumentException.class,
            () -> parse("const result = {};", "200", "20002"));
        assertThrows(IllegalArgumentException.class,
            () -> parse("x".repeat(2 * 1024 * 1024 + 1), "200", "20002"));
    }

    private static JmChapterAccessPlan parse(String html, String workId, String photoId) {
        return JmChapterTemplateParser.parse(html, workId, photoId, HttpUrl.get("https://img.example/"));
    }
}
