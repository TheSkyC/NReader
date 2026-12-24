// NReader modifications by TheSkyC (2026); see NOTICE.
package com.theskyc.nreader.settings;

import android.util.JsonReader;
import android.util.JsonToken;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.HashMap;
import java.util.Collections;
import java.util.Map;

/** The reviewed, bundled API operation policies. */
final class SearchRatePolicy {
    static final String ASSET = "api-rate-policy.json";
    private static final int MAX_BYTES = 8192;
    private static final String SOURCE = "https://nhentai.net/api/v2/openapi.json";
    private static final String VERSION_PATTERN = "[0-9A-Za-z.+_-]{1,80}";

    final int anonymousLimit;
    final int authenticatedLimit;
    final long windowMillis;
    final int policyVersion;
    final String openApiVersion;
    final String rateLimitSourceVersion;
    final long mutation429FallbackWindowMillis;
    final int detailAnonymousLimit;
    final int detailAuthenticatedLimit;
    final long detailWindowMillis;
    final int listAnonymousLimit;
    final int listAuthenticatedLimit;
    final long listWindowMillis;
    final int randomAnonymousLimit;
    final int randomAuthenticatedLimit;
    final long randomWindowMillis;
    final int commentsAnonymousLimit;
    final int commentsAuthenticatedLimit;
    final long commentsWindowMillis;
    final int archiveIpLimit;
    final int archiveUserLimit;
    final int archiveKeyOwnerLimit;
    final long archiveWindowMillis;
    final int tagIdsLimit;
    final long tagIdsWindowMillis;
    final Map<String, OperationLimit> accountReadOperations;

    static final class OperationLimit {
        final int limit;
        final long windowMillis;

        OperationLimit(int limit, int windowSeconds) {
            this.limit = limit;
            this.windowMillis = windowSeconds * 1000L;
        }
    }

    SearchRatePolicy(int anonymousLimit, int authenticatedLimit, int windowSeconds,
                     int detailAnonymousLimit, int detailAuthenticatedLimit, int detailWindowSeconds,
                     int listAnonymousLimit, int listAuthenticatedLimit, int listWindowSeconds,
                     int randomAnonymousLimit, int randomAuthenticatedLimit, int randomWindowSeconds,
                     int commentsAnonymousLimit, int commentsAuthenticatedLimit, int commentsWindowSeconds,
                     int archiveIpLimit, int archiveUserLimit, int archiveKeyOwnerLimit, int archiveWindowSeconds,
                     int tagIdsLimit, int tagIdsWindowSeconds,
                     int policyVersion, String openApiVersion) {
        this(anonymousLimit, authenticatedLimit, windowSeconds,
            detailAnonymousLimit, detailAuthenticatedLimit, detailWindowSeconds,
            listAnonymousLimit, listAuthenticatedLimit, listWindowSeconds,
            randomAnonymousLimit, randomAuthenticatedLimit, randomWindowSeconds,
            commentsAnonymousLimit, commentsAuthenticatedLimit, commentsWindowSeconds,
            archiveIpLimit, archiveUserLimit, archiveKeyOwnerLimit, archiveWindowSeconds,
            tagIdsLimit, tagIdsWindowSeconds, policyVersion, openApiVersion, openApiVersion,
            defaultAccountReadOperations(), 60);
    }

    private SearchRatePolicy(int anonymousLimit, int authenticatedLimit, int windowSeconds,
                     int detailAnonymousLimit, int detailAuthenticatedLimit, int detailWindowSeconds,
                     int listAnonymousLimit, int listAuthenticatedLimit, int listWindowSeconds,
                     int randomAnonymousLimit, int randomAuthenticatedLimit, int randomWindowSeconds,
                     int commentsAnonymousLimit, int commentsAuthenticatedLimit, int commentsWindowSeconds,
                     int archiveIpLimit, int archiveUserLimit, int archiveKeyOwnerLimit, int archiveWindowSeconds,
                     int tagIdsLimit, int tagIdsWindowSeconds,
                     int policyVersion, String openApiVersion, String rateLimitSourceVersion,
                     Map<String, OperationLimit> accountReadOperations, int mutation429FallbackSeconds) {
        this.anonymousLimit = anonymousLimit;
        this.authenticatedLimit = authenticatedLimit;
        this.windowMillis = windowSeconds * 1000L;
        this.policyVersion = policyVersion;
        this.openApiVersion = openApiVersion;
        this.rateLimitSourceVersion = rateLimitSourceVersion;
        this.mutation429FallbackWindowMillis = mutation429FallbackSeconds * 1000L;
        this.detailAnonymousLimit = detailAnonymousLimit;
        this.detailAuthenticatedLimit = detailAuthenticatedLimit;
        this.detailWindowMillis = detailWindowSeconds * 1000L;
        this.listAnonymousLimit = listAnonymousLimit;
        this.listAuthenticatedLimit = listAuthenticatedLimit;
        this.listWindowMillis = listWindowSeconds * 1000L;
        this.randomAnonymousLimit = randomAnonymousLimit;
        this.randomAuthenticatedLimit = randomAuthenticatedLimit;
        this.randomWindowMillis = randomWindowSeconds * 1000L;
        this.commentsAnonymousLimit = commentsAnonymousLimit;
        this.commentsAuthenticatedLimit = commentsAuthenticatedLimit;
        this.commentsWindowMillis = commentsWindowSeconds * 1000L;
        this.archiveIpLimit = archiveIpLimit;
        this.archiveUserLimit = archiveUserLimit;
        this.archiveKeyOwnerLimit = archiveKeyOwnerLimit;
        this.archiveWindowMillis = archiveWindowSeconds * 1000L;
        this.tagIdsLimit = tagIdsLimit;
        this.tagIdsWindowMillis = tagIdsWindowSeconds * 1000L;
        this.accountReadOperations = Collections.unmodifiableMap(new HashMap<>(accountReadOperations));
    }

    private static Map<String, OperationLimit> defaultAccountReadOperations() {
        Map<String, OperationLimit> operations = new HashMap<>();
        operations.put("favorite-check", new OperationLimit(15, 60));
        operations.put("favorites", new OperationLimit(15, 60));
        operations.put("favorites-random", new OperationLimit(15, 60));
        operations.put("blacklist", new OperationLimit(15, 60));
        operations.put("blacklist-ids", new OperationLimit(45, 60));
        operations.put("user-profile", new OperationLimit(45, 60));
        return operations;
    }

    SearchRatePolicy(int anonymousLimit, int authenticatedLimit, int windowSeconds,
                     int detailAnonymousLimit, int detailAuthenticatedLimit, int detailWindowSeconds,
                     int listAnonymousLimit, int listAuthenticatedLimit, int listWindowSeconds,
                     int randomAnonymousLimit, int randomAuthenticatedLimit, int randomWindowSeconds,
                     int commentsAnonymousLimit, int commentsAuthenticatedLimit, int commentsWindowSeconds,
                     int archiveIpLimit, int archiveUserLimit, int archiveKeyOwnerLimit, int archiveWindowSeconds,
                     int policyVersion, String openApiVersion) {
        this(anonymousLimit, authenticatedLimit, windowSeconds,
            detailAnonymousLimit, detailAuthenticatedLimit, detailWindowSeconds,
            listAnonymousLimit, listAuthenticatedLimit, listWindowSeconds,
            randomAnonymousLimit, randomAuthenticatedLimit, randomWindowSeconds,
            commentsAnonymousLimit, commentsAuthenticatedLimit, commentsWindowSeconds,
            archiveIpLimit, archiveUserLimit, archiveKeyOwnerLimit, archiveWindowSeconds,
            15, 60, policyVersion, openApiVersion);
    }

    static SearchRatePolicy read(InputStream input) throws IOException {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        byte[] buffer = new byte[1024];
        int count;
        while ((count = input.read(buffer)) != -1) {
            if (bytes.size() + count > MAX_BYTES) throw new IOException("API policy exceeds size limit");
            bytes.write(buffer, 0, count);
        }
        try (JsonReader reader = new JsonReader(new InputStreamReader(
            new java.io.ByteArrayInputStream(bytes.toByteArray()), StandardCharsets.UTF_8.newDecoder()))) {
            reader.setLenient(false);
            Map<String, Object> root = readObject(reader, false);
            if (reader.peek() != JsonToken.END_DOCUMENT) throw new IOException("Trailing API policy data");
            requireKeys(root, "schema", "policy_version", "source", "openapi_version",
                "rate_limit_source_version", "reviewed_at",
                "mutation_429_fallback_seconds", "operation", "detail_operation", "list_operation", "random_operation", "comments_operation", "archive_operation",
                "tag_ids_operation", "favorite_check_operation", "favorites_operation", "favorites_random_operation",
                "blacklist_operation", "blacklist_ids_operation", "user_profile_operation");
            if (number(root, "schema", 11, 11) != 11 || !SOURCE.equals(string(root, "source")))
                throw new IOException("Unsupported API policy");
            int policyVersion = number(root, "policy_version", 1, Integer.MAX_VALUE);
            String version = string(root, "openapi_version");
            String rateLimitSourceVersion = string(root, "rate_limit_source_version");
            if (!version.matches(VERSION_PATTERN) || !rateLimitSourceVersion.matches(VERSION_PATTERN))
                throw new IOException("Invalid API baseline version");
            try {
                String reviewedAt = string(root, "reviewed_at");
                if (!reviewedAt.matches("[0-9]{4}-[0-9]{2}-[0-9]{2}")
                    || !LocalDate.parse(reviewedAt).toString().equals(reviewedAt))
                    throw new IOException("Invalid API policy review date");
            } catch (DateTimeParseException error) {
                throw new IOException("Invalid API policy review date", error);
            }
            Object operationValue = root.get("operation");
            if (!(operationValue instanceof Map)) throw new IOException("Invalid API policy operation");
            @SuppressWarnings("unchecked") Map<String, Object> operation = (Map<String, Object>) operationValue;
            requireKeys(operation, "method", "path", "scope", "window_seconds",
                "anonymous_limit", "authenticated_limit");
            if (!"GET".equals(string(operation, "method"))
                || !"/api/v2/search".equals(string(operation, "path"))
                || !"ip".equals(string(operation, "scope")))
                throw new IOException("Unsupported API policy operation");
            int window = number(operation, "window_seconds", 1, 86400);
            int anonymous = number(operation, "anonymous_limit", 1, 10000);
            int authenticated = number(operation, "authenticated_limit", 1, 10000);
            Object detailValue = root.get("detail_operation");
            if (!(detailValue instanceof Map)) throw new IOException("Invalid detail policy operation");
            @SuppressWarnings("unchecked") Map<String, Object> detail = (Map<String, Object>) detailValue;
            requireKeys(detail, "method", "path", "scope", "window_seconds", "anonymous_limit", "authenticated_limit");
            if (!"GET".equals(string(detail, "method"))
                || !"/api/v2/galleries/{gallery_id}".equals(string(detail, "path"))
                || !"ip".equals(string(detail, "scope")))
                throw new IOException("Unsupported detail policy operation");
            Object listValue = root.get("list_operation");
            if (!(listValue instanceof Map)) throw new IOException("Invalid list policy operation");
            @SuppressWarnings("unchecked") Map<String, Object> list = (Map<String, Object>) listValue;
            requireKeys(list, "method", "path", "scope", "window_seconds", "anonymous_limit", "authenticated_limit");
            if (!"GET".equals(string(list, "method"))
                || !"/api/v2/galleries".equals(string(list, "path"))
                || !"ip".equals(string(list, "scope")))
                throw new IOException("Unsupported list policy operation");
            Object randomValue = root.get("random_operation");
            if (!(randomValue instanceof Map)) throw new IOException("Invalid random policy operation");
            @SuppressWarnings("unchecked") Map<String, Object> random = (Map<String, Object>) randomValue;
            requireKeys(random, "method", "path", "scope", "window_seconds", "anonymous_limit", "authenticated_limit");
            if (!"GET".equals(string(random, "method"))
                || !"/api/v2/galleries/random".equals(string(random, "path"))
                || !"ip".equals(string(random, "scope")))
                throw new IOException("Unsupported random policy operation");
            Object commentsValue = root.get("comments_operation");
            if (!(commentsValue instanceof Map)) throw new IOException("Invalid comments policy operation");
            @SuppressWarnings("unchecked") Map<String, Object> comments = (Map<String, Object>) commentsValue;
            requireKeys(comments, "method", "path", "scope", "window_seconds", "anonymous_limit", "authenticated_limit");
            if (!"GET".equals(string(comments, "method"))
                || !"/api/v2/galleries/{gallery_id}/comments".equals(string(comments, "path"))
                || !"ip".equals(string(comments, "scope")))
                throw new IOException("Unsupported comments policy operation");
            Object archiveValue = root.get("archive_operation");
            if (!(archiveValue instanceof Map)) throw new IOException("Invalid archive policy operation");
            @SuppressWarnings("unchecked") Map<String, Object> archive = (Map<String, Object>) archiveValue;
            requireKeys(archive, "method", "path", "format", "window_seconds", "ip_limit", "user_limit", "key_owner_limit");
            if (!"POST".equals(string(archive, "method"))
                || !"/api/v2/galleries/{gallery_id}/download".equals(string(archive, "path"))
                || !"zip|cbz".equals(string(archive, "format")))
                throw new IOException("Unsupported archive policy operation");
            Object tagIdsValue = root.get("tag_ids_operation");
            if (!(tagIdsValue instanceof Map)) throw new IOException("Invalid tag ID policy operation");
            @SuppressWarnings("unchecked") Map<String, Object> tagIds = (Map<String, Object>) tagIdsValue;
            requireKeys(tagIds, "method", "path", "scope", "window_seconds", "limit");
            if (!"GET".equals(string(tagIds, "method"))
                || !"/api/v2/tags/ids".equals(string(tagIds, "path"))
                || !"ip".equals(string(tagIds, "scope")))
                throw new IOException("Unsupported tag ID policy operation");
            Map<String, OperationLimit> accountReadOperations = new HashMap<>();
            accountReadOperations.put("favorite-check", readAccountOperation(root, "favorite_check_operation",
                "/api/v2/galleries/{gallery_id}/favorite", "user|key_owner"));
            accountReadOperations.put("favorites", readAccountOperation(root, "favorites_operation",
                "/api/v2/favorites", "user|key_owner"));
            accountReadOperations.put("favorites-random", readAccountOperation(root, "favorites_random_operation",
                "/api/v2/favorites/random", "user|key_owner"));
            accountReadOperations.put("blacklist", readAccountOperation(root, "blacklist_operation",
                "/api/v2/blacklist", "user|key_owner"));
            accountReadOperations.put("blacklist-ids", readAccountOperation(root, "blacklist_ids_operation",
                "/api/v2/blacklist/ids", "user"));
            accountReadOperations.put("user-profile", readAccountOperation(root, "user_profile_operation",
                "/api/v2/user", "user|key_owner"));
            return new SearchRatePolicy(anonymous, authenticated, window,
                number(detail, "anonymous_limit", 1, 10000), number(detail, "authenticated_limit", 1, 10000),
                number(detail, "window_seconds", 1, 86400),
                number(list, "anonymous_limit", 1, 10000), number(list, "authenticated_limit", 1, 10000),
                number(list, "window_seconds", 1, 86400),
                number(random, "anonymous_limit", 1, 10000), number(random, "authenticated_limit", 1, 10000),
                number(random, "window_seconds", 1, 86400),
                number(comments, "anonymous_limit", 1, 10000), number(comments, "authenticated_limit", 1, 10000),
                number(comments, "window_seconds", 1, 86400),
                number(archive, "ip_limit", 1, 10000), number(archive, "user_limit", 1, 10000),
                number(archive, "key_owner_limit", 1, 10000), number(archive, "window_seconds", 1, 86400),
                number(tagIds, "limit", 1, 10000), number(tagIds, "window_seconds", 1, 86400),
                policyVersion, version, rateLimitSourceVersion, accountReadOperations,
                number(root, "mutation_429_fallback_seconds", 1, 86400));
        } catch (IllegalStateException | NumberFormatException error) {
            throw new IOException("Invalid API policy", error);
        }
    }

    private static OperationLimit readAccountOperation(Map<String, Object> root, String key,
                                                       String path, String scope) throws IOException {
        Object value = root.get(key);
        if (!(value instanceof Map)) throw new IOException("Invalid account API policy operation");
        @SuppressWarnings("unchecked") Map<String, Object> operation = (Map<String, Object>) value;
        requireKeys(operation, "method", "path", "scope", "window_seconds", "limit");
        if (!"GET".equals(string(operation, "method")) || !path.equals(string(operation, "path"))
            || !scope.equals(string(operation, "scope")))
            throw new IOException("Unsupported account API policy operation");
        return new OperationLimit(number(operation, "limit", 1, 10000),
            number(operation, "window_seconds", 1, 86400));
    }

    private static Map<String, Object> readObject(JsonReader reader, boolean nested) throws IOException {
        Map<String, Object> result = new HashMap<>();
        reader.beginObject();
        while (reader.hasNext()) {
            String key = reader.nextName();
            if (result.containsKey(key)) throw new IOException("Duplicate API policy field");
            JsonToken type = reader.peek();
            Object value;
            if (type == JsonToken.STRING) value = reader.nextString();
            else if (type == JsonToken.NUMBER) {
                String number = reader.nextString();
                if (!number.matches("0|[1-9][0-9]*")) throw new IOException("Invalid API policy number");
                value = Integer.parseInt(number);
            }
            else if (!nested && type == JsonToken.BEGIN_OBJECT) value = readObject(reader, true);
            else throw new IOException("Unsupported API policy value");
            result.put(key, value);
        }
        reader.endObject();
        return result;
    }

    private static void requireKeys(Map<String, Object> values, String... keys) throws IOException {
        if (values.size() != keys.length) throw new IOException("Unexpected API policy fields");
        for (String key : keys) {
            if (!values.containsKey(key)) throw new IOException("Missing API policy field");
        }
    }

    private static String string(Map<String, Object> values, String key) throws IOException {
        Object value = values.get(key);
        if (!(value instanceof String)) throw new IOException("Invalid API policy field");
        return (String) value;
    }

    private static int number(Map<String, Object> values, String key, int min, int max) throws IOException {
        Object value = values.get(key);
        if (!(value instanceof Integer) || (Integer) value < min || (Integer) value > max)
            throw new IOException("Invalid API policy number");
        return (Integer) value;
    }
}
