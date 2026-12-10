// NReader modifications by TheSkyC (2026); see NOTICE.
package com.theskyc.nreader.api.source.jm;

import android.os.CancellationSignal;

import androidx.annotation.NonNull;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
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
import com.theskyc.nreader.api.source.PageReference;

/** Isolated, bounded transport for the anonymous JM API. Call from a worker thread. */
final class JmApiTransport {
    private static final int MAX_RESPONSE_BYTES = 4 * 1024 * 1024;
    private static final long MAX_IMAGE_BYTES = 50L * 1024 * 1024;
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

    long downloadPage(@NonNull JmChapterAccessPlan plan, @NonNull PageReference page,
                      @NonNull Path destination, long maxBytes,
                      @NonNull CancellationSignal cancellationSignal) throws IOException {
        Objects.requireNonNull(plan, "plan");
        Objects.requireNonNull(page, "page");
        Objects.requireNonNull(destination, "destination");
        Objects.requireNonNull(cancellationSignal, "cancellationSignal");
        if (maxBytes < 1 || maxBytes > MAX_IMAGE_BYTES) throw new IllegalArgumentException("Invalid JM image size limit");
        HttpUrl imageUrl = plan.imageUrl(page);
        if (!imageUrl.isHttps() || !imageUrl.host().equals(plan.imageOrigin().host())
            || imageUrl.port() != plan.imageOrigin().port()) throw new IOException("JM image URL is not trusted");
        Request request = buildImageRequest(imageUrl, plan.imageOrigin());
        acquireRequestGate(cancellationSignal);
        try {
            Path parent = destination.toAbsolutePath().getParent();
            if (parent == null) throw new IOException("JM image destination is invalid");
            Files.createDirectories(parent);
            Path source = Files.createTempFile(parent, "nreader-jm-source-", ".part");
            Files.delete(source);
            try {
                long transferred = executeImage(request, source, maxBytes, cancellationSignal);
                JmPageImageProcessor.process(source, destination, plan, page, maxBytes, cancellationSignal);
                return transferred;
            } finally {
                Files.deleteIfExists(source);
            }
        } finally {
            requestGate.release();
        }
    }

    static Request buildImageRequest(HttpUrl imageUrl, HttpUrl imageOrigin) {
        if (!imageUrl.isHttps() || !imageOrigin.isHttps() || !imageUrl.host().equals(imageOrigin.host())
            || imageUrl.port() != imageOrigin.port()) throw new IllegalArgumentException("JM image URL is not trusted");
        return new Request.Builder().url(imageUrl).get()
            .header("User-Agent", USER_AGENT)
            .header("Accept", "image/webp,image/*;q=0.9,*/*;q=0.8")
            .header("X-Requested-With", "com.JMComic3.app")
            .header("Referer", imageOrigin.toString())
            .build();
    }

    private long executeImage(Request request, Path destination, long maxBytes,
                              CancellationSignal cancellationSignal) throws IOException {
        Path parent = destination.toAbsolutePath().getParent();
        if (parent == null) throw new IOException("JM image destination is invalid");
        Files.createDirectories(parent);
        Path temporary = Files.createTempFile(parent, "nreader-jm-", ".part");
        Call call = client.newCall(request);
        try {
            cancellationSignal.setOnCancelListener(call::cancel);
            try (Response response = call.execute()) {
                if (cancellationSignal.isCanceled()) throw new IOException("JM request was cancelled");
                if (response.code() != 200) throw new JmHttpStatusException(response.code());
                ResponseBody body = response.body();
                if (body == null) throw new IOException("JM response body is missing");
                long expectedLength = body.contentLength();
                if (expectedLength > maxBytes) throw new IOException("JM image exceeds its size limit");
                long received = 0;
                byte[] prefix = new byte[12];
                int prefixLength = 0;
                try (InputStream input = body.byteStream(); java.io.OutputStream output = Files.newOutputStream(temporary)) {
                    byte[] buffer = new byte[64 * 1024];
                    while (true) {
                        if (cancellationSignal.isCanceled()) throw new IOException("JM request was cancelled");
                        int count = input.read(buffer);
                        if (count < 0) break;
                        received = Math.addExact(received, count);
                        if (received > maxBytes) throw new IOException("JM image exceeds its size limit");
                        int copyCount = Math.min(count, prefix.length - prefixLength);
                        if (copyCount > 0) {
                            System.arraycopy(buffer, 0, prefix, prefixLength, copyCount);
                            prefixLength += copyCount;
                        }
                        output.write(buffer, 0, count);
                    }
                }
                if (received == 0 || expectedLength >= 0 && received != expectedLength || !isSupportedImage(prefix, prefixLength)) {
                    throw new IOException("JM image response is invalid");
                }
                try {
                    Files.move(temporary, destination, StandardCopyOption.ATOMIC_MOVE);
                } catch (java.nio.file.AtomicMoveNotSupportedException ignored) {
                    Files.move(temporary, destination);
                }
                return received;
            }
        } finally {
            cancellationSignal.setOnCancelListener(null);
            Files.deleteIfExists(temporary);
        }
    }

    private static boolean isSupportedImage(byte[] bytes, int length) {
        boolean gif = length >= 6 && (new String(bytes, 0, 6, java.nio.charset.StandardCharsets.US_ASCII).equals("GIF87a")
            || new String(bytes, 0, 6, java.nio.charset.StandardCharsets.US_ASCII).equals("GIF89a"));
        boolean png = length >= 8 && bytes[0] == (byte) 137 && bytes[1] == 80 && bytes[2] == 78 && bytes[3] == 71
            && bytes[4] == 13 && bytes[5] == 10 && bytes[6] == 26 && bytes[7] == 10;
        boolean jpeg = length >= 3 && bytes[0] == (byte) 255 && bytes[1] == (byte) 216 && bytes[2] == (byte) 255;
        boolean webp = length >= 12 && new String(bytes, 0, 4, java.nio.charset.StandardCharsets.US_ASCII).equals("RIFF")
            && new String(bytes, 8, 4, java.nio.charset.StandardCharsets.US_ASCII).equals("WEBP");
        return gif || png || jpeg || webp;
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
