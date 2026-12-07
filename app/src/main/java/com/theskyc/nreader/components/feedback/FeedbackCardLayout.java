// NReader modifications by TheSkyC (2026); see NOTICE.
package com.theskyc.nreader.components.feedback;

import android.annotation.SuppressLint;
import android.content.Context;
import android.text.Layout;
import android.text.TextUtils;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ScrollView;
import android.widget.TextView;

import androidx.annotation.Nullable;

/** Lays out the controls supplied by the host, keeping their parents stable as the viewport changes. */
@SuppressLint("ViewConstructor")
final class FeedbackCardLayout extends ViewGroup {
    private final View icon;
    private final TextView message;
    private final View close;
    @Nullable private final TextView action;
    private final ScrollView messageScroll;
    private final int touchSize;
    private final int iconSize;
    private final int iconGap;
    private final int controlGap;
    private int viewportHeight;
    private int messageRowHeight;
    private int actionRowHeight;
    private boolean inline;
    private boolean controlsFirst;

    FeedbackCardLayout(Context context, View icon, TextView message, View close, @Nullable TextView action) {
        super(context);
        this.icon = icon;
        this.message = message;
        this.close = close;
        this.action = action;
        touchSize = dp(48);
        iconSize = dp(24);
        iconGap = dp(12);
        controlGap = dp(4);
        int verticalPadding = dp(action == null ? 10 : 4);
        setPaddingRelative(dp(12), verticalPadding, dp(4), verticalPadding);

        messageScroll = new ScrollView(context);
        messageScroll.setScrollbarFadingEnabled(false);
        messageScroll.addView(message);
        addView(icon);
        addView(messageScroll);
        if (action != null) addView(action);
        addView(close);
    }

    void setViewportHeight(int height) {
        if (viewportHeight == height) return;
        viewportHeight = height;
        forceLayout();
    }

    @Override
    protected void onMeasure(int widthSpec, int heightSpec) {
        int width = MeasureSpec.getSize(widthSpec);
        int innerWidth = Math.max(0, width - getPaddingStart() - getPaddingEnd());
        int verticalPadding = getPaddingTop() + getPaddingBottom();
        int available = Math.max(0, viewportHeight - verticalPadding);
        close.measure(exactly(Math.min(touchSize, innerWidth)), exactly(touchSize));
        icon.measure(exactly(Math.min(iconSize, innerWidth)), exactly(iconSize));
        int messageStart = icon.getMeasuredWidth() + iconGap;
        int textWidth = Math.max(1, innerWidth - messageStart - close.getMeasuredWidth() - controlGap);
        inline = false;
        controlsFirst = false;
        actionRowHeight = 0;

        if (action != null) {
            measureAction(innerWidth);
            int inlineWidth = textWidth - action.getMeasuredWidth() - controlGap;
            if (fitsOnOneLine(action, action.getMeasuredWidth()) && fitsOnOneLine(message, inlineWidth)) {
                inline = true;
                textWidth = inlineWidth;
            }
            if (!inline) actionRowHeight = action.getMeasuredHeight();
        }

        int bodyHeight = measureMessage(textWidth);
        int rowMinimum = inline ? Math.max(touchSize, action.getMeasuredHeight()) : touchSize;
        messageRowHeight = Math.max(rowMinimum, bodyHeight);
        if (messageRowHeight + actionRowHeight > available) {
            if (action != null && !inline) {
                controlsFirst = true;
                measureAction(innerWidth - close.getMeasuredWidth() - controlGap);
                actionRowHeight = Math.max(touchSize, action.getMeasuredHeight());
                textWidth = Math.max(1, innerWidth - messageStart);
                bodyHeight = measureMessage(textWidth);
                messageRowHeight = Math.max(iconSize, bodyHeight);
            }
            int bodySpace = available - actionRowHeight;
            int minimum = controlsFirst ? Math.max(iconSize, firstLineHeight()) : rowMinimum;
            // With less room than the controls and the first line need, the outside scroll view scrolls the card.
            if (bodySpace >= minimum) messageRowHeight = Math.min(messageRowHeight, bodySpace);
        }

        messageScroll.measure(exactly(textWidth), exactly(Math.min(bodyHeight, messageRowHeight)));
        setMeasuredDimension(width, verticalPadding + messageRowHeight + actionRowHeight);
    }

    @Override
    protected void onLayout(boolean changed, int left, int top, int right, int bottom) {
        int start = getPaddingStart();
        int end = getWidth() - getPaddingEnd();
        int rowTop = getPaddingTop();
        int closeWidth = close.getMeasuredWidth();
        int firstRowHeight = inline ? messageRowHeight : Math.min(touchSize, messageRowHeight);
        int closeRowHeight = controlsFirst ? actionRowHeight : firstRowHeight;
        place(close, end - closeWidth, rowTop + (closeRowHeight - touchSize) / 2);
        if (action != null) {
            int actionWidth = action.getMeasuredWidth();
            if (controlsFirst || inline) {
                int controlsHeight = controlsFirst ? actionRowHeight : messageRowHeight;
                int actionTop = rowTop + (controlsHeight - action.getMeasuredHeight()) / 2;
                place(action, end - closeWidth - controlGap - actionWidth, actionTop);
            } else {
                place(action, end - actionWidth, rowTop + messageRowHeight);
            }
        }
        if (controlsFirst) rowTop += actionRowHeight;
        place(icon, start, rowTop + (firstRowHeight - icon.getMeasuredHeight()) / 2);
        int messageTop = rowTop + Math.max(0, (firstRowHeight - messageScroll.getMeasuredHeight()) / 2);
        place(messageScroll, start + icon.getMeasuredWidth() + iconGap, messageTop);
    }

    private int measureMessage(int width) {
        if (message.getMeasuredWidth() != width) {
            message.forceLayout();
            messageScroll.forceLayout();
        }
        messageScroll.measure(exactly(width), MeasureSpec.UNSPECIFIED);
        return message.getMeasuredHeight();
    }

    private static boolean fitsOnOneLine(TextView text, int width) {
        CharSequence value = text.getText();
        int available = width - text.getCompoundPaddingLeft() - text.getCompoundPaddingRight();
        return available > 0 && TextUtils.indexOf(value, '\n') < 0
            && Layout.getDesiredWidth(value, text.getPaint()) <= available;
    }

    private void measureAction(int width) {
        action.measure(MeasureSpec.makeMeasureSpec(Math.max(1, width), MeasureSpec.AT_MOST),
            MeasureSpec.UNSPECIFIED);
    }

    private int firstLineHeight() {
        return message.getLayout().getLineBottom(0)
            + message.getCompoundPaddingTop() + message.getCompoundPaddingBottom();
    }

    private void place(View view, int start, int top) {
        int width = view.getMeasuredWidth();
        int left = getLayoutDirection() == LAYOUT_DIRECTION_RTL ? getWidth() - start - width : start;
        view.layout(left, top, left + width, top + view.getMeasuredHeight());
    }

    private static int exactly(int pixels) {
        return MeasureSpec.makeMeasureSpec(pixels, MeasureSpec.EXACTLY);
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }
}
