package com.theskyc.nreader.api;

import android.app.Application;
import android.database.sqlite.SQLiteDatabase;
import android.os.Looper;

import com.theskyc.nreader.api.components.Tag;
import com.theskyc.nreader.api.enums.TagStatus;
import com.theskyc.nreader.api.enums.TagType;
import com.theskyc.nreader.async.database.Queries;
import com.theskyc.nreader.loginapi.LoadTags;
import com.theskyc.nreader.settings.ApiAuthInterceptor;
import com.theskyc.nreader.settings.AuthStore;
import com.theskyc.nreader.settings.AuthSessionStore;
import com.theskyc.nreader.settings.Global;
import com.theskyc.nreader.settings.Login;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.Shadows;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.LooperMode;

import java.io.IOException;
import java.util.Collections;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.BooleanSupplier;

import okhttp3.Interceptor;
import okhttp3.OkHttpClient;
import okhttp3.Protocol;
import okhttp3.Response;
import okhttp3.ResponseBody;
import okio.Buffer;

import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28, application = Application.class)
@LooperMode(LooperMode.Mode.PAUSED)
public class OnlineTagClientTest {
    private Application app;
    private SQLiteDatabase database;
    private OkHttpClient previous;
    private String identity;
    private long generation;
    private long restore;
    private final Tag tag = new Tag("fixture", 2, 42, TagType.TAG, TagStatus.DEFAULT);

    @Before public void setUp() {
        app = RuntimeEnvironment.getApplication();
        previous = Global.client;
        AuthSessionStore.clear(app);
        AuthStore.clear(app);
        Global.initFromShared(app);
        Login.initLogin(app);
        AuthStore.saveApiKey(app, "blacklist-fixture-a", true);
        identity = AuthStore.activeIdentity(app);
        generation = AuthStore.identityGeneration();
        restore = Login.onlineTagsRestoreGeneration();
        database = SQLiteDatabase.create(null);
        Queries.setDb(database);
        com.theskyc.nreader.async.database.TagDatabaseFixture.createTables(database);
        assertTrue(Login.replaceOnlineTags(app, identity, Login.beginOnlineTagsLoad(app, identity),
            Collections.emptyList()));
    }

    @After public void tearDown() {
        Global.client = previous;
        AuthStore.clear(app);
        Login.updateUser(null);
        database.close();
        Queries.setDb(null);
    }

    private void server(Interceptor interceptor) {
        Global.client = new OkHttpClient.Builder().addInterceptor(new ApiAuthInterceptor(app))
            .addInterceptor(interceptor).build();
    }

    private Response response(Interceptor.Chain chain, int code, String body) {
        return new Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1)
            .code(code).message("fixture").body(ResponseBody.create(body, null)).build();
    }

    private static void await(BooleanSupplier condition) throws Exception {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
        while (!condition.getAsBoolean() && System.nanoTime() < deadline) {
            Shadows.shadowOf(Looper.getMainLooper()).idle();
            Thread.sleep(10);
        }
        assertTrue(condition.getAsBoolean());
    }

    @Test public void explicitAddAndRemoveNeverInvertTheTarget() throws Exception {
        AtomicReference<String> body = new AtomicReference<>();
        server(chain -> {
            Buffer buffer = new Buffer();
            chain.request().body().writeTo(buffer);
            body.set(buffer.readUtf8());
            return response(chain, 200, "{\"success\":true,\"count\":1}");
        });
        for (boolean blocked : new boolean[]{true, true, false, false}) {
            AtomicReference<Boolean> result = new AtomicReference<>();
            OnlineTagClient.set(app, tag, blocked, identity, generation, restore,
                (saved, stale, retry) -> result.set(saved));
            await(() -> result.get() != null);
            assertTrue(result.get());
            assertEquals(blocked, Queries.TagTable.isBlackListed(tag));
            assertEquals(blocked ? "{\"added\":[42],\"removed\":[]}" : "{\"added\":[],\"removed\":[42]}", body.get());
        }
    }

    @Test public void staleAccountAndRestoreCannotDispatch() throws Exception {
        AtomicInteger calls = new AtomicInteger();
        server(chain -> { calls.incrementAndGet(); throw new IOException("Unexpected request"); });
        for (boolean changedAccount : new boolean[]{false, true}) {
            if (changedAccount) AuthStore.saveApiKey(app, "blacklist-fixture-b", true);
            else { Login.beginOnlineTagsRestore(); Login.endOnlineTagsRestore(); }
            AtomicReference<Boolean> stale = new AtomicReference<>();
            OnlineTagClient.set(app, tag, true, identity, generation, restore,
                (saved, superseded, retry) -> stale.set(superseded));
            await(() -> stale.get() != null);
            assertTrue(stale.get());
        }
        assertEquals(0, calls.get());
    }

    @Test public void identityRoundTripKeepsWriteReservationUntilReconciliation() throws Exception {
        CountDownLatch entered = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        AtomicInteger reads = new AtomicInteger();
        server(chain -> {
            if (chain.request().method().equals("POST")) {
                entered.countDown();
                try { if (!release.await(5, TimeUnit.SECONDS)) throw new IOException("Timed out"); }
                catch (InterruptedException error) { throw new IOException(error); }
                return response(chain, 200, "{\"success\":true,\"count\":1}");
            }
            reads.incrementAndGet();
            return response(chain, 200, "{\"count\":1,\"tags\":[{\"id\":42,\"count\":2,\"name\":\"fixture\",\"type\":\"tag\"}]}");
        });
        AtomicReference<Boolean> stale = new AtomicReference<>();
        OnlineTagClient.set(app, tag, true, identity, generation, restore,
            (saved, superseded, retry) -> stale.set(superseded));
        assertTrue(entered.await(5, TimeUnit.SECONDS));
        AuthStore.saveApiKey(app, "blacklist-fixture-b", true);
        AuthStore.saveApiKey(app, "blacklist-fixture-a", true);
        assertTrue(Login.isOnlineTagMutationPending());
        assertEquals(-1, Login.beginOnlineTagsLoad(app, identity));
        release.countDown();
        await(() -> stale.get() != null && Login.hasCurrentOnlineTags());
        assertTrue(stale.get());
        assertEquals(1, reads.get());
        assertTrue(Queries.TagTable.isBlackListed(tag));
    }

    @Test public void uncertainWriteReconcilesInsteadOfPublishingAssumedMembership() throws Exception {
        server(chain -> chain.request().method().equals("POST")
            ? response(chain, 200, "{\"success\":false}")
            : response(chain, 200, "{\"count\":0,\"tags\":[]}"));
        AtomicReference<Boolean> result = new AtomicReference<>();
        OnlineTagClient.set(app, tag, true, identity, generation, restore,
            (saved, stale, retry) -> result.set(saved));
        await(() -> result.get() != null && Login.hasCurrentOnlineTags());
        assertFalse(result.get());
        assertFalse(Queries.TagTable.isBlackListed(tag));
    }

    @Test public void canceledScopedReadCannotInstallItsResponse() throws Exception {
        CountDownLatch entered = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        server(chain -> {
            entered.countDown();
            try { if (!release.await(5, TimeUnit.SECONDS)) throw new IOException("Timed out"); }
            catch (InterruptedException error) { throw new IOException(error); }
            return response(chain, 200, "{\"count\":1,\"tags\":[{\"id\":42,\"count\":2,\"name\":\"fixture\",\"type\":\"tag\"}]}");
        });
        LoadTags read = new LoadTags(app, identity, generation, restore, null);
        read.start();
        assertTrue(entered.await(5, TimeUnit.SECONDS));
        read.cancelRequest();
        release.countDown();
        read.join(5000);
        assertFalse(read.isAlive());
        assertFalse(Queries.TagTable.isBlackListed(tag));
    }
}
