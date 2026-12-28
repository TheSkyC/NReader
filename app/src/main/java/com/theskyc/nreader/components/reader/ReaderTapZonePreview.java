package com.theskyc.nreader.components.reader;

import android.animation.ValueAnimator;
import android.annotation.SuppressLint;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.drawable.GradientDrawable;
import android.text.Layout;
import android.text.StaticLayout;
import android.text.TextPaint;
import android.text.TextUtils;
import android.util.AttributeSet;
import android.view.GestureDetector;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewTreeObserver;
import android.widget.FrameLayout;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.core.graphics.ColorUtils;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.core.view.accessibility.AccessibilityNodeInfoCompat.AccessibilityActionCompat;

import com.google.android.material.color.MaterialColors;
import com.theskyc.nreader.R;

import java.text.NumberFormat;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.BooleanSupplier;
import java.util.function.Supplier;

public final class ReaderTapZonePreview extends FrameLayout {
    private static final int DIVIDER = 0x99ffffff;
    private static final int DIVIDER_SHADOW = 0x88000000;
    private static final float HINT_SCRIM_TEXT_POSITION = .72f;

    public static final class Target {
        private final View hitView;
        private final View coordinateView;
        private final boolean lastPage;

        public Target(@NonNull View hitView, @NonNull View coordinateView, boolean lastPage) {
            this.hitView = hitView;
            this.coordinateView = coordinateView;
            this.lastPage = lastPage;
        }

        public boolean isVisible() {
            return hitView.isShown() && coordinateView.getWidth() > 0 && hitView.getLocalVisibleRect(new Rect());
        }
    }

    private static final class Zone {
        final RectF bounds;
        final View coordinateView;
        final ReaderTapZones.Action action;
        final boolean opensEndOptions;

        Zone(RectF bounds, View coordinateView, ReaderTapZones.Action action, boolean opensEndOptions) {
            this.bounds = bounds;
            this.coordinateView = coordinateView;
            this.action = action;
            this.opensEndOptions = opensEndOptions;
        }
    }

    private static final class Label {
        final StaticLayout text;
        final float x;
        final float y;
        final float width;
        final boolean marker;

        Label(StaticLayout text, float x, float y, float width, boolean marker) {
            this.text = text;
            this.x = x;
            this.y = y;
            this.width = width;
            this.marker = marker;
        }
    }

    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint hintPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final TextPaint labelPaint = new TextPaint(Paint.ANTI_ALIAS_FLAG);
    private final GestureDetector pageTapDetector;
    private final ViewTreeObserver.OnPreDrawListener redraw = this::updateChart;
    private final int[] location = new int[2];
    private final Rect visible = new Rect();
    private final Rect chartSpace = new Rect();
    private final RectF labelBounds = new RectF();
    private TextView caption;
    private TextView close;
    private View footer;
    private Supplier<List<Target>> targets;
    private BooleanSupplier atBoundary;
    private List<ReaderTapZones.Region> regions;
    private List<Zone> zones = new ArrayList<>();
    private List<Label> labels = new ArrayList<>();
    private boolean hiddenEdges;
    private boolean showIntroHint;
    private boolean closing;
    private boolean boundaryVisible;
    private boolean chartReady;
    private int labelBackground;
    private int zoneFill;

    public ReaderTapZonePreview(@NonNull Context context, AttributeSet attrs) {
        super(context, attrs);
        setWillNotDraw(false);
        hintPaint.setShader(new LinearGradient(0f, 0f, 0f, 1f,
            new int[]{Color.TRANSPARENT, 0x1c000000, 0x65000000, 0x6a000000},
            new float[]{0f, .27f, HINT_SCRIM_TEXT_POSITION, 1f}, Shader.TileMode.CLAMP));
        pageTapDetector = new GestureDetector(context, new GestureDetector.SimpleOnGestureListener() {
            @Override
            public boolean onDown(@NonNull MotionEvent event) {
                return true;
            }

            @Override
            public boolean onSingleTapConfirmed(@NonNull MotionEvent event) {
                if (isPageBackground(event.getX(), event.getY())) performClick();
                return true;
            }
        });
    }

    @Override
    protected void onFinishInflate() {
        super.onFinishInflate();
        caption = findViewById(R.id.reader_tap_zone_preview_caption);
        close = findViewById(R.id.reader_close_tap_zone_preview);
        close.setShadowLayer(dp(2), 0f, dp(1), 0x99000000);
        footer = findViewById(R.id.reader_tap_zone_preview_footer);
        labelBackground = MaterialColors.getColor(this, com.google.android.material.R.attr.colorSurface);
        int onSurface = MaterialColors.getColor(this, com.google.android.material.R.attr.colorOnSurface);
        int primary = MaterialColors.getColor(this, androidx.appcompat.R.attr.colorPrimary);
        zoneFill = ColorUtils.setAlphaComponent(primary, 48);
        labelPaint.set(caption.getPaint());
        labelPaint.setColor(onSurface);
        caption.setBackground(surface(labelBackground));
        ViewCompat.setAccessibilityPaneTitle(this, getContext().getText(R.string.reader_tap_zone_preview_title));
        ViewCompat.setScreenReaderFocusable(this, true);
        setSafeInsets(Insets.NONE);
    }

    void setSafeInsets(@NonNull Insets safe) {
        setPadding(safe.left + dp(12), safe.top + dp(12), safe.right + dp(12), safe.bottom + dp(12));
    }

    public void show(@NonNull List<ReaderTapZones.Region> regions, @NonNull Supplier<List<Target>> targets,
                     @NonNull BooleanSupplier atBoundary, boolean showIntroHint, @NonNull Runnable onClose) {
        this.regions = regions;
        this.targets = targets;
        this.atBoundary = atBoundary;
        this.showIntroHint = showIntroHint;
        hiddenEdges = regions.get(0).action == ReaderTapZones.Action.NONE;
        close.setOnClickListener(view -> performClick());
        setOnClickListener(view -> onClose.run());
        ViewCompat.replaceAccessibilityAction(this, AccessibilityActionCompat.ACTION_CLICK,
            getContext().getText(R.string.reader_close_tap_zone_preview), (view, arguments) -> performClick());
        setVisibility(VISIBLE);
        requestFocus();
        WindowInsetsCompat insets = ViewCompat.getRootWindowInsets(this);
        if (insets != null) setSafeInsets(insets.getInsetsIgnoringVisibility(WindowInsetsCompat.Type.systemBars()
            | WindowInsetsCompat.Type.displayCutout()));
        ViewCompat.requestApplyInsets(this);
        getViewTreeObserver().addOnPreDrawListener(redraw);
        if (ValueAnimator.areAnimatorsEnabled()) {
            setAlpha(0f);
            animate().alpha(1f).setDuration(160).start();
        }
    }

    public void close(@NonNull Runnable onClosed) {
        if (closing) return;
        closing = true;
        if (!ValueAnimator.areAnimatorsEnabled()) {
            onClosed.run();
            return;
        }
        animate().alpha(0f).setDuration(120).withEndAction(onClosed).start();
    }

    @SuppressLint("ClickableViewAccessibility") // The gesture detector calls performClick for confirmed taps.
    @Override
    public boolean onTouchEvent(@NonNull MotionEvent event) {
        pageTapDetector.onTouchEvent(event);
        return true;
    }

    @Override
    public boolean performClick() {
        return !closing && super.performClick();
    }

    private boolean isPageBackground(float x, float y) {
        if (contains(caption, x, y) || contains(close, x, y)) return false;
        for (Label label : labels) {
            if (x >= label.x && x < label.x + label.width && y >= label.y
                && y < label.y + label.text.getHeight() + dp(10)) return false;
        }
        for (Zone zone : zones) {
            if (zone.bounds.contains(x, y)) return true;
        }
        return false;
    }

    private boolean contains(View view, float x, float y) {
        if (view.getVisibility() != VISIBLE) return false;
        visible.set(0, 0, view.getWidth(), view.getHeight());
        offsetDescendantRectToMyCoords(view, visible);
        return visible.contains((int) x, (int) y);
    }

    @Override
    protected void onDetachedFromWindow() {
        closing = true;
        getViewTreeObserver().removeOnPreDrawListener(redraw);
        animate().cancel();
        super.onDetachedFromWindow();
    }

    private boolean updateChart() {
        List<Zone> nextZones = collectZones();
        boolean boundary = nextZones.isEmpty() && atBoundary.getAsBoolean();
        updateCloseHint(nextZones.isEmpty());
        int start = getPaddingLeft();
        int end = getWidth() - getPaddingRight();
        int top = getPaddingTop();
        int bottom = footer.getTop();
        if (chartReady && boundary == boundaryVisible && chartSpace.left == start && chartSpace.top == top
            && chartSpace.right == end && chartSpace.bottom == bottom
            && sameZones(nextZones)) return true;
        chartReady = true;
        boundaryVisible = boundary;
        chartSpace.set(start, top, end, bottom);
        zones = nextZones;
        Map<View, Map<ReaderTapZones.Action, Zone>> placements = new LinkedHashMap<>();
        for (Zone zone : zones) {
            if (zone.action == ReaderTapZones.Action.NONE) continue;
            Map<ReaderTapZones.Action, Zone> perView = placements.computeIfAbsent(zone.coordinateView,
                ignored -> new LinkedHashMap<>());
            Zone existing = perView.get(zone.action);
            if (existing == null || zone.bounds.height() > existing.bounds.height()) perView.put(zone.action, zone);
        }
        int centerLine = (top + bottom) / 2;
        List<Zone> marked = new ArrayList<>();
        List<Label> newLabels = new ArrayList<>();
        for (var perView : placements.values()) {
            for (Zone zone : perView.values()) {
                Label label = positionLabel(zone, getContext().getString(labelFor(zone.action)), centerLine, false);
                if (label == null) marked.add(zone);
                else newLabels.add(label);
            }
        }
        Map<ReaderTapZones.Action, String> markers = new LinkedHashMap<>();
        NumberFormat numbers = NumberFormat.getIntegerInstance(getResources().getConfiguration().getLocales().get(0));
        for (Zone zone : marked) {
            String number = markers.computeIfAbsent(zone.action, ignored -> numbers.format(markers.size() + 1));
            Label label = positionLabel(zone, number, centerLine, true);
            if (label != null) newLabels.add(label);
        }
        labels = newLabels;
        List<CharSequence> notes = new ArrayList<>();
        for (var entry : markers.entrySet()) {
            notes.add(TextUtils.concat(entry.getValue(), " ", getContext().getText(labelFor(entry.getKey()))));
        }
        boolean hasEndOptions = zones.stream().anyMatch(zone -> zone.opensEndOptions);
        if (boundary) notes.add(getContext().getText(R.string.reader_tap_zone_boundary));
        else if (hiddenEdges) notes.add(getContext().getText(R.string.reader_tap_zone_inactive_edges));
        else if (hasEndOptions) notes.add(getContext().getText(R.string.reader_tap_zone_end));
        String note = TextUtils.join("  ·  ", notes);
        if (!TextUtils.equals(caption.getText(), note)) caption.setText(note);
        int captionVisibility = notes.isEmpty() ? GONE : VISIBLE;
        if (caption.getVisibility() != captionVisibility) caption.setVisibility(captionVisibility);
        updateDescription(boundary, placements.size() > 1, hasEndOptions);
        invalidate();
        return true;
    }

    private void updateCloseHint(boolean noPage) {
        int visibility = showIntroHint || noPage ? VISIBLE : GONE;
        if (close.getVisibility() != visibility) close.setVisibility(visibility);
        if (visibility != VISIBLE) return;
        CharSequence text = getContext().getText(noPage ? R.string.reader_close_tap_zone_preview
            : R.string.reader_tap_zone_continue_hint);
        if (!TextUtils.equals(close.getText(), text)) close.setText(text);
    }

    private boolean sameZones(List<Zone> nextZones) {
        if (zones.size() != nextZones.size()) return false;
        for (int index = 0; index < zones.size(); index++) {
            Zone previous = zones.get(index);
            Zone next = nextZones.get(index);
            if (previous.coordinateView != next.coordinateView || previous.action != next.action
                || previous.opensEndOptions != next.opensEndOptions || !previous.bounds.equals(next.bounds)) return false;
        }
        return true;
    }

    private void updateDescription(boolean boundary, boolean multiplePages, boolean hasEndOptions) {
        Context context = getContext();
        String description;
        if (boundary) description = context.getString(R.string.reader_tap_zone_boundary);
        else if (regions.size() == 1) description = context.getString(labelFor(regions.get(0).action));
        else {
            description = context.getString(R.string.reader_tap_zone_positions,
                context.getString(labelFor(regions.get(0).action)), context.getString(labelFor(regions.get(1).action)),
                context.getString(labelFor(regions.get(2).action)));
            if (multiplePages) description = context.getString(R.string.reader_tap_zone_each_page, description);
            if (hasEndOptions) description += " " + context.getString(R.string.reader_tap_zone_end);
        }
        if (!TextUtils.equals(getContentDescription(), description)) setContentDescription(description);
    }

    private List<Zone> collectZones() {
        List<Zone> chart = new ArrayList<>();
        getLocationInWindow(location);
        int originX = location[0];
        int originY = location[1];
        for (Target target : targets.get()) {
            if (!target.hitView.getLocalVisibleRect(visible)) continue;
            target.hitView.getLocationInWindow(location);
            visible.offset(location[0] - originX, location[1] - originY);
            target.coordinateView.getLocationInWindow(location);
            int left = location[0] - originX;
            int width = target.coordinateView.getWidth();
            for (ReaderTapZones.Region region : regions) {
                RectF bounds = new RectF(left + width * region.start, visible.top,
                    left + width * region.end, visible.bottom);
                if (bounds.intersect(visible.left, visible.top, visible.right, visible.bottom)) {
                    chart.add(new Zone(bounds, target.coordinateView, region.action,
                        target.lastPage && region.action == ReaderTapZones.Action.NEXT));
                }
            }
        }
        return chart;
    }

    private Label positionLabel(Zone zone, String text, int centerLine, boolean marker) {
        RectF bounds = zone.bounds;
        int padding = dp(marker ? 5 : 6);
        float start = Math.max(bounds.left, getPaddingLeft() - dp(8));
        float end = Math.min(bounds.right, getWidth() - getPaddingRight() + dp(8));
        int available = (int) (end - start) - padding * 2 - dp(2);
        if (available <= 0) return null;
        int width = Math.min(available, Math.max(1, (int) Math.ceil(Layout.getDesiredWidth(text, labelPaint))));
        StaticLayout layout = StaticLayout.Builder.obtain(text, 0, text.length(), labelPaint, width)
            .setAlignment(Layout.Alignment.ALIGN_CENTER).setIncludePad(false).build();
        float height = layout.getHeight() + dp(10);
        float top = Math.max(bounds.top, getPaddingTop() + dp(6));
        float bottom = Math.min(bounds.bottom, footer.getTop() - dp(6));
        if (layout.getLineCount() > 2 || height > bottom - top) return null;
        float labelWidth = width + padding * 2;
        float x = (start + end - labelWidth) / 2f;
        float y = Math.max(top, Math.min(centerLine - height / 2f, bottom - height));
        return new Label(layout, x, y, labelWidth, marker);
    }

    private static int labelFor(ReaderTapZones.Action action) {
        switch (action) {
            case PREVIOUS: return R.string.prev_page;
            case CONTROLS: return R.string.reader_tap_zone_show_controls;
            case NEXT: return R.string.next_page;
            default: return R.string.reader_tap_action_none;
        }
    }

    @Override
    protected void onDraw(@NonNull Canvas canvas) {
        super.onDraw(canvas);
        canvas.drawColor(0x47000000);
        for (Zone zone : zones) {
            RectF bounds = zone.bounds;
            if (zone.action == ReaderTapZones.Action.PREVIOUS || zone.action == ReaderTapZones.Action.NEXT) {
                paint.setColor(zoneFill);
                canvas.drawRect(bounds, paint);
            }
            paint.setStrokeWidth(dp(2));
            paint.setColor(DIVIDER_SHADOW);
            canvas.drawLine(bounds.left, bounds.top, bounds.left, bounds.bottom, paint);
            canvas.drawLine(bounds.right, bounds.top, bounds.right, bounds.bottom, paint);
            paint.setStrokeWidth(dp(1));
            paint.setColor(DIVIDER);
            canvas.drawLine(bounds.left, bounds.top, bounds.left, bounds.bottom, paint);
            canvas.drawLine(bounds.right, bounds.top, bounds.right, bounds.bottom, paint);
        }
        drawHintScrim(canvas);
        for (Label label : labels) {
            float middle = label.x + label.width / 2f;
            paint.setColor(DIVIDER);
            if (label.marker) canvas.drawLine(middle, label.y - dp(5), middle, label.y, paint);
            paint.setColor(labelBackground);
            labelBounds.set(label.x, label.y, label.x + label.width, label.y + label.text.getHeight() + dp(10));
            canvas.drawRoundRect(labelBounds, dp(10), dp(10), paint);
            canvas.save();
            canvas.translate(middle - label.text.getWidth() / 2f, label.y + dp(5));
            label.text.draw(canvas);
            canvas.restore();
        }
    }

    private void drawHintScrim(Canvas canvas) {
        if (close.getVisibility() != VISIBLE || close.getHeight() == 0) return;
        int hintTop = footer.getTop() + close.getTop();
        float fadeTop = Math.max(0, hintTop - dp(36));
        float fadeHeight = (hintTop + close.getHeight() / 2f - fadeTop) / HINT_SCRIM_TEXT_POSITION;
        canvas.save();
        canvas.translate(0f, fadeTop);
        canvas.scale(1f, fadeHeight);
        canvas.drawRect(0f, 0f, getWidth(), (getHeight() - fadeTop) / fadeHeight, hintPaint);
        canvas.restore();
    }

    private GradientDrawable surface(int color) {
        GradientDrawable drawable = new GradientDrawable();
        drawable.setColor(color);
        drawable.setCornerRadius(dp(18));
        return drawable;
    }

    private int dp(float value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }
}
