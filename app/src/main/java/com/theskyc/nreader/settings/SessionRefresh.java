package com.theskyc.nreader.settings;

import android.content.Context;
import android.os.SystemClock;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.theskyc.nreader.api.ApiRateLimitException;

import org.json.JSONException;
import org.json.JSONObject;

import java.io.IOException;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.BooleanSupplier;

import okhttp3.Cookie;
import okhttp3.CookieJar;
import okhttp3.HttpUrl;
import okhttp3.MediaType;
import okhttp3.Request;
import okhttp3.RequestBody;
import okhttp3.Response;

final class SessionRefresh {
    private static final HttpUrl ORIGIN = HttpUrl.get("https://nhentai.net/");
    private static final long DEFAULT_COOLDOWN = 30000;
    private static final Map<String, Cooldown> cooldowns = new HashMap<>();

    private static final Result EXPIRED = new Result(AccountSessionException.Reason.EXPIRED);
    private static final Result REJECTED = new Result(AccountSessionException.Reason.EXPIRED);
    private static final Result STALE = new Result(AccountSessionException.Reason.STALE);
    private static final Result TEMPORARY = new Result(AccountSessionException.Reason.TEMPORARY);

    private SessionRefresh() { }

    static final class Result {
        @Nullable final String token;
        @Nullable final AccountSessionException.Reason reason;
        final long retryAfter;
        final boolean rateLimited;
        final boolean localLimit;

        private Result(AccountSessionException.Reason reason) {
            this(null, reason, -1, false, false);
        }

        private Result(String token, AccountSessionException.Reason reason, long retryAfter,
                       boolean rateLimited, boolean localLimit) {
            this.token = token;
            this.reason = reason;
            this.retryAfter = retryAfter;
            this.rateLimited = rateLimited;
            this.localLimit = localLimit;
        }

        boolean isStale() {
            return reason == AccountSessionException.Reason.STALE;
        }

        boolean isExpired() {
            return reason == AccountSessionException.Reason.EXPIRED;
        }

        boolean rejectedDuringRefresh() {
            return this == REJECTED;
        }

        IOException failure() {
            return rateLimited ? new ApiRateLimitException(retryAfter, localLimit)
                : new AccountSessionException(reason == null ? AccountSessionException.Reason.STALE : reason);
        }
    }

    private static final class Cooldown {
        final AccountRepository repository;
        final long revision;
        final long until;
        final boolean rateLimited;
        final boolean localLimit;

        Cooldown(AccountRepository repository, long revision, long until, boolean rateLimited, boolean localLimit) {
            this.repository = repository;
            this.revision = revision;
            this.until = until;
            this.rateLimited = rateLimited;
            this.localLimit = localLimit;
        }

        Result result(long now) {
            return new Result(null, AccountSessionException.Reason.TEMPORARY, until - now, rateLimited, localLimit);
        }
    }

    private interface SessionWriter {
        boolean save(List<Cookie> cookies) throws IOException;
    }

    private interface SessionRejector {
        boolean reject() throws IOException;
    }

    static synchronized Result accessAccount(@NonNull Context context, @NonNull String accountId, long revision) {
        AccountRepository repository = AccountRuntime.repository();
        if (repository == null) return STALE;
        AccountVault.Account account;
        synchronized (repository) {
            account = repository.account(accountId);
            if (account == null || repository.accountRevision(accountId) != revision
                || account.type != AccountVault.Type.PASSWORD) return STALE;
            if (account.rejected || account.refreshToken == null
                || account.refreshExpiry <= System.currentTimeMillis()) return EXPIRED;
            String token = decode(account.accessToken);
            if (account.accessExpiry > System.currentTimeMillis() && token != null) return available(token);
        }
        String refresh = account.refreshToken;
        return refresh(context, accountId, revision, repository, refresh,
            () -> AccountRuntime.repository() == repository && repository.accountRevision(accountId) == revision,
            () -> repository.rejectAccountSession(accountId, revision, refresh),
            cookies -> repository.updateAccountSession(accountId, revision, refresh,
                cookies.get(0).value(), cookies.get(1).value(), cookies.get(0).expiresAt(), cookies.get(1).expiresAt()));
    }

    static synchronized Result access(@NonNull Context context, @NonNull String identity,
                                      @Nullable String rejectedToken) {
        return access(context, identity, rejectedToken, AuthStore.identityGeneration());
    }

    static synchronized Result access(@NonNull Context context, @NonNull String identity,
                                      @Nullable String rejectedToken, long generation) {
        if (generation < 0 || generation != AuthStore.identityGeneration()) return STALE;
        if (!identity.equals(AuthSessionStore.identity(context))) {
            return AuthSessionStore.isStoredIdentity(context, identity) ? EXPIRED : STALE;
        }
        String current = AuthSessionStore.accessTokenIfCurrent(context, identity);
        String decoded = decode(current);
        if (decoded != null && !decoded.equals(rejectedToken)) return available(decoded);
        if (current != null && rejectedToken != null && rejectedToken.equals(decoded))
            AuthSessionStore.invalidateAccessIfCurrent(context, identity, current, generation);
        String refresh = AuthSessionStore.refreshTokenIfCurrent(context, identity);
        if (refresh == null) {
            return AuthSessionStore.isStoredIdentity(context, identity) && generation == AuthStore.identityGeneration()
                ? EXPIRED : STALE;
        }
        AccountRepository repository = AccountRuntime.repository();
        long revision = repository == null ? generation : repository.accountRevision(identity);
        return refresh(context, identity, revision, repository, refresh,
            () -> generation == AuthStore.identityGeneration(),
            () -> AuthSessionStore.rejectIfCurrent(context, identity, generation),
            cookies -> AuthSessionStore.replaceIfCurrent(context, cookies, identity, generation, refresh));
    }

    private static Result refresh(Context context, String identity, long revision, AccountRepository repository,
                                  String refreshToken, BooleanSupplier current, SessionRejector rejector,
                                  SessionWriter writer) {
        long now = SystemClock.elapsedRealtime();
        cooldowns.values().removeIf(value -> value.until <= now);
        Cooldown cooldown = cooldowns.get(identity);
        if (cooldown != null && cooldown.repository == repository && cooldown.revision == revision)
            return cooldown.result(now);
        try {
            JSONObject payload = new JSONObject().put("refresh_token", refreshToken);
            Request request = new Request.Builder().url(ORIGIN.resolve("/api/v2/auth/refresh"))
                .tag(ApiAuthInterceptor.RefreshRequest.class, new ApiAuthInterceptor.RefreshRequest())
                .post(RequestBody.create(payload.toString(), MediaType.get("application/json; charset=utf-8"))).build();
            try (Response response = Global.getClient(context).newBuilder().cookieJar(CookieJar.NO_COOKIES)
                .followRedirects(false).followSslRedirects(false).retryOnConnectionFailure(false)
                .callTimeout(20, java.util.concurrent.TimeUnit.SECONDS).build().newCall(request).execute()) {
                if (!current.getAsBoolean()) return STALE;
                if (response.code() == 401) {
                    if (rejector.reject()) {
                        cooldowns.remove(identity);
                        return REJECTED;
                    }
                    throw new IOException("Unable to record rejected session");
                }
                if (response.code() == 429) throw new ApiRateLimitException(response.header("Retry-After"));
                if (!response.isSuccessful() || response.body() == null
                    || response.body().contentLength() > 65536) throw new IOException("Refresh failed");
                okio.BufferedSource source = response.body().source();
                source.request(65537);
                if (source.getBuffer().size() > 65536) throw new IOException("Refresh response too large");
                JSONObject body = new JSONObject(source.readUtf8());
                Object access = body.opt("access_token");
                Object replacement = body.opt("refresh_token");
                if (!(access instanceof String) || !(replacement instanceof String))
                    throw new IOException("Invalid refresh response");
                List<Cookie> cookies = AuthSessionStore.tokenCookies((String) access, (String) replacement);
                if (cookies.size() != 2 || !writer.save(cookies)) throw new IOException("Refresh was not confirmed");
                cooldowns.remove(identity);
                return available(cookies.get(0).value());
            }
        } catch (IOException | JSONException exception) {
            if (!current.getAsBoolean()) return STALE;
            long failedAt = SystemClock.elapsedRealtime();
            ApiRateLimitException limit = exception instanceof ApiRateLimitException
                ? (ApiRateLimitException) exception : null;
            long delay = limit != null && limit.getRetryAfterMillis() > 0
                ? limit.getRetryAfterMillis() : DEFAULT_COOLDOWN;
            Cooldown failure = new Cooldown(repository, revision,
                failedAt + Math.min(delay, Long.MAX_VALUE - failedAt), limit != null, limit != null && limit.isLocal());
            cooldowns.put(identity, failure);
            return limit == null ? TEMPORARY : failure.result(failedAt);
        }
    }

    private static Result available(String token) {
        return new Result(token, null, -1, false, false);
    }

    @Nullable
    private static String decode(@Nullable String value) {
        if (value == null || value.isEmpty() || value.length() > 8192) return null;
        for (int index = 0; index < value.length(); index++) {
            char character = value.charAt(index);
            if (character <= 0x20 || character >= 0x7f) return null;
        }
        return value;
    }
}
