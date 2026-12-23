package com.theskyc.nreader.components.views;

import android.content.Context;
import android.graphics.Canvas;
import android.os.Build;
import android.os.Bundle;
import android.text.Layout;
import android.text.StaticLayout;
import android.text.TextUtils;
import android.util.AttributeSet;
import android.view.MotionEvent;
import android.view.accessibility.AccessibilityNodeInfo;

import androidx.appcompat.widget.AppCompatTextView;
import androidx.core.widget.TextViewCompat;

import java.util.Arrays;

public final class GalleryTitleView extends AppCompatTextView {
    private boolean expanded;
    private int coverInset;
    private int coverBlockHeight;
    private StaticLayout expandedLayout;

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

    boolean isExpanded() {
        return expanded;
    }

    void setCoverExclusion(int inset, int height) {
        if (coverInset == inset && coverBlockHeight == height) return;
        coverInset = inset;
        coverBlockHeight = height;
        if (expanded) {
            forceLayout();
            invalidate();
        }
    }

    Layout getDisplayedLayout() {
        return expanded ? expandedLayout : getLayout();
    }

    @Override
    protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
        int width = MeasureSpec.getSize(widthMeasureSpec) - getCompoundPaddingLeft() - getCompoundPaddingRight();
        int height = MeasureSpec.getSize(heightMeasureSpec) - getCompoundPaddingTop() - getCompoundPaddingBottom();
        if (expanded && width > 0) {
            expandedLayout = layoutAroundCover(width);
            setMeasuredDimension(MeasureSpec.getSize(widthMeasureSpec),
                expandedLayout.getHeight() + getCompoundPaddingTop() + getCompoundPaddingBottom());
            return;
        }
        expandedLayout = null;
        if (width > 0 && height > 0 && MeasureSpec.getMode(heightMeasureSpec) != MeasureSpec.UNSPECIFIED) {
            int lines = fittingLines(width, height);
            if (getMaxLines() != lines) setMaxLines(lines);
        }
        super.onMeasure(widthMeasureSpec, heightMeasureSpec);
    }

    private int fittingLines(int width, int height) {
        StaticLayout text = newLayout(width)
            .setEllipsize(getEllipsize())
            .setMaxLines(Math.max(1, height / Math.max(1, getLineHeight()) + 1))
            .build();
        int lines = text.getLineCount();
        if (text.getHeight() > height) {
            do {
                lines--;
            } while (lines > 1 && text.getLineBottom(lines - 1) + text.getBottomPadding() > height);
        }
        return Math.max(1, lines);
    }

    private StaticLayout layoutAroundCover(int width) {
        if (coverInset <= 0 || coverInset >= width) return newLayout(width).build();
        int exclusionHeight = Math.max(1, coverBlockHeight - getCompoundPaddingTop());
        StaticLayout narrow = newLayout(width - coverInset).build();
        int besideCover = narrow.getLineForVertical(exclusionHeight - 1) + 1;
        boolean rtl = getLayoutDirection() == LAYOUT_DIRECTION_RTL;
        // A trailing zero lets every line below the cover use the full width.
        while (true) {
            int[] insets = new int[besideCover + 1];
            Arrays.fill(insets, 0, besideCover, coverInset);
            StaticLayout wrapped = newLayout(width)
                .setIndents(rtl ? null : insets, rtl ? insets : null)
                .build();
            if (besideCover >= wrapped.getLineCount() || wrapped.getLineTop(besideCover) >= exclusionHeight) {
                return wrapped;
            }
            besideCover++;
        }
    }

    private StaticLayout.Builder newLayout(int width) {
        CharSequence title = getText();
        StaticLayout.Builder builder = StaticLayout.Builder.obtain(title, 0, title.length(), getPaint(), width)
            .setTextDirection(TextViewCompat.getTextMetricsParams(this).getTextDirection())
            .setBreakStrategy(getBreakStrategy())
            .setHyphenationFrequency(getHyphenationFrequency())
            .setLineSpacing(getLineSpacingExtra(), getLineSpacingMultiplier())
            .setIncludePad(getIncludeFontPadding());
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            builder.setUseLineSpacingFromFallbacks(isFallbackLineSpacing());
        }
        return builder;
    }

    @Override
    protected void onDraw(Canvas canvas) {
        if (expandedLayout == null) {
            super.onDraw(canvas);
            return;
        }
        getPaint().setColor(getCurrentTextColor());
        getPaint().drawableState = getDrawableState();
        int saved = canvas.save();
        canvas.translate(getCompoundPaddingLeft(), getCompoundPaddingTop());
        expandedLayout.draw(canvas);
        canvas.restoreToCount(saved);
    }

    @Override
    public boolean onTouchEvent(MotionEvent event) {
        if (expanded && event.getActionMasked() == MotionEvent.ACTION_DOWN && event.getY() < coverBlockHeight) {
            float fromCoverSide = getLayoutDirection() == LAYOUT_DIRECTION_RTL ? getWidth() - event.getX() : event.getX();
            if (fromCoverSide < coverInset) return false;
        }
        return super.onTouchEvent(event);
    }

    @Override
    protected void onLayout(boolean changed, int left, int top, int right, int bottom) {
        super.onLayout(changed, left, top, right, bottom);
        Layout text = getDisplayedLayout();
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
        requestLayout();
        invalidate();
    }
}
