package com.theskyc.nreader.api.source;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import android.content.Intent;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28, application = android.app.Application.class)
public class WorkDetailRouteTest {
    @Test public void routeRoundTripsSourceQualifiedWorkAndPageTarget() {
        WorkKey work = new WorkKey(SourceId.JMCOMIC, "12345");
        UnitKey chapter = UnitKey.nativeUnit(work, "67890");
        WorkDetailRoute route = new WorkDetailRoute(work, chapter, 4);

        WorkDetailRoute restored = WorkDetailRoute.readFrom(route.writeTo(new Intent()));

        assertEquals(work, restored.workKey());
        assertEquals(chapter, restored.requestedUnit());
        assertEquals(Integer.valueOf(4), restored.requestedPage());
    }

    @Test public void jmBrowseAndSearchTargetsKeepTheirSourceWhenOpenedByTheSharedDetailHost() {
        for (String jmWorkId : new String[]{"1488063", "12345-search"}) {
            WorkKey work = new WorkKey(SourceId.JMCOMIC, jmWorkId);
            WorkDetailRoute route = new WorkDetailRoute(work, null, null);

            WorkDetailRoute restored = WorkDetailRoute.readFrom(route.writeTo(new Intent()));

            assertEquals(SourceId.JMCOMIC, restored.workKey().sourceId());
            assertEquals(jmWorkId, restored.workKey().nativeId());
            assertNull(restored.requestedUnit());
        }
    }

    @Test public void jmChapterTargetKeepsItsNativeUnitAndRequestedPageForTheSharedReader() {
        WorkKey work = new WorkKey(SourceId.JMCOMIC, "1488063");
        UnitKey chapter = UnitKey.nativeUnit(work, "24681");

        WorkDetailRoute restored = WorkDetailRoute.readFrom(
            new WorkDetailRoute(work, chapter, 7).writeTo(new Intent()));

        assertEquals(work, restored.workKey());
        assertEquals(chapter, restored.requestedUnit());
        assertEquals(Integer.valueOf(7), restored.requestedPage());
    }

    @Test public void writePreservesLegacyNreaderExtras() {
        Intent intent = new Intent().putExtra("com.theskyc.nreader.GALLERY", "legacy-payload");
        new WorkDetailRoute(new WorkKey(SourceId.NHENTAI, "123"), null, null).writeTo(intent);

        assertTrue(intent.hasExtra("com.theskyc.nreader.GALLERY"));
        assertEquals("legacy-payload", intent.getStringExtra("com.theskyc.nreader.GALLERY"));
    }

    @Test public void legacyAndUnsupportedRouteIntentsDoNotDecode() {
        assertNull(WorkDetailRoute.readFrom(new Intent().putExtra("com.theskyc.nreader.GALLERY", "legacy")));
        assertNull(WorkDetailRoute.readFrom(new Intent().putExtra(
            "com.theskyc.nreader.route.work_detail.version", WorkDetailRoute.VERSION + 1)));
    }

    @Test public void invalidUnitAndPageCombinationsAreRejected() {
        WorkKey first = new WorkKey(SourceId.NHENTAI, "1");
        WorkKey other = new WorkKey(SourceId.JMCOMIC, "1");
        try {
            new WorkDetailRoute(first, UnitKey.defaultUnit(other), 1);
            fail("A route must not pair a work with another source's unit");
        } catch (IllegalArgumentException expected) { }
        try {
            new WorkDetailRoute(first, null, 0);
            fail("A page target requires a unit and a one-based index");
        } catch (IllegalArgumentException expected) { }
    }
}
