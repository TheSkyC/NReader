// NReader modifications by TheSkyC (2026); see NOTICE.
package com.theskyc.nreader.components.feedback;

import android.animation.ValueAnimator;
import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.ViewGroup;
import android.view.ViewPropertyAnimator;
import android.view.ViewTreeObserver;
import android.view.accessibility.AccessibilityManager;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.core.view.ViewCompat;

import com.google.android.material.appbar.AppBarLayout;
import com.google.android.material.button.MaterialButton;
import com.google.android.material.card.MaterialCardView;
import com.google.android.material.color.MaterialColors;
import com.theskyc.nreader.R;
import com.theskyc.nreader.components.activities.GeneralActivity;
import com.theskyc.nreader.components.feedback.FeedbackQueue.ScheduledMessage;

/** Activity-scoped floating feedback card. */
final class FeedbackHostView extends FrameLayout {
    private final GeneralActivity activity;
    private final boolean inContentSlot;
    private boolean atBottom;
    private final Runnable exitFinished;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Runnable timeout = this::dismiss;
    private final ViewTreeObserver.OnGlobalLayoutListener layoutListener = this::updateLayout;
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
    private int compactNaturalHeight;
    private boolean scrollsEntireCard;

    FeedbackHostView(@NonNull GeneralActivity activity, boolean inContentSlot, @NonNull Runnable exitFinished) {
        super(activity);
        this.activity = activity;
        this.inContentSlot = inContentSlot;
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
        atBottom = scheduled.message.atBottom;
        compactNaturalHeight = 0;
        scrollsEntireCard = false;
        long remaining = scheduled.remainingLifetime(SystemClock.elapsedRealtime());
        if (remaining <= 0) {
            dismiss();
            return;
        }
        card = createCard(scheduled.message, action);
        int margin = dp(16);
        FrameLayout.LayoutParams params = new FrameLayout.LayoutParams(
            getWidth() > 0 ? cardWidth() : ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.WRAP_CONTENT,
            (atBottom ? Gravity.BOTTOM : Gravity.TOP) | Gravity.CENTER_HORIZONTAL);
        params.setMargins(margin, atBottom ? 0 : topMargin(), margin, atBottom ? bottomMargin() : 0);
        addView(card, params);
        getViewTreeObserver().addOnGlobalLayoutListener(layoutListener);
        card.setAlpha(0f);
        card.setTranslationY(animationOffset());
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

    void dismissSilently() {
        handler.removeCallbacks(timeout);
        getViewTreeObserver().removeOnGlobalLayoutListener(layoutListener);
        if (card != null) removeView(card);
        clearExitingCard();
        card = null;
        clearCardContentReferences();
        dismissed = null;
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
            private boolean trackingSwipe;
            private boolean swiping;

            @Override
            public boolean dispatchTouchEvent(MotionEvent event) {
                if (card != this) return false;
                handleCardTouch(this, event);
                int type = event.getActionMasked();
                float x = event.getX() + getX();
                float y = event.getY() + getY();
                if (type == MotionEvent.ACTION_DOWN) {
                    downX = x;
                    downY = y;
                    trackingSwipe = true;
                    swiping = false;
                } else if (type == MotionEvent.ACTION_POINTER_DOWN) {
                    trackingSwipe = false;
                    if (swiping) settleSwipe(this);
                }

                float distance = x - downX;
                if (type == MotionEvent.ACTION_MOVE && trackingSwipe) {
                    if (!swiping) {
                        float vertical = Math.abs(y - downY);
                        if (vertical > touchSlop && vertical >= Math.abs(distance)) {
                            trackingSwipe = false;
                        } else if (Math.abs(distance) > touchSlop) {
                            MotionEvent cancel = MotionEvent.obtain(event);
                            cancel.setAction(MotionEvent.ACTION_CANCEL);
                            super.dispatchTouchEvent(cancel);
                            cancel.recycle();
                            animate().withEndAction(null).cancel();
                            setTranslationY(0f);
                            swiping = true;
                        }
                    }
                    if (swiping) {
                        setTranslationX(distance);
                        float traveled = Math.abs(distance) / Math.max(1, getWidth());
                        setAlpha(1f - Math.min(0.55f, traveled));
                    }
                }
                if (!swiping) return super.dispatchTouchEvent(event);

                if (type == MotionEvent.ACTION_UP) {
                    float threshold = Math.min(getWidth() / 3f, dp(96));
                    if (trackingSwipe && Math.abs(distance) >= threshold) {
                        dismiss(distance);
                    } else {
                        settleSwipe(this);
                    }
                } else if (type == MotionEvent.ACTION_CANCEL) {
                    settleSwipe(this);
                }
                return true;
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

    private void handleCardTouch(View touchedCard, MotionEvent event) {
        if (card != touchedCard) return;
        if (event.getActionMasked() == MotionEvent.ACTION_DOWN) {
            handler.removeCallbacks(timeout);
            remainingTimeout = Math.max(0, timeoutAt - SystemClock.uptimeMillis());
        } else if (event.getActionMasked() == MotionEvent.ACTION_UP
            || event.getActionMasked() == MotionEvent.ACTION_CANCEL) {
            timeoutAt = SystemClock.uptimeMillis() + remainingTimeout;
            handler.postDelayed(timeout, remainingTimeout);
        }
    }

    private void dismiss() {
        dismiss(0f);
    }

    private void settleSwipe(MaterialCardView swipedCard) {
        if (ValueAnimator.areAnimatorsEnabled()) {
            swipedCard.animate().translationX(0f).alpha(1f).setDuration(150).start();
        } else {
            swipedCard.setTranslationX(0f);
            swipedCard.setAlpha(1f);
        }
    }

    private void dismiss(float swipeDistance) {
        handler.removeCallbacks(timeout);
        getViewTreeObserver().removeOnGlobalLayoutListener(layoutListener);
        MaterialCardView oldCard = card;
        card = null;
        clearCardContentReferences();
        Runnable onDismissed = dismissed;
        dismissed = null;
        Runnable complete = () -> {
            if (oldCard != null && oldCard.getParent() == this) removeView(oldCard);
            if (exitingCard == oldCard) exitingCard = null;
            exitFinished.run();
        };
        if (oldCard != null) {
            if (ValueAnimator.areAnimatorsEnabled()) {
                exitingCard = oldCard;
                ViewPropertyAnimator exit = oldCard.animate().alpha(0f).setDuration(120)
                    .withEndAction(complete);
                if (swipeDistance == 0f) {
                    exit.translationX(0f).translationY(animationOffset());
                } else {
                    float edge = swipeDistance < 0 ? -oldCard.getRight() : getWidth() - oldCard.getLeft();
                    exit.translationX(edge);
                }
                exit.start();
            } else {
                complete.run();
            }
        } else complete.run();
        if (onDismissed != null) onDismissed.run();
    }

    private void updateLayout() {
        if (card == null || getWidth() <= 0) return;
        FrameLayout.LayoutParams params = (FrameLayout.LayoutParams) card.getLayoutParams();
        int width = cardWidth();
        int top = atBottom ? 0 : topMargin();
        int bottom = atBottom ? bottomMargin() : 0;
        if (params.width != width || params.topMargin != top || params.bottomMargin != bottom) {
            params.width = width;
            params.topMargin = top;
            params.bottomMargin = bottom;
            card.setLayoutParams(params);
            return;
        }
        if (compactNaturalHeight == 0 && card.getChildAt(0) instanceof ScrollView) {
            ScrollView scroll = (ScrollView) card.getChildAt(0);
            if (cardContent.getHeight() > scroll.getHeight()) {
                compactNaturalHeight = cardContent.getHeight();
                card.setUseCompatPadding(false);
                arrangeFallbackContent();
            }
        }
        if (compactNaturalHeight == 0) return;
        int available = Math.max(0, getHeight() - top - bottom);
        int height = Math.min(compactNaturalHeight, available);
        if (params.height != height) {
            params.height = height;
            card.setLayoutParams(params);
        }
        keepCompactContentScrollable(available);
    }

    private int cardWidth() {
        return Math.max(1, Math.min(dp(640), getWidth() - dp(32)));
    }

    private int bottomMargin() {
        return dp(inContentSlot ? 8 : 16);
    }

    private int animationOffset() {
        return atBottom ? dp(8) : inContentSlot ? 0 : -dp(8);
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
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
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

    private void keepCompactContentScrollable(int available) {
        if (scrollsEntireCard) return;
        ViewGroup header = (ViewGroup) cardContent.getChildAt(0);
        MaterialButton action = actionRow == null ? null : (MaterialButton) header.getChildAt(0);
        int firstLineHeight = feedbackText.getLineHeight()
            + feedbackText.getCompoundPaddingTop() + feedbackText.getCompoundPaddingBottom();
        if (header.getMeasuredHeight() > 0 && available < header.getMeasuredHeight() + firstLineHeight) {
            scrollEntireFallback(action);
            return;
        }
        if (action == null || action.getLayout() == null || action.getHeight() <= 0) return;
        int lastLine = action.getLayout().getLineCount() - 1;
        boolean truncated = lastLine >= 0 && action.getLayout().getEllipsisCount(lastLine) > 0;
        if (!truncated && action.getLayout().getHeight() + action.getCompoundPaddingTop()
            + action.getCompoundPaddingBottom() <= action.getHeight()) return;
        scrollEntireFallback(action);
    }

    private void scrollEntireFallback(MaterialButton action) {
        scrollsEntireCard = true;
        if (action != null) {
            action.setMaxLines(Integer.MAX_VALUE);
            action.setEllipsize(null);
        }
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

    private int topMargin() {
        if (inContentSlot) return dp(8);
        View content = activity.findViewById(android.R.id.content);
        View appBar = findAppBar(content, content);
        if (appBar == null) appBar = activity.findViewById(R.id.toolbar);
        View tabs = activity.findViewById(R.id.gallery_tabs);
        int bottom = Math.max(layoutBottom(appBar, content), layoutBottom(tabs, content));
        return bottom > 0 ? bottom + dp(8) : dp(16);
    }

    private int layoutBottom(View view, View content) {
        if (view == null || !view.isShown() || view.getHeight() == 0) return 0;
        int bottom = view.getBottom();
        while (view.getParent() instanceof View && view.getParent() != content) {
            view = (View) view.getParent();
            bottom += view.getTop();
        }
        return bottom;
    }

    private View findAppBar(View view, View content) {
        if (view instanceof AppBarLayout && layoutBottom(view, content) > 0) return view;
        View best = null;
        if (view instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) view;
            int bottom = 0;
            for (int index = 0; index < group.getChildCount(); index++) {
                View found = findAppBar(group.getChildAt(index), content);
                int candidateBottom = layoutBottom(found, content);
                if (candidateBottom > bottom) {
                    bottom = candidateBottom;
                    best = found;
                }
            }
        }
        return best;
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
