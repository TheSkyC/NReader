package com.theskyc.nreader.components.reader;

import android.app.Activity;
import android.content.SharedPreferences;
import android.content.res.Configuration;
import android.text.TextUtils;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.activity.OnBackPressedCallback;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.widget.PopupMenu;
import androidx.core.view.ViewCompat;

import com.google.android.material.bottomsheet.BottomSheetBehavior;
import com.google.android.material.bottomsheet.BottomSheetDialog;
import com.google.android.material.button.MaterialButton;
import com.google.android.material.button.MaterialButtonToggleGroup;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.google.android.material.slider.Slider;
import com.theskyc.nreader.R;

import java.util.Objects;

public final class ReaderStatusPositionEditor {
    private static final int[] ITEM_BUTTONS = {
        R.id.reader_status_position_time, R.id.reader_status_position_battery, R.id.reader_status_position_progress
    };
    private static final int[] ITEM_NAMES = {
        R.string.reader_status_time, R.string.reader_status_battery, R.string.reader_status_progress_short
    };
    private static final int[] CORNER_BUTTONS = {
        R.id.reader_status_corner_top_left, R.id.reader_status_corner_top_right,
        R.id.reader_status_corner_bottom_left, R.id.reader_status_corner_bottom_right
    };

    private final Activity activity;
    private final BottomSheetDialog dialog;
    private final SharedPreferences preferences;
    private final ReaderStatusSettings original;
    private final ReaderStatusPositionPreview previewFrame;
    private final ReaderStatusOverlayView preview;
    private final MaterialButtonToggleGroup itemGroup;
    private final Slider horizontal;
    private final Slider vertical;
    private final TextView horizontalLabel;
    private final TextView verticalLabel;
    private final TextView hint;
    private final View safeAreaHint;
    private final TextView mode;
    private final TextView overlap;
    private final View overlapPanel;
    private final MaterialButton resolveOverlap;
    private final MaterialButton reset;
    private int selected = ReaderStatusSettings.ITEM_TIME;

    private ReaderStatusPositionEditor(Activity activity, SharedPreferences preferences) {
        this.activity = activity;
        this.preferences = preferences;
        original = ReaderStatusSettings.load(preferences);
        dialog = new BottomSheetDialog(activity);
        dialog.setContentView(R.layout.reader_status_position_sheet);
        dialog.setCanceledOnTouchOutside(false);
        ViewCompat.setAccessibilityHeading(view(R.id.reader_status_position_title), true);
        ViewCompat.setAccessibilityHeading(view(R.id.reader_status_corner_heading), true);

        previewFrame = view(R.id.reader_status_position_preview_frame);
        preview = view(R.id.reader_status_position_preview);
        itemGroup = view(R.id.reader_status_position_item_group);
        horizontal = view(R.id.reader_status_position_horizontal);
        vertical = view(R.id.reader_status_position_vertical);
        horizontalLabel = view(R.id.reader_status_position_horizontal_value);
        verticalLabel = view(R.id.reader_status_position_vertical_value);
        hint = view(R.id.reader_status_position_hint);
        safeAreaHint = view(R.id.reader_status_position_safe_area);
        mode = view(R.id.reader_status_position_mode);
        overlap = view(R.id.reader_status_overlap);
        overlapPanel = view(R.id.reader_status_overlap_panel);
        resolveOverlap = view(R.id.reader_status_resolve_overlap);
        reset = view(R.id.reader_status_reset_selected);
        horizontal.setLayoutDirection(View.LAYOUT_DIRECTION_LTR);
    }

    public static void show(@NonNull Activity activity, @NonNull SharedPreferences preferences,
                            @Nullable ReaderStatusOverlayController source, @NonNull Runnable onSaved) {
        new ReaderStatusPositionEditor(activity, preferences).show(source, onSaved);
    }

    private void show(@Nullable ReaderStatusOverlayController source, Runnable onSaved) {
        ReaderStatusOverlayView.PositionListener listener = new ReaderStatusOverlayView.PositionListener() {
            @Override
            public void onSelected(int item) {
                itemGroup.check(ITEM_BUTTONS[item]);
            }

            @Override
            public void onTouchFinished() {
                updateControls();
            }
        };
        if (source != null) {
            source.copyPreviewStateTo(preview, listener);
        } else {
            preview.setSettings(original);
            preview.setTimeValue(android.text.format.DateFormat.getTimeFormat(activity).format(new java.util.Date()));
            preview.setBatteryValue(76, false);
            preview.setProgressValue(12, 48);
            preview.setEditorMode(true, listener);
        }

        bindSlider(horizontal, true);
        bindSlider(vertical, false);
        for (int id : ITEM_BUTTONS) {
            MaterialButton button = view(id);
            button.setMaxLines(2);
            button.setEllipsize(TextUtils.TruncateAt.END);
        }
        itemGroup.addOnButtonCheckedListener((group, checkedId, checked) -> {
            if (!checked) return;
            for (int item = 0; item < ITEM_BUTTONS.length; item++) {
                if (ITEM_BUTTONS[item] == checkedId) {
                    select(item);
                    break;
                }
            }
        });
        for (int corner = 0; corner < CORNER_BUTTONS.length; corner++) {
            final int position = corner;
            view(CORNER_BUTTONS[corner]).setOnClickListener(ignored ->
                moveSelected(position % 2, position / 2));
        }

        LinearLayout topCorners = view(R.id.reader_status_corners_top);
        LinearLayout bottomCorners = view(R.id.reader_status_corners_bottom);
        LinearLayout corners = view(R.id.reader_status_corners);
        corners.addOnLayoutChangeListener((view, left, top, right, bottom, oldLeft, oldTop, oldRight, oldBottom) ->
            layoutCorners(corners, topCorners, bottomCorners));
        preview.addOnLayoutChangeListener((view, left, top, right, bottom, oldLeft, oldTop, oldRight, oldBottom) ->
            updateControls());

        MaterialButton fine = view(R.id.reader_status_fine_toggle);
        MaterialButton presets = view(R.id.reader_status_layout_presets);
        LinearLayout actions = view(R.id.reader_status_position_actions);
        actions.addOnLayoutChangeListener((view, left, top, right, bottom, oldLeft, oldTop, oldRight, oldBottom) ->
            layoutActions(actions, presets, fine));
        View finePanel = view(R.id.reader_status_fine_panel);
        fine.setOnClickListener(ignored -> {
            boolean expand = finePanel.getVisibility() != View.VISIBLE;
            finePanel.setVisibility(expand ? View.VISIBLE : View.GONE);
            fine.setText(expand ? R.string.reader_status_position_hide_fine : R.string.reader_status_position_fine);
        });
        reset.setOnClickListener(ignored -> {
            preview.clearEditorPosition(selected);
            updateControls();
        });
        resolveOverlap.setOnClickListener(ignored -> resolveOverlap());
        configureSampleToggle();
        presets.setOnClickListener(ignored -> showPresets());
        view(R.id.reader_status_position_more).setOnClickListener(this::showMore);
        view(R.id.reader_status_position_done).setOnClickListener(ignored -> {
            save();
            onSaved.run();
            dialog.dismiss();
        });

        dialog.getOnBackPressedDispatcher().addCallback(new OnBackPressedCallback(true) {
            @Override
            public void handleOnBackPressed() {
                requestClose();
            }
        });
        dialog.setOnShowListener(ignored -> {
            BottomSheetBehavior<?> behavior = dialog.getBehavior();
            behavior.setDraggable(false);
            behavior.setState(BottomSheetBehavior.STATE_EXPANDED);
        });
        dialog.setOnDismissListener(ignored -> {
            if (source != null) source.setPositionPreview(null, null);
        });
        if (source != null) source.setPositionPreview(previewFrame, preview);
        dialog.show();
        select(selected);
    }

    private void layoutActions(LinearLayout actions, MaterialButton presets, MaterialButton fine) {
        int width = actions.getWidth();
        if (width == 0) return;
        int presetsWidth = labelWidth(presets, R.string.reader_status_layout_presets);
        int fineWidth = Math.max(labelWidth(fine, R.string.reader_status_position_fine),
            labelWidth(fine, R.string.reader_status_position_hide_fine));
        boolean stacked = 2 * Math.max(presetsWidth, fineWidth) > width;
        int orientation = stacked ? LinearLayout.VERTICAL : LinearLayout.HORIZONTAL;
        if (actions.getOrientation() == orientation) return;
        actions.setOrientation(orientation);
        for (MaterialButton button : new MaterialButton[]{presets, fine}) {
            LinearLayout.LayoutParams params = (LinearLayout.LayoutParams) button.getLayoutParams();
            params.width = stacked ? LinearLayout.LayoutParams.MATCH_PARENT : 0;
            params.weight = stacked ? 0f : 1f;
            button.setLayoutParams(params);
        }
    }

    private int labelWidth(MaterialButton button, int label) {
        return (int) Math.ceil(button.getPaint().measureText(activity.getString(label)))
            + button.getPaddingLeft() + button.getPaddingRight();
    }

    private void layoutCorners(LinearLayout corners, LinearLayout top, LinearLayout bottom) {
        int margin = Math.round(8 * corners.getResources().getDisplayMetrics().density);
        int available = corners.getWidth();
        if (available == 0) return;
        int widest = 0;
        for (int id : CORNER_BUTTONS) {
            MaterialButton button = view(id);
            widest = Math.max(widest, (int) Math.ceil(button.getPaint().measureText(button.getText().toString()))
                + button.getPaddingLeft() + button.getPaddingRight());
        }
        boolean singleRow = (widest * 4 + margin * 3) <= available;
        if ((bottom.getVisibility() == View.GONE) == singleRow) return;
        LinearLayout destination = singleRow ? top : bottom;
        for (int index = 2; index < CORNER_BUTTONS.length; index++) {
            View button = view(CORNER_BUTTONS[index]);
            ((LinearLayout) button.getParent()).removeView(button);
            destination.addView(button);
        }
        bottom.setVisibility(singleRow ? View.GONE : View.VISIBLE);
        for (int index = 0; index < CORNER_BUTTONS.length; index++) {
            View button = view(CORNER_BUTTONS[index]);
            LinearLayout.LayoutParams params = (LinearLayout.LayoutParams) button.getLayoutParams();
            params.setMarginEnd(index == 3 || (!singleRow && index == 1) ? 0 : margin);
            button.setLayoutParams(params);
        }
    }

    private void bindSlider(Slider slider, boolean horizontalAxis) {
        slider.setValueFrom(0);
        slider.setValueTo(100);
        slider.setStepSize(1);
        slider.addOnChangeListener((control, value, fromUser) -> {
            if (!fromUser) return;
            float[] current = preview.normalizedPositionFor(selected);
            moveSelected(horizontalAxis ? value / 100f : current[0],
                horizontalAxis ? current[1] : value / 100f);
        });
    }

    private void select(int item) {
        selected = item;
        preview.setSelectedItem(item);
        updateControls();
    }

    private void moveSelected(float x, float y) {
        preview.setPosition(selected, x, y);
        updateControls();
    }

    private void updateControls() {
        if (preview.isEditingWithTouch()) return;
        CharSequence name = activity.getText(ITEM_NAMES[selected]);
        hint.setText(preview.isEnabledInReader(selected) ? activity.getText(R.string.reader_status_position_drag)
            : activity.getString(R.string.reader_status_position_hidden, name));
        safeAreaHint.setVisibility(preview.hasReservedPlacementArea() ? View.VISIBLE : View.GONE);
        reset.setText(activity.getString(R.string.reader_status_reset_named, name));
        boolean custom = preview.editorPositionFor(selected).custom;
        reset.setEnabled(custom);
        mode.setVisibility(custom ? View.GONE : View.VISIBLE);

        float[] coordinates = preview.normalizedPositionFor(selected);
        int x = Math.round(Math.max(0f, Math.min(1f, coordinates[0])) * 100);
        int y = Math.round(Math.max(0f, Math.min(1f, coordinates[1])) * 100);
        horizontal.setValue(x);
        vertical.setValue(y);
        horizontalLabel.setText(custom ? activity.getString(R.string.reader_status_position_horizontal_value, x)
            : activity.getText(R.string.reader_status_position_horizontal));
        verticalLabel.setText(custom ? activity.getString(R.string.reader_status_position_vertical_value, y)
            : activity.getText(R.string.reader_status_position_vertical));
        updateOverlap();
    }

    private void updateOverlap() {
        int[] items = preview.overlappingItems();
        overlapPanel.setVisibility(items == null ? View.GONE : View.VISIBLE);
        resolveOverlap.setEnabled(true);
        if (items == null) return;
        String warning = activity.getString(R.string.reader_status_overlap_named,
            activity.getText(ITEM_NAMES[items[0]]), activity.getText(ITEM_NAMES[items[1]]));
        if (!warning.contentEquals(overlap.getText())) overlap.setText(warning);
    }

    private void resolveOverlap() {
        int[] items = preview.overlappingItems();
        if (items == null) return;
        ReaderStatusSettings.Position position = preview.freePositionFor(items[0]);
        if (position == null) {
            overlap.setText(R.string.reader_status_overlap_no_space);
            resolveOverlap.setEnabled(false);
            return;
        }
        preview.setPosition(items[0], position.x, position.y);
        itemGroup.check(ITEM_BUTTONS[items[0]]);
        updateControls();
    }

    private void showMore(View anchor) {
        PopupMenu menu = new PopupMenu(dialog.getContext(), anchor);
        menu.getMenu().add(R.string.reader_status_reset_all).setOnMenuItemClickListener(item -> {
            restoreDefaults();
            return true;
        });
        menu.show();
    }

    private void configureSampleToggle() {
        MaterialButton toggle = view(R.id.reader_status_sample_toggle);
        boolean deviceDark = (activity.getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK)
            == Configuration.UI_MODE_NIGHT_YES;
        previewFrame.setDarkSample(deviceDark);
        toggle.setText(deviceDark ? R.string.reader_status_sample_light : R.string.reader_status_sample_dark);
        toggle.setOnClickListener(ignored -> {
            boolean dark = !previewFrame.isDarkSample();
            previewFrame.setDarkSample(dark);
            toggle.setText(dark ? R.string.reader_status_sample_light : R.string.reader_status_sample_dark);
        });
    }

    private void showPresets() {
        CharSequence[] labels = {
            activity.getText(R.string.reader_status_layout_default),
            activity.getText(R.string.reader_status_layout_top),
            activity.getText(R.string.reader_status_layout_bottom)
        };
        new MaterialAlertDialogBuilder(dialog.getContext())
            .setTitle(R.string.reader_status_layout_presets)
            .setItems(labels, (choice, index) -> {
                if (index == 0) {
                    restoreDefaults();
                } else {
                    preview.arrangeOnEdge(index == 2);
                    updateControls();
                }
            })
            .setNegativeButton(R.string.cancel, null)
            .show();
    }

    private void restoreDefaults() {
        for (int index = 0; index < ITEM_BUTTONS.length; index++) preview.clearEditorPosition(index);
        updateControls();
    }

    private void requestClose() {
        for (int item = 0; item < ITEM_BUTTONS.length; item++) {
            if (!changed(item)) continue;
            new MaterialAlertDialogBuilder(dialog.getContext())
                .setMessage(R.string.reader_status_position_discard_prompt)
                .setNegativeButton(R.string.reader_status_position_keep_editing, null)
                .setPositiveButton(R.string.reader_status_position_discard, (confirmation, which) -> dialog.dismiss())
                .show();
            return;
        }
        dialog.dismiss();
    }

    private boolean changed(int item) {
        ReaderStatusSettings.Position before = original.positionFor(item);
        ReaderStatusSettings.Position after = preview.editorPositionFor(item);
        return before.custom != after.custom || (after.custom && (before.x != after.x || before.y != after.y));
    }

    private void save() {
        SharedPreferences.Editor editor = preferences.edit();
        for (int item = 0; item < ITEM_BUTTONS.length; item++) {
            if (changed(item)) ReaderStatusSettings.writePosition(editor, item, preview.editorPositionFor(item));
        }
        editor.apply();
    }

    private <T extends View> T view(int id) {
        return Objects.requireNonNull(dialog.findViewById(id));
    }
}
