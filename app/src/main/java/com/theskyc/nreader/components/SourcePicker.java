// NReader modifications by TheSkyC (2026); see NOTICE.
package com.theskyc.nreader.components;

import android.app.Activity;
import android.content.Intent;

import androidx.annotation.NonNull;

import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.theskyc.nreader.JmExploreActivity;
import com.theskyc.nreader.MainActivity;
import com.theskyc.nreader.R;
import com.theskyc.nreader.api.source.SourceId;
import com.theskyc.nreader.settings.SourceSelectionStore;

/** Presents the bundled Explore sources and routes to the selected source. */
public final class SourcePicker {
    private SourcePicker() { }

    public static void show(@NonNull Activity activity, @NonNull SourceId currentSource) {
        String[] sources = {
            activity.getString(R.string.source_nhentai),
            activity.getString(R.string.source_jmcomic)
        };
        int selectedIndex = currentSource.equals(SourceId.JMCOMIC) ? 1 : 0;
        new MaterialAlertDialogBuilder(activity)
            .setTitle(R.string.source_picker_title)
            .setSingleChoiceItems(sources, selectedIndex, (dialog, which) -> {
                SourceId target = which == 1 ? SourceId.JMCOMIC : SourceId.NHENTAI;
                SourceSelectionStore.select(activity, target);
                dialog.dismiss();
                if (target.equals(currentSource)) return;
                Intent intent = new Intent(activity, target.equals(SourceId.JMCOMIC)
                    ? JmExploreActivity.class : MainActivity.class);
                if (target.equals(SourceId.NHENTAI)) intent.addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP);
                activity.startActivity(intent);
                if (activity instanceof JmExploreActivity && target.equals(SourceId.NHENTAI)) {
                    activity.finish();
                }
            })
            .setNegativeButton(R.string.cancel, null)
            .show();
    }
}
