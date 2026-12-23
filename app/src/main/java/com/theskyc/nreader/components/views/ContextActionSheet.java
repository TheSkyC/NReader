package com.theskyc.nreader.components.views;

import android.app.Activity;
import android.content.Context;
import android.content.ContextWrapper;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.accessibility.AccessibilityNodeInfo;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.lifecycle.DefaultLifecycleObserver;
import androidx.lifecycle.LifecycleOwner;

import com.google.android.material.bottomsheet.BottomSheetBehavior;
import com.google.android.material.bottomsheet.BottomSheetDialog;
import com.google.android.material.button.MaterialButton;
import com.google.android.material.color.MaterialColors;
import com.theskyc.nreader.R;

/** Scrollable actions with a stable source and a lifetime bounded by its screen. */
public final class ContextActionSheet extends BottomSheetDialog {
    private final View anchor;
    private final LinearLayout actions;
    private final TextView detail;
    private Runnable closed = () -> { };
    private boolean awaitingNewTouch;
    private boolean finished;
    private final View.OnAttachStateChangeListener attachment = new View.OnAttachStateChangeListener() {
        @Override public void onViewAttachedToWindow(View view) { }
        @Override public void onViewDetachedFromWindow(View view) { dismiss(); }
    };
    private final DefaultLifecycleObserver lifecycle = new DefaultLifecycleObserver() {
        @Override public void onStop(@NonNull LifecycleOwner owner) { dismiss(); }
        @Override public void onDestroy(@NonNull LifecycleOwner owner) { dismiss(); }
    };

    public ContextActionSheet(View anchor, CharSequence title) {
        this(anchor, title, 2);
    }

    public ContextActionSheet(View anchor, CharSequence title, int minDetailLines) {
        super(anchor.getContext());
        this.anchor = anchor;
        awaitingNewTouch = true;
        setContentView(R.layout.gallery_download_sheet);
        getBehavior().setState(BottomSheetBehavior.STATE_EXPANDED);
        getBehavior().setMaxWidth(Math.round(640 * anchor.getResources().getDisplayMetrics().density));
        TextView heading = findViewById(R.id.sheet_title);
        heading.setText(title);
        heading.setMaxLines(2);
        heading.setEllipsize(TextUtils.TruncateAt.END);
        heading.setContentDescription(title);
        detail = findViewById(R.id.sheet_detail);
        detail.setMinLines(minDetailLines);
        detail.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        actions = findViewById(R.id.sheet_actions);
        anchor.addOnAttachStateChangeListener(attachment);
        Activity activity = activity(anchor.getContext());
        if (activity instanceof LifecycleOwner) ((LifecycleOwner) activity).getLifecycle().addObserver(lifecycle);
        setOnDismissListener(dialog -> finish());
    }

    public static Activity activity(Context context) {
        while (context instanceof ContextWrapper) {
            if (context instanceof Activity) return (Activity) context;
            context = ((ContextWrapper) context).getBaseContext();
        }
        return null;
    }

    public void onClosed(Runnable callback) { closed = callback; }

    private void finish() {
        if (finished) return;
        finished = true;
        anchor.removeOnAttachStateChangeListener(attachment);
        Activity activity = activity(anchor.getContext());
        if (activity instanceof LifecycleOwner) ((LifecycleOwner) activity).getLifecycle().removeObserver(lifecycle);
        closed.run();
        restoreFocus(anchor);
    }

    // Dismissal ends in the popup's own window, so restore the source once that window is gone.
    static void restoreFocus(View anchor) {
        restoreFocus(anchor, false);
    }

    static void restoreFocus(View anchor, boolean keepEditorFocus) {
        anchor.post(() -> {
            if (!anchor.isAttachedToWindow()) return;
            View focused = anchor.getRootView().findFocus();
            if (!keepEditorFocus || focused == null || !focused.onCheckIsTextEditor()) {
                anchor.requestFocus();
            }
            anchor.performAccessibilityAction(AccessibilityNodeInfo.ACTION_ACCESSIBILITY_FOCUS, null);
        });
    }

    @Override public void dismiss() {
        super.dismiss();
        finish();
    }

    @Override public void show() {
        if (!finished) super.show();
    }
    public void detail(CharSequence message) { detail.setText(message); }
    public void detail(int message) { detail.setText(message); }

    public MaterialButton action(int label, Runnable callback) {
        MaterialButton button = new MaterialButton(getContext());
        button.setBackgroundTintList(ColorStateList.valueOf(Color.TRANSPARENT));
        button.setTextColor(MaterialColors.getColor(button, androidx.appcompat.R.attr.colorPrimary));
        button.setText(label);
        button.setAllCaps(false);
        button.setGravity(Gravity.CENTER_VERTICAL | Gravity.START);
        button.setMinHeight(Math.round(48 * getContext().getResources().getDisplayMetrics().density));
        button.setOnClickListener(view -> callback.run());
        actions.addView(button, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.WRAP_CONTENT));
        return button;
    }

    @Override public boolean dispatchTouchEvent(@NonNull MotionEvent event) {
        if (awaitingNewTouch) {
            if (event.getActionMasked() == MotionEvent.ACTION_DOWN) awaitingNewTouch = false;
            else return true;
        }
        return super.dispatchTouchEvent(event);
    }
}
