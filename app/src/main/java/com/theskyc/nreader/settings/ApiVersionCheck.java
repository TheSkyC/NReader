// NReader modifications by TheSkyC (2026); see NOTICE.
package com.theskyc.nreader.settings;

import android.content.Context;
import android.util.JsonReader;
import android.util.JsonToken;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.TimeUnit;

import okhttp3.Call;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.Response;
import okhttp3.ResponseBody;

/** Reads an informational version from the fixed official OpenAPI source. */
public final class ApiVersionCheck {
    public static final String SOURCE = "https://nhentai.net/api/v2/openapi.json";
    private static final int MAX_BYTES = 4 * 1024 * 1024;
    private final OkHttpClient client;
    private final Context context;

    ApiVersionCheck() {
        this(new OkHttpClient.Builder().followRedirects(false).followSslRedirects(false)
            .connectTimeout(10, TimeUnit.SECONDS).readTimeout(15, TimeUnit.SECONDS)
            .callTimeout(30, TimeUnit.SECONDS).build());
    }

    public ApiVersionCheck(Context context) {
        this.context = context.getApplicationContext();
        this.client = null;
    }

    ApiVersionCheck(OkHttpClient client) {
        this.client = client;
        this.context = null;
    }

    public static String bundledVersion(Context context) throws IOException {
        try (InputStream input = context.getApplicationContext().getAssets().open(SearchRatePolicy.ASSET)) {
            return SearchRatePolicy.read(input).openApiVersion;
        }
    }

    public static int bundledPolicyVersion(Context context) throws IOException {
        try (InputStream input = context.getApplicationContext().getAssets().open(SearchRatePolicy.ASSET)) {
            return SearchRatePolicy.read(input).policyVersion;
        }
    }

    public Call newCall() {
        OkHttpClient requestClient = client;
        if (requestClient == null) {
            requestClient = Global.applyProxy(context, new OkHttpClient.Builder())
                .followRedirects(false).followSslRedirects(false)
                .connectTimeout(10, TimeUnit.SECONDS).readTimeout(15, TimeUnit.SECONDS)
                .callTimeout(30, TimeUnit.SECONDS).build();
        }
        return requestClient.newCall(new Request.Builder().url(SOURCE).header("Accept", "application/json").build());
    }

    public String execute(Call call) throws IOException {
        try (Response response = call.execute()) {
            if (!response.isSuccessful()) throw new HttpStatusException(response.code());
            ResponseBody body = response.body();
            if (body == null || body.contentLength() > MAX_BYTES)
                throw new InvalidDocumentException("Invalid API document size");
            return readVersion(body.byteStream());
        }
    }

    static String readVersion(InputStream input) throws IOException {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        byte[] buffer = new byte[8192];
        int count;
        while ((count = input.read(buffer)) != -1) {
            if (count > MAX_BYTES - bytes.size()) throw new InvalidDocumentException("API document exceeds size limit");
            bytes.write(buffer, 0, count);
        }
        try (JsonReader reader = new JsonReader(new InputStreamReader(
            new ByteArrayInputStream(bytes.toByteArray()), StandardCharsets.UTF_8.newDecoder()))) {
            reader.setLenient(false);
            reader.beginObject();
            String openapi = null;
            String version = null;
            String title = null;
            boolean infoSeen = false;
            boolean pathsSeen = false;
            while (reader.hasNext()) {
                String name = reader.nextName();
                if ("openapi".equals(name)) {
                    if (openapi != null || reader.peek() != JsonToken.STRING)
                        throw new InvalidDocumentException("Invalid OpenAPI field");
                    openapi = reader.nextString();
                } else if ("info".equals(name)) {
                    if (infoSeen || reader.peek() != JsonToken.BEGIN_OBJECT)
                        throw new InvalidDocumentException("Invalid OpenAPI info");
                    infoSeen = true;
                    reader.beginObject();
                    while (reader.hasNext()) {
                        String infoField = reader.nextName();
                        if ("version".equals(infoField)) {
                            if (version != null || reader.peek() != JsonToken.STRING)
                                throw new InvalidDocumentException("Invalid API version");
                            version = reader.nextString();
                        } else if ("title".equals(infoField)) {
                            if (title != null || reader.peek() != JsonToken.STRING)
                                throw new InvalidDocumentException("Invalid API title");
                            title = reader.nextString();
                        } else reader.skipValue();
                    }
                    reader.endObject();
                } else if ("paths".equals(name)) {
                    if (pathsSeen || reader.peek() != JsonToken.BEGIN_OBJECT)
                        throw new InvalidDocumentException("Invalid OpenAPI paths");
                    pathsSeen = true;
                    reader.skipValue();
                } else reader.skipValue();
            }
            reader.endObject();
            if (reader.peek() != JsonToken.END_DOCUMENT || openapi == null
                || !openapi.matches("3\\.[0-9]+\\.[0-9]+") || !pathsSeen || title == null
                || title.trim().isEmpty() || version == null
                || !version.matches("[0-9A-Za-z.+_-]{1,80}"))
                throw new InvalidDocumentException("Invalid OpenAPI document");
            return version;
        } catch (IllegalStateException | IOException exception) {
            if (exception instanceof InvalidDocumentException) throw (InvalidDocumentException) exception;
            throw new InvalidDocumentException("Invalid OpenAPI document", exception);
        }
    }

    public static final class InvalidDocumentException extends IOException {
        InvalidDocumentException(String message) { super(message); }
        InvalidDocumentException(String message, Throwable cause) { super(message, cause); }
    }

    public static final class HttpStatusException extends IOException {
        public final int statusCode;

        HttpStatusException(int statusCode) {
            super("API version check returned HTTP " + statusCode);
            this.statusCode = statusCode;
        }
    }
}
