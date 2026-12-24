// NReader modifications by TheSkyC (2026); see NOTICE.
package com.theskyc.nreader.settings;

import static org.junit.Assert.*;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.atomic.AtomicInteger;

import okhttp3.OkHttpClient;
import okhttp3.Protocol;
import okhttp3.Response;
import okhttp3.ResponseBody;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28)
public class ApiVersionCheckTest {
    private static final String VALID = "{\"openapi\":\"3.1.0\",\"info\":{\"title\":\"API\","
        + "\"version\":\"2.0.0+fixture\"},\"paths\":{}}";

    private static String parse(String value) throws IOException {
        return ApiVersionCheck.readVersion(new ByteArrayInputStream(value.getBytes(StandardCharsets.UTF_8)));
    }

    @Test public void readsVersionOnlyFromValidDocument() throws Exception {
        assertEquals("2.0.0+fixture", parse(VALID));
        for (String invalid : new String[] {
            VALID.replace("\"version\":\"2.0.0+fixture\"", "\"title2\":\"x\""),
            VALID.replace("\"title\":\"API\",", ""),
            VALID.replace("\"title\":\"API\"", "\"title\":42"),
            VALID.replace("\"title\":\"API\"", "\"title\":\"  \""),
            VALID.replace("\"title\":\"API\"", "\"title\":\"A\",\"title\":\"B\""),
            VALID.replace("2.0.0+fixture", "bad version"),
            VALID.replace("\"paths\":{}", "\"paths\":[]"),
            VALID.replace("\"openapi\":\"3.1.0\"", "\"openapi\":\"2.0\""),
            VALID.replace("\"version\":\"2.0.0+fixture\"", "\"version\":\"x\",\"version\":\"y\""),
            VALID + "{}", VALID.substring(0, VALID.length() - 1)
        }) {
            assertThrows(ApiVersionCheck.InvalidDocumentException.class, () -> parse(invalid));
        }
    }

    @Test public void rejectsOversizedDocument() {
        assertThrows(ApiVersionCheck.InvalidDocumentException.class, () -> parse(" ".repeat(4 * 1024 * 1024 + 1)));
    }

    @Test public void fixedRequestHasNoCredentialsAndHttpFailureIsNotSuccess() throws Exception {
        AtomicInteger requests = new AtomicInteger();
        OkHttpClient client = new OkHttpClient.Builder().followRedirects(false).addInterceptor(chain -> {
            requests.incrementAndGet();
            assertEquals(ApiVersionCheck.SOURCE, chain.request().url().toString());
            assertNull(chain.request().header("Authorization"));
            assertNull(chain.request().header("Cookie"));
            return new Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1)
                .code(302).message("Redirect").header("Location", "https://example.com/")
                .body(ResponseBody.create(null, "")).build();
        }).build();
        ApiVersionCheck check = new ApiVersionCheck(client);
        assertThrows(IOException.class, () -> check.execute(check.newCall()));
        assertEquals(1, requests.get());
    }

    @Test public void canceledCallDoesNotProduceVersion() {
        ApiVersionCheck check = new ApiVersionCheck();
        okhttp3.Call call = check.newCall();
        call.cancel();
        assertThrows(IOException.class, () -> check.execute(call));
    }
}
