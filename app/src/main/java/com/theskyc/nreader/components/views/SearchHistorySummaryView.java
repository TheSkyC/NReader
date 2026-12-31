package com.theskyc.nreader.components.views;

import android.content.Context;
import android.text.BidiFormatter;
import android.text.Layout;
import android.text.TextUtils;
import android.util.AttributeSet;
import android.view.View;

import androidx.appcompat.widget.AppCompatTextView;

import com.theskyc.nreader.R;

import java.util.ArrayList;
import java.util.List;

public final class SearchHistorySummaryView extends AppCompatTextView {
    public static final String SEPARATOR = " · ";

    private List<String> conditions;

    public SearchHistorySummaryView(Context context, AttributeSet attrs) {
        super(context, attrs);
    }

    public void setConditions(List<String> conditions, boolean exactMatching) {
        this.conditions = conditions;
        setCompoundDrawablesRelativeWithIntrinsicBounds(exactMatching ? R.drawable.ic_exact_tag_match : 0, 0, 0, 0);
        String description = TextUtils.join(SEPARATOR, conditions);
        if (exactMatching) {
            String exactLabel = getContext().getString(R.string.search_exact_tags);
            description = conditions.isEmpty() ? exactLabel : exactLabel + SEPARATOR + description;
        }
        setContentDescription(description.isEmpty() ? null : description);
        requestLayout();
    }

    @Override
    protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
        if (conditions != null) {
            int width = MeasureSpec.getMode(widthMeasureSpec) == MeasureSpec.UNSPECIFIED
                ? Integer.MAX_VALUE : MeasureSpec.getSize(widthMeasureSpec) - getTotalPaddingLeft() - getTotalPaddingRight();
            String summary = fitConditions(width);
            if (!TextUtils.equals(summary, getText())) setText(summary);
        }
        super.onMeasure(widthMeasureSpec, heightMeasureSpec);
    }

    private String fitConditions(int width) {
        int count = conditions.size();
        if (count == 0) return "";
        if (count == 1) return conditions.get(0);

        BidiFormatter bidi = BidiFormatter.getInstance(getLayoutDirection() == View.LAYOUT_DIRECTION_RTL);
        List<String> parts = new ArrayList<>(count);
        for (String condition : conditions) parts.add(bidi.unicodeWrap(condition));
        String full = TextUtils.join(SEPARATOR, parts);
        if (fits(full, width)) return full;

        int remaining = count;
        String visible = "";
        String best = overflowLabel(remaining);
        for (String part : parts) {
            String prefix = visible.isEmpty() ? part : visible + SEPARATOR + part;
            if (!fits(prefix, width)) break;
            String candidate = prefix + SEPARATOR + bidi.unicodeWrap(overflowLabel(remaining - 1));
            visible = prefix;
            remaining--;
            if (fits(candidate, width)) {
                best = candidate;
            }
        }
        return best;
    }

    private boolean fits(String text, int width) {
        return Layout.getDesiredWidth(text, getPaint()) <= width;
    }

    private String overflowLabel(int remaining) {
        return getContext().getString(R.string.search_history_more_count, remaining);
    }
}
