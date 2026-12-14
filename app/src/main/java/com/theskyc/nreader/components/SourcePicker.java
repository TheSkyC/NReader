// NReader modifications by TheSkyC (2026); see NOTICE.
package com.theskyc.nreader.components;

import android.app.Activity;

import androidx.annotation.NonNull;

import com.theskyc.nreader.MainActivity;
import com.theskyc.nreader.R;
import com.theskyc.nreader.api.source.SourceDescriptor;
import com.theskyc.nreader.api.source.SourceId;
import com.theskyc.nreader.api.source.SourceRegistry;
import com.theskyc.nreader.settings.SourceSelectionStore;
import com.google.android.material.bottomsheet.BottomSheetDialog;
import android.view.LayoutInflater;
import android.view.View;
import android.widget.TextView;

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
        BottomSheetDialog dialog = new BottomSheetDialog(activity);
        View content = LayoutInflater.from(activity).inflate(R.layout.sheet_source_picker, null, false);
        TextView title = content.findViewById(R.id.source_picker_sheet_title);
        title.setText(R.string.source_picker_title);
        android.widget.LinearLayout list = content.findViewById(R.id.source_picker_list);
        for (int index = 0; index < descriptors.size(); index++) {
            SourceDescriptor descriptor = descriptors.get(index);
            View row = LayoutInflater.from(activity).inflate(R.layout.row_source_picker, list, false);
            TextView name = row.findViewById(R.id.source_picker_name);
            TextView selected = row.findViewById(R.id.source_picker_selected);
            name.setText(sources[index]);
            boolean isSelected = index == selectedIndex;
            selected.setVisibility(isSelected ? View.VISIBLE : View.GONE);
            if (isSelected) selected.setText(R.string.source_picker_current);
            row.setContentDescription(isSelected
                ? activity.getString(R.string.source_picker_row_accessibility, sources[index],
                    activity.getString(R.string.source_picker_current))
                : sources[index]);
            row.setOnClickListener(view -> {
                dialog.dismiss();
                SourceId target = descriptor.id();
                if (target.equals(currentSource)) return;
                if (activity instanceof MainActivity) ((MainActivity) activity).selectSource(target);
                else {
                    SourceSelectionStore.select(activity, target, registry);
                    activity.startActivity(new android.content.Intent(activity, MainActivity.class)
                        .addFlags(android.content.Intent.FLAG_ACTIVITY_CLEAR_TOP));
                }
            });
            list.addView(row);
        }
        dialog.setContentView(content);
        dialog.show();
    }
}
