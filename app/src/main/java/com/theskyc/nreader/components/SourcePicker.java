// NReader modifications by TheSkyC (2026); see NOTICE.
package com.theskyc.nreader.components;

import android.app.Activity;

import androidx.annotation.NonNull;

import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.theskyc.nreader.MainActivity;
import com.theskyc.nreader.R;
import com.theskyc.nreader.api.source.SourceDescriptor;
import com.theskyc.nreader.api.source.SourceId;
import com.theskyc.nreader.api.source.SourceRegistry;
import com.theskyc.nreader.settings.SourceSelectionStore;

/** Presents the bundled Explore sources and routes to the selected source. */
public final class SourcePicker {
    private SourcePicker() { }

    public static void show(@NonNull Activity activity, @NonNull SourceId currentSource) {
        SourceRegistry registry = BundledSources.registry();
        java.util.List<SourceDescriptor> descriptors = registry.all();
        String[] sources = new String[descriptors.size()];
        int selectedIndex = 0;
        for (int index = 0; index < descriptors.size(); index++) {
            SourceDescriptor descriptor = descriptors.get(index);
            sources[index] = activity.getString(descriptor.displayNameResource());
            if (descriptor.id().equals(currentSource)) selectedIndex = index;
        }
        new MaterialAlertDialogBuilder(activity)
            .setTitle(R.string.source_picker_title)
            .setSingleChoiceItems(sources, selectedIndex, (dialog, which) -> {
                SourceId target = descriptors.get(which).id();
                dialog.dismiss();
                if (target.equals(currentSource)) return;
                if (activity instanceof MainActivity) ((MainActivity) activity).selectSource(target);
                else {
                    SourceSelectionStore.select(activity, target, registry);
                    activity.startActivity(new android.content.Intent(activity, MainActivity.class)
                        .addFlags(android.content.Intent.FLAG_ACTIVITY_CLEAR_TOP));
                }
            })
            .setNegativeButton(R.string.cancel, null)
            .show();
    }
}
