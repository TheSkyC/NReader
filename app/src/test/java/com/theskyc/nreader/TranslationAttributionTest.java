package com.theskyc.nreader;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import android.app.Application;
import android.text.Spanned;
import android.text.style.URLSpan;
import android.widget.TextView;

import androidx.appcompat.app.AlertDialog;

import com.theskyc.nreader.async.TagTranslationFeed;
import com.theskyc.nreader.async.database.TagTranslationManifest;
import com.theskyc.nreader.settings.Global;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowDialog;
import org.robolectric.util.ReflectionHelpers;

import java.nio.charset.StandardCharsets;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28, application = Application.class, qualifiers = "en-rUS")
public class TranslationAttributionTest {
    @Test public void confirmationDisplaysSignedAttributionWithoutPreparationNotes() throws Exception {
        Application app = RuntimeEnvironment.getApplication();
        Global.initFromShared(app);
        try (ActivityController<SettingsActivity> controller = Robolectric.buildActivity(SettingsActivity.class).setup()) {
            SettingsActivity activity = controller.get();
            TagTranslationFeed feed = new TagTranslationFeed(app, "https://example.org/manifest.json");
            for (TagTranslationManifest.Pack pack : new TagTranslationManifest.Pack[]{
                descriptor("zh-Hans", 3, "0".repeat(64), "EhTagTranslation Database and contributors",
                    "CC BY-NC-SA 3.0 China Mainland", "https://example.org/zh-license"),
                descriptor("ja", 1, "1".repeat(64), "NReader Japanese tag translation notice",
                    "CC BY-NC-SA 4.0 International", "https://creativecommons.org/licenses/by-nc-sa/4.0/"),
                descriptor("ja", 8, "2".repeat(64), "Updated Japanese source notice",
                    "CC BY-NC-SA 4.0 International", "https://example.org/ja-license")
            }) {
                AlertDialog dialog = showConfirmation(activity, feed, pack);
                CharSequence message = ((TextView) dialog.findViewById(android.R.id.message)).getText();
                assertTrue(message.toString().contains(pack.attribution.sourceName));
                assertTrue(message.toString().contains(pack.attribution.copyrightHolder));
                assertTrue(message.toString().contains(pack.attribution.licenseName));
                assertFalse(message.toString().contains(pack.attribution.changes));
                URLSpan[] links = ((Spanned) message).getSpans(0, message.length(), URLSpan.class);
                assertEquals(2, links.length);
                assertTrue(containsUrl(links, pack.attribution.sourceUrl));
                assertTrue(containsUrl(links, pack.attribution.licenseUrl));
                dialog.dismiss();
            }
        }
    }

    @Test
    @Config(qualifiers = "ar-rSA")
    public void arabicConfirmationKeepsAttributionNamesInTheirOwnDirection() throws Exception {
        Application app = RuntimeEnvironment.getApplication();
        Global.initFromShared(app);
        try (ActivityController<SettingsActivity> controller = Robolectric.buildActivity(SettingsActivity.class).setup()) {
            SettingsActivity activity = controller.get();
            TagTranslationFeed feed = new TagTranslationFeed(app, "https://example.org/manifest.json");
            TagTranslationManifest.Pack pack = descriptor("ja", 1, "1".repeat(64), "Japanese source",
                "CC BY-NC-SA 4.0 International", "https://example.org/ja-license");
            AlertDialog dialog = showConfirmation(activity, feed, pack);
            Spanned message = (Spanned) ((TextView) dialog.findViewById(android.R.id.message)).getText();
            for (String name : new String[]{pack.attribution.workTitle, pack.attribution.copyrightHolder,
                pack.attribution.sourceName, pack.attribution.licenseName}) {
                assertTrue(message.toString().contains("\u202a" + name + "\u202c"));
            }
            URLSpan[] links = message.getSpans(0, message.length(), URLSpan.class);
            assertEquals(2, links.length);
            assertTrue(containsUrl(links, pack.attribution.sourceUrl));
            assertTrue(containsUrl(links, pack.attribution.licenseUrl));
            dialog.dismiss();
        }
    }

    private static boolean containsUrl(URLSpan[] links, String url) {
        for (URLSpan link : links) {
            if (url.equals(link.getURL())) return true;
        }
        return false;
    }

    private static AlertDialog showConfirmation(SettingsActivity activity, TagTranslationFeed feed,
                                                TagTranslationManifest.Pack pack) {
        TagTranslationFeedDialog dialog = ReflectionHelpers.getField(activity, "translationFeedDialog");
        ReflectionHelpers.callInstanceMethod(dialog, "confirmDownload",
            ReflectionHelpers.ClassParameter.from(TagTranslationFeed.class, feed),
            ReflectionHelpers.ClassParameter.from(TagTranslationManifest.Pack.class, pack));
        return (AlertDialog) ShadowDialog.getLatestDialog();
    }

    private static TagTranslationManifest.Pack descriptor(String locale, int revision, String digest,
                                                           String sourceName, String licenseName,
                                                           String licenseUrl) throws Exception {
        String manifest = "{\"schemaVersion\":2,\"source\":\"nreader-translations\","
            + "\"kind\":\"translations\",\"packs\":[{\"locale\":\"" + locale
            + "\",\"revision\":" + revision + ",\"sizeBytes\":1875565,\"sha256\":\"" + digest
            + "\",\"attribution\":{\"copyrightHolder\":\"Pack contributors\","
            + "\"workTitle\":\"NReader tag translation\",\"sourceName\":\"" + sourceName
            + "\",\"sourceUrl\":\"https://example.org/source\",\"licenseId\":\"CC-BY-NC-SA-4.0\","
            + "\"licenseName\":\"" + licenseName + "\",\"licenseUrl\":\"" + licenseUrl
            + "\",\"changes\":\"Translations curated for NReader.\"}}]}";
        return TagTranslationManifest.parse(manifest.getBytes(StandardCharsets.UTF_8)).getPacks().get(locale);
    }
}
