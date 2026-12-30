// Modified for NReader by TheSkyC (2026); see NOTICE.
package com.theskyc.nreader.settings;

import android.Manifest;
import android.app.Activity;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.content.res.Resources;
import android.graphics.Point;
import android.graphics.drawable.Drawable;
import android.net.Uri;
import android.os.Build;
import android.os.Environment;
import android.os.Handler;
import android.os.LocaleList;
import android.os.Looper;
import android.text.TextUtils;
import android.util.DisplayMetrics;
import android.view.Gravity;
import android.widget.FrameLayout;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.content.ContextCompat;
import androidx.core.content.res.ResourcesCompat;
import androidx.core.graphics.drawable.DrawableCompat;
import androidx.recyclerview.widget.GridLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.theskyc.nreader.BuildConfig;
import com.theskyc.nreader.CopyToClipboardActivity;
import com.theskyc.nreader.R;
import com.theskyc.nreader.api.components.GenericGallery;
import com.theskyc.nreader.api.enums.Language;
import com.theskyc.nreader.api.enums.SortType;
import com.theskyc.nreader.api.enums.TitleType;
import com.theskyc.nreader.api.local.LocalSortType;
import com.theskyc.nreader.components.CustomCookieJar;
import com.theskyc.nreader.utility.LogUtility;
import com.theskyc.nreader.utility.Utility;
import com.theskyc.nreader.utility.network.NetworkUtil;
import com.franmontiel.persistentcookiejar.cache.SetCookieCache;
import com.franmontiel.persistentcookiejar.persistence.SharedPrefsCookiePersistor;
import com.google.android.material.color.MaterialColors;

import java.io.File;
import java.io.IOException;
import java.io.RandomAccessFile;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.Consumer;

import me.zhanghai.android.fastscroll.FastScrollerBuilder;
import me.zhanghai.android.fastscroll.PopupTextProvider;
import okhttp3.Cookie;
import okhttp3.OkHttpClient;

public class Global {
    public static final String CHANNEL_ID1 = "download_gallery", CHANNEL_ID2 = "create_pdf", CHANNEL_ID3 = "create_zip", CHANNEL_ID4 = "application_updates";
    private static LocaleList notificationChannelLocales;
    public static final String MAINFOLDER_NAME = "NReader";
    public static final String READER_TAP_ACTION_KEY = "reader_tap_action";
    private static final String DOWNLOADFOLDER_NAME = "Download";
    private static final String SCREENFOLDER_NAME = "Screen";
    private static final String PDFFOLDER_NAME = "PDF";
    private static final String UPDATEFOLDER_NAME = "Update";
    private static final String ZIPFOLDER_NAME = "ZIP";
    private static final String BACKUPFOLDER_NAME = "Backup";
    private static final DisplayMetrics lastDisplay = new DisplayMetrics();
    public static volatile OkHttpClient client = null;
    public static File MAINFOLDER;
    public static File DOWNLOADFOLDER;
    public static File SCREENFOLDER;
    public static File PDFFOLDER;
    public static File UPDATEFOLDER;
    public static File ZIPFOLDER;
    public static File BACKUPFOLDER;
    private static Language onlyLanguage;
    private static TitleType titleType;
    private static SortType sortType;
    private static LocalSortType localSortType;
    private static volatile boolean localPinDownloads;
    private static volatile ProxyConfiguration proxyConfiguration = ProxyConfiguration.unavailable(0L);
    private static volatile ProxyStore proxyStore;
    private static volatile boolean proxyInitialized;
    private static final ExecutorService PROXY_WORKER = Executors.newSingleThreadExecutor();
    private static boolean buttonChangePage, hideMultitask, enableBeta, volumeOverride, zoomOneColumn, keepHistory, lockScreen, onlyTag, showTitles, removeAvoidedGalleries, useRtl;
    private static DataUsageType usageMobile, usageWifi;
    private static String lastVersion;
    private static volatile String mirror;
    private static long mirrorGeneration;
    private static int maxHistory, columnCount, maxId, galleryWidth = -1, galleryHeight = -1;
    private static int colPortStat, colLandStat, colPortHist, colLandHist, colPortMain, colLandMain, colPortDownload, colLandDownload, colLandFavorite, colPortFavorite;
    private static boolean infiniteScrollMain, infiniteScrollFavorite, exactTagMatch;
    private static int defaultZoom, offscreenLimit;
    private static Point screenSize;

    public static long recursiveSize(File path) {
        if (path.isFile()) return path.length();
        long size = 0;
        File[] files = path.listFiles();
        if (files == null) return size;
        for (File f : files)
            size += f.isFile() ? f.length() : recursiveSize(f);

        return size;
    }

    public static boolean isExactTagMatch() {
        return exactTagMatch;
    }

    public static int getSearchSuggestionLimit(Context context) {
        int fallback = context.getResources().getInteger(R.integer.search_suggestions_default_count);
        int limit = context.getSharedPreferences("Settings", 0)
            .getInt(context.getString(R.string.preference_key_favorite_limit), fallback);
        return boundSearchSuggestionLimit(context, limit);
    }

    public static void setSearchSuggestionLimit(Context context, int limit) {
        context.getSharedPreferences("Settings", 0).edit()
            .putInt(context.getString(R.string.preference_key_favorite_limit), boundSearchSuggestionLimit(context, limit))
            .apply();
    }

    private static int boundSearchSuggestionLimit(Context context, int limit) {
        return Math.max(0, Math.min(limit, context.getResources().getInteger(R.integer.search_suggestions_max_count)));
    }

    public static String getLastVersion(Context context) {
        if (context != null)
            lastVersion = context.getSharedPreferences("Settings", 0).getString("last_version", "0.0.0");
        return lastVersion;
    }

    public static boolean isEnableBeta() {
        return enableBeta;
    }

    public static void setEnableBeta(boolean enableBeta) {
        Global.enableBeta = enableBeta;
    }

    public static void setLastVersion(Context context) {
        lastVersion = BuildConfig.VERSION_NAME;
        context.getSharedPreferences("Settings", 0).edit().putString("last_version", lastVersion).apply();
    }


    public static int getColLandHistory() {
        return colLandHist;
    }

    public static int getColPortHistory() {
        return colPortHist;
    }

    public static int getColLandStatus() {
        return colLandStat;
    }

    public static int getColPortStatus() {
        return colPortStat;
    }

    public static boolean isDestroyed(Activity activity) {
        return activity.isDestroyed();
    }

    @Nullable
    public static String getDefaultFileParent(Context context) {
        File f;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            f = context.getExternalFilesDir(null);
        } else {
            f = Environment.getExternalStorageDirectory();
        }
        return f == null ? null : f.getAbsolutePath();
    }

    private static void initFilesTree(@NonNull Context context) {
        List<File> files = getUsableFolders(context);
        String path = context.getSharedPreferences("Settings", Context.MODE_PRIVATE).getString(context.getString(R.string.preference_key_save_path), Objects.requireNonNull(getDefaultFileParent(context)));
        File ROOTFOLDER = new File(path);
        //in case the permission is removed
        if (!files.contains(ROOTFOLDER) && !isExternalStorageManager())
            ROOTFOLDER = new File(Objects.requireNonNull(getDefaultFileParent(context)));
        if (!isWritableDirectory(ROOTFOLDER)) {
            File appExternalFolder = context.getExternalFilesDir(null);
            if (appExternalFolder != null && isWritableDirectory(appExternalFolder))
                ROOTFOLDER = appExternalFolder;
        }
        MAINFOLDER = new File(ROOTFOLDER, MAINFOLDER_NAME);
        LogUtility.d(MAINFOLDER);
        DOWNLOADFOLDER = new File(MAINFOLDER, DOWNLOADFOLDER_NAME);
        SCREENFOLDER = new File(MAINFOLDER, SCREENFOLDER_NAME);
        PDFFOLDER = new File(MAINFOLDER, PDFFOLDER_NAME);
        UPDATEFOLDER = new File(MAINFOLDER, UPDATEFOLDER_NAME);
        ZIPFOLDER = new File(MAINFOLDER, ZIPFOLDER_NAME);
        BACKUPFOLDER = new File(MAINFOLDER, BACKUPFOLDER_NAME);
    }

    @Nullable
    public static OkHttpClient getClient() {
        return client;
    }

    @NonNull
    public static synchronized OkHttpClient getClient(@NonNull Context context) {
        if (client == null) initHttpClient(context);
        return client;
    }

    public static int getGalleryWidth() {
        return galleryWidth;
    }

    public static void initScreenSize(AppCompatActivity activity) {
        if (screenSize == null) {
            screenSize = new Point();
            activity.getWindowManager().getDefaultDisplay().getSize(screenSize);
        }
    }

    private static void initGallerySize() {
        galleryHeight = screenSize.y / 2;
        galleryWidth = (galleryHeight * 3) / 4;//the ratio is 3:4
    }

    public static int getGalleryHeight() {
        return galleryHeight;
    }

    public static int getMaxHistory() {
        return maxHistory;
    }

    public static boolean isInfiniteScrollMain() {
        return infiniteScrollMain;
    }

    public static boolean isInfiniteScrollFavorite() {
        return infiniteScrollFavorite;
    }


    private static void initTitleType(@NonNull Context context) {
        SharedPreferences settings = context.getSharedPreferences("Settings", 0);
        String s;
        try {
            s = settings.getString(context.getString(R.string.preference_key_title_type), "pretty");
        } catch (ClassCastException exception) {
            s = "pretty";
        }
        if (s == null) s = "pretty";
        switch (s) {
            case "pretty":
                titleType = TitleType.PRETTY;
                break;
            case "english":
                titleType = TitleType.ENGLISH;
                break;
            case "japanese":
                titleType = TitleType.JAPANESE;
                break;
            default:
                titleType = TitleType.PRETTY;
        }
    }

    public static int getDeviceWidth(@Nullable Activity activity) {
        getDeviceMetrics(activity);
        return lastDisplay.widthPixels;
    }

    public static int getDeviceHeight(@Nullable Activity activity) {
        getDeviceMetrics(activity);
        return lastDisplay.heightPixels;
    }

    private static void getDeviceMetrics(Activity activity) {
        if (activity != null)
            activity.getWindowManager().getDefaultDisplay().getMetrics(lastDisplay);
    }

    public static void initFromShared(@NonNull Context context) {
        SharedPreferences shared = context.getSharedPreferences("Settings", 0);
        initProxyConfiguration(context);
        shared.edit().remove("local_sort").apply();
        localSortType = new LocalSortType(getIntPreference(shared, context.getString(R.string.key_local_sort), 0));
        localPinDownloads = getBooleanPreference(shared, context.getString(R.string.key_local_pin_downloads), false);
        useRtl = getBooleanPreference(shared, context.getString(R.string.preference_key_use_rtl), false);
        String selectedMirror;
        try {
            selectedMirror = shared.getString(context.getString(R.string.preference_key_site_mirror), Utility.ORIGINAL_URL);
        } catch (ClassCastException exception) {
            selectedMirror = Utility.ORIGINAL_URL;
        }
        setMirror(selectedMirror);
        keepHistory = getBooleanPreference(shared, context.getString(R.string.preference_key_keep_history), true);
        removeAvoidedGalleries = getBooleanPreference(shared, context.getString(R.string.preference_key_remove_ignored), true);
        onlyTag = getBooleanPreference(shared, context.getString(R.string.key_ignore_tags), true);
        volumeOverride = getBooleanPreference(shared, context.getString(R.string.preference_key_override_volume), true);
        enableBeta = getBooleanPreference(shared, context.getString(R.string.preference_key_enable_beta), true);
        columnCount = getIntPreference(shared, context.getString(R.string.key_column_count), 2);
        showTitles = getBooleanPreference(shared, context.getString(R.string.preference_key_show_titles), true);
        exactTagMatch = getBooleanPreference(shared, context.getString(R.string.preference_key_exact_title_match), false);
        buttonChangePage = getBooleanPreference(shared, context.getString(R.string.preference_key_change_page_buttons), true);
        lockScreen = getBooleanPreference(shared, context.getString(R.string.preference_key_disable_lock), false);
        hideMultitask = getBooleanPreference(shared, context.getString(R.string.preference_key_hide_multitasking), true);
        infiniteScrollFavorite = getBooleanPreference(shared, context.getString(R.string.key_infinite_scroll_favo), false);
        infiniteScrollMain = getBooleanPreference(shared, context.getString(R.string.key_infinite_scroll_main), false);
        maxId = getIntPreference(shared, context.getString(R.string.key_max_id), 300000);
        offscreenLimit = Math.max(1, getIntPreference(shared, context.getString(R.string.preference_key_offscreen_limit), 5));
        maxHistory = getIntPreference(shared, context.getString(R.string.preference_key_max_history_size), 2);
        defaultZoom = getIntPreference(shared, context.getString(R.string.preference_key_default_zoom), 100);
        colPortMain = getIntPreference(shared, context.getString(R.string.key_column_port_main), 2);
        colLandMain = getIntPreference(shared, context.getString(R.string.key_column_land_main), 4);
        colPortDownload = getIntPreference(shared, context.getString(R.string.key_column_port_down), 2);
        colLandDownload = getIntPreference(shared, context.getString(R.string.key_column_land_down), 4);
        colPortFavorite = getIntPreference(shared, context.getString(R.string.key_column_port_favo), 2);
        colLandFavorite = getIntPreference(shared, context.getString(R.string.key_column_land_favo), 4);
        colPortHist = getIntPreference(shared, context.getString(R.string.key_column_port_hist), 2);
        colLandHist = getIntPreference(shared, context.getString(R.string.key_column_land_hist), 4);
        colPortStat = getIntPreference(shared, context.getString(R.string.key_column_port_stat), 2);
        colLandStat = getIntPreference(shared, context.getString(R.string.key_column_land_stat), 4);
        zoomOneColumn = getBooleanPreference(shared, context.getString(R.string.preference_key_zoom_one_column), false);
        onlyLanguage = getEnumPreference(shared, context.getString(R.string.key_only_language), Language.values(), Language.ALL);
        sortType = getEnumPreference(shared, context.getString(R.string.key_by_popular), SortType.values(), SortType.RECENT_ALL_TIME);
        usageMobile = getEnumPreference(shared, context.getString(R.string.key_mobile_usage), DataUsageType.values(), DataUsageType.FULL);
        usageWifi = getEnumPreference(shared, context.getString(R.string.key_wifi_usage), DataUsageType.values(), DataUsageType.FULL);
        if (onlyLanguage == Language.UNKNOWN) {
            updateOnlyLanguage(context, Language.ALL);
        }

        Login.initLogin(context);
        initHttpClient(context);
        initTitleType(context);
        loadNotificationChannels(context instanceof AppCompatActivity
            ? context : ContextCompat.getContextForLanguage(context));
        NotificationSettings.initializeNotificationManager(context);
        Global.initStorage(context);
    }

    static int getIntPreference(SharedPreferences preferences, String key, int fallback) {
        try {
            return preferences.getInt(key, fallback);
        } catch (ClassCastException exception) {
            return fallback;
        }
    }

    static boolean getBooleanPreference(SharedPreferences preferences, String key, boolean fallback) {
        try {
            return preferences.getBoolean(key, fallback);
        } catch (ClassCastException exception) {
            return fallback;
        }
    }

    static <T> T getEnumPreference(SharedPreferences preferences, String key, T[] values, T fallback) {
        int index = getIntPreference(preferences, key, -1);
        return index >= 0 && index < values.length ? values[index] : fallback;
    }

    public static boolean isButtonChangePage() {
        return buttonChangePage;
    }

    public static void setButtonChangePage(Context context, boolean enabled) {
        context.getSharedPreferences("Settings", 0).edit()
            .putBoolean(context.getString(R.string.preference_key_change_page_buttons), enabled).apply();
        buttonChangePage = enabled;
    }

    public static void setDefaultButtonChangePage(Context context, boolean enabled) {
        context.getSharedPreferences("Settings", 0).edit()
            .putBoolean(context.getString(R.string.preference_key_change_page_buttons), enabled)
            .remove(READER_TAP_ACTION_KEY).apply();
        buttonChangePage = enabled;
    }

    public static void setVolumeOverride(Context context, boolean enabled) {
        context.getSharedPreferences("Settings", 0).edit()
            .putBoolean(context.getString(R.string.preference_key_override_volume), enabled).apply();
        volumeOverride = enabled;
    }

    public static void setReaderKeepScreenOn(Context context, boolean enabled) {
        context.getSharedPreferences("Settings", 0).edit()
            .putBoolean(context.getString(R.string.preference_key_disable_lock), enabled).apply();
        lockScreen = enabled;
    }

    public static boolean hideMultitask() {
        return hideMultitask;
    }

    public static LocalSortType getLocalSortType() {
        return localSortType;
    }

    public static void setLocalSortType(Context context, LocalSortType localSortType) {
        context.getSharedPreferences("Settings", 0).edit().putInt(context.getString(R.string.key_local_sort), localSortType.hashCode()).apply();
        Global.localSortType = localSortType;
        LogUtility.d("Assigning: " + localSortType);
    }

    public static boolean isLocalPinDownloads() {
        return localPinDownloads;
    }

    public static void setLocalPinDownloads(Context context, boolean enabled) {
        context.getSharedPreferences("Settings", 0).edit()
            .putBoolean(context.getString(R.string.key_local_pin_downloads), enabled).apply();
        localPinDownloads = enabled;
    }

    public static String getMirror() {
        return mirror;
    }

    private static synchronized void setMirror(String selectedMirror) {
        if (!java.util.Objects.equals(mirror, selectedMirror)) {
            mirror = selectedMirror;
            mirrorGeneration++;
        }
    }

    public static synchronized long getMirrorGeneration() {
        return mirrorGeneration;
    }

    public static DataUsageType getDownloadPolicy() {
        return getDownloadPolicy(NetworkUtil.getType(), usageWifi, usageMobile);
    }

    public static DataUsageType getDownloadPolicy(NetworkUtil.ConnectionType type) {
        return getDownloadPolicy(type, usageWifi, usageMobile);
    }

    static DataUsageType getDownloadPolicy(NetworkUtil.ConnectionType type, DataUsageType wifi, DataUsageType mobile) {
        switch (type) {
            case WIFI:
                return wifi;
            case CELLULAR:
            case METERED:
                return mobile;
            case UNKNOWN:
            default:
                return DataUsageType.NONE;
        }
    }

    public static boolean volumeOverride() {
        return volumeOverride;
    }

    public static boolean isZoomOneColumn() {
        return zoomOneColumn;
    }

    public static synchronized void reloadHttpClient(@NonNull Context context) {
        initProxyConfiguration(context);
        client = buildHttpClient(context, proxyConfiguration, null);
        Login.isLogged(context);
    }

    private static OkHttpClient buildHttpClient(@NonNull Context context,
                                                @NonNull ProxyConfiguration configuration,
                                                @Nullable okhttp3.CookieJar cookies) {
        SharedPreferences preferences = context.getSharedPreferences("Login", 0);
        OkHttpClient.Builder builder = configuration.applyTo(new OkHttpClient.Builder())
            .cookieJar(
                cookies != null ? cookies : new CustomCookieJar(
                    new SetCookieCache(),
                    new SharedPrefsCookiePersistor(preferences)
                )
            );
        builder.addInterceptor(new ApiAuthInterceptor(context.getApplicationContext()));
        builder.addNetworkInterceptor(new SearchRateLimitInterceptor(context.getApplicationContext()));
        OkHttpClient result = builder.build();
        result.dispatcher().setMaxRequests(25);
        result.dispatcher().setMaxRequestsPerHost(25);
        return result;
    }

    private static synchronized void initProxyConfiguration(@NonNull Context context) {
        if (proxyInitialized) return;
        try {
            ProxyStore store = new ProxyStore(context.getApplicationContext());
            proxyConfiguration = store.load();
            proxyStore = store;
        } catch (IOException | RuntimeException exception) {
            LogUtility.w("Unable to load proxy settings; network clients remain unavailable", exception);
            proxyConfiguration = ProxyConfiguration.unavailable(proxyConfiguration.version + 1L);
        }
        proxyInitialized = true;
    }

    @NonNull
    public static synchronized ProxyConfiguration getProxyConfiguration(@NonNull Context context) {
        if (!proxyInitialized) initProxyConfiguration(context);
        return proxyConfiguration;
    }

    public static synchronized void saveProxyConfiguration(@NonNull Context context,
                                                            @NonNull ProxyConfiguration configuration) throws IOException {
        if (!proxyInitialized) initProxyConfiguration(context);
        if (proxyConfiguration.version == Long.MAX_VALUE) throw new IOException("Proxy configuration version exhausted");
        ProxyConfiguration saved = ProxyConfiguration.fromStored(configuration.mode, configuration.host,
            configuration.port, configuration.username(), configuration.password(), proxyConfiguration.version + 1L);
        Context appContext = context.getApplicationContext();
        OkHttpClient nextClient = buildHttpClient(appContext, saved, client == null ? null : client.cookieJar());
        if (proxyStore == null) proxyStore = new ProxyStore(context.getApplicationContext());
        proxyStore.save(saved);
        client = nextClient;
        proxyConfiguration = saved;
        try {
            Login.isLogged(appContext);
        } catch (RuntimeException exception) {
            LogUtility.w("Unable to initialize account after proxy settings changed: "
                + exception.getClass().getSimpleName());
        }
    }

    /** Persists and publishes a proxy snapshot away from the UI thread. */
    public static void saveProxyConfigurationAsync(@NonNull Context context,
                                                   @NonNull ProxyConfiguration configuration,
                                                   @NonNull Consumer<IOException> callback) {
        Context appContext = context.getApplicationContext();
        PROXY_WORKER.execute(() -> {
            IOException failure = null;
            try {
                saveProxyConfiguration(appContext, configuration);
            } catch (IOException | RuntimeException exception) {
                failure = exception instanceof IOException ? (IOException) exception
                    : new IOException("Unable to save proxy settings", exception);
            }
            IOException result = failure;
            new Handler(Looper.getMainLooper()).post(() -> callback.accept(result));
        });
    }

    @NonNull
    public static synchronized OkHttpClient.Builder applyProxy(@NonNull OkHttpClient.Builder builder) {
        return proxyConfiguration.applyTo(builder);
    }

    @NonNull
    public static synchronized OkHttpClient.Builder applyProxy(@NonNull Context context, @NonNull OkHttpClient.Builder builder) {
        getProxyConfiguration(context.getApplicationContext());
        return proxyConfiguration.applyTo(builder);
    }

    private static void initHttpClient(@NonNull Context context) {
        if (client != null) return;
        reloadHttpClient(context);
    }

    public static int getOffscreenLimit() {
        return offscreenLimit;
    }

    public static boolean hasUpdateSource() {
        return !BuildConfig.UPDATE_REPOSITORY.isEmpty() || !BuildConfig.UPDATE_ENDPOINT.isEmpty();
    }

    public static boolean shouldCheckForUpdates(Context context) {
        return hasUpdateSource()
            && context.getSharedPreferences("Settings", 0).getBoolean(context.getString(R.string.preference_key_check_update), true);
    }

    public static Drawable getImagePlaceholder(Resources resources) {
        return ResourcesCompat.getDrawable(resources, R.drawable.ic_image_placeholder, null);
    }

    public static float getDefaultZoom() {
        return ((float) defaultZoom) / 100f;
    }

    public static TitleType getTitleType() {
        return titleType;
    }

    public static boolean removeAvoidedGalleries() {
        return removeAvoidedGalleries;
    }

    @NonNull
    public static Language getOnlyLanguage() {
        return onlyLanguage;
    }

    public static boolean isOnlyTag() {
        return onlyTag;
    }

    public static boolean isLockScreen() {
        return lockScreen;
    }

    public static int getColLandDownload() {
        return colLandDownload;
    }

    public static int getColPortMain() {
        return colPortMain;
    }

    public static int getColLandMain() {
        return colLandMain;
    }

    public static int getColPortDownload() {
        return colPortDownload;
    }

    public static int getColLandFavorite() {
        return colLandFavorite;
    }

    public static int getColPortFavorite() {
        return colPortFavorite;
    }

    public static boolean isKeepHistory() {
        return keepHistory;
    }

    public static boolean useRtl() {
        return useRtl;
    }

    public static boolean showTitles() {
        return showTitles;
    }

    public static SortType getSortType() {
        return sortType;
    }


    public static int getColumnCount() {
        return columnCount;
    }

    public static int getMaxId() {
        return maxId;
    }

    public static void initStorage(Context context) {
        if (!Global.hasStoragePermission(context)) return;
        Global.initFilesTree(context);
        boolean[] bools = new boolean[]{
            Global.MAINFOLDER.mkdirs(),
            Global.DOWNLOADFOLDER.mkdirs(),
            Global.PDFFOLDER.mkdirs(),
            Global.UPDATEFOLDER.mkdirs(),
            Global.SCREENFOLDER.mkdirs(),
            Global.ZIPFOLDER.mkdirs(),
            Global.BACKUPFOLDER.mkdirs(),
        };
        LogUtility.d(
            "0:" + context.getFilesDir() + '\n' +
                "1:" + Global.MAINFOLDER + bools[0] + '\n' +
                "2:" + Global.DOWNLOADFOLDER + bools[1] + '\n' +
                "3:" + Global.PDFFOLDER + bools[2] + '\n' +
                "4:" + Global.UPDATEFOLDER + bools[3] + '\n' +
                "5:" + Global.SCREENFOLDER + bools[4] + '\n' +
                "5:" + Global.ZIPFOLDER + bools[5] + '\n' +
                "6:" + Global.BACKUPFOLDER + bools[6] + '\n'
        );

        try {
            //noinspection ResultOfMethodCallIgnored
            new File(Global.MAINFOLDER, ".nomedia").createNewFile();
        } catch (IOException e) {
            LogUtility.e("Couldn't create nomedia file", e);
        }
    }

    private static boolean isWritableDirectory(@Nullable File directory) {
        if (directory == null) return false;
        if (!directory.isDirectory() && !directory.mkdirs()) return false;
        if (!directory.isDirectory()) return false;
        try {
            File probe = File.createTempFile(".nreader-write-", ".tmp", directory);
            return probe.delete();
        } catch (IOException ignored) {
            return false;
        }
    }

    public static void updateOnlyLanguage(@NonNull Context context, @NonNull Language type) {
        context.getSharedPreferences("Settings", 0).edit().putInt(context.getString((R.string.key_only_language)), type.ordinal()).apply();
        onlyLanguage = type;
    }

    public static void updateSortType(@NonNull Context context, @NonNull SortType sortType) {
        context.getSharedPreferences("Settings", 0).edit().putInt(context.getString((R.string.key_by_popular)), sortType.ordinal()).apply();
        Global.sortType = sortType;
    }

    public static void updateColumnCount(@NonNull Context context, int count) {
        context.getSharedPreferences("Settings", 0).edit().putInt(context.getString((R.string.key_column_count)), count).apply();
        columnCount = count;
    }

    public static void updateMaxId(@NonNull Context context, int id) {
        context.getSharedPreferences("Settings", 0).edit().putInt(context.getString((R.string.key_max_id)), id).apply();
        maxId = id;
    }

    public static int getStatusBarHeight(Context context) {
        return context.getResources().getDimensionPixelSize(R.dimen.status_bar_height);
    }

    public static int getNavigationBarHeight(Context context) {
        return context.getResources().getDimensionPixelSize(R.dimen.nav_header_height);
    }

    public static void shareURL(Context context, String title, String url) {
        Intent sendIntent = new Intent();
        sendIntent.setAction(Intent.ACTION_SEND);
        sendIntent.putExtra(Intent.EXTRA_TEXT, title + ": " + url);
        sendIntent.setType("text/plain");
        Intent clipboardIntent = new Intent(context, CopyToClipboardActivity.class);
        clipboardIntent.setData(Uri.parse(url));
        Intent chooserIntent = Intent.createChooser(sendIntent, context.getString(R.string.share_with));
        chooserIntent.putExtra(Intent.EXTRA_INITIAL_INTENTS, new Intent[]{clipboardIntent});
        context.startActivity(chooserIntent);
    }

    public static void shareGallery(Context context, GenericGallery gallery) {
        shareURL(context, gallery.getTitle(), Utility.getBaseUrl() + "g/" + gallery.getId());
    }

    public static void setTint(Context context, Drawable drawable) {
        if (drawable == null) return;
        DrawableCompat.setTint(drawable, MaterialColors.getColor(context, R.attr.colorOnSurface,
            context.getColor(R.color.tint_dark)));
    }

    private static synchronized void loadNotificationChannels(@NonNull Context context) {
        LocaleList locales = context.getResources().getConfiguration().getLocales();
        NotificationManager notificationManager = context.getSystemService(NotificationManager.class);
        if (notificationManager == null) return;
        if (locales.equals(notificationChannelLocales)) {
            List<String> channelIds = new ArrayList<>(4);
            for (NotificationChannel channel : notificationManager.getNotificationChannels()) {
                channelIds.add(channel.getId());
            }
            if (channelIds.containsAll(Arrays.asList(CHANNEL_ID1, CHANNEL_ID2, CHANNEL_ID3, CHANNEL_ID4))) return;
        }
        NotificationChannel channel1 = new NotificationChannel(CHANNEL_ID1, context.getString(R.string.channel1_name), NotificationManager.IMPORTANCE_DEFAULT);
        NotificationChannel channel2 = new NotificationChannel(CHANNEL_ID2, context.getString(R.string.channel2_name), NotificationManager.IMPORTANCE_DEFAULT);
        NotificationChannel channel3 = new NotificationChannel(CHANNEL_ID3, context.getString(R.string.channel3_name), NotificationManager.IMPORTANCE_DEFAULT);
        NotificationChannel channel4 = new NotificationChannel(CHANNEL_ID4, context.getString(R.string.channel4_name), NotificationManager.IMPORTANCE_DEFAULT);
        channel1.setDescription(context.getString(R.string.channel1_description));
        channel2.setDescription(context.getString(R.string.channel2_description));
        channel3.setDescription(context.getString(R.string.channel3_description));
        channel4.setDescription(context.getString(R.string.channel4_description));
        notificationManager.createNotificationChannels(Arrays.asList(channel1, channel2, channel3, channel4));
        notificationChannelLocales = locales;
    }

    public static List<File> getUsableFolders(Context context) {
        List<File> strings = new ArrayList<>(3);
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R)
            strings.add(Environment.getExternalStorageDirectory());

        File[] files = context.getExternalFilesDirs(null);
        strings.addAll(Arrays.asList(files));
        return strings;
    }

    public static boolean hasStoragePermission(Context context) {
        if(Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            return true; //We don't check permission on Android 13
        } else {
            return ContextCompat.checkSelfPermission(context, Manifest.permission.WRITE_EXTERNAL_STORAGE) == PackageManager.PERMISSION_GRANTED;
        }
    }

    public static boolean isJPEGCorrupted(String path) {
        if (!new File(path).exists()) return true;
        try (RandomAccessFile fh = new RandomAccessFile(path, "r")) {
            long length = fh.length();
            if (length < 10L) {
                return true;
            }
            fh.seek(length - 2);
            byte[] eoi = new byte[2];
            fh.read(eoi);
            return eoi[0] != (byte) 0xFF || eoi[1] != (byte) 0xD9; // FF D9
        } catch (IOException e) {
            LogUtility.e(e.getMessage(), e);
        }
        return true;
    }

    private static File findGalleryFolder(File directory, int id) {
        if (directory == null || !directory.exists() || !directory.isDirectory()) return null;
        String fileName = "." + id;
        File[] tmp = directory.listFiles();
        if (tmp == null) return null;
        for (File tmp2 : tmp) {
            if (tmp2.isDirectory() && new File(tmp2, fileName).exists()) {
                return tmp2;
            }
        }
        return null;
    }

    @Nullable
    private static File findGalleryFolder(int id) {
        return findGalleryFolder(Global.DOWNLOADFOLDER, id);
    }

    @Nullable
    public static File findGalleryFolder(Context context, int id) {
        if (id < 1) return null;
        if (context == null) return findGalleryFolder(id);
        for (File dir : getUsableFolders(context)) {
            dir = new File(dir, MAINFOLDER_NAME);
            dir = new File(dir, DOWNLOADFOLDER_NAME);
            File f = findGalleryFolder(dir, id);
            if (f != null) return f;
        }
        return null;
    }

    public static void initActivity(AppCompatActivity context) {
        initScreenSize(context);
        initGallerySize();
        loadNotificationChannels(context);
    }

    public static boolean deleteLocalGallery(File folder) {
        if (folder == null) return true;
        java.nio.file.Path root = folder.toPath();
        if (java.nio.file.Files.notExists(root, java.nio.file.LinkOption.NOFOLLOW_LINKS)) return true;
        try {
            java.nio.file.Files.walkFileTree(root, new java.nio.file.SimpleFileVisitor<java.nio.file.Path>() {
                @Override
                public java.nio.file.FileVisitResult visitFile(java.nio.file.Path file,
                    java.nio.file.attribute.BasicFileAttributes attributes) throws IOException {
                    java.nio.file.Files.deleteIfExists(file);
                    return java.nio.file.FileVisitResult.CONTINUE;
                }

                @Override
                public java.nio.file.FileVisitResult postVisitDirectory(java.nio.file.Path directory,
                    IOException error) throws IOException {
                    if (error != null) throw error;
                    java.nio.file.Files.deleteIfExists(directory);
                    return java.nio.file.FileVisitResult.CONTINUE;
                }
            });
            return true;
        } catch (IOException | SecurityException error) {
            LogUtility.w("Unable to delete local gallery files: " + error.getClass().getSimpleName());
            return false;
        }
    }

    public static void recursiveDelete(File file) {
        if (file == null || !file.exists()) return;
        if (file.isDirectory()) {
            File[] files = file.listFiles();
            if (files == null) return;
            for (File x : files) recursiveDelete(x);
        }
        //noinspection ResultOfMethodCallIgnored
        file.delete();
    }

    public static boolean isExternalStorageManager() {
        return Build.VERSION.SDK_INT < Build.VERSION_CODES.R || Environment.isExternalStorageManager();
    }

    public static void applyFastScroller(RecyclerView recycler) {
        if (recycler == null) return;
        int thumbResource = recycler.getLayoutManager() instanceof GridLayoutManager
            ? R.drawable.thumb_grid : R.drawable.thumb;
        Drawable drawable = ContextCompat.getDrawable(recycler.getContext(), thumbResource);
        if (drawable == null) return;
        FastScrollerBuilder builder = new FastScrollerBuilder(recycler)
            .setTrackDrawable(ContextCompat.getDrawable(recycler.getContext(), R.drawable.fast_scroller_track))
            .setThumbDrawable(drawable);
        if (recycler.getAdapter() instanceof PopupTextProvider) {
            builder.setPopupTextProvider((PopupTextProvider) recycler.getAdapter())
                .setPopupStyle(Global::styleFastScrollerPopup);
        }
        builder.build();
    }

    private static void styleFastScrollerPopup(TextView popup) {
        Resources resources = popup.getResources();
        FrameLayout.LayoutParams layoutParams = (FrameLayout.LayoutParams) popup.getLayoutParams();
        layoutParams.gravity = Gravity.END | Gravity.CENTER_VERTICAL;
        layoutParams.setMarginEnd(resources.getDimensionPixelOffset(R.dimen.fast_scroller_popup_margin_end));
        popup.setLayoutParams(layoutParams);
        popup.setBackground(ContextCompat.getDrawable(popup.getContext(), R.drawable.fast_scroller_popup));
        popup.setMinWidth(resources.getDimensionPixelSize(R.dimen.fast_scroller_popup_min_width));
        popup.setMinHeight(resources.getDimensionPixelSize(R.dimen.fast_scroller_popup_min_height));
        popup.setEllipsize(TextUtils.TruncateAt.MIDDLE);
        popup.setGravity(Gravity.CENTER);
        popup.setIncludeFontPadding(false);
        popup.setSingleLine(true);
        popup.setTextAppearance(com.google.android.material.R.style.TextAppearance_Material3_LabelLarge);
        popup.setTextColor(com.google.android.material.color.MaterialColors.getColor(
            popup, com.google.android.material.R.attr.colorOnPrimaryContainer));
        int horizontalPadding = resources.getDimensionPixelSize(R.dimen.fast_scroller_popup_horizontal_padding);
        popup.setPaddingRelative(horizontalPadding, 0, horizontalPadding, 0);
        popup.setElevation(resources.getDimension(R.dimen.fast_scroller_popup_elevation));
    }

    public enum DataUsageType {NONE, THUMBNAIL, FULL}


}
