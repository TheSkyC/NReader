// Modified for NReader by TheSkyC (2026); see NOTICE.
package com.theskyc.nreader.components.activities;

import android.content.SharedPreferences;
import android.content.res.Resources;
import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;

import androidx.annotation.Nullable;
import androidx.appcompat.app.AppCompatActivity;

import com.theskyc.nreader.R;
import com.theskyc.nreader.components.feedback.FeedbackCenter;
import com.theskyc.nreader.components.feedback.FeedbackMessage;
import com.theskyc.nreader.components.views.CFTokenView;
import com.theskyc.nreader.settings.Global;
import com.theskyc.nreader.utility.DebugImageMask;

import java.lang.ref.WeakReference;

public abstract class GeneralActivity extends AppCompatActivity {
    private static WeakReference<GeneralActivity> lastActivity;
    private boolean isFastScrollerApplied = false;
    private CFTokenView tokenView = null;
    private boolean imagesMasked;
    private boolean blackTheme;
    private final SharedPreferences.OnSharedPreferenceChangeListener secureWindowListener = (preferences, key) -> {
        if (getString(R.string.preference_key_secure_window).equals(key)) {
            runOnUiThread(this::applySecureWindowPreference);
        }
    };

    public static @Nullable
    CFTokenView getLastCFView() {
        if (lastActivity == null) return null;
        GeneralActivity activity = lastActivity.get();
        if (activity != null && !activity.isFinishing() && !activity.isDestroyed()) {
            activity.runOnUiThread(activity::inflateWebView);
            return activity.tokenView;
        }
        return null;
    }

    private void inflateWebView() {
        if (isFinishing() || isDestroyed()) return;
        if (tokenView == null) {
            FeedbackCenter.show(this, new FeedbackMessage(getString(R.string.fetching_cloudflare_token),
                FeedbackMessage.Category.NEUTRAL, FeedbackMessage.Priority.ROUTINE,
                "cloudflare-token", 3000, false, null, null));
            ViewGroup rootView = (ViewGroup) findViewById(android.R.id.content).getRootView();
            ViewGroup v = (ViewGroup) LayoutInflater.from(this).inflate(R.layout.cftoken_layout, rootView, false);
            tokenView = new CFTokenView(v);
            ViewGroup.LayoutParams params = new ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT);
            tokenView.setVisibility(View.GONE);
            this.addContentView(v, params);
        }
    }

    @Override
    protected void onPause() {
        FeedbackCenter.detach(this);
        super.onPause();
    }

    @Override
    protected void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        imagesMasked = DebugImageMask.isEnabled(this);
        blackTheme = isBlackThemeSelected();
        getSharedPreferences("Settings", 0).registerOnSharedPreferenceChangeListener(secureWindowListener);
        applySecureWindowPreference();
        Global.initActivity(this);
    }

    @Override
    protected void onDestroy() {
        getSharedPreferences("Settings", 0).unregisterOnSharedPreferenceChangeListener(secureWindowListener);
        if (tokenView != null) tokenView.destroy();
        if (lastActivity != null && lastActivity.get() == this) lastActivity.clear();
        super.onDestroy();
    }

    private void applySecureWindowPreference() {
        boolean secure = getSharedPreferences("Settings", 0)
            .getBoolean(getString(R.string.preference_key_secure_window), false);
        if (secure) {
            getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
        } else {
            getWindow().clearFlags(WindowManager.LayoutParams.FLAG_SECURE);
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (imagesMasked != DebugImageMask.isEnabled(this) || blackTheme != isBlackThemeSelected()) {
            recreate();
            return;
        }
        lastActivity = new WeakReference<>(this);
        FeedbackCenter.attach(this, supportsFeedback());
        com.theskyc.nreader.async.database.GalleryStateRepository.invalidateLocalFiles();
        if (!isFastScrollerApplied) {
            isFastScrollerApplied = true;
            Global.applyFastScroller(findViewById(R.id.recycler));
        }
    }

    protected boolean supportsFeedback() {
        return true;
    }

    @Override
    public Resources.Theme getTheme() {
        Resources.Theme theme = super.getTheme();
        if (isBlackThemeSelected()) {
            theme.applyStyle(getBlackThemeStyle(), true);
        }
        return theme;
    }

    protected boolean isBlackThemeSelected() {
        SharedPreferences preferences = getSharedPreferences("Settings", 0);
        return preferences.getBoolean(getString(R.string.preference_key_black_theme), false);
    }

    protected int getBlackThemeStyle() {
        return R.style.AppTheme_Material3_Black;
    }
}
