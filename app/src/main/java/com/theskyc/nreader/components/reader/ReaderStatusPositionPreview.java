package com.theskyc.nreader.components.reader;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.drawable.GradientDrawable;
import android.util.AttributeSet;
import android.widget.FrameLayout;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.theskyc.nreader.R;

/** A local sample page behind the live status item renderer. */
public final class ReaderStatusPositionPreview extends FrameLayout {
    private final Paint ink = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path artwork = new Path();
    private final RectF bounds = new RectF();
    private float viewportRatio = 9f / 16f;
    private int viewportWidth;
    private boolean darkSample;

    public ReaderStatusPositionPreview(@NonNull Context context, @Nullable AttributeSet attrs) {
        super(context, attrs);
        setWillNotDraw(false);
        GradientDrawable shape = new GradientDrawable();
        shape.setColor(Color.WHITE);
        shape.setCornerRadius(dp(16));
        setBackground(shape);
        setClipToOutline(true);
    }

    void setViewport(int width, int height) {
        if (width <= 0 || height <= 0) return;
        float ratio = (float) width / height;
        if (viewportRatio == ratio && viewportWidth == width) return;
        viewportRatio = ratio;
        viewportWidth = width;
        requestLayout();
    }

    void setDarkSample(boolean dark) {
        if (darkSample == dark) return;
        darkSample = dark;
        invalidate();
    }

    boolean isDarkSample() {
        return darkSample;
    }

    @Override
    protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
        int widthLimit = Math.min(MeasureSpec.getSize(widthMeasureSpec), dp(480));
        int windowHeight = getResources().getConfiguration().screenHeightDp;
        int heightLimit = dp(Math.max(184, Math.min(312, windowHeight / 3 + 16)));
        if (MeasureSpec.getMode(heightMeasureSpec) != MeasureSpec.UNSPECIFIED)
            heightLimit = Math.min(heightLimit, MeasureSpec.getSize(heightMeasureSpec));
        int width = Math.min(widthLimit, Math.round(heightLimit * viewportRatio));
        int height = Math.min(heightLimit, Math.round(width / viewportRatio));
        ReaderStatusOverlayView overlay = findViewById(R.id.reader_status_position_preview);
        if (overlay != null) {
            float ratio = viewportWidth > 0 ? (float) width / viewportWidth : 0.72f;
            overlay.setPreviewAppearanceScale(Math.max(0.65f, Math.min(0.8f, ratio)));
        }
        super.onMeasure(MeasureSpec.makeMeasureSpec(width, MeasureSpec.EXACTLY),
            MeasureSpec.makeMeasureSpec(height, MeasureSpec.EXACTLY));
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        float width = getWidth();
        float height = getHeight();
        int gutter = dp(5);
        canvas.drawColor(darkSample ? 0xff303740 : 0xffe3e1dc);

        int lightPanel = darkSample ? 0xff596472 : 0xfff6f3ec;
        int darkPanel = darkSample ? 0xff232a33 : 0xffbabbb8;
        drawPanel(canvas, gutter, gutter, width - gutter, height * 0.50f, lightPanel);
        drawPanel(canvas, gutter, height * 0.50f + gutter, width * 0.48f, height - gutter, darkPanel);
        drawPanel(canvas, width * 0.48f + gutter, height * 0.50f + gutter,
            width - gutter, height - gutter, lightPanel);

        ink.setColor(darkSample ? 0xffacb0ac : 0xffddd1b7);
        canvas.drawCircle(width * 0.70f, height * 0.20f, Math.min(width, height) * 0.095f, ink);
        ink.setColor(darkSample ? 0xff404b57 : 0xffa4ada9);
        artwork.rewind();
        artwork.moveTo(gutter, height * 0.42f);
        artwork.lineTo(width * 0.29f, height * 0.25f);
        artwork.lineTo(width * 0.48f, height * 0.37f);
        artwork.lineTo(width * 0.68f, height * 0.30f);
        artwork.lineTo(width - gutter, height * 0.40f);
        artwork.lineTo(width - gutter, height * 0.50f);
        artwork.lineTo(gutter, height * 0.50f);
        artwork.close();
        canvas.drawPath(artwork, ink);

        ink.setColor(darkSample ? 0xff89939e : 0xff8a9698);
        bounds.set(width * 0.59f, height * 0.64f, width * 0.87f, height * 0.76f);
        canvas.drawOval(bounds, ink);
        ink.setColor(darkPanel);
        float line = Math.min(dp(2), height * 0.008f);
        canvas.drawRoundRect(width * 0.65f, height * 0.68f, width * 0.81f, height * 0.68f + line,
            line, line, ink);
        canvas.drawRoundRect(width * 0.68f, height * 0.71f, width * 0.78f, height * 0.71f + line,
            line, line, ink);
    }

    private void drawPanel(Canvas canvas, float left, float top, float right, float bottom, int color) {
        ink.setColor(color);
        canvas.drawRect(left, top, right, bottom, ink);
    }

    private int dp(int amount) {
        return Math.round(amount * getResources().getDisplayMetrics().density);
    }
}
