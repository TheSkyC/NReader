package com.theskyc.nreader.components.widgets;

import android.content.Context;
import android.util.AttributeSet;
import android.view.View;

import com.google.android.material.chip.ChipGroup;

/** Shows the newest queries in two rows until the user expands the list. */
public final class SettingsSearchQueryChips extends ChipGroup {
    private static final int COLLAPSED_ROWS = 2;
    private boolean expanded;

    public SettingsSearchQueryChips(Context context, AttributeSet attrs) {
        super(context, attrs);
    }

    public void setExpanded(boolean expanded) {
        this.expanded = expanded;
        requestLayout();
    }

    @Override
    protected void onMeasure(int widthSpec, int heightSpec) {
        int queryCount = getChildCount() - 1;
        if (queryCount >= 0) {
            for (int position = 0; position <= queryCount; position++) {
                measureChildWithMargins(getChildAt(position), widthSpec, 0, heightSpec, 0);
            }
            int width = MeasureSpec.getMode(widthSpec) == MeasureSpec.UNSPECIFIED ? Integer.MAX_VALUE
                : Math.max(0, MeasureSpec.getSize(widthSpec) - getPaddingStart() - getPaddingEnd());
            boolean overflow = !fits(queryCount, false, width);
            int shown = queryCount;
            if (overflow && !expanded) {
                while (shown > 0 && !fits(shown, true, width)) shown--;
            }
            for (int position = 0; position < queryCount; position++) {
                getChildAt(position).setVisibility(position < shown ? VISIBLE : GONE);
            }
            getChildAt(queryCount).setVisibility(overflow ? VISIBLE : GONE);
        }
        super.onMeasure(widthSpec, heightSpec);
    }

    private boolean fits(int shown, boolean includeOverflow, int width) {
        int row = 1;
        int occupied = 0;
        for (int position = 0; position < shown + (includeOverflow ? 1 : 0); position++) {
            View chip = getChildAt(position == shown ? getChildCount() - 1 : position);
            MarginLayoutParams margins = (MarginLayoutParams) chip.getLayoutParams();
            int chipWidth = chip.getMeasuredWidth() + margins.getMarginStart() + margins.getMarginEnd();
            if (occupied != 0 && occupied + getChipSpacingHorizontal() + chipWidth > width) {
                if (++row > COLLAPSED_ROWS) return false;
                occupied = 0;
            }
            occupied += occupied == 0 ? chipWidth : getChipSpacingHorizontal() + chipWidth;
        }
        return true;
    }
}
