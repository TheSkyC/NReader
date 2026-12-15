// NReader modifications by TheSkyC (2026); see NOTICE.
package com.theskyc.nreader.components;

import android.os.Bundle;
import android.view.MenuItem;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ScrollView;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.annotation.Nullable;
import androidx.appcompat.widget.Toolbar;
import androidx.annotation.NonNull;

import com.theskyc.nreader.R;
import com.theskyc.nreader.api.source.SourceDescriptor;
import com.theskyc.nreader.components.activities.GeneralActivity;
import com.theskyc.nreader.settings.SourceSelectionStore;

/** Lists the source adapters available in this build from a shared settings route. */
public final class SourceManagementActivity extends GeneralActivity {
    private LinearLayout sources;

    @Override
    protected void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        LinearLayout content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setBackgroundColor(com.google.android.material.color.MaterialColors.getColor(
            this, com.google.android.material.R.attr.colorSurface, 0));
        int verticalPadding = Math.round(16 * getResources().getDisplayMetrics().density);
        content.setPadding(0, verticalPadding, 0,
            Math.round(24 * getResources().getDisplayMetrics().density));

        Toolbar toolbar = new Toolbar(this);
        toolbar.setTitle(R.string.source_management_title);
        toolbar.setNavigationIcon(R.drawable.ic_arrow_back);
        toolbar.setTitleTextAppearance(this, com.google.android.material.R.style.TextAppearance_Material3_TitleLarge);
        content.addView(toolbar, new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        TextView heading = new TextView(this);
        heading.setText(R.string.source_management_section);
        heading.setTextAppearance(com.google.android.material.R.style.TextAppearance_Material3_TitleMedium);
        heading.setPadding(Math.round(24 * getResources().getDisplayMetrics().density),
            Math.round(16 * getResources().getDisplayMetrics().density),
            Math.round(24 * getResources().getDisplayMetrics().density),
            Math.round(8 * getResources().getDisplayMetrics().density));
        content.addView(heading, new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        ScrollView scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        sources = new LinearLayout(this);
        sources.setOrientation(LinearLayout.VERTICAL);
        scroll.addView(sources, new ScrollView.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        content.addView(scroll, new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, 0, 1));
        renderSources();

        setContentView(content);
        setSupportActionBar(toolbar);
        if (getSupportActionBar() != null) getSupportActionBar().setDisplayHomeAsUpEnabled(true);
    }

    @Override
    public boolean onOptionsItemSelected(@NonNull MenuItem item) {
        if (item.getItemId() == android.R.id.home) {
            getOnBackPressedDispatcher().onBackPressed();
            return true;
        }
        return super.onOptionsItemSelected(item);
    }

    @Override
    protected void onResume() {
        super.onResume();
        renderSources();
    }

    private void renderSources() {
        if (sources == null) return;
        sources.removeAllViews();
        for (SourceDescriptor descriptor : BundledSources.registry().all()) addSourceRow(descriptor);
    }

    private void addSourceRow(SourceDescriptor descriptor) {
        LinearLayout source = new LinearLayout(this);
        source.setOrientation(LinearLayout.VERTICAL);
        source.setPadding(0, 0, 0, dp(16));

        LinearLayout row = new LinearLayout(this);
        row.setGravity(android.view.Gravity.CENTER_VERTICAL);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setPadding(dp(24), dp(8), dp(16), dp(8));
        row.setMinimumHeight(dp(64));

        LinearLayout labels = new LinearLayout(this);
        labels.setOrientation(LinearLayout.VERTICAL);
        TextView name = new TextView(this);
        name.setText(getString(descriptor.displayNameResource()));
        name.setTextAppearance(com.google.android.material.R.style.TextAppearance_Material3_TitleMedium);
        TextView state = new TextView(this);
        state.setText(SourceSelectionStore.isEnabled(this, BundledSources.registry(), descriptor)
            ? R.string.source_management_enabled : R.string.source_management_disabled);
        state.setTextAppearance(com.google.android.material.R.style.TextAppearance_Material3_BodySmall);
        labels.addView(name);
        labels.addView(state);
        row.addView(labels, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));

        com.google.android.material.materialswitch.MaterialSwitch toggle =
            new com.google.android.material.materialswitch.MaterialSwitch(this);
        toggle.setTag(R.string.source_management_enabled, SourceSelectionStore.isEnabled(this,
            BundledSources.registry(), descriptor));
        toggle.setContentDescription(getString(R.string.source_management_toggle,
            getString(descriptor.displayNameResource())));
        toggle.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        toggle.setEnabled(descriptor.isAvailable());
        toggle.setChecked(SourceSelectionStore.isEnabled(this, BundledSources.registry(), descriptor));
        toggle.setOnCheckedChangeListener((button, checked) -> {
            SourceSelectionStore.setEnabled(this, BundledSources.registry(), descriptor.id(), checked);
            boolean enabled = SourceSelectionStore.isEnabled(this, BundledSources.registry(), descriptor);
            if (button.isChecked() != enabled) button.setChecked(enabled);
            button.setTag(R.string.source_management_enabled, enabled);
            state.setText(enabled ? R.string.source_management_enabled : R.string.source_management_disabled);
            row.setContentDescription(getString(R.string.source_management_row_accessibility,
                getString(descriptor.displayNameResource()), state.getText()));
        });
        row.addView(toggle, new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        row.setContentDescription(getString(R.string.source_management_row_accessibility,
            getString(descriptor.displayNameResource()), state.getText()));
        row.setBackgroundResource(android.R.drawable.list_selector_background);
        row.setFocusable(true);
        row.setClickable(true);
        row.setOnClickListener(view -> {
            if (toggle.isEnabled()) toggle.setChecked(!toggle.isChecked());
        });
        row.setAccessibilityDelegate(new View.AccessibilityDelegate() {
            @Override
            public void onInitializeAccessibilityNodeInfo(View host,
                    android.view.accessibility.AccessibilityNodeInfo info) {
                super.onInitializeAccessibilityNodeInfo(host, info);
                info.setClassName(android.widget.Switch.class.getName());
                info.setCheckable(true);
                info.setChecked(toggle.isChecked());
                info.setEnabled(toggle.isEnabled());
                info.addAction(new android.view.accessibility.AccessibilityNodeInfo.AccessibilityAction(
                    android.view.accessibility.AccessibilityNodeInfo.ACTION_CLICK,
                    getString(R.string.source_management_toggle, getString(descriptor.displayNameResource()))));
            }

            @Override
            public boolean performAccessibilityAction(View host, int action, Bundle arguments) {
                if (action == android.view.accessibility.AccessibilityNodeInfo.ACTION_CLICK && toggle.isEnabled()) {
                    toggle.setChecked(!toggle.isChecked());
                    return true;
                }
                return super.performAccessibilityAction(host, action, arguments);
            }
        });
        source.addView(row, new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        addSourceInfo(source, descriptor.capabilitiesResource());
        addSourceInfo(source, descriptor.accessResource());
        addSourceInfo(source, descriptor.accountResource());
        sources.addView(source, new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
    }

    private void addSourceInfo(@NonNull LinearLayout source, int resource) {
        if (resource == 0) return;
        TextView info = new TextView(this);
        info.setText(resource);
        info.setTextAppearance(com.google.android.material.R.style.TextAppearance_Material3_BodyMedium);
        info.setTextColor(com.google.android.material.color.MaterialColors.getColor(this,
            com.google.android.material.R.attr.colorOnSurfaceVariant, 0));
        info.setPadding(dp(24), dp(2), dp(24), dp(2));
        source.addView(info, new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }
}
