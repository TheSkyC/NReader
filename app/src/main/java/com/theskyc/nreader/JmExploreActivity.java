// NReader modifications by TheSkyC (2026); see NOTICE.
package com.theskyc.nreader;

import android.os.Bundle;

import androidx.annotation.Nullable;

import com.theskyc.nreader.api.source.SourceId;
import com.theskyc.nreader.components.BundledSources;
import com.theskyc.nreader.components.activities.BaseActivity;
import com.theskyc.nreader.settings.SourceSelectionStore;

/** Compatibility entry point that routes legacy JM exploration launches to the home screen. */
public final class JmExploreActivity extends BaseActivity {
    @Override
    protected void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        SourceSelectionStore.select(this, SourceId.JMCOMIC, BundledSources.registry());
        startActivity(new android.content.Intent(this, MainActivity.class)
            .addFlags(android.content.Intent.FLAG_ACTIVITY_CLEAR_TOP
                | android.content.Intent.FLAG_ACTIVITY_SINGLE_TOP));
        finish();
    }

    @Override
    protected int getPortraitColumnCount() {
        return 1;
    }

    @Override
    protected int getLandscapeColumnCount() {
        return 1;
    }

    @Override
    protected void changeLayout(boolean landscape) { }
}
