package com.theskyc.nreader.components.views;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.icu.text.BreakIterator;
import android.os.Build;
import android.os.Bundle;
import android.text.Layout;
import android.text.Selection;
import android.text.Spannable;
import android.text.SpannableString;
import android.text.StaticLayout;
import android.text.TextUtils;
import android.text.style.LeadingMarginSpan;
import android.text.style.UpdateLayout;
import android.util.AttributeSet;
import android.view.HapticFeedbackConstants;
import android.view.MotionEvent;
import android.view.ViewConfiguration;
import android.view.ViewParent;
import android.view.accessibility.AccessibilityNodeInfo;
import android.view.textclassifier.TextClassifier;

import androidx.appcompat.widget.AppCompatTextView;
import androidx.core.widget.TextViewCompat;

public final class GalleryTitleView extends AppCompatTextView {
    private final TextUtils.TruncateAt collapsedEllipsize;
    private final int touchSlop;
    private boolean expanded;
    private boolean truncated;
    private int coverInset;
    private int coverBlockHeight;
    private int pressedOffset = -1;
    private float pressedRawX;
    private float pressedRawY;
    private boolean pressedWithSelection;
    private boolean draggingSelection;
    private Bundle heldSelection;
    private Bundle pendingSelection;

    public GalleryTitleView(Context context, AttributeSet attrs) {
        super(context, attrs);
        collapsedEllipsize = getEllipsize();
        touchSlop = ViewConfiguration.get(context).getScaledTouchSlop();
        setOnClickListener(view -> {
            if ((expanded || truncated) && !pressedWithSelection && !hasSelection()) {
                setExpanded(!expanded);
            }
        });
        setClickable(false);
        setFocusable(false);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) setTextClassifier(TextClassifier.NO_OP);
    }

    public void bindTitle(CharSequence title) {
        if (TextUtils.equals(getText(), title)) return;
        pendingSelection = null;
        endSelectionGesture();
        pressedOffset = -1;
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
        forceLayout();
    }

    @Override
    protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
        int width = MeasureSpec.getSize(widthMeasureSpec) - getCompoundPaddingLeft() - getCompoundPaddingRight();
        int height = MeasureSpec.getSize(heightMeasureSpec) - getCompoundPaddingTop() - getCompoundPaddingBottom();
        // Paragraph margins follow the paragraph direction. Keep them on the cover's side.
        int direction = coverInset == 0 ? TEXT_DIRECTION_INHERIT
            : getLayoutDirection() == LAYOUT_DIRECTION_RTL ? TEXT_DIRECTION_RTL : TEXT_DIRECTION_LTR;
        if (getTextDirection() != direction) setTextDirection(direction);

        if (!expanded && getText() instanceof Spannable) {
            updateCoverMargins((Spannable) getText(), null, 0);
        }
        int textWidth = expanded ? width - coverInset : width;
        StaticLayout narrow = textWidth > 0 ? newLayout(textWidth) : null;
        int lines = !expanded && narrow != null && height > 0
            ? fittingLines(narrow, height) : Integer.MAX_VALUE;
        truncated = !expanded && narrow != null && narrow.getLineCount() > lines;
        boolean selectable = !truncated && length() > 0;
        if (isTextSelectable() != selectable) setTextIsSelectable(selectable);
        setClickable(expanded || truncated);
        setLongClickable(length() > 0);
        if (!selectable) setFocusable(truncated);

        setEllipsize(expanded ? null : collapsedEllipsize);
        if (getMaxLines() != lines) setMaxLines(lines);
        if (expanded && getText() instanceof Spannable) {
            int exclusionHeight = coverBlockHeight - getCompoundPaddingTop();
            int besideCover = coverInset > 0 && narrow != null && exclusionHeight > 0
                ? narrow.getLineForVertical(exclusionHeight - 1) + 1 : 0;
            updateCoverMargins((Spannable) getText(), narrow, besideCover);
        }
        super.onMeasure(widthMeasureSpec, heightMeasureSpec);
    }

    private static int fittingLines(Layout layout, int height) {
        if (layout.getHeight() <= height) return layout.getLineCount();
        int lines = layout.getLineForVertical(height - 1) + 1;
        while (lines > 1 && layout.getLineBottom(lines - 1) + layout.getBottomPadding() > height) {
            lines--;
        }
        return lines;
    }

    private StaticLayout newLayout(int width) {
        CharSequence title = getText();
        if (expanded && title instanceof Spannable) {
            SpannableString unwrapped = new SpannableString(title);
            for (CoverMargin margin : unwrapped.getSpans(0, unwrapped.length(), CoverMargin.class)) {
                unwrapped.removeSpan(margin);
            }
            title = unwrapped;
        }
        StaticLayout.Builder builder = StaticLayout.Builder.obtain(title, 0, title.length(), getPaint(), width)
            .setTextDirection(TextViewCompat.getTextMetricsParams(this).getTextDirection())
            .setBreakStrategy(getBreakStrategy())
            .setHyphenationFrequency(getHyphenationFrequency())
            .setLineSpacing(getLineSpacingExtra(), getLineSpacingMultiplier())
            .setIncludePad(getIncludeFontPadding());
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            builder.setUseLineSpacingFromFallbacks(isFallbackLineSpacing());
        }
        return builder.build();
    }

    private void updateCoverMargins(Spannable title, Layout narrow, int besideCover) {
        CoverMargin[] previous = title.getSpans(0, title.length(), CoverMargin.class);
        int index = 0;
        int start = 0;
        while (start < title.length() && besideCover > 0) {
            int startLine = narrow.getLineForOffset(start);
            if (startLine >= besideCover) break;
            int newline = TextUtils.indexOf(title, '\n', start);
            int end = newline == -1 ? title.length() : newline + 1;
            int lines = besideCover - startLine;
            CoverMargin margin = index < previous.length ? previous[index] : null;
            if (margin == null || title.getSpanStart(margin) != start || title.getSpanEnd(margin) != end
                || margin.width != coverInset || margin.lines != lines) {
                if (margin != null) title.removeSpan(margin);
                title.setSpan(new CoverMargin(coverInset, lines), start, end, Spannable.SPAN_PARAGRAPH);
            }
            start = end;
            index++;
        }
        while (index < previous.length) title.removeSpan(previous[index++]);
    }

    @Override
    protected void onDraw(Canvas canvas) {
        if (!expanded || coverInset == 0) {
            super.onDraw(canvas);
            return;
        }
        // A selection across lines can highlight trailing space; keep it off the cover and ID.
        int left = getLayoutDirection() == LAYOUT_DIRECTION_RTL ? getWidth() - coverInset : 0;
        int saved = canvas.save();
        canvas.clipOutRect(left, 0, left + coverInset, coverBlockHeight);
        super.onDraw(canvas);
        canvas.restoreToCount(saved);
    }

    @Override
    public boolean onTouchEvent(MotionEvent event) {
        int action = event.getActionMasked();
        if (action == MotionEvent.ACTION_DOWN) {
            if (expanded && event.getY() < coverBlockHeight) {
                float fromCoverSide = getLayoutDirection() == LAYOUT_DIRECTION_RTL
                    ? getWidth() - event.getX() : event.getX();
                if (fromCoverSide < coverInset) return false;
            }
            pressedWithSelection = hasSelection();
            pressedOffset = truncated ? getPressedOffset(event) : -1;
            pressedRawX = event.getRawX();
            pressedRawY = event.getRawY();
        }
        if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) pressedOffset = -1;
        if (heldSelection != null) {
            if (action == MotionEvent.ACTION_MOVE || action == MotionEvent.ACTION_UP) extendSelection(event);
            if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) {
                endSelectionGesture();
            }
            return true;
        }
        boolean handled = super.onTouchEvent(event);
        if (pressedWithSelection && (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL)) {
            post(() -> pressedWithSelection = false);
        }
        return handled;
    }

    private void extendSelection(MotionEvent event) {
        if (pendingSelection != null || !hasSelection() || !(getText() instanceof Spannable)) return;
        if (!draggingSelection) {
            if (Math.hypot(event.getRawX() - pressedRawX, event.getRawY() - pressedRawY) <= touchSlop) return;
            draggingSelection = true;
        }
        int offset = getOffsetForPosition(event.getX(), event.getY());
        if (offset < 0) return;
        int start = heldSelection.getInt(AccessibilityNodeInfo.ACTION_ARGUMENT_SELECTION_START_INT);
        int end = heldSelection.getInt(AccessibilityNodeInfo.ACTION_ARGUMENT_SELECTION_END_INT);
        Selection.setSelection((Spannable) getText(), Math.min(start, offset), Math.max(end, offset));
    }

    private void endSelectionGesture() {
        if (heldSelection == null) return;
        heldSelection = null;
        draggingSelection = false;
        setPressed(false);
        ViewParent parent = getParent();
        if (parent != null) parent.requestDisallowInterceptTouchEvent(false);
    }

    private int getPressedOffset(MotionEvent event) {
        Layout layout = getLayout();
        if (layout == null) return -1;
        int line = layout.getLineForVertical((int) event.getY() - getTotalPaddingTop());
        int offset = getOffsetForPosition(event.getX(), event.getY());
        int ellipsis = layout.getEllipsisCount(line);
        int visibleEnd = ellipsis > 0 ? layout.getLineStart(line) + layout.getEllipsisStart(line)
            : layout.getLineVisibleEnd(line);
        return Math.min(offset, Math.max(layout.getLineStart(line), visibleEnd - 1));
    }

    @Override
    public boolean performLongClick() {
        if (!truncated) return super.performLongClick();
        if (length() == 0) return false;

        // Save a text offset before the title view moves and the text reflows.
        int offset = Math.min(length() - 1, Math.max(0, pressedOffset));
        CharSequence text = getText();
        BreakIterator words = BreakIterator.getWordInstance(getTextLocale());
        words.setText(text.toString());
        if (offset > 0 && Character.isWhitespace(text.charAt(offset))) offset--;
        int end = words.following(offset);
        int start = words.previous();
        if (start == BreakIterator.DONE || end == BreakIterator.DONE) return false;
        Bundle selection = new Bundle();
        selection.putInt(AccessibilityNodeInfo.ACTION_ARGUMENT_SELECTION_START_INT, start);
        selection.putInt(AccessibilityNodeInfo.ACTION_ARGUMENT_SELECTION_END_INT, end);
        expandForSelection(selection);
        if (pressedOffset >= 0) {
            heldSelection = selection;
            ViewParent parent = getParent();
            if (parent != null) parent.requestDisallowInterceptTouchEvent(true);
        }
        performHapticFeedback(HapticFeedbackConstants.LONG_PRESS);
        return true;
    }

    private void expandForSelection(Bundle selection) {
        pendingSelection = selection;
        setExpanded(true);
    }

    @Override
    protected void onLayout(boolean changed, int left, int top, int right, int bottom) {
        super.onLayout(changed, left, top, right, bottom);
        Bundle selection = pendingSelection;
        if (selection == null) return;
        post(() -> {
            if (pendingSelection != selection) return;
            pendingSelection = null;
            if (expanded && isAttachedToWindow() && requestFocus()) {
                // TextView enters its native selection action mode for this range.
                super.performAccessibilityAction(AccessibilityNodeInfo.ACTION_SET_SELECTION, selection);
            }
        });
    }

    @Override
    protected void onDetachedFromWindow() {
        pendingSelection = null;
        endSelectionGesture();
        super.onDetachedFromWindow();
    }

    @Override
    public void onInitializeAccessibilityNodeInfo(AccessibilityNodeInfo info) {
        super.onInitializeAccessibilityNodeInfo(info);
        if (expanded || truncated) {
            info.addAction(expanded ? AccessibilityNodeInfo.AccessibilityAction.ACTION_COLLAPSE
                : AccessibilityNodeInfo.AccessibilityAction.ACTION_EXPAND);
        }
    }

    @Override
    public boolean performAccessibilityAction(int action, Bundle arguments) {
        if ((expanded || truncated) && action == (expanded ? AccessibilityNodeInfo.ACTION_COLLAPSE
            : AccessibilityNodeInfo.ACTION_EXPAND)) {
            setExpanded(!expanded);
            return true;
        }
        if (truncated && action == AccessibilityNodeInfo.ACTION_SET_SELECTION && arguments != null) {
            int start = arguments.getInt(AccessibilityNodeInfo.ACTION_ARGUMENT_SELECTION_START_INT, -1);
            int end = arguments.getInt(AccessibilityNodeInfo.ACTION_ARGUMENT_SELECTION_END_INT, -1);
            if (start >= 0 && end > start && end <= length()) {
                expandForSelection(arguments);
                return true;
            }
        }
        return super.performAccessibilityAction(action, arguments);
    }

    private void setExpanded(boolean expanded) {
        if (!expanded && hasSelection()) clearFocus();
        this.expanded = expanded;
        requestLayout();
        invalidate();
    }

    private static final class CoverMargin implements LeadingMarginSpan.LeadingMarginSpan2, UpdateLayout {
        final int width;
        final int lines;

        CoverMargin(int width, int lines) {
            this.width = width;
            this.lines = lines;
        }

        @Override
        public int getLeadingMarginLineCount() {
            return lines;
        }

        @Override
        public int getLeadingMargin(boolean first) {
            return first ? width : 0;
        }

        @Override
        public void drawLeadingMargin(Canvas canvas, Paint paint, int x, int direction,
                                      int top, int baseline, int bottom, CharSequence text,
                                      int start, int end, boolean first, Layout layout) {
        }
    }
}
