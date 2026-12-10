// NReader modifications by TheSkyC (2026); see NOTICE.
package com.theskyc.nreader.api.source.jm;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertThrows;

import android.os.CancellationSignal;

import org.json.JSONObject;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.nio.file.Path;

import com.theskyc.nreader.api.source.PageReference;
import okhttp3.HttpUrl;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28, application = android.app.Application.class)
public class JmComicSourceTest {
    @Test
    public void latestAndPopularUseNativeCatalogueOrders() throws Exception {
        FixtureApi api = new FixtureApi();
        api.results.put(JmApiEndpoint.CATALOGUE, JmApiResult.present(new JSONObject(
            "{\"total\":81,\"content\":[{\"id\":\"4\",\"name\":\"Latest\"}]}")));
        JmComicSource source = new JmComicSource(api);

        JmCataloguePage latest = source.browse(JmBrowseMode.LATEST, 1, new CancellationSignal());
        assertEquals("mr", api.lastParameters.get("o"));
        assertEquals("0", api.lastParameters.get("c"));
        assertEquals("2", latest.page().continuation());

        source.browse(JmBrowseMode.POPULAR, 2, new CancellationSignal());
        assertEquals("mv", api.lastParameters.get("o"));
        assertEquals("2", api.lastParameters.get("page"));
    }

    @Test
    public void searchKeepsPlainKeywordAndHandlesDirectIdRedirect() throws Exception {
        FixtureApi api = new FixtureApi();
        api.results.put(JmApiEndpoint.SEARCH, JmApiResult.present(new JSONObject(
            "{\"total\":1,\"content\":[],\"redirect_aid\":\"0008\"}")));
        JmComicSource source = new JmComicSource(api);

        JmCataloguePage result = source.search("  title phrase  ", 1, new CancellationSignal());

        assertEquals("title phrase", api.lastParameters.get("search_query"));
        assertEquals("0", api.lastParameters.get("search_type"));
        assertEquals("0008", result.redirectWork().nativeId());
    }

    @Test
    public void detailsPreserveMissingAlbumAsUnknownAndRejectInvalidQuery() throws Exception {
        FixtureApi api = new FixtureApi();
        api.results.put(JmApiEndpoint.ALBUM, JmApiResult.missing());
        JmComicSource source = new JmComicSource(api);

        assertNull(source.detail("0001", new CancellationSignal()));
        assertEquals("0001", api.lastParameters.get("id"));
        assertThrows(IllegalArgumentException.class,
            () -> source.search(" \n ", 1, new CancellationSignal()));
        assertThrows(IllegalArgumentException.class,
            () -> source.browse(JmBrowseMode.LATEST, 0, new CancellationSignal()));
    }

    @Test
    public void pagePlanUsesChapterTemplateAndKeepsAccessFactsRuntimeOnly() throws Exception {
        FixtureApi api = new FixtureApi();
        JmComicSource source = new JmComicSource(api);

        JmChapterAccessPlan plan = source.pagePlan("200", "20002", new CancellationSignal());

        assertEquals(JmApiEndpoint.TEMPLATE, api.lastEndpoint);
        assertEquals("20002", api.lastParameters.get("id"));
        assertEquals("vertical", api.lastParameters.get("mode"));
        assertEquals("0", api.lastParameters.get("page"));
        assertEquals("20002", plan.manifest().unitKey().nativeId());
        assertEquals("?v=3", plan.cacheSuffix());
        assertEquals("cdn-msp2.jmapiproxy3.cc", plan.imageOrigin().host());
    }

    private static final class FixtureApi implements JmApiAccess {
        private static final String CHAPTER_TEMPLATE = "<script>"
            + "let result = {\"images\":[\"0001.jpg\"]};"
            + "const config = {\"imghost\":\"https://cdn-msp2.jmapiproxy3.cc\",\"jmid\":\"20002\",\"cache\":\"?v=3\"};"
            + "var aid = 200; let scramble_id = 123; const speed = '0';"
            + "</script>";
        final Map<JmApiEndpoint, JmApiResult> results = new LinkedHashMap<>();
        JmApiEndpoint lastEndpoint;
        Map<String, String> lastParameters = Collections.emptyMap();

        @Override
        public JmApiResult get(JmApiEndpoint endpoint, Map<String, String> parameters,
                               CancellationSignal cancellationSignal) {
            lastParameters = new LinkedHashMap<>(parameters);
            JmApiResult result = results.get(endpoint);
            if (result == null) throw new AssertionError("No fixture for " + endpoint);
            return result;
        }

        @Override
        public String template(Map<String, String> parameters, CancellationSignal cancellationSignal) {
            lastEndpoint = JmApiEndpoint.TEMPLATE;
            lastParameters = new LinkedHashMap<>(parameters);
            return CHAPTER_TEMPLATE;
        }

        @Override
        public long downloadPage(JmChapterAccessPlan plan, PageReference page, Path destination,
                                 long maxBytes, CancellationSignal cancellationSignal) {
            return 1L;
        }

        @Override
        public HttpUrl imageOrigin(CancellationSignal cancellationSignal) {
            return HttpUrl.get("https://cdn-msp2.jmapiproxy3.cc/");
        }
    }
}
