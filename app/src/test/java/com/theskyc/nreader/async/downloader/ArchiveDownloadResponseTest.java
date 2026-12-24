// NReader modifications by TheSkyC (2026); see NOTICE.
package com.theskyc.nreader.async.downloader;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertThrows;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28)
public class ArchiveDownloadResponseTest {
    private static final long NOW = 1700000000L;
    private static final String SIGNED = "https://archive.example/file?token=secret";

    private static ArchiveDownloadResponse parse(String json) throws IOException {
        return ArchiveDownloadResponse.read(new ByteArrayInputStream(json.getBytes(StandardCharsets.UTF_8)), NOW);
    }

    private static String response(String url, String expiry) {
        return "{\"url\":\"" + url + "\",\"expires_at\":" + expiry + "}";
    }

    private static void rejects(String json) {
        IOException error = assertThrows(IOException.class, () -> parse(json));
        assertEquals("Invalid archive download response", error.getMessage());
        assertNull(error.getCause());
    }

    @Test public void acceptsDocumentedFieldsAndKeepsExpiryInSeconds() throws Exception {
        ArchiveDownloadResponse result = parse(response(SIGNED, "1700000060"));
        assertEquals(SIGNED, result.url.toString());
        assertEquals(NOW + 60, result.expiresAtSeconds);
    }

    @Test public void rejectsInvalidOrAmbiguousFieldsWithoutExposingUrl() {
        rejects("{}");
        rejects("{\"url\":\"" + SIGNED + "\",\"url\":\"" + SIGNED + "\",\"expires_at\":1700000060}");
        rejects("{\"url\":\"" + SIGNED + "\",\"expires_at\":1700000060,\"expires_at\":1700000061}");
        rejects(response(SIGNED, "\"1700000060\""));
        rejects(response(SIGNED, "1.7e9"));
        rejects(response(SIGNED, "9223372036854775808"));
        rejects(response(SIGNED, "1700000000"));
        rejects(response(SIGNED, "1700604801"));
        rejects(response(SIGNED, "1700000060") + "{}");
        rejects(response(SIGNED, "1700000060").replace("}", ",\"extra\":\"" + "x".repeat(16384) + "\"}"));
    }

    @Test public void rejectsInsecureUrlsBeforeAnyTransport() {
        rejects(response("http://archive.example/file", "1700000060"));
        rejects(response("https://user:password@archive.example/file", "1700000060"));
        rejects(response("https://archive.example:8443/file", "1700000060"));
        rejects(response("https://archive.example/file#fragment", "1700000060"));
        rejects(response("not a url", "1700000060"));
    }

    @Test public void rejectsMalformedUtf8AndSanitizesInputFailures() {
        IOException malformed = assertThrows(IOException.class, () -> ArchiveDownloadResponse.read(
            new ByteArrayInputStream(new byte[]{(byte) 0xc3, 0x28}), NOW));
        assertEquals("Invalid archive download response", malformed.getMessage());
        assertNull(malformed.getCause());
        IOException readFailure = assertThrows(IOException.class, () -> ArchiveDownloadResponse.read(
            new java.io.InputStream() {
                @Override public int read() throws IOException { throw new IOException(SIGNED); }
            }, NOW));
        assertEquals("Invalid archive download response", readFailure.getMessage());
        assertNull(readFailure.getCause());
    }
}
