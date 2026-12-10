// NReader modifications by TheSkyC (2026); see NOTICE.
package com.theskyc.nreader.api.source.jm;

import android.os.CancellationSignal;

import androidx.annotation.NonNull;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.charset.CodingErrorAction;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;

import okhttp3.Authenticator;
import okhttp3.Call;
import okhttp3.CookieJar;
import okhttp3.HttpUrl;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.Response;
import okhttp3.ResponseBody;

/** Isolated, bounded transport for the anonymous JM API. Call from a worker thread. */
final class JmApiTransport {
    private static final int MAX_RESPONSE_BYTES = 4 * 1024 * 1024;
    private static final String API_VERSION = "2.1.7";
    private static final String USER_AGENT = "Mozilla/5.0 (Linux; Android 10; K; wv) AppleWebKit/537.36 "
        + "(KHTML, like Gecko) Version/4.0 Chrome/130.0.0.0 Mobile Safari/537.36";

    private final OkHttpClient client;
    private final Set<String> trustedOrigins;
    private final Semaphore requestGate = new Semaphore(1, true);

    JmApiTransport(@NonNull OkHttpClient baseClient, @NonNull Set<HttpUrl> trustedOrigins) {
        Objects.requireNonNull(baseClient, "baseClient");
        Objects.requireNonNull(trustedOrigins, "trustedOrigins");
        if (trustedOrigins.isEmpty()) throw new IllegalArgumentException("At least one JM API origin is required");
        Set<String> origins = new LinkedHashSet<>();
        for (HttpUrl origin : trustedOrigins) origins.add(requireOrigin(origin));
        this.trustedOrigins = Collections.unmodifiableSet(origins);
        client = isolatedClient(baseClient);
    }

    static OkHttpClient isolatedClient(OkHttpClient baseClient) {
        OkHttpClient.Builder builder = baseClient.newBuilder()
            .cookieJar(CookieJar.NO_COOKIES)
            .authenticator(Authenticator.NONE)
            .proxyAuthenticator(Authenticator.NONE)
            .retryOnConnectionFailure(false)
            .followRedirects(false)
            .followSslRedirects(false);
        builder.interceptors().clear();
        builder.networkInterceptors().clear();
        return builder.build();
    }

    @NonNull
    JmApiResult get(@NonNull HttpUrl origin, @NonNull JmApiEndpoint endpoint,
                    @NonNull Map<String, String> parameters, long timestampSeconds,
                    @NonNull CancellationSignal cancellationSignal) throws IOException {
        String originKey = requireOrigin(origin);
        if (!trustedOrigins.contains(originKey)) throw new IOException("JM API origin is not trusted");
        Objects.requireNonNull(endpoint, "endpoint");
        Objects.requireNonNull(parameters, "parameters");
        Objects.requireNonNull(cancellationSignal, "cancellationSignal");
        if (timestampSeconds <= 0) throw new IllegalArgumentException("Invalid JM request timestamp");

        Request request = buildRequest(origin, endpoint, parameters, timestampSeconds);
        acquireRequestGate(cancellationSignal);
        try {
            return execute(request, endpoint, timestampSeconds, cancellationSignal);
        } finally {
            requestGate.release();
        }
    }

    @NonNull
    String getTemplate(@NonNull HttpUrl origin, @NonNull Map<String, String> parameters,
                       long timestampSeconds, @NonNull CancellationSignal cancellationSignal) throws IOException {
        String originKey = requireOrigin(origin);
        if (!trustedOrigins.contains(originKey)) throw new IOException("JM API origin is not trusted");
        Objects.requireNonNull(parameters, "parameters");
        Objects.requireNonNull(cancellationSignal, "cancellationSignal");
        if (timestampSeconds <= 0) throw new IllegalArgumentException("Invalid JM request timestamp");
        Request request = buildRequest(origin, JmApiEndpoint.TEMPLATE, parameters, timestampSeconds);
        acquireRequestGate(cancellationSignal);
        try {
            return executeText(request, cancellationSignal);
        } finally {
            requestGate.release();
        }
    }

    private JmApiResult execute(Request request, JmApiEndpoint endpoint, long timestampSeconds,
                               CancellationSignal cancellationSignal) throws IOException {
        return decodeEnvelope(executeText(request, cancellationSignal), endpoint, timestampSeconds);
    }

    private String executeText(Request request, CancellationSignal cancellationSignal) throws IOException {
        Call call = client.newCall(request);
        cancellationSignal.setOnCancelListener(call::cancel);
        try (Response response = call.execute()) {
            if (cancellationSignal.isCanceled()) throw new IOException("JM request was cancelled");
            if (response.code() != 200) throw new JmHttpStatusException(response.code());
            ResponseBody body = response.body();
            if (body == null) throw new IOException("JM response body is missing");
            return readBounded(body, cancellationSignal);
        } finally {
            cancellationSignal.setOnCancelListener(null);
        }
    }

    private void acquireRequestGate(CancellationSignal cancellationSignal) throws IOException {
        try {
            while (!requestGate.tryAcquire(100, TimeUnit.MILLISECONDS)) {
                if (cancellationSignal.isCanceled()) throw new IOException("JM request was cancelled");
            }
        } catch (InterruptedException error) {
            Thread.currentThread().interrupt();
            throw new IOException("JM request was interrupted", error);
        }
        if (cancellationSignal.isCanceled()) {
            requestGate.release();
            throw new IOException("JM request was cancelled");
        }
    }

    static Request buildRequest(HttpUrl origin, JmApiEndpoint endpoint, Map<String, String> parameters,
                                long timestampSeconds) {
        HttpUrl.Builder url = origin.newBuilder().addPathSegments(endpoint.path);
        for (Map.Entry<String, String> parameter : parameters.entrySet()) {
            if (parameter.getKey() == null || parameter.getValue() == null) {
                throw new IllegalArgumentException("JM query parameters must not be null");
            }
            url.addQueryParameter(parameter.getKey(), parameter.getValue());
        }
        if (endpoint == JmApiEndpoint.TEMPLATE) url.addQueryParameter("v", Long.toString(timestampSeconds));
        return new Request.Builder().url(url.build()).get()
            .header("User-Agent", USER_AGENT)
            .header("Accept", "*/*")
            .header("token", JmCrypto.token(timestampSeconds, endpoint.templateToken))
            .header("tokenparam", timestampSeconds + "," + API_VERSION)
            .build();
    }

    static JmApiResult decodeEnvelope(String responseText, JmApiEndpoint endpoint,
                                      long timestampSeconds) {
        final JSONObject envelope;
        try {
            envelope = new JSONObject(responseText);
        } catch (Exception ignored) {
            throw new JmProtocolException("JM response envelope is malformed");
        }
        Object code = envelope.opt("code");
        if (!(code instanceof Number) || ((Number) code).longValue() != 200L) {
            throw new JmProtocolException("JM rejected the API request");
        }
        Object data = envelope.opt("data");
        if (data instanceof JSONArray && ((JSONArray) data).length() == 0
            && (endpoint == JmApiEndpoint.ALBUM || endpoint == JmApiEndpoint.CHAPTER)) {
            return JmApiResult.missing();
        }
        if (!(data instanceof String)) throw new JmProtocolException("JM response payload is malformed");
        return JmApiResult.present(JmCrypto.decryptObject((String) data, timestampSeconds));
    }

    private static String readBounded(ResponseBody body, CancellationSignal cancellationSignal) throws IOException {
        if (body.contentLength() > MAX_RESPONSE_BYTES) throw new IOException("JM response exceeds its size limit");
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (java.io.InputStream input = body.byteStream()) {
            byte[] buffer = new byte[8192];
            while (true) {
                if (cancellationSignal.isCanceled()) throw new IOException("JM request was cancelled");
                int read = input.read(buffer);
                if (read < 0) break;
                if ((long) bytes.size() + read > MAX_RESPONSE_BYTES) {
                    throw new IOException("JM response exceeds its size limit");
                }
                bytes.write(buffer, 0, read);
            }
        }
        try {
            return java.nio.charset.StandardCharsets.UTF_8.newDecoder()
                .onMalformedInput(CodingErrorAction.REPORT)
                .onUnmappableCharacter(CodingErrorAction.REPORT)
                .decode(ByteBuffer.wrap(bytes.toByteArray())).toString();
        } catch (java.nio.charset.CharacterCodingException ignored) {
            throw new JmProtocolException("JM response is not valid UTF-8");
        }
    }

    private static String requireOrigin(HttpUrl url) {
        Objects.requireNonNull(url, "origin");
        if (!url.isHttps() || !url.encodedPath().equals("/") || url.query() != null || url.fragment() != null
            || !url.username().isEmpty() || !url.password().isEmpty()) {
            throw new IllegalArgumentException("JM origins must be HTTPS origins without credentials or paths");
        }
        return url.scheme() + "://" + url.host() + ":" + url.port();
    }
}
