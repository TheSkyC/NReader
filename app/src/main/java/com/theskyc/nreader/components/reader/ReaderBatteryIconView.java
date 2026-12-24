package com.theskyc.nreader.components.reader;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.drawable.Drawable;
import android.view.View;

import androidx.appcompat.content.res.AppCompatResources;

import com.theskyc.nreader.R;

import java.util.Objects;

final class ReaderBatteryIconView extends View {
    private static final int VIEWPORT_SIZE = 16;
    private static final float FILL_LEFT = 2f;
    private static final float FILL_TOP = 6f;
    private static final float FILL_WIDTH = 10f;
    private static final float FILL_BOTTOM = 10f;

    private final Drawable outline;
    private final Drawable chargingBolt;
    private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
    private int batteryLevel;
    private boolean charging;

    ReaderBatteryIconView(Context context) {
        super(context);
        outline = Objects.requireNonNull(
            AppCompatResources.getDrawable(context, R.drawable.ic_reader_status_battery_outline));
        chargingBolt = Objects.requireNonNull(
            AppCompatResources.getDrawable(context, R.drawable.ic_reader_status_battery_bolt));
        outline.setBounds(0, 0, VIEWPORT_SIZE, VIEWPORT_SIZE);
        chargingBolt.setBounds(0, 0, VIEWPORT_SIZE, VIEWPORT_SIZE);
        fill.setColor(Color.WHITE);
    }

    void setBatteryValue(int level, boolean isCharging) {
        if (batteryLevel == level && charging == isCharging) return;
        batteryLevel = level;
        charging = isCharging;
        invalidate();
    }

    @Override
    protected void onDraw(Canvas canvas) {
        int saved = canvas.save();
        canvas.scale(getWidth() / (float) VIEWPORT_SIZE, getHeight() / (float) VIEWPORT_SIZE);
        outline.draw(canvas);
        if (batteryLevel > 0) {
            float right = FILL_LEFT + FILL_WIDTH * batteryLevel / 100f;
            canvas.drawRect(FILL_LEFT, FILL_TOP, right, FILL_BOTTOM, fill);
        }
        if (charging) chargingBolt.draw(canvas);
        canvas.restoreToCount(saved);
    }
}
