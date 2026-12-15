// NReader modifications by TheSkyC (2026); see NOTICE.
package com.theskyc.nreader.components;

import android.os.Bundle;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.annotation.Nullable;
import androidx.appcompat.app.ActionBar;
import androidx.appcompat.widget.Toolbar;

import com.theskyc.nreader.R;
import com.theskyc.nreader.api.source.SourceDescriptor;
import com.theskyc.nreader.components.activities.GeneralActivity;
import com.theskyc.nreader.settings.SourceSelectionStore;

/** Lists the source adapters available in this build from a shared settings route. */
public final class SourceManagementActivity extends GeneralActivity {
    @Override
    protected void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        LinearLayout content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        int horizontalPadding = Math.round(24 * getResources().getDisplayMetrics().density);
        int verticalPadding = Math.round(16 * getResources().getDisplayMetrics().density);
        content.setPadding(horizontalPadding, verticalPadding, horizontalPadding,
            Math.round(24 * getResources().getDisplayMetrics().density));

        Toolbar toolbar = new Toolbar(this);
        toolbar.setTitle(R.string.accounts_manage);
        content.addView(toolbar, new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        for (SourceDescriptor descriptor : BundledSources.registry().all()) {
            android.widget.Switch row = new android.widget.Switch(this);
            row.setText(getString(descriptor.displayNameResource()));
            row.setTextAppearance(com.google.android.material.R.style.TextAppearance_Material3_TitleMedium);
            row.setGravity(android.view.Gravity.CENTER_VERTICAL);
            row.setMinHeight(Math.round(56 * getResources().getDisplayMetrics().density));
            row.setContentDescription(getString(descriptor.displayNameResource()));
            row.setEnabled(descriptor.isAvailable());
            row.setChecked(SourceSelectionStore.isEnabled(this, BundledSources.registry(), descriptor));
            row.setOnCheckedChangeListener((button, checked) ->
                SourceSelectionStore.setEnabled(this, BundledSources.registry(), descriptor.id(), checked));
            content.addView(row, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        }
        setContentView(content);
        setSupportActionBar(toolbar);
        ActionBar actionBar = getSupportActionBar();
        if (actionBar != null) actionBar.setDisplayHomeAsUpEnabled(true);
    }
}
