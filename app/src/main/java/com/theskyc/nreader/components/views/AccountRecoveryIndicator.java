package com.theskyc.nreader.components.views;

import android.content.Context;
import android.os.Bundle;
import android.os.Parcelable;
import android.text.TextUtils;
import android.util.AttributeSet;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.widget.FrameLayout;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.annotation.StringRes;
import androidx.core.view.ViewCompat;

import com.theskyc.nreader.R;

public final class AccountRecoveryIndicator extends FrameLayout {
    private final int margin;
    private final int touchSlop;
    private View pill;
    private View panel;
    private TextView message;
    private View progress;
    private TextView action;
    private float heightFraction = 0.73f;
    @Nullable private Boolean dockedRight;
    private float downX;
    private float downY;
    private float originX;
    private float originY;
    private boolean dragging;
    private boolean ignoreTap;

    public AccountRecoveryIndicator(@NonNull Context context, @Nullable AttributeSet attrs) {
        super(context, attrs);
        margin = Math.round(8 * getResources().getDisplayMetrics().density);
        touchSlop = ViewConfiguration.get(context).getScaledTouchSlop();
    }

    @Override protected void onFinishInflate() {
        super.onFinishInflate();
        pill = findViewById(R.id.account_recovery_pill);
        panel = findViewById(R.id.account_recovery_panel);
        message = findViewById(R.id.account_recovery_message);
        progress = findViewById(R.id.account_recovery_progress);
        action = findViewById(R.id.account_recovery_action);
        ViewCompat.setAccessibilityPaneTitle(panel, getContext().getText(R.string.account_recovery_status));
        pill.setOnClickListener(view -> {
            if (!collapse()) panel.setVisibility(VISIBLE);
        });
        pill.setOnTouchListener(this::onPillTouch);
    }

    public void show(@NonNull CharSequence status, boolean busy, @StringRes int actionLabel,
                     @NonNull Runnable onAction) {
        if (!TextUtils.equals(message.getText(), status)) {
            message.setText(status);
            ViewCompat.setStateDescription(pill, status);
        }
        progress.setVisibility(busy ? VISIBLE : GONE);
        action.setVisibility(actionLabel != 0 ? VISIBLE : GONE);
        if (actionLabel != 0) {
            action.setText(actionLabel);
            action.setOnClickListener(view -> {
                collapse();
                onAction.run();
            });
        } else {
            action.setOnClickListener(null);
        }
        setVisibility(VISIBLE);
    }

    public void hide() {
        collapse();
        setVisibility(GONE);
    }

    public boolean collapse() {
        if (panel.getVisibility() != VISIBLE) return false;
        panel.setVisibility(GONE);
        return true;
    }

    public void dismissOnOutsideTouch(float screenX, float screenY) {
        if (panel.getVisibility() != VISIBLE) return;
        int[] position = new int[2];
        getLocationOnScreen(position);
        float x = screenX - position[0];
        float y = screenY - position[1];
        if (!contains(panel, x, y) && !contains(pill, x, y)) {
            collapse();
        }
    }

    private static boolean contains(View view, float x, float y) {
        return x >= view.getX() && x < view.getX() + view.getWidth()
            && y >= view.getY() && y < view.getY() + view.getHeight();
    }

    private boolean onPillTouch(View view, MotionEvent event) {
        switch (event.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                downX = event.getRawX();
                downY = event.getRawY();
                originX = view.getX();
                originY = view.getY();
                dragging = false;
                ignoreTap = false;
                view.drawableHotspotChanged(event.getX(), event.getY());
                view.setPressed(true);
                requestDisallowInterceptTouchEvent(true);
                return true;
            case MotionEvent.ACTION_MOVE:
                if (ignoreTap) return true;
                float deltaX = event.getRawX() - downX;
                float deltaY = event.getRawY() - downY;
                if (!dragging && Math.hypot(deltaX, deltaY) > touchSlop) {
                    dragging = true;
                    view.setPressed(false);
                    collapse();
                }
                if (dragging) {
                    view.setX(clamp(originX + deltaX, margin, margin + travelX()));
                    view.setY(clamp(originY + deltaY, margin, margin + travelY(getHeight())));
                }
                return true;
            case MotionEvent.ACTION_POINTER_DOWN:
                ignoreTap = true;
                finishDrag();
                return true;
            case MotionEvent.ACTION_UP:
                boolean tap = !dragging && !ignoreTap;
                finishDrag();
                if (tap) view.performClick();
                return true;
            case MotionEvent.ACTION_CANCEL:
                finishDrag();
                return true;
            default:
                return true;
        }
    }

    private void finishDrag() {
        pill.setPressed(false);
        requestDisallowInterceptTouchEvent(false);
        if (!dragging) return;
        float range = travelY(getHeight());
        if (range > 0) heightFraction = (pill.getY() - margin) / range;
        dockedRight = pill.getX() + pill.getWidth() / 2f >= getWidth() / 2f;
        dragging = false;
        positionChildren();
    }

    @Override protected void onMeasure(int widthSpec, int heightSpec) {
        super.onMeasure(widthSpec, heightSpec);
        if (panel.getVisibility() == VISIBLE) {
            int width = Math.max(0, Math.min(panel.getMeasuredWidth(), getMeasuredWidth() - 2 * margin));
            int height = getMeasuredHeight();
            int above = pillTop(height) - 2 * margin;
            int below = height - pillTop(height) - pill.getMeasuredHeight() - 2 * margin;
            panel.measure(MeasureSpec.makeMeasureSpec(width, MeasureSpec.EXACTLY),
                MeasureSpec.makeMeasureSpec(Math.max(0, Math.max(above, below)), MeasureSpec.AT_MOST));
        }
    }

    @Override protected void onLayout(boolean changed, int left, int top, int right, int bottom) {
        super.onLayout(changed, left, top, right, bottom);
        if (!dragging) positionChildren();
    }

    private void positionChildren() {
        boolean right = dockedRight != null ? dockedRight : getLayoutDirection() != LAYOUT_DIRECTION_RTL;
        pill.setX(margin + (right ? travelX() : 0));
        pill.setY(pillTop(getHeight()));
        if (panel.getVisibility() == VISIBLE) {
            panel.setX(right ? Math.max(margin, getWidth() - margin - panel.getWidth()) : margin);
            int above = pillTop(getHeight()) - margin - panel.getHeight();
            panel.setY(above >= margin ? above : pill.getY() + pill.getHeight() + margin);
        }
    }

    private int travelX() {
        return Math.max(0, getWidth() - pill.getWidth() - 2 * margin);
    }

    private int travelY(int height) {
        return Math.max(0, height - pill.getMeasuredHeight() - 2 * margin);
    }

    private int pillTop(int height) {
        return margin + Math.round(travelY(height) * heightFraction);
    }

    private static float clamp(float value, float min, float max) {
        return Math.max(min, Math.min(value, max));
    }

    @Override @NonNull protected Parcelable onSaveInstanceState() {
        Bundle state = new Bundle();
        state.putParcelable("view", super.onSaveInstanceState());
        state.putFloat("height", heightFraction);
        if (dockedRight != null) state.putBoolean("right", dockedRight);
        return state;
    }

    @Override protected void onRestoreInstanceState(Parcelable state) {
        if (state instanceof Bundle) {
            Bundle saved = (Bundle) state;
            heightFraction = saved.getFloat("height", heightFraction);
            if (saved.containsKey("right")) dockedRight = saved.getBoolean("right");
            super.onRestoreInstanceState(saved.getParcelable("view"));
        } else {
            super.onRestoreInstanceState(state);
        }
    }
}
