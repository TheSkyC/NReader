// NReader modifications by TheSkyC (2026); see NOTICE.
package com.theskyc.nreader.api.source.jm;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertThrows;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

import java.util.Collections;

import okhttp3.Cookie;
import okhttp3.HttpUrl;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28, application = android.app.Application.class)
public class JmAccountSessionTest {
    @Test public void sessionRoundTripsItsIssuingOriginAndCookie() {
        HttpUrl origin = HttpUrl.get("https://www.cdnhjk.net/");
        Cookie cookie = new Cookie.Builder().name("AVS").value("opaque-session")
            .domain(origin.host()).path("/").secure().httpOnly()
            .expiresAt(System.currentTimeMillis() + 60_000).build();
        JmAccountSession session = new JmAccountSession(origin, Collections.singletonList(cookie), 42, "reader");

        JmAccountSession restored = JmAccountSession.restore(session.serialize());

        assertEquals(origin, restored.origin());
        assertEquals(42, restored.userId());
        assertEquals("reader", restored.username());
        assertEquals("AVS", restored.cookies().get(0).name());
        assertEquals("opaque-session", restored.cookies().get(0).value());
    }

    @Test public void sessionRejectsCookiesOutsideItsIssuingHost() {
        HttpUrl origin = HttpUrl.get("https://www.cdnhjk.net/");
        Cookie cookie = new Cookie.Builder().name("AVS").value("opaque-session")
            .domain("attacker.example").path("/").expiresAt(System.currentTimeMillis() + 60_000).build();

        assertThrows(IllegalArgumentException.class,
            () -> new JmAccountSession(origin, Collections.singletonList(cookie), 42, "reader"));
    }

    @Test public void restoreRejectsUntrustedOrigin() throws Exception {
        String serialized = "{\"origin\":\"https://attacker.example/\",\"userId\":42,"
            + "\"username\":\"reader\",\"cookies\":[{\"name\":\"AVS\","
            + "\"value\":\"opaque-session\",\"expiresAt\":"
            + (System.currentTimeMillis() + 60_000) + ",\"path\":\"/\","
            + "\"hostOnly\":false,\"secure\":true,\"httpOnly\":true}]}";

        assertThrows(IllegalArgumentException.class, () -> JmAccountSession.restore(serialized));
    }
}
