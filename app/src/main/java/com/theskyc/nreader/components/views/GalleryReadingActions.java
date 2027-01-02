package com.theskyc.nreader.components.views;

import android.content.Context;
import android.text.Layout;
import android.text.TextUtils;
import android.util.AttributeSet;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.widget.LinearLayout;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.annotation.StringRes;
import androidx.appcompat.widget.PopupMenu;
import androidx.core.content.ContextCompat;
import androidx.core.view.ViewCompat;

import com.google.android.material.button.MaterialButton;
import com.google.android.material.color.MaterialColors;
import com.google.android.material.progressindicator.CircularProgressIndicatorSpec;
import com.google.android.material.progressindicator.IndeterminateDrawable;
import com.google.android.material.shape.RelativeCornerSize;
import com.google.android.material.shape.ShapeAppearanceModel;
import com.theskyc.nreader.R;

import java.util.Collections;
import java.util.List;
import java.util.function.Consumer;

public final class GalleryReadingActions extends LinearLayout {
    public enum Action {
        RETRY_REFRESH(R.string.gallery_retry_refresh),
        START_FROM_BEGINNING(R.string.gallery_read_from_start),
        OPEN_LOCAL_COPY(R.string.gallery_open_local_copy);

        @StringRes
        private final int label;

        Action(@StringRes int label) {
            this.label = label;
        }
    }

    private static final RelativeCornerSize ROUND_END = new RelativeCornerSize(0.5f);

    private MaterialButton primary;
    private MaterialButton secondary;
    private View divider;
    private CircularProgressIndicatorSpec spinnerSpec;
    private IndeterminateDrawable<CircularProgressIndicatorSpec> spinner;
    private CharSequence primaryLabel = "";
    @Nullable private CharSequence shortLabel;
    private List<Action> actions = Collections.emptyList();
    @Nullable private Consumer<Action> onSecondaryAction;
    @Nullable private PopupMenu menu;
    private boolean spinning;

    public GalleryReadingActions(Context context, AttributeSet attrs) {
        super(context, attrs);
    }

    @Override
    protected void onFinishInflate() {
        super.onFinishInflate();
        primary = findViewById(R.id.gallery_read);
        secondary = findViewById(R.id.gallery_read_secondary);
        divider = findViewById(R.id.gallery_read_divider);
        spinnerSpec = new CircularProgressIndicatorSpec(getContext(), null, 0,
            com.google.android.material.R.style.Widget_Material3_CircularProgressIndicator_Small);
        spinnerSpec.indicatorSize = primary.getIconSize();
        spinnerSpec.indicatorInset = 0;
        spinner = IndeterminateDrawable.createCircularDrawable(getContext(), spinnerSpec);
        primary.setIconTint(null);
        secondary.setIconTint(secondary.getTextColors());
        secondary.setOnClickListener(view -> openSecondaryAction());
        updateCorners();
    }

    public void bind(@NonNull CharSequence label, @Nullable CharSequence compactLabel,
                     @Nullable Runnable onPrimaryAction, boolean showProgress,
                     @NonNull List<Action> secondaryActions, @NonNull Consumer<Action> onAction) {
        primaryLabel = label;
        shortLabel = compactLabel;
        if (!actions.equals(secondaryActions)) dismissMenu();
        actions = secondaryActions;
        onSecondaryAction = onAction;
        primary.setEnabled(onPrimaryAction != null);
        primary.setOnClickListener(onPrimaryAction == null ? null : view -> onPrimaryAction.run());
        primary.setContentDescription(label);
        ViewCompat.setStateDescription(primary, showProgress && onPrimaryAction != null
            ? getContext().getText(R.string.gallery_refreshing_details) : null);
        int spinnerColor = primary.isEnabled() ? primary.getCurrentTextColor()
            : MaterialColors.getColor(this, androidx.appcompat.R.attr.colorPrimary);
        if (spinning != showProgress || (showProgress && spinnerSpec.indicatorColors[0] != spinnerColor)) {
            spinning = showProgress;
            spinnerSpec.indicatorColors[0] = spinnerColor;
            primary.setIcon(spinning ? spinner : null);
            updateProgressAnimation(isShown() && getWindowVisibility() == VISIBLE);
        }
        requestLayout();
    }

    @Override
    protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
        int minTarget = dp(48);
        int width = MeasureSpec.getSize(widthMeasureSpec) - getPaddingStart() - getPaddingEnd();
        int dividerWidth = actions.isEmpty() ? 0 : divider.getLayoutParams().width;
        int primaryPadding = primary.getPaddingStart() + primary.getPaddingEnd();
        if (spinning) primaryPadding += primary.getIconSize() + primary.getIconPadding();
        int secondaryWidth = 0;
        CharSequence secondaryLabel = "";
        boolean useMenu = actions.size() > 1;
        if (actions.size() == 1) {
            secondaryLabel = getContext().getText(actions.get(0).label);
            int directWidth = Math.max(minTarget, textWidth(secondary, secondaryLabel)
                + secondary.getPaddingStart() + secondary.getPaddingEnd());
            CharSequence shorterPrimary = shortLabel == null ? primaryLabel : shortLabel;
            int neededPrimary = Math.max(minTarget, textWidth(primary, shorterPrimary) + primaryPadding);
            useMenu = neededPrimary + dividerWidth + directWidth > width;
            secondaryWidth = directWidth;
        }
        if (useMenu) secondaryWidth = minTarget;
        int primaryWidth = width - dividerWidth - secondaryWidth;
        setLabel(primary, shortLabel != null && textWidth(primary, primaryLabel) + primaryPadding > primaryWidth
            ? shortLabel : primaryLabel);
        setSecondaryAppearance(secondaryWidth, useMenu, secondaryLabel);

        int textHeight = Math.max(primary.getLineHeight(), secondary.getLineHeight());
        int rowHeight = Math.max(minTarget, textHeight + dp(20));
        super.onMeasure(widthMeasureSpec, MeasureSpec.makeMeasureSpec(rowHeight, MeasureSpec.EXACTLY));
    }

    private void setSecondaryAppearance(int width, boolean useMenu, CharSequence label) {
        boolean split = width > 0;
        if ((secondary.getVisibility() == VISIBLE) != split) {
            secondary.setVisibility(split ? VISIBLE : GONE);
            divider.setVisibility(split ? VISIBLE : GONE);
            updateCorners();
        }
        if (!split) return;
        secondary.getLayoutParams().width = width;
        setLabel(secondary, useMenu ? "" : label);
        if ((secondary.getIcon() != null) != useMenu) {
            secondary.setIcon(useMenu ? ContextCompat.getDrawable(getContext(), R.drawable.ic_comment_chevron_down) : null);
            secondary.setContentDescription(useMenu ? getContext().getText(R.string.gallery_more_reading_actions) : null);
            if (!useMenu) dismissMenu();
        }
    }

    private void openSecondaryAction() {
        if (actions.isEmpty() || onSecondaryAction == null) return;
        if (secondary.getIcon() == null) {
            onSecondaryAction.accept(actions.get(0));
            return;
        }
        dismissMenu();
        PopupMenu popup = new PopupMenu(getContext(), secondary, Gravity.END);
        for (Action action : actions) {
            popup.getMenu().add(action.label).setOnMenuItemClickListener(item -> {
                if (onSecondaryAction != null && actions.contains(action)) onSecondaryAction.accept(action);
                return true;
            });
        }
        popup.setOnDismissListener(dismissed -> {
            if (menu == dismissed) menu = null;
        });
        menu = popup;
        popup.show();
    }

    private void dismissMenu() {
        if (menu != null) menu.dismiss();
    }

    @Override
    public void onRtlPropertiesChanged(int layoutDirection) {
        super.onRtlPropertiesChanged(layoutDirection);
        if (primary != null) updateCorners();
    }

    private void updateCorners() {
        boolean split = secondary.getVisibility() == VISIBLE;
        boolean rtl = getLayoutDirection() == LAYOUT_DIRECTION_RTL;
        ShapeAppearanceModel.Builder primaryCorners = ShapeAppearanceModel.builder().setAllCornerSizes(ROUND_END);
        ShapeAppearanceModel.Builder secondaryCorners = ShapeAppearanceModel.builder().setAllCornerSizes(ROUND_END);
        if (split && rtl) {
            primaryCorners.setTopLeftCornerSize(0).setBottomLeftCornerSize(0);
            secondaryCorners.setTopRightCornerSize(0).setBottomRightCornerSize(0);
        } else if (split) {
            primaryCorners.setTopRightCornerSize(0).setBottomRightCornerSize(0);
            secondaryCorners.setTopLeftCornerSize(0).setBottomLeftCornerSize(0);
        }
        primary.setShapeAppearanceModel(primaryCorners.build());
        secondary.setShapeAppearanceModel(secondaryCorners.build());
    }

    @Override
    public void onVisibilityAggregated(boolean isVisible) {
        super.onVisibilityAggregated(isVisible);
        if (spinning) updateProgressAnimation(isVisible);
    }

    @Override
    protected void onDetachedFromWindow() {
        dismissMenu();
        spinner.hideNow();
        super.onDetachedFromWindow();
    }

    private void updateProgressAnimation(boolean visible) {
        if (spinning && visible && isAttachedToWindow()) spinner.setVisible(true, true);
        else spinner.hideNow();
    }

    private int dp(int value) {
        return Math.round(TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, value,
            getResources().getDisplayMetrics()));
    }

    private static int textWidth(MaterialButton button, CharSequence label) {
        return (int) Math.ceil(Layout.getDesiredWidth(label, button.getPaint()));
    }

    private static void setLabel(MaterialButton button, CharSequence label) {
        if (!TextUtils.equals(button.getText(), label)) button.setText(label);
    }
}
