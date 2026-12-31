package com.theskyc.nreader.api;

import android.app.Application;
import android.os.Parcel;

import com.theskyc.nreader.R;
import com.theskyc.nreader.async.database.DatabaseHelper;
import com.theskyc.nreader.async.database.Queries;
import com.theskyc.nreader.async.database.SearchPageStore;
import com.theskyc.nreader.api.components.GenericGallery;
import com.theskyc.nreader.api.components.Tag;
import com.theskyc.nreader.api.enums.SortType;
import com.theskyc.nreader.api.enums.SpecialTagIds;
import com.theskyc.nreader.api.enums.TagStatus;
import com.theskyc.nreader.api.enums.TagType;
import com.theskyc.nreader.settings.Global;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.UUID;
import java.io.IOException;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import okhttp3.OkHttpClient;
import okhttp3.Protocol;
import okhttp3.Response;
import okhttp3.ResponseBody;
import okio.Buffer;
import okio.BufferedSource;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28, application = Application.class)
public class SearchPageCacheFlowTest {
    private final Application context = RuntimeEnvironment.getApplication();
    private OkHttpClient previousClient;
    private DatabaseHelper database;

    @Before public void setUp() {
        Global.initFromShared(context);
        previousClient = Global.client;
        database = new DatabaseHelper(context);
        database.getWritableDatabase();
        SearchPageStore store = SearchPageStore.open(context);
        try {
            store.clearAll();
        } finally {
            store.close();
        }
    }

    @After public void tearDown() {
        Global.client = previousClient;
        database.close();
    }

    @Test
    public void cachedPageIsDeliveredBeforeSuccessfulNetworkRefresh() throws Exception {
        String query = "cache-flow-" + UUID.randomUUID();
        List<String> events = Collections.synchronizedList(new ArrayList<>());
        AtomicInteger requests = new AtomicInteger();
        Global.client = fixtureClient(chain -> response(chain.request(), 200,
            page(requests.incrementAndGet(), "fresh")));

        run(query, events);
        events.clear();
        run(query, events);

        assertEquals(2, requests.get());
        assertEquals(java.util.Arrays.asList("cache:1", "success:2", "end"), events);
        SearchPageStore store = SearchPageStore.open(context);
        try {
            assertEquals(1, store.stats().pageCount);
            assertEquals(2, store.cacheMetrics().refreshSuccesses);
            assertEquals(1, store.cacheMetrics().cacheHits);
            assertEquals(0, store.cacheMetrics().cachedFallbacks);
        } finally {
            store.close();
        }
    }

    @Test
    public void failedNetworkRefreshLeavesCachedPageReadable() throws Exception {
        String query = "cache-failure-" + UUID.randomUUID();
        List<String> events = Collections.synchronizedList(new ArrayList<>());
        Global.client = fixtureClient(chain -> response(chain.request(), 200, page(11, "saved")));
        InspectorV3 initial = inspector(query, new InspectorV3.DefaultInspectorResponse() {});
        run(initial);

        events.clear();
        Global.client = fixtureClient(chain -> response(chain.request(), 503, "{}"));
        run(query, events);

        assertEquals(java.util.Arrays.asList("cache:11", "failure", "end"), events);
        SearchPageStore store = SearchPageStore.open(context);
        try {
            SearchPageStore.Request request = store.beginRequest(null, inspector(query,
                new InspectorV3.DefaultInspectorResponse() {}).getUrl());
            assertNotNull(store.load(request, System.currentTimeMillis()));
            store.finishRequest(request);
            assertEquals(1, store.cacheMetrics().refreshFailures);
            assertEquals(1, store.cacheMetrics().cachedFallbacks);
        } finally {
            store.close();
        }
    }

    @Test
    public void oversizedUnknownLengthResponseFailsAndPreservesCachedPage() throws Exception {
        String query = "cache-oversize-" + UUID.randomUUID();
        Global.client = fixtureClient(chain -> response(chain.request(), 200, page(37, "saved")));
        run(inspector(query, new InspectorV3.DefaultInspectorResponse() {}));

        char[] oversizedChars = new char[1024 * 1024 + 1];
        String oversizedBody = new String(oversizedChars);
        List<String> events = Collections.synchronizedList(new ArrayList<>());
        Global.client = fixtureClient(chain -> new Response.Builder().request(chain.request())
            .protocol(Protocol.HTTP_1_1).code(200).message("Fixture")
            .body(unknownLengthBody(oversizedBody)).build());

        run(query, events);

        assertEquals(java.util.Arrays.asList("cache:37", "failure", "end"), events);
        SearchPageStore store = SearchPageStore.open(context);
        try {
            SearchPageStore.Request request = store.beginRequest(null, inspector(query,
                new InspectorV3.DefaultInspectorResponse() {}).getUrl());
            assertNotNull(store.load(request, System.currentTimeMillis()));
            store.finishRequest(request);
        } finally {
            store.close();
        }
    }

    @Test
    public void singleSelectedTagUsesItsIdSortPageAndServerPageCount() throws Exception {
        for (TagType type : new TagType[]{TagType.ARTIST, TagType.GROUP, TagType.PARODY}) {
            int selectedId = 7000 + type.getId();
            Tag selected = new Tag("abc", 3, selectedId, type, TagStatus.DEFAULT);
            Global.client = fixtureClient(chain -> {
                okhttp3.HttpUrl url = chain.request().url();
                assertEquals("/api/v2/galleries/tagged", url.encodedPath());
                assertEquals(Integer.toString(selectedId), url.queryParameter("tag_id"));
                assertEquals("2", url.queryParameter("page"));
                assertEquals("popular-month", url.queryParameter("sort"));
                return response(chain.request(), 200, "{\"num_pages\":7,\"result\":["
                    + gallery(1, "abc", "") + "," + gallery(2, "studio", "7999") + ","
                    + gallery(3, "exact", Integer.toString(selectedId)) + "]}");
            });
            InspectorV3 original = InspectorV3.tagInspector(context, selected, 1, SortType.RECENT_ALL_TIME,
                new InspectorV3.DefaultInspectorResponse() {});
            InspectorV3 changed = original.cloneInspector(context, original.getResponse());
            changed.setPage(2);
            changed.setSortType(SortType.POPULAR_MONTH);
            run(changed);
            assertEquals(7, changed.getPageCount());
            assertEquals(1, changed.getGalleries().size());
            assertEquals(3, changed.getGalleries().get(0).getId());
        }
    }

    @Test
    public void combinedTagSearchFiltersCachedAndNetworkPagesWithStrictMatchingOff() throws Exception {
        context.getSharedPreferences("Settings", 0).edit()
            .putBoolean(context.getString(R.string.key_ignore_tags), false).commit();
        Global.initFromShared(context);
        Tag selected = new Tag("abc", 3, 7001, TagType.ARTIST, TagStatus.DEFAULT);
        Queries.TagTable.updateTag(new Tag("fixture rule", 3, 7002, TagType.TAG, TagStatus.ACCEPTED));
        assertFalse(Global.isExactTagMatch());

        List<Integer> cache = new ArrayList<>();
        InspectorV3 browse = InspectorV3.tagInspector(context, selected, 1, SortType.RECENT_ALL_TIME,
            new InspectorV3.DefaultInspectorResponse() {
                @Override public void onCacheHit(List<GenericGallery> galleries, long syncedAt) {
                    for (GenericGallery gallery : galleries) cache.add(gallery.getId());
                }
            });
        Global.client = fixtureClient(chain -> {
            okhttp3.HttpUrl url = chain.request().url();
            assertEquals("/api/v2/search", url.encodedPath());
            String query = url.queryParameter("query");
            assertTrue(query.contains("artist:\"abc\""));
            assertTrue(query.contains("tag:\"fixture rule\""));
            String result = gallery(1, "abc title", "") + "," + gallery(2, "abc studio", "7999");
            if ("2".equals(url.queryParameter("page"))) result += "," + gallery(3, "exact", "7001");
            return response(chain.request(), 200, "{\"num_pages\":4,\"result\":[" + result + "]}");
        });
        run(browse);
        assertTrue(browse.getGalleries().isEmpty());
        assertEquals(4, browse.getPageCount());

        InspectorV3 next = browse.cloneInspector(context, browse.getResponse());
        next.setPage(2);
        run(next);
        assertEquals(3, next.getGalleries().get(0).getId());

        Global.client = fixtureClient(chain -> response(chain.request(), 503, "{}"));
        InspectorV3 cached = next.cloneInspector(context, next.getResponse());
        run(cached);
        assertEquals(Collections.singletonList(3), cache);
        assertEquals(4, cached.getPageCount());
    }

    @Test
    public void exactAdvancedSearchChecksEveryIdOnNetworkAndCacheWithoutNameExclusion() throws Exception {
        Tag first = new Tag("same", 3, 7101, TagType.ARTIST, TagStatus.ACCEPTED);
        Tag second = new Tag("same", 3, 7102, TagType.ARTIST, TagStatus.ACCEPTED);
        Tag excluded = new Tag("same", 3, 7103, TagType.ARTIST, TagStatus.AVOIDED);
        Tag localRule = new Tag("rule", 3, 7104, TagType.TAG, TagStatus.AVOIDED);
        assertEquals(1, Queries.TagTable.updateTag(localRule));
        Tag custom = new Tag("custom", 0, SpecialTagIds.INVALID_ID, TagType.TAG, TagStatus.AVOIDED);
        List<Integer> cached = new ArrayList<>();
        InspectorV3 exact = InspectorV3.submittedSearchInspector(context, "fixture keyword",
            Arrays.asList(first, second, excluded, localRule, custom), SortType.RECENT_ALL_TIME, null,
            new InspectorV3.DefaultInspectorResponse() {
                @Override public void onCacheHit(List<GenericGallery> galleries, long syncedAt) {
                    for (GenericGallery gallery : galleries) cached.add(gallery.getId());
                }
            }, false, null, 0, true, new int[]{7104});
        Global.client = fixtureClient(chain -> {
            String query = chain.request().url().queryParameter("query");
            assertTrue(query.contains("artist:\"same\""));
            assertFalse(query.contains("-artist:"));
            assertTrue(query.contains("-tag:\"rule\""));
            assertTrue(query.contains("-tag:\"custom\""));
            return response(chain.request(), 200, "{\"num_pages\":4,\"result\":["
                + gallery(1, "missing second", "7101") + "," + gallery(2, "excluded", "7101,7102,7103")
                + "," + gallery(3, "exact", "7101,7102,7199") + "]}");
        });
        run(exact);
        assertEquals(4, exact.getPageCount());
        assertEquals(1, exact.getGalleries().size());
        assertEquals(3, exact.getGalleries().get(0).getId());

        Global.client = fixtureClient(chain -> response(chain.request(), 503, "{}"));
        run(exact.cloneInspector(context, exact.getResponse()));
        assertEquals(Collections.singletonList(3), cached);
    }

    @Test
    public void singleExactTagUsesServerPaginationAndFiltersCurrentLocalExclusions() throws Exception {
        Tag selected = new Tag("selected", 3, 7301, TagType.ARTIST, TagStatus.ACCEPTED);
        Tag excluded = new Tag("ignored", 3, 7302, TagType.TAG, TagStatus.AVOIDED);
        assertEquals(1, Queries.TagTable.updateTag(excluded));
        List<Integer> cached = new ArrayList<>();
        InspectorV3 exact = InspectorV3.submittedSearchInspector(context, "",
            Arrays.asList(selected, excluded), SortType.RECENT_ALL_TIME, null,
            new InspectorV3.DefaultInspectorResponse() {
                @Override public void onCacheHit(List<GenericGallery> galleries, long syncedAt) {
                    for (GenericGallery gallery : galleries) cached.add(gallery.getId());
                }
            }, false, null, 0, true, new int[]{7302});
        exact.setPage(2);
        Global.client = fixtureClient(chain -> {
            okhttp3.HttpUrl url = chain.request().url();
            assertEquals("/api/v2/galleries/tagged", url.encodedPath());
            assertEquals("7301", url.queryParameter("tag_id"));
            assertEquals("2", url.queryParameter("page"));
            return response(chain.request(), 200, "{\"num_pages\":4,\"result\":["
                + gallery(1, "locally hidden", "7301,7302") + "," + gallery(2, "visible", "7301,7303") + "]}");
        });
        run(exact);
        assertEquals(4, exact.getPageCount());
        assertEquals(1, exact.getGalleries().size());
        assertEquals(2, exact.getGalleries().get(0).getId());

        Global.client = fixtureClient(chain -> response(chain.request(), 503, "{}"));
        run(exact.cloneInspector(context, exact.getResponse()));
        assertEquals(Collections.singletonList(2), cached);

        cached.clear();
        excluded.setStatus(TagStatus.DEFAULT);
        assertEquals(1, Queries.TagTable.updateTag(excluded));
        run(exact.cloneInspector(context, exact.getResponse()));
        assertEquals(Arrays.asList(1, 2), cached);
    }

    @Test
    public void textSearchSendsLocalExclusionsAndRespectsManualOverridesAfterParceling() throws Exception {
        Tag excluded = new Tag("ignored", 3, 7402, TagType.TAG, TagStatus.AVOIDED);
        Tag alsoExcluded = new Tag("also ignored", 3, 7403, TagType.TAG, TagStatus.AVOIDED);
        assertEquals(1, Queries.TagTable.updateTag(excluded));
        assertEquals(1, Queries.TagTable.updateTag(alsoExcluded));
        context.getSharedPreferences("Settings", 0).edit()
            .putBoolean(context.getString(R.string.key_ignore_tags), false).commit();
        Global.initFromShared(context);
        assertFalse(Global.isExactTagMatch());
        InspectorV3 original = InspectorV3.submittedSearchInspector(context, "keyword", Collections.emptyList(),
            SortType.RECENT_ALL_TIME, null, null, false, null, 0, false, new int[0], new int[]{7402});
        InspectorV3 restored;
        Parcel parcel = Parcel.obtain();
        try {
            original.writeToParcel(parcel, 0);
            parcel.setDataPosition(0);
            restored = InspectorV3.CREATOR.createFromParcel(parcel);
        } finally {
            parcel.recycle();
        }
        restored.initialize(context, new InspectorV3.DefaultInspectorResponse() {});
        Global.client = fixtureClient(chain -> {
            assertEquals("keyword -tag:\"also ignored\"", chain.request().url().queryParameter("query"));
            return response(chain.request(), 200, "{\"num_pages\":1,\"result\":["
                + gallery(1, "manually allowed", "7402") + "," + gallery(2, "server candidate", "7403") + "]}");
        });
        run(restored);
        assertEquals(2, restored.getGalleries().size());
        assertEquals(1, restored.getGalleries().get(0).getId());
        assertEquals(2, restored.getGalleries().get(1).getId());
    }

    @Test
    public void explicitMatchingSurvivesParcelAndSelectsEndpointForOneCondition() {
        Tag selected = new Tag("fixture", 3, 7201, TagType.ARTIST, TagStatus.ACCEPTED);
        InspectorV3 exact = InspectorV3.submittedSearchInspector(context, "", Collections.singletonList(selected),
            SortType.POPULAR_MONTH, null, null, false, null, 0, true, new int[0]);
        Parcel parcel = Parcel.obtain();
        try {
            exact.writeToParcel(parcel, 0);
            parcel.setDataPosition(0);
            InspectorV3 restored = InspectorV3.CREATOR.createFromParcel(parcel);
            restored.setPage(2);
            okhttp3.HttpUrl tagged = okhttp3.HttpUrl.get(restored.getUrl());
            assertEquals(Boolean.TRUE, restored.getExactTagMatching());
            assertEquals("/api/v2/galleries/tagged", tagged.encodedPath());
            assertEquals("7201", tagged.queryParameter("tag_id"));
            assertEquals("2", tagged.queryParameter("page"));
        } finally {
            parcel.recycle();
        }

        InspectorV3 normal = InspectorV3.submittedSearchInspector(context, "", Collections.singletonList(selected),
            SortType.RECENT_ALL_TIME, null, null, false, null, 7201, false, new int[0]);
        assertEquals("/api/v2/search", okhttp3.HttpUrl.get(normal.getUrl()).encodedPath());
        assertFalse(normal.getBrowsedTag() != null);

        Tag excluded = new Tag("fixture", 3, 7201, TagType.ARTIST, TagStatus.AVOIDED);
        InspectorV3 exclusion = InspectorV3.submittedSearchInspector(context, "", Collections.singletonList(excluded),
            SortType.RECENT_ALL_TIME, null, null, false, null, 0, true, new int[0]);
        assertEquals("/api/v2/galleries", okhttp3.HttpUrl.get(exclusion.getUrl()).encodedPath());
        exclusion.setSortType(SortType.POPULAR_MONTH);
        okhttp3.HttpUrl popular = okhttp3.HttpUrl.get(exclusion.getUrl());
        assertEquals("favorites:>=0", popular.queryParameter("query"));
        assertEquals("popular-month", popular.queryParameter("sort"));
    }

    @Test
    public void unresolvedTypedTagUsesNameSearch() {
        Tag unresolved = new Tag("new artist", -1, SpecialTagIds.INVALID_ID, TagType.ARTIST, TagStatus.DEFAULT);
        InspectorV3 browse = InspectorV3.tagInspector(context, unresolved, 1, SortType.RECENT_ALL_TIME,
            new InspectorV3.DefaultInspectorResponse() {});
        okhttp3.HttpUrl url = okhttp3.HttpUrl.get(browse.getUrl());
        assertEquals("/api/v2/search", url.encodedPath());
        assertTrue(url.queryParameter("query").contains("artist:\"new artist\""));
    }

    @Test
    public void concurrentIdenticalBrowseRequestsShareNetworkRead() throws Exception {
        String query = "cache-coalesce-" + UUID.randomUUID();
        CountDownLatch requestEntered = new CountDownLatch(1);
        CountDownLatch secondJoined = new CountDownLatch(1);
        CountDownLatch releaseResponse = new CountDownLatch(1);
        AtomicInteger requests = new AtomicInteger();
        Global.client = fixtureClient(chain -> {
            requests.incrementAndGet();
            requestEntered.countDown();
            try {
                if (!releaseResponse.await(5, TimeUnit.SECONDS)) throw new IOException("Test timed out");
            } catch (InterruptedException error) {
                Thread.currentThread().interrupt();
                throw new IOException(error);
            }
            return response(chain.request(), 200, page(51, "shared"));
        });

        List<String> firstEvents = Collections.synchronizedList(new ArrayList<>());
        List<String> secondEvents = Collections.synchronizedList(new ArrayList<>());
        InspectorV3 first = inspector(query, responseEvents(firstEvents));
        InspectorV3 second = inspector(query, responseEvents(secondEvents));
        second.setListRequestJoinedCallback(secondJoined::countDown);
        first.start();
        assertTrue(requestEntered.await(5, TimeUnit.SECONDS));
        second.start();
        assertTrue("Second Inspector did not join the shared request", secondJoined.await(5, TimeUnit.SECONDS));
        releaseResponse.countDown();
        first.join(10000);
        second.join(10000);

        assertTrue("First Inspector did not finish", !first.isAlive());
        assertTrue("Second Inspector did not finish", !second.isAlive());
        assertEquals(1, requests.get());
        assertEquals(java.util.Arrays.asList("success:51", "end"), firstEvents);
        assertEquals(java.util.Arrays.asList("success:51", "end"), secondEvents);
        SearchPageStore store = SearchPageStore.open(context);
        try {
            assertEquals(1, store.cacheMetrics().refreshSuccesses);
        } finally {
            store.close();
        }
    }

    private void run(String query, List<String> events) throws InterruptedException {
        run(inspector(query, new InspectorV3.DefaultInspectorResponse() {
            @Override public void onCacheHit(List<GenericGallery> galleries, long syncedAt) {
                events.add("cache:" + galleries.get(0).getId());
            }

            @Override public void onSuccess(List<GenericGallery> galleries) {
                events.add("success:" + galleries.get(0).getId());
            }

            @Override public void onFailure(Exception error) {
                events.add("failure");
            }

            @Override public void onEnd() {
                events.add("end");
            }
        }));
    }

    private void run(InspectorV3 inspector) throws InterruptedException {
        inspector.start();
        inspector.join(10000);
        assertTrue("Inspector did not finish", !inspector.isAlive());
    }

    private InspectorV3 inspector(String query, InspectorV3.InspectorResponse response) {
        return InspectorV3.searchInspector(context, query, null, 1, SortType.RECENT_ALL_TIME, null, response);
    }

    private static InspectorV3.InspectorResponse responseEvents(List<String> events) {
        return new InspectorV3.DefaultInspectorResponse() {
            @Override public void onSuccess(List<GenericGallery> galleries) {
                events.add("success:" + galleries.get(0).getId());
            }

            @Override public void onEnd() {
                events.add("end");
            }
        };
    }

    private static OkHttpClient fixtureClient(okhttp3.Interceptor interceptor) {
        return new OkHttpClient.Builder().addInterceptor(interceptor).build();
    }

    private static Response response(okhttp3.Request request, int code, String body) {
        return new Response.Builder().request(request).protocol(Protocol.HTTP_1_1).code(code)
            .message("Fixture").body(ResponseBody.create(body, null)).build();
    }

    private static ResponseBody unknownLengthBody(String content) {
        return new ResponseBody() {
            @Override public okhttp3.MediaType contentType() {
                return null;
            }

            @Override public long contentLength() {
                return -1;
            }

            @Override public BufferedSource source() {
                return new Buffer().writeUtf8(content);
            }
        };
    }

    private static String page(int id, String title) {
        return "{\"num_pages\":4,\"result\":[" + gallery(id, title, "") + "]}";
    }

    private static String gallery(int id, String title, String tagIds) {
        return "{\"id\":" + id
            + ",\"media_id\":\"fixture-" + id + "\",\"english_title\":\"" + title
            + "\",\"tag_ids\":[" + tagIds + "],\"num_pages\":1}";
    }
}
