// Modified for NReader by TheSkyC (2026); see NOTICE.
package com.theskyc.nreader;

import android.content.res.Configuration;
import android.os.Bundle;
import android.util.JsonReader;
import android.util.JsonWriter;
import android.view.MenuItem;
import android.view.View;
import android.widget.EditText;

import androidx.annotation.NonNull;
import androidx.appcompat.app.ActionBar;
import androidx.appcompat.widget.Toolbar;
import androidx.recyclerview.widget.DividerItemDecoration;

import com.theskyc.nreader.adapters.CommentAdapter;
import com.theskyc.nreader.api.comments.Comment;
import com.theskyc.nreader.api.comments.CommentMutationClient;
import com.theskyc.nreader.api.comments.CommentsFetcher;
import com.theskyc.nreader.components.activities.BaseActivity;
import com.theskyc.nreader.components.feedback.FeedbackCenter;
import com.theskyc.nreader.components.feedback.FeedbackMessage;
import com.theskyc.nreader.settings.Global;
import com.theskyc.nreader.settings.Login;
import com.theskyc.nreader.utility.Utility;
import com.google.android.material.textfield.TextInputLayout;

import java.lang.ref.WeakReference;
import java.io.IOException;
import java.io.StringWriter;
import java.util.List;
import java.util.Locale;
import java.util.Objects;

import okhttp3.Call;
import okhttp3.Callback;
import okhttp3.MediaType;
import okhttp3.Request;
import okhttp3.RequestBody;
import okhttp3.Response;
import okhttp3.ResponseBody;


public class CommentActivity extends BaseActivity {
    @Override
    protected int getBlackThemeStyle() {
        return R.style.AppTheme_Material3_Black;
    }

    private static final int MINIUM_MESSAGE_LENGHT = 10;
    private static final long MAX_COMMENT_RESPONSE_BYTES = 64L * 1024;
    private CommentAdapter adapter;
    private CommentsFetcher.RequestHandle commentsRequest;
    private int commentsPage;
    private int commentsPages;
    private boolean commentsLoading;
    private int galleryId = -1;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        //Global.initActivity(this);
        setContentView(R.layout.activity_comment);
        Toolbar toolbar = findViewById(R.id.toolbar);
        setSupportActionBar(toolbar);
        ActionBar actionBar = Objects.requireNonNull(getSupportActionBar());
        actionBar.setDisplayHomeAsUpEnabled(true);
        actionBar.setDisplayShowTitleEnabled(true);
        actionBar.setTitle(R.string.comments);
        findViewById(R.id.page_switcher).setVisibility(View.GONE);
        galleryId = getIntent().getIntExtra(getPackageName() + ".GALLERYID", -1);
        if (galleryId == -1) {
            finish();
            return;
        }
        recycler = findViewById(R.id.recycler);
        refresher = findViewById(R.id.refresher);
        refresher.setOnRefreshListener(() -> loadComments(galleryId, 1, true));
        EditText commentText = findViewById(R.id.commentText);
        findViewById(R.id.card).setVisibility(Login.isLogged() ? View.VISIBLE : View.GONE);
        findViewById(R.id.sendButton).setOnClickListener(v -> {
            if (commentText.getText().toString().length() < MINIUM_MESSAGE_LENGHT) {
                FeedbackCenter.show(this, new FeedbackMessage(getResources().getQuantityString(
                    R.plurals.minimum_comment_length, MINIUM_MESSAGE_LENGHT, MINIUM_MESSAGE_LENGHT),
                    FeedbackMessage.Category.WARNING, FeedbackMessage.Priority.ROUTINE,
                    "comment-minimum-length", 3000, false, null, null));
                return;
            }
            String submitUrl = String.format(Locale.US, Utility.getApiBaseUrl() + "galleries/%d/comments", galleryId);
            String requestString = createRequestString(commentText.getText().toString());
            commentText.setText("");
            RequestBody body = RequestBody.create(requestString, MediaType.get("application/json"));
            CommentMutationClient.noAutomaticMutationReplay(Global.getClient(this))
                .newCall(new Request.Builder().url(submitUrl).post(body).build())
                .enqueue(new Callback() {
                @Override
                public void onFailure(@NonNull Call call, @NonNull IOException e) {
                }

                @Override
                public void onResponse(@NonNull Call call, @NonNull Response response) throws IOException {
                    try (response) {
                        Comment comment = readCommentResponse(response);
                        if (adapter != null) adapter.addComment(comment);
                    }
                }
            });
        });
        // TODO: deactivated feature until fixed
        findViewById(R.id.sendButton).setClickable(false);
        findViewById(R.id.sendButton).setEnabled(false);
        commentText.setEnabled(false);
        ((TextInputLayout) findViewById(R.id.comment_input)).setHelperText(getString(R.string.comment_feature_unavailable));
        // TODO: end
        changeLayout(getResources().getConfiguration().orientation == Configuration.ORIENTATION_LANDSCAPE);
        recycler.addItemDecoration(new DividerItemDecoration(this, DividerItemDecoration.VERTICAL));
        refresher.setRefreshing(true);
        loadComments(galleryId, 1, true);
    }

    public void setAdapter(CommentAdapter adapter) {
        this.adapter = adapter;
    }

    static Comment readCommentResponse(Response response) throws IOException {
        if (!response.isSuccessful()) throw new IOException("Comment submission failed");
        ResponseBody body = response.body();
        if (body == null) throw new IOException("Comment response body is unavailable");
        if (body.contentLength() > MAX_COMMENT_RESPONSE_BYTES
            || body.source().request(MAX_COMMENT_RESPONSE_BYTES + 1)
                && body.source().getBuffer().size() > MAX_COMMENT_RESPONSE_BYTES)
            throw new IOException("Comment response too large");
        try (JsonReader reader = new JsonReader(body.charStream())) {
            return new Comment(reader);
        }
    }

    private void loadComments(int id, int page, boolean reset) {
        if (id <= 0) return;
        if (commentsLoading) {
            if (!reset || commentsRequest == null) return;
            commentsRequest.cancel();
            commentsRequest = null;
            commentsLoading = false;
        }
        commentsLoading = true;
        if (adapter != null) adapter.setLoadMore(page < commentsPages, true, () -> loadComments(id, page + 1, false));
        commentsRequest = CommentsFetcher.fetch(this, id, page,
            new CommentsResultCallback(this, id, page, reset));
    }

    private void applyCommentsResult(int id, int page, boolean reset, List<Comment> comments,
                                     int pages, boolean success,
                                     com.theskyc.nreader.api.ApiRateLimitException rateLimit) {
        commentsRequest = null;
        commentsLoading = false;
        refresher.setRefreshing(false);
        if (!success) {
            String message = getString(R.string.gallery_comments_failed);
            if (rateLimit != null) {
                long wait = rateLimit.getRetryAfterMillis();
                if (wait > 0 && wait <= 7L * 24 * 60 * 60 * 1000) {
                    String time = android.text.format.DateUtils.formatDateTime(this,
                        System.currentTimeMillis() + wait, android.text.format.DateUtils.FORMAT_SHOW_DATE
                            | android.text.format.DateUtils.FORMAT_SHOW_TIME);
                    message = getString(R.string.api_rate_limited_until, time);
                } else message = getString(R.string.api_rate_limited);
            }
            FeedbackCenter.show(this, new FeedbackMessage(message, FeedbackMessage.Category.ERROR,
                FeedbackMessage.Priority.NORMAL, "comments-load", 5000, false, null, null));
            if (adapter != null) adapter.setLoadMore(commentsPage < commentsPages, false,
                () -> loadComments(id, commentsPage + 1, false));
            return;
        }
        commentsPage = page;
        commentsPages = pages;
        if (reset || adapter == null) {
            adapter = new CommentAdapter(this, comments);
            recycler.setAdapter(adapter);
        } else adapter.addComments(comments);
        adapter.setLoadMore(commentsPage < commentsPages, false,
            () -> loadComments(id, commentsPage + 1, false));
    }

    private static final class CommentsResultCallback implements CommentsFetcher.Callback {
        private final WeakReference<CommentActivity> activity;
        private final int id;
        private final int page;
        private final boolean reset;

        CommentsResultCallback(CommentActivity activity, int id, int page, boolean reset) {
            this.activity = new WeakReference<>(activity);
            this.id = id;
            this.page = page;
            this.reset = reset;
        }

        @Override
        public void onResult(List<Comment> comments, int pages, boolean success,
                             com.theskyc.nreader.api.ApiRateLimitException rateLimit) {
            CommentActivity target = activity.get();
            if (target == null) return;
            target.runOnUiThread(() -> {
                if (!target.isFinishing() && !target.isDestroyed())
                    target.applyCommentsResult(id, page, reset, comments, pages, success, rateLimit);
            });
        }
    }

    @Override
    protected void onDestroy() {
        if (commentsRequest != null) commentsRequest.cancel();
        super.onDestroy();
    }

    private String createRequestString(String text) {
        try (StringWriter writer = new StringWriter();
             JsonWriter json = new JsonWriter(writer)) {
            json.beginObject();
            json.name("body").value(text);
            // TODO: this now needs pow and captcha
            json.endObject();
            return writer.toString();
        } catch (IOException ignore) {
        }
        return "";
    }

    @Override
    protected int getPortraitColumnCount() {
        return 1;
    }

    @Override
    protected int getLandscapeColumnCount() {
        return 2;
    }

    @Override
    public boolean onOptionsItemSelected(MenuItem item) {
        if (item.getItemId() == android.R.id.home) {
            getOnBackPressedDispatcher().onBackPressed();
            return true;
        }
        return super.onOptionsItemSelected(item);
    }
}
