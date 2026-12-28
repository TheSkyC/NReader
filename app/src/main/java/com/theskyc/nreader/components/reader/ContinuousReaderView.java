// NReader modifications by TheSkyC (2026); see NOTICE.
package com.theskyc.nreader.components.reader;

import android.animation.ValueAnimator;
import android.annotation.SuppressLint;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.util.AttributeSet;
import android.view.LayoutInflater;
import android.view.MotionEvent;
import android.view.View;
import android.view.animation.DecelerateInterpolator;

import androidx.annotation.ColorInt;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.theskyc.nreader.R;

public class ContinuousReaderView extends RecyclerView {
    private static final long BOUNDARY_RETURN_DURATION_MS = 180L;
    private final ValueAnimator boundaryReturn = ValueAnimator.ofInt(0, 0);
    private boolean touchActive;
    private boolean scrollingByTouch;
    private int readerBackground = Color.BLACK;
    private int boundaryOffset;
    private int boundaryWidth = -1;
    private int boundaryHeight;
    @Nullable private ReaderBoundaryView boundaryView;
    @Nullable private ReaderBoundary shownBoundary;
    private boolean layingOut;
    private boolean restoringPosition;

    public ContinuousReaderView(@NonNull Context context, @Nullable AttributeSet attributes) {
        super(context, attributes);
        setOverScrollMode(OVER_SCROLL_NEVER);
        boundaryReturn.setDuration(BOUNDARY_RETURN_DURATION_MS);
        boundaryReturn.setInterpolator(new DecelerateInterpolator());
        boundaryReturn.addUpdateListener(animator -> setBoundaryOffset((int) animator.getAnimatedValue()));
    }

    @NonNull
    public LinearLayoutManager createLayoutManager() {
        return new LinearLayoutManager(getContext()) {
            @Override
            public boolean onRequestChildFocus(@NonNull RecyclerView parent, @NonNull State state,
                                               @NonNull View child, @Nullable View focused) {
                // Recovering focus during layout or after a dialog must preserve the reader's anchor.
                return (restoringPosition && (layingOut || parent.getFocusedChild() == null))
                    || super.onRequestChildFocus(parent, state, child, focused);
            }

            @Override
            public int scrollVerticallyBy(int dy, @NonNull Recycler recycler, @NonNull State state) {
                if (!scrollingByTouch || dy == 0 || getItemCount() == 0)
                    return super.scrollVerticallyBy(dy, recycler, state);

                // A reverse drag closes the reveal before moving the pages again.
                int oldOffset = boundaryOffset;
                int close = 0;
                if (oldOffset > 0 && dy < 0) close = Math.max(dy, -oldOffset);
                if (oldOffset < 0 && dy > 0) close = Math.min(dy, -oldOffset);
                int contentDelta = dy - close;
                int consumed = super.scrollVerticallyBy(contentDelta, recycler, state);
                int offset = oldOffset + close;
                if (contentDelta != consumed) {
                    ReaderBoundary boundary = contentDelta > 0 ? ReaderBoundary.END : ReaderBoundary.START;
                    int height = prepareBoundary(boundary);
                    offset = Math.max(-height, Math.min(height, offset + contentDelta - consumed));
                }
                setBoundaryOffset(offset);
                return consumed + offset - oldOffset;
            }
        };
    }

    void setRestoringPosition(boolean restoringPosition) {
        this.restoringPosition = restoringPosition;
    }

    @Override
    protected void onLayout(boolean changed, int left, int top, int right, int bottom) {
        layingOut = true;
        try {
            super.onLayout(changed, left, top, right, bottom);
        } finally {
            layingOut = false;
        }
    }

    @Nullable
    public ContinuousPageAdapter getPageAdapter() {
        Adapter<?> adapter = getAdapter();
        return adapter instanceof ContinuousPageAdapter ? (ContinuousPageAdapter) adapter : null;
    }

    public void applyReaderBackground(@ColorInt int background) {
        readerBackground = background;
        setBackgroundColor(background);
        if (boundaryView != null) boundaryView.applyReaderBackground(background);
    }

    @Override
    public void setAdapter(@Nullable Adapter adapter) {
        resetBoundary();
        super.setAdapter(adapter);
    }

    @Override
    public boolean dispatchTouchEvent(@NonNull MotionEvent event) {
        int action = event.getActionMasked();
        if (action == MotionEvent.ACTION_DOWN) {
            touchActive = true;
            resetBoundary();
        } else if (action == MotionEvent.ACTION_POINTER_DOWN) {
            resetBoundary();
        }
        boolean finished = action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL;
        if (finished) touchActive = false;
        boolean handled = super.dispatchTouchEvent(event);
        if (finished && boundaryOffset != 0) {
            boundaryReturn.setIntValues(boundaryOffset, 0);
            boundaryReturn.start();
        }
        return handled;
    }

    @Override
    @SuppressLint("ClickableViewAccessibility") // RecyclerView handles touch dispatch and its children handle clicks.
    public boolean onTouchEvent(@NonNull MotionEvent event) {
        scrollingByTouch = event.getActionMasked() == MotionEvent.ACTION_MOVE && event.getPointerCount() == 1;
        try {
            return super.onTouchEvent(event);
        } finally {
            scrollingByTouch = false;
        }
    }

    @Override
    public boolean fling(int velocityX, int velocityY) {
        return boundaryOffset == 0 && super.fling(velocityX, velocityY);
    }

    boolean hasActiveTouch() {
        return touchActive;
    }

    @Override
    protected void onDetachedFromWindow() {
        touchActive = false;
        resetBoundary();
        super.onDetachedFromWindow();
    }

    @Override
    protected void onSizeChanged(int width, int height, int oldWidth, int oldHeight) {
        super.onSizeChanged(width, height, oldWidth, oldHeight);
        resetBoundary();
    }

    @Override
    protected void dispatchDraw(@NonNull Canvas canvas) {
        ReaderBoundaryView boundary = boundaryView;
        if (boundaryOffset == 0 || boundary == null) {
            super.dispatchDraw(canvas);
            return;
        }

        int left = getPaddingLeft();
        int top = getPaddingTop();
        int right = getWidth() - getPaddingRight();
        int bottom = getHeight() - getPaddingBottom();
        int pageTranslation = -boundaryOffset;
        int boundaryTop = top + pageTranslation - boundary.getHeight();
        if (boundaryOffset > 0) {
            LayoutManager layout = getLayoutManager();
            View last = layout == null ? null : layout.findViewByPosition(layout.getItemCount() - 1);
            int contentBottom = last == null ? bottom : Math.min(bottom, layout.getDecoratedBottom(last));
            // A short gallery already has room below the last image.
            pageTranslation = Math.min(0, bottom - contentBottom - boundaryOffset);
            boundaryTop = contentBottom + pageTranslation;
        }

        int saved = canvas.save();
        canvas.clipRect(left, top, right, bottom);
        canvas.translate(0, pageTranslation);
        super.dispatchDraw(canvas);
        canvas.restoreToCount(saved);

        saved = canvas.save();
        canvas.clipRect(left, Math.max(top, boundaryTop), right,
            Math.min(bottom, boundaryTop + (boundaryOffset > 0 ? boundaryOffset : boundary.getHeight())));
        canvas.translate(left, boundaryTop);
        boundary.draw(canvas);
        canvas.restoreToCount(saved);
    }

    private int prepareBoundary(@NonNull ReaderBoundary boundary) {
        if (boundaryView == null) {
            boundaryView = (ReaderBoundaryView) LayoutInflater.from(getContext()).inflate(R.layout.reader_boundary, this, false);
        }
        int width = Math.max(0, getWidth() - getPaddingLeft() - getPaddingRight());
        int widthSpec = MeasureSpec.makeMeasureSpec(width, MeasureSpec.EXACTLY);
        if (boundaryWidth != width) {
            int wrapContent = MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED);
            boundaryView.bind(ReaderBoundary.START, readerBackground);
            boundaryView.measure(widthSpec, wrapContent);
            int startHeight = boundaryView.getMeasuredHeight();
            boundaryView.bind(ReaderBoundary.END, readerBackground);
            boundaryView.measure(widthSpec, wrapContent);
            boundaryHeight = Math.max(startHeight, boundaryView.getMeasuredHeight());
            boundaryWidth = width;
            shownBoundary = null;
        }
        if (shownBoundary != boundary) {
            shownBoundary = boundary;
            boundaryView.bind(boundary, readerBackground);
            boundaryView.measure(widthSpec, MeasureSpec.makeMeasureSpec(boundaryHeight, MeasureSpec.EXACTLY));
            boundaryView.layout(0, 0, width, boundaryHeight);
        }
        return Math.min(boundaryHeight, Math.max(0, getHeight() - getPaddingTop() - getPaddingBottom()));
    }

    private void setBoundaryOffset(int offset) {
        if (boundaryOffset == offset) return;
        boundaryOffset = offset;
        invalidate();
    }

    void resetBoundary() {
        boundaryReturn.cancel();
        setBoundaryOffset(0);
    }
}
