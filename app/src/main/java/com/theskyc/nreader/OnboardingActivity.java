package com.theskyc.nreader;

import android.animation.ValueAnimator;
import android.annotation.SuppressLint;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.res.Configuration;
import android.content.res.XmlResourceParser;
import android.os.Build;
import android.os.Bundle;
import android.view.Gravity;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.view.accessibility.AccessibilityEvent;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.RadioButton;
import android.widget.ScrollView;
import android.widget.TextView;

import androidx.activity.OnBackPressedCallback;
import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatDelegate;
import androidx.core.os.LocaleListCompat;
import androidx.core.view.AccessibilityDelegateCompat;
import androidx.core.view.ViewCompat;
import androidx.core.view.accessibility.AccessibilityNodeInfoCompat;
import androidx.recyclerview.widget.RecyclerView;
import androidx.viewpager2.widget.ViewPager2;

import com.google.android.material.button.MaterialButton;
import com.google.android.material.card.MaterialCardView;
import com.google.android.material.color.MaterialColors;
import com.theskyc.nreader.components.activities.CrashApplication;
import com.theskyc.nreader.components.activities.GeneralActivity;

import org.xmlpull.v1.XmlPullParser;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

public final class OnboardingActivity extends GeneralActivity {
    static final String EXTRA_MAIN_INTENT = "onboarding_main_intent";
    static final String EXTRA_IMPORT_BACKUP = "onboarding_import_backup";
    private static final String STATE_PAGE = "onboarding_page";
    private static final String STATE_MAIN_INTENT = "onboarding_main_intent_state";
    private static final int PAGE_WELCOME = 0;
    private static final int PAGE_APPEARANCE = 1;
    private static final int PAGE_TAGS = 2;
    private static final int PAGE_COUNT = 3;
    private static final String[] THEMES = {"light", "dark", "black"};

    private LinearLayout topBar;
    private LinearLayout progress;
    private LinearLayout actions;
    private ViewPager2 pager;
    private int page;
    private String draftTheme;
    private final TagTranslationFeedDialog translationFeedDialog = new TagTranslationFeedDialog(this, null);
    private Intent mainIntent;
    private boolean finishing;
    private ActivityResultLauncher<Intent> settingsLauncher;

    @Override
    protected void attachBaseContext(Context newBase) {
        draftTheme = OnboardingState.draftTheme(newBase);
        getDelegate().setLocalNightMode("light".equals(draftTheme)
            ? AppCompatDelegate.MODE_NIGHT_NO : AppCompatDelegate.MODE_NIGHT_YES);
        super.attachBaseContext(newBase);
    }

    @Override
    protected boolean isBlackThemeSelected() {
        return "black".equals(draftTheme);
    }

    static Intent createIntent(Context context, Intent mainIntent) {
        return new Intent(context, OnboardingActivity.class).putExtra(EXTRA_MAIN_INTENT, mainIntent);
    }

    static boolean shouldLaunch(Context context, Intent intent) {
        return OnboardingState.shouldShow(context)
            && Intent.ACTION_MAIN.equals(intent.getAction())
            && intent.hasCategory(Intent.CATEGORY_LAUNCHER);
    }

    @Override
    protected void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_onboarding);
        topBar = findViewById(R.id.onboarding_top_bar);
        progress = findViewById(R.id.onboarding_progress);
        actions = findViewById(R.id.onboarding_actions);
        pager = findViewById(R.id.onboarding_pager);
        applyContentMaxWidth();
        settingsLauncher = registerForActivityResult(new ActivityResultContracts.StartActivityForResult(), result -> {
            if (result.getResultCode() != RESULT_OK) return;
            finishAfterRestore();
        });
        getOnBackPressedDispatcher().addCallback(this, new OnBackPressedCallback(true) {
            @Override
            public void handleOnBackPressed() {
                if (pager.getScrollState() != ViewPager2.SCROLL_STATE_IDLE || finishing) return;
                if (page > PAGE_WELCOME) {
                    changePage(page - 1);
                } else {
                    OnboardingState.setPage(OnboardingActivity.this, PAGE_WELCOME);
                    setEnabled(false);
                    getOnBackPressedDispatcher().onBackPressed();
                }
            }
        });
        if (savedInstanceState == null) {
            page = OnboardingState.page(this);
            mainIntent = getIntent().getParcelableExtra(EXTRA_MAIN_INTENT);
        } else {
            page = savedInstanceState.getInt(STATE_PAGE, OnboardingState.page(this));
            mainIntent = savedInstanceState.getParcelable(STATE_MAIN_INTENT);
        }
        if (mainIntent == null) mainIntent = new Intent(this, MainActivity.class);
        pager.setAdapter(new PageAdapter());
        pager.setCurrentItem(page, false);
        pager.registerOnPageChangeCallback(new ViewPager2.OnPageChangeCallback() {
            @Override
            public void onPageSelected(int position) {
                if (pager.getScrollState() == ViewPager2.SCROLL_STATE_IDLE) syncCurrentPage();
            }

            @Override
            public void onPageScrollStateChanged(int state) {
                if (state == ViewPager2.SCROLL_STATE_IDLE) syncCurrentPage();
            }
        });
        renderNavigation();
    }

    @Override
    protected void onSaveInstanceState(@NonNull Bundle state) {
        state.putInt(STATE_PAGE, page);
        state.putParcelable(STATE_MAIN_INTENT, mainIntent);
        super.onSaveInstanceState(state);
    }

    private void changePage(int position) {
        pager.setCurrentItem(position, ValueAnimator.areAnimatorsEnabled());
    }

    @Override
    protected void onStop() {
        translationFeedDialog.cancelTask();
        super.onStop();
    }

    @Override
    protected void onDestroy() {
        translationFeedDialog.close();
        super.onDestroy();
    }

    private void syncCurrentPage() {
        int position = pager.getCurrentItem();
        if (position == page) return;
        page = position;
        OnboardingState.setPage(this, position);
        renderNavigation();
        pager.post(() -> {
            if (position != page) return;
            View activePage = pager.findViewWithTag(position);
            if (activePage == null) return;
            View heading = activePage.findViewWithTag("onboarding_heading");
            if (heading != null) heading.sendAccessibilityEvent(AccessibilityEvent.TYPE_VIEW_FOCUSED);
        });
    }

    private void renderNavigation() {
        topBar.removeAllViews();
        progress.removeAllViews();
        actions.removeAllViews();
        String step = getString(R.string.onboarding_step, page + 1, PAGE_COUNT);
        if (page == PAGE_WELCOME) {
            topBar.addView(new View(this), new LinearLayout.LayoutParams(0, 1, 1));
            Locale locale = getResources().getConfiguration().getLocales().get(0);
            MaterialButton language = textButton(capitalize(locale.getDisplayName(locale), locale));
            ViewCompat.setTooltipText(language, getString(R.string.onboarding_language_accessibility));
            language.setOnClickListener(view -> showLanguagePicker(view));
            topBar.addView(language);
            progress.setContentDescription(step);
        } else {
            MaterialButton back = textButton(getString(R.string.onboarding_back));
            back.setOnClickListener(view -> getOnBackPressedDispatcher().onBackPressed());
            topBar.addView(back);
            topBar.addView(new View(this), new LinearLayout.LayoutParams(0, 1, 1));
            topBar.addView(bodyText(step));
            progress.setContentDescription(null);
        }
        for (int index = 0; index < PAGE_COUNT; index++) {
            View segment = new View(this);
            LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(0, dp(4), 1);
            if (index > 0) params.setMarginStart(dp(6));
            segment.setLayoutParams(params);
            segment.setBackgroundResource(index <= page
                ? R.drawable.onboarding_progress_active : R.drawable.onboarding_progress_inactive);
            progress.addView(segment);
        }
        MaterialButton primary = new MaterialButton(this);
        primary.setText(page == PAGE_TAGS ? R.string.onboarding_start_browsing : R.string.onboarding_continue);
        primary.setMinHeight(dp(52));
        primary.setOnClickListener(view -> {
            if (pager.getScrollState() != ViewPager2.SCROLL_STATE_IDLE || finishing) return;
            if (page < PAGE_TAGS) changePage(page + 1);
            else finishOnboarding();
        });
        actions.addView(primary, new LinearLayout.LayoutParams(-1, -2));
        if (page == PAGE_WELCOME) {
            MaterialButton importBackup = textButton(getString(R.string.onboarding_import_backup));
            importBackup.setOnClickListener(view -> {
                settingsLauncher.launch(new Intent(this, SettingsActivity.class).putExtra(EXTRA_IMPORT_BACKUP, true));
            });
            actions.addView(importBackup, new LinearLayout.LayoutParams(-1, -2));
        }
    }

    private final class PageAdapter extends RecyclerView.Adapter<RecyclerView.ViewHolder> {
        @NonNull
        @Override
        public RecyclerView.ViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
            View view = LayoutInflater.from(parent.getContext()).inflate(R.layout.item_onboarding_page, parent, false);
            return new RecyclerView.ViewHolder(view) {};
        }

        @Override
        public void onBindViewHolder(@NonNull RecyclerView.ViewHolder holder, int position) {
            ScrollView scroll = (ScrollView) holder.itemView;
            scroll.setTag(position);
            scroll.scrollTo(0, 0);
            LinearLayout content = scroll.findViewById(R.id.onboarding_content);
            content.removeAllViews();
            if (getResources().getConfiguration().orientation == Configuration.ORIENTATION_LANDSCAPE) {
                content.setPadding(0, dp(8), 0, dp(12));
            }
            if (position == PAGE_WELCOME) buildWelcomePage(content);
            else if (position == PAGE_APPEARANCE) buildAppearancePage(content);
            else buildTagsPage(content);
        }

        @Override
        public int getItemCount() {
            return PAGE_COUNT;
        }
    }

    private void buildWelcomePage(LinearLayout content) {
        FrameLayout tile = new FrameLayout(this);
        tile.setBackgroundResource(R.drawable.bg_nreader_mark);
        ImageView mark = new ImageView(this);
        mark.setImageResource(R.drawable.ic_nreader_mark);
        mark.setContentDescription(getString(R.string.app_name));
        tile.addView(mark, new FrameLayout.LayoutParams(-1, -1));
        boolean compact = getResources().getConfiguration().orientation == Configuration.ORIENTATION_LANDSCAPE;
        int markSize = dp(compact ? 48 : 88);
        LinearLayout.LayoutParams tileParams = new LinearLayout.LayoutParams(markSize, markSize);
        tileParams.bottomMargin = dp(compact ? 8 : 28);
        content.addView(tile, tileParams);
        addHeading(content, getString(R.string.onboarding_welcome_title));
        addBody(content, getString(R.string.onboarding_welcome_copy));
    }

    private void buildAppearancePage(LinearLayout content) {
        addHeading(content, getString(R.string.onboarding_appearance_title));
        addBody(content, getString(R.string.onboarding_appearance_copy));
        String[] labels = new String[]{
            getString(R.string.onboarding_theme_light),
            getString(R.string.onboarding_theme_dark),
            getString(R.string.onboarding_theme_black)
        };
        for (int index = 0; index < THEMES.length; index++) {
            String value = THEMES[index];
            MaterialCardView choice = card();
            RadioButton radio = new RadioButton(this);
            radio.setText(labels[index]);
            radio.setTextAppearance(com.google.android.material.R.style.TextAppearance_Material3_BodyLarge);
            radio.setMinHeight(dp(52));
            radio.setChecked(value.equals(draftTheme));
            choice.addView(radio, new MaterialCardView.LayoutParams(-1, -2));
            choice.setStrokeWidth(dp(radio.isChecked() ? 2 : 1));
            choice.setStrokeColor(MaterialColors.getColor(choice, radio.isChecked()
                ? R.attr.colorPrimary
                : com.google.android.material.R.attr.colorOutlineVariant));
            LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-1, -2);
            params.bottomMargin = dp(8);
            content.addView(choice, params);
            radio.setOnClickListener(view -> {
                if (value.equals(draftTheme)) return;
                OnboardingState.setDraftTheme(this, value);
                recreate();
            });
        }
    }

    private void buildTagsPage(LinearLayout content) {
        LayoutInflater.from(this).inflate(R.layout.content_onboarding_tags, content, true);
        ViewCompat.setAccessibilityHeading(content.findViewById(R.id.onboarding_tags_heading), true);
        Locale locale = getResources().getConfiguration().getLocales().get(0);
        if (Locale.ENGLISH.getLanguage().equals(locale.getLanguage())) {
            content.findViewById(R.id.onboarding_tag_example_language).setVisibility(View.VISIBLE);
        }
        View browse = content.findViewById(R.id.onboarding_browse_tag_languages);
        if (!TagTranslationFeedDialog.isAvailable()) {
            browse.setVisibility(View.GONE);
            return;
        }
        ViewCompat.setScreenReaderFocusable(browse, true);
        ViewCompat.setAccessibilityDelegate(browse, new AccessibilityDelegateCompat() {
            @Override
            public void onInitializeAccessibilityNodeInfo(@NonNull View host,
                                                         @NonNull AccessibilityNodeInfoCompat info) {
                super.onInitializeAccessibilityNodeInfo(host, info);
                info.setClassName(Button.class.getName());
            }
        });
        browse.setOnClickListener(view -> translationFeedDialog.browse());
    }

    private MaterialCardView card() {
        return new MaterialCardView(this);
    }

    private void addHeading(LinearLayout content, String text) {
        TextView heading = bodyText(text);
        heading.setTag("onboarding_heading");
        ViewCompat.setAccessibilityHeading(heading, true);
        heading.setGravity(Gravity.CENTER);
        heading.setTextAppearance(com.google.android.material.R.style.TextAppearance_Material3_HeadlineMedium);
        heading.setTextColor(MaterialColors.getColor(heading, com.google.android.material.R.attr.colorOnSurface));
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-1, -2);
        boolean compact = getResources().getConfiguration().orientation == Configuration.ORIENTATION_LANDSCAPE;
        params.setMargins(0, dp(compact ? 4 : 8), 0, dp(compact ? 8 : 12));
        content.addView(heading, params);
    }

    private void addBody(LinearLayout content, String text) {
        TextView body = bodyText(text);
        body.setGravity(Gravity.CENTER);
        body.setTextAppearance(com.google.android.material.R.style.TextAppearance_Material3_BodyLarge);
        body.setTextColor(MaterialColors.getColor(body, com.google.android.material.R.attr.colorOnSurfaceVariant));
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-1, -2);
        params.setMargins(0, 0, 0, dp(12));
        content.addView(body, params);
    }

    private TextView bodyText(String text) {
        TextView body = new TextView(this);
        body.setText(text);
        return body;
    }

    private MaterialButton textButton(String text) {
        MaterialButton button = new MaterialButton(this, null,
            com.google.android.material.R.attr.materialButtonOutlinedStyle);
        button.setText(text);
        button.setMinHeight(dp(48));
        return button;
    }

    private void showLanguagePicker(View focusTarget) {
        LocaleListCompat supported = getSupportedLocales();
        List<Locale> locales = new ArrayList<>();
        locales.add(null);
        for (int index = 0; index < supported.size(); index++) {
            Locale locale = supported.get(index);
            if (locale != null) locales.add(locale);
        }
        String[] labels = new String[locales.size()];
        SharedPreferences preferences = getSharedPreferences("Settings", MODE_PRIVATE);
        Locale selected = AppCompatDelegate.getApplicationLocales().get(0);
        int checked = 0;
        for (int index = 0; index < locales.size(); index++) {
            Locale locale = locales.get(index);
            labels[index] = locale == null ? getString(R.string.onboarding_system_default)
                : capitalize(locale.getDisplayName(locale), locale);
            if (locale != null && locale.equals(selected)) checked = index;
        }
        int initialSelection = checked;
        new AlertDialog.Builder(this)
            .setTitle(R.string.change_language)
            .setSingleChoiceItems(labels, checked, (dialog, which) -> {
                dialog.dismiss();
                if (which == initialSelection) return;
                Locale locale = locales.get(which);
                String value = locale == null ? getString(R.string.key_default_value) : locale.toLanguageTag();
                preferences.edit().putString(getString(R.string.preference_key_language), value).apply();
                LocaleListCompat appLocales = locale == null ? LocaleListCompat.getEmptyLocaleList()
                    : LocaleListCompat.forLanguageTags(value);
                AppCompatDelegate.setApplicationLocales(appLocales);
            })
            .setNegativeButton(R.string.cancel, null)
            .setOnDismissListener(dialog -> focusTarget.post(focusTarget::requestFocus))
            .show();
    }

    @SuppressLint("DiscouragedApi")
    private LocaleListCompat getSupportedLocales() {
        int resource = getResources().getIdentifier("_generated_res_locale_config", "xml", getPackageName());
        if (resource == 0) return LocaleListCompat.getEmptyLocaleList();
        List<String> tags = new ArrayList<>();
        try (XmlResourceParser parser = getResources().getXml(resource)) {
            while (parser.getEventType() != XmlPullParser.END_DOCUMENT) {
                if (parser.getEventType() == XmlPullParser.START_TAG && "locale".equals(parser.getName())) {
                    String tag = parser.getAttributeValue(0);
                    if (tag != null) tags.add(tag);
                }
                parser.next();
            }
        } catch (Exception error) {
            return LocaleListCompat.getEmptyLocaleList();
        }
        return LocaleListCompat.forLanguageTags(String.join(",", tags));
    }

    private static String capitalize(String value, Locale locale) {
        if (value.isEmpty()) return value;
        return value.substring(0, 1).toUpperCase(locale) + value.substring(1);
    }

    private int dp(float value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }

    private void applyContentMaxWidth() {
        int availableWidth = getResources().getDisplayMetrics().widthPixels - dp(48);
        int width = Math.min(availableWidth, dp(480));
        for (View view : new View[]{topBar, progress, pager, actions}) {
            LinearLayout.LayoutParams params = (LinearLayout.LayoutParams) view.getLayoutParams();
            params.width = width;
            params.gravity = Gravity.CENTER_HORIZONTAL;
            view.setLayoutParams(params);
        }
    }

    private void finishOnboarding() {
        if (finishing) return;
        finishing = true;
        persistTheme(draftTheme);
        OnboardingState.complete(this);
        startDestination(false);
    }

    private void finishAfterRestore() {
        if (finishing) return;
        finishing = true;
        SharedPreferences settings = getSharedPreferences("Settings", MODE_PRIVATE);
        applyTheme(settings.getString(getString(R.string.preference_key_theme_select), "light"));
        String language = settings.getString(getString(R.string.preference_key_language),
            getString(R.string.key_default_value));
        AppCompatDelegate.setApplicationLocales(getString(R.string.key_default_value).equals(language)
            ? LocaleListCompat.getEmptyLocaleList() : LocaleListCompat.forLanguageTags(language));
        OnboardingState.complete(this);
        startDestination(true);
    }

    private void startDestination(boolean restoredState) {
        Intent destination = new Intent(mainIntent);
        destination.setClass(this, MainActivity.class);
        destination.addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP);
        if (restoredState && getSharedPreferences("Settings", MODE_PRIVATE)
            .getBoolean(getString(R.string.preference_key_has_credentials), false)) {
            Intent authentication = new Intent(destination);
            authentication.setClass(this, PINActivity.class);
            startActivity(authentication);
        } else {
            startActivity(destination);
        }
        finish();
    }

    @SuppressLint("ApplySharedPref")
    private void persistTheme(String theme) {
        SharedPreferences settings = getSharedPreferences("Settings", MODE_PRIVATE);
        boolean black = "black".equals(theme);
        settings.edit()
            .putString(getString(R.string.preference_key_theme_select), theme)
            .putBoolean(getString(R.string.preference_key_black_theme), black)
            .commit();
        applyTheme(theme);
    }

    private void applyTheme(String theme) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            android.app.UiModeManager manager = getSystemService(android.app.UiModeManager.class);
            manager.setApplicationNightMode("light".equals(theme)
                ? android.app.UiModeManager.MODE_NIGHT_NO : android.app.UiModeManager.MODE_NIGHT_YES);
        } else {
            CrashApplication.setDarkLightTheme(theme, this);
        }
    }
}
