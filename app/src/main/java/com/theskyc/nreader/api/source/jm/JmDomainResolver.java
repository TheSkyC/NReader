// NReader modifications by TheSkyC (2026); see NOTICE.
package com.theskyc.nreader.api.source.jm;

import android.os.CancellationSignal;

import androidx.annotation.NonNull;

import org.json.JSONObject;

import java.net.URI;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.LongSupplier;
import java.nio.file.Path;

import com.theskyc.nreader.api.source.PageReference;
import okhttp3.HttpUrl;

/** Resolves provider API mirrors and the separately advertised image origin. */
final class JmDomainResolver implements JmApiAccess {
    private static final List<String> API_SEEDS = Arrays.asList(
        "https://www.cdnhjk.net/",
        "https://www.cdnutc.cc/",
        "https://www.cdngwc.net/",
        "https://www.cdngwc.cc/",
        "https://www.cdngwc.club/"
    );
    private final JmApiTransport transport;
    private final LongSupplier clockSeconds;
    private final List<HttpUrl> apiOrigins;
    private final boolean sessionPinned;
    private volatile HttpUrl activeApiOrigin;
    private volatile HttpUrl imageOrigin;

    JmDomainResolver(@NonNull JmApiTransport transport, @NonNull LongSupplier clockSeconds) {
        this(transport, clockSeconds, null);
    }

    JmDomainResolver(@NonNull JmApiTransport transport, @NonNull LongSupplier clockSeconds,
                     @androidx.annotation.Nullable JmAccountSession session) {
        this.transport = transport;
        this.clockSeconds = clockSeconds;
        apiOrigins = Collections.unmodifiableList(API_SEEDS.stream().map(HttpUrl::get).distinct()
            .collect(java.util.stream.Collectors.toList()));
        if (session != null && !apiOrigins.contains(session.origin()))
            throw new IllegalArgumentException("JM account session origin is not trusted");
        sessionPinned = session != null;
        activeApiOrigin = session == null ? apiOrigins.get(0) : session.origin();
    }

    @Override
    @NonNull
    public synchronized JmAccountSession login(@NonNull String username, @NonNull String password,
                                                @NonNull CancellationSignal cancellationSignal)
        throws java.io.IOException {
        java.io.IOException lastFailure = null;
        HttpUrl preferred = activeApiOrigin;
        for (int attempt = 0; attempt < apiOrigins.size(); attempt++) {
            HttpUrl candidate = apiOrigins.get((apiOrigins.indexOf(preferred) + attempt) % apiOrigins.size());
            if (cancellationSignal.isCanceled()) throw new java.io.IOException("JM login was cancelled");
            try {
                JmAccountSession session = transport.login(candidate, username, password,
                    clockSeconds.getAsLong(), cancellationSignal);
                activeApiOrigin = candidate;
                return session;
            } catch (JmHttpStatusException error) {
                lastFailure = error;
                if (error.statusCode() < 500 && error.statusCode() != 408) throw error;
            } catch (java.io.IOException error) {
                lastFailure = error;
            }
        }
        throw lastFailure == null ? new java.io.IOException("No JM API origin is available") : lastFailure;
    }

    static Set<HttpUrl> trustedApiOrigins() {
        Set<HttpUrl> result = new LinkedHashSet<>();
        for (String seed : API_SEEDS) result.add(HttpUrl.get(seed));
        return Collections.unmodifiableSet(result);
    }

    @NonNull
    @Override
    public synchronized HttpUrl imageOrigin(@NonNull CancellationSignal cancellationSignal) throws java.io.IOException {
        if (imageOrigin != null) return imageOrigin;
        JmApiResult settings = get(JmApiEndpoint.SETTING, settingParameters(), cancellationSignal);
        imageOrigin = parseImageOrigin(settings.data());
        return imageOrigin;
    }

    synchronized HttpUrl refreshImageOrigin(@NonNull CancellationSignal cancellationSignal) throws java.io.IOException {
        JmApiResult settings = get(JmApiEndpoint.SETTING, settingParameters(), cancellationSignal);
        imageOrigin = parseImageOrigin(settings.data());
        return imageOrigin;
    }

    @Override
    @NonNull
    public JmApiResult get(@NonNull JmApiEndpoint endpoint, @NonNull Map<String, String> parameters,
                    @NonNull CancellationSignal cancellationSignal) throws java.io.IOException {
        java.io.IOException lastFailure = null;
        HttpUrl preferred = activeApiOrigin;
        int attempts = sessionPinned ? 1 : apiOrigins.size();
        for (int attempt = 0; attempt < attempts; attempt++) {
            HttpUrl candidate = apiOrigins.get((apiOrigins.indexOf(preferred) + attempt) % apiOrigins.size());
            if (cancellationSignal.isCanceled()) throw new java.io.IOException("JM request was cancelled");
            try {
                JmApiResult result = transport.get(candidate, endpoint, parameters, clockSeconds.getAsLong(), cancellationSignal);
                activeApiOrigin = candidate;
                return result;
            } catch (JmHttpStatusException error) {
                lastFailure = error;
                if (error.statusCode() < 500 && error.statusCode() != 408) throw error;
            } catch (java.io.IOException error) {
                lastFailure = error;
            }
        }
        throw lastFailure == null ? new java.io.IOException("No JM API origin is available") : lastFailure;
    }

    @NonNull
    @Override
    public synchronized String template(@NonNull Map<String, String> parameters,
                                        @NonNull CancellationSignal cancellationSignal) throws java.io.IOException {
        java.io.IOException lastFailure = null;
        HttpUrl preferred = activeApiOrigin;
        int attempts = sessionPinned ? 1 : apiOrigins.size();
        for (int attempt = 0; attempt < attempts; attempt++) {
            HttpUrl candidate = apiOrigins.get((apiOrigins.indexOf(preferred) + attempt) % apiOrigins.size());
            if (cancellationSignal.isCanceled()) throw new java.io.IOException("JM request was cancelled");
            try {
                String response = transport.getTemplate(candidate, parameters, clockSeconds.getAsLong(), cancellationSignal);
                activeApiOrigin = candidate;
                return response;
            } catch (JmHttpStatusException error) {
                lastFailure = error;
                if (error.statusCode() < 500 && error.statusCode() != 408) throw error;
            } catch (java.io.IOException error) {
                lastFailure = error;
            }
        }
        throw lastFailure == null ? new java.io.IOException("No JM API origin is available") : lastFailure;
    }

    @Override
    public long downloadPage(@NonNull JmChapterAccessPlan plan, @NonNull PageReference page,
                             @NonNull Path destination, long maxBytes,
                             @NonNull CancellationSignal cancellationSignal) throws java.io.IOException {
        return transport.downloadPage(plan, page, destination, maxBytes, cancellationSignal);
    }

    static HttpUrl parseImageOrigin(JSONObject settings) {
        Object value = settings.opt("img_host");
        if (!(value instanceof String)) throw new JmProtocolException("JM image origin is missing");
        String raw = ((String) value).trim();
        URI uri;
        try {
            uri = new URI(raw);
        } catch (Exception ignored) {
            throw new JmProtocolException("JM image origin is malformed");
        }
        if (!"https".equals(uri.getScheme()) || uri.getHost() == null || uri.getRawUserInfo() != null
            || uri.getPort() != -1 && uri.getPort() != 443 || uri.getRawPath() != null
            && !uri.getRawPath().isEmpty() && !"/".equals(uri.getRawPath())
            || uri.getRawQuery() != null || uri.getRawFragment() != null) {
            throw new JmProtocolException("JM image origin is not a trusted HTTPS origin");
        }
        HttpUrl result = HttpUrl.parse(raw.endsWith("/") ? raw : raw + "/");
        if (result == null || !result.isHttps() || !result.encodedPath().equals("/")
            || !result.username().isEmpty() || !result.password().isEmpty()) {
            throw new JmProtocolException("JM image origin is invalid");
        }
        return result;
    }

    private static Map<String, String> settingParameters() {
        Map<String, String> parameters = new LinkedHashMap<>();
        parameters.put("app_img_shunt", "1");
        parameters.put("express", "");
        return parameters;
    }
}
