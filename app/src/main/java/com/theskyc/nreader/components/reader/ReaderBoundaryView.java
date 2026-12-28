package com.theskyc.nreader.components.reader;

import android.content.Context;
import android.graphics.Color;
import android.util.AttributeSet;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.TextView;

import androidx.annotation.ColorInt;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.graphics.ColorUtils;
import androidx.core.view.ViewCompat;
import androidx.core.view.accessibility.AccessibilityNodeInfoCompat;

import com.theskyc.nreader.R;

public final class ReaderBoundaryView extends FrameLayout {
    private TextView label;
    private View leadingRule;
    private View trailingRule;

    public ReaderBoundaryView(@NonNull Context context, @Nullable AttributeSet attrs) {
        super(context, attrs);
    }

    @Override
    protected void onFinishInflate() {
        super.onFinishInflate();
        label = findViewById(R.id.reader_boundary_label);
        leadingRule = findViewById(R.id.reader_boundary_leading_rule);
        trailingRule = findViewById(R.id.reader_boundary_trailing_rule);
    }

    void bind(@NonNull ReaderBoundary boundary, @ColorInt int background, @NonNull Runnable toggleControls) {
        label.setText(boundary.label);
        setContentDescription(label.getText());
        setOnClickListener(ignored -> toggleControls.run());
        ViewCompat.replaceAccessibilityAction(this, AccessibilityNodeInfoCompat.AccessibilityActionCompat.ACTION_CLICK,
            getContext().getString(R.string.reader_tap_action_controls), null);
        applyReaderBackground(background);
    }

    void applyReaderBackground(@ColorInt int background) {
        int foreground = ColorUtils.calculateContrast(Color.WHITE, background)
            > ColorUtils.calculateContrast(Color.BLACK, background) ? Color.WHITE : Color.BLACK;
        int rule = ColorUtils.setAlphaComponent(foreground, 60);
        label.setTextColor(foreground);
        leadingRule.setBackgroundColor(rule);
        trailingRule.setBackgroundColor(rule);
    }
}
