// NReader modifications by TheSkyC (2026); see NOTICE.
package com.theskyc.nreader.settings;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.fail;

import android.app.Application;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28, application = Application.class)
public class SearchRatePolicyTest {
    private static final String VALID = "{\"schema\":11,\"policy_version\":11,"
        + "\"source\":\"https://nhentai.net/api/v2/openapi.json\","
        + "\"openapi_version\":\"2.0.0+fixture\",\"rate_limit_source_version\":\"2.0.0+fixture\","
        + "\"reviewed_at\":\"2026-12-04\",\"mutation_429_fallback_seconds\":60,"
        + "\"operation\":{\"method\":\"GET\",\"path\":\"/api/v2/search\",\"scope\":\"ip\","
        + "\"window_seconds\":60,\"anonymous_limit\":10,\"authenticated_limit\":20},"
        + "\"detail_operation\":{\"method\":\"GET\",\"path\":\"/api/v2/galleries/{gallery_id}\",\"scope\":\"ip\","
        + "\"window_seconds\":60,\"anonymous_limit\":20,\"authenticated_limit\":45},"
        + "\"list_operation\":{\"method\":\"GET\",\"path\":\"/api/v2/galleries\",\"scope\":\"ip\","
        + "\"window_seconds\":60,\"anonymous_limit\":15,\"authenticated_limit\":30},"
        + "\"random_operation\":{\"method\":\"GET\",\"path\":\"/api/v2/galleries/random\",\"scope\":\"ip\","
        + "\"window_seconds\":60,\"anonymous_limit\":20,\"authenticated_limit\":30},"
        + "\"comments_operation\":{\"method\":\"GET\",\"path\":\"/api/v2/galleries/{gallery_id}/comments\",\"scope\":\"ip\","
        + "\"window_seconds\":60,\"anonymous_limit\":30,\"authenticated_limit\":60},"
        + "\"archive_operation\":{\"method\":\"POST\",\"path\":\"/api/v2/galleries/{gallery_id}/download\","
        + "\"format\":\"zip|cbz\",\"window_seconds\":300,\"ip_limit\":10,\"user_limit\":7,\"key_owner_limit\":10},"
        + "\"tag_ids_operation\":{\"method\":\"GET\",\"path\":\"/api/v2/tags/ids\",\"scope\":\"ip\","
        + "\"window_seconds\":60,\"limit\":15},"
        + "\"favorite_check_operation\":{\"method\":\"GET\",\"path\":\"/api/v2/galleries/{gallery_id}/favorite\",\"scope\":\"user|key_owner\",\"window_seconds\":60,\"limit\":15},"
        + "\"favorites_operation\":{\"method\":\"GET\",\"path\":\"/api/v2/favorites\",\"scope\":\"user|key_owner\",\"window_seconds\":60,\"limit\":15},"
        + "\"favorites_random_operation\":{\"method\":\"GET\",\"path\":\"/api/v2/favorites/random\",\"scope\":\"user|key_owner\",\"window_seconds\":60,\"limit\":15},"
        + "\"blacklist_operation\":{\"method\":\"GET\",\"path\":\"/api/v2/blacklist\",\"scope\":\"user|key_owner\",\"window_seconds\":60,\"limit\":15},"
        + "\"blacklist_ids_operation\":{\"method\":\"GET\",\"path\":\"/api/v2/blacklist/ids\",\"scope\":\"user\",\"window_seconds\":60,\"limit\":45},"
        + "\"user_profile_operation\":{\"method\":\"GET\",\"path\":\"/api/v2/user\",\"scope\":\"user|key_owner\",\"window_seconds\":60,\"limit\":45}}";

    private static SearchRatePolicy parse(String json) throws IOException {
        return SearchRatePolicy.read(new ByteArrayInputStream(json.getBytes(StandardCharsets.UTF_8)));
    }

    private static void rejects(String json) throws IOException {
        try {
            parse(json);
            fail("Expected invalid policy to be rejected");
        } catch (IOException expected) {
            // The request must not proceed with an unreviewed or ambiguous policy.
        }
    }

    @Test public void bundledPolicyCanBeLoaded() throws Exception {
        try (InputStream input = RuntimeEnvironment.getApplication().getAssets().open(SearchRatePolicy.ASSET)) {
            SearchRatePolicy policy = SearchRatePolicy.read(input);
            assertEquals(10, policy.anonymousLimit);
            assertEquals(20, policy.authenticatedLimit);
            assertEquals(60000, policy.windowMillis);
            assertEquals(20, policy.detailAnonymousLimit);
            assertEquals(45, policy.detailAuthenticatedLimit);
            assertEquals(60000, policy.detailWindowMillis);
            assertEquals(15, policy.listAnonymousLimit);
            assertEquals(30, policy.listAuthenticatedLimit);
            assertEquals(60000, policy.listWindowMillis);
            assertEquals(20, policy.randomAnonymousLimit);
            assertEquals(30, policy.randomAuthenticatedLimit);
            assertEquals(60000, policy.randomWindowMillis);
            assertEquals(30, policy.commentsAnonymousLimit);
            assertEquals(60, policy.commentsAuthenticatedLimit);
            assertEquals(60000, policy.commentsWindowMillis);
            assertEquals(10, policy.archiveIpLimit);
            assertEquals(7, policy.archiveUserLimit);
            assertEquals(10, policy.archiveKeyOwnerLimit);
            assertEquals(300000, policy.archiveWindowMillis);
            assertEquals(15, policy.tagIdsLimit);
            assertEquals(60000, policy.tagIdsWindowMillis);
            assertEquals(25, policy.accountReadOperations.get("favorites").limit);
            assertEquals(60000, policy.accountReadOperations.get("favorites").windowMillis);
            assertEquals(45, policy.accountReadOperations.get("user-profile").limit);
            assertEquals(60000, policy.accountReadOperations.get("user-profile").windowMillis);
            assertEquals(12, policy.policyVersion);
            assertEquals("2.0.0+b185538", policy.openApiVersion);
            assertEquals("2.0.0+b185538", policy.rateLimitSourceVersion);
            assertEquals(60000, policy.mutation429FallbackWindowMillis);
        }
    }

    @Test public void rejectsAmbiguousOrUnsupportedPolicies() throws Exception {
        rejects(VALID.replace("\"schema\":11", "\"schema\":11,\"schema\":11"));
        rejects(VALID.replace("\"scope\":\"ip\"", "\"scope\":\"user\""));
        rejects(VALID.replace("\"anonymous_limit\":10", "\"anonymous_limit\":0"));
        rejects(VALID.replace("\"anonymous_limit\":10", "\"anonymous_limit\":1e1"));
        rejects(VALID.replace("\"reviewed_at\":\"2026-12-04\"", "\"reviewed_at\":\"2026-02-30\""));
        rejects(VALID.replace("\"schema\":11", "\"schema\":10"));
        rejects(VALID.replace("\"rate_limit_source_version\":\"2.0.0+fixture\"",
            "\"rate_limit_source_version\":\"bad version\""));
        rejects(VALID.replace(",\"rate_limit_source_version\":\"2.0.0+fixture\"", ""));
        rejects(VALID.replace("\"mutation_429_fallback_seconds\":60", "\"mutation_429_fallback_seconds\":86401"));
        rejects(VALID.replace("\"format\":\"zip|cbz\"", "\"format\":\"torrent\""));
        rejects(VALID.replace("\"user_limit\":7", "\"user_limit\":0"));
        rejects(VALID.replace("/api/v2/galleries/{gallery_id}/comments", "/api/v2/galleries/{gallery_id}/comments/count"));
        rejects(VALID.replace("\"path\":\"/api/v2/galleries\"", "\"path\":\"/api/v2/galleries/random\""));
        rejects(VALID.replace("\"path\":\"/api/v2/galleries/random\"", "\"path\":\"/api/v2/galleries\""));
        rejects(VALID.replace("/api/v2/galleries/{gallery_id}", "/api/v2/galleries/random"));
        rejects(VALID.replace("\"method\":\"GET\"", "\"method\":\"GET\",\"unknown\":1"));
        rejects(VALID + "{}");
        rejects(" ".repeat(8193) + VALID);
    }
}
