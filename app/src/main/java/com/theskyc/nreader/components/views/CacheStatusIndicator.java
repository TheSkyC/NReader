package com.theskyc.nreader.components.views;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.Build;
import android.util.AttributeSet;
import android.view.HapticFeedbackConstants;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.accessibility.AccessibilityManager;
import android.widget.FrameLayout;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.view.ViewCompat;
import androidx.core.view.accessibility.AccessibilityNodeInfoCompat;

import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.theskyc.nreader.R;

public final class CacheStatusIndicator extends FrameLayout {
    private static final String PREFERENCES = "cache_status_position";
    private static final String X_KEY = "x";
    private static final String Y_KEY = "y";
    private static final long DISPLAY_MILLIS = 5000;

    private final SharedPreferences preferences;
    private final int touchSlop;
    private final int margin;
    private View indicator;
    private boolean statusAvailable;
    private boolean persistent;
    private boolean touching;
    private boolean dragging;
    private boolean movedBeforeLongPress;
    private boolean dialogOpen;
    private boolean windowVisible = true;
    private boolean contentObscured;
    private boolean multiTouchSequence;
    private float positionX;
    private float positionY;
    private float downX;
    private float downY;
    private float initialX;
    private float initialY;

    private final AccessibilityManager.TouchExplorationStateChangeListener touchExplorationListener = enabled -> {
        if (!statusAvailable || indicator == null) return;
        if (enabled) {
            removeCallbacks(this.hide);
            indicator.animate().cancel();
            indicator.setAlpha(1f);
            indicator.setVisibility(VISIBLE);
            applyPosition();
        } else {
            scheduleHide();
        }
    };

    private final Runnable hide = () -> {
        if (!statusAvailable || persistent || touching || dialogOpen || contentObscured || isTouchExplorationEnabled()) return;
        indicator.animate().alpha(0f).setDuration(150).withEndAction(() -> {
            if (statusAvailable && !persistent && !touching && !dialogOpen && !contentObscured && !isTouchExplorationEnabled())
                indicator.setVisibility(GONE);
        }).start();
    };
    private final Runnable beginDrag = () -> {
        if (!touching || movedBeforeLongPress || !statusAvailable) return;
        dragging = true;
        indicator.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS);
        getParent().requestDisallowInterceptTouchEvent(true);
    };

    public CacheStatusIndicator(@NonNull Context context, @Nullable AttributeSet attrs) {
        super(context, attrs);
        preferences = context.getApplicationContext().getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE);
        touchSlop = ViewConfiguration.get(context).getScaledTouchSlop();
        margin = Math.round(12 * getResources().getDisplayMetrics().density);
        positionX = readPosition(X_KEY, 1f);
        positionY = readPosition(Y_KEY, 1f);
        setClipChildren(false);
    }

    @Override protected void onFinishInflate() {
        super.onFinishInflate();
        indicator = findViewById(R.id.cached_content_indicator_button);
        indicator.setOnTouchListener(this::handleTouch);
        indicator.setOnLongClickListener(view -> {
            showPositionDialog();
            return true;
        });
        ViewCompat.replaceAccessibilityAction(indicator,
            AccessibilityNodeInfoCompat.AccessibilityActionCompat.ACTION_LONG_CLICK,
            getContext().getString(R.string.reader_status_positions), (view, arguments) -> {
                showPositionDialog();
                return true;
            });
    }

    @Override protected void onLayout(boolean changed, int left, int top, int right, int bottom) {
        super.onLayout(changed, left, top, right, bottom);
        if (indicator == null) return;
        if (dragging) {
            float oldX = indicator.getX();
            float oldY = indicator.getY();
            float newX = clamp(oldX, minX(), maxX());
            float newY = clamp(oldY, minY(), maxY());
            indicator.setX(newX);
            indicator.setY(newY);
            initialX += newX - oldX;
            initialY += newY - oldY;
        } else {
            applyPosition();
        }
    }

    @Override protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        AccessibilityManager manager = (AccessibilityManager) getContext().getSystemService(Context.ACCESSIBILITY_SERVICE);
        if (manager != null) manager.addTouchExplorationStateChangeListener(touchExplorationListener);
    }

    @Override protected void onDetachedFromWindow() {
        removeCallbacks(hide);
        removeCallbacks(beginDrag);
        if (indicator != null) indicator.animate().cancel();
        AccessibilityManager manager = (AccessibilityManager) getContext().getSystemService(Context.ACCESSIBILITY_SERVICE);
        if (manager != null) manager.removeTouchExplorationStateChangeListener(touchExplorationListener);
        super.onDetachedFromWindow();
    }

    @Override protected void onWindowVisibilityChanged(int visibility) {
        super.onWindowVisibilityChanged(visibility);
        windowVisible = visibility == VISIBLE;
        if (indicator == null || !statusAvailable) return;
        removeCallbacks(hide);
        indicator.animate().cancel();
        indicator.setAlpha(1f);
        indicator.setVisibility(VISIBLE);
        if (windowVisible) {
            applyPosition();
            scheduleHide();
        }
    }

    public void setOnStatusClickListener(@Nullable OnClickListener listener) {
        indicator.setOnClickListener(listener);
    }

    public void showStatus(boolean refreshFailed, @NonNull CharSequence description) {
        statusAvailable = true;
        persistent = refreshFailed;
        indicator.animate().cancel();
        indicator.setContentDescription(description);
        indicator.setAlpha(1f);
        indicator.setVisibility(VISIBLE);
        if (!dragging) applyPosition();
        scheduleHide();
    }

    public void clearStatus() {
        statusAvailable = false;
        persistent = false;
        touching = false;
        dragging = false;
        removeCallbacks(hide);
        removeCallbacks(beginDrag);
        indicator.animate().cancel();
        indicator.setPressed(false);
        indicator.setVisibility(GONE);
    }

    public void setDialogOpen(boolean open) {
        dialogOpen = open;
        if (open) {
            removeCallbacks(hide);
            indicator.animate().cancel();
            indicator.setAlpha(1f);
        }
        else scheduleHide();
    }

    public void setContentObscured(boolean obscured) {
        if (contentObscured == obscured) return;
        contentObscured = obscured;
        if (obscured) {
            removeCallbacks(hide);
            indicator.animate().cancel();
            if (indicator.getVisibility() == VISIBLE) indicator.setAlpha(1f);
            cancelGesture();
        } else if (indicator.getVisibility() == VISIBLE) {
            scheduleHide();
        }
    }

    public void setMultiTouchSequence(boolean multiTouch) {
        multiTouchSequence = multiTouch;
        if (multiTouch) cancelGesture();
    }

    public void cancelGesture() {
        if (!touching) return;
        removeCallbacks(beginDrag);
        touching = false;
        dragging = false;
        indicator.setPressed(false);
        applyPosition();
        scheduleHide();
    }

    private boolean handleTouch(View view, MotionEvent event) {
        if (multiTouchSequence) return true;
        switch (event.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                indicator.animate().cancel();
                indicator.setAlpha(1f);
                touching = true;
                dragging = false;
                movedBeforeLongPress = false;
                downX = event.getRawX();
                downY = event.getRawY();
                initialX = view.getX();
                initialY = view.getY();
                view.setPressed(true);
                removeCallbacks(hide);
                postDelayed(beginDrag, ViewConfiguration.getLongPressTimeout());
                return true;
            case MotionEvent.ACTION_MOVE:
                float deltaX = event.getRawX() - downX;
                float deltaY = event.getRawY() - downY;
                if (!dragging && Math.hypot(deltaX, deltaY) > touchSlop) {
                    movedBeforeLongPress = true;
                    removeCallbacks(beginDrag);
                    view.setPressed(false);
                }
                if (dragging) {
                    view.setX(clamp(initialX + deltaX, minX(), maxX()));
                    view.setY(clamp(initialY + deltaY, minY(), maxY()));
                }
                return true;
            case MotionEvent.ACTION_UP:
                if (!touching) return true;
                removeCallbacks(beginDrag);
                touching = false;
                view.setPressed(false);
                if (dragging) {
                    dragging = false;
                    savePosition();
                } else if (!movedBeforeLongPress) {
                    view.performClick();
                }
                scheduleHide();
                return true;
            case MotionEvent.ACTION_POINTER_DOWN:
            case MotionEvent.ACTION_CANCEL:
                cancelGesture();
                return true;
            default:
                return true;
        }
    }

    private void showPositionDialog() {
        if (!statusAvailable) return;
        setDialogOpen(true);
        String[] options = {
            getContext().getString(R.string.reader_status_corner_top_left),
            getContext().getString(R.string.reader_status_corner_top_right),
            getContext().getString(R.string.reader_status_corner_bottom_left),
            getContext().getString(R.string.reader_status_corner_bottom_right)
        };
        new MaterialAlertDialogBuilder(getContext())
            .setTitle(R.string.reader_status_positions)
            .setItems(options, (dialog, which) -> {
                positionX = (which % 2 == 0) ? 0f : 1f;
                positionY = (which < 2) ? 0f : 1f;
                applyPosition();
                persistPosition();
            })
            .setNegativeButton(R.string.cancel, null)
            .setOnDismissListener(dialog -> setDialogOpen(false))
            .show();
    }

    private void scheduleHide() {
        removeCallbacks(hide);
        if (!statusAvailable || !windowVisible || persistent || touching || dialogOpen || contentObscured || isTouchExplorationEnabled()) return;
        long delay = DISPLAY_MILLIS;
        AccessibilityManager manager = (AccessibilityManager) getContext().getSystemService(Context.ACCESSIBILITY_SERVICE);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && manager != null) {
            delay = manager.getRecommendedTimeoutMillis((int) DISPLAY_MILLIS,
                AccessibilityManager.FLAG_CONTENT_ICONS | AccessibilityManager.FLAG_CONTENT_CONTROLS);
        }
        postDelayed(hide, delay);
    }

    private boolean isTouchExplorationEnabled() {
        AccessibilityManager manager = (AccessibilityManager) getContext().getSystemService(Context.ACCESSIBILITY_SERVICE);
        return manager != null && manager.isTouchExplorationEnabled();
    }

    private void applyPosition() {
        if (indicator == null || getWidth() == 0 || getHeight() == 0) return;
        indicator.setX(minX() + positionX * (maxX() - minX()));
        indicator.setY(minY() + positionY * (maxY() - minY()));
    }

    private void savePosition() {
        float width = maxX() - minX();
        float height = maxY() - minY();
        if (width > 0) positionX = clamp((indicator.getX() - minX()) / width, 0f, 1f);
        if (height > 0) positionY = clamp((indicator.getY() - minY()) / height, 0f, 1f);
        persistPosition();
    }

    private void persistPosition() {
        preferences.edit().putFloat(X_KEY, positionX).putFloat(Y_KEY, positionY).apply();
    }

    private float readPosition(String key, float fallback) {
        try {
            float value = preferences.getFloat(key, fallback);
            return Float.isNaN(value) || Float.isInfinite(value) ? fallback : clamp(value, 0f, 1f);
        } catch (ClassCastException error) {
            return fallback;
        }
    }

    private float minX() { return Math.min(margin, Math.max(0, getWidth() - indicator.getWidth()) / 2f); }
    private float minY() { return Math.min(margin, Math.max(0, getHeight() - indicator.getHeight()) / 2f); }
    private float maxX() { return Math.max(minX(), getWidth() - indicator.getWidth() - margin); }
    private float maxY() { return Math.max(minY(), getHeight() - indicator.getHeight() - margin); }
    private static float clamp(float value, float min, float max) { return Math.max(min, Math.min(max, value)); }
}
