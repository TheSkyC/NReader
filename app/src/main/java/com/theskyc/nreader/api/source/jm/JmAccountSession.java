// NReader modifications by TheSkyC (2026); see NOTICE.
package com.theskyc.nreader.api.source.jm;

import androidx.annotation.NonNull;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Objects;

import okhttp3.Cookie;
import okhttp3.HttpUrl;

/** Immutable JM login state pinned to the API origin that issued its cookies. */
public final class JmAccountSession {
    private static final int MAX_COOKIES = 64;
    private static final int MAX_SERIALIZED_LENGTH = 8192;

    private final HttpUrl origin;
    private final List<Cookie> cookies;
    private final long userId;
    private final String username;

    JmAccountSession(@NonNull HttpUrl origin, @NonNull List<Cookie> cookies,
                     long userId, @NonNull String username) {
        this.origin = requireOrigin(origin);
        if (cookies.isEmpty() || cookies.size() > MAX_COOKIES || userId <= 0
            || username.trim().isEmpty() || username.length() > 256)
            throw new IllegalArgumentException("Invalid JM account session");
        List<Cookie> copy = new ArrayList<>();
        for (Cookie cookie : cookies) {
            Objects.requireNonNull(cookie, "cookie");
            if (!cookie.domain().equals(origin.host()) || cookie.path().isEmpty()
                || cookie.value().isEmpty() || cookie.expiresAt() <= System.currentTimeMillis())
                throw new IllegalArgumentException("JM session cookie is outside its issuing origin");
            copy.add(cookie);
        }
        this.cookies = Collections.unmodifiableList(copy);
        this.userId = userId;
        this.username = username.trim();
    }

    @NonNull public HttpUrl origin() { return origin; }
    @NonNull public List<Cookie> cookies() { return cookies; }
    public long userId() { return userId; }
    @NonNull public String username() { return username; }

    /** Returns a bounded JSON value suitable only for encrypted account storage. */
    @NonNull public String serialize() {
        try {
            JSONObject root = new JSONObject();
            root.put("origin", origin.toString());
            root.put("userId", userId);
            root.put("username", username);
            JSONArray values = new JSONArray();
            for (Cookie cookie : cookies) {
                JSONObject value = new JSONObject();
                value.put("name", cookie.name());
                value.put("value", cookie.value());
                value.put("expiresAt", cookie.expiresAt());
                value.put("path", cookie.path());
                value.put("hostOnly", cookie.hostOnly());
                value.put("secure", cookie.secure());
                value.put("httpOnly", cookie.httpOnly());
                values.put(value);
            }
            root.put("cookies", values);
            String serialized = root.toString();
            if (serialized.length() > MAX_SERIALIZED_LENGTH)
                throw new IllegalStateException("JM session exceeds its storage limit");
            return serialized;
        } catch (JSONException error) {
            throw new IllegalStateException("Unable to serialize JM session", error);
        }
    }

    @NonNull public static JmAccountSession restore(@NonNull String serialized) {
        if (serialized.length() > MAX_SERIALIZED_LENGTH)
            throw new IllegalArgumentException("JM session exceeds its storage limit");
        try {
            JSONObject root = new JSONObject(serialized);
            HttpUrl origin = HttpUrl.get(root.getString("origin"));
            if (!JmDomainResolver.trustedApiOrigins().contains(origin))
                throw new IllegalArgumentException("JM session origin is not trusted");
            JSONArray values = root.getJSONArray("cookies");
            if (values.length() == 0 || values.length() > MAX_COOKIES)
                throw new IllegalArgumentException("Invalid JM session cookie list");
            List<Cookie> cookies = new ArrayList<>();
            for (int index = 0; index < values.length(); index++) {
                JSONObject value = values.getJSONObject(index);
                Cookie.Builder builder = new Cookie.Builder().name(value.getString("name"))
                    .value(value.getString("value")).path(value.getString("path"))
                    .expiresAt(value.getLong("expiresAt"));
                if (value.getBoolean("hostOnly")) builder.hostOnlyDomain(origin.host());
                else builder.domain(origin.host());
                if (value.getBoolean("secure")) builder.secure();
                if (value.getBoolean("httpOnly")) builder.httpOnly();
                cookies.add(builder.build());
            }
            return new JmAccountSession(origin, cookies, root.getLong("userId"), root.getString("username"));
        } catch (JSONException | IllegalArgumentException error) {
            throw new IllegalArgumentException("Invalid JM account session", error);
        }
    }

    private static HttpUrl requireOrigin(HttpUrl origin) {
        Objects.requireNonNull(origin, "origin");
        if (!origin.isHttps() || !origin.encodedPath().equals("/") || origin.query() != null
            || origin.fragment() != null || !origin.username().isEmpty() || !origin.password().isEmpty())
            throw new IllegalArgumentException("JM session requires a trusted HTTPS origin");
        return origin;
    }
}
