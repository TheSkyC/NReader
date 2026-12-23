package com.theskyc.nreader.components.views;

import android.app.Activity;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.Rect;
import android.graphics.drawable.GradientDrawable;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.PopupWindow;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.view.ViewCompat;
import androidx.core.view.accessibility.AccessibilityNodeInfoCompat;
import androidx.lifecycle.DefaultLifecycleObserver;
import androidx.lifecycle.LifecycleOwner;

import com.google.android.material.button.MaterialButton;
import com.google.android.material.color.MaterialColors;
import com.theskyc.nreader.R;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

/** Short object menus, with the same actions in a sheet when the window is too small. */
public final class ContextActionMenu {
    @FunctionalInterface
    public interface LongPressHandler {
        void open(View anchor, @Nullable Float touchX);
    }

    private static final class Action {
        final CharSequence label;
        final boolean selected;
        final Runnable run;

        Action(CharSequence label, boolean selected, Runnable run) {
            this.label = label;
            this.selected = selected;
            this.run = run;
        }
    }

    private final View anchor;
    private final CharSequence title;
    @Nullable private final Float touchX;
    private final List<Action> actions = new ArrayList<>();
    private PopupWindow popup;
    private ContextActionSheet sheet;
    private boolean awaitingNewTouch;
    private boolean closed;
    private final Rect initialAnchor = new Rect();
    private final Rect popupBounds = new Rect();
    private final View.OnAttachStateChangeListener attachment = new View.OnAttachStateChangeListener() {
        @Override public void onViewAttachedToWindow(View view) { }
        @Override public void onViewDetachedFromWindow(View view) { dismiss(); }
    };
    private final android.view.ViewTreeObserver.OnGlobalLayoutListener layout = this::checkLayout;
    private final android.view.ViewTreeObserver.OnScrollChangedListener scroll = this::checkLayout;

    private void checkLayout() {
        Rect bounds = visibleAnchor();
        Rect window = new Rect();
        anchor.getWindowVisibleDisplayFrame(window);
        if (!initialAnchor.equals(bounds) || !window.contains(popupBounds)) dismiss();
    }
    private final DefaultLifecycleObserver lifecycle = new DefaultLifecycleObserver() {
        @Override public void onStop(@NonNull LifecycleOwner owner) { dismiss(); }
        @Override public void onDestroy(@NonNull LifecycleOwner owner) { dismiss(); }
    };

    public ContextActionMenu(View anchor, CharSequence title) {
        this(anchor, title, null);
    }

    public ContextActionMenu(View anchor, CharSequence title, @Nullable Float touchX) {
        this.anchor = anchor;
        this.title = title;
        this.touchX = touchX;
    }

    public ContextActionMenu action(int label, Runnable action) {
        return action(anchor.getResources().getText(label), false, action);
    }

    public ContextActionMenu action(CharSequence label, boolean selected, Runnable action) {
        actions.add(new Action(label, selected, action));
        return this;
    }

    public static void clear(View anchor) {
        Object previous = anchor.getTag(R.id.contextual_popup_owner);
        if (previous instanceof ContextActionMenu) ((ContextActionMenu) previous).dismiss();
    }

    public static void bindLongPress(View view, int label, Consumer<View> open) {
        bindLongPress(view, label, (anchor, touchX) -> open.accept(anchor));
    }

    public static void bindLongPress(View view, int label, LongPressHandler open) {
        clear(view);
        float[] pressedX = {Float.NaN};
        view.setOnTouchListener((anchor, event) -> {
            if (event.getActionMasked() == MotionEvent.ACTION_DOWN) pressedX[0] = event.getRawX();
            else if (event.getActionMasked() == MotionEvent.ACTION_UP
                || event.getActionMasked() == MotionEvent.ACTION_CANCEL) pressedX[0] = Float.NaN;
            return false;
        });
        view.setOnLongClickListener(anchor -> {
            open.open(anchor, Float.isNaN(pressedX[0]) ? null : pressedX[0]);
            return true;
        });
        ViewCompat.replaceAccessibilityAction(view,
            AccessibilityNodeInfoCompat.AccessibilityActionCompat.ACTION_LONG_CLICK,
            view.getResources().getString(label), (target, arguments) -> {
                open.open(target, null);
                return true;
            });
    }

    // The interceptor only rejects an opening release; placement uses physical window coordinates.
    @android.annotation.SuppressLint({"ClickableViewAccessibility", "RtlHardcoded"})
    public void show() {
        if (!anchor.isAttachedToWindow() || actions.isEmpty()) return;
        clear(anchor);
        anchor.setTag(R.id.contextual_popup_owner, this);
        initialAnchor.set(visibleAnchor());
        Rect initialWindow = new Rect();
        anchor.getWindowVisibleDisplayFrame(initialWindow);
        if (initialAnchor.isEmpty()) { dismiss(); return; }
        awaitingNewTouch = anchor.isPressed();
        LinearLayout content = new LinearLayout(anchor.getContext());
        content.setOrientation(LinearLayout.VERTICAL);
        content.setPadding(dp(8), dp(8), dp(8), dp(8));
        TextView heading = new TextView(anchor.getContext());
        heading.setTextAppearance(com.google.android.material.R.style.TextAppearance_Material3_TitleSmall);
        heading.setText(title);
        heading.setPadding(dp(16), dp(10), dp(16), dp(10));
        ViewCompat.setAccessibilityHeading(heading, true);
        content.addView(heading, rowParams());
        View divider = new View(anchor.getContext());
        divider.setBackgroundColor(MaterialColors.getColor(anchor,
            com.google.android.material.R.attr.colorOutlineVariant));
        LinearLayout.LayoutParams dividerParams = new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, Math.max(1, dp(1)));
        dividerParams.setMargins(dp(8), dp(4), dp(8), dp(4));
        content.addView(divider, dividerParams);
        for (Action action : actions) {
            MaterialButton button = new MaterialButton(anchor.getContext());
            style(button, action);
            content.addView(button, rowParams());
        }
        int availableWidth = initialWindow.width() - dp(16);
        content.measure(View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED),
            View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED));
        int width = popupWidth(content.getMeasuredWidth(), dp(160),
            Math.min(dp(320), availableWidth));
        content.measure(View.MeasureSpec.makeMeasureSpec(Math.max(1, width), View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED));
        int height = content.getMeasuredHeight();
        int gap = dp(8);
        int y = placementY(initialWindow, initialAnchor, height, gap);
        if (availableWidth < dp(200) || y == Integer.MIN_VALUE) {
            sheet = new ContextActionSheet(anchor, title);
            for (Action action : actions) style(sheet.action(R.string.options, () -> choose(action)), action);
            sheet.onClosed(this::finish);
            sheet.show();
            return;
        }
        GradientDrawable background = new GradientDrawable();
        background.setColor(MaterialColors.getColor(anchor, com.google.android.material.R.attr.colorSurface));
        background.setCornerRadius(dp(12));
        popup = new PopupWindow(content, width, height, true);
        // This menu has no editor. Keep the host's IME connection when it takes key focus.
        popup.setInputMethodMode(PopupWindow.INPUT_METHOD_NOT_NEEDED);
        popup.setBackgroundDrawable(background);
        popup.setElevation(dp(8));
        popup.setOutsideTouchable(true);
        popup.setClippingEnabled(true);
        popup.setTouchInterceptor((view, event) -> consumeOpeningTouch(event));
        popup.setOnDismissListener(this::finish);
        int x = placementX(initialWindow, initialAnchor, touchX, width, gap);
        popupBounds.set(x, y, x + width, y + height);
        anchor.addOnAttachStateChangeListener(attachment);
        anchor.getViewTreeObserver().addOnGlobalLayoutListener(layout);
        anchor.getViewTreeObserver().addOnScrollChangedListener(scroll);
        Activity activity = ContextActionSheet.activity(anchor.getContext());
        if (activity instanceof LifecycleOwner) ((LifecycleOwner) activity).getLifecycle().addObserver(lifecycle);
        int[] root = new int[2];
        anchor.getRootView().getLocationOnScreen(root);
        popup.showAtLocation(anchor, Gravity.TOP | Gravity.LEFT, x - root[0], y - root[1]);
    }

    static int placementY(Rect window, Rect anchor, int height, int gap) {
        if (anchor.top - height - gap >= window.top + gap) return anchor.top - height - gap;
        if (anchor.bottom + gap + height <= window.bottom - gap) return anchor.bottom + gap;
        return Integer.MIN_VALUE;
    }

    static int placementX(Rect window, Rect anchor, @Nullable Float touchX, int width, int gap) {
        int minimum = window.left + gap;
        int maximum = Math.max(minimum, window.right - width - gap);
        int requested = touchX == null ? anchor.left : Math.round(touchX - width / 2f);
        return Math.max(minimum, Math.min(requested, maximum));
    }

    static int popupWidth(int contentWidth, int minWidth, int maxWidth) {
        if (maxWidth <= 0) return Math.max(1, maxWidth);
        return Math.min(maxWidth, Math.max(Math.min(minWidth, maxWidth), contentWidth));
    }

    boolean consumeOpeningTouch(MotionEvent event) {
        if (!awaitingNewTouch) return false;
        if (event.getActionMasked() == MotionEvent.ACTION_DOWN) {
            awaitingNewTouch = false;
            return false;
        }
        return true;
    }

    private void style(MaterialButton button, Action action) {
        button.setText(action.label);
        button.setAllCaps(false);
        button.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
        button.setMinHeight(dp(48));
        button.setCheckable(true);
        button.setChecked(action.selected);
        int accent = MaterialColors.getColor(button, androidx.appcompat.R.attr.colorPrimary);
        button.setTextColor(accent);
        button.setBackgroundTintList(ColorStateList.valueOf(action.selected
            ? MaterialColors.layer(MaterialColors.getColor(button,
                com.google.android.material.R.attr.colorSurface), accent, 0.12f) : Color.TRANSPARENT));
        button.setOnClickListener(view -> choose(action));
    }

    private void choose(Action action) {
        if (closed) return;
        dismiss();
        action.run.run();
    }

    public void dismiss() {
        if (popup != null) popup.dismiss();
        if (sheet != null) sheet.dismiss();
        finish();
    }

    private void finish() {
        if (closed) return;
        closed = true;
        anchor.removeOnAttachStateChangeListener(attachment);
        if (anchor.getViewTreeObserver().isAlive()) {
            anchor.getViewTreeObserver().removeOnGlobalLayoutListener(layout);
            anchor.getViewTreeObserver().removeOnScrollChangedListener(scroll);
        }
        Activity activity = ContextActionSheet.activity(anchor.getContext());
        if (activity instanceof LifecycleOwner) ((LifecycleOwner) activity).getLifecycle().removeObserver(lifecycle);
        if (anchor.getTag(R.id.contextual_popup_owner) == this) anchor.setTag(R.id.contextual_popup_owner, null);
        if (sheet == null) ContextActionSheet.restoreFocus(anchor, true);
    }

    private Rect visibleAnchor() {
        Rect rect = new Rect();
        if (!anchor.getLocalVisibleRect(rect)) return rect;
        int[] location = new int[2];
        anchor.getLocationOnScreen(location);
        rect.offset(location[0], location[1]);
        return rect;
    }

    private int dp(int value) { return Math.round(value * anchor.getResources().getDisplayMetrics().density); }
    private static LinearLayout.LayoutParams rowParams() {
        return new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
    }
}
