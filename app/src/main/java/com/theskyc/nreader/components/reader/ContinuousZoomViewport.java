// NReader modifications by TheSkyC (2026); see NOTICE.
package com.theskyc.nreader.components.reader;

import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.animation.ValueAnimator;
import android.content.Context;
import android.util.AttributeSet;
import android.os.SystemClock;
import android.view.GestureDetector;
import android.view.MotionEvent;
import android.view.ScaleGestureDetector;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.ViewGroup;
import android.widget.ImageView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.theskyc.nreader.R;

import java.util.function.Consumer;

/** Viewport for resizing the continuous page list around a selected image point. */
public final class ContinuousZoomViewport extends ContinuousReaderView {
    private static final float MAX_SCALE = 3f;
    private static final long DOUBLE_TAP_ZOOM_DURATION_MS = 250L;
    private float scale = 1f;
    @Nullable private ValueAnimator zoomAnimator;
    private float zoomTargetScale;
    @Nullable private ContinuousZoomAnchor anchor;
    private int anchorImageWidth;
    private int anchorImageHeight;
    private boolean pinchActive;
    private boolean horizontalPan;
    private boolean verticalDrag;
    private float downX;
    private float downY;
    private float downOffset;
    private int viewportWidth;
    private int contentWidth;
    private float contentOffset;
    @Nullable private Runnable onManualGesture;
    @Nullable private Runnable onAutoScrollTap;
    @Nullable private Consumer<Float> onEmptySpaceTap;
    private boolean emptySpaceTouch;
    private boolean manualGestureStarted;
    private final int touchSlop;
    private final ScaleGestureDetector scaleDetector;
    private final GestureDetector viewportTapDetector;

    public ContinuousZoomViewport(@NonNull Context context, @Nullable AttributeSet attributes) {
        super(context, attributes);
        setClipChildren(true);
        touchSlop = ViewConfiguration.get(context).getScaledTouchSlop();
        viewportTapDetector = new GestureDetector(context, new GestureDetector.SimpleOnGestureListener() {
            @Override public boolean onDown(@NonNull MotionEvent event) { return true; }

            @Override public boolean onSingleTapConfirmed(@NonNull MotionEvent event) {
                if (onAutoScrollTap != null) onAutoScrollTap.run();
                else if (onEmptySpaceTap != null && getWidth() > 0) onEmptySpaceTap.accept(event.getX() / getWidth());
                else return false;
                return true;
            }
        });
        scaleDetector = new ScaleGestureDetector(context, new ScaleGestureDetector.SimpleOnScaleGestureListener() {
            @Override public boolean onScaleBegin(@NonNull ScaleGestureDetector detector) {
                return pinchActive && anchor != null;
            }

            @Override public boolean onScale(@NonNull ScaleGestureDetector detector) {
                return scaleTo(scale * detector.getScaleFactor(), detector.getFocusX(), detector.getFocusY());
            }
        });
    }

    @Override
    public boolean dispatchTouchEvent(@NonNull MotionEvent event) {
        int action = event.getActionMasked();
        if (action == MotionEvent.ACTION_DOWN) {
            cancelZoomAnimation();
            manualGestureStarted = false;
            pinchActive = false;
            horizontalPan = false;
            verticalDrag = false;
            downX = event.getX();
            downY = event.getY();
            downOffset = contentOffset;
            emptySpaceTouch = onEmptySpaceTap != null && findChildViewUnder(downX, downY) == null;
            endScale();
        } else if (action == MotionEvent.ACTION_POINTER_DOWN && event.getPointerCount() == 2) {
            cancelZoomAnimation();
            float focusX = (event.getX(0) + event.getX(1)) / 2f;
            float focusY = (event.getY(0) + event.getY(1)) / 2f;
            pinchActive = beginScale(focusX, focusY);
            if (pinchActive) {
                notifyManualGesture();
                cancelPendingPageTaps();
                RecyclerView reader = reader();
                if (reader != null) reader.stopScroll();
                requestDisallowInterceptTouchEvent(true);
            }
        } else if (action == MotionEvent.ACTION_MOVE && event.getPointerCount() == 1 && !pinchActive) {
            float dx = event.getX() - downX;
            float dy = event.getY() - downY;
            if (dx * dx + dy * dy > touchSlop * touchSlop) notifyManualGesture();
            if (scale > 1f && !horizontalPan && !verticalDrag) {
                if (Math.abs(dx) > touchSlop && Math.abs(dx) > Math.abs(dy)) {
                    horizontalPan = true;
                    cancelPendingPageTaps();
                    requestDisallowInterceptTouchEvent(true);
                } else if (Math.abs(dy) > touchSlop) {
                    verticalDrag = true;
                }
            }
            if (horizontalPan) panTo(downOffset + dx);
        }
        scaleDetector.onTouchEvent(event);
        boolean handlesViewportTap = onAutoScrollTap != null || emptySpaceTouch;
        if (handlesViewportTap) viewportTapDetector.onTouchEvent(event);
        boolean handled = super.dispatchTouchEvent(event);
        if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) {
            pinchActive = false;
            horizontalPan = false;
            if (zoomAnimator == null) endScale();
        }
        return handled || handlesViewportTap;
    }

    @Override
    public boolean onInterceptTouchEvent(@NonNull MotionEvent event) {
        return pinchActive || horizontalPan || super.onInterceptTouchEvent(event);
    }

    @Override
    public boolean onTouchEvent(@NonNull MotionEvent event) {
        return pinchActive || horizontalPan || super.onTouchEvent(event);
    }

    @Override
    public boolean performClick() {
        super.performClick();
        return true;
    }

    private @Nullable RecyclerView reader() {
        return this;
    }

    private void cancelPendingPageTaps() {
        ContinuousPageAdapter adapter = getPageAdapter();
        if (adapter != null) adapter.cancelPendingPageTaps();
    }

    public void setOnManualGestureListener(@Nullable Runnable listener) {
        onManualGesture = listener;
    }

    public void setOnAutoScrollTapListener(@Nullable Runnable listener) {
        if (onAutoScrollTap != null && listener == null) {
            long now = SystemClock.uptimeMillis();
            MotionEvent cancel = MotionEvent.obtain(now, now, MotionEvent.ACTION_CANCEL, 0f, 0f, 0);
            viewportTapDetector.onTouchEvent(cancel);
            cancel.recycle();
        }
        onAutoScrollTap = listener;
    }

    public void setOnEmptySpaceTapListener(@Nullable Consumer<Float> listener) {
        onEmptySpaceTap = listener;
    }

    private void notifyManualGesture() {
        if (manualGestureStarted) return;
        manualGestureStarted = true;
        if (onManualGesture != null) onManualGesture.run();
    }

    @Override
    protected void onSizeChanged(int width, int height, int oldWidth, int oldHeight) {
        super.onSizeChanged(width, height, oldWidth, oldHeight);
        if (width != oldWidth || height != oldHeight) cancelZoomAnimation();
        if (width <= 0) return;
        if (scale == 1f || viewportWidth <= 0) {
            viewportWidth = width;
            contentWidth = 0;
            contentOffset = 0f;
            applyContentState();
            return;
        }
        if (width != viewportWidth) {
            float widthRatio = width / (float) viewportWidth;
            contentWidth = Math.max(width, Math.round(contentWidth * widthRatio));
            contentOffset *= widthRatio;
            viewportWidth = width;
            float minimum = Math.min(0, viewportWidth - contentWidth);
            contentOffset = Math.max(minimum, Math.min(0f, contentOffset));
            applyContentState();
        }
    }

    private int resolveViewportWidth(int fallback) {
        return viewportWidth > 0 ? viewportWidth : fallback;
    }

    boolean beginScale(float focusX, float focusY) {
        RecyclerView reader = reader();
        if (reader == null || !(reader.getLayoutManager() instanceof LinearLayoutManager)) return false;
        View page = reader.findChildViewUnder(focusX, focusY);
        if (page == null) return false;
        View status = page.findViewById(R.id.continuous_page_status);
        ImageView image = page.findViewById(R.id.continuous_page_image);
        int position = reader.getChildAdapterPosition(page);
        if (status == null || status.getVisibility() != View.GONE || image == null || image.getDrawable() == null
            || position == RecyclerView.NO_POSITION) return false;
        anchor = ContinuousZoomAnchor.capture(position, focusX, focusY,
            page.getLeft() + page.getTranslationX() + image.getLeft(),
            page.getTop() + image.getTop(), image.getWidth(), image.getHeight());
        if (anchor == null) return false;
        anchorImageWidth = image.getWidth();
        anchorImageHeight = image.getHeight();
        return true;
    }

    boolean scaleTo(float requestedScale, float focusX, float focusY) {
        RecyclerView reader = reader();
        if (reader == null || anchor == null || getWidth() <= 0 || !Float.isFinite(requestedScale)
            || !Float.isFinite(focusX) || !Float.isFinite(focusY)
            || !(reader.getLayoutManager() instanceof LinearLayoutManager)) return false;
        viewportWidth = resolveViewportWidth(getWidth());
        if (viewportWidth <= 0) return false;
        float nextScale = Math.max(1f, Math.min(MAX_SCALE, requestedScale));
        int width = Math.max(1, Math.round(viewportWidth * nextScale));
        float factor = width / (float) anchorImageWidth;
        long imageHeight = Math.round(anchorImageHeight * (double) factor);
        if (imageHeight <= 0 || imageHeight > Integer.MAX_VALUE) return false;
        contentWidth = width;
        contentOffset = anchor.horizontalOffset(focusX, width, viewportWidth);
        applyContentState();
        ((LinearLayoutManager) reader.getLayoutManager()).scrollToPositionWithOffset(anchor.page,
            anchor.pageTop(focusY, 0, (int) imageHeight, reader.getPaddingTop()));
        scale = nextScale;
        return true;
    }

    void endScale() {
        anchor = null;
    }

    public void resetZoom() {
        cancelZoomAnimation();
        scale = 1f;
        pinchActive = false;
        horizontalPan = false;
        verticalDrag = false;
        anchor = null;
        RecyclerView reader = reader();
        if (reader == null) return;
        contentWidth = 0;
        contentOffset = 0f;
        applyContentState();
    }

    float currentScale() {
        return scale;
    }

    float currentContentOffset() {
        return contentOffset;
    }

    public void toggleDoubleTapZoom(float focusX, float focusY) {
        notifyManualGesture();
        float targetScale = zoomAnimator != null
            ? (zoomTargetScale > 1f ? 1f : 2f)
            : (scale > 1f ? 1f : 2f);
        cancelZoomAnimation();
        if (!beginScale(focusX, focusY)) {
            if (targetScale == 1f) resetZoom();
            return;
        }
        stopScroll();
        ValueAnimator animator = ValueAnimator.ofFloat(scale, targetScale);
        zoomAnimator = animator;
        zoomTargetScale = targetScale;
        animator.setDuration(DOUBLE_TAP_ZOOM_DURATION_MS);
        animator.addUpdateListener(valueAnimator -> {
            if (!scaleTo((float) valueAnimator.getAnimatedValue(), focusX, focusY)) cancelZoomAnimation();
        });
        animator.addListener(new AnimatorListenerAdapter() {
            @Override public void onAnimationEnd(Animator animation) {
                if (zoomAnimator == animation) {
                    zoomAnimator = null;
                    endScale();
                }
            }
        });
        animator.start();
    }

    private void cancelZoomAnimation() {
        if (zoomAnimator == null) return;
        ValueAnimator animator = zoomAnimator;
        zoomAnimator = null;
        animator.cancel();
        endScale();
    }

    @Override
    protected void onDetachedFromWindow() {
        cancelZoomAnimation();
        super.onDetachedFromWindow();
    }

    private void panTo(float requestedOffset) {
        RecyclerView reader = reader();
        if (reader == null || !Float.isFinite(requestedOffset)) return;
        viewportWidth = resolveViewportWidth(getWidth());
        if (viewportWidth <= 0) return;
        int width = contentWidth;
        if (width <= 0) width = Math.round(viewportWidth * scale);
        float minimum = Math.min(0, viewportWidth - Math.max(width, viewportWidth));
        contentOffset = Math.max(minimum, Math.min(0f, requestedOffset));
        applyContentState();
    }

    @Override
    public void onChildAttachedToWindow(@NonNull View child) {
        super.onChildAttachedToWindow(child);
        applyContentState(child);
    }

    private void applyContentState() {
        for (int index = 0; index < getChildCount(); index++) {
            applyContentState(getChildAt(index));
        }
        requestLayout();
    }

    private void applyContentState(@NonNull View child) {
        ViewGroup.LayoutParams params = child.getLayoutParams();
        if (params == null) return;
        int targetWidth = contentWidth > 0 ? contentWidth : ViewGroup.LayoutParams.MATCH_PARENT;
        if (params.width != targetWidth) {
            params.width = targetWidth;
            child.setLayoutParams(params);
        }
        if (child.getTranslationX() != contentOffset) {
            child.setTranslationX(contentOffset);
            ImageView image = child.findViewById(R.id.continuous_page_image);
            if (image != null && image.getDrawable() instanceof ContinuousTileDrawable) image.invalidate();
        }
    }
}
