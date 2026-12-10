// NReader modifications by TheSkyC (2026); see NOTICE.
package com.theskyc.nreader.api.source.jm;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertThrows;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28, application = android.app.Application.class)
public class JmChapterTemplateParserTest {
    private static final String TEMPLATE = "<script>"
        + "let result = {\"images\":[\"0001.jpg\",\"page_02.webp\"]};"
        + "const config = {\"imghost\":\"https://cdn-msp.jmapiproxy1.cc\",\"jmid\":\"20002\",\"cache\":\"?v=3\"};"
        + "var aid = 200; let scramble_id = 220980; const speed = '0';"
        + "</script>";

    @Test
    public void parsesRuntimeAccessFactsAndStableChapterManifest() {
        JmChapterAccessPlan plan = parse(TEMPLATE, "200", "20002");

        assertEquals("20002", plan.manifest().unitKey().nativeId());
        assertEquals("0001.jpg", plan.manifest().pages().pages().get(0).stableId());
        assertEquals("https://cdn-msp.jmapiproxy1.cc/", plan.imageOrigin().toString());
        assertEquals("?v=3", plan.cacheSuffix());
        assertEquals(220980, plan.scrambleId());
        assertEquals("https://cdn-msp.jmapiproxy1.cc/media/photos/20002/0001.jpg?v=3",
            plan.imageUrl(plan.manifest().pages().pages().get(0)).toString());
    }

    @Test
    public void acceptsObservedJmDanjonProxyImageOrigin() {
        String template = TEMPLATE.replace("https://cdn-msp.jmapiproxy1.cc",
            "https://cdn-msp12.jmdanjonproxy.xyz");

        assertEquals("https://cdn-msp12.jmdanjonproxy.xyz/", parse(template, "200", "20002")
            .imageOrigin().toString());
    }

    @Test
    public void skipsNullImageEntriesAndAcceptsObservedVipCdn() {
        String template = TEMPLATE
            .replace("\\\"0001.jpg\\\"", "null,\\\"0001.jpg\\\"")
            .replace("https://cdn-msp.jmapiproxy1.cc", "https://cdn-msp3.jmdanjonproxy.vip");

        JmChapterAccessPlan plan = parse(template, "200", "20002");

        assertEquals(2, plan.manifest().pages().pages().size());
        assertEquals("0001.jpg", plan.manifest().pages().pages().get(0).stableId());
        assertEquals("https://cdn-msp3.jmdanjonproxy.vip/", plan.imageOrigin().toString());
    }

    @Test
    public void rejectsPageReferencesFromAnotherManifest() {
        JmChapterAccessPlan first = parse(TEMPLATE, "200", "20002");
        JmChapterAccessPlan second = parse(TEMPLATE.replace("0001.jpg", "0002.jpg"), "200", "20002");

        assertThrows(IllegalArgumentException.class,
            () -> first.imageUrl(second.manifest().pages().pages().get(0)));
    }

    @Test
    public void keepsTemplateAlbumIdSeparateFromWorkIdentity() {
        JmChapterAccessPlan plan = parse(TEMPLATE.replace("var aid = 200;", "var aid = 300000;"),
            "201", "20002");

        assertEquals("201", plan.manifest().unitKey().workKey().nativeId());
        assertEquals("20002", plan.manifest().unitKey().nativeId());
    }

    @Test
    public void rejectsUnsafeNamesAndCacheSuffix() {
        assertThrows(IllegalArgumentException.class,
            () -> parse(TEMPLATE.replace("0001.jpg", "../page.jpg"), "200", "20002"));
        assertThrows(IllegalArgumentException.class,
            () -> parse(TEMPLATE.replace("?v=3", "#fragment"), "200", "20002"));
        assertThrows(IllegalArgumentException.class,
            () -> parse(TEMPLATE.replace("https://cdn-msp.jmapiproxy1.cc", "http://cdn-msp.jmapiproxy1.cc"), "200", "20002"));
        assertThrows(IllegalArgumentException.class,
            () -> parse(TEMPLATE.replace("https://cdn-msp.jmapiproxy1.cc", "https://images.example"), "200", "20002"));
    }

    @Test
    public void rejectsMalformedAndOversizedTemplates() {
        assertThrows(IllegalArgumentException.class,
            () -> parse("const result = {};", "200", "20002"));
        assertThrows(IllegalArgumentException.class,
            () -> parse("x".repeat(2 * 1024 * 1024 + 1), "200", "20002"));
    }

    private static JmChapterAccessPlan parse(String html, String workId, String photoId) {
        return JmChapterTemplateParser.parse(html, workId, photoId);
    }
}
