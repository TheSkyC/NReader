// NReader modifications by TheSkyC (2026); see NOTICE.
package com.theskyc.nreader.api.source.jm;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

import java.util.LinkedHashMap;
import java.util.Map;

import okhttp3.Authenticator;
import okhttp3.CookieJar;
import okhttp3.HttpUrl;
import okhttp3.OkHttpClient;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28, application = android.app.Application.class)
public class JmApiTransportTest {
    @Test
    public void buildsSourceSignedRequestWithEncodedSearchParameters() {
        Map<String, String> parameters = new LinkedHashMap<>();
        parameters.put("search_query", "one piece");
        parameters.put("search_type", "0");
        parameters.put("page", "1");

        okhttp3.Request request = JmApiTransport.buildRequest(HttpUrl.get("https://api.example/"),
            JmApiEndpoint.SEARCH, parameters, 1_800_000_000L);

        assertEquals("https", request.url().scheme());
        assertEquals("api.example", request.url().host());
        assertEquals("search", request.url().encodedPath().substring(1));
        assertEquals("one piece", request.url().queryParameter("search_query"));
        assertEquals("1800000000,2.1.7", request.header("tokenparam"));
        assertEquals(JmCrypto.token(1_800_000_000L, false), request.header("token"));
        assertTrue(request.header("User-Agent").contains("Android 10"));
    }

    @Test
    public void buildsRawTemplateRequestWithTemplateTokenAndTimestampQuery() {
        Map<String, String> parameters = new LinkedHashMap<>();
        parameters.put("id", "20002");
        parameters.put("mode", "vertical");

        okhttp3.Request request = JmApiTransport.buildRequest(HttpUrl.get("https://api.example/"),
            JmApiEndpoint.TEMPLATE, parameters, 1_800_000_000L);

        assertEquals("chapter_view_template", request.url().encodedPath().substring(1));
        assertEquals("20002", request.url().queryParameter("id"));
        assertEquals("1800000000", request.url().queryParameter("v"));
        assertEquals(JmCrypto.token(1_800_000_000L, true), request.header("token"));
    }

    @Test
    public void buildsLoginPostWithFormCredentialsAndSourceToken() throws Exception {
        okhttp3.Request request = JmApiTransport.buildLoginRequest(HttpUrl.get("https://api.example/"),
            "reader", "secret", 1_800_000_000L);

        assertEquals("POST", request.method());
        assertEquals("/login", request.url().encodedPath());
        assertEquals("application/x-www-form-urlencoded", request.body().contentType().toString());
        okio.Buffer body = new okio.Buffer();
        request.body().writeTo(body);
        assertEquals("username=reader&password=secret", body.readUtf8());
        assertEquals(JmCrypto.token(1_800_000_000L, false), request.header("token"));
        assertEquals("1800000000,2.1.7", request.header("tokenparam"));
    }

    @Test
    public void buildsScopedImageRequestAndRejectsAnotherOrigin() {
        HttpUrl origin = HttpUrl.get("https://images.example/");
        okhttp3.Request request = JmApiTransport.buildImageRequest(
            HttpUrl.get("https://images.example/media/photos/20002/0001.jpg?v=3"), origin);

        assertEquals("images.example", request.url().host());
        assertEquals("com.JMComic3.app", request.header("X-Requested-With"));
        assertEquals("https://images.example/", request.header("Referer"));
        assertTrue(request.header("Accept").contains("image/"));
        assertThrows(IllegalArgumentException.class, () -> JmApiTransport.buildImageRequest(
            HttpUrl.get("https://other.example/media/photos/20002/0001.jpg"), origin));
    }

    @Test
    public void isolatesCookiesAuthenticatorsAndInheritedInterceptors() {
        OkHttpClient original = new OkHttpClient.Builder()
            .cookieJar(new CookieJar() {
                @Override public void saveFromResponse(HttpUrl url, java.util.List<okhttp3.Cookie> cookies) { }
                @Override public java.util.List<okhttp3.Cookie> loadForRequest(HttpUrl url) {
                    return java.util.Collections.emptyList();
                }
            })
            .authenticator((route, response) -> null)
            .addInterceptor(chain -> chain.proceed(chain.request()))
            .build();

        OkHttpClient isolated = JmApiTransport.isolatedClient(original);

        assertSame(CookieJar.NO_COOKIES, isolated.cookieJar());
        assertSame(Authenticator.NONE, isolated.authenticator());
        assertSame(Authenticator.NONE, isolated.proxyAuthenticator());
        assertTrue(isolated.interceptors().isEmpty());
        assertTrue(isolated.networkInterceptors().isEmpty());
        assertFalse(isolated.followRedirects());
        assertFalse(isolated.followSslRedirects());
        assertFalse(isolated.retryOnConnectionFailure());
    }

    @Test
    public void onlyAlbumAndChapterEmptyArraysMeanMissing() {
        JmApiResult missingAlbum = JmApiTransport.decodeEnvelope(
            "{\"code\":200,\"data\":[]}", JmApiEndpoint.ALBUM, 1L);
        JmApiResult missingChapter = JmApiTransport.decodeEnvelope(
            "{\"code\":200,\"data\":[]}", JmApiEndpoint.CHAPTER, 1L);

        assertTrue(missingAlbum.isMissing());
        assertTrue(missingChapter.isMissing());
        assertThrows(JmProtocolException.class, () -> JmApiTransport.decodeEnvelope(
            "{\"code\":200,\"data\":[]}", JmApiEndpoint.CATALOGUE, 1L));
        assertThrows(IllegalStateException.class, missingAlbum::data);
    }
}
