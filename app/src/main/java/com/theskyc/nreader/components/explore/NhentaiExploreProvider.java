// NReader modifications by TheSkyC (2026); see NOTICE.
package com.theskyc.nreader.components.explore;

import android.content.Context;
import android.os.CancellationSignal;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.theskyc.nreader.api.InspectorV3;
import com.theskyc.nreader.api.components.GenericGallery;
import com.theskyc.nreader.api.source.SourceId;
import com.theskyc.nreader.api.source.SourcePage;
import com.theskyc.nreader.api.source.SourceWorkSummary;
import com.theskyc.nreader.settings.Global;

import java.io.IOException;
import java.util.Collections;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;

/** Adapts NH's native cache-aware feed pipeline to the shared Explore host. */
public final class NhentaiExploreProvider implements SourceExploreProvider {
    private static final ExecutorService REQUESTS = Executors.newCachedThreadPool();
    private static final int MAX_PAGE = 500;

    private final Context context;
    private final AtomicInteger generation = new AtomicInteger();
    @Nullable private volatile InspectorV3 activeRequest;

    public NhentaiExploreProvider(@NonNull Context context) {
        this.context = Objects.requireNonNull(context, "context").getApplicationContext();
    }

    @NonNull @Override public SourceId sourceId() { return SourceId.NHENTAI; }
    @NonNull @Override public List<SourceExploreSection> sections() { return Collections.emptyList(); }
    @NonNull @Override public String firstPageToken() { return "1"; }
    @Override public boolean usesNativeRefresh() { return true; }

    @Override
    public void cancelRequests() {
        generation.incrementAndGet();
        InspectorV3 request = activeRequest;
        activeRequest = null;
        if (request != null) request.cancelRequest();
    }

    @NonNull @Override
    public SourceExplorePage browse(@NonNull String sectionId, @Nullable String continuation,
                                    @NonNull CancellationSignal cancellationSignal) throws IOException {
        throw new IOException("NH feed uses its native Inspector request pipeline");
    }

    @NonNull @Override
    public SourceExplorePage search(@NonNull String query, @Nullable String continuation,
                                    @NonNull CancellationSignal cancellationSignal) throws IOException {
        throw new IOException("NH search uses its native Inspector request pipeline");
    }

    @Override
    public void refreshNative(@Nullable String continuation, @NonNull CancellationSignal cancellationSignal,
                              @NonNull Consumer<SourceExplorePage> success,
                              @NonNull Consumer<Exception> failure) throws IOException {
        int page = pageFor(continuation);
        AtomicReference<List<GenericGallery>> cachedPage = new AtomicReference<>();
        InspectorV3 request = InspectorV3.basicInspector(context, page,
            new InspectorV3.DefaultInspectorResponse() {
                @Override public void onSuccess(List<GenericGallery> galleries) {
                    if (!cancellationSignal.isCanceled()) success.accept(adapt(galleries, page));
                }

                @Override public void onCacheHit(List<GenericGallery> galleries, long syncedAt) {
                    cachedPage.set(galleries);
                }

                @Override public void onFailure(Exception error) {
                    if (cancellationSignal.isCanceled()) return;
                    List<GenericGallery> cached = cachedPage.get();
                    if (cached != null) success.accept(adapt(cached, page));
                    else failure.accept(error);
                }
            });
        request.setSortType(Global.getSortType());
        start(request, cancellationSignal);
    }

    private void start(@NonNull InspectorV3 request, @NonNull CancellationSignal signal) {
        cancelRequests();
        int requestGeneration = generation.get();
        activeRequest = request;
        request.setResultCurrent(() -> requestGeneration == generation.get() && !signal.isCanceled());
        signal.setOnCancelListener(() -> {
            if (requestGeneration == generation.get()) cancelRequests();
        });
        REQUESTS.execute(() -> {
            if (requestGeneration == generation.get() && !signal.isCanceled()) request.start();
        });
    }

    @NonNull
    private static SourceExplorePage adapt(@NonNull List<GenericGallery> galleries, int page) {
        List<SourceWorkSummary> works = NhentaiExploreMapper.map(galleries);
        String continuation = galleries.isEmpty() ? null : Integer.toString(page + 1);
        return new SourceExplorePage(new SourcePage<>(works, continuation, null), null);
    }

    private static int pageFor(@Nullable String token) throws IOException {
        if (token == null) throw new IOException("NH feed continuation is missing");
        try {
            int page = Integer.parseInt(token);
            if (page < 1 || page > MAX_PAGE) throw new NumberFormatException("Page is outside the supported range");
            return page;
        } catch (NumberFormatException invalidToken) {
            throw new IOException("Invalid NH feed continuation", invalidToken);
        }
    }
}
