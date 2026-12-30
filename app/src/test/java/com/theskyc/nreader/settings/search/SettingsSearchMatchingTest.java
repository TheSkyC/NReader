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

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28, application = Application.class)
public class SettingsSearchMatchingTest {
    @Test
    public void chineseQueriesMatchTextOrderedGapsSyllablesInitialsAndCategoryPaths() {
        SettingsSearchIndex search = index(Locale.SIMPLIFIED_CHINESE);
        for (String query : List.of("音量键", "音键页", "ylj", "yinliangj", "yin liang jian", "yīnliàngjiàn", "yinlj")) {
            assertFalse(query, top(search, query, R.string.volume_change_setting).titleRanges.isEmpty());
        }
        assertEquals(List.of("音量键"), marked(top(search, "ylj", R.string.volume_change_setting)));
        assertEquals(List.of("音", "键", "页"), marked(top(search, "音键页", R.string.volume_change_setting)));
        assertEquals("category_settings_turning", search.search("翻页", entry -> true).get(0).entry.key);
        top(search, "阅读 常亮", R.string.disable_lock_title);
        top(search, "fydh", R.string.instant_page_turn);
        top(search, "缓存 上限", R.string.title_image_cache_quota);
        top(search, "網路代理", R.string.proxy_title);
        top(search, "proxy", R.string.proxy_title);
        assertTrue(search.search("qzxqzx", entry -> true).isEmpty());
    }

    @Test
    public void pinyinCoversUnlistedTitlesAndMatchesShortInitialsAndSpokenPaths() {
        SettingsSearchIndex search = index(Locale.SIMPLIFIED_CHINESE);
        for (String query : List.of("wjjwz", "wenjianjiaweizhi", "wj jia wz")) {
            assertEquals(List.of("文件夹位置"), marked(top(search, query, R.string.folder_location)));
        }
        assertEquals(List.of("文件夹位"), marked(top(search, "wenjianjiaw", R.string.folder_location)));
        assertFalse(marked(top(search, "yl", R.string.volume_change_setting)).isEmpty());
        assertEquals(List.of("网络代理"), marked(top(search, "wldl", R.string.proxy_title)));
        assertFalse(top(search, "zp lsts", R.string.history_size).pathRanges.isEmpty());

        SettingsSearchIndex english = index(Locale.ENGLISH);
        SettingsSearchIndex.Match proxy = top(english, "wldail", R.string.proxy_title);
        assertEquals("Network proxy", proxy.entry.title);
        assertTrue(proxy.titleRanges.isEmpty());
    }

    @Test
    public void displayLocaleWinsAndJapaneseSupportsKanaAndMixedReadingQueries() {
        SettingsSearchIndex traditional = index(Locale.TRADITIONAL_CHINESE);
        SettingsSearchIndex.Match proxy = top(traditional, "网络代理", R.string.proxy_title);
        assertEquals("網路代理", proxy.entry.title);
        top(traditional, "圖片快取", R.string.settings_image_cache);

        SettingsSearchIndex japanese = index(Locale.JAPAN);
        for (String query : List.of("ぷろきし", "ﾌﾟﾛｷｼ", "purokishi")) {
            assertFalse(query, top(japanese, query, R.string.proxy_title).titleRanges.isEmpty());
        }
        top(japanese, "画像 キャッシュ", R.string.title_image_cache_quota);
        top(japanese, "がぞう kyasshu", R.string.title_image_cache_quota);
    }

    @Test
    public void orderedGapsFindTheShortestValidMatchAcrossRepeatedCharacters() {
        SettingsSearchCatalog.Entry entry = new SettingsSearchCatalog.Entry(
            SettingsSearchCatalog.Source.MAIN, "repeated", null, false, true, 0, 0, "甲乙一乙二三丙", "", "");
        SettingsSearchIndex search = new SettingsSearchIndex(List.of(entry));

        SettingsSearchIndex.Match match = search.search("甲乙丙", ignored -> true).get(0);
        assertEquals(List.of("甲", "乙", "丙"), marked(match));
        assertEquals(3, match.titleRanges.get(1).start);
        assertTrue(search.search("甲丙乙", ignored -> true).isEmpty());
    }

    @Test
    public void missingLatinAccentsStillHighlightTheOriginalSpelling() {
        SettingsSearchIndex french = index(Locale.FRANCE);
        assertEquals(List.of("Proxy réseau"), marked(top(french, "proxy reseau", R.string.proxy_title)));
        SettingsSearchIndex spanish = index(Locale.forLanguageTag("es-ES"));
        assertEquals(List.of("Ubicación"), marked(top(spanish, "ubicacion", R.string.folder_location)));
    }

    @Test
    public void originalLatinSpellingWinsAndAccentFoldingCanMatchPathWords() {
        SettingsSearchCatalog.Entry plain = new SettingsSearchCatalog.Entry(
            SettingsSearchCatalog.Source.MAIN, "plain", null, false, true, 0, 0, "Resume", "", "");
        SettingsSearchCatalog.Entry accented = new SettingsSearchCatalog.Entry(
            SettingsSearchCatalog.Source.MAIN, "accented", null, false, true, 0, 0, "Résumé", "Réseau", "");
        SettingsSearchCatalog.Entry proxy = new SettingsSearchCatalog.Entry(
            SettingsSearchCatalog.Source.MAIN, "proxy", null, false, true, 0, 0, "Proxy", "Réseau", "");
        SettingsSearchIndex search = new SettingsSearchIndex(List.of(accented, proxy, plain));

        assertEquals(plain, search.search("resume", ignored -> true).get(0).entry);
        assertEquals(accented, search.search("résumé", ignored -> true).get(0).entry);
        SettingsSearchIndex.Match both = search.search("reseau resume", ignored -> true).get(0);
        assertEquals(List.of("Résumé"), marked(both));
        assertEquals(List.of(new SettingsSearchIndex.Range(0, accented.path.length())), both.pathRanges);
        SettingsSearchIndex.Match proxyMatch = search.search("reseau proxy", ignored -> true).get(0);
        assertEquals(proxy, proxyMatch.entry);
        assertEquals(List.of("Proxy"), marked(proxyMatch));
        assertEquals(both.pathRanges, proxyMatch.pathRanges);

        SettingsSearchCatalog.Entry kana = new SettingsSearchCatalog.Entry(
            SettingsSearchCatalog.Source.MAIN, "kana", null, false, true, 0, 0, "バラ", "", "");
        assertTrue(new SettingsSearchIndex(List.of(kana)).search("はら", ignored -> true).isEmpty());
    }

    @Test
    public void runtimeVisibilityIsCheckedOnlyForMatchingResultsAndCorrections() {
        SettingsSearchCatalog.Entry reader = new SettingsSearchCatalog.Entry(
            SettingsSearchCatalog.Source.MAIN, "reader", null, false, true, 0, 0, "Reader", "", "");
        SettingsSearchCatalog.Entry hidden = new SettingsSearchCatalog.Entry(
            SettingsSearchCatalog.Source.MAIN, "header", null, false, true, 0, 0, "Header", "", "");
        SettingsSearchIndex search = new SettingsSearchIndex(List.of(reader, hidden));
        List<SettingsSearchCatalog.Entry> checked = new ArrayList<>();

        assertEquals(List.of(), search.search("header", entry -> {
            checked.add(entry);
            return entry != hidden;
        }));
        assertEquals(List.of(hidden), checked);
        checked.clear();
        assertEquals("reader", search.suggest("veader", entry -> {
            checked.add(entry);
            return entry != hidden;
        }));
        assertEquals(List.of(reader, hidden), checked);
    }

    private static List<String> marked(SettingsSearchIndex.Match match) {
        List<String> parts = new ArrayList<>();
        for (SettingsSearchIndex.Range range : match.titleRanges) {
            parts.add(match.entry.title.substring(range.start, range.end));
        }
        return parts;
    }

    private static SettingsSearchIndex.Match top(SettingsSearchIndex search, String query, int titleResource) {
        List<SettingsSearchIndex.Match> matches = search.search(query, entry -> entry.initiallyVisible);
        for (int position = 0; position < Math.min(3, matches.size()); position++) {
            if (matches.get(position).entry.titleResource == titleResource) return matches.get(position);
        }
        fail("Expected target in the first three results for " + query);
        throw new AssertionError();
    }

    private static SettingsSearchIndex index(Locale locale) {
        Context context = RuntimeEnvironment.getApplication();
        Configuration configuration = new Configuration(context.getResources().getConfiguration());
        configuration.setLocale(locale);
        return SettingsSearchIndex.load(context.createConfigurationContext(configuration));
    }
}
