package com.theskyc.nreader.components.reader;

import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.util.AttributeSet;
import android.widget.FrameLayout;
import android.widget.ImageView;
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
    private ImageView icon;

    public ReaderBoundaryView(@NonNull Context context, @Nullable AttributeSet attrs) {
        super(context, attrs);
    }

    @Override
    protected void onFinishInflate() {
        super.onFinishInflate();
        label = findViewById(R.id.reader_boundary_label);
        icon = findViewById(R.id.reader_boundary_icon);
    }

    void bind(@NonNull ReaderBoundary boundary, @ColorInt int background) {
        label.setText(boundary.label);
        icon.setImageResource(boundary == ReaderBoundary.START ? R.drawable.ic_reader_section_book : R.drawable.ic_check);
        setContentDescription(label.getText());
        applyReaderBackground(background);
    }

    void bind(@NonNull ReaderBoundary boundary, @ColorInt int background, @NonNull Runnable toggleControls) {
        bind(boundary, background);
        setOnClickListener(ignored -> toggleControls.run());
        ViewCompat.replaceAccessibilityAction(this, AccessibilityNodeInfoCompat.AccessibilityActionCompat.ACTION_CLICK,
            getContext().getString(R.string.reader_tap_action_controls), null);
    }

    void applyReaderBackground(@ColorInt int background) {
        int foreground = ColorUtils.calculateContrast(Color.WHITE, background)
            > ColorUtils.calculateContrast(Color.BLACK, background) ? Color.WHITE : Color.BLACK;
        label.setTextColor(foreground);
        icon.setImageTintList(ColorStateList.valueOf(ColorUtils.setAlphaComponent(foreground, 204)));
        icon.setBackgroundTintList(ColorStateList.valueOf(ColorUtils.setAlphaComponent(foreground, 20)));
    }
}
