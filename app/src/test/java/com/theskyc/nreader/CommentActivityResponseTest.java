package com.theskyc.nreader;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertThrows;

import android.app.Application;

import com.theskyc.nreader.api.comments.Comment;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

import okhttp3.Protocol;
import okhttp3.Request;
import okhttp3.Response;
import okhttp3.ResponseBody;
import okio.BufferedSource;
import okio.Buffer;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28, application = Application.class)
public class CommentActivityResponseTest {
    private static final Request REQUEST = new Request.Builder().url("https://nhentai.net/comments").build();

    @Test public void acceptsOnlySuccessfulBoundedCommentResponses() throws Exception {
        try (Response response = response(200, "{\"id\":7,\"post_date\":1,\"body\":\"Hello there\","
            + "\"poster\":{\"id\":5}}")) {
            Comment comment = CommentActivity.readCommentResponse(response);
            assertEquals(7, comment.getId());
        }
    }

    @Test public void rejectsHttpErrorsAndOversizedBodies() {
        try (Response error = response(500, "server error")) {
            assertThrows(java.io.IOException.class, () -> CommentActivity.readCommentResponse(error));
        }
        StringBuilder oversized = new StringBuilder(65537);
        for (int index = 0; index < 65537; index++) oversized.append('x');
        try (Response response = response(200, oversized.toString())) {
            assertThrows(java.io.IOException.class, () -> CommentActivity.readCommentResponse(response));
        }
    }

    @Test public void rejectsOversizedUnknownLengthBodyWhileStreaming() {
        StringBuilder oversized = new StringBuilder(65537);
        for (int index = 0; index < 65537; index++) oversized.append('x');
        ResponseBody body = new ResponseBody() {
            private final BufferedSource source = new Buffer().writeUtf8(oversized.toString());
            @Override public okhttp3.MediaType contentType() { return null; }
            @Override public long contentLength() { return -1; }
            @Override public BufferedSource source() { return source; }
        };
        try (Response response = new Response.Builder().request(REQUEST).protocol(Protocol.HTTP_1_1)
            .code(200).message("test").body(body).build()) {
            assertThrows(java.io.IOException.class, () -> CommentActivity.readCommentResponse(response));
        }
    }

    private static Response response(int code, String body) {
        return new Response.Builder().request(REQUEST).protocol(Protocol.HTTP_1_1)
            .code(code).message("test").body(ResponseBody.create(body, null)).build();
    }
}
