// NReader modifications by TheSkyC (2026); see NOTICE.
package com.theskyc.nreader.async.downloader;

import androidx.annotation.NonNull;

import com.theskyc.nreader.settings.Global;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.StandardOpenOption;
import java.util.Collections;
import java.util.HashSet;
import java.util.Set;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;

import okhttp3.Authenticator;
import okhttp3.Call;
import okhttp3.CookieJar;
import okhttp3.HttpUrl;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.Response;

/** Transfers a signed archive without forwarding application credentials. */
public final class ArchiveTransferClient {
    private static final long DEFAULT_MAX_BYTES = 2L * 1024 * 1024 * 1024;
    private static final long DEFAULT_TIMEOUT_MILLIS = 15L * 60 * 1000;
    static final long MIN_FREE_SPACE_BYTES = 32L * 1024 * 1024;

    static final class InsufficientStorageException extends IOException {
        InsufficientStorageException() {
            super("Insufficient storage for archive");
        }
    }

    private ArchiveTransferClient() { }

    private static final Set<String> TRUSTED_ARCHIVE_HOSTS = Collections.unmodifiableSet(
        new HashSet<>(java.util.Arrays.asList(
            "i1.nhentai.net", "i2.nhentai.net", "i3.nhentai.net", "i4.nhentai.net")));

    static boolean hasTrustedHosts() { return !TRUSTED_ARCHIVE_HOSTS.isEmpty(); }

    static Set<String> trustedHosts() { return TRUSTED_ARCHIVE_HOSTS; }

    public static final class Policy {
        public final Set<String> allowedHosts;
        public final long maxBytes;
        public final long timeoutMillis;

        public Policy(@NonNull Set<String> allowedHosts, long maxBytes, long timeoutMillis) {
            Set<String> normalized = new HashSet<>();
            for (String host : allowedHosts) if (host != null && !host.trim().isEmpty()) normalized.add(host.toLowerCase(java.util.Locale.US));
            if (normalized.isEmpty()) throw new IllegalArgumentException("Archive host allowlist is empty");
            if (maxBytes <= 0 || timeoutMillis <= 0) throw new IllegalArgumentException("Invalid archive transfer limits");
            this.allowedHosts = Collections.unmodifiableSet(normalized);
            this.maxBytes = maxBytes;
            this.timeoutMillis = timeoutMillis;
        }

        public static Policy of(Set<String> hosts) {
            return new Policy(hosts, DEFAULT_MAX_BYTES, DEFAULT_TIMEOUT_MILLIS);
        }
    }

    public static File stagingDirectory(File base, @NonNull String stagingId) throws IOException {
        if (!stagingId.matches("[0-9a-f]{32}")) throw new IOException("Invalid archive staging identifier");
        if (base == null) throw new IOException("Archive storage is unavailable");
        File root = base.getCanonicalFile();
        File archiveRoot = new File(root, ".nreader-archive");
        if (java.nio.file.Files.isSymbolicLink(archiveRoot.toPath()))
            throw new IOException("Archive staging directory is unsafe");
        if ((!archiveRoot.exists() && !archiveRoot.mkdirs()) || !archiveRoot.isDirectory())
            throw new IOException("Unable to create archive staging directory");
        File canonicalArchiveRoot = archiveRoot.getCanonicalFile();
        if (!canonicalArchiveRoot.equals(archiveRoot))
            throw new IOException("Archive staging directory is unsafe");
        File staging = new File(canonicalArchiveRoot, stagingId);
        if (java.nio.file.Files.isSymbolicLink(staging.toPath()))
            throw new IOException("Archive staging directory is unsafe");
        if ((!staging.exists() && !staging.mkdirs()) || !staging.isDirectory())
            throw new IOException("Unable to create archive staging directory");
        File canonicalStaging = staging.getCanonicalFile();
        if (!canonicalStaging.getParentFile().equals(canonicalArchiveRoot)
            || !canonicalStaging.getName().equals(stagingId))
            throw new IOException("Archive staging directory is unsafe");
        return canonicalStaging;
    }

    public static void discardStaging(File base, @NonNull String stagingId) throws IOException {
        if (!stagingId.matches("[0-9a-f]{32}")) throw new IOException("Invalid archive staging identifier");
        if (base == null) throw new IOException("Archive storage is unavailable");
        File root = base.getCanonicalFile();
        File archiveRoot = new File(root, ".nreader-archive");
        if (java.nio.file.Files.isSymbolicLink(archiveRoot.toPath()))
            throw new IOException("Archive staging directory is unsafe");
        File canonicalArchiveRoot = archiveRoot.getCanonicalFile();
        if (!canonicalArchiveRoot.getPath().equals(archiveRoot.getPath()))
            throw new IOException("Archive staging directory is unsafe");
        File staging = new File(canonicalArchiveRoot, stagingId);
        if (java.nio.file.Files.notExists(staging.toPath(), java.nio.file.LinkOption.NOFOLLOW_LINKS)) return;
        if (!java.nio.file.Files.isDirectory(staging.toPath(), java.nio.file.LinkOption.NOFOLLOW_LINKS))
            throw new IOException("Archive staging directory is inaccessible or unsafe");
        File canonicalStaging = staging.getCanonicalFile();
        if (!canonicalStaging.getParentFile().equals(canonicalArchiveRoot)
            || !canonicalStaging.getName().equals(stagingId))
            throw new IOException("Archive staging directory is unsafe");
        deleteStagingTree(canonicalStaging, canonicalStaging);
    }

    static void resetTransferFiles(@NonNull File staging) throws IOException {
        validateStagingDirectory(staging);
        deleteTransferFile(new File(staging, "archive.zip.part"));
        deleteTransferFile(new File(staging, "archive.zip"));
    }

    private static void validateStagingDirectory(File staging) throws IOException {
        if (Files.isSymbolicLink(staging.toPath())
            || !Files.isDirectory(staging.toPath(), LinkOption.NOFOLLOW_LINKS)
            || !staging.getCanonicalFile().equals(staging.toPath().toAbsolutePath().normalize().toFile()))
            throw new IOException("Archive staging directory is unsafe");
    }

    private static void deleteTransferFile(File file) throws IOException {
        if (Files.isSymbolicLink(file.toPath())) throw new IOException("Archive staging contains an unsafe link");
        if (file.exists() && !file.delete()) throw new IOException("Unable to reset archive staging");
    }

    private static void deleteStagingTree(File file, File stagingRoot) throws IOException {
        if (java.nio.file.Files.isSymbolicLink(file.toPath()))
            throw new IOException("Archive staging contains an unsafe link");
        File canonical = file.getCanonicalFile();
        if (!canonical.equals(stagingRoot) && !canonical.getPath().startsWith(stagingRoot.getPath() + File.separator))
            throw new IOException("Archive staging entry escapes its task directory");
        if (file.isDirectory()) {
            File[] children = file.listFiles();
            if (children == null) throw new IOException("Unable to inspect archive staging");
            for (File child : children) deleteStagingTree(child, stagingRoot);
        }
        if (!file.delete() && file.exists()) throw new IOException("Unable to discard archive staging");
    }

    public static File download(@NonNull HttpUrl url, @NonNull File staging,
                                @NonNull Policy policy, @NonNull BooleanSupplier current) throws IOException {
        return download(url, staging, policy, current, null);
    }

    public static File download(@NonNull HttpUrl url, @NonNull File staging,
                                @NonNull Policy policy, @NonNull BooleanSupplier current,
                                Consumer<Call> callObserver) throws IOException {
        validateUrl(url, policy);
        if (!current.getAsBoolean()) throw new IOException("Archive transfer canceled");
        OkHttpClient client = Global.applyProxy(new OkHttpClient.Builder())
            .cookieJar(CookieJar.NO_COOKIES)
            .followRedirects(false)
            .followSslRedirects(false)
            .retryOnConnectionFailure(false)
            .authenticator(Authenticator.NONE)
            .connectTimeout(policy.timeoutMillis, java.util.concurrent.TimeUnit.MILLISECONDS)
            .readTimeout(policy.timeoutMillis, java.util.concurrent.TimeUnit.MILLISECONDS)
            .writeTimeout(policy.timeoutMillis, java.util.concurrent.TimeUnit.MILLISECONDS)
            .callTimeout(policy.timeoutMillis, java.util.concurrent.TimeUnit.MILLISECONDS)
            .build();
        return download(url, staging, policy, current, callObserver, client);
    }

    static File download(@NonNull HttpUrl url, @NonNull File staging,
                         @NonNull Policy policy, @NonNull BooleanSupplier current,
                         Consumer<Call> callObserver, @NonNull Call.Factory callFactory) throws IOException {
        validateUrl(url, policy);
        if (!current.getAsBoolean()) throw new IOException("Archive transfer canceled");
        File temporary = new File(staging, "archive.zip.part");
        File result = new File(staging, "archive.zip");
        resetTransferFiles(staging);
        Request request = new Request.Builder().url(url).get().build();
        Call call = callFactory.newCall(request);
        if (callObserver != null) callObserver.accept(call);
        try (Response response = call.execute()) {
            if (response.code() != 200 || response.body() == null) throw new IOException("Archive transfer rejected");
            long declared = response.body().contentLength();
            if (declared > policy.maxBytes) throw new IOException("Archive is too large");
            if (declared >= 0 && !hasEnoughSpace(staging.getUsableSpace(), declared))
                throw new InsufficientStorageException();
            long written = 0;
            validateStagingDirectory(staging);
            try (InputStream input = response.body().byteStream(); OutputStream output = Files.newOutputStream(
                    temporary.toPath(), StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE)) {
                byte[] buffer = new byte[32768];
                int count;
                while (current.getAsBoolean() && (count = input.read(buffer)) != -1) {
                    if (!hasEnoughSpace(staging.getUsableSpace(), count))
                        throw new InsufficientStorageException();
                    written += count;
                    if (written > policy.maxBytes) throw new IOException("Archive is too large");
                    output.write(buffer, 0, count);
                }
            }
            if (!current.getAsBoolean()) throw new IOException("Archive transfer canceled");
            if (written == 0 || declared >= 0 && written != declared) throw new IOException("Archive transfer incomplete");
            validateStagingDirectory(staging);
            Files.move(temporary.toPath(), result.toPath());
            return result;
        } finally {
            if (callObserver != null) callObserver.accept(null);
            if (temporary.exists() && !temporary.delete()) temporary.deleteOnExit();
        }
    }

    private static void validateUrl(HttpUrl url, Policy policy) throws IOException {
        if (!"https".equals(url.scheme()) || url.port() != 443
            || !url.username().isEmpty() || !url.password().isEmpty() || url.fragment() != null
            || !policy.allowedHosts.contains(url.host().toLowerCase(java.util.Locale.US)))
            throw new IOException("Archive host is not trusted");
    }

    static boolean hasEnoughSpace(long usableBytes, long additionalBytes) {
        if (usableBytes < 0 || additionalBytes < 0) return false;
        return usableBytes >= additionalBytes
            && usableBytes - additionalBytes >= MIN_FREE_SPACE_BYTES;
    }
}
