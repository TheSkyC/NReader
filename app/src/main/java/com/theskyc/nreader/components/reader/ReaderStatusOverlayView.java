// NReader modifications by TheSkyC (2026); see NOTICE.
package com.theskyc.nreader.components.reader;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.DashPathEffect;
import android.graphics.Paint;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.drawable.GradientDrawable;
import android.util.AttributeSet;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewConfiguration;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.graphics.Insets;

import com.google.android.material.color.MaterialColors;
import com.theskyc.nreader.R;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** Renders a touch-through reader overlay without participating in image measurement. */
public final class ReaderStatusOverlayView extends FrameLayout {
    private static final int STATUS_ROW_GAP_DP = 6;
    private static final int SNAP_DISTANCE_DP = 8;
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
    private float appearanceScale = 1f;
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
    private final ReaderStatusSettings.Position[] editorPositions = new ReaderStatusSettings.Position[3];
    private final Paint editorPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF editorBounds = new RectF();
    private final DashPathEffect hiddenOutline;
    private final int selectionColor;
    private final int selectionHalo;
    private final int conflictColor;
    private final int touchSlop;
    private float verticalGuide = Float.NaN;
    private float horizontalGuide = Float.NaN;
    private int draggedItem = -1;
    private int dragPointer = MotionEvent.INVALID_POINTER_ID;
    private boolean dragging;
    @Nullable private ReaderStatusSettings.Position positionBeforeDrag;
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
        selectionColor = MaterialColors.getColor(context, androidx.appcompat.R.attr.colorPrimary, Color.BLUE);
        selectionHalo = MaterialColors.getColor(context, com.google.android.material.R.attr.colorSurface, Color.WHITE);
        conflictColor = MaterialColors.getColor(context, androidx.appcompat.R.attr.colorError, 0xffb3261e);
        hiddenOutline = new DashPathEffect(new float[]{dp(4), dp(3)}, 0);
        touchSlop = ViewConfiguration.get(context).getScaledTouchSlop();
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
            int capturedItem = item;
            child.setOnClickListener(view -> {
                if (editorMode) selectFromPreview(capturedItem);
            });
            child.setClickable(false);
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
        setSelectedItem(selectedItem);
        if (!editorMode) updateVisibility(false);
    }

    public void setSelectedItem(int item) {
        if (item < ReaderStatusSettings.ITEM_TIME || item > ReaderStatusSettings.ITEM_PROGRESS) return;
        selectedItem = item;
        for (int index : ITEMS) {
            itemViews[index].setSelected(index == item);
            itemViews[index].setElevation(index == item ? dp(2) : 0f);
            itemViews[index].setAlpha(editorMode && !isEnabledInReader(index) ? 0.56f : 1f);
        }
        if (editorMode) updateVisibility(false);
        invalidate();
    }

    public void setPosition(int item, float x, float y) {
        if (item < ReaderStatusSettings.ITEM_TIME || item > ReaderStatusSettings.ITEM_PROGRESS) return;
        ReaderStatusSettings.Position position = ReaderStatusSettings.Position.custom(x, y);
        editorPositions[item] = position;
        View child = itemViews[item];
        float[] coordinates = normalizedCoordinates(position, child);
        layoutItemAt(child, coordinates[0], coordinates[1]);
        invalidate();
    }

    public void clearEditorPosition(int item) {
        if (item < ReaderStatusSettings.ITEM_TIME || item > ReaderStatusSettings.ITEM_PROGRESS) return;
        editorPositions[item] = ReaderStatusSettings.Position.defaultPosition();
        if (isLaidOut()) layoutItems();
        invalidate();
    }

    @NonNull
    ReaderStatusSettings.Position editorPositionFor(int item) {
        return positionFor(item);
    }

    boolean isEnabledInReader(int item) {
        return settings.enabled && settings.itemEnabled(item);
    }

    boolean isEditingWithTouch() {
        return draggedItem >= 0;
    }

    boolean hasReservedPlacementArea() {
        return !safeInsets.equals(Insets.NONE) || !localCutoutBounds.isEmpty();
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
        copyPreviewGeometryTo(target);
        target.setTimeValue(timeValue.length() == 0
            ? android.text.format.DateFormat.getTimeFormat(getContext()).format(new java.util.Date())
            : timeValue);
        target.setBatteryValue(batteryLevel < 0 ? 76 : batteryLevel, batteryLevel >= 0 && charging);
        boolean validProgress = currentPage > 0 && totalPages > 0 && currentPage <= totalPages;
        target.setProgressValue(validProgress ? currentPage : 12, validProgress ? totalPages : 48);
        target.setEditorMode(true, listener);
    }

    void copyPreviewGeometryTo(@NonNull ReaderStatusOverlayView target) {
        target.previewSystemInsets = systemSafeInsets;
        target.previewCutoutInsets = cutoutInsets;
        target.previewWaterfallInsets = waterfallInsets;
        target.previewCutoutBounds = cutoutBoundsInOverlay();
        target.previewSourceWidth = getWidth();
        target.previewSourceHeight = getHeight();
        target.updatePreviewInsets(target.getWidth(), target.getHeight());
    }

    void setPreviewAppearanceScale(float scale) {
        if (appearanceScale == scale) return;
        appearanceScale = scale;
        refreshAppearance();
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
        return overlappingItems() != null;
    }

    @Nullable
    int[] overlappingItems() {
        int other = overlappingItemFor(selectedItem);
        if (other >= 0) return new int[]{selectedItem, other};
        for (int item : ITEMS) {
            other = overlappingItemFor(item);
            if (other >= 0) return new int[]{item, other};
        }
        return null;
    }

    private int overlappingItemFor(int item) {
        return overlappingItemFor(item, false);
    }

    private int overlappingItemFor(int item, boolean includeHidden) {
        if (!includeHidden && !participatesInOverlap(item)) return -1;
        RectF itemBounds = boundsOf(itemViews[item]);
        for (int other : ITEMS) {
            if (other != item && (includeHidden || participatesInOverlap(other))
                && RectF.intersects(itemBounds, boundsOf(itemViews[other]))) return other;
        }
        return -1;
    }

    private boolean participatesInOverlap(int item) {
        return itemViews[item].getVisibility() == VISIBLE && (!editorMode || isEnabledInReader(item));
    }

    @Nullable
    ReaderStatusSettings.Position freePositionFor(int item) {
        return freePositionFor(item, false);
    }

    @Nullable
    private ReaderStatusSettings.Position freePositionFor(int item, boolean includeHidden) {
        View moving = itemViews[item];
        RectF original = boundsOf(moving);
        if (original.isEmpty()) return null;
        float gap = dp(8);
        ArrayList<Float> candidatesX = new ArrayList<>();
        ArrayList<Float> candidatesY = new ArrayList<>();
        candidatesX.add(original.left);
        candidatesY.add(original.top);
        int edge = edgeMargin();
        candidatesX.add((float) (safeInsets.left + edge));
        candidatesX.add((float) (getWidth() - safeInsets.right - edge - moving.getWidth()));
        candidatesY.add((float) (safeInsets.top + edge));
        candidatesY.add((float) (getHeight() - safeInsets.bottom - edge - moving.getHeight()));
        for (int other : ITEMS) {
            if (other == item || (!includeHidden && !participatesInOverlap(other))) continue;
            RectF obstacle = boundsOf(itemViews[other]);
            candidatesX.add(obstacle.left - gap - moving.getWidth());
            candidatesX.add(obstacle.right + gap);
            candidatesY.add(obstacle.top - gap - moving.getHeight());
            candidatesY.add(obstacle.bottom + gap);
        }
        for (Rect cutout : localCutoutBounds) {
            candidatesX.add((float) (cutout.left - moving.getWidth()));
            candidatesX.add((float) cutout.right);
            candidatesY.add((float) (cutout.top - moving.getHeight()));
            candidatesY.add((float) cutout.bottom);
        }
        ReaderStatusSettings.Position closest = null;
        double best = Double.POSITIVE_INFINITY;
        RectF candidate = new RectF();
        for (float y : candidatesY) {
            for (float x : candidatesX) {
                float[] point = clampViewPosition(moving, x, y);
                candidate.set(point[0], point[1], point[0] + moving.getWidth(), point[1] + moving.getHeight());
                if (!clearsCutouts(candidate.left, candidate.top, moving.getWidth(), moving.getHeight())
                    || intersectsAnotherItem(item, candidate, includeHidden)) continue;
                float dx = candidate.left - original.left;
                float dy = candidate.top - original.top;
                double distance = Math.hypot(dx, dy * 2);
                if ((candidate.centerX() < getWidth() / 2f) != (original.centerX() < getWidth() / 2f))
                    distance += getWidth();
                if ((candidate.centerY() < getHeight() / 2f) != (original.centerY() < getHeight() / 2f))
                    distance += getHeight();
                if (distance < best) {
                    best = distance;
                    float[] normalized = normalizedPosition(moving, point[0], point[1]);
                    closest = ReaderStatusSettings.Position.custom(normalized[0], normalized[1]);
                }
            }
        }
        return closest;
    }

    private boolean intersectsAnotherItem(int item, RectF candidate, boolean includeHidden) {
        for (int other : ITEMS) {
            if (other != item && (includeHidden || participatesInOverlap(other))
                && RectF.intersects(candidate, boundsOf(itemViews[other]))) return true;
        }
        return false;
    }

    void arrangeOnEdge(boolean bottom) {
        float edge = bottom ? 1f : 0f;
        setPosition(ReaderStatusSettings.ITEM_TIME, 0f, edge);
        setPosition(ReaderStatusSettings.ITEM_BATTERY, 1f, edge);
        setPosition(ReaderStatusSettings.ITEM_PROGRESS, 0.5f, edge);
        for (int item = ReaderStatusSettings.ITEM_PROGRESS; item >= ReaderStatusSettings.ITEM_TIME; item--) {
            if (overlappingItemFor(item, true) < 0) continue;
            ReaderStatusSettings.Position free = freePositionFor(item, true);
            if (free != null) setPosition(item, free.x, free.y);
        }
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
        int edge = edgeMargin();
        int safeLeft = safeInsets.left + edge;
        int safeTop = safeInsets.top + edge;
        int safeRight = Math.max(safeLeft, getWidth() - safeInsets.right - edge);
        int safeBottom = Math.max(safeTop, getHeight() - safeInsets.bottom - edge);
        int availableWidth = Math.max(0, safeRight - safeLeft);
        for (View item : itemViews) {
            int preferredWidth = item == batteryItem && hasIconOnlyBatteryBackground()
                ? batteryItem.getMinimumHeight() : appearanceDp(28);
            int minimumWidth = Math.min(preferredWidth, availableWidth);
            if (item instanceof LinearLayout && item.getMinimumWidth() != minimumWidth) {
                item.setMinimumWidth(minimumWidth);
            }
            if (item instanceof TextView) setMaxWidthIfChanged((TextView) item, availableWidth);
            if (item == timeItem) setMaxWidthIfChanged(timeText, availableWidth);
            if (item == batteryItem) setMaxWidthIfChanged(batteryText, Math.max(0, availableWidth - appearanceDp(24)));
            if (item == progressItem) setMaxWidthIfChanged(progressText, availableWidth);
        }
        measureChildForLayout(timeItem, availableWidth);
        measureChildForLayout(batteryItem, availableWidth);
        measureChildForLayout(progressItem, availableWidth);

        int batteryDefaultX = safeRight - batteryItem.getMeasuredWidth();
        int rowGap = dp(STATUS_ROW_GAP_DP);
        int timeDefaultX = batteryDefaultX - rowGap - timeItem.getMeasuredWidth();
        int timeDefaultY = safeTop;
        int batteryDefaultY = safeTop;
        boolean stacked = timeItem.getMeasuredWidth() + batteryItem.getMeasuredWidth() + rowGap > availableWidth;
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
            safeLeft + (availableWidth - progressItem.getWidth()) / 2,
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
            return editorPositions[item];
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
        int edge = edgeMargin();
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
        int edge = edgeMargin();
        int minX = safeInsets.left + edge;
        int minY = safeInsets.top + edge;
        int maxX = Math.max(minX, getWidth() - safeInsets.right - edge - child.getMeasuredWidth());
        int maxY = Math.max(minY, getHeight() - safeInsets.bottom - edge - child.getMeasuredHeight());
        return new float[]{minX + (maxX - minX) * position.x, minY + (maxY - minY) * position.y};
    }

    private void refreshAppearance() {
        float textSize = settings.textSizeSp * appearanceScale;
        timeText.setTextSize(TypedValue.COMPLEX_UNIT_SP, textSize);
        batteryText.setTextSize(TypedValue.COMPLEX_UNIT_SP, textSize);
        progressText.setTextSize(TypedValue.COMPLEX_UNIT_SP, textSize);
        int iconSize = appearanceDp(Math.max(14, Math.min(24, Math.round(settings.textSizeSp + 4))));
        ViewGroup.LayoutParams iconParams = batteryIcon.getLayoutParams();
        if (iconParams != null) {
            iconParams.width = iconSize;
            iconParams.height = iconSize;
            batteryIcon.setLayoutParams(iconParams);
        }
        LinearLayout.LayoutParams batteryTextParams = (LinearLayout.LayoutParams) batteryText.getLayoutParams();
        batteryTextParams.setMarginStart(appearanceDp(4));
        batteryText.setLayoutParams(batteryTextParams);
        int paddingHorizontal = appearanceDp(settings.style == ReaderStatusSettings.STYLE_BACKED ? 5 : 1);
        int paddingVertical = appearanceDp(settings.style == ReaderStatusSettings.STYLE_BACKED ? 3 : 1);
        int itemHeight = Math.max(timeText.getLineHeight(), iconSize) + 2 * paddingVertical;
        boolean squareBattery = hasIconOnlyBatteryBackground();
        batteryItem.setGravity(squareBattery ? Gravity.CENTER : Gravity.CENTER_VERTICAL);
        batteryItem.setMinimumWidth(squareBattery ? itemHeight : appearanceDp(28));
        for (View child : itemViews) {
            int sidePadding = child == batteryItem && squareBattery ? paddingVertical : paddingHorizontal;
            child.setPadding(sidePadding, paddingVertical, sidePadding, paddingVertical);
            child.setMinimumHeight(itemHeight);
            if (settings.style == ReaderStatusSettings.STYLE_BACKED) {
                GradientDrawable background = new GradientDrawable();
                background.setColor(Color.argb(settings.backgroundOpacity * 255 / 100, 0, 0, 0));
                background.setCornerRadius(appearanceDp(6));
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
            boolean visible = editorMode ? isEnabledInReader(item) || selectedItem == item
                : hostAllows && settings.itemEnabled(item) && valueValid && !hideForIdle;
            setItemVisible(itemViews[item], item, visible, animate);
        }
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

    @Override
    protected void dispatchDraw(Canvas canvas) {
        if (editorMode) drawPlacementInsets(canvas);
        super.dispatchDraw(canvas);
        if (!editorMode) return;
        drawAlignmentGuides(canvas);
        for (int item : ITEMS) {
            if (item != selectedItem && overlappingItemFor(item) >= 0) drawItemOutline(canvas, item, conflictColor);
        }
        drawItemOutline(canvas, selectedItem, overlappingItemFor(selectedItem) >= 0 ? conflictColor : selectionColor);
    }

    private void drawPlacementInsets(Canvas canvas) {
        int width = getWidth();
        int height = getHeight();
        editorPaint.setStyle(Paint.Style.FILL);
        editorPaint.setPathEffect(null);
        editorPaint.setColor(selectionColor);
        editorPaint.setAlpha(40);
        canvas.drawRect(0, 0, width, safeInsets.top, editorPaint);
        canvas.drawRect(0, height - safeInsets.bottom, width, height, editorPaint);
        canvas.drawRect(0, safeInsets.top, safeInsets.left, height - safeInsets.bottom, editorPaint);
        canvas.drawRect(width - safeInsets.right, safeInsets.top, width, height - safeInsets.bottom, editorPaint);
        editorPaint.setAlpha(120);
        for (Rect cutout : localCutoutBounds) {
            canvas.drawRect(cutout, editorPaint);
        }
    }

    private void drawAlignmentGuides(Canvas canvas) {
        int edge = edgeMargin();
        editorPaint.setStyle(Paint.Style.STROKE);
        editorPaint.setColor(selectionHalo);
        editorPaint.setStrokeWidth(dp(2));
        editorPaint.setPathEffect(hiddenOutline);
        if (!Float.isNaN(verticalGuide)) canvas.drawLine(verticalGuide, safeInsets.top + edge,
            verticalGuide, getHeight() - safeInsets.bottom - edge, editorPaint);
        if (!Float.isNaN(horizontalGuide)) canvas.drawLine(safeInsets.left + edge, horizontalGuide,
            getWidth() - safeInsets.right - edge, horizontalGuide, editorPaint);
    }

    private void drawItemOutline(Canvas canvas, int item, int color) {
        View selected = itemViews[item];
        editorBounds.set(selected.getX(), selected.getY(),
            selected.getX() + selected.getWidth(), selected.getY() + selected.getHeight());
        editorBounds.inset(-dp(1), -dp(1));
        editorPaint.setStyle(Paint.Style.STROKE);
        editorPaint.setPathEffect(null);
        editorPaint.setColor(selectionHalo);
        editorPaint.setStrokeWidth(dp(3));
        canvas.drawRoundRect(editorBounds, dp(8), dp(8), editorPaint);
        editorPaint.setColor(color);
        editorPaint.setStrokeWidth(Math.max(1f, dp(1)));
        editorPaint.setPathEffect(isEnabledInReader(item) ? null : hiddenOutline);
        canvas.drawRoundRect(editorBounds, dp(8), dp(8), editorPaint);
    }

    private void selectFromPreview(int item) {
        setSelectedItem(item);
        if (positionListener != null) positionListener.onSelected(item);
    }

    @Override
    public boolean dispatchTouchEvent(MotionEvent event) {
        if (!editorMode) return super.dispatchTouchEvent(event);
        int action = event.getActionMasked();
        if (action == MotionEvent.ACTION_DOWN) {
            draggedItem = itemAt(event.getX(), event.getY());
            if (draggedItem < 0) return false;
            dragPointer = event.getPointerId(0);
            dragging = false;
            positionBeforeDrag = editorPositions[draggedItem];
            selectFromPreview(draggedItem);
            downX = event.getRawX();
            downY = event.getRawY();
            itemDownX = itemViews[draggedItem].getX();
            itemDownY = itemViews[draggedItem].getY();
            getParent().requestDisallowInterceptTouchEvent(true);
            return true;
        }
        if (draggedItem < 0) return false;
        int pointerIndex = event.findPointerIndex(dragPointer);
        if (action == MotionEvent.ACTION_MOVE && pointerIndex >= 0) {
            // Use screen coordinates so a moving sheet cannot feed back into the drag delta.
            float dx = event.getRawX() + event.getX(pointerIndex) - event.getX() - downX;
            float dy = event.getRawY() + event.getY(pointerIndex) - event.getY() - downY;
            if (dragging || dx * dx + dy * dy > touchSlop * touchSlop) {
                dragging = true;
                View view = itemViews[draggedItem];
                float[] point = snapDragPosition(view, itemDownX + dx, itemDownY + dy);
                view.setX(point[0]);
                view.setY(point[1]);
                float[] position = normalizedPosition(view);
                editorPositions[draggedItem] = ReaderStatusSettings.Position.custom(position[0], position[1]);
                invalidate();
            }
        } else if (action == MotionEvent.ACTION_CANCEL || action == MotionEvent.ACTION_UP
            || (action == MotionEvent.ACTION_POINTER_UP && event.getPointerId(event.getActionIndex()) == dragPointer)) {
            if (dragging && action == MotionEvent.ACTION_CANCEL) {
                editorPositions[draggedItem] = positionBeforeDrag;
                layoutItems();
            } else if (!dragging && action == MotionEvent.ACTION_UP) {
                itemViews[draggedItem].performClick();
            }
            dragging = false;
            verticalGuide = Float.NaN;
            horizontalGuide = Float.NaN;
            draggedItem = -1;
            dragPointer = MotionEvent.INVALID_POINTER_ID;
            positionBeforeDrag = null;
            getParent().requestDisallowInterceptTouchEvent(false);
            invalidate();
            if (positionListener != null) positionListener.onTouchFinished();
        }
        return true;
    }

    private float[] snapDragPosition(View view, float x, float y) {
        verticalGuide = Float.NaN;
        horizontalGuide = Float.NaN;
        // Resolve a nearby row as a pair before snapping either axis independently.
        float[] beside = snapBesideItem(view, x, y);
        if (beside != null) return beside;

        int edge = edgeMargin();
        float left = safeInsets.left + edge;
        float right = getWidth() - safeInsets.right - edge;
        float top = safeInsets.top + edge;
        float bottom = getHeight() - safeInsets.bottom - edge;
        float[] proposed = clampViewPosition(view, x, y);
        float[] chosen = proposed.clone();
        snapAxis(proposed, chosen, 0, view.getWidth(), left, right);
        snapAxis(proposed, chosen, 1, view.getHeight(), top, bottom);
        float[] safe = clampViewPosition(view, chosen[0], chosen[1]);
        if (safe[0] != chosen[0]) verticalGuide = Float.NaN;
        if (safe[1] != chosen[1]) horizontalGuide = Float.NaN;
        return safe;
    }

    @Nullable
    private float[] snapBesideItem(View moving, float x, float y) {
        int width = moving.getWidth();
        int height = moving.getHeight();
        float gap = dp(STATUS_ROW_GAP_DP);
        float range = dp(SNAP_DISTANCE_DP) + 0.5f;
        float bestDistanceSquared = Float.POSITIVE_INFINITY;
        float[] chosen = null;
        RectF candidate = new RectF();
        for (int item : ITEMS) {
            if (item == draggedItem || !participatesInOverlap(item)) continue;
            RectF peer = boundsOf(itemViews[item]);
            if (peer.isEmpty()) continue;
            float nextX = x + width / 2f < peer.centerX() ? peer.left - gap - width : peer.right + gap;
            float nextY = peer.centerY() - height / 2f;
            float dx = nextX - x;
            float dy = nextY - y;
            float distanceSquared = dx * dx + dy * dy;
            if (Math.abs(dx) >= range || Math.abs(dy) >= range || distanceSquared >= bestDistanceSquared) continue;
            float[] safe = clampViewPosition(moving, nextX, nextY);
            if (safe[0] != nextX || safe[1] != nextY || !clearsCutouts(nextX, nextY, width, height)) continue;
            candidate.set(nextX, nextY, nextX + width, nextY + height);
            if (intersectsAnotherItem(draggedItem, candidate, false)) continue;
            chosen = safe;
            bestDistanceSquared = distanceSquared;
            horizontalGuide = peer.centerY();
        }
        return chosen;
    }

    private void snapAxis(float[] proposed, float[] chosen, int axis, int size, float start, float end) {
        float best = dp(SNAP_DISTANCE_DP) + 0.5f;
        float guide = Float.NaN;
        for (int item = -1; item < itemViews.length; item++) {
            if (item == draggedItem || (item >= 0 && !participatesInOverlap(item))) continue;
            View other = item < 0 ? null : itemViews[item];
            float targetStart = other == null ? start : axis == 0 ? other.getX() : other.getY();
            float targetEnd = other == null ? end : targetStart + (axis == 0 ? other.getWidth() : other.getHeight());
            for (int alignment = 0; alignment <= 2; alignment++) {
                float fraction = alignment / 2f;
                float line = targetStart + (targetEnd - targetStart) * fraction;
                float position = line - size * fraction;
                float delta = Math.abs(proposed[axis] - position);
                if (position >= start && position + size <= end && delta < best) {
                    best = delta;
                    chosen[axis] = position;
                    guide = line;
                }
            }
        }
        if (axis == 0) verticalGuide = guide;
        else horizontalGuide = guide;
    }

    private int itemAt(float x, float y) {
        int nearest = -1;
        float distance = Float.POSITIVE_INFINITY;
        for (int item : ITEMS) {
            View child = itemViews[item];
            if (child.getVisibility() != VISIBLE) continue;
            RectF bounds = boundsOf(child);
            if (bounds.contains(x, y)) {
                if (item == selectedItem) return item;
                nearest = item;
                distance = 0f;
                continue;
            }
            float centerX = bounds.centerX();
            float centerY = bounds.centerY();
            if (Math.abs(x - centerX) > Math.max(dp(24), bounds.width() / 2f)
                || Math.abs(y - centerY) > Math.max(dp(24), bounds.height() / 2f)) continue;
            float dx = x - centerX;
            float dy = y - centerY;
            float candidate = dx * dx + dy * dy;
            if (candidate < distance) {
                nearest = item;
                distance = candidate;
            }
        }
        return nearest;
    }

    private float[] clampViewPosition(View child, float x, float y) {
        int edge = edgeMargin();
        float minX = safeInsets.left + edge;
        float minY = safeInsets.top + edge;
        float maxX = Math.max(minX, getWidth() - safeInsets.right - edge - child.getWidth());
        float maxY = Math.max(minY, getHeight() - safeInsets.bottom - edge - child.getHeight());
        return positionOutsideCutouts(Math.max(minX, Math.min(maxX, x)), Math.max(minY, Math.min(maxY, y)),
            child.getWidth(), child.getHeight());
    }

    private float[] normalizedPosition(View child) {
        return normalizedPosition(child, child.getX(), child.getY());
    }

    private float[] normalizedPosition(View child, float x, float y) {
        int edge = edgeMargin();
        float minX = safeInsets.left + edge;
        float minY = safeInsets.top + edge;
        float maxX = Math.max(minX, getWidth() - safeInsets.right - edge - child.getWidth());
        float maxY = Math.max(minY, getHeight() - safeInsets.bottom - edge - child.getHeight());
        return new float[]{maxX == minX ? 1f : (x - minX) / (maxX - minX),
            maxY == minY ? 1f : (y - minY) / (maxY - minY)};
    }

    private int edgeMargin() {
        int readerMargin = dp(10);
        if (previewSourceWidth <= 0) return readerMargin;
        float scale = (float) getWidth() / previewSourceWidth;
        // Leave room for the selection outline inside the rounded preview.
        return Math.max(dp(6), Math.round(readerMargin * scale));
    }

    private int appearanceDp(int amount) {
        return Math.round(amount * getResources().getDisplayMetrics().density * appearanceScale);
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
        void onTouchFinished();
    }
}
