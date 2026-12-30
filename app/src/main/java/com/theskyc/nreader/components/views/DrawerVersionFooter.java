package com.theskyc.nreader.components.views;

import android.content.Context;
import android.util.AttributeSet;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.annotation.StringRes;

import com.theskyc.nreader.R;

public final class DrawerVersionFooter extends LinearLayout {
    private TextView version;
    private TextView update;
    private View spacer;

    public DrawerVersionFooter(@NonNull Context context, @Nullable AttributeSet attrs) {
        super(context, attrs);
    }

    @Override
    protected void onFinishInflate() {
        super.onFinishInflate();
        version = findViewById(R.id.drawer_installed_version);
        update = findViewById(R.id.drawer_update_status);
        spacer = findViewById(R.id.drawer_version_spacer);
    }

    public void bind(@NonNull String installedVersion, @NonNull OnClickListener onUpdate) {
        version.setText(installedVersion);
        version.setContentDescription(getContext().getString(R.string.update_current_version_format, installedVersion));
        update.setOnClickListener(onUpdate);
    }

    public void showUpdate(@StringRes int label) {
        update.setVisibility(label == 0 ? GONE : VISIBLE);
        if (label != 0 && !getResources().getText(label).equals(update.getText())) update.setText(label);
    }

    @Override
    protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
        boolean stacked = false;
        if (update.getVisibility() == VISIBLE) {
            int naturalSize = MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED);
            version.measure(naturalSize, naturalSize);
            update.measure(naturalSize, naturalSize);
            int available = MeasureSpec.getSize(widthMeasureSpec) - getPaddingLeft() - getPaddingRight();
            stacked = version.getMeasuredWidth() + update.getMeasuredWidth() > available;
        }
        setOrientation(stacked ? VERTICAL : HORIZONTAL);
        spacer.setVisibility(stacked ? GONE : VISIBLE);
        super.onMeasure(widthMeasureSpec, heightMeasureSpec);
    }
}
