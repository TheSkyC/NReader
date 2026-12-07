// NReader modifications by TheSkyC (2026); see NOTICE.
package com.theskyc.nreader.async.downloader;

import android.content.Context;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.annotation.WorkerThread;

import com.theskyc.nreader.async.database.DownloadTaskStore;
import com.theskyc.nreader.api.ApiRateLimitException;
import com.theskyc.nreader.settings.AccountRepository;
import com.theskyc.nreader.settings.AccountRuntime;
import com.theskyc.nreader.settings.AccountVault;
import com.theskyc.nreader.settings.ApiAuthInterceptor;
import com.theskyc.nreader.settings.AuthStore;
import com.theskyc.nreader.settings.Global;
import com.theskyc.nreader.utility.Utility;

import java.io.IOException;
import java.io.InputStream;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;

import okhttp3.Authenticator;
import okhttp3.Call;
import okhttp3.CookieJar;
import okhttp3.HttpUrl;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.RequestBody;
import okhttp3.Response;
import okio.BufferedSink;

/** Executes a single journaled archive request; response URLs are not yet trusted for transfer. */
public final class ArchiveRequestClient {
    private ArchiveRequestClient() { }

    public static boolean canRequestArchive(@NonNull Context context) {
        return matchesActiveIdentity(AccountRuntime.activeAccount(), AuthStore.activeIdentity(context));
    }

    private static boolean matchesActiveIdentity(@Nullable AccountVault.Account account,
                                                 @Nullable String identity) {
        return account != null && !account.rejected && account.userId > 0 && account.id.equals(identity);
    }

    public interface ResponseConsumer {
        /** The URL requires separate host validation; check current before any subsequent action. */
        void accept(@NonNull HttpUrl url, long expiresAtSeconds, @NonNull String attemptId,
                    @NonNull BooleanSupplier current) throws IOException;

        /** Return true only after the consumer has completed transfer, validation and publish. */
        default boolean completesAttempt() { return false; }
    }

    private static final RequestBody ONE_SHOT_EMPTY_BODY = new RequestBody() {
        @Override public okhttp3.MediaType contentType() { return null; }
        @Override public long contentLength() { return 0; }
        @Override public boolean isOneShot() { return true; }
        @Override public void writeTo(@NonNull BufferedSink sink) { }
    };

    @WorkerThread
    public static void request(@NonNull Context context, long epoch, int galleryId, @NonNull String taskId,
                               @Nullable String previousAttempt, @NonNull BooleanSupplier operationCurrent,
                               @NonNull ResponseConsumer consumer) throws IOException {
        request(context, epoch, galleryId, taskId, previousAttempt, operationCurrent, consumer, null);
    }

    @WorkerThread
    public static void request(@NonNull Context context, long epoch, int galleryId, @NonNull String taskId,
                               @Nullable String previousAttempt, @NonNull BooleanSupplier operationCurrent,
                               @NonNull ResponseConsumer consumer, @Nullable Consumer<Call> callObserver) throws IOException {
        Context app = context.getApplicationContext();
        AccountRepository repository = AccountRuntime.repository();
        if (repository == null || !operationCurrent.getAsBoolean()) throw unavailable();
        long authGeneration;
        long accountGeneration;
        String identity;
        String binding;
        synchronized (repository) {
            authGeneration = AuthStore.identityGeneration();
            accountGeneration = repository.identityGeneration();
            AccountVault.State state = repository.snapshot();
            AccountVault.Account account = state == null ? null : state.activeAccount();
            identity = AuthStore.activeIdentity(app);
            if (authGeneration < 0 || accountGeneration < 0 || !matchesActiveIdentity(account, identity))
                throw new ArchiveRequestException(401, null, "No eligible active archive account");
            binding = repository.ensureArchiveBinding(accountGeneration);
            if (binding == null || authGeneration != AuthStore.identityGeneration()
                || accountGeneration != repository.identityGeneration()) throw unavailable();
        }
        HttpUrl base = HttpUrl.parse(Utility.getAuthenticatedApiBaseUrl(app));
        if (base == null || !"https".equals(base.scheme()) || base.port() != 443
            || !Utility.ORIGINAL_URL.equalsIgnoreCase(base.host()) || galleryId <= 0
            || !operationCurrent.getAsBoolean()) throw unavailable();
        String attempt = previousAttempt == null
            ? DownloadTaskStore.beginArchiveAttempt(epoch, galleryId, taskId, binding)
            : DownloadTaskStore.beginExplicitArchiveRetry(epoch, galleryId, taskId, previousAttempt, binding);
        if (attempt == null) throw unavailable();
        BooleanSupplier current = () -> !Thread.currentThread().isInterrupted() && operationCurrent.getAsBoolean()
            && AccountRuntime.repository() == repository
            && accountGeneration == repository.identityGeneration()
            && authGeneration == AuthStore.identityGeneration()
            && identity.equals(AuthStore.activeIdentity(app))
            && DownloadTaskStore.isArchiveAttemptCurrent(epoch, galleryId, taskId, attempt, binding);
        boolean completed = false;
        boolean explicitRejection = false;
        AtomicBoolean dispatched = new AtomicBoolean();
        AtomicInteger accountRejection = new AtomicInteger();
        try {
            if (!current.getAsBoolean()) throw unavailable();
            HttpUrl url = base.newBuilder().addPathSegment("galleries").addPathSegment(Integer.toString(galleryId))
                .addPathSegment("download").addQueryParameter("format", "zip").build();
            Request request = new Request.Builder().url(url)
                .tag(ApiAuthInterceptor.ExpectedIdentity.class, new ApiAuthInterceptor.ExpectedIdentity(identity, current))
                .post(ONE_SHOT_EMPTY_BODY).build();
            OkHttpClient.Builder client = Global.getClient(app).newBuilder().cookieJar(CookieJar.NO_COOKIES)
                .authenticator(Authenticator.NONE).proxyAuthenticator(Authenticator.NONE)
                .followRedirects(false).followSslRedirects(false).retryOnConnectionFailure(false)
                .addNetworkInterceptor(chain -> {
                    if (chain.call().isCanceled() || !current.getAsBoolean()) throw unavailable();
                    return chain.proceed(chain.request());
                })
                .callTimeout(30, TimeUnit.SECONDS);
            // Account refresh can fail before the archive POST reaches the rest of the chain.
            int afterAuth = 0;
            for (int index = 0; index < client.interceptors().size(); index++) {
                if (client.interceptors().get(index) instanceof ApiAuthInterceptor) {
                    afterAuth = index + 1;
                    break;
                }
            }
            client.interceptors().add(afterAuth, chain -> {
                dispatched.set(true);
                Response response = chain.proceed(chain.request());
                if (response.code() == 401 || response.code() == 403) accountRejection.set(response.code());
                return response;
            });
            ArchiveDownloadResponse result;
            Call call = client.build().newCall(request);
            if (callObserver != null) callObserver.accept(call);
            try (Response response = call.execute()) {
                if (response.code() == 401 || response.code() == 403)
                    accountRejection.set(response.code());
                if (!current.getAsBoolean()) throw unavailable();
                if (response.code() != 200 || response.body() == null) {
                    explicitRejection = isDefinitiveRejection(response.code());
                    InputStream error = response.body() == null ? null : response.body().byteStream();
                    throw new ArchiveRequestException(response.code(), response.header("Retry-After"),
                        ArchiveDownloadResponse.describeError(error, response.code()).getMessage());
                }
                result = ArchiveDownloadResponse.read(response.body().byteStream(),
                    System.currentTimeMillis() / 1000);
            } catch (IOException error) {
                int rejection = accountRejection.get();
                if (rejection != 0) {
                    explicitRejection = true;
                    throw new ArchiveRequestException(rejection, null, "Archive request rejected by the server");
                }
                if (!dispatched.get() && !identity.equals(AuthStore.activeIdentity(app)))
                    throw new ArchiveRequestException(401, null, "Archive account is no longer signed in");
                throw error;
            } finally {
                if (callObserver != null) callObserver.accept(null);
            }
            if (!current.getAsBoolean()) throw unavailable();
            try {
                consumer.accept(result.url, result.expiresAtSeconds, attempt, current);
                boolean consumerCompleted = consumer.completesAttempt();
                if (consumerCompleted
                    && !DownloadTaskStore.completeArchiveAttempt(epoch, galleryId, taskId, attempt, binding))
                    throw unavailable();
                completed = consumerCompleted;
            } catch (IOException error) {
                if (error instanceof ArchiveRequestException) throw error;
                throw new IOException("Archive response handling failed: " + error.getClass().getSimpleName());
            } catch (RuntimeException error) {
                throw new IOException("Archive response handling failed: " + error.getClass().getSimpleName());
            }
        } catch (ApiRateLimitException error) {
            // A definitive rate-limit result can be retried without treating the POST as unknown.
            explicitRejection = true;
            throw new ArchiveRequestException(429, retryAfterHeader(error.getRetryAfterMillis()),
                "Archive request rate limited");
        } finally {
            if (!completed) {
                if (explicitRejection || (previousAttempt == null && !dispatched.get()))
                    DownloadTaskStore.failArchiveAttempt(epoch, galleryId, taskId, attempt, binding);
                else DownloadTaskStore.markArchiveOutcomeUnknown(epoch, galleryId, taskId, attempt);
            }
        }
    }

    private static IOException unavailable() {
        return new IOException("Archive request is no longer available");
    }

    private static String retryAfterHeader(long millis) {
        if (millis <= 0) return null;
        long seconds = millis >= Long.MAX_VALUE - 999 ? Long.MAX_VALUE / 1000 : (millis + 999) / 1000;
        return Long.toString(Math.max(1, seconds));
    }

    private static boolean isDefinitiveRejection(int statusCode) {
        // Redirects, timeouts, and server errors can arrive after the endpoint accepted the POST.
        return statusCode >= 400 && statusCode < 500 && statusCode != 408;
    }
}
