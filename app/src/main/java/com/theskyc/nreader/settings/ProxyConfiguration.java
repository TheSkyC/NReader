// Modified for NReader by TheSkyC (2026); see NOTICE.
package com.theskyc.nreader.settings;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.net.InetSocketAddress;
import java.net.Proxy;
import java.net.ProxySelector;
import java.net.SocketAddress;
import java.net.URI;
import java.io.IOException;
import java.util.Collections;
import java.util.Objects;

import okhttp3.Authenticator;
import okhttp3.Challenge;
import okhttp3.ConnectionPool;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.Response;
import okhttp3.Route;

/** Immutable routing settings captured when a network client is created. */
public final class ProxyConfiguration {
    public enum InvalidField { HOST, PORT, USERNAME, PASSWORD, CREDENTIALS }

    public static final class ValidationException extends IllegalArgumentException {
        public final InvalidField field;

        private ValidationException(InvalidField field, String message) {
            super(message);
            this.field = field;
        }

        private ValidationException(InvalidField field, String message, Throwable cause) {
            super(message, cause);
            this.field = field;
        }
    }
    public enum Mode { FOLLOW_SYSTEM, DIRECT, HTTP, UNAVAILABLE }

    public final Mode mode;
    @Nullable public final String host;
    public final int port;
    @Nullable private final String username;
    @Nullable private final String password;
    public final long version;

    private ProxyConfiguration(Mode mode, @Nullable String host, int port,
                               @Nullable String username, @Nullable String password, long version) {
        this.mode = mode;
        this.host = host;
        this.port = port;
        this.username = username;
        this.password = password;
        this.version = version;
    }

    @NonNull
    public static ProxyConfiguration followSystem(long version) {
        return new ProxyConfiguration(Mode.FOLLOW_SYSTEM, null, 0, null, null, version);
    }

    @NonNull
    public static ProxyConfiguration direct(long version) {
        return new ProxyConfiguration(Mode.DIRECT, null, 0, null, null, version);
    }

    @NonNull
    public static ProxyConfiguration unavailable(long version) {
        return new ProxyConfiguration(Mode.UNAVAILABLE, null, 0, null, null, version);
    }

    @NonNull
    public static ProxyConfiguration http(@NonNull String host, int port,
                                          @Nullable String username, @Nullable String password,
                                          long version) {
        String normalizedHost = normalizeHost(host);
        validatePort(port);
        String normalizedUsername = normalizeCredential(username, InvalidField.USERNAME, 255);
        String normalizedPassword = normalizeCredential(password, InvalidField.PASSWORD, 1024);
        if ((normalizedUsername == null) != (normalizedPassword == null)) {
            throw new ValidationException(InvalidField.CREDENTIALS, "Proxy username and password must both be provided");
        }
        if (normalizedUsername != null && normalizedUsername.indexOf(':') >= 0) {
            throw new ValidationException(InvalidField.USERNAME, "Proxy username cannot contain a colon");
        }
        if (version < 0) throw new IllegalArgumentException("Invalid proxy configuration version");
        return new ProxyConfiguration(Mode.HTTP, normalizedHost, port,
            normalizedUsername, normalizedPassword, version);
    }

    @NonNull
    public static ProxyConfiguration fromStored(Mode mode, @Nullable String host, int port,
                                                @Nullable String username, @Nullable String password,
                                                long version) {
        if (mode == null || version < 0) throw new IllegalArgumentException("Invalid proxy configuration");
        switch (mode) {
            case FOLLOW_SYSTEM:
                return followSystem(version);
            case DIRECT:
                return direct(version);
            case HTTP:
                if (host == null) throw new IllegalArgumentException("Proxy host is required");
                return http(host, port, username, password, version);
            case UNAVAILABLE:
                return unavailable(version);
            default:
                throw new IllegalArgumentException("Unsupported proxy mode");
        }
    }

    @Nullable
    public String username() {
        return username;
    }

    @Nullable
    public String password() {
        return password;
    }

    @NonNull
    public OkHttpClient.Builder applyTo(@NonNull OkHttpClient.Builder builder) {
        builder.connectionPool(new ConnectionPool());
        switch (mode) {
            case FOLLOW_SYSTEM:
                builder.proxy(null).proxyAuthenticator(Authenticator.NONE);
                break;
            case DIRECT:
                builder.proxy(Proxy.NO_PROXY).proxyAuthenticator(Authenticator.NONE);
                break;
            case HTTP:
                Proxy configuredProxy = new Proxy(Proxy.Type.HTTP,
                    InetSocketAddress.createUnresolved(Objects.requireNonNull(host), port));
                builder.proxy(configuredProxy).proxyAuthenticator(proxyAuthenticator(configuredProxy));
                builder.addNetworkInterceptor(chain -> {
                    Request request = chain.request();
                    // Redirects may retain a forwarding proxy's header inside a TLS tunnel.
                    if (request.header("Proxy-Authorization") != null && (request.url().isHttps()
                        || chain.connection() == null || !configuredProxy.equals(chain.connection().route().proxy()))) {
                        request = request.newBuilder().removeHeader("Proxy-Authorization").build();
                    }
                    return chain.proceed(request);
                });
                break;
            case UNAVAILABLE:
                builder.addInterceptor(chain -> {
                    throw new IOException("Proxy configuration unavailable");
                }).proxy(null).proxyAuthenticator(Authenticator.NONE).proxySelector(new ProxySelector() {
                    @Override
                    public java.util.List<Proxy> select(URI uri) {
                        return Collections.emptyList();
                    }

                    @Override
                    public void connectFailed(URI uri, SocketAddress address, IOException exception) { }
                });
                break;
            default:
                throw new IllegalStateException("Unsupported proxy mode");
        }
        return builder;
    }

    @NonNull
    private Authenticator proxyAuthenticator(@NonNull Proxy configuredProxy) {
        if (username == null || password == null) return Authenticator.NONE;
        return (Route route, Response response) -> {
            if (route == null || !configuredProxy.equals(route.proxy()) || response.code() != 407
                || proxyChallengeCount(response) >= 2) return null;
            Request request = response.request();
            if (request.header("Proxy-Authorization") != null
                || request.url().isHttps() && !"CONNECT".equals(request.method())) return null;
            boolean basic = false;
            for (Challenge challenge : response.challenges()) {
                if ("Basic".equalsIgnoreCase(challenge.scheme())) basic = true;
            }
            // Decline synthetic pre-authentication and unsupported challenge schemes.
            if (!basic) return null;
            return request.newBuilder()
                .header("Proxy-Authorization", okhttp3.Credentials.basic(username, password))
                .build();
        };
    }

    private static int proxyChallengeCount(Response response) {
        int count = response.code() == 407 ? 1 : 0;
        for (Response prior = response.priorResponse(); prior != null; prior = prior.priorResponse()) {
            if (prior.code() == 407) count++;
        }
        return count;
    }

    @NonNull
    private static String normalizeHost(String value) {
        if (value == null) throw new ValidationException(InvalidField.HOST, "Proxy host is required");
        if (value.indexOf('%') >= 0 || value.chars().anyMatch(Character::isISOControl)) {
            throw new ValidationException(InvalidField.HOST, "Invalid proxy host");
        }
        String host = value.trim();
        if (host.startsWith("[") && host.endsWith("]")) host = host.substring(1, host.length() - 1);
        if (host.isEmpty() || host.length() > 253 || host.indexOf('/') >= 0 || host.indexOf('@') >= 0
            || host.indexOf('?') >= 0 || host.indexOf('#') >= 0 || host.indexOf(':') >= 0 && host.indexOf(']') >= 0) {
            throw new ValidationException(InvalidField.HOST, "Invalid proxy host");
        }
        if (host.chars().anyMatch(Character::isWhitespace) || host.chars().anyMatch(Character::isISOControl)) {
            throw new ValidationException(InvalidField.HOST, "Invalid proxy host");
        }
        try {
            return new okhttp3.HttpUrl.Builder().scheme("http").host(host).port(80).build().host();
        } catch (IllegalArgumentException exception) {
            throw new ValidationException(InvalidField.HOST, "Invalid proxy host", exception);
        }
    }

    private static void validatePort(int port) {
        if (port < 1 || port > 65535) throw new ValidationException(InvalidField.PORT, "Proxy port must be between 1 and 65535");
    }

    @Nullable
    private static String normalizeCredential(@Nullable String value, InvalidField field, int maxLength) {
        if (value == null) return null;
        if (value.isEmpty() || value.length() > maxLength) throw new ValidationException(field, "Invalid proxy credential");
        for (int i = 0; i < value.length(); i++) {
            char character = value.charAt(i);
            if (character < 0x20 || character > 0x7e) throw new ValidationException(field, "Invalid proxy credential");
        }
        return value;
    }
}
