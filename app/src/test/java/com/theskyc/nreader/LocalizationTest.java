// NReader modifications by TheSkyC (2026); see NOTICE.
package com.theskyc.nreader;

import android.app.Application;
import android.content.res.Configuration;
import android.content.res.Resources;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

import java.util.Locale;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.assertArrayEquals;

@RunWith(RobolectricTestRunner.class)
// API 28 is the lowest runtime supported by the minApi28 test APK; the same
// resource tests run against the minApi26 flavor separately.
@Config(sdk = 28, application = Application.class)
public class LocalizationTest {
    private Resources resources(String languageTag) {
        Application application = RuntimeEnvironment.getApplication();
        Configuration configuration = new Configuration(application.getResources().getConfiguration());
        configuration.setLocale(Locale.forLanguageTag(languageTag));
        return application.createConfigurationContext(configuration).getResources();
    }

    @Test
    public void slavicDownloadCountsHandleTwentyOneAsMultiplePages() {
        assertEquals("Скачать 21 страницу", resources("ru-RU")
            .getQuantityString(R.plurals.download_all_count, 21, 21));
        assertEquals("Завантажити 21 сторінку", resources("uk-UA")
            .getQuantityString(R.plurals.download_all_count, 21, 21));
        assertEquals("5 додавань до обраного", resources("uk-UA")
            .getQuantityString(R.plurals.favorite_count_format, 5, 5));
    }

    @Test
    public void englishPageAndFavoriteCountsUseSingularAndPlural() {
        Resources resources = resources("en-US");
        assertEquals("1 page", resources.getQuantityString(R.plurals.page_count_format, 1, 1));
        assertEquals("2 pages", resources.getQuantityString(R.plurals.page_count_format, 2, 2));
        assertEquals("1 favorite", resources.getQuantityString(R.plurals.favorite_count_format, 1, 1));
        assertEquals("0 favorites", resources.getQuantityString(R.plurals.favorite_count_format, 0, 0));
    }

    @Test
    public void russianPageCountsSelectOneFewAndMany() {
        Resources resources = resources("ru-RU");
        assertEquals("1 страница", resources.getQuantityString(R.plurals.page_count_format, 1, 1));
        assertEquals("2 страницы", resources.getQuantityString(R.plurals.page_count_format, 2, 2));
        assertEquals("5 страниц", resources.getQuantityString(R.plurals.page_count_format, 5, 5));
        assertEquals("11 страниц", resources.getQuantityString(R.plurals.page_count_format, 11, 11));
        assertEquals("21 страница", resources.getQuantityString(R.plurals.page_count_format, 21, 21));
    }

    @Test
    public void arabicPageCountsSelectZeroOneTwoFewManyAndOther() {
        Resources resources = resources("ar-SA");
        Locale locale = Locale.forLanguageTag("ar-SA");
        assertEquals(String.format(locale, "%d / %d", 1, 20),
            resources.getString(R.string.browse_page_position, 1, 20));
        assertEquals("لا صفحات", resources.getQuantityString(R.plurals.page_count_format, 0, 0));
        assertEquals("صفحة واحدة", resources.getQuantityString(R.plurals.page_count_format, 1, 1));
        assertEquals("صفحتان", resources.getQuantityString(R.plurals.page_count_format, 2, 2));
        assertEquals(String.format(locale, "%d صفحات", 3),
            resources.getQuantityString(R.plurals.page_count_format, 3, 3));
        assertEquals(String.format(locale, "%d صفحة", 11),
            resources.getQuantityString(R.plurals.page_count_format, 11, 11));
        assertEquals(String.format(locale, "%d صفحة", 100),
            resources.getQuantityString(R.plurals.page_count_format, 100, 100));
    }

    @Test
    public void chineseAndJapaneseUseTheirLocalizedCountFormats() {
        assertEquals("1 页", resources("zh-CN").getQuantityString(R.plurals.page_count_format, 1, 1));
        assertEquals("2 頁", resources("zh-TW").getQuantityString(R.plurals.page_count_format, 2, 2));
        assertEquals("1ページ", resources("ja-JP").getQuantityString(R.plurals.page_count_format, 1, 1));
    }

    @Test
    public void displayedIntegersUseTheResourceLocale() {
        assertEquals("12", resources("en-US").getString(R.string.display_integer, 12));
        Resources arabic = resources("ar-SA");
        assertEquals("١٢", arabic.getString(R.string.display_integer, 12));
        assertEquals("قيد القراءة - ١٢", arabic.getString(R.string.status_tab_count, "قيد القراءة", 12));
        assertArrayEquals(new String[]{"٢٥٠ سجلًا", "٥٠٠ سجل", "١٬٠٠٠ سجل"},
            arabic.getStringArray(R.array.gallery_detail_limit_entries));
    }

    @Test
    public void allSupportedLocalesFormatCountsAndRestorePreview() {
        String[] locales = {"en-US", "ar-SA", "de-DE", "es-ES", "fr-FR", "it-IT", "ja-JP",
            "pt-BR", "ru-RU", "tr-TR", "uk-UA", "zh-CN", "zh-TW"};
        int[] quantities = {R.plurals.page_count_format, R.plurals.favorite_count_format,
            R.plurals.tags_max_reached, R.plurals.minimum_comment_length, R.plurals.restore_snapshot_summary};
        for (String languageTag : locales) {
            Resources resources = resources(languageTag);
            for (int resource : quantities) {
                for (int count : new int[]{0, 1, 2, 3, 5, 11, 21, 101}) {
                    String rendered = resources.getQuantityString(resource, count, count);
                    assertFalse(languageTag, rendered.isEmpty());
                    assertFalse(languageTag + ": " + rendered, rendered.contains("%"));
                }
            }
            String preview = resources.getString(R.string.backup_restore_preview_message, 23,
                resources.getString(R.string.backup_integrity_verified));
            assertTrue(languageTag, preview.contains(resources.getString(R.string.backup_integrity_verified)));
            assertFalse(languageTag, preview.contains("%"));
        }
    }

    @Test
    public void newFeedbackAndReaderStatsResolveWithoutEnglishFallback() {
        String[] locales = {"ar-SA", "de-DE", "es-ES", "fr-FR", "it-IT", "ja-JP",
            "pt-BR", "ru-RU", "tr-TR", "uk-UA", "zh-CN", "zh-TW"};
        int[] messages = {R.string.random_gallery_load_failed, R.string.random_gallery_retry,
            R.string.bookmarks_empty, R.string.history_empty, R.string.tag_rules_empty,
            R.string.title_reader_wait_metrics, R.string.update_release_notes_title,
            R.string.onboarding_tag_example_language, R.string.restore_snapshot_less_than_day};
        Resources english = resources("en-US");
        for (String languageTag : locales) {
            Resources localized = resources(languageTag);
            for (int message : messages) {
                assertFalse(languageTag, english.getString(message).equals(localized.getString(message)));
            }
            String statusDelete = localized.getString(R.string.status_delete_message, "SAMPLE_STATUS");
            assertTrue(languageTag, statusDelete.contains("SAMPLE_STATUS"));
            String waitSummary = localized.getString(R.string.summary_reader_wait_metrics, "1.25", "4321");
            assertTrue(languageTag, waitSummary.contains("1.25") && waitSummary.contains("4321"));
            assertFalse(languageTag, waitSummary.contains("%"));
        }
    }

    @Test
    public void archiveDownloadStagesAreLocalizedAcrossSupportedLocales() {
        String[] locales = {"ar-SA", "de-DE", "es-ES", "fr-FR", "it-IT", "ja-JP",
            "pt-BR", "ru-RU", "tr-TR", "uk-UA", "zh-CN", "zh-TW"};
        int[] messages = {R.string.cover_archive_requesting, R.string.cover_archive_transferring,
            R.string.cover_archive_validating, R.string.cover_archive_publishing};
        Resources english = resources("en-US");
        for (String languageTag : locales) {
            Resources localized = resources(languageTag);
            for (int message : messages) {
                assertFalse(languageTag, english.getString(message).equals(localized.getString(message)));
            }
            String progress = localized.getString(R.string.cover_download_archive_running, 37);
            assertTrue(languageTag, progress.contains(String.format(Locale.forLanguageTag(languageTag), "%d%%", 37)));
        }
    }

    @Test
    public void readerPrefetchSettingsAreLocalizedAcrossSupportedLocales() {
        String[] locales = {"en-US", "ar-SA", "de-DE", "es-ES", "fr-FR", "it-IT", "ja-JP",
            "pt-BR", "ru-RU", "tr-TR", "uk-UA", "zh-CN", "zh-TW"};
        String[] values = {"0", "2", "4", "8"};
        String[] byteBudgetValues = {"8", "16", "32"};
        for (String languageTag : locales) {
            Resources resources = resources(languageTag);
            assertFalse(languageTag, resources.getString(R.string.title_reader_prefetch).isEmpty());
            assertFalse(languageTag, resources.getString(R.string.summary_reader_prefetch).isEmpty());
            assertFalse(languageTag, resources.getString(R.string.title_reader_prefetch_metered).isEmpty());
            assertFalse(languageTag, resources.getString(R.string.summary_reader_prefetch_metered).isEmpty());
            assertFalse(languageTag, resources.getString(R.string.title_reader_prefetch_byte_budget).isEmpty());
            assertFalse(languageTag, resources.getString(R.string.summary_reader_prefetch_byte_budget).isEmpty());
            assertArrayEquals(languageTag, values, resources.getStringArray(R.array.reader_prefetch_values));
            assertEquals(languageTag, values.length, resources.getStringArray(R.array.reader_prefetch_entries).length);
            assertArrayEquals(languageTag, byteBudgetValues,
                resources.getStringArray(R.array.reader_prefetch_byte_budget_values));
            assertArrayEquals(languageTag, new String[]{"8 MiB", "16 MiB", "32 MiB"},
                resources.getStringArray(R.array.reader_prefetch_byte_budget_entries));
        }
    }

    @Test
    public void managedCacheUsageIsLocalizedAndFormatsEveryCategory() {
        String[] locales = {"en-US", "ar-SA", "de-DE", "es-ES", "fr-FR", "it-IT", "ja-JP",
            "pt-BR", "ru-RU", "tr-TR", "uk-UA", "zh-CN", "zh-TW"};
        for (String languageTag : locales) {
            Resources resources = resources(languageTag);
            assertFalse(languageTag, resources.getString(R.string.title_managed_cache_usage).isEmpty());
            String summary = resources.getString(R.string.summary_managed_cache_usage, "12 MB");
            String details = resources.getString(R.string.managed_cache_usage_details,
                "1 MB", "2 MB", "3 MB", "4 MB", "15 MB", "5 MB");
            String clearResult = resources.getString(R.string.managed_cache_clear_result,
                "one", "two", "three", "four", "five");
            assertFalse(languageTag, summary.contains("%"));
            assertFalse(languageTag, details.contains("%"));
            assertFalse(languageTag, clearResult.contains("%"));
            assertTrue(languageTag, details.contains("5 MB"));
            assertTrue(languageTag, clearResult.contains("five"));
        }
    }

    @Test
    public void favoritePageCacheMetricsAreLocalizedAndFormatCounts() {
        String[] locales = {"en-US", "ar-SA", "de-DE", "es-ES", "fr-FR", "it-IT", "ja-JP",
            "pt-BR", "ru-RU", "tr-TR", "uk-UA", "zh-CN", "zh-TW"};
        for (String languageTag : locales) {
            Resources resources = resources(languageTag);
            assertFalse(languageTag, resources.getString(R.string.title_online_favorite_page_metrics).isEmpty());
            assertFalse(languageTag,
                resources.getString(R.string.online_favorite_page_metrics_checking).isEmpty());
            String summary = resources.getString(R.string.summary_online_favorite_page_metrics,
                12, 3, "80%", 9, 1, 4);
            String empty = resources.getString(R.string.summary_online_favorite_page_metrics_empty, 9, 1, 4);
            String stalePage = resources.getString(R.string.online_favorite_cache_showing_stale, "2026-11-28");
            assertFalse(languageTag, stalePage.contains("%1$"));
            assertFalse(languageTag, summary.contains("%1$") || summary.contains("%2$")
                || summary.contains("%3$") || summary.contains("%4$")
                || summary.contains("%5$") || summary.contains("%6$"));
            assertFalse(languageTag, empty.contains("%1$") || empty.contains("%2$")
                || empty.contains("%3$"));
        }
    }

    @Test
    public void searchSuggestionConfirmationUsesLocalizedSettingsLabels() {
        String[] locales = {"en-US", "ar-SA", "de-DE", "es-ES", "fr-FR", "it-IT", "ja-JP",
            "pt-BR", "ru-RU", "tr-TR", "uk-UA", "zh-CN", "zh-TW"};
        Resources english = resources("en-US");
        for (String languageTag : locales) {
            Resources localized = resources(languageTag);
            String settings = localized.getString(R.string.settings);
            String search = localized.getString(R.string.search_settings);
            String limit = localized.getString(R.string.settings_popular_tags);
            String message = localized.getString(R.string.search_suggestions_turn_off_message, settings, search, limit);
            int settingsIndex = message.indexOf(settings);
            int searchIndex = message.indexOf(search, settingsIndex + settings.length());
            assertTrue(languageTag, settingsIndex >= 0 && searchIndex > settingsIndex
                && message.indexOf(limit, searchIndex + search.length()) > searchIndex);
            assertFalse(languageTag, message.contains("%"));
            if (!languageTag.equals("en-US")) {
                assertFalse(languageTag, english.getString(R.string.search_suggestions_turn_off_message)
                    .equals(localized.getString(R.string.search_suggestions_turn_off_message)));
            }
        }
    }

    @Test
    public void searchPageCacheSettingsAreLocalizedAndFormatCounts() {
        String[] locales = {"en-US", "ar-SA", "de-DE", "es-ES", "fr-FR", "it-IT", "ja-JP",
            "pt-BR", "ru-RU", "tr-TR", "uk-UA", "zh-CN", "zh-TW"};
        String[] quotaValues = {"32", "64", "128"};
        for (String languageTag : locales) {
            Resources resources = resources(languageTag);
            assertFalse(languageTag, resources.getString(R.string.settings_search_page_cache).isEmpty());
            assertFalse(languageTag, resources.getString(R.string.title_search_page_quota).isEmpty());
            assertFalse(languageTag, resources.getString(R.string.title_search_page_usage).isEmpty());
            String summary = resources.getString(R.string.summary_search_page_usage, 12, "3 MB", "now");
            String quotaSummary = resources.getString(R.string.summary_search_page_quota, "64 MiB");
            String metrics = resources.getString(R.string.summary_search_page_metrics,
                12, 3, "80%", 9, 1, 4);
            String empty = resources.getString(R.string.summary_search_page_metrics_empty, 9, 1, 4);
            String details = resources.getString(R.string.managed_cache_usage_details,
                "1 MB", "2 MB", "3 MB", "4 MB", "15 MB", "5 MB");
            String stalePage = resources.getString(R.string.search_page_cache_showing_stale, "2026-11-28");
            assertArrayEquals(languageTag, quotaValues,
                resources.getStringArray(R.array.search_page_quota_values));
            assertFalse(languageTag, summary.contains("%1$") || summary.contains("%2$")
                || summary.contains("%3$"));
            assertTrue(languageTag, quotaSummary.contains("64 MiB"));
            assertFalse(languageTag, quotaSummary.contains("%1$"));
            assertFalse(languageTag, metrics.contains("%1$") || metrics.contains("%2$")
                || metrics.contains("%3$") || metrics.contains("%4$")
                || metrics.contains("%5$") || metrics.contains("%6$"));
            assertFalse(languageTag, empty.contains("%1$") || empty.contains("%2$")
                || empty.contains("%3$"));
            assertFalse(languageTag, details.contains("%1$") || details.contains("%2$")
                || details.contains("%3$") || details.contains("%4$") || details.contains("%5$"));
            assertFalse(languageTag, stalePage.contains("%1$"));
        }
    }

    @Test
    public void galleryDetailSettingsFormatInSupportedLocales() {
        String[] locales = {"en-US", "ar-SA", "de-DE", "es-ES", "fr-FR", "it-IT", "ja-JP",
            "pt-BR", "ru-RU", "tr-TR", "uk-UA", "zh-CN", "zh-TW"};
        for (String languageTag : locales) {
            Resources resources = resources(languageTag);
            assertArrayEquals(languageTag, new String[]{"250", "500", "1000"},
                resources.getStringArray(R.array.gallery_detail_limit_values));
            String[] detailLimits = resources.getStringArray(R.array.gallery_detail_limit_entries);
            assertEquals(languageTag, 3, detailLimits.length);
            assertArrayEquals(languageTag, new String[]{"16", "32", "64"},
                resources.getStringArray(R.array.gallery_detail_quota_values));
            assertFalse(languageTag, resources.getString(R.string.settings_gallery_detail_cache).isEmpty());
            assertFalse(languageTag, resources.getString(R.string.title_gallery_detail_metrics).isEmpty());
            assertFalse(languageTag, resources.getString(R.string.gallery_detail_metrics_checking).isEmpty());
            String usage = resources.getString(R.string.summary_gallery_detail_usage, 12, "3 MB", "now");
            String metrics = resources.getString(R.string.summary_gallery_detail_metrics,
                12, 3, "80%", 9, 1, 4);
            String emptyMetrics = resources.getString(R.string.summary_gallery_detail_metrics_empty, 9, 1, 4);
            assertFalse(languageTag, usage.contains("%1$") || usage.contains("%2$") || usage.contains("%3$"));
            assertFalse(languageTag, metrics.contains("%1$") || metrics.contains("%2$")
                || metrics.contains("%3$") || metrics.contains("%4$")
                || metrics.contains("%5$") || metrics.contains("%6$"));
            assertFalse(languageTag, emptyMetrics.contains("%1$") || emptyMetrics.contains("%2$")
                || emptyMetrics.contains("%3$"));
            for (String limit : detailLimits) {
                assertTrue(languageTag, resources.getString(R.string.summary_gallery_detail_limit, limit).contains(limit));
            }
            assertFalse(languageTag, resources.getString(R.string.summary_gallery_detail_quota, "32 MiB").contains("%1$"));
        }
    }

    @Test
    public void cacheManagementAndCachedContentStatusAreLocalized() {
        String[] locales = {"en-US", "ar-SA", "de-DE", "es-ES", "fr-FR", "it-IT", "ja-JP",
            "pt-BR", "ru-RU", "tr-TR", "uk-UA", "zh-CN", "zh-TW"};
        for (String languageTag : locales) {
            Resources resources = resources(languageTag);
            String favoriteQuota = resources.getString(R.string.summary_online_favorite_page_quota, "16 MiB");
            assertTrue(languageTag, favoriteQuota.contains("16 MiB"));
            assertFalse(languageTag, favoriteQuota.contains("%1$"));
            assertFalse(languageTag, resources.getString(R.string.settings_cache_management).isEmpty());
            assertFalse(languageTag, resources.getString(R.string.summary_image_cache_management).isEmpty());
            assertFalse(languageTag, resources.getString(R.string.summary_online_favorite_cache_management).isEmpty());
            String favoriteStateUsage = resources.getString(R.string.summary_online_favorite_state_usage,
                12, 8, "240 bytes");
            assertFalse(languageTag, favoriteStateUsage.contains("%1$")
                || favoriteStateUsage.contains("%2$") || favoriteStateUsage.contains("%3$"));
            assertTrue(languageTag, favoriteStateUsage.contains("240 bytes"));
            assertFalse(languageTag, resources.getString(R.string.online_favorite_state_usage_no_account).isEmpty());
            assertFalse(languageTag, resources.getString(R.string.online_favorite_state_usage_unavailable).isEmpty());
            assertFalse(languageTag, resources.getString(R.string.summary_search_page_cache_management).isEmpty());
            assertFalse(languageTag, resources.getString(R.string.summary_gallery_detail_cache_management).isEmpty());
            assertFalse(languageTag, resources.getString(R.string.cached_content_status_title).isEmpty());
            String savedAt = resources.getString(R.string.cached_content_status_saved_at, "now");
            assertFalse(languageTag, savedAt.contains("%1$"));
            assertTrue(languageTag, savedAt.contains("now"));
        }
    }
}
