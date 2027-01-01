package com.theskyc.nreader.loginapi;

import android.content.Context;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.theskyc.nreader.api.ApiRateLimitException;
import com.theskyc.nreader.api.OnlineTagClient;
import com.theskyc.nreader.api.components.Tag;
import com.theskyc.nreader.api.enums.TagStatus;
import com.theskyc.nreader.api.enums.TagType;
import com.theskyc.nreader.settings.ApiAuthInterceptor;
import com.theskyc.nreader.settings.AuthStore;
import com.theskyc.nreader.settings.Global;
import com.theskyc.nreader.settings.Login;
import com.theskyc.nreader.utility.LogUtility;
import com.theskyc.nreader.utility.Utility;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.IOException;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import okhttp3.Request;
import okhttp3.Call;
import okhttp3.Response;
import okhttp3.ResponseBody;

public class LoadTags extends Thread {
    private static final long MAX_RESPONSE_BYTES = 2L * 1024 * 1024;
    private final Context context;
    private final Completion completion;
    private String expectedIdentity;
    private long expectedGeneration;
    private long expectedRestoreGeneration;
    private boolean scoped;
    private volatile boolean canceled;
    private volatile Call requestCall;

    public interface Completion {
        void onComplete(boolean successful, @Nullable ApiRateLimitException rateLimit);
    }

    public LoadTags(@NonNull Context context) {
        this(context, null);
    }

    public LoadTags(@NonNull Context context, Completion completion) {
        this.context = context.getApplicationContext();
        this.completion = completion;
    }

    public LoadTags(@NonNull Context context, String identity, long generation, long restoreGeneration,
                    Completion completion) {
        this(context, completion);
        expectedIdentity = identity;
        expectedGeneration = generation;
        expectedRestoreGeneration = restoreGeneration;
        scoped = true;
    }

    public void cancelRequest() {
        canceled = true;
        Call call = requestCall;
        if (call != null) call.cancel();
    }

    private boolean current() {
        return !canceled && (!scoped || OnlineTagClient.isCurrent(context, expectedIdentity,
            expectedGeneration, expectedRestoreGeneration));
    }

    static List<Tag> parse(@NonNull String json) throws IOException {
        try {
            JSONObject object = new JSONObject(json);
            JSONArray items = object.getJSONArray("tags");
            if (object.getInt("count") != items.length() || items.length() > 10000)
                throw new IOException("Invalid blacklist count");
            List<Tag> tags = new ArrayList<>();
            Set<Integer> ids = new HashSet<>();
            for (int index = 0; index < items.length(); index++) {
                JSONObject item = items.getJSONObject(index);
                int id = item.getInt("id");
                int count = item.getInt("count");
                String name = item.getString("name");
                TagType type = TagType.typeByName(item.getString("type"));
                if (id <= 0 || count < 0 || name.trim().isEmpty() || name.length() > 512
                    || name.indexOf('"') >= 0 || name.indexOf('\\') >= 0
                    || hasControlCharacters(name)
                    || type == TagType.UNKNOWN || !ids.add(id))
                    throw new IOException("Invalid blacklisted tag");
                tags.add(new Tag(name, count, id, type, TagStatus.DEFAULT));
            }
            return tags;
        } catch (JSONException | IllegalArgumentException exception) {
            throw new IOException("Invalid blacklist response", exception);
        }
    }

    private static boolean hasControlCharacters(String value) {
        for (int index = 0; index < value.length(); index++)
            if (Character.isISOControl(value.charAt(index))) return true;
        return false;
    }

    @Override
    public void run() {
        String identity = scoped ? expectedIdentity : AuthStore.activeIdentity(context);
        if (identity == null || !current()) {
            if (completion != null) completion.onComplete(false, null);
            return;
        }
        long revision = Login.beginOnlineTagsLoad(context, identity);
        if (revision < 0) {
            if (completion != null) completion.onComplete(false, null);
            return;
        }
        boolean successful = false;
        ApiRateLimitException rateLimit = null;
        try {
            Request request = new Request.Builder().url(Utility.getAuthenticatedApiBaseUrl(context) + "blacklist")
                .tag(ApiAuthInterceptor.ExpectedIdentity.class,
                    new ApiAuthInterceptor.ExpectedIdentity(identity, this::current)).build();
            requestCall = Global.getClient(context).newCall(request);
            if (!current()) requestCall.cancel();
            try (Response response = requestCall.execute()) {
                ResponseBody body = response.body();
                if (!response.isSuccessful() || body == null) throw new IOException("Blacklist request failed");
                if (body.contentLength() > MAX_RESPONSE_BYTES || body.source().request(MAX_RESPONSE_BYTES + 1))
                    throw new IOException("Blacklist response too large");
                List<Tag> tags = parse(body.source().readUtf8());
                successful = current() && Login.replaceOnlineTags(context, identity, revision, tags);
            }
        } catch (ApiRateLimitException exception) {
            rateLimit = exception;
        } catch (IOException | RuntimeException exception) {
            LogUtility.w("Unable to load online blacklist", exception);
        } finally {
            Login.finishOnlineTagsLoad(revision, successful);
            if (completion != null) completion.onComplete(successful, rateLimit);
        }
    }
}
