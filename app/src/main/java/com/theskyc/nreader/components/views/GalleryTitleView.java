package com.theskyc.nreader.components.views;

import android.content.Context;
import android.os.Build;
import android.os.Bundle;
import android.text.Layout;
import android.text.StaticLayout;
import android.text.TextUtils;
import android.util.AttributeSet;
import android.view.View;
import android.view.ViewGroup;
import android.view.accessibility.AccessibilityNodeInfo;

import androidx.appcompat.widget.AppCompatTextView;
import androidx.core.widget.TextViewCompat;

import com.theskyc.nreader.R;

public final class GalleryTitleView extends AppCompatTextView {
    private boolean expanded;

    public GalleryTitleView(Context context, AttributeSet attrs) {
        super(context, attrs);
        setOnClickListener(view -> {
            if (isClickable()) setExpanded(!expanded);
        });
        setClickable(false);
        setFocusable(false);
    }

    public void bindTitle(CharSequence title) {
        if (TextUtils.equals(getText(), title)) return;
        if (expanded) setExpanded(false);
        setText(title);
        requestLayout();
    }

    @Override
    protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
        int width = MeasureSpec.getSize(widthMeasureSpec) - getCompoundPaddingLeft() - getCompoundPaddingRight();
        int height = MeasureSpec.getSize(heightMeasureSpec) - getCompoundPaddingTop() - getCompoundPaddingBottom();
        if (!expanded && width > 0 && height > 0 && MeasureSpec.getMode(heightMeasureSpec) != MeasureSpec.UNSPECIFIED) {
            int lines = fittingLines(width, height);
            if (getMaxLines() != lines) setMaxLines(lines);
        }
        super.onMeasure(widthMeasureSpec, heightMeasureSpec);
    }

    private int fittingLines(int width, int height) {
        CharSequence title = getText();
        StaticLayout.Builder builder = StaticLayout.Builder.obtain(title, 0, title.length(), getPaint(), width)
            .setTextDirection(TextViewCompat.getTextMetricsParams(this).getTextDirection())
            .setBreakStrategy(getBreakStrategy())
            .setHyphenationFrequency(getHyphenationFrequency())
            .setLineSpacing(getLineSpacingExtra(), getLineSpacingMultiplier())
            .setIncludePad(getIncludeFontPadding())
            .setEllipsize(getEllipsize())
            .setMaxLines(Math.max(1, height / Math.max(1, getLineHeight()) + 1));
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            builder.setUseLineSpacingFromFallbacks(isFallbackLineSpacing());
        }
        StaticLayout text = builder.build();
        int lines = text.getLineCount();
        if (text.getHeight() > height) {
            do {
                lines--;
            } while (lines > 1 && text.getLineBottom(lines - 1) + text.getBottomPadding() > height);
        }
        return Math.max(1, lines);
    }

    @Override
    protected void onLayout(boolean changed, int left, int top, int right, int bottom) {
        super.onLayout(changed, left, top, right, bottom);
        Layout text = getLayout();
        int lastLine = text == null ? -1 : text.getLineCount() - 1;
        boolean truncated = lastLine >= 0 && text.getEllipsisCount(lastLine) > 0;
        setClickable(expanded || truncated);
        setFocusable(expanded || truncated);
    }

    @Override
    public void onInitializeAccessibilityNodeInfo(AccessibilityNodeInfo info) {
        super.onInitializeAccessibilityNodeInfo(info);
        if (isClickable()) {
            info.addAction(expanded ? AccessibilityNodeInfo.AccessibilityAction.ACTION_COLLAPSE
                : AccessibilityNodeInfo.AccessibilityAction.ACTION_EXPAND);
        }
    }

    @Override
    public boolean performAccessibilityAction(int action, Bundle arguments) {
        if (isClickable() && action == (expanded ? AccessibilityNodeInfo.ACTION_COLLAPSE
            : AccessibilityNodeInfo.ACTION_EXPAND)) {
            return performClick();
        }
        return super.performAccessibilityAction(action, arguments);
    }

    private void setExpanded(boolean expanded) {
        this.expanded = expanded;
        if (expanded) setMaxLines(Integer.MAX_VALUE);
        View column = (View) getParent();
        ViewGroup.LayoutParams params = column.getLayoutParams();
        params.height = expanded ? ViewGroup.LayoutParams.WRAP_CONTENT
            : getResources().getDimensionPixelSize(R.dimen.gallery_detail_cover_height);
        column.setLayoutParams(params);
    }
}
