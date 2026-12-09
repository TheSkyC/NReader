package com.theskyc.nreader.components.views;

import android.content.Context;
import android.util.AttributeSet;
import android.view.MotionEvent;
import android.view.View;

import androidx.constraintlayout.widget.ConstraintLayout;

import java.util.IdentityHashMap;
import java.util.Map;

/** Makes the entire card one selection target, including asynchronous badge controls. */
public final class SelectionCardLayout extends ConstraintLayout {
    private boolean selecting;
    private int ordinaryFocusability;
    private final Map<View, Integer> accessibility = new IdentityHashMap<>();

    public SelectionCardLayout(Context context, AttributeSet attributes) { super(context, attributes); }

    public void setSelecting(boolean selecting) {
        if (this.selecting == selecting) return;
        this.selecting = selecting;
        if (selecting) {
            ordinaryFocusability = getDescendantFocusability();
            boolean transferFocus = findFocus() != null && findFocus() != this;
            setDescendantFocusability(FOCUS_BLOCK_DESCENDANTS);
            if (transferFocus) requestFocus();
            for (int index = 0; index < getChildCount(); index++) {
                View child = getChildAt(index);
                accessibility.put(child, child.getImportantForAccessibility());
                child.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);
            }
        } else {
            setDescendantFocusability(ordinaryFocusability);
            for (Map.Entry<View, Integer> child : accessibility.entrySet())
                child.getKey().setImportantForAccessibility(child.getValue());
            accessibility.clear();
        }
    }

    @Override public boolean onInterceptTouchEvent(MotionEvent event) {
        return selecting || super.onInterceptTouchEvent(event);
    }
}
