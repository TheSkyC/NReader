package com.theskyc.nreader;

import android.view.View;
import android.view.ViewGroup;
import android.widget.PopupWindow;

import com.google.android.material.button.MaterialButton;
import com.theskyc.nreader.components.views.ContextActionMenu;
import com.theskyc.nreader.components.views.ContextActionSheet;

import org.robolectric.util.ReflectionHelpers;

import java.util.ArrayList;
import java.util.List;

import static org.junit.Assert.assertNotNull;

public final class ContextMenuTestSupport {
    private ContextMenuTestSupport() { }

    public static List<MaterialButton> actions(View anchor) {
        ContextActionMenu menu = (ContextActionMenu) anchor.getTag(R.id.contextual_popup_owner);
        assertNotNull("An attached, visible anchor must open its menu", menu);
        PopupWindow popup = ReflectionHelpers.getField(menu, "popup");
        ContextActionSheet sheet = ReflectionHelpers.getField(menu, "sheet");
        View content = popup != null ? popup.getContentView() : sheet.findViewById(R.id.sheet_actions);
        List<MaterialButton> actions = new ArrayList<>();
        collect(content, actions);
        return actions;
    }

    private static void collect(View view, List<MaterialButton> actions) {
        if (view instanceof MaterialButton) actions.add((MaterialButton) view);
        else if (view instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) view;
            for (int index = 0; index < group.getChildCount(); index++) collect(group.getChildAt(index), actions);
        }
    }
}
