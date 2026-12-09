package com.theskyc.nreader;

import android.os.Looper;
import android.view.View;
import android.graphics.Rect;

import com.theskyc.nreader.components.widgets.ChipTag;
import com.theskyc.nreader.components.views.ContextActionSheet;
import com.theskyc.nreader.api.enums.TagType;

import org.robolectric.Shadows;
import org.robolectric.util.ReflectionHelpers;

import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

final class SearchUiTestSupport {
    private SearchUiTestSupport() {}

    static void selectStatus(ChipTag chip, int position) {
        View anchor = open(chip);
        assertTrue(ContextMenuTestSupport.actions(anchor).get(position).performClick());
    }

    static void removeTag(ChipTag chip) {
        View anchor = open(chip);
        java.util.List<com.google.android.material.button.MaterialButton> actions = ContextMenuTestSupport.actions(anchor);
        assertTrue(actions.get(actions.size() - 1).performClick());
        Shadows.shadowOf(Looper.getMainLooper()).idle();
    }

    private static View open(ChipTag chip) {
        SearchActivity activity = (SearchActivity) ContextActionSheet.activity(chip.getContext());
        View root = activity.getWindow().getDecorView();
        root.measure(View.MeasureSpec.makeMeasureSpec(1080, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(1920, View.MeasureSpec.EXACTLY));
        root.layout(0, 0, 1080, 1920);
        if (chip.getGlobalVisibleRect(new Rect())) {
            assertTrue(chip.performLongClick());
            return chip;
        }
        // State tests also edit collapsed groups; use the visible selector host.
        View anchor = activity.findViewById(R.id.toolbar);
        boolean editable = chip.getTag().getType() != TagType.CATEGORY && chip.getTag().getType() != TagType.LANGUAGE;
        ReflectionHelpers.callInstanceMethod(activity, "showTagStatusDialog",
            ReflectionHelpers.ClassParameter.from(View.class, anchor),
            ReflectionHelpers.ClassParameter.from(ChipTag.class, chip),
            ReflectionHelpers.ClassParameter.from(boolean.class, editable),
            ReflectionHelpers.ClassParameter.from(boolean.class, editable));
        return anchor;
    }
}
