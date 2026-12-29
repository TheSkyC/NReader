package com.theskyc.nreader.components.views;

import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.animation.Keyframe;
import android.animation.PropertyValuesHolder;
import android.animation.ValueAnimator;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.view.View;
import android.view.animation.AccelerateDecelerateInterpolator;
import android.view.animation.LinearInterpolator;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.view.OneShotPreDrawListener;
import androidx.preference.Preference;
import androidx.preference.PreferenceGroup;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.google.android.material.color.MaterialColors;

final class SettingsPreferenceReveal extends RecyclerView.ItemDecoration {
    private static final long HIGHLIGHT_DURATION_MS = 1100;

    private final RecyclerView list;
    private final Preference target;
    private final float density;
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Runnable clearTask = this::cancel;
    @Nullable private OneShotPreDrawListener pendingDraw;
    @Nullable private ValueAnimator animator;
    @Nullable private View highlightedRow;

    SettingsPreferenceReveal(RecyclerView list, Preference target) {
        this.list = list;
        this.target = target;
        density = list.getResources().getDisplayMetrics().density;
    }

    void start() {
        pendingDraw = OneShotPreDrawListener.add(list, this::positionTarget);
        list.invalidate();
    }

    void cancel() {
        list.removeCallbacks(clearTask);
        if (pendingDraw != null) {
            pendingDraw.removeListener();
            pendingDraw = null;
        }
        if (animator != null) {
            animator.removeAllListeners();
            animator.cancel();
            animator = null;
        }
        if (highlightedRow != null) {
            highlightedRow = null;
            list.removeItemDecoration(this);
        }
    }

    private void positionTarget() {
        pendingDraw = null;
        int position = targetPosition();
        if (position == RecyclerView.NO_POSITION) return;
        View row = rowAt(position);
        if (row != null && row.getTop() >= list.getPaddingTop()
            && row.getBottom() <= list.getHeight() - list.getPaddingBottom()) {
            highlight(row);
            return;
        }
        RecyclerView.LayoutManager layout = list.getLayoutManager();
        if (layout instanceof LinearLayoutManager) {
            ((LinearLayoutManager) layout).scrollToPositionWithOffset(position, Math.round(12 * density));
        } else {
            list.scrollToPosition(position);
        }
        pendingDraw = OneShotPreDrawListener.add(list, () -> {
            pendingDraw = null;
            int currentPosition = targetPosition();
            if (currentPosition == RecyclerView.NO_POSITION) return;
            View targetRow = rowAt(currentPosition);
            if (targetRow != null) highlight(targetRow);
            else if (currentPosition != position) start();
        });
        list.invalidate();
    }

    private int targetPosition() {
        RecyclerView.Adapter<?> adapter = list.getAdapter();
        if (adapter instanceof PreferenceGroup.PreferencePositionCallback) {
            return ((PreferenceGroup.PreferencePositionCallback) adapter).getPreferenceAdapterPosition(target);
        }
        return RecyclerView.NO_POSITION;
    }

    @Nullable
    private View rowAt(int position) {
        RecyclerView.ViewHolder holder = list.findViewHolderForAdapterPosition(position);
        return holder == null ? null : holder.itemView;
    }

    private void highlight(View row) {
        if (row.getBottom() <= list.getPaddingTop()
            || row.getTop() >= list.getHeight() - list.getPaddingBottom()) return;
        highlightedRow = row;
        paint.setColor(MaterialColors.getColor(row, androidx.appcompat.R.attr.colorPrimary));
        list.addItemDecoration(this);
        row.announceForAccessibility(target.getTitle());

        if (!ValueAnimator.areAnimatorsEnabled()) {
            paint.setAlpha(36);
            list.postDelayed(clearTask, HIGHLIGHT_DURATION_MS);
            return;
        }
        paint.setAlpha(0);
        AccelerateDecelerateInterpolator easing = new AccelerateDecelerateInterpolator();
        Keyframe[] frames = {
            Keyframe.ofInt(0f, 0), Keyframe.ofInt(0.18f, 42),
            Keyframe.ofInt(0.42f, 42), Keyframe.ofInt(1f, 0)
        };
        for (Keyframe frame : frames) frame.setInterpolator(easing);
        animator = ValueAnimator.ofPropertyValuesHolder(PropertyValuesHolder.ofKeyframe("alpha", frames));
        animator.setInterpolator(new LinearInterpolator());
        animator.setDuration(HIGHLIGHT_DURATION_MS);
        animator.addUpdateListener(value -> {
            paint.setAlpha((int) value.getAnimatedValue());
            list.invalidate();
        });
        animator.addListener(new AnimatorListenerAdapter() {
            @Override public void onAnimationEnd(Animator animation) {
                animator = null;
                cancel();
            }
        });
        animator.start();
    }

    @Override
    public void onDrawOver(@NonNull Canvas canvas, @NonNull RecyclerView parent,
                           @NonNull RecyclerView.State state) {
        View row = highlightedRow;
        // RecyclerView may have rebound the view while the pulse was running.
        if (row == null || row != rowAt(targetPosition())) return;
        canvas.save();
        canvas.clipRect(list.getPaddingLeft(), list.getPaddingTop(),
            list.getWidth() - list.getPaddingRight(), list.getHeight() - list.getPaddingBottom());
        canvas.drawRoundRect(row.getLeft() + 8 * density, row.getTop() + 2 * density,
            row.getRight() - 8 * density, row.getBottom() - 2 * density,
            12 * density, 12 * density, paint);
        canvas.restore();
    }
}
