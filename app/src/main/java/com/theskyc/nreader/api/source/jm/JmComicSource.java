// NReader modifications by TheSkyC (2026); see NOTICE.
package com.theskyc.nreader.api.source.jm;

import android.os.CancellationSignal;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.io.IOException;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;

import okhttp3.OkHttpClient;
import okhttp3.HttpUrl;

/** Public browse, search and work-detail operations for the bundled JM provider. */
public final class JmComicSource {
    private final JmApiAccess api;

    JmComicSource(@NonNull JmApiAccess api) {
        this.api = Objects.requireNonNull(api, "api");
    }

    @NonNull
    public static JmComicSource create(@NonNull OkHttpClient baseClient) {
        return create(baseClient, null);
    }

    @NonNull
    public static JmComicSource create(@NonNull OkHttpClient baseClient, @Nullable JmAccountSession session) {
        JmApiTransport transport = new JmApiTransport(baseClient, JmDomainResolver.trustedApiOrigins(), session);
        JmDomainResolver resolver = new JmDomainResolver(transport,
            () -> System.currentTimeMillis() / 1000L, session);
        return new JmComicSource(resolver);
    }

    @NonNull
    public JmAccountSession login(@NonNull String username, @NonNull String password,
                                  @NonNull CancellationSignal cancellationSignal) throws IOException {
        return api.login(username, password, cancellationSignal);
    }

    @NonNull
    public JmCataloguePage browse(@NonNull JmBrowseMode mode, int page,
                                  @NonNull CancellationSignal cancellationSignal) throws IOException {
        if (page < 1 || page > 100_000) throw new IllegalArgumentException("Invalid JM page number");
        Objects.requireNonNull(mode, "mode");
        Map<String, String> parameters = new LinkedHashMap<>();
        parameters.put("page", Integer.toString(page));
        parameters.put("c", "0");
        parameters.put("o", mode.order);
        JmApiResult result = api.get(JmApiEndpoint.CATALOGUE, parameters, cancellationSignal);
        return JmCatalogueDecoder.decode(result.data(), page, api.imageOrigin(cancellationSignal));
    }

    @NonNull
    public JmCataloguePage search(@NonNull String query, int page,
                                  @NonNull CancellationSignal cancellationSignal) throws IOException {
        Objects.requireNonNull(query, "query");
        String normalized = query.trim();
        if (normalized.isEmpty() || normalized.length() > 256 || containsControl(normalized)) {
            throw new IllegalArgumentException("Invalid JM search query");
        }
        if (page < 1 || page > 100_000) throw new IllegalArgumentException("Invalid JM page number");
        Map<String, String> parameters = new LinkedHashMap<>();
        parameters.put("search_query", normalized);
        parameters.put("search_type", "0");
        parameters.put("o", "mr");
        parameters.put("page", Integer.toString(page));
        JmApiResult result = api.get(JmApiEndpoint.SEARCH, parameters, cancellationSignal);
        return JmCatalogueDecoder.decode(result.data(), page, api.imageOrigin(cancellationSignal));
    }

    @Nullable
    public JmAlbumDetail detail(@NonNull String nativeWorkId,
                                @NonNull CancellationSignal cancellationSignal) throws IOException {
        String id = JmAlbumDecoder.validatedId(Objects.requireNonNull(nativeWorkId, "nativeWorkId"));
        JmApiResult result = api.get(JmApiEndpoint.ALBUM,
            java.util.Collections.singletonMap("id", id), cancellationSignal);
        return result.isMissing() ? null : JmAlbumDecoder.decode(result.data(), id);
    }

    @NonNull
    public JmChapterManifest pages(@NonNull String nativeWorkId, @NonNull String nativePhotoId,
                                   @NonNull CancellationSignal cancellationSignal) throws IOException {
        return pagePlan(nativeWorkId, nativePhotoId, cancellationSignal).manifest();
    }

    @NonNull
    public JmChapterAccessPlan pagePlan(@NonNull String nativeWorkId, @NonNull String nativePhotoId,
                                        @NonNull CancellationSignal cancellationSignal) throws IOException {
        String workId = JmAlbumDecoder.validatedId(Objects.requireNonNull(nativeWorkId, "nativeWorkId"));
        String photoId = JmAlbumDecoder.validatedId(Objects.requireNonNull(nativePhotoId, "nativePhotoId"));
        Map<String, String> parameters = new LinkedHashMap<>();
        parameters.put("id", photoId);
        parameters.put("mode", "vertical");
        parameters.put("page", "0");
        parameters.put("app_img_shunt", "1");
        parameters.put("express", "off");
        String html = api.template(parameters, cancellationSignal);
        return JmChapterTemplateParser.parse(html, workId, photoId);
    }

    public long downloadPage(@NonNull JmChapterAccessPlan plan, int oneBasedOrdinal,
                             @NonNull Path destination, long maxBytes,
                             @NonNull CancellationSignal cancellationSignal) throws IOException {
        if (oneBasedOrdinal < 1 || oneBasedOrdinal > plan.manifest().pages().pages().size()) {
            throw new IllegalArgumentException("Invalid JM page ordinal");
        }
        return api.downloadPage(plan, plan.manifest().pages().pages().get(oneBasedOrdinal - 1),
            destination, maxBytes, cancellationSignal);
    }

    @NonNull
    public HttpUrl imageOrigin(@NonNull CancellationSignal cancellationSignal) throws IOException {
        return api.imageOrigin(cancellationSignal);
    }

    @NonNull
    public android.net.Uri coverUri(@NonNull String nativeWorkId,
                                    @NonNull CancellationSignal cancellationSignal) throws IOException {
        return JmCatalogueDecoder.coverUri(nativeWorkId, imageOrigin(cancellationSignal));
    }

    private static boolean containsControl(String value) {
        for (int index = 0; index < value.length(); index++) {
            if (Character.isISOControl(value.charAt(index))) return true;
        }
        return false;
    }
}
