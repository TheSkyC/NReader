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
        // Appearance and lists
        Map.entry(R.string.settings_appearance, List.of("appearance", "ui", "interface", "界面", "介面")),
        Map.entry(R.string.change_theme, List.of(
            "theme", "夜间模式", "夜間模式", "深色模式", "ダークモード", "dark mode", "night mode",
            "amoled", "black theme", "light mode", "夜间", "夜間", "深色", "纯黑", "純黑",
            "浅色", "淺色", "ライトモード")),
        Map.entry(R.string.change_language, List.of(
            "language", "app language", "locale", "应用语言", "應用程式語言", "アプリの言語")),
        Map.entry(R.string.settings_list_layout, List.of(
            "grid layout", "grid columns", "网格布局", "網格版面", "格子布局", "グリッド表示")),
        Map.entry(R.string.main_column_count, List.of("home columns", "首页列数", "首頁欄數")),
        Map.entry(R.string.favorite_column_count, List.of("favorite columns", "收藏列数", "收藏欄數")),
        Map.entry(R.string.history_column_count, List.of("history columns", "历史列数", "歷史欄數")),
        Map.entry(R.string.download_column_count, List.of("download columns", "下载列数", "下載欄數")),
        Map.entry(R.string.status_column_count, List.of("status columns", "状态列数", "狀態欄數")),
        Map.entry(R.string.list_compact_columns, List.of(
            "compact grid", "narrow window columns", "窄屏列数", "窄螢幕欄數")),
        Map.entry(R.string.list_wide_columns, List.of(
            "wide grid", "tablet columns", "宽屏列数", "寬螢幕欄數", "平板列数", "平板欄數")),
        Map.entry(R.string.infinite_scroll, List.of(
            "endless scroll", "continuous list scrolling", "连续滚动", "連續捲動", "無限捲動")),
        Map.entry(R.string.settings_galleries, List.of("gallery", "comics", "漫画", "漫畫", "画廊", "畫廊")),
        Map.entry(R.string.settings_gallery_display, List.of(
            "gallery cards", "作品卡片", "显示作品", "顯示作品", "ギャラリーカード")),
        Map.entry(R.string.show_gallery_titles, List.of(
            "show titles", "hide titles", "显示作品名", "隐藏标题", "隱藏標題")),
        Map.entry(R.string.change_title_type, List.of(
            "title language", "english title", "japanese title", "英文标题", "英文標題",
            "日文标题", "日文標題", "日本語タイトル")),

        // Reader
        Map.entry(R.string.settings_reader, List.of("reader", "viewer", "阅读器", "閱讀器", "ビューア")),
        Map.entry(R.string.settings_reading_experience, List.of("reader experience")),
        Map.entry(R.string.settings_turning, List.of("paging", "page turn", "換頁", "ページめくり")),
        Map.entry(R.string.enable_right_to_left, List.of(
            "rtl", "manga direction", "从右往左", "從右往左", "右到左", "右開き")),
        Map.entry(R.string.title_change_page_buttons, List.of(
            "tap to turn", "touch to turn", "点击翻页", "點擊翻頁", "触屏翻页", "觸控翻頁", "タップでページ送り")),
        Map.entry(R.string.volume_change_setting, List.of(
            "volume keys", "volume buttons", "音量ボタン")),
        Map.entry(R.string.instant_page_turn, List.of(
            "page turn animation", "disable page animation", "翻頁動畫", "ページめくりアニメーション")),
        Map.entry(R.string.disable_lock_title, List.of(
            "keep awake", "screen timeout", "常亮", "wakelock", "不息屏", "不熄屏", "螢幕常亮", "スリープ防止")),
        Map.entry(R.string.settings_zoom, List.of("magnification", "画面缩放", "畫面縮放", "拡大縮小")),
        Map.entry(R.string.zoom_one_column, List.of(
            "pinch to zoom", "double tap zoom", "双指缩放", "雙指縮放", "双击放大", "雙擊放大", "ピンチズーム")),
        Map.entry(R.string.default_zoom, List.of(
            "zoom level", "缩放比例", "縮放比例", "放大倍数", "放大倍率", "ズーム倍率")),
        Map.entry(R.string.title_offscreen_limit, List.of(
            "adjacent pages", "offscreen limit", "保留页数", "保留頁數", "前後のページ数")),
        Map.entry(R.string.title_reader_prefetch, List.of(
            "preload", "preload pages", "预读", "預讀", "先読み")),
        Map.entry(R.string.title_reader_prefetch_byte_budget, List.of(
            "prefetch limit", "prefetch data limit", "预加载上限", "預載上限", "先読み通信量")),
        Map.entry(R.string.title_reader_prefetch_metered, List.of(
            "metered prefetch", "cellular prefetch", "流量预加载", "行動數據預載")),
        Map.entry(R.string.title_reader_prefetch_metrics, List.of(
            "prefetch stats", "预读统计", "預讀統計", "先読み統計")),
        Map.entry(R.string.title_reader_wait_metrics, List.of(
            "page load time", "reader latency", "翻页耗时", "翻頁耗時", "ページ表示時間")),
        Map.entry(R.string.settings_history_status, List.of(
            "reading records", "阅读记录", "閱讀紀錄")),
        Map.entry(R.string.history_size, List.of("history limit", "历史上限", "歷史上限", "閱讀紀錄上限")),
        Map.entry(R.string.manage_statuses, List.of("reading status", "阅读状态", "閱讀狀態")),
        Map.entry(R.string.favorite_action_mode_title, List.of(
            "favorite action", "favorite button behavior", "收藏操作", "收藏按鍵", "お気に入りボタン")),

        // Search, filters, and tags
        Map.entry(R.string.settings_search, List.of("gallery search", "作品搜索", "作品搜尋", "ギャラリー検索")),
        Map.entry(R.string.keep_history, List.of(
            "search history", "incognito search", "搜索记录", "搜尋紀錄", "无痕搜索", "無痕搜尋", "検索記録")),
        Map.entry(R.string.exact_title_match_title, List.of(
            "exact tag match", "精确匹配", "精確比對", "精确标签", "精確標籤", "完全一致")),
        Map.entry(R.string.settings_popular_tags, List.of(
            "suggested tags", "trending tags", "热门标签", "熱門標籤", "おすすめタグ")),
        Map.entry(R.string.settings_content_filter, List.of(
            "content blocking", "内容屏蔽", "內容過濾", "內容封鎖", "コンテンツ制限")),
        Map.entry(R.string.ignore_tags, List.of(
            "blocked tags", "tag blacklist", "blacklist", "黑名单", "黑名單",
            "屏蔽标签", "封鎖標籤", "ブロックタグ")),
        Map.entry(R.string.remove_ignored_galleries, List.of(
            "hide blocked galleries", "隐藏屏蔽作品", "隱藏封鎖作品", "屏蔽作品", "封鎖作品")),
        Map.entry(R.string.settings_tag_data, List.of("tag data", "tag database", "标签数据库", "標籤資料庫")),
        Map.entry(R.string.settings_tag_display, List.of("tag appearance", "标签样式", "標籤樣式")),
        Map.entry(R.string.tag_display_format_title, List.of(
            "tag namespace", "tag format", "命名空间", "命名空間", "标签格式", "標籤格式", "名前空間")),
        Map.entry(R.string.tag_display_language_title, List.of(
            "tag language", "tag translation", "标签语言", "標籤語言", "标签翻译", "標籤翻譯", "タグ翻訳")),
        Map.entry(R.string.settings_tag_language_packs, List.of(
            "translation pack", "language packs", "翻译包", "翻譯包", "翻訳パック")),
        Map.entry(R.string.tag_catalog_check_updates, List.of(
            "update tags", "标签更新", "標籤更新", "更新标签库", "更新標籤庫", "タグ一覧を更新")),
        Map.entry(R.string.tag_rule_transfer_title, List.of(
            "transfer tag rules", "export tag rules", "import tag rules", "导出标签规则",
            "导入标签规则", "匯出標籤規則", "匯入標籤規則")),

        // Downloads, network images, and notifications
        Map.entry(R.string.settings_downloads, List.of("downloads", "offline", "离线", "離線", "オフライン")),
        Map.entry(R.string.settings_download_behavior, List.of("download settings", "下载设置", "下載設定")),
        Map.entry(R.string.settings_download_default_method, List.of(
            "download type", "archive download", "单页下载", "單頁下載", "归档下载", "封存下載")),
        Map.entry(R.string.settings_download_show_options, List.of(
            "download prompt", "download dialog", "下载弹窗", "下載彈窗", "ダウンロード確認")),
        Map.entry(R.string.folder_location, List.of(
            "download folder", "download path", "storage location", "下载路径", "下載路徑",
            "下载目录", "下載目錄", "保存位置", "儲存位置", "保存先")),
        Map.entry(R.string.title_fetch_metadata, List.of(
            "repair download metadata", "补全作品信息", "補齊作品資料", "メタデータ補完")),
        Map.entry(R.string.settings_storage, List.of("storage", "disk space", "磁盘空间", "磁碟空間", "ストレージ容量")),
        Map.entry(R.string.settings_storage_maintenance, List.of(
            "storage cleanup", "磁盘清理", "磁碟清理", "ストレージの整理")),
        Map.entry(R.string.data_usage_settings, List.of(
            "data saver", "image data usage", "省流", "省流量", "節省流量", "データ節約")),
        Map.entry(R.string.settings_network_images, List.of(
            "image quality", "图片质量", "圖片品質", "画像品質")),
        Map.entry(R.string.mobile_data_usage_setting, List.of(
            "4g", "5g", "lte", "cellular images", "蜂窝数据", "行動網路", "移动网络", "モバイル通信")),
        Map.entry(R.string.wifi_data_usage_setting, List.of("wifi", "wi-fi", "wlan", "无线网络", "無線網路")),
        Map.entry(R.string.settings_notifications, List.of(
            "notifications", "notification settings", "通知设置", "通知設定")),
        Map.entry(R.string.notification_permission_title, List.of(
            "notification permission", "download notifications", "export notifications",
            "通知权限", "通知權限", "下载通知", "下載通知", "导出通知", "匯出通知", "通知許可")),
        Map.entry(R.string.maximum_notification_count, List.of("notification limit", "通知上限")),

        // Caches
        Map.entry(R.string.settings_cache_management, List.of("快取", "缓存", "キャッシュ", "cache", "缓存设置", "快取設定")),
        Map.entry(R.string.title_managed_cache_usage, List.of(
            "total cache usage", "total cache size", "缓存大小", "快取大小", "缓存用了多少", "快取佔用", "キャッシュ使用量")),
        Map.entry(R.string.clear_managed_caches, List.of(
            "clear cache", "purge cache", "清除缓存", "清理缓存", "清除快取", "清理快取", "キャッシュを消す")),
        Map.entry(R.string.settings_image_cache, List.of(
            "圖片快取", "图片快取", "image cache", "thumbnail cache", "缩略图缓存", "縮圖快取", "サムネイルキャッシュ")),
        Map.entry(R.string.title_image_cache_quota, List.of(
            "圖片快取上限", "图片快取上限", "快取上限", "cache limit",
            "image cache size", "图片缓存容量", "圖片快取容量", "画像キャッシュ容量")),
        Map.entry(R.string.clear_image_cache, List.of(
            "purge image cache", "clear thumbnails", "清理图片缓存", "清理圖片快取", "清除缩略图缓存", "清除縮圖快取")),
        Map.entry(R.string.settings_gallery_detail_cache, List.of(
            "detail cache", "詳情快取", "詳細キャッシュ")),
        Map.entry(R.string.title_gallery_detail_limit, List.of(
            "detail cache records", "详情条数", "詳情筆數")),
        Map.entry(R.string.title_gallery_detail_quota, List.of("detail cache size", "详情缓存大小", "詳情快取大小")),
        Map.entry(R.string.title_gallery_detail_usage, List.of(
            "detail cache usage", "详情缓存占用", "詳情快取用量")),
        Map.entry(R.string.title_gallery_detail_metrics, List.of(
            "detail cache stats", "详情缓存命中率", "詳情快取命中率")),
        Map.entry(R.string.clear_gallery_details, List.of(
            "clear detail cache", "清理详情缓存", "清理詳情快取")),
        Map.entry(R.string.settings_online_favorite_cache, List.of(
            "favorite cache", "お気に入りキャッシュ")),
        Map.entry(R.string.title_online_favorite_state_limit, List.of(
            "favorite state limit", "收藏状态上限", "收藏狀態上限")),
        Map.entry(R.string.title_online_favorite_state_usage, List.of(
            "favorite state cache usage", "收藏状态缓存用量", "收藏狀態快取用量")),
        Map.entry(R.string.title_online_favorite_page_limit, List.of(
            "favorite page limit", "收藏页数上限", "收藏頁數上限")),
        Map.entry(R.string.title_online_favorite_page_quota, List.of(
            "favorite cache size", "favorite page cache quota", "收藏缓存容量", "收藏快取容量")),
        Map.entry(R.string.title_online_favorite_page_usage, List.of(
            "favorite page cache usage", "收藏列表缓存占用", "收藏清單快取用量")),
        Map.entry(R.string.title_online_favorite_page_metrics, List.of(
            "favorite cache stats", "收藏缓存统计", "收藏快取統計")),
        Map.entry(R.string.clear_online_favorite_pages, List.of(
            "clear favorite cache", "清理收藏缓存", "清理收藏快取")),
        Map.entry(R.string.settings_search_page_cache, List.of(
            "browse cache", "search cache", "浏览缓存", "瀏覽快取", "搜索缓存", "搜尋快取")),
        Map.entry(R.string.title_search_page_quota, List.of(
            "search cache size", "browse cache size", "搜索缓存容量", "搜尋快取容量", "浏览缓存上限", "瀏覽快取上限")),
        Map.entry(R.string.title_search_page_usage, List.of(
            "browse cache usage", "浏览缓存占用", "瀏覽快取用量")),
        Map.entry(R.string.title_search_page_metrics, List.of(
            "browse cache stats", "浏览缓存统计", "瀏覽快取統計")),
        Map.entry(R.string.clear_search_pages, List.of(
            "clear browse cache", "clear search cache", "清理浏览缓存", "清理瀏覽快取", "清除搜索缓存", "清除搜尋快取")),
        Map.entry(R.string.settings_reader_snapshot_cache, List.of(
            "reader snapshots", "阅读快照", "閱讀快照", "閲覧スナップショット")),
        Map.entry(R.string.title_reader_snapshot_usage, List.of(
            "snapshot storage", "快照占用", "快照用量", "スナップショット使用量")),
        Map.entry(R.string.clear_reader_snapshots_action, List.of(
            "delete reader snapshots", "清理阅读快照", "清理閱讀快照")),

        // Network and API
        Map.entry(R.string.proxy_title, List.of(
            "proxy", "http proxy", "代理", "プロキシ", "代理服务器", "代理伺服器", "プロキシサーバー")),
        Map.entry(R.string.title_site_mirror, List.of(
            "alternate domain", "site domain", "域名", "網域", "备用站点", "備用網站", "ミラーサイト")),
        Map.entry(R.string.api_management_title, List.of("api settings", "API 接口", "API 介面")),
        Map.entry(R.string.api_baseline_title, List.of("api spec")),
        Map.entry(R.string.api_policy_title, List.of("api policy", "API 规则", "API 規則", "API ポリシー")),
        Map.entry(R.string.api_source_title, List.of("api source", "API 来源", "API 來源")),
        Map.entry(R.string.api_check_title, List.of("api version check", "API 版本检查", "API 版本檢查")),
        Map.entry(R.string.api_status_title, List.of("api status", "API 状态", "API 狀態", "API ステータス")),
        Map.entry(R.string.api_history_title, List.of("api check history", "API 检查记录", "API 檢查紀錄")),

        // Privacy and accounts
        Map.entry(R.string.settings_privacy, List.of("privacy", "security", "隐私保护", "隱私保護", "安全性")),
        Map.entry(R.string.use_device_credentials, List.of(
            "app lock", "biometric unlock", "fingerprint", "face unlock", "pin",
            "应用锁", "應用鎖", "指纹", "指紋", "人脸解锁", "臉部辨識", "生体認証", "アプリロック")),
        Map.entry(R.string.secure_window_title, List.of(
            "screenshot", "screen recording", "截图", "屏幕录像", "スクリーンショット")),
        Map.entry(R.string.disguise_app_in_drawer, List.of(
            "calculator", "fake icon", "disguise", "伪装图标", "偽裝圖示", "计算器图标", "計算機圖示", "電卓")),
        Map.entry(R.string.accounts_title, List.of(
            "login", "sign in", "account management", "登录", "登入", "账户", "帳戶", "ログイン")),
        Map.entry(R.string.auto_reauthenticate_title, List.of(
            "auto login", "restore session", "自动登录", "自動登入", "自動ログイン")),
        Map.entry(R.string.clear_departed_account_cache_title, List.of(
            "account cache", "clear on account switch", "清理账号缓存", "清理帳號快取")),
        Map.entry(R.string.use_account_tag, List.of(
            "account tags", "账号标签设置", "帳號標籤設定", "アカウントのタグ設定")),
        Map.entry(R.string.settings_web_data, List.of("browser data", "浏览器数据", "瀏覽器資料")),
        Map.entry(R.string.settings_clear_web_cookies, List.of(
            "clear cookies", "delete cookies", "清理 Cookie", "刪除 Cookie", "Cookie を消去")),

        // Backups, updates, and support
        Map.entry(R.string.settings_data_maintenance, List.of("data management", "数据管理", "資料管理")),
        Map.entry(R.string.settings_backup, List.of(
            "backup", "migration", "data transfer", "迁移", "遷移", "换机", "換機", "機種変更")),
        Map.entry(R.string.export_data, List.of(
            "create backup", "backup file", "创建备份", "建立備份", "バックアップを作成")),
        Map.entry(R.string.import_data, List.of(
            "restore backup", "import backup", "恢复备份", "還原備份", "バックアップを復元")),
        Map.entry(R.string.restore_snapshot, List.of(
            "rollback import", "undo import", "撤销导入", "復原匯入", "インポートを取り消す")),
        Map.entry(R.string.update_settings, List.of("update preferences", "应用更新设置", "應用程式更新設定")),
        Map.entry(R.string.check_for_updates, List.of(
            "update app", "upgrade", "new version", "升级", "升級", "检查新版本", "檢查新版本")),
        Map.entry(R.string.check_for_update_on_startup, List.of(
            "automatic update check", "自动检查更新", "自動檢查更新", "アップデートの自動確認")),
        Map.entry(R.string.check_beta_releases, List.of(
            "beta channel", "preview releases", "内测版", "內測版", "预览版", "預覽版", "ベータチャネル")),
        Map.entry(R.string.settings_compatibility, List.of("troubleshooting", "故障排查", "疑難排解", "トラブルシューティング")),
        Map.entry(R.string.settings_support, List.of("help", "說明", "ヘルプ")),
        Map.entry(R.string.copy_logs, List.of("logcat", "crash logs", "崩溃日志", "當機記錄", "クラッシュログ")),
        Map.entry(R.string.copy_settings_to_clipboard, List.of(
            "copy configuration", "复制配置", "複製組態", "設定をコピー")),
        Map.entry(R.string.send_bug_on_github, List.of(
            "bug report", "feedback", "问题反馈", "問題回報", "バグ報告")),
        Map.entry(R.string.settings_about, List.of(
            "about", "about nreader", "app info", "app version", "version", "关于 NReader", "關於 NReader",
            "版本", "版本号", "版本號", "应用版本", "應用程式版本", "应用信息", "應用程式資訊",
            "このアプリについて", "アプリバージョン")),
        Map.entry(R.string.app_name, List.of(
            "credits", "license", "licence", "open source", "鸣谢", "致谢", "开源", "開源",
            "開源授權", "开源许可", "クレジット", "ライセンス"))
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
