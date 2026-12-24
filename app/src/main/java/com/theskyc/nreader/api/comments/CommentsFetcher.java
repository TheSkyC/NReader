// Modified for NReader by TheSkyC (2026); see NOTICE.
package com.theskyc.nreader.api.comments;

import android.content.Context;
import android.util.JsonReader;
import com.theskyc.nreader.api.ApiRateLimitException;
import com.theskyc.nreader.settings.Global;
import com.theskyc.nreader.utility.LogUtility;
import com.theskyc.nreader.utility.Utility;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

import okhttp3.Request;
import okhttp3.OkHttpClient;
import okhttp3.Call;
import okhttp3.Response;
import okhttp3.ResponseBody;

public class CommentsFetcher {
    private static final int MAX_PAGE = 2000;
    private static final int COMMENTS_PER_PAGE = 50;
    private static final long MAX_RESPONSE_BYTES = 2L * 1024 * 1024;
    public interface Callback {
        void onResult(List<Comment> comments, int pages, boolean success, ApiRateLimitException rateLimit);
    }

    public static final class RequestHandle {
        private Callback callback;
        private Call call;
        private boolean canceled;

        private RequestHandle(Callback callback) {
            this.callback = callback;
        }

        public void cancel() {
            Call active;
            synchronized (this) {
                canceled = true;
                callback = null;
                active = call;
            }
            if (active != null) active.cancel();
        }

        private synchronized boolean attach(Call active) {
            if (canceled) {
                active.cancel();
                return false;
            }
            call = active;
            return true;
        }

        private synchronized boolean isCanceled() {
            return canceled;
        }

        private synchronized void complete(List<Comment> result, int pages, boolean success, ApiRateLimitException rateLimit) {
            call = null;
            Callback recipient = callback;
            callback = null;
            if (recipient != null) recipient.onResult(result, pages, success, rateLimit);
        }
    }

    public static RequestHandle fetch(Context context, int id, int page, Callback callback) {
        Context application = context.getApplicationContext();
        return fetch(application, id, page, null, callback);
    }

    static RequestHandle fetch(Context context, int id, int page, OkHttpClient client, Callback callback) {
        RequestHandle handle = new RequestHandle(callback);
        new Thread(() -> {
            List<Comment> result = new ArrayList<>();
            boolean success = false;
            ApiRateLimitException rateLimit = null;
            int pages = 0;
            try {
                Call call = (client == null ? Global.getClient(context) : client).newCall(createRequest(id, page));
                if (!handle.attach(call)) return;
                try (Response response = call.execute()) {
                    if (response.code() == 429) throw new ApiRateLimitException(response.header("Retry-After"));
                    ResponseBody body = response.body();
                    if (!response.isSuccessful() || body == null) throw new IOException("Comment request failed");
                    if (body.contentLength() > MAX_RESPONSE_BYTES || body.source().request(MAX_RESPONSE_BYTES + 1))
                        throw new IOException("Comment response too large");
                    try (JsonReader reader = new JsonReader(body.charStream())) {
                        pages = readPage(reader, result);
                    }
                    success = true;
                }
            } catch (ApiRateLimitException e) {
                rateLimit = e;
                result.clear();
            } catch (IOException | RuntimeException e) {
                if (!handle.isCanceled()) LogUtility.w("Failed to load comments", e);
                result.clear();
            }
            handle.complete(result, pages, success, rateLimit);
        }).start();
        return handle;
    }

    static Request createRequest(int id, int page) {
        if (id <= 0 || page <= 0 || page > MAX_PAGE) throw new IllegalArgumentException("Invalid comment request");
        String url = String.format(Locale.US, Utility.getApiBaseUrl() + "galleries/%d/comments?page=%d&per_page=%d",
            id, page, COMMENTS_PER_PAGE);
        return new Request.Builder().url(url).build();
    }

    static int readPage(JsonReader reader, List<Comment> result) throws IOException {
        int pages = -1;
        boolean hasResult = false;
        reader.beginObject();
        while (reader.hasNext()) {
            switch (reader.nextName()) {
                case "result":
                    reader.beginArray();
                    while (reader.hasNext()) {
                        if (result.size() >= COMMENTS_PER_PAGE) throw new IOException("Too many comments");
                        result.add(new Comment(reader));
                    }
                    reader.endArray();
                    hasResult = true;
                    break;
                case "num_pages":
                    pages = reader.nextInt();
                    break;
                default:
                    reader.skipValue();
            }
        }
        reader.endObject();
        if (!hasResult || pages < 0 || pages > MAX_PAGE) throw new IOException("Invalid comment page");
        return pages;
    }

}
