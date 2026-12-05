// NReader modifications by TheSkyC (2026); see NOTICE.
package com.theskyc.nreader.components.feedback;

import android.animation.ValueAnimator;
import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.Point;
import android.graphics.Rect;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.ViewGroup;
import android.view.ViewTreeObserver;
import android.view.accessibility.AccessibilityManager;
import android.view.inputmethod.InputMethodManager;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.util.TypedValue;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.view.ViewCompat;
import androidx.core.widget.NestedScrollView;

import com.google.android.material.button.MaterialButton;
import com.google.android.material.card.MaterialCardView;
import com.google.android.material.color.MaterialColors;
import com.theskyc.nreader.R;
import com.theskyc.nreader.components.activities.GeneralActivity;
import com.theskyc.nreader.components.feedback.FeedbackQueue.ScheduledMessage;
import com.google.android.material.appbar.AppBarLayout;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** Activity-scoped floating feedback card. */
final class FeedbackHostView extends FrameLayout {
    private final GeneralActivity activity;
    private boolean reservedSlot;
    private boolean bottomOverlay;
    private final Runnable exitFinished;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Runnable timeout = this::dismiss;
    private final ViewTreeObserver.OnGlobalLayoutListener layoutListener = this::updateLayout;
    private final ViewTreeObserver.OnScrollChangedListener scrollListener = this::updateLayout;
    private final ViewTreeObserver.OnPreDrawListener preDrawListener = this::updateMovingControl;
    private final Rect cacheControlBounds = new Rect();
    private final Rect currentControlBounds = new Rect();
    private final int[] controlLocation = new int[2];
    private MaterialCardView card;
    private MaterialCardView exitingCard;
    private LinearLayout cardContent;
    private LinearLayout messageRow;
    private LinearLayout actionRow;
    private ImageView categoryIcon;
    private ImageView dismissButton;
    private TextView feedbackText;
    private Runnable dismissed;
    private long timeoutAt;
    private long remainingTimeout;
    private boolean actionInvoked;
    private boolean suppressDismissCallback;
    private boolean compactForControls;
    private int compactWidth;
    private boolean fallbackInLayout;
    private boolean fallbackScrollsEntireCard;
    private boolean compactOverlay;
    private int compactOverlayNaturalHeight;
    private int fallbackNaturalHeight;
    private NestedScrollView searchPageScroll;
    private View searchPageSpace;
    private LinearLayout searchPage;
    private int searchPageOriginalMinimumHeight;
    private boolean searchImeDismissRequested;

    FeedbackHostView(@NonNull GeneralActivity activity, boolean reservedSlot, @NonNull Runnable exitFinished) {
        super(activity);
        this.activity = activity;
        this.reservedSlot = reservedSlot;
        this.exitFinished = exitFinished;
        setClipChildren(false);
        setClipToPadding(false);
        setClickable(false);
        setFocusable(false);
        setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
    }

    void show(@NonNull ScheduledMessage scheduled, @NonNull Runnable action,
              @NonNull Runnable onDismissed) {
        clearExitingCard();
        dismissed = onDismissed;
        actionInvoked = false;
        compactForControls = false;
        compactOverlay = false;
        compactWidth = 0;
        searchImeDismissRequested = false;
        clearFallback();
        long remaining = scheduled.remainingLifetime(SystemClock.elapsedRealtime());
        if (remaining <= 0) {
            dismiss();
            return;
        }
        card = createCard(scheduled.message, action);
        FrameLayout.LayoutParams params = new FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT,
            Gravity.TOP | Gravity.CENTER_HORIZONTAL);
        int margin = dp(16);
        params.setMargins(margin, reservedSlot ? dp(8) : topInset(), margin, 0);
        addView(card, params);
        getViewTreeObserver().addOnGlobalLayoutListener(layoutListener);
        getViewTreeObserver().addOnScrollChangedListener(scrollListener);
        if (reservedSlot) getViewTreeObserver().addOnPreDrawListener(preDrawListener);
        card.setAlpha(0f);
        card.setTranslationY(reservedSlot ? 0 : -dp(8));
        MaterialCardView shownCard = card;
        card.post(() -> {
            if (card != shownCard) return;
            if (ValueAnimator.areAnimatorsEnabled()) {
                shownCard.animate().alpha(1f).translationY(0f).setDuration(180)
                    .withEndAction(() -> {
                        if (card == shownCard) updateLayout();
                    }).start();
            } else {
                shownCard.setAlpha(1f);
                shownCard.setTranslationY(0f);
                updateLayout();
            }
        });
        timeoutAt = SystemClock.uptimeMillis() + recommendedTimeout(remaining);
        remainingTimeout = timeoutAt - SystemClock.uptimeMillis();
        handler.postDelayed(timeout, remainingTimeout);
    }

    void setReservedSlot(boolean value) {
        reservedSlot = value;
        requestLayout();
    }

    void setBottomOverlay(boolean value) {
        bottomOverlay = value;
        requestLayout();
    }

    void dismissSilently() {
        handler.removeCallbacks(timeout);
        getViewTreeObserver().removeOnGlobalLayoutListener(layoutListener);
        getViewTreeObserver().removeOnScrollChangedListener(scrollListener);
        getViewTreeObserver().removeOnPreDrawListener(preDrawListener);
        cacheControlBounds.setEmpty();
        clearFallback();
        if (card != null) removeView(card);
        clearExitingCard();
        card = null;
        clearCardContentReferences();
        dismissed = null;
        suppressDismissCallback = false;
    }

    private void clearExitingCard() {
        if (exitingCard == null) return;
        exitingCard.animate().withEndAction(null).cancel();
        removeView(exitingCard);
        exitingCard = null;
    }

    boolean isExiting() {
        return exitingCard != null;
    }

    private MaterialCardView createCard(FeedbackMessage message, Runnable action) {
        MaterialCardView cardView = new MaterialCardView(activity) {
            private final int touchSlop = ViewConfiguration.get(activity).getScaledTouchSlop();
            private float downX;
            private float downY;
            private float lastY;
            private boolean scrollingPage;
            private ScrollView touchedScroll;

            @Override
            public boolean dispatchTouchEvent(MotionEvent event) {
                Rect clip = getClipBounds();
                if (event.getActionMasked() == MotionEvent.ACTION_DOWN && clip != null
                    && !clip.contains((int) event.getX(), (int) event.getY())) return false;
                handleCardTouch(this, event);
                if (event.getActionMasked() == MotionEvent.ACTION_DOWN) {
                    downX = event.getRawX();
                    downY = lastY = event.getRawY();
                    scrollingPage = false;
                    touchedScroll = feedbackScrollAt(downX, downY);
                } else if (scrollingPage && (event.getActionMasked() == MotionEvent.ACTION_UP
                    || event.getActionMasked() == MotionEvent.ACTION_CANCEL)) {
                    scrollingPage = false;
                    return true;
                } else if (scrollingPage && event.getActionMasked() == MotionEvent.ACTION_POINTER_UP) {
                    int remaining = event.getActionIndex() == 0 ? 1 : 0;
                    lastY = event.getRawY() - event.getY() + event.getY(remaining);
                    return true;
                } else if (scrollingPage && (event.getPointerCount() > 1 || searchPageScroll == null)) {
                    lastY = event.getRawY();
                    return true;
                } else if (event.getActionMasked() == MotionEvent.ACTION_MOVE && event.getPointerCount() == 1
                    && searchPageScroll != null) {
                    float currentY = event.getRawY();
                    int delta = Math.round(lastY - currentY);
                    int direction = delta > 0 ? 1 : -1;
                    NestedScrollView pageScroll = currentSearchScroll();
                    if (!scrollingPage && Math.abs(currentY - downY) > touchSlop
                        && Math.abs(currentY - downY) > Math.abs(event.getRawX() - downX)
                        && delta != 0 && pageScroll.canScrollVertically(direction)
                        && (touchedScroll == null || !touchedScroll.canScrollVertically(direction))) {
                        MotionEvent cancel = MotionEvent.obtain(event);
                        cancel.setAction(MotionEvent.ACTION_CANCEL);
                        super.dispatchTouchEvent(cancel);
                        cancel.recycle();
                        scrollingPage = true;
                    }
                    lastY = currentY;
                    if (scrollingPage) {
                        pageScroll.scrollBy(0, delta);
                        return true;
                    }
                }
                return super.dispatchTouchEvent(event);
            }
        };
        cardView.setCardBackgroundColor(color(R.attr.colorSurfaceContainerHigh));
        cardView.setStrokeColor(color(R.attr.colorOutlineVariant));
        cardView.setStrokeWidth(dp(1));
        cardView.setRadius(dp(14));
        cardView.setCardElevation(dp(5));
        cardView.setUseCompatPadding(true);

        cardContent = new LinearLayout(activity);
        cardContent.setOrientation(LinearLayout.VERTICAL);
        LinearLayout content = new LinearLayout(activity);
        messageRow = content;
        content.setOrientation(LinearLayout.HORIZONTAL);
        content.setGravity(Gravity.TOP);
        content.setPadding(dp(12), dp(10), dp(4), dp(10));

        ImageView icon = new ImageView(activity);
        categoryIcon = icon;
        icon.setImageResource(iconFor(message.category));
        icon.setImageTintList(ColorStateList.valueOf(color(colorFor(message.category))));
        icon.setContentDescription(activity.getString(categoryLabelFor(message.category)));
        icon.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_YES);
        LinearLayout.LayoutParams iconParams = new LinearLayout.LayoutParams(dp(24), dp(24));
        iconParams.setMargins(0, dp(12), dp(12), 0);
        content.addView(icon, iconParams);

        TextView text = new TextView(activity);
        feedbackText = text;
        text.setText(message.text);
        text.setTextAppearance(com.google.android.material.R.style.TextAppearance_Material3_BodyMedium);
        text.setTextColor(color(R.attr.colorOnSurface));
        text.setGravity(Gravity.CENTER_VERTICAL);
        text.setMinHeight(dp(48));
        LinearLayout.LayoutParams textParams = new LinearLayout.LayoutParams(0,
            ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        content.addView(text, textParams);

        ImageView close = new ImageView(activity);
        dismissButton = close;
        close.setImageResource(R.drawable.ic_feedback_dismiss);
        close.setImageTintList(ColorStateList.valueOf(color(R.attr.colorOnSurfaceVariant)));
        close.setContentDescription(activity.getString(R.string.feedback_dismiss));
        close.setFocusable(true);
        close.setClickable(true);
        TypedValue ripple = new TypedValue();
        if (activity.getTheme().resolveAttribute(android.R.attr.selectableItemBackgroundBorderless, ripple, true)
            && ripple.resourceId != 0) close.setBackgroundResource(ripple.resourceId);
        close.setPadding(dp(12), dp(12), dp(12), dp(12));
        close.setOnClickListener(view -> {
            if (card == cardView) dismiss();
        });
        LinearLayout.LayoutParams closeParams = new LinearLayout.LayoutParams(dp(48), dp(48));
        closeParams.setMargins(dp(4), 0, 0, 0);
        content.addView(close, closeParams);
        cardContent.addView(content);

        actionRow = null;
        if (message.isActionable()) {
            MaterialButton actionButton = new MaterialButton(activity);
            actionButton.setText(message.actionLabel);
            actionButton.setTextColor(color(R.attr.colorPrimary));
            actionButton.setBackgroundTintList(ColorStateList.valueOf(Color.TRANSPARENT));
            actionButton.setMinHeight(dp(48));
            actionButton.setInsetTop(0);
            actionButton.setInsetBottom(0);
            actionButton.setAllCaps(false);
            actionButton.setSingleLine(false);
            actionButton.setMaxLines(Integer.MAX_VALUE);
            actionButton.setEllipsize(null);
            actionButton.setOnClickListener(view -> {
                if (card != cardView || actionInvoked) return;
                actionInvoked = true;
                action.run();
                if (card == cardView) dismiss();
            });
            actionRow = new LinearLayout(activity);
            actionRow.setGravity(Gravity.END | Gravity.CENTER_VERTICAL);
            actionRow.addView(actionButton, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
            cardContent.addView(actionRow);
        }
        ScrollView scroll = new ScrollView(activity);
        scroll.setFillViewport(false);
        scroll.setScrollbarFadingEnabled(false);
        scroll.addView(cardContent);
        cardView.addView(scroll);

        ViewCompat.setAccessibilityLiveRegion(cardView, ViewCompat.ACCESSIBILITY_LIVE_REGION_POLITE);
        cardView.setOnTouchListener((view, event) -> true);
        return cardView;
    }

    @Nullable
    private ScrollView feedbackScrollAt(float x, float y) {
        if (card == null || card.getChildCount() == 0) return null;
        View child = card.getChildAt(0);
        ScrollView scroll = child instanceof ScrollView ? (ScrollView) child
            : cardContent != null && cardContent.getChildCount() > 1
                && cardContent.getChildAt(1) instanceof ScrollView
                ? (ScrollView) cardContent.getChildAt(1) : null;
        Rect bounds = new Rect();
        return scroll != null && visibleBoundsOnScreen(scroll, bounds) && bounds.contains((int) x, (int) y)
            ? scroll : null;
    }

    @NonNull
    private NestedScrollView currentSearchScroll() {
        return searchPageScroll;
    }

    private boolean handleCardTouch(View touchedCard, MotionEvent event) {
        if (card != touchedCard) return false;
        if (event.getActionMasked() == MotionEvent.ACTION_DOWN) {
            handler.removeCallbacks(timeout);
            remainingTimeout = Math.max(0, timeoutAt - SystemClock.uptimeMillis());
        } else if (event.getActionMasked() == MotionEvent.ACTION_UP
            || event.getActionMasked() == MotionEvent.ACTION_CANCEL) {
            timeoutAt = SystemClock.uptimeMillis() + remainingTimeout;
            handler.postDelayed(timeout, remainingTimeout);
        }
        return false;
    }

    private void dismiss() {
        handler.removeCallbacks(timeout);
        getViewTreeObserver().removeOnGlobalLayoutListener(layoutListener);
        getViewTreeObserver().removeOnScrollChangedListener(scrollListener);
        getViewTreeObserver().removeOnPreDrawListener(preDrawListener);
        cacheControlBounds.setEmpty();
        MaterialCardView oldCard = card;
        card = null;
        clearCardContentReferences();
        boolean wasFallback = fallbackInLayout;
        clearFallback();
        Runnable onDismissed = dismissed;
        boolean notify = !suppressDismissCallback;
        dismissed = null;
        suppressDismissCallback = false;
        Runnable complete = () -> {
            if (oldCard != null && oldCard.getParent() == this) removeView(oldCard);
            if (exitingCard == oldCard) exitingCard = null;
            exitFinished.run();
        };
        if (oldCard != null) {
            if (!wasFallback && ValueAnimator.areAnimatorsEnabled()) {
                exitingCard = oldCard;
                oldCard.animate().alpha(0f).translationY(reservedSlot ? 0 : -dp(8)).setDuration(120)
                    .withEndAction(complete).start();
            } else {
                complete.run();
            }
        } else complete.run();
        if (notify && onDismissed != null) onDismissed.run();
    }

    private void updateLayout() {
        if (card == null) return;
        int width = getWidth();
        if (width <= 0) return;
        int maxWidth = dp(640);
        FrameLayout.LayoutParams params = (FrameLayout.LayoutParams) card.getLayoutParams();
        int cardWidth = Math.max(1, Math.min(maxWidth, width - dp(32)));
        if (reservedSlot && compactForControls && !fallbackInLayout) cardWidth = Math.min(cardWidth, compactWidth);
        if (params.width != cardWidth) {
            params.width = cardWidth;
            card.setLayoutParams(params);
            return;
        }
        if (!reservedSlot) {
            if (bottomOverlay) {
                positionBottomOverlay(params, cardWidth);
                return;
            }
            int cardTop = topInset();
            if (hideSearchImeWhenFallbackCannotFit(cardTop)) return;
            if (updateSearchPageFallback(params, cardTop)) return;
            Point controlSafePosition = compactOverlay ? null : nonHomeCardPosition(cardWidth, cardTop);
            if (controlSafePosition != null) {
                int gravity = Gravity.TOP | Gravity.START;
                int start = ViewCompat.getLayoutDirection(this) == ViewCompat.LAYOUT_DIRECTION_RTL
                    ? width - cardWidth - controlSafePosition.x : controlSafePosition.x;
                if (params.gravity != gravity || params.getMarginStart() != start
                    || params.topMargin != controlSafePosition.y || params.height != ViewGroup.LayoutParams.WRAP_CONTENT
                    || params.getMarginEnd() != 0) {
                    params.gravity = gravity;
                    params.setMarginStart(start);
                    params.topMargin = controlSafePosition.y;
                    params.setMarginEnd(0);
                    params.height = ViewGroup.LayoutParams.WRAP_CONTENT;
                    card.setLayoutParams(params);
                }
                return;
            }
            View bottomControl = activity.findViewById(R.id.shuffle);
            if (bottomControl != null && bottomControl.isShown() && bottomControl.getHeight() > 0) {
                int[] hostLocation = new int[2];
                int[] controlLocation = new int[2];
                getLocationOnScreen(hostLocation);
                bottomControl.getLocationOnScreen(controlLocation);
                int available = controlLocation[1] - hostLocation[1] - cardTop - dp(8);
                if (available > 0 && available < dp(80)) {
                    cardTop = Math.max(0, cardTop - dp(8));
                    available = controlLocation[1] - hostLocation[1] - cardTop;
                    card.setUseCompatPadding(false);
                }
                if (available > 0 && cardContent.getMeasuredHeight() > 0) {
                    int naturalHeight = compactOverlay ? compactOverlayNaturalHeight
                        : cardContent.getMeasuredHeight() + card.getPaddingTop() + card.getPaddingBottom();
                    if (!compactOverlay && naturalHeight > available) {
                        compactOverlay = true;
                        compactOverlayNaturalHeight = naturalHeight;
                        card.setUseCompatPadding(false);
                        arrangeFallbackContent();
                    }
                    if (compactOverlay && expandClippedAction()) return;
                    int cardHeight = Math.min(naturalHeight, available);
                    if (params.topMargin != cardTop || params.height != cardHeight) {
                        params.topMargin = cardTop;
                        params.height = cardHeight;
                        card.setLayoutParams(params);
                    }
                    return;
                }
            }
            if (!compactOverlay && card.getChildAt(0) instanceof ScrollView) {
                ScrollView scroll = (ScrollView) card.getChildAt(0);
                if (scroll.getHeight() > 0 && cardContent.getHeight() > scroll.getHeight()) {
                    compactOverlay = true;
                    compactOverlayNaturalHeight = cardContent.getHeight();
                    card.setUseCompatPadding(false);
                    arrangeFallbackContent();
                }
            }
            if (compactOverlay && expandClippedAction()) return;
            int cardHeight = compactOverlay ? Math.max(1, Math.min(compactOverlayNaturalHeight,
                getHeight() - cardTop - dp(8)))
                : ViewGroup.LayoutParams.WRAP_CONTENT;
            if (params.topMargin != cardTop || params.height != cardHeight) {
                params.topMargin = cardTop;
                params.height = cardHeight;
                card.setLayoutParams(params);
            }
            return;
        }
        if (fallbackInLayout) {
            updateFallback(params);
            return;
        }
        Point position = homeCardPosition(cardWidth);
        if (position == null && cardWidth > dp(320)) {
            compactForControls = true;
            compactWidth = Math.max(dp(320), cardWidth - dp(48));
            params.width = compactWidth;
            card.setLayoutParams(params);
            return;
        }
        if (position == null && !compactForControls) {
            compactForControls = true;
            compactWidth = cardWidth;
            position = homeCardPosition(cardWidth);
        }
        if (position == null && activity.findViewById(R.id.feedback_fallback_space) != null) {
            card.setUseCompatPadding(false);
            fallbackInLayout = true;
            fallbackNaturalHeight = card.getHeight();
            arrangeFallbackContent();
            updateFallback(params);
            return;
        }
        if (position == null) position = new Point((width - cardWidth) / 2, dp(8));
        int gravity = Gravity.TOP | Gravity.START;
        int start = ViewCompat.getLayoutDirection(this) == ViewCompat.LAYOUT_DIRECTION_RTL
            ? width - cardWidth - position.x : position.x;
        if (params.gravity != gravity || params.getMarginStart() != start
            || params.topMargin != position.y || params.getMarginEnd() != 0) {
            params.gravity = gravity;
            params.setMarginStart(start);
            params.topMargin = position.y;
            params.setMarginEnd(0);
            card.setLayoutParams(params);
        }
    }

    private void positionBottomOverlay(FrameLayout.LayoutParams params, int cardWidth) {
        int bottomMargin = dp(16);
        View pageSwitcher = activity.findViewById(R.id.page_switcher);
        if (pageSwitcher != null && pageSwitcher.isShown() && pageSwitcher.getHeight() > 0) {
            int[] hostLocation = new int[2];
            int[] switcherLocation = new int[2];
            getLocationOnScreen(hostLocation);
            pageSwitcher.getLocationOnScreen(switcherLocation);
            int contentBottom = hostLocation[1] + getHeight();
            bottomMargin = Math.max(bottomMargin, contentBottom - switcherLocation[1] + dp(8));
        }
        int gravity = Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL;
        if (params.width != cardWidth || params.height != ViewGroup.LayoutParams.WRAP_CONTENT
            || params.gravity != gravity || params.bottomMargin != bottomMargin
            || params.topMargin != 0 || params.leftMargin != 0 || params.rightMargin != 0) {
            params.width = cardWidth;
            params.height = ViewGroup.LayoutParams.WRAP_CONTENT;
            params.gravity = gravity;
            params.bottomMargin = bottomMargin;
            params.topMargin = 0;
            params.leftMargin = 0;
            params.rightMargin = 0;
            card.setLayoutParams(params);
        }
    }

    private void arrangeFallbackContent() {
        messageRow.removeView(dismissButton);
        messageRow.setPadding(dp(12), 0, dp(12), 0);
        feedbackText.setMinHeight(0);
        LinearLayout.LayoutParams iconParams = (LinearLayout.LayoutParams) categoryIcon.getLayoutParams();
        iconParams.setMargins(0, 0, dp(8), 0);
        categoryIcon.setLayoutParams(iconParams);
        ScrollView originalScroll = (ScrollView) card.getChildAt(0);
        originalScroll.removeView(cardContent);
        card.removeView(originalScroll);
        cardContent.removeView(messageRow);
        LinearLayout header = new LinearLayout(activity);
        header.setGravity(Gravity.CENTER_VERTICAL);
        if (actionRow != null) {
            MaterialButton action = (MaterialButton) actionRow.getChildAt(0);
            actionRow.removeView(action);
            cardContent.removeView(actionRow);
            action.setPadding(dp(4), 0, dp(4), 0);
            action.setMaxLines(2);
            action.setEllipsize(android.text.TextUtils.TruncateAt.END);
            header.addView(action, new LinearLayout.LayoutParams(0,
                reservedSlot ? dp(48) : ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        } else header.addView(new View(activity), new LinearLayout.LayoutParams(0, dp(1), 1f));
        header.addView(dismissButton, new LinearLayout.LayoutParams(dp(48), dp(48)));
        LinearLayout fallbackContent = new LinearLayout(activity);
        fallbackContent.setOrientation(LinearLayout.VERTICAL);
        fallbackContent.addView(header, new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        ScrollView messageScroll = new ScrollView(activity);
        messageScroll.setFillViewport(true);
        messageScroll.setScrollbarFadingEnabled(false);
        messageScroll.addView(messageRow);
        fallbackContent.addView(messageScroll, new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        cardContent = fallbackContent;
        card.addView(fallbackContent, new FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
    }

    private void clearCardContentReferences() {
        cardContent = null;
        messageRow = null;
        actionRow = null;
        categoryIcon = null;
        dismissButton = null;
        feedbackText = null;
    }

    private void updateFallback(FrameLayout.LayoutParams params) {
        View space = activity.findViewById(R.id.feedback_fallback_space);
        if (space == null || card == null || getHeight() <= 0) return;
        int fallbackWidth = Math.max(1, Math.min(dp(640), getWidth() - dp(32)));
        if (expandClippedAction()) return;
        View header = cardContent.getChildAt(0);
        android.graphics.Paint.FontMetricsInt fontMetrics = feedbackText.getPaint().getFontMetricsInt();
        int firstLineHeight = feedbackText.getLineHeight() + Math.max(0, fontMetrics.ascent - fontMetrics.top)
            + Math.max(0, fontMetrics.bottom - fontMetrics.descent)
            + feedbackText.getCompoundPaddingTop() + feedbackText.getCompoundPaddingBottom();
        int minimumHeight = Math.max(dp(64), header.getMeasuredHeight() + firstLineHeight
            + card.getPaddingTop() + card.getPaddingBottom());
        int availableHeight = Math.max(1, getHeight() - dp(8));
        int preferredHeight = Math.max(minimumHeight, getHeight() / 3 - dp(16));
        int height = Math.max(1, Math.min(availableHeight,
            Math.max(minimumHeight, Math.min(fallbackNaturalHeight, preferredHeight))));
        if (params.width != fallbackWidth) params.width = fallbackWidth;
        int start = (getWidth() - params.width) / 2;
        if (card.getWidth() != params.width || params.height != height || params.gravity != (Gravity.TOP | Gravity.START)
            || params.getMarginStart() != start || params.getMarginEnd() != 0 || params.topMargin != dp(8)) {
            params.height = height;
            params.gravity = Gravity.TOP | Gravity.START;
            params.setMarginStart(start);
            params.setMarginEnd(0);
            params.topMargin = dp(8);
            card.setLayoutParams(params);
        }
        ViewGroup.LayoutParams spaceParams = space.getLayoutParams();
        int spaceHeight = height + dp(8);
        if (spaceParams.height != spaceHeight) {
            spaceParams.height = spaceHeight;
            space.setLayoutParams(spaceParams);
        }
        if (space.getVisibility() != View.INVISIBLE) space.setVisibility(View.INVISIBLE);
    }

    private boolean expandClippedAction() {
        View header = cardContent.getChildAt(0);
        if (fallbackScrollsEntireCard || actionRow == null || !(header instanceof ViewGroup)) return false;
        MaterialButton action = (MaterialButton) ((ViewGroup) header).getChildAt(0);
        if (action.getLayout() == null || action.getHeight() <= 0) return false;
        int lastLine = action.getLayout().getLineCount() - 1;
        boolean truncated = lastLine >= 0 && action.getLayout().getEllipsisCount(lastLine) > 0;
        if (!truncated && action.getLayout().getHeight() + action.getCompoundPaddingTop()
            + action.getCompoundPaddingBottom() <= action.getHeight()) return false;
        scrollEntireFallback(action);
        return true;
    }

    private void scrollEntireFallback(MaterialButton action) {
        fallbackScrollsEntireCard = true;
        action.setMaxLines(Integer.MAX_VALUE);
        action.setEllipsize(null);
        ViewGroup.LayoutParams actionParams = action.getLayoutParams();
        actionParams.height = ViewGroup.LayoutParams.WRAP_CONTENT;
        action.setLayoutParams(actionParams);
        ScrollView messageScroll = (ScrollView) cardContent.getChildAt(1);
        messageScroll.removeView(messageRow);
        cardContent.removeView(messageScroll);
        cardContent.addView(messageRow, new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        card.removeView(cardContent);
        ScrollView scroll = new ScrollView(activity);
        scroll.setScrollbarFadingEnabled(false);
        scroll.addView(cardContent);
        card.addView(scroll, new FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
    }

    private void clearFallback() {
        clearSearchPageFallback();
        View space = activity.findViewById(R.id.feedback_fallback_space);
        if (fallbackInLayout && space != null) space.setVisibility(View.GONE);
        fallbackInLayout = false;
        fallbackScrollsEntireCard = false;
        fallbackNaturalHeight = 0;
    }

    private boolean updateSearchPageFallback(FrameLayout.LayoutParams params, int cardTop) {
        View submit = activity.findViewById(R.id.search_submit);
        View pageView = activity.findViewById(R.id.search_page);
        if (!(pageView instanceof LinearLayout) || submit == null) return false;
        if (searchPageScroll == null) {
            if (!submit.isShown()) return false;
            if (card.getHeight() <= 0) return false;
            int[] submitLocation = new int[2];
            int[] hostLocation = new int[2];
            submit.getLocationOnScreen(submitLocation);
            getLocationOnScreen(hostLocation);
            if (cardTop + card.getHeight() <= submitLocation[1] - hostLocation[1]) return false;
            LinearLayout page = (LinearLayout) pageView;
            View space = activity.findViewById(R.id.search_feedback_space);
            View scroll = activity.findViewById(R.id.search_page_scroll);
            if (space == null || !(scroll instanceof NestedScrollView)) return false;
            activateSearchPageFallback(page, (NestedScrollView) scroll, space, cardTop);
            return true;
        }
        if (expandClippedAction()) return true;
        if (searchPageSpace.getVisibility() != View.INVISIBLE) searchPageSpace.setVisibility(View.INVISIBLE);
        int pageHeaderHeight = searchPage.getChildAt(0).getHeight() + dp(8);
        int fallbackHeight = Math.max(1, Math.min(compactOverlayNaturalHeight, getHeight() - pageHeaderHeight));
        ViewGroup.LayoutParams spaceParams = searchPageSpace.getLayoutParams();
        if (spaceParams.height != fallbackHeight) {
            spaceParams.height = fallbackHeight;
            searchPageSpace.setLayoutParams(spaceParams);
        }
        int minimumHeight = getHeight() + fallbackHeight;
        if (searchPage.getMinimumHeight() != minimumHeight) searchPage.setMinimumHeight(minimumHeight);
        positionSearchCard(params, searchPageSpace, searchPageScroll, fallbackHeight);
        return true;
    }

    private void positionSearchCard(FrameLayout.LayoutParams params, View space, View viewport, int height) {
        int[] spaceLocation = new int[2];
        int[] hostLocation = new int[2];
        space.getLocationOnScreen(spaceLocation);
        getLocationOnScreen(hostLocation);
        int top = spaceLocation[1] - hostLocation[1];
        Rect visible = new Rect();
        if (visibleBoundsOnScreen(viewport, visible)) {
            int cardTopOnScreen = spaceLocation[1] + Math.round(card.getTranslationY());
            int clipTop = Math.max(0, Math.min(height, visible.top - cardTopOnScreen));
            int clipBottom = Math.max(clipTop, Math.min(height, visible.bottom - cardTopOnScreen));
            card.setClipBounds(new Rect(0, clipTop, params.width, clipBottom));
        } else {
            card.setClipBounds(new Rect());
        }
        if (params.topMargin != top || params.height != height) {
            params.topMargin = top;
            params.height = height;
            card.setLayoutParams(params);
        }
    }

    private boolean hideSearchImeWhenFallbackCannotFit(int cardTop) {
        if (searchImeDismissRequested) return false;
        View toolbar = activity.findViewById(R.id.toolbar);
        if (!(toolbar instanceof com.theskyc.nreader.components.widgets.InlineSearchBar))
            toolbar = activity.findViewById(R.id.favorite_search_bar);
        View editor = toolbar instanceof com.theskyc.nreader.components.widgets.InlineSearchBar
            ? ((com.theskyc.nreader.components.widgets.InlineSearchBar) toolbar).getEditText() : null;
        if (editor == null || !editor.hasFocus()) return false;
        View root = activity.getWindow().getDecorView().getRootView();
        if (root.getPaddingBottom() < dp(64)) return false;
        int availableHeight = Math.max(0, getHeight() - cardTop);
        int minimumHeight = dp(96);
        if (actionRow != null) {
            minimumHeight = Math.max(minimumHeight, actionRow.getChildAt(0).getMeasuredHeight() + dp(48));
        }
        if (availableHeight >= minimumHeight) return false;
        searchImeDismissRequested = true;
        InputMethodManager inputMethodManager = (InputMethodManager) activity.getSystemService(
            Context.INPUT_METHOD_SERVICE);
        if (inputMethodManager != null) {
            inputMethodManager.hideSoftInputFromWindow(editor.getWindowToken(), 0);
        }
        return true;
    }

    private void activateSearchPageFallback(LinearLayout page, NestedScrollView scroll, View space, int cardTop) {
        if (!compactOverlay && card.getChildAt(0) instanceof ScrollView) {
            compactOverlay = true;
            compactOverlayNaturalHeight = cardContent.getHeight();
            card.setUseCompatPadding(false);
            arrangeFallbackContent();
        }
        int fallbackHeight = Math.max(1, Math.min(compactOverlayNaturalHeight, getHeight() - cardTop));
        searchPage = page;
        searchPageOriginalMinimumHeight = page.getMinimumHeight();
        searchPageScroll = scroll;
        searchPageSpace = space;
        ViewGroup.LayoutParams spaceParams = space.getLayoutParams();
        spaceParams.height = fallbackHeight;
        space.setLayoutParams(spaceParams);
        space.setVisibility(View.INVISIBLE);
        page.setMinimumHeight(getHeight() + fallbackHeight);
        FrameLayout.LayoutParams params = (FrameLayout.LayoutParams) card.getLayoutParams();
        params.height = fallbackHeight;
        card.setLayoutParams(params);
    }

    private void clearSearchPageFallback() {
        if (searchPageScroll == null) return;
        searchPageSpace.setVisibility(View.GONE);
        searchPage.setMinimumHeight(searchPageOriginalMinimumHeight);
        searchPageScroll = null;
        searchPageSpace = null;
        searchPage = null;
    }

    private boolean updateMovingControl() {
        if (card != null && card.isLayoutRequested()) return false;
        View control = activity.findViewById(R.id.cached_content_indicator_button);
        currentControlBounds.setEmpty();
        if (control != null && control.isShown() && control.getWidth() > 0 && control.getHeight() > 0) {
            control.getLocationOnScreen(controlLocation);
            currentControlBounds.set(controlLocation[0], controlLocation[1],
                controlLocation[0] + control.getWidth(), controlLocation[1] + control.getHeight());
        }
        if (currentControlBounds.equals(cacheControlBounds)) return true;
        cacheControlBounds.set(currentControlBounds);
        if (card == null) return true;
        FrameLayout.LayoutParams params = (FrameLayout.LayoutParams) card.getLayoutParams();
        int width = params.width;
        int height = params.height;
        int top = params.topMargin;
        int start = params.getMarginStart();
        int end = params.getMarginEnd();
        int gravity = params.gravity;
        updateLayout();
        return width == params.width && height == params.height && top == params.topMargin
            && start == params.getMarginStart() && end == params.getMarginEnd() && gravity == params.gravity;
    }

    @Nullable
    private Point homeCardPosition(int cardWidth) {
        if (card == null || card.getHeight() <= 0 || getHeight() <= 0) {
            return new Point((getWidth() - cardWidth) / 2, dp(8));
        }
        int[] hostLocation = new int[2];
        getLocationOnScreen(hostLocation);
        List<Rect> controls = new ArrayList<>();
        int visibleTop = hostLocation[1];
        int visibleBottom = visibleTop + getHeight();
        collectControlBounds(activity.findViewById(R.id.cached_content_indicator_button), hostLocation,
            visibleTop, visibleBottom, controls);
        collectControlBounds(activity.findViewById(R.id.content_state_action), hostLocation,
            visibleTop, visibleBottom, controls);
        ViewGroup recycler = activity.findViewById(R.id.recycler);
        if (recycler != null && recycler.isShown()) {
            int[] recyclerLocation = new int[2];
            recycler.getLocationOnScreen(recyclerLocation);
            int recyclerTop = Math.max(visibleTop, recyclerLocation[1]);
            int recyclerBottom = Math.min(visibleBottom, recyclerLocation[1] + recycler.getHeight());
            for (int index = 0; index < recycler.getChildCount(); index++) {
                View item = recycler.getChildAt(index);
                collectControlBounds(item.findViewById(R.id.gallery_favorite), hostLocation,
                    recyclerTop, recyclerBottom, controls);
                collectControlBounds(item.findViewById(R.id.gallery_local_files), hostLocation,
                    recyclerTop, recyclerBottom, controls);
            }
        }
        return findAvailablePosition(getWidth(), getHeight(), cardWidth, card.getHeight(),
            dp(16), dp(8), controls, compactForControls);
    }

    @Nullable
    private Point nonHomeCardPosition(int cardWidth, int safeTop) {
        if (card == null || card.getHeight() <= 0 || getHeight() <= 0) return null;
        View favoriteSearch = activity.findViewById(R.id.favorite_search_bar);
        if (activity.findViewById(R.id.toolbar) instanceof com.theskyc.nreader.components.widgets.InlineSearchBar
            || (favoriteSearch instanceof com.theskyc.nreader.components.widgets.InlineSearchBar
                && favoriteSearch.isShown()))
            return null;
        int[] hostLocation = new int[2];
        getLocationOnScreen(hostLocation);
        int visibleTop = hostLocation[1];
        int visibleBottom = visibleTop + getHeight();
        List<Rect> controls = new ArrayList<>();
        controls.add(new Rect(0, 0, getWidth(), Math.max(0, safeTop)));
        for (int controlId : new int[]{R.id.content_state_action, R.id.shuffle, R.id.favorite, R.id.share}) {
            collectControlBounds(activity.findViewById(controlId), hostLocation,
                visibleTop, visibleBottom, controls);
        }
        return findAvailablePosition(getWidth(), getHeight(), cardWidth, card.getHeight(),
            dp(16), dp(8), controls, true);
    }

    private void collectControlBounds(View control, int[] hostLocation, int visibleTop, int visibleBottom,
                                      List<Rect> controls) {
        if (control == null || !control.isShown() || control.getHeight() <= 0) return;
        Rect visible = new Rect();
        if (!visibleBoundsOnScreen(control, visible)) return;
        int top = Math.max(visibleTop, visible.top);
        int bottom = Math.min(visibleBottom, visible.bottom);
        if (top < bottom) controls.add(new Rect(visible.left - hostLocation[0], top - hostLocation[1],
            visible.right - hostLocation[0], bottom - hostLocation[1]));
    }

    static boolean visibleBoundsOnScreen(View view, Rect bounds) {
        if (!view.getGlobalVisibleRect(bounds)) return false;
        int[] rootLocation = new int[2];
        view.getRootView().getLocationOnScreen(rootLocation);
        bounds.offset(rootLocation[0], rootLocation[1]);
        return true;
    }

    @Nullable
    static Point findAvailablePosition(int width, int height, int cardWidth, int cardHeight,
                                       int margin, int gap, List<Rect> controls, boolean allowSides) {
        int maxX = width - cardWidth - margin;
        int maxY = height - cardHeight - gap;
        if (maxX < margin || maxY < gap) return null;
        int center = (width - cardWidth) / 2;
        List<Integer> horizontal = new ArrayList<>();
        horizontal.add(center);
        if (allowSides) {
            horizontal.add(margin);
            horizontal.add(maxX);
            for (Rect control : controls) {
                horizontal.add(control.left - gap - cardWidth);
                horizontal.add(control.right + gap);
            }
            horizontal.sort((first, second) -> Integer.compare(Math.abs(first - center), Math.abs(second - center)));
        }
        List<Integer> vertical = new ArrayList<>();
        vertical.add(gap);
        for (Rect control : controls) vertical.add(control.bottom + gap);
        Collections.sort(vertical);
        for (int top : vertical) {
            if (top < gap || top > maxY) continue;
            for (int left : horizontal) {
                if (left < margin || left > maxX) continue;
                boolean clear = true;
                for (Rect control : controls) {
                    if (left < control.right + gap && left + cardWidth > control.left - gap
                        && top < control.bottom + gap && top + cardHeight > control.top - gap) {
                        clear = false;
                        break;
                    }
                }
                if (clear) return new Point(left, top);
            }
        }
        return null;
    }

    private int topInset() {
        View content = activity.findViewById(android.R.id.content);
        View appBar = findAppBar(content);
        if (appBar == null) appBar = activity.findViewById(R.id.toolbar);
        View tabs = activity.findViewById(R.id.gallery_tabs);
        int[] contentLocation = new int[2];
        content.getLocationOnScreen(contentLocation);
        int bottom = contentLocation[1] + dp(8);
        int[] location = new int[2];
        for (View control : new View[]{appBar, tabs}) {
            if (control == null || !control.isShown() || control.getHeight() == 0) continue;
            control.getLocationOnScreen(location);
            bottom = Math.max(bottom, location[1] + control.getHeight());
        }
        return bottom - contentLocation[1] + dp(8);
    }

    private View findAppBar(View view) {
        if (view instanceof AppBarLayout && view.getVisibility() == View.VISIBLE && view.getHeight() > 0) return view;
        if (view instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) view;
            View best = null;
            int bottom = -1;
            int[] location = new int[2];
            for (int index = 0; index < group.getChildCount(); index++) {
                View found = findAppBar(group.getChildAt(index));
                if (found != null) {
                    found.getLocationOnScreen(location);
                    int candidateBottom = location[1] + found.getHeight();
                    if (candidateBottom > bottom) {
                        bottom = candidateBottom;
                        best = found;
                    }
                }
            }
            return best;
        }
        return null;
    }

    private int recommendedTimeout(long duration) {
        AccessibilityManager manager = (AccessibilityManager) activity.getSystemService(Context.ACCESSIBILITY_SERVICE);
        int timeoutMillis = (int) Math.min(Integer.MAX_VALUE, duration);
        if (manager == null || Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return timeoutMillis;
        int flags = AccessibilityManager.FLAG_CONTENT_TEXT | AccessibilityManager.FLAG_CONTENT_CONTROLS;
        return manager.getRecommendedTimeoutMillis(timeoutMillis, flags);
    }

    private int iconFor(FeedbackMessage.Category category) {
        switch (category) {
            case SUCCESS: return R.drawable.ic_feedback_success;
            case WARNING: return R.drawable.ic_feedback_warning;
            case ERROR: return R.drawable.ic_feedback_error;
            default: return R.drawable.ic_feedback_info;
        }
    }

    private int categoryLabelFor(FeedbackMessage.Category category) {
        switch (category) {
            case SUCCESS: return R.string.feedback_category_success;
            case WARNING: return R.string.feedback_category_warning;
            case ERROR: return R.string.feedback_category_error;
            default: return R.string.feedback_category_neutral;
        }
    }

    private int colorFor(FeedbackMessage.Category category) {
        switch (category) {
            case SUCCESS: return R.attr.colorTertiary;
            case WARNING: return R.attr.colorSecondary;
            case ERROR: return R.attr.colorError;
            default: return R.attr.colorPrimary;
        }
    }

    private int color(int attribute) {
        return MaterialColors.getColor(activity, attribute, Color.BLACK);
    }

    private int dp(int value) {
        return Math.round(value * activity.getResources().getDisplayMetrics().density);
    }
}
