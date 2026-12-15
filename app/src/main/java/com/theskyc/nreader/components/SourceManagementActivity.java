// NReader modifications by TheSkyC (2026); see NOTICE.
package com.theskyc.nreader.components;

import android.os.Bundle;
import android.view.MenuItem;
import android.view.ViewGroup;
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

        sources = new LinearLayout(this);
        sources.setOrientation(LinearLayout.VERTICAL);
        content.addView(sources, new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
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
        LinearLayout row = new LinearLayout(this);
        row.setGravity(android.view.Gravity.CENTER_VERTICAL);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setPadding(Math.round(24 * getResources().getDisplayMetrics().density),
            Math.round(8 * getResources().getDisplayMetrics().density),
            Math.round(16 * getResources().getDisplayMetrics().density),
            Math.round(8 * getResources().getDisplayMetrics().density));
        row.setMinimumHeight(Math.round(72 * getResources().getDisplayMetrics().density));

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
        toggle.setContentDescription(getString(R.string.source_management_toggle,
            getString(descriptor.displayNameResource())));
        toggle.setEnabled(descriptor.isAvailable());
        toggle.setChecked(SourceSelectionStore.isEnabled(this, BundledSources.registry(), descriptor));
        toggle.setOnCheckedChangeListener((button, checked) -> {
            SourceSelectionStore.setEnabled(this, BundledSources.registry(), descriptor.id(), checked);
            renderSources();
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
        sources.addView(row, new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
    }
}
