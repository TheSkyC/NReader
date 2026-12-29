package com.theskyc.nreader.settings.search;

import android.content.Context;
import android.content.res.Configuration;
import android.content.res.Resources;

import com.theskyc.nreader.R;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;

final class SettingsSearchTerms {
    private static final Map<Integer, List<String>> ALIASES = Map.ofEntries(
        Map.entry(R.string.change_theme, List.of("夜间模式", "夜間模式", "深色模式", "ダークモード", "dark mode", "night mode")),
        Map.entry(R.string.proxy_title, List.of("proxy", "http proxy", "代理", "プロキシ")),
        Map.entry(R.string.settings_image_cache, List.of("圖片快取", "图片快取", "image cache")),
        Map.entry(R.string.title_image_cache_quota, List.of("圖片快取上限", "图片快取上限", "快取上限", "cache limit")),
        Map.entry(R.string.settings_cache_management, List.of("快取", "缓存", "キャッシュ", "cache")),
        Map.entry(R.string.volume_change_setting, List.of("volume keys", "volume buttons")),
        Map.entry(R.string.disable_lock_title, List.of("keep awake", "screen timeout", "常亮")),
        Map.entry(R.string.default_zoom, List.of("zoom level", "缩放比例", "縮放比例"))
    );

    static final class Reading {
        final String text;
        final String[] variants;

        Reading(String text, String[] variants) {
            this.text = SettingsSearchIndex.normalize(text);
            this.variants = variants;
        }
    }

    static final SettingsSearchTerms EMPTY = new SettingsSearchTerms(List.of(), List.of(), null);
    final List<Reading> readings;
    private final List<Resources> alternateResources;
    private final SettingsSearchPinyin pinyin;

    private SettingsSearchTerms(List<Reading> readings, List<Resources> alternateResources, SettingsSearchPinyin pinyin) {
        this.readings = readings;
        this.alternateResources = alternateResources;
        this.pinyin = pinyin;
    }

    static SettingsSearchTerms load(Context context) {
        Resources resources = context.getResources();
        Locale language = resources.getConfiguration().getLocales().get(0);
        List<Reading> readings = new ArrayList<>();
        List<Reading> overrides = new ArrayList<>();
        try (BufferedReader reader = new BufferedReader(new InputStreamReader(
            resources.openRawResource(R.raw.settings_search_readings), StandardCharsets.UTF_8))) {
            for (String line; (line = reader.readLine()) != null;) {
                if (line.isEmpty() || line.startsWith("#")) continue;
                String[] fields = line.split("\t", -1);
                if (fields.length != 3) throw new IOException("Malformed settings reading");
                if ("zh".equals(fields[0])) {
                    String[] syllables = fields[2].split(" ");
                    if (syllables.length != fields[1].codePointCount(0, fields[1].length())) {
                        throw new IOException("Invalid settings phrase length");
                    }
                    overrides.add(new Reading(fields[1], syllables));
                } else if (fields[0].equals(language.getLanguage())) {
                    readings.add(new Reading(fields[1], fields[2].split("\\|")));
                }
            }
        } catch (IOException error) {
            throw new IllegalStateException("Unable to read settings pronunciation data", error);
        }
        List<Resources> alternates = new ArrayList<>();
        for (Locale locale : List.of(Locale.SIMPLIFIED_CHINESE, Locale.TRADITIONAL_CHINESE)) {
            Configuration configuration = new Configuration(resources.getConfiguration());
            configuration.setLocale(locale);
            alternates.add(context.createConfigurationContext(configuration).getResources());
        }
        return new SettingsSearchTerms(readings, alternates, new SettingsSearchPinyin(resources, overrides));
    }

    List<SettingsSearchPinyin.Run> pinyinRuns(String text) {
        return pinyin == null ? List.of() : pinyin.runs(text);
    }

    List<String> alternateTitles(SettingsSearchCatalog.Entry entry) {
        List<String> titles = new ArrayList<>();
        if (entry.titleResource == 0) return titles;
        String current = SettingsSearchIndex.normalize(entry.title);
        for (Resources resources : alternateResources) {
            String title = SettingsSearchIndex.normalize(resources.getString(entry.titleResource));
            if (!title.equals(current) && !titles.contains(title)) titles.add(title);
        }
        return titles;
    }

    static List<String> aliases(int title) {
        return ALIASES.getOrDefault(title, List.of());
    }
}
