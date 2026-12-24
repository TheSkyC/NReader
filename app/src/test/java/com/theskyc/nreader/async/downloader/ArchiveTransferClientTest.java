// NReader modifications by TheSkyC (2026); see NOTICE.
package com.theskyc.nreader.async.downloader;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.util.Collections;
import java.util.concurrent.atomic.AtomicBoolean;

import okhttp3.Call;
import okhttp3.HttpUrl;
import okhttp3.Protocol;
import okhttp3.Request;
import okhttp3.Response;
import okhttp3.ResponseBody;
import okio.BufferedSource;
import okio.Okio;
import org.junit.Assume;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28)
public class ArchiveTransferClientTest {
    @Rule public final TemporaryFolder folder = new TemporaryFolder();

    @Test public void cancellationHandleStopsTransferBeforeRequestAndRemovesPartialFile() throws Exception {
        File staging = folder.newFolder("staging");
        HttpUrl url = HttpUrl.get("https://archive.example.test/archive.zip");
        ArchiveTransferClient.Policy policy = new ArchiveTransferClient.Policy(
            Collections.singleton("archive.example.test"), 1024, 1000);

        assertThrows(IOException.class, () -> ArchiveTransferClient.download(url, staging, policy,
            () -> true, call -> {
                if (call != null) call.cancel();
            }));

        assertFalse(new File(staging, "archive.zip.part").exists());
        assertFalse(new File(staging, "archive.zip").exists());
    }

    @Test public void successfulTransferPublishesOnlyAfterCompleteResponse() throws Exception {
        File staging = folder.newFolder("success");
        byte[] archive = new byte[]{'P', 'K', 3, 4, 1, 2, 3};
        Response response = response(archive, 200, archive.length);
        AtomicBoolean released = new AtomicBoolean();

        File result = ArchiveTransferClient.download(url(), staging, policy(32), () -> true,
            call -> { if (call == null) released.set(true); }, request -> fakeCall(request, response));

        assertArrayEquals(archive, java.nio.file.Files.readAllBytes(result.toPath()));
        assertTrue(released.get());
        assertFalse(new File(staging, "archive.zip.part").exists());
    }

    @Test public void rejectedHttpResponseDoesNotLeaveStagedArchive() {
        File staging = newFolder("rejected");

        assertThrows(IOException.class, () -> ArchiveTransferClient.download(url(), staging, policy(32),
            () -> true, null, request -> fakeCall(request, response(new byte[]{1, 2}, 302, 2))));

        assertFalse(new File(staging, "archive.zip.part").exists());
        assertFalse(new File(staging, "archive.zip").exists());
    }

    @Test public void failedNewTransferRemovesArchiveFromPreviousAttempt() throws Exception {
        File staging = newFolder("stale-archive");
        File staleArchive = new File(staging, "archive.zip");
        Files.write(staleArchive.toPath(), new byte[]{'P', 'K', 3, 4});

        assertThrows(IOException.class, () -> ArchiveTransferClient.download(url(), staging, policy(32),
            () -> true, null, request -> fakeCall(request, response(new byte[]{1, 2}, 503, 2))));

        assertFalse(staleArchive.exists());
        assertFalse(new File(staging, "archive.zip.part").exists());
    }

    @Test public void transferPreparationRemovesOldResultAndPartialFiles() throws Exception {
        File staging = newFolder("reset-transfer");
        File staleArchive = new File(staging, "archive.zip");
        File partialArchive = new File(staging, "archive.zip.part");
        Files.write(staleArchive.toPath(), new byte[]{'P', 'K', 3, 4});
        Files.write(partialArchive.toPath(), new byte[]{1, 2});

        ArchiveTransferClient.resetTransferFiles(staging);

        assertFalse(staleArchive.exists());
        assertFalse(partialArchive.exists());
    }

    @Test public void transferRejectsSymlinkedPartialFileWithoutChangingExternalTarget() throws Exception {
        File staging = newFolder("symlink-partial");
        File externalTarget = new File(folder.getRoot(), "external-archive.bin");
        byte[] original = new byte[]{7, 8, 9};
        Files.write(externalTarget.toPath(), original);
        File partial = new File(staging, "archive.zip.part");
        try {
            Files.createSymbolicLink(partial.toPath(), externalTarget.toPath());
        } catch (UnsupportedOperationException | IOException | SecurityException exception) {
            Assume.assumeTrue("Symbolic links are unavailable", false);
            return;
        }
        AtomicBoolean opened = new AtomicBoolean();

        assertThrows(IOException.class, () -> ArchiveTransferClient.download(url(), staging, policy(32),
            () -> true, null, request -> {
                opened.set(true);
                return fakeCall(request, response(new byte[]{'P', 'K', 3, 4}, 200, 4));
            }));

        assertFalse(opened.get());
        assertTrue(Files.isSymbolicLink(partial.toPath()));
        assertArrayEquals(original, Files.readAllBytes(externalTarget.toPath()));
    }

    @Test public void transferRejectsSymlinkedStagingDirectoryBeforeOpeningRequest() throws Exception {
        File externalStaging = newFolder("external-staging");
        File externalTarget = new File(externalStaging, "archive.zip");
        byte[] original = new byte[]{7, 8, 9};
        Files.write(externalTarget.toPath(), original);
        File stagingLink = new File(folder.getRoot(), "staging-link");
        try {
            Files.createSymbolicLink(stagingLink.toPath(), externalStaging.toPath());
        } catch (UnsupportedOperationException | IOException | SecurityException exception) {
            Assume.assumeTrue("Symbolic links are unavailable", false);
            return;
        }
        AtomicBoolean opened = new AtomicBoolean();

        assertThrows(IOException.class, () -> ArchiveTransferClient.download(url(), stagingLink, policy(32),
            () -> true, null, request -> {
                opened.set(true);
                return fakeCall(request, response(new byte[]{'P', 'K', 3, 4}, 200, 4));
            }));

        assertFalse(opened.get());
        assertArrayEquals(original, Files.readAllBytes(externalTarget.toPath()));
        assertFalse(new File(externalStaging, "archive.zip.part").exists());
    }

    @Test public void transferRejectsNonDirectoryStagingBeforeOpeningRequest() throws Exception {
        File stagingFile = new File(folder.getRoot(), "staging-file");
        byte[] original = new byte[]{7, 8, 9};
        Files.write(stagingFile.toPath(), original);
        AtomicBoolean opened = new AtomicBoolean();

        assertThrows(IOException.class, () -> ArchiveTransferClient.download(url(), stagingFile, policy(32),
            () -> true, null, request -> {
                opened.set(true);
                return fakeCall(request, response(new byte[]{'P', 'K', 3, 4}, 200, 4));
            }));

        assertFalse(opened.get());
        assertArrayEquals(original, Files.readAllBytes(stagingFile.toPath()));
    }

    @Test public void transferRejectsUrlCredentialsAndFragmentsBeforeOpeningCall() throws Exception {
        File staging = newFolder("invalid-url");
        AtomicBoolean opened = new AtomicBoolean();
        HttpUrl withCredentials = url().newBuilder().username("user").password("secret").build();
        HttpUrl withFragment = url().newBuilder().fragment("unexpected").build();

        assertThrows(IOException.class, () -> ArchiveTransferClient.download(withCredentials, staging,
            policy(32), () -> true, null, request -> {
                opened.set(true);
                return fakeCall(request, response(new byte[]{1}, 200, 1));
            }));
        assertThrows(IOException.class, () -> ArchiveTransferClient.download(withFragment, staging,
            policy(32), () -> true, null, request -> {
                opened.set(true);
                return fakeCall(request, response(new byte[]{1}, 200, 1));
            }));

        assertFalse(opened.get());
        assertFalse(new File(staging, "archive.zip.part").exists());
    }

    @Test public void streamedSizeLimitFailureRemovesPartialArchive() {
        File staging = newFolder("oversized");
        ResponseBody unknownLength = new UnknownLengthBody(new byte[]{1, 2, 3, 4, 5});
        Response response = response(unknownLength, 200);

        assertThrows(IOException.class, () -> ArchiveTransferClient.download(url(), staging, policy(4),
            () -> true, null, request -> fakeCall(request, response)));

        assertFalse(new File(staging, "archive.zip.part").exists());
        assertFalse(new File(staging, "archive.zip").exists());
    }

    @Test public void storageGuardKeepsConfiguredReserve() {
        assertTrue(ArchiveTransferClient.hasEnoughSpace(
            ArchiveTransferClient.MIN_FREE_SPACE_BYTES + 10, 10));
        assertFalse(ArchiveTransferClient.hasEnoughSpace(
            ArchiveTransferClient.MIN_FREE_SPACE_BYTES + 9, 10));
        assertFalse(ArchiveTransferClient.hasEnoughSpace(-1, 0));
        assertFalse(ArchiveTransferClient.hasEnoughSpace(-1, -1));
    }

    @Test public void knownLengthInsufficientSpaceFailsBeforeCreatingPartialArchive() {
        File staging = lowSpaceFolder("known-length-low-space");
        byte[] archive = new byte[]{'P', 'K', 3, 4, 1, 2, 3};

        assertThrows(ArchiveTransferClient.InsufficientStorageException.class,
            () -> ArchiveTransferClient.download(url(), staging, policy(32), () -> true,
                null, request -> fakeCall(request, response(archive, 200, archive.length))));

        assertFalse(new File(staging, "archive.zip.part").exists());
        assertFalse(new File(staging, "archive.zip").exists());
    }

    @Test public void unknownLengthRechecksSpaceBeforeWritingEachChunk() {
        File staging = lowSpaceFolder("unknown-length-low-space");
        ResponseBody unknownLength = new UnknownLengthBody(new byte[]{'P', 'K', 3, 4});

        assertThrows(ArchiveTransferClient.InsufficientStorageException.class,
            () -> ArchiveTransferClient.download(url(), staging, policy(32), () -> true,
                null, request -> fakeCall(request, response(unknownLength, 200))));

        assertFalse(new File(staging, "archive.zip.part").exists());
        assertFalse(new File(staging, "archive.zip").exists());
    }

    @Test public void discardStagingRemovesOnlyTheTaskDirectory() throws Exception {
        File root = folder.newFolder("archive-root");
        File staging = ArchiveTransferClient.stagingDirectory(root, "0123456789abcdef0123456789abcdef");
        File nested = new File(staging, "nested");
        assertTrue(nested.mkdirs());
        assertTrue(new File(nested, "partial.bin").createNewFile());
        File sibling = ArchiveTransferClient.stagingDirectory(root, "fedcba9876543210fedcba9876543210");
        assertTrue(new File(sibling, "keep.bin").createNewFile());

        ArchiveTransferClient.discardStaging(root, "0123456789abcdef0123456789abcdef");

        assertFalse(staging.exists());
        assertTrue(new File(sibling, "keep.bin").isFile());
    }

    @Test public void discardStagingRejectsTraversal() throws Exception {
        File root = folder.newFolder("archive-root");
        assertThrows(IOException.class, () -> ArchiveTransferClient.discardStaging(root, "../outside"));
    }

    @Test public void stagingDirectoryRejectsArchiveRootFile() throws Exception {
        File root = folder.newFolder("archive-root");
        assertTrue(new File(root, ".nreader-archive").createNewFile());

        assertThrows(IOException.class, () -> ArchiveTransferClient.stagingDirectory(root,
            "0123456789abcdef0123456789abcdef"));
    }

    @Test public void stagingDirectoryRejectsArchiveRootSymlink() throws Exception {
        File root = folder.newFolder("archive-root");
        File target = folder.newFolder("archive-target");
        try {
            Files.createSymbolicLink(new File(root, ".nreader-archive").toPath(), target.toPath());
        } catch (UnsupportedOperationException | IOException | SecurityException exception) {
            Assume.assumeTrue("Symbolic links are unavailable", false);
            return;
        }

        assertThrows(IOException.class, () -> ArchiveTransferClient.stagingDirectory(root,
            "0123456789abcdef0123456789abcdef"));
    }

    private File newFolder(String name) {
        try {
            return folder.newFolder(name);
        } catch (IOException exception) {
            throw new AssertionError(exception);
        }
    }

    private File lowSpaceFolder(String name) {
        File directory = new File(folder.getRoot(), name) {
            @Override public long getUsableSpace() { return 1; }
        };
        assertTrue(directory.mkdirs());
        return directory;
    }

    private static HttpUrl url() {
        return HttpUrl.get("https://archive.example.test/archive.zip");
    }

    private static ArchiveTransferClient.Policy policy(long maxBytes) {
        return new ArchiveTransferClient.Policy(Collections.singleton("archive.example.test"), maxBytes, 1000);
    }

    private static Response response(byte[] body, int code, long length) {
        return response(ResponseBody.create(body, null), code).newBuilder()
            .header("Content-Length", Long.toString(length)).build();
    }

    private static Response response(ResponseBody body, int code) {
        Request request = new Request.Builder().url(url()).build();
        return new Response.Builder().request(request).protocol(Protocol.HTTP_1_1).code(code)
            .message("fixture").body(body).build();
    }

    private static final class UnknownLengthBody extends ResponseBody {
        private final BufferedSource source;

        UnknownLengthBody(byte[] bytes) {
            source = Okio.buffer(Okio.source(new java.io.ByteArrayInputStream(bytes)));
        }

        @Override public okhttp3.MediaType contentType() { return null; }
        @Override public long contentLength() { return -1; }
        @Override public BufferedSource source() { return source; }
    }

    private static Call fakeCall(Request request, Response response) {
        java.util.concurrent.atomic.AtomicBoolean executed = new java.util.concurrent.atomic.AtomicBoolean();
        java.util.concurrent.atomic.AtomicBoolean canceled = new java.util.concurrent.atomic.AtomicBoolean();
        return (Call) java.lang.reflect.Proxy.newProxyInstance(Call.class.getClassLoader(), new Class<?>[]{Call.class},
            (proxy, method, arguments) -> {
                switch (method.getName()) {
                    case "request": return request;
                    case "execute":
                        executed.set(true);
                        if (canceled.get()) throw new IOException("Canceled");
                        return response;
                    case "cancel": canceled.set(true); return null;
                    case "isExecuted": return executed.get();
                    case "isCanceled": return canceled.get();
                    case "timeout": return okio.Timeout.NONE;
                    case "tag":
                        if (arguments != null && arguments.length == 2 && arguments[1] != null)
                            return ((kotlin.jvm.functions.Function0<?>) arguments[1]).invoke();
                        return null;
                    case "clone": return fakeCall(request, response);
                    case "enqueue": throw new UnsupportedOperationException();
                    case "toString": return "FakeCall";
                    default: throw new UnsupportedOperationException(method.getName());
                }
            });
    }
}
