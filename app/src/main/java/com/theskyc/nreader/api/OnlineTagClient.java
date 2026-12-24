package com.theskyc.nreader.api;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.util.JsonWriter;

import androidx.annotation.NonNull;

import com.theskyc.nreader.api.components.Tag;
import com.theskyc.nreader.loginapi.LoadTags;
import com.theskyc.nreader.settings.ApiAuthInterceptor;
import com.theskyc.nreader.settings.AuthStore;
import com.theskyc.nreader.settings.Global;
import com.theskyc.nreader.settings.Login;
import com.theskyc.nreader.utility.Utility;

import org.json.JSONException;
import org.json.JSONObject;

import java.io.IOException;
import java.io.StringWriter;
import java.util.Objects;

import okhttp3.Call;
import okhttp3.Callback;
import okhttp3.MediaType;
import okhttp3.Request;
import okhttp3.RequestBody;
import okhttp3.Response;

/** Account-scoped explicit blacklist commands shared by tag entry points. */
public final class OnlineTagClient {
    public interface Completion {
        void complete(boolean saved, boolean superseded, long retryAfterMillis);
    }

    private static final Handler MAIN = new Handler(Looper.getMainLooper());

    private OnlineTagClient() { }

    public static boolean isCurrent(Context context, String identity, long generation, long restoreGeneration) {
        return identity != null && generation == AuthStore.identityGeneration()
            && Objects.equals(identity, AuthStore.activeIdentity(context))
            && restoreGeneration == Login.onlineTagsRestoreGeneration() && !Login.isRestoringTagData();
    }

    public static void set(Context context, Tag tag, boolean blocked, String identity,
                           long generation, long restoreGeneration, Completion completion) {
        Context app = context.getApplicationContext();
        long operation;
        synchronized (Login.class) {
            if (!isCurrent(app, identity, generation, restoreGeneration)) {
                deliver(completion, false, true, -1);
                return;
            }
            if (tag.getId() <= 0 || tag.getType() == null || tag.getType().getId() <= 0) {
                deliver(completion, false, false, -1);
                return;
            }
            operation = Login.beginOnlineTagMutation(app, identity);
        }
        if (operation < 0) {
            deliver(completion, false, false, -1);
            return;
        }
        try {
            StringWriter body = new StringWriter();
            try (JsonWriter json = new JsonWriter(body)) {
                json.beginObject().name("added").beginArray();
                if (blocked) json.value(tag.getId());
                json.endArray().name("removed").beginArray();
                if (!blocked) json.value(tag.getId());
                json.endArray().endObject();
            }
            Request request = new Request.Builder().url(Utility.getAuthenticatedApiBaseUrl(app) + "blacklist")
                .post(RequestBody.create(body.toString(), MediaType.get("application/json")))
                .tag(ApiAuthInterceptor.ExpectedIdentity.class, new ApiAuthInterceptor.ExpectedIdentity(identity,
                    () -> isCurrent(app, identity, generation, restoreGeneration)
                        && Login.isOnlineTagMutationCurrent(app, identity, operation))).build();
            Global.getClient(app).newBuilder().retryOnConnectionFailure(false)
                .followRedirects(false).followSslRedirects(false).build().newCall(request).enqueue(new Callback() {
                    @Override public void onFailure(@NonNull Call call, @NonNull IOException error) {
                        failed(app, identity, generation, restoreGeneration, operation, completion,
                            error instanceof ApiRateLimitException
                                ? Math.max(0, ((ApiRateLimitException) error).getRetryAfterMillis()) : -1);
                    }

                    @Override public void onResponse(@NonNull Call call, @NonNull Response response) {
                        try (response) {
                            if (response.code() == 429) {
                                failed(app, identity, generation, restoreGeneration, operation, completion,
                                    Math.max(0, ApiRateLimiter.parseRetryAfter(response.header("Retry-After"),
                                        System.currentTimeMillis())));
                                return;
                            }
                            if (!response.isSuccessful() || response.body() == null
                                || response.body().contentLength() > 65536
                                || response.body().source().request(65537)) throw new IOException("Blacklist update failed");
                            JSONObject result = new JSONObject(response.body().source().readUtf8());
                            if (!(result.opt("success") instanceof Boolean) || !result.getBoolean("success")
                                || result.getInt("count") < 0) throw new IOException("Blacklist update rejected");
                            boolean saved = isCurrent(app, identity, generation, restoreGeneration)
                                && Login.finishOnlineTagMutation(app, identity, operation, tag, blocked);
                            if (!saved) {
                                Login.invalidateOnlineTags(identity, operation);
                                reconcile(app, identity);
                            }
                            deliver(completion, saved, !isCurrent(app, identity, generation, restoreGeneration), -1);
                        } catch (IOException | JSONException | RuntimeException exception) {
                            failed(app, identity, generation, restoreGeneration, operation, completion, -1);
                        }
                    }
                });
        } catch (IOException | RuntimeException exception) {
            failed(app, identity, generation, restoreGeneration, operation, completion, -1);
        }
    }

    private static void failed(Context context, String identity, long generation, long restoreGeneration,
                               long operation, Completion completion, long retryAfterMillis) {
        boolean invalidated = Login.invalidateOnlineTags(identity, operation);
        boolean current = isCurrent(context, identity, generation, restoreGeneration);
        if (invalidated) reconcile(context, identity);
        deliver(completion, false, !current, retryAfterMillis);
    }

    private static void reconcile(Context context, String identity) {
        long generation = AuthStore.identityGeneration();
        if (Objects.equals(identity, AuthStore.activeIdentity(context)) && !Login.isRestoringTagData())
            new LoadTags(context, identity, generation,
                Login.onlineTagsRestoreGeneration(), null).start();
    }

    private static void deliver(Completion completion, boolean saved, boolean superseded, long retryAfterMillis) {
        MAIN.post(() -> completion.complete(saved, superseded, retryAfterMillis));
    }
}
