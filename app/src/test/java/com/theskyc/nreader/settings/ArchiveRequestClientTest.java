// NReader modifications by TheSkyC (2026); see NOTICE.
package com.theskyc.nreader.settings;

import static org.junit.Assert.*;

import android.Manifest;
import android.app.Application;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.content.ContentValues;
import android.content.Intent;
import android.database.Cursor;
import android.service.notification.StatusBarNotification;

import com.theskyc.nreader.WorkDetailHostActivity;
import com.theskyc.nreader.R;
import com.theskyc.nreader.async.database.DatabaseHelper;
import com.theskyc.nreader.async.database.DownloadTaskStore;
import com.theskyc.nreader.api.components.Gallery;
import com.theskyc.nreader.api.enums.TitleType;
import com.theskyc.nreader.api.local.LocalGallery;
import com.theskyc.nreader.async.downloader.ArchiveRequestClient;
import com.theskyc.nreader.async.downloader.ArchiveRequestException;
import com.theskyc.nreader.async.downloader.ArchiveTransferClient;
import com.theskyc.nreader.async.downloader.DownloadObserver;
import com.theskyc.nreader.async.downloader.DownloadQueue;
import com.theskyc.nreader.async.downloader.GalleryDownloaderManager;
import com.theskyc.nreader.async.downloader.GalleryDownloaderV2;
import com.theskyc.nreader.api.ApiRateLimitException;

import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.Shadows;
import org.robolectric.annotation.Config;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.lang.reflect.Field;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.SocketTimeoutException;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.BooleanSupplier;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;
import javax.crypto.KeyGenerator;
import javax.crypto.SecretKey;
import okhttp3.OkHttpClient;
import okhttp3.Protocol;
import okhttp3.Response;
import okhttp3.ResponseBody;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28, application = Application.class)
public class ArchiveRequestClientTest {
    @Rule public final TemporaryFolder folder = new TemporaryFolder();
    private Application context;
    private DatabaseHelper database;
    private AccountRepository repository;
    private Field runtimeRepository;
    private Field mirrorField;
    private Object oldMirror;
    private OkHttpClient oldClient;
    private File oldDownloadFolder;
    private TitleType oldTitleType;
    private long epoch;
    private String taskId;

    @Before public void setUp() throws Exception {
        context = RuntimeEnvironment.getApplication();
        android.provider.Settings.Global.putInt(context.getContentResolver(), android.provider.Settings.Global.BOOT_COUNT, 1);
        context.deleteDatabase("Entries.db");
        database = new DatabaseHelper(context);
        database.getWritableDatabase();
        DownloadTaskStore.restore(null, () -> { });
        epoch = DownloadTaskStore.generation();
        ContentValues task = new GalleryDownloaderV2(context, "Test", null, 923).snapshot();
        taskId = task.getAsString("task_id");
        assertTrue(DownloadTaskStore.createNow(epoch, task));
        KeyGenerator generator = KeyGenerator.getInstance("AES");
        generator.init(256);
        SecretKey key = generator.generateKey();
        repository = new AccountRepository(new AccountVault(new File(folder.getRoot(), "vault"), () -> key));
        repository.open();
        runtimeRepository = AccountRuntime.class.getDeclaredField("repository");
        runtimeRepository.setAccessible(true);
        runtimeRepository.set(null, repository);
        mirrorField = Global.class.getDeclaredField("mirror");
        mirrorField.setAccessible(true);
        oldMirror = mirrorField.get(null);
        mirrorField.set(null, "nhentai.net");
        oldClient = Global.client;
        oldDownloadFolder = Global.DOWNLOADFOLDER;
        oldTitleType = org.robolectric.util.ReflectionHelpers.getStaticField(Global.class, "titleType");
        org.robolectric.util.ReflectionHelpers.setStaticField(Global.class, "titleType", TitleType.PRETTY);
        assertTrue(repository.putAndSelect(session("first", 42), repository.identityGeneration()));
    }

    @After public void tearDown() throws Exception {
        runtimeRepository.set(null, null);
        mirrorField.set(null, oldMirror);
        Global.client = oldClient;
        Global.DOWNLOADFOLDER = oldDownloadFolder;
        org.robolectric.util.ReflectionHelpers.setStaticField(Global.class, "titleType", oldTitleType);
        DownloadTaskStore.restore(null, () -> { });
        database.close();
    }

    private AccountVault.Account session(String id, long userId) {
        long expiry = System.currentTimeMillis() + 600000;
        return new AccountVault.Account(id, AccountVault.Type.PASSWORD, id, null, null,
            "access", "refresh", expiry, expiry, false, userId);
    }

    private Response response(okhttp3.Request request, int code, String body) {
        return new Response.Builder().request(request).protocol(Protocol.HTTP_1_1).code(code).message("fixture")
            .body(ResponseBody.create(body, null)).build();
    }

    private String state() {
        try (Cursor cursor = database.getReadableDatabase().rawQuery(
            "SELECT archive_state FROM DownloadTasks WHERE id_gallery=923", null)) {
            assertTrue(cursor.moveToFirst());
            return cursor.getString(0);
        }
    }

    private String attemptId() {
        try (Cursor cursor = database.getReadableDatabase().rawQuery(
            "SELECT archive_attempt_id FROM DownloadTasks WHERE id_gallery=923", null)) {
            assertTrue(cursor.moveToFirst());
            return cursor.getString(0);
        }
    }

    @Test public void requestJournalsBeforeSendingAndDeliversOnlyInMemory() throws Exception {
        int[] requests = {0};
        Global.client = new OkHttpClient.Builder().addInterceptor(new ApiAuthInterceptor(context))
            .addInterceptor(chain -> {
                requests[0]++;
                assertEquals("REQUESTING", state());
                assertEquals("POST", chain.request().method());
                assertEquals("/api/v2/galleries/923/download", chain.request().url().encodedPath());
                assertEquals("zip", chain.request().url().queryParameter("format"));
                assertEquals("User access", chain.request().header("Authorization"));
                assertNull(chain.request().header("Cookie"));
                assertTrue(chain.request().body().isOneShot());
                long expiry = System.currentTimeMillis() / 1000 + 60;
                return response(chain.request(), 200, "{\"url\":\"https://example.test/file?signature=fixture\","
                    + "\"expires_at\":" + expiry + "}");
            }).build();
        int[] delivered = {0};
        ArchiveRequestClient.request(context, epoch, 923, taskId, null, () -> true,
            new ArchiveRequestClient.ResponseConsumer() {
                @Override
                public void accept(okhttp3.HttpUrl url, long expiry, String attempt, java.util.function.BooleanSupplier current) {
                    delivered[0]++;
                    assertTrue(current.getAsBoolean());
                    assertEquals("example.test", url.host());
                    assertEquals("REQUESTING", state());
                }

                @Override
                public boolean completesAttempt() {
                    return true;
                }
            });
        assertEquals(1, requests[0]);
        assertEquals(1, delivered[0]);
        assertEquals("NONE", state());
    }

    @Test public void archiveConnectRespondsToProxyAuthenticationWithoutReplayingPost() throws Exception {
        ExecutorService worker = Executors.newSingleThreadExecutor();
        try (ServerSocket proxy = new ServerSocket(0)) {
            proxy.setSoTimeout(5000);
            Future<Boolean> authenticatedConnect = worker.submit(() -> {
                for (int attempt = 0; attempt < 2; attempt++) {
                    try (Socket connection = proxy.accept()) {
                        connection.setSoTimeout(5000);
                        BufferedReader input = new BufferedReader(new InputStreamReader(connection.getInputStream(), StandardCharsets.US_ASCII));
                        String firstLine = input.readLine();
                        if (firstLine == null || !firstLine.startsWith("CONNECT nhentai.net:443 ")) return false;
                        boolean authorized = false;
                        String line;
                        while ((line = input.readLine()) != null && !line.isEmpty()) {
                            if (line.equalsIgnoreCase("Proxy-Authorization: Basic dXNlcjpwYXNz")) authorized = true;
                        }
                        if (attempt == 0) {
                            connection.getOutputStream().write(("HTTP/1.1 407 Proxy Authentication Required\r\n"
                                + "Proxy-Authenticate: Basic realm=\"test\"\r\nContent-Length: 0\r\nConnection: close\r\n\r\n")
                                .getBytes(StandardCharsets.US_ASCII));
                        } else {
                            return authorized;
                        }
                    }
                }
                return false;
            });
            Global.client = ProxyConfiguration.http("127.0.0.1", proxy.getLocalPort(), "user", "pass", 1L)
                .applyTo(new OkHttpClient.Builder()).addInterceptor(new ApiAuthInterceptor(context)).build();
            assertThrows(IOException.class, () -> ArchiveRequestClient.request(context, epoch, 923, taskId,
                null, () -> true, (url, expiry, attempt, current) -> fail("No archive response should be delivered")));
            assertTrue(authenticatedConnect.get(5, TimeUnit.SECONDS));
            proxy.setSoTimeout(300);
            assertThrows(SocketTimeoutException.class, proxy::accept);
        } finally {
            worker.shutdownNow();
        }
    }

    @Test public void completionDecisionIsEvaluatedOnce() throws Exception {
        Global.client = new OkHttpClient.Builder().addInterceptor(new ApiAuthInterceptor(context))
            .addInterceptor(chain -> response(chain.request(), 200,
                "{\"url\":\"https://example.test/file?signature=fixture\",\"expires_at\":"
                    + (System.currentTimeMillis() / 1000 + 60) + "}"))
            .build();
        int[] completionChecks = {0};
        ArchiveRequestClient.request(context, epoch, 923, taskId, null, () -> true,
            new ArchiveRequestClient.ResponseConsumer() {
                @Override
                public void accept(okhttp3.HttpUrl url, long expiry, String attempt,
                                   java.util.function.BooleanSupplier current) {
                }

                @Override
                public boolean completesAttempt() {
                    completionChecks[0]++;
                    return completionChecks[0] == 1;
                }
            });
        assertEquals(1, completionChecks[0]);
        assertEquals("NONE", state());
    }

    @Test public void completedPublicationSettlesAttemptWhenCancellationRacesAfterPublish() throws Exception {
        Global.client = new OkHttpClient.Builder().addInterceptor(new ApiAuthInterceptor(context))
            .addInterceptor(chain -> response(chain.request(), 200,
                "{\"url\":\"https://example.test/file?signature=fixture\",\"expires_at\":"
                    + (System.currentTimeMillis() / 1000 + 60) + "}"))
            .build();
        AtomicBoolean active = new AtomicBoolean(true);
        ArchiveRequestClient.request(context, epoch, 923, taskId, null, active::get,
            new ArchiveRequestClient.ResponseConsumer() {
                @Override
                public void accept(okhttp3.HttpUrl url, long expiry, String attempt,
                                   java.util.function.BooleanSupplier current) {
                    assertTrue(current.getAsBoolean());
                    active.set(false);
                }

                @Override
                public boolean completesAttempt() {
                    return true;
                }
            });

        assertEquals("NONE", state());
        try (Cursor cursor = database.getReadableDatabase().rawQuery(
            "SELECT archive_phase, archive_attempt_id, archive_binding FROM DownloadTasks WHERE id_gallery=923", null)) {
            assertTrue(cursor.moveToFirst());
            assertEquals("FINISHED", cursor.getString(0));
            assertNull(cursor.getString(1));
            assertNull(cursor.getString(2));
        }
    }

    @Test public void accountSwitchDuringRequestDiscardsResponseAndRetainsUnknownOutcome() throws Exception {
        assertTrue(repository.putAccount(session("second", 43), repository.identityGeneration(), false));
        int[] requests = {0};
        Global.client = new OkHttpClient.Builder().addInterceptor(new ApiAuthInterceptor(context))
            .addInterceptor(chain -> {
                requests[0]++;
                repository.select("second");
                return response(chain.request(), 200, "{}");
            }).build();
        int[] delivered = {0};
        assertThrows(IOException.class, () -> ArchiveRequestClient.request(context, epoch, 923, taskId,
            null, () -> true, (url, expiry, attempt, current) -> delivered[0]++));
        assertEquals(1, requests[0]);
        assertEquals(0, delivered[0]);
        assertEquals("UNKNOWN", state());
    }

    @Test public void failureAndCancellationNeverReplayAnAttempt() throws Exception {
        int[] requests = {0};
        Global.client = new OkHttpClient.Builder().addInterceptor(new ApiAuthInterceptor(context))
            .addInterceptor(chain -> {
                requests[0]++;
                throw new IOException("fixture transport failure");
            }).build();
        assertThrows(IOException.class, () -> ArchiveRequestClient.request(context, epoch, 923, taskId,
            null, () -> true, (url, expiry, attempt, current) -> fail()));
        assertThrows(IOException.class, () -> ArchiveRequestClient.request(context, epoch, 923, taskId,
            null, () -> true, (url, expiry, attempt, current) -> fail()));
        assertEquals(1, requests[0]);
        assertEquals("UNKNOWN", state());
    }

    @Test public void cancellationWhileRequestIsInFlightDiscardsResponse() throws Exception {
        AtomicBoolean active = new AtomicBoolean(true);
        Global.client = new OkHttpClient.Builder().addInterceptor(new ApiAuthInterceptor(context))
            .addInterceptor(chain -> {
                active.set(false);
                return response(chain.request(), 200, "{}");
            }).build();
        int[] delivered = {0};
        assertThrows(IOException.class, () -> ArchiveRequestClient.request(context, epoch, 923, taskId,
            null, active::get, (url, expiry, attempt, current) -> delivered[0]++));
        assertEquals(0, delivered[0]);
        assertEquals("UNKNOWN", state());
    }

    @Test public void stopDuringInFlightPostKeepsOutcomeUnknownWithoutReplaying() throws Exception {
        AtomicBoolean active = new AtomicBoolean(true);
        CountDownLatch requestStarted = new CountDownLatch(1);
        CountDownLatch releaseResponse = new CountDownLatch(1);
        int[] requests = {0};
        Global.client = new OkHttpClient.Builder().addInterceptor(new ApiAuthInterceptor(context))
            .addInterceptor(chain -> {
                requests[0]++;
                requestStarted.countDown();
                try {
                    if (!releaseResponse.await(5, TimeUnit.SECONDS)) throw new IOException("Timed out waiting for test");
                } catch (InterruptedException exception) {
                    Thread.currentThread().interrupt();
                    throw new IOException("Request interrupted", exception);
                }
                long expiry = System.currentTimeMillis() / 1000 + 60;
                return response(chain.request(), 200, "{\"url\":\"https://example.test/file?signature=fixture\","
                    + "\"expires_at\":" + expiry + "}");
            }).build();
        AtomicReference<Throwable> failure = new AtomicReference<>();
        AtomicBoolean delivered = new AtomicBoolean();
        Thread requestThread = new Thread(() -> {
            try {
                ArchiveRequestClient.request(context, epoch, 923, taskId, null, active::get,
                    (url, expiry, attempt, current) -> delivered.set(true));
            } catch (Throwable error) {
                failure.set(error);
            }
        });
        requestThread.start();
        try {
            assertTrue(requestStarted.await(5, TimeUnit.SECONDS));
            assertEquals("REQUESTING", state());
            active.set(false);
            releaseResponse.countDown();
            requestThread.join(5000);
            assertFalse("Request thread should finish", requestThread.isAlive());
        } finally {
            releaseResponse.countDown();
            requestThread.join(5000);
        }
        assertTrue(failure.get() instanceof IOException);
        assertFalse(delivered.get());
        assertEquals(1, requests[0]);
        assertEquals("UNKNOWN", state());
    }

    @Test public void consumerFailureCannotExposeTheSignedUrlThroughAnException() throws Exception {
        Global.client = new OkHttpClient.Builder().addInterceptor(new ApiAuthInterceptor(context))
            .addInterceptor(chain -> {
                long expiry = System.currentTimeMillis() / 1000 + 60;
                return response(chain.request(), 200, "{\"url\":\"https://example.test/file?signature=fixture\","
                    + "\"expires_at\":" + expiry + "}");
            }).build();
        IOException failure = assertThrows(IOException.class, () -> ArchiveRequestClient.request(context,
            epoch, 923, taskId, null, () -> true, (url, expiry, attempt, current) -> { throw new IOException(url.toString()); }));
        assertFalse(failure.toString().contains("fixture"));
        assertNull(failure.getCause());
        assertEquals("UNKNOWN", state());
    }

    @Test public void canceledBeforeJournalDoesNotSendOrChangeTask() throws Exception {
        AtomicBoolean active = new AtomicBoolean(false);
        assertThrows(IOException.class, () -> ArchiveRequestClient.request(context, epoch, 923, taskId,
            null, active::get, (url, expiry, attempt, current) -> fail()));
        assertEquals("NONE", state());
    }

    @Test public void explicitRetryRequiresOriginalAccountAndCreatesNewAttempt() throws Exception {
        int[] requests = {0};
        Global.client = new OkHttpClient.Builder().addInterceptor(new ApiAuthInterceptor(context))
            .addInterceptor(chain -> {
                requests[0]++;
                throw new IOException("fixture transport failure");
            }).build();
        assertThrows(IOException.class, () -> ArchiveRequestClient.request(context, epoch, 923, taskId,
            null, () -> true, (url, expiry, attempt, current) -> fail()));
        String firstAttempt = attemptId();
        assertTrue(repository.putAndSelect(session("second", 43), repository.identityGeneration()));
        assertThrows(IOException.class, () -> ArchiveRequestClient.request(context, epoch, 923, taskId,
            firstAttempt, () -> true, (url, expiry, attempt, current) -> fail()));
        assertEquals(1, requests[0]);
        assertEquals(firstAttempt, attemptId());
        repository.select("first");
        assertThrows(IOException.class, () -> ArchiveRequestClient.request(context, epoch, 923, taskId,
            firstAttempt, () -> true, (url, expiry, attempt, current) -> fail()));
        assertEquals(2, requests[0]);
        assertNotEquals(firstAttempt, attemptId());
        assertEquals("UNKNOWN", state());
    }

    @Test public void serverFailureKeepsArchiveAttemptUnknownWithoutAnotherSend() throws Exception {
        String key = "key-fixture";
        String id = ApiAuthInterceptor.fingerprint(key);
        AccountVault.Account account = new AccountVault.Account(id, AccountVault.Type.API_KEY, "key", null,
            key, null, null, 0, 0, false, 42);
        assertTrue(repository.putAndSelect(account, repository.identityGeneration()));
        int[] requests = {0};
        Global.client = new OkHttpClient.Builder().addInterceptor(new ApiAuthInterceptor(context))
            .addInterceptor(chain -> {
                requests[0]++;
                assertEquals("Key " + key, chain.request().header("Authorization"));
                assertEquals("REQUESTING", state());
                return response(chain.request(), 503, "");
            }).build();
        assertThrows(IOException.class, () -> ArchiveRequestClient.request(context, epoch, 923, taskId,
            null, () -> true, (url, expiry, attempt, current) -> fail()));
        assertThrows(IOException.class, () -> ArchiveRequestClient.request(context, epoch, 923, taskId,
            null, () -> true, (url, expiry, attempt, current) -> fail()));
        assertEquals(1, requests[0]);
        assertEquals("UNKNOWN", state());
    }

    @Test public void explicitHttpFailurePreservesRetryAfterAndDoesNotMarkUnknown() throws Exception {
        Global.client = new OkHttpClient.Builder().addInterceptor(new ApiAuthInterceptor(context))
            .addInterceptor(chain -> response(chain.request(), 429, "{\"error\":\"slow down\"}")
                .newBuilder().header("Retry-After", "23").build()).build();
        ArchiveRequestException error = assertThrows(ArchiveRequestException.class, () ->
            ArchiveRequestClient.request(context, epoch, 923, taskId, null, () -> true,
                (url, expiry, attempt, current) -> fail()));
        assertEquals(429, error.statusCode);
        assertEquals("23", error.retryAfter);
        assertEquals("NONE", state());
    }

    @Test public void rejectedSessionRefreshDoesNotLeaveAnUnsentZipRequestUnknown() throws Exception {
        long now = System.currentTimeMillis();
        AccountVault.Account expiredAccess = new AccountVault.Account("first", AccountVault.Type.PASSWORD,
            "first", null, null, "access", "refresh", now - 1, now + 600000, false, 42);
        assertTrue(repository.putAndSelect(expiredAccess, repository.identityGeneration()));
        assertTrue(ArchiveRequestClient.canRequestArchive(context));
        Global.client = new OkHttpClient.Builder().addInterceptor(new ApiAuthInterceptor(context))
            .addInterceptor(chain -> {
                assertEquals("/api/v2/auth/refresh", chain.request().url().encodedPath());
                return response(chain.request(), 401, "");
            }).build();

        ArchiveRequestException error = assertThrows(ArchiveRequestException.class, () ->
            ArchiveRequestClient.request(context, epoch, 923, taskId, null, () -> true,
                (url, expiry, attempt, current) -> fail()));
        assertEquals(401, error.statusCode);
        assertEquals("NONE", state());
        assertFalse(ArchiveRequestClient.canRequestArchive(context));
    }

    @Test public void definitiveZipDenialSurvivesAnIdentityChangeWhileDeliveringTheResponse() throws Exception {
        assertTrue(repository.putAccount(session("second", 43), repository.identityGeneration(), false));
        Global.client = new OkHttpClient.Builder().addInterceptor(new ApiAuthInterceptor(context))
            .addInterceptor(chain -> {
                repository.select("second");
                return response(chain.request(), 403, "");
            }).build();

        ArchiveRequestException error = assertThrows(ArchiveRequestException.class, () ->
            ArchiveRequestClient.request(context, epoch, 923, taskId, null, () -> true,
                (url, expiry, attempt, current) -> fail()));
        assertEquals(403, error.statusCode);
        assertEquals("NONE", state());
    }

    @Test public void interceptorRateLimitIsRetryableAndDoesNotMarkUnknown() throws Exception {
        Global.client = new OkHttpClient.Builder()
            .addInterceptor(new ApiAuthInterceptor(context))
            .addNetworkInterceptor(chain -> { throw new ApiRateLimitException(23001, true); })
            .build();
        ArchiveRequestException error = assertThrows(ArchiveRequestException.class, () ->
            ArchiveRequestClient.request(context, epoch, 923, taskId, null, () -> true,
                (url, expiry, attempt, current) -> fail()));
        assertEquals(429, error.statusCode);
        assertEquals("24", error.retryAfter);
        assertEquals("NONE", state());
    }

    @Test public void observedRateLimitIsRetryableAndDoesNotMarkUnknown() throws Exception {
        Global.client = new OkHttpClient.Builder()
            .addInterceptor(new ApiAuthInterceptor(context))
            .addNetworkInterceptor(chain -> { throw new ApiRateLimitException(23001, false); })
            .build();
        ArchiveRequestException error = assertThrows(ArchiveRequestException.class, () ->
            ArchiveRequestClient.request(context, epoch, 923, taskId, null, () -> true,
                (url, expiry, attempt, current) -> fail()));
        assertEquals(429, error.statusCode);
        assertEquals("24", error.retryAfter);
        assertEquals("NONE", state());
    }

    @Test public void archiveCompletionReplacesProgressAndOpensPublishedGallery() throws Exception {
        Shadows.shadowOf(context).grantPermissions(Manifest.permission.POST_NOTIFICATIONS);
        NotificationSettings.initializeNotificationManager(context);
        NotificationManager notifications = context.getSystemService(NotificationManager.class);
        notifications.createNotificationChannel(new NotificationChannel(Global.CHANNEL_ID1,
            context.getString(R.string.channel1_name), NotificationManager.IMPORTANCE_DEFAULT));
        Global.DOWNLOADFOLDER = folder.newFolder("completed-downloads");
        Global.client = new OkHttpClient.Builder().addInterceptor(chain -> {
            throw new AssertionError("A staged archive must not make another request");
        }).build();
        Gallery gallery = new Gallery(context,
            "{\"id\":926,\"num_pages\":1,\"title\":{\"pretty\":\"Test archive\"},"
                + "\"cover\":{\"path\":\"galleries/1/cover.png\"},\"thumbnail\":{\"path\":\"galleries/1/thumb.png\"},"
                + "\"pages\":[{\"path\":\"galleries/1/1.png\",\"width\":1,\"height\":1}]}", null, false);
        GalleryDownloaderV2 queued = new GalleryDownloaderManager(context, gallery, 0, 0, true).downloader();
        ContentValues task = queued.snapshot();
        assertTrue(DownloadTaskStore.createNow(epoch, task));
        String binding = repository.ensureArchiveBinding(repository.identityGeneration());
        String attempt = DownloadTaskStore.beginArchiveAttempt(epoch, gallery.getId(), task.getAsString("task_id"), binding);
        assertNotNull(attempt);
        assertTrue(DownloadTaskStore.updateArchivePhase(epoch, gallery.getId(), task.getAsString("task_id"), attempt,
            binding, "VALIDATING", 0, 1, queued.getArchiveStaging()));
        File staging = ArchiveTransferClient.stagingDirectory(Global.DOWNLOADFOLDER, queued.getArchiveStaging());
        try (ZipOutputStream zip = new ZipOutputStream(new FileOutputStream(new File(staging, "archive.zip")))) {
            zip.putNextEntry(new ZipEntry("meta.json"));
            zip.write("{\"id\":926,\"num_pages\":1}".getBytes(StandardCharsets.UTF_8));
            zip.closeEntry();
            zip.putNextEntry(new ZipEntry("001.png"));
            zip.write(Base64.getDecoder().decode(
                "iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAQAAAC1HAwCAAAAC0lEQVR42mP8/x8AAwMCAO+/p3sAAAAASUVORK5CYII="));
            zip.closeEntry();
        }

        GalleryDownloaderV2 resumed = DownloadTaskStore.load(context).stream()
            .map(GalleryDownloaderManager::downloader)
            .filter(downloader -> downloader.getId() == gallery.getId()).findFirst().orElseThrow(AssertionError::new);
        AtomicReference<StatusBarNotification> publishing = new AtomicReference<>();
        resumed.addObserver(new DownloadObserver() {
            @Override public void triggerStartDownload(GalleryDownloaderV2 downloader) {}
            @Override public void triggerEndDownload(GalleryDownloaderV2 downloader) {}
            @Override public void triggerCancelDownload(GalleryDownloaderV2 downloader) {}
            @Override public void triggerPauseDownload(GalleryDownloaderV2 downloader) {}

            @Override
            public void triggerUpdateProgress(GalleryDownloaderV2 downloader, int reach, int total) {
                if (downloader.getArchivePhase() == GalleryDownloaderV2.ArchivePhase.PUBLISHING) {
                    StatusBarNotification[] active = notifications.getActiveNotifications();
                    assertEquals(1, active.length);
                    publishing.set(active[0]);
                }
            }
        });
        resumed.runDownload();

        assertEquals(GalleryDownloaderV2.Status.FINISHED, resumed.getStatus());
        assertNotNull(publishing.get());
        assertEquals(context.getString(R.string.cover_archive_publishing),
            publishing.get().getNotification().extras.getString(Notification.EXTRA_TEXT));
        StatusBarNotification[] active = notifications.getActiveNotifications();
        assertEquals(1, active.length);
        assertNotEquals(publishing.get().getId(), active[0].getId());
        Notification completed = active[0].getNotification();
        assertEquals(context.getString(R.string.completed_format, gallery.getTitle()),
            completed.extras.getString(Notification.EXTRA_TITLE));
        assertNull(completed.extras.getCharSequence(Notification.EXTRA_TEXT));
        assertEquals(0, completed.extras.getInt(Notification.EXTRA_PROGRESS_MAX));
        assertFalse(completed.extras.getBoolean(Notification.EXTRA_PROGRESS_INDETERMINATE));
        assertTrue((completed.flags & Notification.FLAG_AUTO_CANCEL) != 0);
        assertNotNull(completed.contentIntent);
        Intent open = Shadows.shadowOf(completed.contentIntent).getSavedIntent();
        assertEquals(WorkDetailHostActivity.class.getName(), open.getComponent().getClassName());
        assertTrue(open.getBooleanExtra(context.getPackageName() + ".ISLOCAL", false));
        LocalGallery local = open.getParcelableExtra(context.getPackageName() + ".GALLERY");
        assertNotNull(local);
        assertEquals(gallery.getId(), local.getId());
        assertTrue(new File(local.getDirectory(), "1.png").isFile());
    }

    @Test public void archive429FlowsIntoPersistedBoundedRetryState() throws Exception {
        Global.DOWNLOADFOLDER = folder.newFolder("downloads");
        Gallery gallery = new Gallery(context,
            "{\"id\":924,\"num_pages\":1,\"title\":{\"pretty\":\"Archive retry\"},"
                + "\"cover\":{\"path\":\"galleries/1/cover.png\"},\"thumbnail\":{\"path\":\"galleries/1/thumb.png\"},"
                + "\"pages\":[{\"path\":\"galleries/1/1.jpg\",\"width\":1,\"height\":1}]}", null, false);
        GalleryDownloaderManager manager = new GalleryDownloaderManager(context, gallery, 0, 0, true);
        assertTrue(DownloadQueue.add(manager));
        Global.client = new OkHttpClient.Builder().addInterceptor(new ApiAuthInterceptor(context))
            .addInterceptor(chain -> response(chain.request(), 429, "{\"error\":\"slow down\"}")
                .newBuilder().header("Retry-After", "23").build()).build();

        org.robolectric.util.ReflectionHelpers.callInstanceMethod(manager.downloader(), "runDownload",
            org.robolectric.util.ReflectionHelpers.ClassParameter.from(BooleanSupplier.class, (BooleanSupplier) () -> false));

        GalleryDownloaderV2 restored = DownloadTaskStore.load(context).stream()
            .filter(item -> item.downloader().getId() == 924).findFirst().orElseThrow(AssertionError::new).downloader();
        assertEquals(GalleryDownloaderV2.Status.NOT_STARTED, restored.getStatus());
        assertEquals(GalleryDownloaderV2.ArchivePhase.WAITING_QUOTA, restored.getArchivePhase());
        assertTrue(restored.isWaitingForRetry());
        assertEquals(1, restored.snapshot().getAsInteger("archive_429_retries").intValue());
        try (Cursor cursor = database.getReadableDatabase().rawQuery(
            "SELECT archive_state FROM DownloadTasks WHERE id_gallery=924", null)) {
            assertTrue(cursor.moveToFirst());
            assertEquals("NONE", cursor.getString(0));
        }
    }

    @Test public void archive429WithoutRetryAfterUsesConservativeFallback() throws Exception {
        Global.DOWNLOADFOLDER = folder.newFolder("fallback-downloads");
        long before = System.currentTimeMillis();
        Gallery gallery = new Gallery(context,
            "{\"id\":925,\"num_pages\":1,\"title\":{\"pretty\":\"Archive fallback\"},"
                + "\"cover\":{\"path\":\"galleries/1/cover.png\"},\"thumbnail\":{\"path\":\"galleries/1/thumb.png\"},"
                + "\"pages\":[{\"path\":\"galleries/1/1.jpg\",\"width\":1,\"height\":1}]}", null, false);
        GalleryDownloaderManager manager = new GalleryDownloaderManager(context, gallery, 0, 0, true);
        assertTrue(DownloadQueue.add(manager));
        Global.client = new OkHttpClient.Builder().addInterceptor(new ApiAuthInterceptor(context))
            .addInterceptor(chain -> response(chain.request(), 429, "{\"error\":\"slow down\"}"))
            .build();

        org.robolectric.util.ReflectionHelpers.callInstanceMethod(manager.downloader(), "runDownload",
            org.robolectric.util.ReflectionHelpers.ClassParameter.from(BooleanSupplier.class, (BooleanSupplier) () -> false));

        GalleryDownloaderV2 restored = DownloadTaskStore.load(context).stream()
            .filter(item -> item.downloader().getId() == 925).findFirst().orElseThrow(AssertionError::new).downloader();
        assertEquals(GalleryDownloaderV2.ArchivePhase.WAITING_QUOTA, restored.getArchivePhase());
        assertTrue(restored.isWaitingForRetry());
        assertTrue(restored.snapshot().getAsLong("retry_at") >= before
            + java.util.concurrent.TimeUnit.SECONDS.toMillis(295));
        assertEquals(1, restored.snapshot().getAsInteger("archive_429_retries").intValue());
    }
}
