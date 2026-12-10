// NReader modifications by TheSkyC (2026); see NOTICE.
package com.theskyc.nreader.api.source.jm;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertThrows;

import org.json.JSONObject;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28, application = android.app.Application.class)
public class JmDomainResolverTest {
    @Test
    public void acceptsImageOriginFromSettingResponse() throws Exception {
        okhttp3.HttpUrl origin = JmDomainResolver.parseImageOrigin(
            new JSONObject("{\"img_host\":\"https://images.example/\"}"));

        assertEquals("https://images.example/", origin.toString());
    }

    @Test
    public void rejectsNonHttpsOrPathBearingImageOrigins() throws Exception {
        assertThrows(JmProtocolException.class, () -> JmDomainResolver.parseImageOrigin(
            new JSONObject("{\"img_host\":\"http://images.example/\"}")));
        assertThrows(JmProtocolException.class, () -> JmDomainResolver.parseImageOrigin(
            new JSONObject("{\"img_host\":\"https://user@images.example/\"}")));
        assertThrows(JmProtocolException.class, () -> JmDomainResolver.parseImageOrigin(
            new JSONObject("{\"img_host\":\"https://images.example/media/\"}")));
        assertThrows(JmProtocolException.class, () -> JmDomainResolver.parseImageOrigin(
            new JSONObject("{\"img_host\":\"https://images.example/?route=1\"}")));
    }
}
