package com.theskyc.nreader.loginapi;

import android.content.Context;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.theskyc.nreader.settings.AuthSessionStore;
import com.theskyc.nreader.settings.Global;
import com.theskyc.nreader.settings.SearchRateLimitInterceptor;
import com.theskyc.nreader.utility.LogUtility;

import org.json.JSONException;
import org.json.JSONObject;

import java.io.IOException;
import java.io.InterruptedIOException;
import java.net.SocketException;
import java.net.UnknownHostException;
import java.util.List;

import okhttp3.Cookie;
import okhttp3.CookieJar;
import okhttp3.Call;
import okhttp3.HttpUrl;
import okhttp3.MediaType;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.RequestBody;
import okhttp3.Response;
import okio.BufferedSource;

/** Login protocol for the official nhentai origin. Calls run off the main thread. */
public final class NhentaiLoginApi {
    private static final HttpUrl ORIGIN = HttpUrl.get("https://nhentai.net/");
    private static final MediaType JSON = MediaType.get("application/json; charset=utf-8");
    private static final long MAX_RESPONSE = 65536;

    private NhentaiLoginApi() {
    }

    public static final class ProtectionException extends IOException {
        ProtectionException() {
            super("The login request was blocked by site protection");
        }
    }

    public static final class TemporaryFailureException extends IOException {
        TemporaryFailureException(int status) {
            super("Authentication service returned HTTP " + status);
        }
    }

    public static boolean isTemporaryFailure(@NonNull Exception error) {
        return error instanceof TemporaryFailureException || error instanceof InterruptedIOException
            || error instanceof UnknownHostException || error instanceof SocketException;
    }

    private static OkHttpClient client(Context context) {
        return client(context, false);
    }

    static OkHttpClient client(Context context, boolean explicitProtectionCookies) {
        CookieJar existing = Global.getClient(context).cookieJar();
        CookieJar networkCookies = new CookieJar() {
            @Override public void saveFromResponse(@NonNull HttpUrl url, @NonNull List<Cookie> cookies) {
            }

            @NonNull @Override public List<Cookie> loadForRequest(@NonNull HttpUrl url) {
                if (!url.host().equals(ORIGIN.host()) || !url.isHttps() || url.port() != 443)
                    return java.util.Collections.emptyList();
                List<Cookie> accepted = new java.util.ArrayList<>();
                for (Cookie cookie : existing.loadForRequest(url)) {
                    if (cookie.name().equals("cf_clearance") || cookie.name().equals("__cf_bm"))
                        accepted.add(cookie);
                }
                return accepted;
            }
        };
        OkHttpClient.Builder builder = Global.getClient(context).newBuilder()
            .cookieJar(explicitProtectionCookies ? CookieJar.NO_COOKIES : networkCookies)
            .followRedirects(false).followSslRedirects(false)
            .retryOnConnectionFailure(false).callTimeout(30, java.util.concurrent.TimeUnit.SECONDS);
        builder.interceptors().clear();
        builder.networkInterceptors().clear();
        builder.addNetworkInterceptor(new SearchRateLimitInterceptor(context.getApplicationContext()));
        return builder.build();
    }

    public static final class CancelHandle {
        private boolean cancelled;
        private Call call;

        synchronized Call attach(Call next) throws IOException {
            if (cancelled) {
                next.cancel();
                throw new IOException("Login cancelled");
            }
            call = next;
            return next;
        }

        synchronized void detach(Call previous) {
            if (call == previous) call = null;
        }

        public synchronized void cancel() {
            cancelled = true;
            if (call != null) call.cancel();
        }
    }

    private static JSONObject execute(Context context, Request request, CancelHandle handle) throws IOException {
        Call call = handle.attach(client(context).newCall(request));
        try (Response response = call.execute()) {
            if (!response.isSuccessful() || response.body() == null) {
                LogUtility.w("Authentication configuration request failed: HTTP " + response.code());
                if (response.code() >= 500 && response.code() < 600)
                    throw new TemporaryFailureException(response.code());
                throw new IOException("Authentication service rejected request");
            }
            BufferedSource source = response.body().source();
            source.request(MAX_RESPONSE + 1);
            if (source.getBuffer().size() > MAX_RESPONSE) throw new IOException("Authentication response too large");
            try {
                return new JSONObject(source.readUtf8());
            } catch (JSONException exception) {
                throw new IOException("Invalid authentication response", exception);
            }
        } finally { handle.detach(call); }
    }

    @NonNull
    public static String captchaSiteKey(@NonNull Context context, @NonNull CancelHandle handle) throws IOException {
        JSONObject body = execute(context, new Request.Builder().url(ORIGIN.resolve("/api/v2/captcha")).build(), handle);
        return parseCaptchaSiteKey(body);
    }

    static String parseCaptchaSiteKey(@NonNull JSONObject body) throws IOException {
        Object provider = body.opt("provider");
        Object key = body.opt("site_key");
        if (!(provider instanceof String) || !"turnstile".equalsIgnoreCase((String) provider)
            || !(key instanceof String) || !validSiteKey((String) key))
            throw new IOException("Unsupported CAPTCHA configuration");
        return (String) key;
    }

    static boolean validSiteKey(@NonNull String key) {
        return key.length() <= 256 && key.matches("[A-Za-z0-9_-]{1,256}");
    }

    public static final class Challenge {
        @NonNull public final String value;
        public final int difficulty;

        Challenge(String value, int difficulty) {
            this.value = value;
            this.difficulty = difficulty;
        }
    }

    @NonNull
    public static Challenge challenge(@NonNull Context context, @NonNull CancelHandle handle) throws IOException {
        JSONObject body = execute(context, new Request.Builder()
            .url(ORIGIN.resolve("/api/v2/pow?action=login")).build(), handle);
        return parseChallenge(body);
    }

    @NonNull
    public static Challenge commentChallenge(@NonNull Context context, @NonNull CancelHandle handle) throws IOException {
        JSONObject body = execute(context, new Request.Builder()
            .url(ORIGIN.resolve("/api/v2/pow?action=comment")).build(), handle);
        Object value = body.opt("challenge");
        Object difficulty = body.opt("difficulty");
        if (!(value instanceof String) || ((String) value).length() > 4096 || !(difficulty instanceof Integer)
            || (Integer) difficulty < 0 || (Integer) difficulty > 256
            || ((Integer) difficulty > 0 && ((String) value).isEmpty())) throw new IOException("Invalid PoW challenge");
        return new Challenge((String) value, (Integer) difficulty);
    }

    static Challenge parseChallenge(@NonNull JSONObject body) throws IOException {
        Object challenge = body.opt("challenge");
        Object difficulty = body.opt("difficulty");
        if (!(challenge instanceof String) || ((String) challenge).isEmpty()
            || ((String) challenge).length() > 4096 || !(difficulty instanceof Integer)
            || (Integer) difficulty < 0 || (Integer) difficulty > 256) throw new IOException("Invalid PoW challenge");
        return new Challenge((String) challenge, (Integer) difficulty);
    }

    public static void login(@NonNull Context context, @NonNull String username, @NonNull String password,
                             @NonNull String captcha, @NonNull Challenge challenge, @NonNull String nonce,
                             long attempt, @NonNull CancelHandle handle, @NonNull String userAgent,
                             @NonNull String protectionCookies)
        throws IOException {
        LoginResult result = authenticate(context, username, password, captcha, challenge, nonce,
            handle, userAgent, protectionCookies);
        if (!AuthSessionStore.completeAttempt(context, result.cookies, attempt))
            throw new IOException("Login not completed");
    }

    public static final class LoginResult {
        @NonNull public final List<Cookie> cookies;
        public final long userId;
        @Nullable public final String username;
        @Nullable public final String avatarUrl;

        private LoginResult(List<Cookie> cookies, long userId, @Nullable String username,
                            @Nullable String avatarUrl) {
            this.cookies = java.util.Collections.unmodifiableList(new java.util.ArrayList<>(cookies));
            this.userId = userId;
            this.username = username;
            this.avatarUrl = avatarUrl;
        }
    }

    @NonNull
    public static LoginResult authenticate(@NonNull Context context, @NonNull String username,
                                           @NonNull String password, @NonNull String captcha,
                                           @NonNull Challenge challenge, @NonNull String nonce,
                                           @NonNull CancelHandle handle, @NonNull String userAgent,
                                           @NonNull String protectionCookies) throws IOException {
        JSONObject payload = new JSONObject();
        try {
            payload.put("username", username);
            payload.put("password", password);
            payload.put("captcha_response", captcha);
            payload.put("pow_challenge", challenge.value);
            payload.put("pow_nonce", nonce);
        } catch (JSONException exception) {
            throw new IOException("Unable to prepare login", exception);
        }
        Request.Builder builder = new Request.Builder().url(ORIGIN.resolve("/api/v2/auth/login"))
            .header("User-Agent", userAgent).header("Origin", "https://nhentai.net")
            .header("Referer", "https://nhentai.net/login")
            .post(RequestBody.create(payload.toString(), JSON));
        if (!protectionCookies.isEmpty()) builder.header("Cookie", protectionCookies);
        Request request = builder.build();
        Call call = handle.attach(client(context, !protectionCookies.isEmpty()).newCall(request));
        try (Response response = call.execute()) {
            if (!response.isSuccessful() || response.body() == null) {
                String type = response.header("Content-Type", "");
                LogUtility.w("Account sign-in request failed: HTTP " + response.code()
                    + (type.startsWith("application/json") ? " (JSON)" : " (non-JSON)"));
                if (response.code() >= 500 && response.code() < 600)
                    throw new TemporaryFailureException(response.code());
                if (type.startsWith("application/json")) {
                    try {
                        String error = new JSONObject(response.peekBody(8192).string()).optString("error", "");
                        if ("Invalid CAPTCHA solution".equalsIgnoreCase(error))
                            LogUtility.w("Account sign-in CAPTCHA was rejected");
                        else if ("Invalid proof of work".equalsIgnoreCase(error))
                            LogUtility.w("Account sign-in proof of work was rejected");
                    } catch (IOException | JSONException ignored) {
                        // Preserve the HTTP failure without logging the response body.
                    }
                }
                if (response.code() == 403 && !type.startsWith("application/json"))
                    throw new ProtectionException();
                throw new IOException("Login rejected");
            }
            BufferedSource source = response.body().source();
            source.request(MAX_RESPONSE + 1);
            if (source.getBuffer().size() > MAX_RESPONSE) throw new IOException("Login response too large");
            JSONObject body;
            try {
                body = new JSONObject(source.readUtf8());
            } catch (JSONException exception) {
                throw new IOException("Invalid login response", exception);
            }
            return parseLoginResult(body);
        } finally { handle.detach(call); }
    }

    static LoginResult parseLoginResult(@NonNull JSONObject body) throws IOException {
        List<Cookie> cookies = parseTokens(body);
        if (cookies.size() != 2) throw new IOException("Invalid login credentials response");
        JSONObject user = body.optJSONObject("user");
        Object rawId = user.opt("id");
        Object rawName = user.opt("username");
        Object rawAvatar = user.opt("avatar_url");
        long id = 0;
        String name = null;
        String avatar = null;
        if (rawId != null && rawId != JSONObject.NULL) {
            if (!(rawId instanceof Integer) && !(rawId instanceof Long)) throw new IOException("Invalid account profile");
            id = ((Number) rawId).longValue();
            if (id <= 0) throw new IOException("Invalid account profile");
        }
        if (rawName != null && rawName != JSONObject.NULL) {
            if (!(rawName instanceof String) || ((String) rawName).trim().isEmpty()
                || ((String) rawName).length() > 256) throw new IOException("Invalid account profile");
            name = (String) rawName;
        }
        if (rawAvatar instanceof String) avatar = (String) rawAvatar;
        avatar = accountAvatarUrl(avatar, id);
        return new LoginResult(cookies, id, name, avatar);
    }

    @Nullable
    public static String trustedAvatarUrl(@Nullable String avatar) {
        if (avatar == null || avatar.length() > 2048) return null;
        HttpUrl url = HttpUrl.parse(avatar);
        return url != null && url.isHttps() && url.port() == 443 && url.username().isEmpty()
            && url.password().isEmpty()
            && (url.host().equals("nhentai.net") || url.host().endsWith(".nhentai.net"))
            ? url.toString() : null;
    }

    @Nullable
    public static String accountAvatarUrl(@Nullable String avatar, long userId) {
        String trusted = trustedAvatarUrl(avatar);
        if (trusted != null) return trusted;
        if (avatar != null && avatar.matches("/?avatars/[A-Za-z0-9_-]{1,128}\\.(png|jpg|jpeg|webp|gif)"))
            return "https://i1.nhentai.net/" + (avatar.startsWith("/") ? avatar.substring(1) : avatar);
        return userId > 0 ? "https://i1.nhentai.net/avatars/" + userId + ".png" : null;
    }

    static List<Cookie> parseTokens(@NonNull JSONObject body) throws IOException {
        if (body.optJSONObject("user") == null || (body.has("success") && !Boolean.TRUE.equals(body.opt("success"))))
            throw new IOException("Login was not confirmed");
        Object access = body.opt("access_token");
        Object refresh = body.opt("refresh_token");
        if (!(access instanceof String) || !(refresh instanceof String))
            throw new IOException("Invalid login credentials response");
        return AuthSessionStore.tokenCookies((String) access, (String) refresh);
    }

}
