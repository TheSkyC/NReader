package com.theskyc.nreader;

import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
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
import android.view.animation.AnimationUtils;
import android.view.animation.Interpolator;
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
import androidx.core.view.OneShotPreDrawListener;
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
    private static final int PROGRESS_MAX_LEVEL = 10_000;
    private static final long PAGE_TRANSITION_DURATION_MS = 320;
    private static final String[] THEMES = {"light", "dark", "black"};
    private static final int[][] PAGE_ENTRANCE_TARGETS = {
        {R.id.onboarding_welcome_mark},
        {R.id.onboarding_appearance_choices},
        {R.id.onboarding_tag_translation, R.id.onboarding_tag_translation_glasses,
            R.id.onboarding_tag_translation_ponytail}
    };

    private FrameLayout topBar;
    private MaterialButton backButton;
    private final View[] headerEndViews = new View[PAGE_COUNT];
    private LinearLayout progress;
    private LinearLayout actions;
    private MaterialButton primaryAction;
    private ViewPager2 pager;
    private ValueAnimator pageTransition;
    private int page;
    private boolean pageEntrancePending;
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
        pageEntrancePending = savedInstanceState == null && page == PAGE_WELCOME;
        if (mainIntent == null) mainIntent = new Intent(this, MainActivity.class);
        initializeHeader();
        initializeProgress();
        updateProgress(page);
        initializePrimaryAction();
        pager.setAdapter(new PageAdapter());
        pager.setCurrentItem(page, false);
        pager.setPageTransformer((view, offset) -> {
            float distance = Math.min(1f, Math.abs(offset));
            view.setAlpha(ValueAnimator.areAnimatorsEnabled() ? 1f - 0.12f * distance : 1f);
        });
        pager.registerOnPageChangeCallback(new ViewPager2.OnPageChangeCallback() {
            @Override
            public void onPageScrolled(int position, float positionOffset, int positionOffsetPixels) {
                if (ValueAnimator.areAnimatorsEnabled()) {
                    float pagePosition = position + positionOffset;
                    updateProgress(pagePosition);
                    updateHeader(pagePosition);
                }
            }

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
        OneShotPreDrawListener.add(pager, () -> showCurrentPage(false));
    }

    @Override
    protected void onSaveInstanceState(@NonNull Bundle state) {
        state.putInt(STATE_PAGE, page);
        state.putParcelable(STATE_MAIN_INTENT, mainIntent);
        super.onSaveInstanceState(state);
    }

    private void changePage(int position) {
        if (!ValueAnimator.areAnimatorsEnabled() || pager.getWidth() == 0 || !pager.beginFakeDrag()) {
            pager.setCurrentItem(position, false);
            return;
        }

        int distance = (pager.getCurrentItem() - position) * pager.getWidth();
        if (pager.getLayoutDirection() == View.LAYOUT_DIRECTION_RTL) distance = -distance;

        // Drive the pager itself so taps and swipes share the same progress and fade.
        pageTransition = ValueAnimator.ofInt(0, distance);
        pageTransition.setDuration(PAGE_TRANSITION_DURATION_MS);
        pageTransition.setInterpolator(AnimationUtils.loadInterpolator(this, android.R.interpolator.fast_out_slow_in));
        pageTransition.addUpdateListener(new ValueAnimator.AnimatorUpdateListener() {
            private int previousDistance;

            @Override
            public void onAnimationUpdate(@NonNull ValueAnimator animation) {
                int currentDistance = (int) animation.getAnimatedValue();
                if (!pager.fakeDragBy(currentDistance - previousDistance)) animation.cancel();
                previousDistance = currentDistance;
            }
        });
        pageTransition.addListener(new AnimatorListenerAdapter() {
            @Override
            public void onAnimationEnd(@NonNull Animator animation) {
                pageTransition = null;
                if (pager.isFakeDragging()) pager.endFakeDrag();
            }
        });
        pageTransition.start();
    }

    @Override
    protected void onStop() {
        translationFeedDialog.cancelTask();
        super.onStop();
    }

    @Override
    protected void onDestroy() {
        if (pageTransition != null) {
            pageTransition.removeAllListeners();
            pageTransition.cancel();
        }
        translationFeedDialog.close();
        super.onDestroy();
    }

    private void syncCurrentPage() {
        int position = pager.getCurrentItem();
        updateProgress(position);
        if (position == page) {
            updateHeader(position);
            if (pageEntrancePending) OneShotPreDrawListener.add(pager, () -> showCurrentPage(false));
            return;
        }
        boolean moveKeyboardFocus = !pager.isInTouchMode() && (topBar.hasFocus() || actions.hasFocus());
        View previousPage = pager.findViewWithTag(page);
        if (previousPage != null) {
            ViewCompat.setAccessibilityPaneTitle(previousPage, null);
            // Reset a retained page after it has moved offscreen.
            preparePageEntrance(previousPage, page);
        }
        page = position;
        pageEntrancePending = true;
        OnboardingState.setPage(this, position);
        renderNavigation();
        OneShotPreDrawListener.add(pager, () -> {
            if (position == page) showCurrentPage(moveKeyboardFocus);
        });
    }

    private void showCurrentPage(boolean moveKeyboardFocus) {
        if (pager.getScrollState() != ViewPager2.SCROLL_STATE_IDLE) return;
        View activePage = pager.findViewWithTag(page);
        if (activePage == null) return;
        if (pageEntrancePending) {
            preparePageEntrance(activePage, page);
            revealPage(activePage, page, ValueAnimator.areAnimatorsEnabled());
        }
        TextView heading = activePage.findViewWithTag("onboarding_heading");
        if (heading == null) return;
        ViewCompat.setAccessibilityPaneTitle(activePage, heading.getText());
        if (moveKeyboardFocus) {
            heading.setFocusable(true);
            heading.requestFocus();
        }
    }

    private void preparePageEntrance(View content, int position) {
        boolean animate = ValueAnimator.areAnimatorsEnabled();
        float startAlpha = position == PAGE_TAGS ? 0f : 0.86f;
        for (int id : PAGE_ENTRANCE_TARGETS[position]) {
            View target = content.findViewById(id);
            target.animate().cancel();
            target.setAlpha(animate ? startAlpha : 1f);
            target.setTranslationY(animate ? dp(4) : 0f);
        }
    }

    private void revealPage(View content, int position, boolean animate) {
        if (position == page) pageEntrancePending = false;
        Interpolator easing = animate
            ? AnimationUtils.loadInterpolator(this, android.R.interpolator.fast_out_slow_in) : null;
        int delay = 0;
        for (int id : PAGE_ENTRANCE_TARGETS[position]) {
            View target = content.findViewById(id);
            if (animate) {
                target.animate().alpha(1f).translationY(0f).setStartDelay(delay)
                    .setDuration(160).setInterpolator(easing).start();
                delay += 30;
            } else {
                target.animate().cancel();
                target.setAlpha(1f);
                target.setTranslationY(0f);
            }
        }
    }

    private void initializeProgress() {
        for (int index = 0; index < PAGE_COUNT; index++) {
            View segment = new View(this);
            LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(0, dp(4), 1);
            if (index > 0) params.setMarginStart(dp(6));
            segment.setBackgroundResource(R.drawable.onboarding_progress_segment);
            progress.addView(segment, params);
        }
    }

    private void updateProgress(float pagePosition) {
        for (int index = 0; index < PAGE_COUNT; index++) {
            float fill = Math.max(0f, Math.min(1f, pagePosition + 1f - index));
            progress.getChildAt(index).getBackground().setLevel(Math.round(fill * PROGRESS_MAX_LEVEL));
        }
    }

    private void initializeHeader() {
        LinearLayout stepRow = new LinearLayout(this);
        stepRow.setGravity(Gravity.CENTER_VERTICAL);
        topBar.addView(stepRow, new FrameLayout.LayoutParams(-1, -2, Gravity.CENTER_VERTICAL));

        backButton = textButton(getString(R.string.onboarding_back));
        backButton.setOnClickListener(view -> {
            if (page != PAGE_WELCOME) getOnBackPressedDispatcher().onBackPressed();
        });
        stepRow.addView(backButton, new LinearLayout.LayoutParams(-2, -2));

        FrameLayout stepLabels = new FrameLayout(this);
        LinearLayout.LayoutParams labelParams = new LinearLayout.LayoutParams(0, -2, 1f);
        labelParams.setMarginStart(dp(12));
        stepRow.addView(stepLabels, labelParams);
        for (int index = PAGE_APPEARANCE; index < PAGE_COUNT; index++) {
            TextView step = bodyText(getString(R.string.onboarding_step, index + 1, PAGE_COUNT));
            step.setGravity(Gravity.END | Gravity.CENTER_VERTICAL);
            stepLabels.addView(step, new FrameLayout.LayoutParams(-2, -2, Gravity.END | Gravity.CENTER_VERTICAL));
            headerEndViews[index] = step;
        }

        Locale locale = getResources().getConfiguration().getLocales().get(0);
        MaterialButton language = textButton(capitalize(locale.getDisplayName(locale), locale));
        ViewCompat.setTooltipText(language, getString(R.string.onboarding_language_accessibility));
        language.setOnClickListener(view -> {
            if (page == PAGE_WELCOME && pager.getScrollState() == ViewPager2.SCROLL_STATE_IDLE && !finishing) {
                showLanguagePicker(view);
            }
        });
        topBar.addView(language, new FrameLayout.LayoutParams(-2, -2, Gravity.END | Gravity.CENTER_VERTICAL));
        headerEndViews[PAGE_WELCOME] = language;
    }

    private void updateHeader(float pagePosition) {
        float travel = dp(4);
        // Keep Back in place between the last two pages. Fade between labels without overlapping them.
        float backAmount = Math.max(0f, Math.min(1f, 2f * pagePosition - 1f));
        applyHeaderMotion(backButton, backAmount, travel * (1f - backAmount), page != PAGE_WELCOME);
        for (int index = 0; index < PAGE_COUNT; index++) {
            float offset = index - pagePosition;
            float amount = Math.max(0f, 1f - 2f * Math.abs(offset));
            float shift = Math.copySign(travel * (1f - amount), offset);
            applyHeaderMotion(headerEndViews[index], amount, shift, index == page);
        }
    }

    private void applyHeaderMotion(View view, float amount, float translation, boolean active) {
        view.setVisibility(amount > 0f || active ? View.VISIBLE : View.INVISIBLE);
        view.setAlpha(amount * amount * (3f - 2f * amount));
        view.setTranslationY(translation);
    }

    private void renderNavigation() {
        boolean welcome = page == PAGE_WELCOME;
        backButton.setFocusable(!welcome);
        backButton.setImportantForAccessibility(welcome
            ? View.IMPORTANT_FOR_ACCESSIBILITY_NO : View.IMPORTANT_FOR_ACCESSIBILITY_AUTO);
        headerEndViews[PAGE_WELCOME].setFocusable(welcome);
        for (int index = 0; index < PAGE_COUNT; index++) {
            headerEndViews[index].setImportantForAccessibility(index == page
                ? View.IMPORTANT_FOR_ACCESSIBILITY_AUTO : View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        }
        updateHeader(page);
        progress.setContentDescription(welcome ? getString(R.string.onboarding_step, 1, PAGE_COUNT) : null);
        primaryAction.setText(page == PAGE_TAGS ? R.string.onboarding_start_browsing : R.string.onboarding_continue);
    }

    private void initializePrimaryAction() {
        primaryAction = new MaterialButton(this);
        primaryAction.setMinHeight(dp(52));
        actions.addView(primaryAction, new LinearLayout.LayoutParams(-1, -2));
        int width = View.MeasureSpec.makeMeasureSpec(actions.getLayoutParams().width, View.MeasureSpec.EXACTLY);
        int height = View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED);
        primaryAction.setText(R.string.onboarding_continue);
        primaryAction.measure(width, height);
        int continueHeight = primaryAction.getMeasuredHeight();
        primaryAction.setText(R.string.onboarding_start_browsing);
        primaryAction.measure(width, height);
        primaryAction.setMinHeight(Math.max(continueHeight, primaryAction.getMeasuredHeight()));
        primaryAction.setOnClickListener(view -> {
            if (pager.getScrollState() != ViewPager2.SCROLL_STATE_IDLE || finishing) return;
            if (page < PAGE_TAGS) changePage(page + 1);
            else finishOnboarding();
        });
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
            ViewCompat.setAccessibilityPaneTitle(scroll, null);
            scroll.scrollTo(0, 0);
            LinearLayout content = scroll.findViewById(R.id.onboarding_content);
            content.removeAllViews();
            content.setGravity(position == PAGE_WELCOME ? Gravity.CENTER : Gravity.CENTER_HORIZONTAL);
            if (position == PAGE_WELCOME) buildWelcomePage(content);
            else if (position == PAGE_APPEARANCE) buildAppearancePage(content);
            else buildTagsPage(content);
        }

        @Override
        public void onViewAttachedToWindow(@NonNull RecyclerView.ViewHolder holder) {
            int position = holder.getBindingAdapterPosition();
            if (position != RecyclerView.NO_POSITION && (position != page || pageEntrancePending)) {
                preparePageEntrance(holder.itemView, position);
            }
        }

        @Override
        public int getItemCount() {
            return PAGE_COUNT;
        }
    }

    private void buildWelcomePage(LinearLayout content) {
        FrameLayout tile = new FrameLayout(this);
        tile.setId(R.id.onboarding_welcome_mark);
        tile.setBackgroundResource(R.drawable.bg_nreader_mark);
        ImageView mark = new ImageView(this);
        mark.setImageResource(R.drawable.ic_nreader_mark);
        mark.setContentDescription(getString(R.string.app_name));
        tile.addView(mark, new FrameLayout.LayoutParams(-1, -1));
        boolean compact = getResources().getConfiguration().orientation == Configuration.ORIENTATION_LANDSCAPE;
        int markSize = dp(compact ? 48 : 88);
        LinearLayout.LayoutParams tileParams = new LinearLayout.LayoutParams(markSize, markSize);
        tileParams.bottomMargin = dp(compact ? 8 : 20);
        content.addView(tile, tileParams);
        addHeading(content, getString(R.string.onboarding_welcome_title));
        addBody(content, getString(R.string.onboarding_welcome_copy));
        MaterialButton importBackup = textButton(getString(R.string.onboarding_import_backup));
        importBackup.setOnClickListener(view -> {
            settingsLauncher.launch(new Intent(this, SettingsActivity.class).putExtra(EXTRA_IMPORT_BACKUP, true));
        });
        LinearLayout.LayoutParams importParams = new LinearLayout.LayoutParams(-2, -2);
        importParams.topMargin = dp(compact ? 0 : 8);
        content.addView(importBackup, importParams);
    }

    private void buildAppearancePage(LinearLayout content) {
        addHeading(content, getString(R.string.onboarding_appearance_title));
        addBody(content, getString(R.string.onboarding_appearance_copy));
        LinearLayout choices = new LinearLayout(this);
        choices.setId(R.id.onboarding_appearance_choices);
        choices.setOrientation(LinearLayout.VERTICAL);
        boolean compact = getResources().getConfiguration().orientation == Configuration.ORIENTATION_LANDSCAPE;
        LinearLayout.LayoutParams choicesParams = new LinearLayout.LayoutParams(-1, -2);
        choicesParams.topMargin = dp(compact ? 0 : 8);
        content.addView(choices, choicesParams);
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
            radio.setPaddingRelative(dp(12), radio.getPaddingTop(), dp(12), radio.getPaddingBottom());
            radio.setChecked(value.equals(draftTheme));
            choice.addView(radio, new MaterialCardView.LayoutParams(-1, -2));
            choice.setStrokeWidth(dp(radio.isChecked() ? 2 : 1));
            choice.setStrokeColor(MaterialColors.getColor(choice, radio.isChecked()
                ? R.attr.colorPrimary
                : com.google.android.material.R.attr.colorOutlineVariant));
            LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-1, -2);
            if (index > 0) params.topMargin = dp(compact ? 8 : 12);
            choices.addView(choice, params);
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
        browse.setOnClickListener(view -> {
            revealPage(content, PAGE_TAGS, false);
            translationFeedDialog.browse();
        });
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
