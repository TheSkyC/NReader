// NReader modifications by TheSkyC (2026); see NOTICE.
package com.theskyc.nreader.async;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertThrows;

import android.util.JsonReader;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;

import java.io.IOException;
import java.io.StringReader;

@RunWith(RobolectricTestRunner.class)
public class ReleaseListParsingTest {
    @Test
    public void emptyArrayIsAValidListWithoutCandidates() throws Exception {
        assertNull(parse("[]"));
    }

    @Test
    public void rejectsMalformedOrIncompleteReleaseLists() {
        for (String json : new String[]{"{}", "[{}", "[{}, 1]", "[] {}", "[true]"}) {
            assertThrows("Invalid release list must fail: " + json, IOException.class, () -> parse(json));
        }
    }

    @Test
    public void rejectsPartialListEvenAfterAValidCandidate() throws Exception {
        String candidate = "{\"tag_name\":\"1.2.0\",\"assets\":[{"
            + "\"name\":\"NReader-1.2.0-minApi28-release.apk\","
            + "\"browser_download_url\":\"https://example.invalid/update.apk\","
            + "\"digest\":\"0000000000000000000000000000000000000000000000000000000000000000\"}]}";
        assertNotNull(parse("[" + candidate + "]"));
        assertThrows(IOException.class, () -> parse("[" + candidate + ", 1]"));
    }

    @Test
    public void acceptsNullNotesAndSkipsAssetWithoutDigest() throws Exception {
        String json = "[{\"tag_name\":\"1.2.0\",\"body\":null,\"assets\":["
            + "{\"name\":\"NReader-1.2.0-minApi28-old.apk\","
            + "\"browser_download_url\":\"https://example.invalid/old.apk\",\"digest\":null},"
            + "{\"name\":\"NReader-1.2.0-minApi28-release.apk\","
            + "\"browser_download_url\":\"https://example.invalid/update.apk\","
            + "\"digest\":\"0000000000000000000000000000000000000000000000000000000000000000\"}]}]";
        VersionChecker.GitHubRelease release = parse(json);
        assertNotNull(release);
        assertNull(release.body);
        assertEquals("https://example.invalid/update.apk", release.downloadUrl);
    }

    @Test
    public void selectsRenamedApkForEachFlavorWhenAssetsPrecedeTag() throws Exception {
        String json = "[{\"assets\":["
            + asset("NReader-1.1.0.apk", "wrong-version") + ","
            + asset("NReader-1.2.0-beta.11-minApi26.apk", "compatibility") + ","
            + asset("NReader-1.2.0-beta.11.apk", "recommended")
            + "],\"tag_name\":\"1.2.0-beta.11\",\"prerelease\":true}]";

        VersionChecker.GitHubRelease recommended = parse(json, true, "minApi28");
        VersionChecker.GitHubRelease compatibility = parse(json, true, "minApi26");
        assertNotNull(recommended);
        assertNotNull(compatibility);
        assertEquals("https://example.invalid/recommended.apk", recommended.downloadUrl);
        assertEquals("https://example.invalid/compatibility.apk", compatibility.downloadUrl);
    }

    private static String asset(String name, String urlName) {
        return "{\"name\":\"" + name + "\","
            + "\"browser_download_url\":\"https://example.invalid/" + urlName + ".apk\","
            + "\"digest\":\"0000000000000000000000000000000000000000000000000000000000000000\"}";
    }

    private static VersionChecker.GitHubRelease parse(String json) throws IOException {
        return parse(json, false, "minApi28");
    }

    private static VersionChecker.GitHubRelease parse(String json, boolean withPrerelease, String flavor)
        throws IOException {
        try (JsonReader reader = new JsonReader(new StringReader(json))) {
            return VersionChecker.parseVersionJson(reader, withPrerelease, flavor);
        }
    }
}
