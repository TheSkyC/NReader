// NReader modifications by TheSkyC (2026); see NOTICE.
package com.theskyc.nreader.components.reader;

import android.content.Context;
import android.graphics.Color;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.drawable.GradientDrawable;
import android.util.AttributeSet;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.graphics.Insets;

import com.theskyc.nreader.R;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** Renders a touch-through reader overlay without participating in image measurement. */
public final class ReaderStatusOverlayView extends FrameLayout {
    private static final int[] ITEMS = {
        ReaderStatusSettings.ITEM_TIME,
        ReaderStatusSettings.ITEM_BATTERY,
        ReaderStatusSettings.ITEM_PROGRESS
    };

    private final LinearLayout timeItem;
    private final LinearLayout batteryItem;
    private final LinearLayout progressItem;
    private final TextView timeText;
    private final ReaderBatteryIconView batteryIcon;
    private final TextView batteryText;
    private final TextView progressText;
    private final View[] itemViews;
    private final boolean[] targetVisible = new boolean[3];
    private Insets safeInsets = Insets.NONE;
    private Insets systemSafeInsets = Insets.NONE;
    private Insets cutoutInsets = Insets.NONE;
    private Insets waterfallInsets = Insets.NONE;
    private List<Rect> cutoutBounds = Collections.emptyList();
    private List<Rect> localCutoutBounds = Collections.emptyList();
    private Insets previewSystemInsets = Insets.NONE;
    private Insets previewCutoutInsets = Insets.NONE;
    private Insets previewWaterfallInsets = Insets.NONE;
    private List<Rect> previewCutoutBounds = Collections.emptyList();
    private int previewSourceWidth;
    private int previewSourceHeight;
    private ReaderStatusSettings settings;
    private CharSequence timeValue = "";
    private int batteryLevel = -1;
    private boolean charging;
    private int currentPage;
    private int totalPages;
    private boolean hostActive;
    private boolean controlsVisible = true;
    private boolean modalVisible;
    private boolean idleExpired;
    private boolean interactionActive;
    private boolean editorMode;
    private int selectedItem = ReaderStatusSettings.ITEM_TIME;
    private final float[][] editorPositions = new float[3][];
    private float downX;
    private float downY;
    private float itemDownX;
    private float itemDownY;
    @Nullable private PositionListener positionListener;

    public ReaderStatusOverlayView(Context context) {
        this(context, null);
    }

    public ReaderStatusOverlayView(Context context, @Nullable AttributeSet attrs) {
        super(context, attrs);
        setClipChildren(false);
        setClipToPadding(false);
        setClickable(false);
        setFocusable(false);
        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        settings = ReaderStatusSettings.load(context.getSharedPreferences("Settings", Context.MODE_PRIVATE));

        timeText = createText();
        timeItem = createItem(timeText);
        batteryIcon = new ReaderBatteryIconView(context);
        batteryIcon.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        batteryText = createText();
        batteryItem = new LinearLayout(context);
        batteryItem.setOrientation(LinearLayout.HORIZONTAL);
        batteryItem.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_YES);
        batteryItem.addView(batteryIcon, new LinearLayout.LayoutParams(dp(16), dp(16)));
        LinearLayout.LayoutParams batteryTextParams = new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        batteryTextParams.setMarginStart(dp(4));
        batteryItem.addView(batteryText, batteryTextParams);
        styleItem(batteryItem);
        progressText = createText();
        progressItem = createItem(progressText);
        itemViews = new View[]{timeItem, batteryItem, progressItem};

        for (int item : ITEMS) {
            View child = itemViews[item];
            child.setAlpha(1f);
            child.setVisibility(INVISIBLE);
            addView(child, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.TOP | Gravity.START));
            installEditorTouch(child, item);
        }
        refreshAppearance();
        refreshContent();
    }

    public void setSettings(@NonNull ReaderStatusSettings value) {
        settings = value;
        updateSafeInsets();
        refreshAppearance();
        refreshContent();
        updateVisibility(false);
        requestLayout();
    }

    public void setSafeInsets(@NonNull Insets value) {
        if (safeInsets.equals(value)) return;
        safeInsets = value;
        requestLayout();
    }

    void setWindowInsets(@NonNull Insets systemSafe, @NonNull Insets cutout, @NonNull Insets waterfall,
                         @NonNull List<Rect> bounds) {
        systemSafeInsets = systemSafe;
        cutoutInsets = cutout;
        waterfallInsets = waterfall;
        if (!cutoutBounds.equals(bounds)) {
            cutoutBounds = bounds;
            requestLayout();
        }
        updateSafeInsets();
    }

    private void updateSafeInsets() {
        setSafeInsets(settings.nearEdges
            ? (cutoutBounds.isEmpty() ? cutoutInsets : waterfallInsets) : systemSafeInsets);
    }

    public void setHostState(boolean active, boolean controls, boolean modal,
                             boolean expired, boolean interaction, boolean animate) {
        hostActive = active;
        controlsVisible = controls;
        modalVisible = modal;
        idleExpired = expired;
        interactionActive = interaction;
        updateVisibility(animate);
    }

    public void setTimeValue(@NonNull CharSequence value) {
        timeValue = value;
        refreshContent();
        updateVisibility(false);
    }

    public void setBatteryValue(int level, boolean isCharging) {
        batteryLevel = level < 0 || level > 100 ? -1 : level;
        charging = isCharging;
        refreshContent();
        updateVisibility(false);
    }

    public void setProgressValue(int page, int total) {
        currentPage = page;
        totalPages = total;
        refreshContent();
        updateVisibility(false);
    }

    public void setEditorMode(boolean enabled, @Nullable PositionListener listener) {
        if (!enabled || !editorMode) {
            for (int item : ITEMS) editorPositions[item] = null;
        }
        editorMode = enabled;
        positionListener = listener;
        selectedItem = ReaderStatusSettings.ITEM_TIME;
        for (View item : itemViews) {
            item.setClickable(enabled);
            item.setFocusable(enabled);
        }
        refreshContent();
        updateVisibility(false);
    }

    public void setSelectedItem(int item) {
        if (item < ReaderStatusSettings.ITEM_TIME || item > ReaderStatusSettings.ITEM_PROGRESS) return;
        selectedItem = item;
        for (int index : ITEMS) {
            itemViews[index].setSelected(index == item);
            itemViews[index].setElevation(index == item ? dp(2) : 0f);
        }
    }

    public void setPosition(int item, float x, float y) {
        if (item < ReaderStatusSettings.ITEM_TIME || item > ReaderStatusSettings.ITEM_PROGRESS) return;
        ReaderStatusSettings.Position position = ReaderStatusSettings.Position.custom(x, y);
        editorPositions[item] = new float[]{position.x, position.y};
        View child = itemViews[item];
        float[] coordinates = normalizedCoordinates(position, child);
        layoutItemAt(child, coordinates[0], coordinates[1]);
    }

    public void clearEditorPosition(int item) {
        if (item < ReaderStatusSettings.ITEM_TIME || item > ReaderStatusSettings.ITEM_PROGRESS) return;
        editorPositions[item] = null;
        requestLayout();
    }

    @NonNull
    public float[] normalizedPositionFor(int item) {
        if (item < ReaderStatusSettings.ITEM_TIME || item > ReaderStatusSettings.ITEM_PROGRESS)
            throw new IllegalArgumentException("Unknown reader status item");
        return normalizedPosition(itemViews[item]);
    }

    public void copyPreviewStateTo(@NonNull ReaderStatusOverlayView target,
                                   @Nullable PositionListener listener) {
        target.setSettings(settings);
        target.previewSystemInsets = systemSafeInsets;
        target.previewCutoutInsets = cutoutInsets;
        target.previewWaterfallInsets = waterfallInsets;
        target.previewCutoutBounds = cutoutBoundsInOverlay();
        target.previewSourceWidth = getWidth();
        target.previewSourceHeight = getHeight();
        target.updatePreviewInsets(target.getWidth(), target.getHeight());
        target.setTimeValue(timeValue.length() == 0
            ? android.text.format.DateFormat.getTimeFormat(getContext()).format(new java.util.Date())
            : timeValue);
        target.setBatteryValue(batteryLevel < 0 ? 76 : batteryLevel, batteryLevel >= 0 && charging);
        boolean validProgress = currentPage > 0 && totalPages > 0 && currentPage <= totalPages;
        target.setProgressValue(validProgress ? currentPage : 12, validProgress ? totalPages : 48);
        target.setEditorMode(true, listener);
    }

    private static Insets scaleInsets(Insets insets, float scaleX, float scaleY) {
        return Insets.of(Math.round(insets.left * scaleX), Math.round(insets.top * scaleY),
            Math.round(insets.right * scaleX), Math.round(insets.bottom * scaleY));
    }

    private void updatePreviewInsets(int width, int height) {
        if (previewSourceWidth <= 0 || previewSourceHeight <= 0 || width <= 0 || height <= 0) return;
        float scaleX = (float) width / previewSourceWidth;
        float scaleY = (float) height / previewSourceHeight;
        List<Rect> bounds = new ArrayList<>(previewCutoutBounds.size());
        for (Rect cutout : previewCutoutBounds) {
            bounds.add(new Rect((int) Math.floor(cutout.left * scaleX), (int) Math.floor(cutout.top * scaleY),
                (int) Math.ceil(cutout.right * scaleX), (int) Math.ceil(cutout.bottom * scaleY)));
        }
        setWindowInsets(scaleInsets(previewSystemInsets, scaleX, scaleY),
            scaleInsets(previewCutoutInsets, scaleX, scaleY),
            scaleInsets(previewWaterfallInsets, scaleX, scaleY), bounds);
    }

    private List<Rect> cutoutBoundsInOverlay() {
        if (cutoutBounds.isEmpty() || previewSourceWidth > 0) return cutoutBounds;
        int[] location = new int[2];
        getLocationInWindow(location);
        List<Rect> bounds = new ArrayList<>(cutoutBounds.size());
        for (Rect cutout : cutoutBounds) {
            Rect local = new Rect(cutout);
            local.offset(-location[0], -location[1]);
            bounds.add(local);
        }
        return bounds;
    }

    @Override
    protected void onSizeChanged(int width, int height, int oldWidth, int oldHeight) {
        super.onSizeChanged(width, height, oldWidth, oldHeight);
        updatePreviewInsets(width, height);
    }

    public boolean hasOverlappingItems() {
        for (int left = 0; left < itemViews.length; left++) {
            if (itemViews[left].getVisibility() != VISIBLE) continue;
            RectF leftBounds = boundsOf(itemViews[left]);
            for (int right = left + 1; right < itemViews.length; right++) {
                if (itemViews[right].getVisibility() == VISIBLE
                    && RectF.intersects(leftBounds, boundsOf(itemViews[right]))) return true;
            }
        }
        return false;
    }

    @Nullable
    public RectF boundsForItem(int item) {
        if (item < ReaderStatusSettings.ITEM_TIME || item > ReaderStatusSettings.ITEM_PROGRESS) return null;
        return boundsOf(itemViews[item]);
    }

    @Override
    protected void onLayout(boolean changed, int left, int top, int right, int bottom) {
        super.onLayout(changed, left, top, right, bottom);
        layoutItems();
    }

    private void layoutItems() {
        localCutoutBounds = settings.nearEdges ? cutoutBoundsInOverlay() : Collections.emptyList();
        int edge = dp(10);
        int safeLeft = safeInsets.left + edge;
        int safeTop = safeInsets.top + edge;
        int safeRight = Math.max(safeLeft, getWidth() - safeInsets.right - edge);
        int safeBottom = Math.max(safeTop, getHeight() - safeInsets.bottom - edge);
        int availableWidth = Math.max(0, safeRight - safeLeft);
        for (View item : itemViews) {
            int preferredWidth = item == batteryItem && hasIconOnlyBatteryBackground()
                ? batteryItem.getMinimumHeight() : dp(28);
            int minimumWidth = Math.min(preferredWidth, availableWidth);
            if (item instanceof LinearLayout && item.getMinimumWidth() != minimumWidth) {
                item.setMinimumWidth(minimumWidth);
            }
            if (item instanceof TextView) setMaxWidthIfChanged((TextView) item, availableWidth);
            if (item == timeItem) setMaxWidthIfChanged(timeText, availableWidth);
            if (item == batteryItem) setMaxWidthIfChanged(batteryText, Math.max(0, availableWidth - dp(24)));
            if (item == progressItem) setMaxWidthIfChanged(progressText, availableWidth);
        }
        measureChildForLayout(timeItem, availableWidth);
        measureChildForLayout(batteryItem, availableWidth);
        measureChildForLayout(progressItem, availableWidth);

        int batteryDefaultX = safeRight - batteryItem.getMeasuredWidth();
        int timeDefaultX = batteryDefaultX - dp(6) - timeItem.getMeasuredWidth();
        int timeDefaultY = safeTop;
        int batteryDefaultY = safeTop;
        boolean stacked = timeItem.getMeasuredWidth() + batteryItem.getMeasuredWidth() + dp(6) > availableWidth;
        if (stacked) {
            timeDefaultX = safeRight - timeItem.getMeasuredWidth();
            batteryDefaultX = safeRight - batteryItem.getMeasuredWidth();
            batteryDefaultY += timeItem.getMeasuredHeight() + dp(4);
            int maxY = Math.max(safeTop, safeBottom - batteryItem.getMeasuredHeight());
            batteryDefaultY = Math.min(batteryDefaultY, maxY);
        }
        if (stacked && !localCutoutBounds.isEmpty()
            && !positionFor(ReaderStatusSettings.ITEM_TIME).custom
            && !positionFor(ReaderStatusSettings.ITEM_BATTERY).custom) {
            int left = Math.min(timeDefaultX, batteryDefaultX);
            int height = batteryDefaultY - safeTop + batteryItem.getMeasuredHeight();
            float[] position = positionOutsideCutouts(left, safeTop, safeRight - left, height);
            timeItem.setX(position[0] + timeDefaultX - left);
            timeItem.setY(position[1]);
            batteryItem.setX(position[0] + batteryDefaultX - left);
            batteryItem.setY(position[1] + batteryDefaultY - safeTop);
        } else {
            placeItem(ReaderStatusSettings.ITEM_TIME, timeDefaultX, timeDefaultY, safeLeft, safeTop,
                safeRight, safeBottom);
            placeItem(ReaderStatusSettings.ITEM_BATTERY, batteryDefaultX, batteryDefaultY, safeLeft, safeTop,
                safeRight, safeBottom);
        }
        placeItem(ReaderStatusSettings.ITEM_PROGRESS,
            safeRight - progressItem.getMeasuredWidth(),
            safeBottom - progressItem.getMeasuredHeight(), safeLeft, safeTop, safeRight, safeBottom);
    }

    private void setMaxWidthIfChanged(TextView text, int width) {
        if (text.getMaxWidth() != width) text.setMaxWidth(width);
    }

    private void measureChildForLayout(View child, int availableWidth) {
        int width = MeasureSpec.makeMeasureSpec(availableWidth, MeasureSpec.AT_MOST);
        int height = MeasureSpec.makeMeasureSpec(Math.max(0, getHeight()), MeasureSpec.AT_MOST);
        child.measure(width, height);
    }

    private ReaderStatusSettings.Position positionFor(int item) {
        if (editorMode && editorPositions[item] != null) {
            return ReaderStatusSettings.Position.custom(editorPositions[item][0], editorPositions[item][1]);
        }
        return settings.positionFor(item);
    }

    private void placeItem(int item, int defaultX, int defaultY, int minX, int minY, int maxX, int maxY) {
        ReaderStatusSettings.Position position = positionFor(item);
        if (position.custom) {
            float[] coordinates = normalizedCoordinates(position, itemViews[item]);
            layoutItemAt(itemViews[item], coordinates[0], coordinates[1]);
            return;
        }
        int width = itemViews[item].getMeasuredWidth();
        int height = itemViews[item].getMeasuredHeight();
        layoutItemAt(itemViews[item], clamp(defaultX, minX, Math.max(minX, maxX - width)),
            clamp(defaultY, minY, Math.max(minY, maxY - height)));
    }

    private void layoutItemAt(View child, float x, float y) {
        float[] position = positionOutsideCutouts(x, y, child.getMeasuredWidth(), child.getMeasuredHeight());
        child.setX(position[0]);
        child.setY(position[1]);
    }

    private float[] positionOutsideCutouts(float x, float y, int width, int height) {
        if (clearsCutouts(x, y, width, height)) return new float[]{x, y};
        int edge = dp(10);
        float[] best = {x, y};
        float distance = Float.POSITIVE_INFINITY;
        // Preserve horizontal alignment of the default time and battery row when possible.
        for (Rect cutout : localCutoutBounds) {
            for (int candidate : new int[]{cutout.top - height, cutout.bottom}) {
                float movement = Math.abs(candidate - y);
                if (movement < distance && candidate >= safeInsets.top + edge
                    && candidate + height <= getHeight() - safeInsets.bottom - edge
                    && clearsCutouts(x, candidate, width, height)) {
                    best[1] = candidate;
                    distance = movement;
                }
            }
        }
        if (distance < Float.POSITIVE_INFINITY) return best;
        for (Rect cutout : localCutoutBounds) {
            for (int candidate : new int[]{cutout.left - width, cutout.right}) {
                float movement = Math.abs(candidate - x);
                if (movement < distance && candidate >= safeInsets.left + edge
                    && candidate + width <= getWidth() - safeInsets.right - edge
                    && clearsCutouts(candidate, y, width, height)) {
                    best[0] = candidate;
                    distance = movement;
                }
            }
        }
        if (distance < Float.POSITIVE_INFINITY) return best;
        int minX = cutoutInsets.left + edge;
        int minY = cutoutInsets.top + edge;
        int maxX = Math.max(minX, getWidth() - cutoutInsets.right - edge - width);
        int maxY = Math.max(minY, getHeight() - cutoutInsets.bottom - edge - height);
        return new float[]{Math.max(minX, Math.min(maxX, x)), Math.max(minY, Math.min(maxY, y))};
    }

    private boolean clearsCutouts(float x, float y, int width, int height) {
        for (Rect cutout : localCutoutBounds) {
            if (x < cutout.right && x + width > cutout.left
                && y < cutout.bottom && y + height > cutout.top) return false;
        }
        return true;
    }

    private float[] normalizedCoordinates(@NonNull ReaderStatusSettings.Position position, View child) {
        int edge = dp(10);
        int minX = safeInsets.left + edge;
        int minY = safeInsets.top + edge;
        int maxX = Math.max(minX, getWidth() - safeInsets.right - edge - child.getMeasuredWidth());
        int maxY = Math.max(minY, getHeight() - safeInsets.bottom - edge - child.getMeasuredHeight());
        return new float[]{minX + (maxX - minX) * position.x, minY + (maxY - minY) * position.y};
    }

    private void refreshAppearance() {
        timeText.setTextSize(TypedValue.COMPLEX_UNIT_SP, settings.textSizeSp);
        batteryText.setTextSize(TypedValue.COMPLEX_UNIT_SP, settings.textSizeSp);
        progressText.setTextSize(TypedValue.COMPLEX_UNIT_SP, settings.textSizeSp);
        int iconSize = dp(Math.max(14, Math.min(24, Math.round(settings.textSizeSp + 4))));
        ViewGroup.LayoutParams iconParams = batteryIcon.getLayoutParams();
        if (iconParams != null) {
            iconParams.width = iconSize;
            iconParams.height = iconSize;
            batteryIcon.setLayoutParams(iconParams);
        }
        int paddingHorizontal = dp(settings.style == ReaderStatusSettings.STYLE_BACKED ? 5 : 1);
        int paddingVertical = dp(settings.style == ReaderStatusSettings.STYLE_BACKED ? 3 : 1);
        int itemHeight = Math.max(timeText.getLineHeight(), iconSize) + 2 * paddingVertical;
        boolean squareBattery = hasIconOnlyBatteryBackground();
        batteryItem.setGravity(squareBattery ? Gravity.CENTER : Gravity.CENTER_VERTICAL);
        batteryItem.setMinimumWidth(squareBattery ? itemHeight : dp(28));
        for (View child : itemViews) {
            int sidePadding = child == batteryItem && squareBattery ? paddingVertical : paddingHorizontal;
            child.setPadding(sidePadding, paddingVertical, sidePadding, paddingVertical);
            child.setMinimumHeight(itemHeight);
            if (settings.style == ReaderStatusSettings.STYLE_BACKED) {
                GradientDrawable background = new GradientDrawable();
                background.setColor(Color.argb(settings.backgroundOpacity * 255 / 100, 0, 0, 0));
                background.setCornerRadius(dp(6));
                child.setBackground(background);
                setTextShadow(false);
            } else {
                child.setBackground(null);
                setTextShadow(true);
            }
        }
        requestLayout();
    }

    private boolean hasIconOnlyBatteryBackground() {
        return settings.style == ReaderStatusSettings.STYLE_BACKED
            && settings.batteryFormat == ReaderStatusSettings.BATTERY_ICON_ONLY;
    }

    private void setTextShadow(boolean enabled) {
        float radius = enabled ? dp(2) : 0f;
        for (TextView text : new TextView[]{timeText, batteryText, progressText})
            text.setShadowLayer(radius, 0f, dp(1), Color.BLACK);
    }

    private void refreshContent() {
        timeText.setText(timeValue);
        timeText.setContentDescription(getContext().getString(R.string.reader_status_time_description, timeValue));
        boolean showBatteryIcon = batteryLevel >= 0 && settings.batteryFormat != ReaderStatusSettings.BATTERY_PERCENT_ONLY;
        boolean showBatteryPercent = batteryLevel >= 0
            && settings.batteryFormat != ReaderStatusSettings.BATTERY_ICON_ONLY;
        batteryIcon.setVisibility(showBatteryIcon ? VISIBLE : GONE);
        if (showBatteryIcon) {
            batteryIcon.setBatteryValue(batteryLevel, charging);
        }
        batteryText.setVisibility(showBatteryPercent ? VISIBLE : GONE);
        batteryText.setText(getContext().getString(R.string.percentage_format, Math.max(0, batteryLevel)));
        String batteryDescription = batteryLevel < 0 ? "" : getContext().getString(
            charging ? R.string.reader_status_battery_charging_description
                : R.string.reader_status_battery_description, batteryLevel);
        batteryItem.setContentDescription(batteryDescription);
        batteryItem.setImportantForAccessibility(showBatteryPercent
            ? IMPORTANT_FOR_ACCESSIBILITY_NO : IMPORTANT_FOR_ACCESSIBILITY_YES);
        if (batteryLevel < 0) batteryItem.setContentDescription(null);

        boolean validProgress = currentPage > 0 && totalPages > 0 && currentPage <= totalPages;
        if (validProgress && settings.progressFormat == ReaderStatusSettings.PROGRESS_PERCENT) {
            int percent = (int) ((long) currentPage * 100 / totalPages);
            progressText.setText(getContext().getString(R.string.percentage_format, percent));
            progressText.setContentDescription(getContext().getString(
                R.string.reader_status_progress_percent_description, percent));
        } else if (validProgress) {
            progressText.setText(getContext().getString(R.string.page_format, currentPage, totalPages));
            progressText.setContentDescription(getContext().getString(
                R.string.reader_status_progress_count_description, currentPage, totalPages));
        } else {
            progressText.setText("");
            progressText.setContentDescription(null);
        }
    }

    private void updateVisibility(boolean animate) {
        boolean hostAllows = editorMode || (settings.enabled && hostActive && !controlsVisible && !modalVisible);
        for (int item : ITEMS) {
            boolean valueValid = item == ReaderStatusSettings.ITEM_TIME ? timeValue.length() > 0
                : item == ReaderStatusSettings.ITEM_BATTERY ? batteryLevel >= 0
                : currentPage > 0 && totalPages > 0 && currentPage <= totalPages;
            boolean hideForIdle = !editorMode && idleExpired && !interactionActive
                && settings.visibilityFor(item) == ReaderStatusSettings.VISIBILITY_IDLE;
            boolean visible = editorMode || (hostAllows && settings.itemEnabled(item) && valueValid && !hideForIdle);
            setItemVisible(itemViews[item], item, visible, animate);
        }
        if (editorMode) setSelectedItem(selectedItem);
    }

    private void setItemVisible(View view, int item, boolean visible, boolean animate) {
        if (targetVisible[item] == visible && (view.getVisibility() == VISIBLE) == visible) return;
        targetVisible[item] = visible;
        view.animate().setListener(null).cancel();
        if (!visible) {
            if (!animate || !shouldAnimate()) {
                view.setAlpha(1f);
                view.setVisibility(INVISIBLE);
                return;
            }
            view.animate().alpha(0f).setDuration(150).withEndAction(() -> {
                if (!targetVisible[item]) view.setVisibility(INVISIBLE);
            }).start();
        } else {
            view.setVisibility(VISIBLE);
            if (!animate || !shouldAnimate()) {
                view.setAlpha(1f);
                requestLayout();
                return;
            }
            view.setAlpha(0f);
            view.animate().alpha(1f).setDuration(150).start();
            requestLayout();
        }
    }

    private void installEditorTouch(View itemView, int item) {
        itemView.setOnClickListener(view -> {
            if (positionListener != null) positionListener.onSelected(item);
        });
        itemView.setClickable(false);
        itemView.setFocusable(false);
        itemView.setOnTouchListener((view, event) -> {
            if (!editorMode) return false;
            switch (event.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    selectedItem = item;
                    setSelectedItem(item);
                    if (positionListener != null) positionListener.onSelected(item);
                    downX = event.getRawX();
                    downY = event.getRawY();
                    itemDownX = view.getX();
                    itemDownY = view.getY();
                    return true;
                case MotionEvent.ACTION_MOVE:
                    float proposedX = itemDownX + event.getRawX() - downX;
                    float proposedY = itemDownY + event.getRawY() - downY;
                    float[] position = clampViewPosition(view, proposedX, proposedY);
                    view.setX(position[0]);
                    view.setY(position[1]);
                    float[] normalized = normalizedPosition(view);
                    editorPositions[item] = normalized;
                    if (positionListener != null)
                        positionListener.onMoved(item, normalized[0], normalized[1]);
                    return true;
                case MotionEvent.ACTION_UP:
                    view.performClick();
                    return true;
                case MotionEvent.ACTION_CANCEL:
                    return true;
                default:
                    return true;
            }
        });
    }

    private float[] clampViewPosition(View child, float x, float y) {
        int edge = dp(10);
        float minX = safeInsets.left + edge;
        float minY = safeInsets.top + edge;
        float maxX = Math.max(minX, getWidth() - safeInsets.right - edge - child.getWidth());
        float maxY = Math.max(minY, getHeight() - safeInsets.bottom - edge - child.getHeight());
        return positionOutsideCutouts(Math.max(minX, Math.min(maxX, x)), Math.max(minY, Math.min(maxY, y)),
            child.getWidth(), child.getHeight());
    }

    private float[] normalizedPosition(View child) {
        int edge = dp(10);
        float minX = safeInsets.left + edge;
        float minY = safeInsets.top + edge;
        float maxX = Math.max(minX, getWidth() - safeInsets.right - edge - child.getWidth());
        float maxY = Math.max(minY, getHeight() - safeInsets.bottom - edge - child.getHeight());
        return new float[]{maxX == minX ? 1f : (child.getX() - minX) / (maxX - minX),
            maxY == minY ? 1f : (child.getY() - minY) / (maxY - minY)};
    }

    private RectF boundsOf(View view) {
        return new RectF(view.getX(), view.getY(), view.getX() + view.getWidth(), view.getY() + view.getHeight());
    }

    private TextView createText() {
        TextView text = new TextView(getContext());
        text.setTextColor(Color.WHITE);
        text.setTextSize(TypedValue.COMPLEX_UNIT_SP, ReaderStatusSettings.DEFAULT_TEXT_SIZE_SP);
        text.setMaxLines(1);
        text.setEllipsize(android.text.TextUtils.TruncateAt.END);
        text.setIncludeFontPadding(false);
        text.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_YES);
        text.setAccessibilityLiveRegion(ACCESSIBILITY_LIVE_REGION_NONE);
        text.setClickable(false);
        text.setFocusable(false);
        return text;
    }

    private LinearLayout createItem(View child) {
        LinearLayout item = new LinearLayout(getContext());
        item.setGravity(Gravity.CENTER_VERTICAL);
        item.setOrientation(LinearLayout.HORIZONTAL);
        item.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        item.addView(child, new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        styleItem(item);
        return item;
    }

    private void styleItem(View item) {
        item.setClickable(false);
        item.setLongClickable(false);
        item.setFocusable(false);
    }

    private int dp(float value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }

    private static int clamp(int value, int minimum, int maximum) {
        return Math.max(minimum, Math.min(maximum, value));
    }

    private static boolean shouldAnimate() {
        return android.animation.ValueAnimator.areAnimatorsEnabled();
    }

    public interface PositionListener {
        void onSelected(int item);
        void onMoved(int item, float x, float y);
    }
}
