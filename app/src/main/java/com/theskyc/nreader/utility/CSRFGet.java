package com.theskyc.nreader.utility;

import androidx.annotation.Nullable;

import com.theskyc.nreader.settings.Global;

import java.io.IOException;

import okhttp3.Request;
import okhttp3.ResponseBody;
import okio.BufferedSource;

public class CSRFGet extends Thread {
    private static final long MAX_RESPONSE_BYTES = 64L * 1024L;
    @Nullable
    private final Response response;
    private final String url;

    public CSRFGet(@Nullable Response response, String url) {
        this.response = response;
        this.url = url;
    }

    @Override
    public void run() {
        try {
            assert Global.getClient() != null;
            try (okhttp3.Response response = Global.getClient().newCall(new Request.Builder().url(url).build()).execute())
            {
                if (!response.isSuccessful()) throw new IOException("CSRF request failed: HTTP " + response.code());
                String token = readTokenResponse(response.body());
                token = token.substring(token.lastIndexOf("csrf_token"));
                token = token.substring(token.indexOf('"') + 1);
                token = token.substring(0, token.indexOf('"'));
                if (this.response != null) this.response.onResponse(token);
            }
        } catch (Exception e) {
            if (response != null) response.onError(e);
        }
    }

    static String readTokenResponse(ResponseBody body) throws IOException {
        if (body == null || body.contentLength() > MAX_RESPONSE_BYTES)
            throw new IOException("CSRF response exceeds the supported size limit");
        BufferedSource source = body.source();
        if (source.request(MAX_RESPONSE_BYTES + 1))
            throw new IOException("CSRF response exceeds the supported size limit");
        return source.readUtf8();
    }

    public interface Response {
        void onResponse(String token) throws IOException;

        default void onError(Exception e) {
            LogUtility.e("Error in response", e);
        }
    }
}
