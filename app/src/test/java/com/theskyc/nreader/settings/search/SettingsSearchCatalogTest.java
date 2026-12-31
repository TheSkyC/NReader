package com.theskyc.nreader.settings.search;

import android.app.Application;
import android.content.Context;
import android.content.res.Configuration;

import com.theskyc.nreader.R;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertNotSame;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28, application = Application.class)
public class SettingsSearchCatalogTest {
    private final Context context = RuntimeEnvironment.getApplication();

    @Test
    public void catalogPreservesNestedScreenAndTopLevelIcon() {
        List<SettingsSearchCatalog.Entry> entries = SettingsSearchCatalog.load(context.getResources());
        SettingsSearchCatalog.Entry limit = byTitle(entries, R.string.title_image_cache_quota);
        assertEquals("settings_screen_image_cache", limit.screenKey);
        assertEquals(R.drawable.ic_settings_data, limit.icon);
        assertTrue(limit.path.startsWith(context.getString(R.string.settings_data_maintenance)));
        assertTrue(limit.path.endsWith(context.getString(R.string.settings_image_cache)));
        assertFalse(limit.opensScreen);

        SettingsSearchCatalog.Entry data = byTitle(entries, R.string.settings_data_maintenance);
        assertEquals(data.key, data.screenKey);
        assertTrue(data.opensScreen);

        SettingsSearchCatalog.Entry wifi = byTitle(entries, R.string.wifi_data_usage_setting);
        assertEquals(SettingsSearchCatalog.Source.DATA, wifi.source);
        assertEquals(R.drawable.ic_download_outline, wifi.icon);
        assertNull(wifi.screenKey);
        assertTrue(wifi.path.contains(context.getString(R.string.data_usage_settings)));

        Set<String> ids = new HashSet<>();
        for (SettingsSearchCatalog.Entry entry : entries) assertTrue(entry.id(), ids.add(entry.id()));
    }

    @Test
    public void catalogLocalizesTitlesWithoutChangingRoute() {
        SettingsSearchCatalog.Entry original = byTitle(SettingsSearchCatalog.load(context.getResources()),
            R.string.volume_change_setting);
        Configuration configuration = new Configuration(context.getResources().getConfiguration());
        configuration.setLocale(Locale.SIMPLIFIED_CHINESE);
        Context chinese = context.createConfigurationContext(configuration);
        SettingsSearchCatalog.Entry translated = byTitle(SettingsSearchCatalog.load(chinese.getResources()),
            R.string.volume_change_setting);
        assertEquals("使用音量键翻页", translated.title);
        assertNotEquals(original.title, translated.title);
        assertEquals(original.id(), translated.id());
        assertEquals(original.screenKey, translated.screenKey);
    }

    @Test
    public void localizedSearchExamplesMatchVisibleSettings() {
        String[] locales = {"en-US", "ar-SA", "de-DE", "es-ES", "fr-FR", "it-IT", "ja-JP",
            "pt-BR", "ru-RU", "tr-TR", "uk-UA", "zh-CN", "zh-TW"};
        int[] examples = {R.string.settings_turning, R.string.change_theme, R.string.settings_cache_management};
        for (String locale : locales) {
            Configuration configuration = new Configuration(context.getResources().getConfiguration());
            configuration.setLocale(Locale.forLanguageTag(locale));
            Context localized = context.createConfigurationContext(configuration);
            SettingsSearchIndex index = new SettingsSearchIndex(SettingsSearchCatalog.load(localized.getResources()));
            for (int example : examples) {
                String title = localized.getString(example);
                assertTrue(locale + ": " + title,
                    index.search(title, entry -> entry.initiallyVisible).stream()
                        .anyMatch(match -> match.entry.titleResource == example));
            }
        }
    }

    @Test
    public void loaderReusesTheIndexUntilTheResourceConfigurationChanges() throws Exception {
        Configuration configuration = new Configuration(context.getResources().getConfiguration());
        configuration.setLocale(Locale.FRANCE);
        Context french = context.createConfigurationContext(configuration);
        CompletableFuture<SettingsSearchLoader.Data> preloaded = SettingsSearchLoader.prepare(french);
        SettingsSearchLoader.Data frenchData = preloaded.get(10, TimeUnit.SECONDS);
        assertSame(preloaded, SettingsSearchLoader.prepare(context.createConfigurationContext(configuration)));
        assertEquals("Proxy réseau", frenchData.index.search("proxy reseau", entry -> true).get(0).entry.title);
        assertTrue(frenchData.index.search("proxy reseau", entry -> false).isEmpty());

        configuration.setLocale(Locale.SIMPLIFIED_CHINESE);
        Context chinese = context.createConfigurationContext(configuration);
        CompletableFuture<SettingsSearchLoader.Data> translated = SettingsSearchLoader.prepare(chinese);
        assertNotSame(preloaded, translated);
        assertEquals("使用音量键翻页", translated.get(10, TimeUnit.SECONDS)
            .index.search("yinlj", entry -> true).get(0).entry.title);
    }

    @Test
    public void titleOutranksSummaryAndHighlightMapsToOriginalGraphemes() {
        SettingsSearchCatalog.Entry summary = entry("summary", "Other", "Contains API details");
        SettingsSearchCatalog.Entry title = entry("title", "ＡＰＩ access", "");
        SettingsSearchCatalog.Entry combined = entry("combined", "Cafe\u0301", "");
        SettingsSearchIndex index = new SettingsSearchIndex(List.of(summary, title, combined));

        List<SettingsSearchIndex.Match> matches = index.search(" api ", entry -> true);
        assertEquals(2, matches.size());
        assertEquals(title, matches.get(0).entry);
        assertFalse(matches.get(0).related);
        assertEquals(0, matches.get(0).titleRanges.get(0).start);
        assertEquals(3, matches.get(0).titleRanges.get(0).end);
        assertTrue(matches.get(1).related);
        assertEquals(combined.title.length(), index.search("É", entry -> true).get(0).titleRanges.get(0).end);
        assertTrue(index.search("api", entry -> false).isEmpty());
        assertTrue(index.search("a".repeat(SettingsSearchIndex.MAX_QUERY_LENGTH + 1), entry -> true).isEmpty());
    }

    @Test
    public void spellingSuggestionRequiresOneVisibleDestination() {
        SettingsSearchCatalog.Entry proxy = entry("proxy", "Proxy", "");
        SettingsSearchCatalog.Entry ambiguity = entry("other_proxy", "Proxy", "");
        SettingsSearchIndex index = new SettingsSearchIndex(List.of(proxy, ambiguity));

        assertEquals("proxy", index.suggest("porxy", entry -> entry == proxy));
        assertEquals("proxy", index.suggest("proxyy", entry -> entry == proxy));
        assertNull(index.suggest("proxy", entry -> true));
        assertNull(index.suggest("porxy", entry -> true));
        assertNull(index.suggest("px", entry -> true));
    }

    private static SettingsSearchCatalog.Entry byTitle(List<SettingsSearchCatalog.Entry> entries, int resource) {
        return entries.stream().filter(entry -> entry.titleResource == resource).findFirst().orElseThrow();
    }

    private static SettingsSearchCatalog.Entry entry(String key, String title, String summary) {
        return new SettingsSearchCatalog.Entry(SettingsSearchCatalog.Source.MAIN, key, null, false, true, 0, 0,
            title, "", summary);
    }
}
