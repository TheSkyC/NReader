package com.theskyc.nreader.components.views;

import android.content.Context;
import android.content.Intent;
import android.view.View;
import android.widget.ImageButton;
import android.widget.LinearLayout;
import android.widget.RadioGroup;
import android.widget.TextView;

import androidx.annotation.NonNull;

import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.google.android.material.slider.Slider;
import com.theskyc.nreader.AccountsActivity;
import com.theskyc.nreader.R;
import com.theskyc.nreader.api.components.Gallery;
import com.theskyc.nreader.async.downloader.DownloadGalleryV2;
import com.theskyc.nreader.components.feedback.FeedbackCenter;
import com.theskyc.nreader.components.feedback.FeedbackMessage;
import com.theskyc.nreader.settings.Global;

public class RangeSelector extends MaterialAlertDialogBuilder {
    private final Gallery gallery;
    private Slider startSlider, endSlider;

    public RangeSelector(@NonNull Context context, Gallery gallery) {
        super(context);
        this.gallery = gallery;
        View v = View.inflate(context, R.layout.range_selector, null);
        setView(v);
        if (Global.getTitleType() != null) setTitle(gallery.getTitle());
        LinearLayout l1 = v.findViewById(R.id.layout1);
        LinearLayout l2 = v.findViewById(R.id.layout2);
        applyLogic(l1, true);
        applyLogic(l2, false);
        RadioGroup modes = v.findViewById(R.id.download_mode_group);
        LinearLayout rangeGroup = v.findViewById(R.id.download_range_group);
        TextView hint = v.findViewById(R.id.download_mode_hint);
        RadioGroup scope = v.findViewById(R.id.download_scope_group);
        View archiveMode = v.findViewById(R.id.download_mode_archive);
        rangeGroup.setVisibility(View.GONE);
        v.findViewById(R.id.download_manage_accounts).setOnClickListener(view -> {
            Intent intent = new Intent(context, AccountsActivity.class);
            if (!(context instanceof android.app.Activity)) intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            context.startActivity(intent);
        });
        scope.setOnCheckedChangeListener((group, checkedId) -> {
            boolean selectedRange = checkedId == R.id.download_scope_selected;
            rangeGroup.setVisibility(selectedRange ? View.VISIBLE : View.GONE);
            if (selectedRange) {
                archiveMode.setEnabled(false);
                if (modes.getCheckedRadioButtonId() == R.id.download_mode_archive)
                    modes.check(R.id.download_mode_pages);
                hint.setText(R.string.download_mode_range_hint);
            } else {
                archiveMode.setEnabled(true);
                hint.setText(modes.getCheckedRadioButtonId() == R.id.download_mode_archive
                    ? R.string.download_mode_archive_hint : R.string.download_mode_pages_hint);
            }
        });
        modes.setOnCheckedChangeListener((group, checkedId) -> {
            boolean archiveSelected = checkedId == R.id.download_mode_archive;
            if (scope.getCheckedRadioButtonId() == R.id.download_scope_all)
                hint.setText(archiveSelected ? R.string.download_mode_archive_hint : R.string.download_mode_pages_hint);
        });
        scope.check(R.id.download_scope_all);
        modes.check(R.id.download_mode_pages);
        hint.setText(R.string.download_mode_pages_hint);
        setPositiveButton(R.string.ok, (dialog, which) -> {
            int start = Math.round(startSlider.getValue());
            int end = Math.round(endSlider.getValue());
            if (modes.getCheckedRadioButtonId() == R.id.download_mode_archive) {
                DownloadGalleryV2.downloadArchive(context, gallery);
            } else if (start <= end)
                DownloadGalleryV2.downloadRange(context, gallery, start, end);
            else
                FeedbackCenter.show(context, new FeedbackMessage(context.getString(R.string.invalid_range_selected),
                    FeedbackMessage.Category.WARNING, FeedbackMessage.Priority.ROUTINE,
                    "download-range-invalid", 3000, false, null, null));
        }).setNegativeButton(R.string.cancel, null);
        setCancelable(true);
    }

    private View.OnClickListener getPrevListener(Slider slider) {
        return v -> slider.setValue(Math.max(0, Math.round(slider.getValue()) - 1));
    }

    private View.OnClickListener getNextListener(Slider slider) {
        return v -> slider.setValue(Math.min(gallery.getPageCount() - 1,
            Math.round(slider.getValue()) + 1));
    }

    private Slider.OnChangeListener getSliderListener(TextView pages) {
        return (slider, value, fromUser) -> pages.setText(getContext().getString(
            R.string.page_format, Math.round(value) + 1, gallery.getPageCount()));
    }

    private void applyLogic(LinearLayout layout, boolean start) {
        ImageButton prev = layout.findViewById(R.id.prev);
        ImageButton next = layout.findViewById(R.id.next);
        TextView pages = layout.findViewById(R.id.pages);
        Slider slider = layout.findViewById(R.id.page_slider);
        int maxProgress = Math.max(0, gallery.getPageCount() - 1);
        slider.setValueTo(Math.max(1, maxProgress));
        slider.setEnabled(maxProgress > 0);
        slider.setContentDescription(getContext().getString(
            start ? R.string.start_page : R.string.end_page));
        slider.setLabelFormatter(value -> getContext().getString(R.string.display_integer, Math.round(value) + 1));
        slider.addOnChangeListener(getSliderListener(pages));
        prev.setOnClickListener(getPrevListener(slider));
        next.setOnClickListener(getNextListener(slider));
        slider.setValue(start ? 0 : maxProgress);
        pages.setText(getContext().getString(R.string.page_format,
            Math.round(slider.getValue()) + 1, gallery.getPageCount()));
        if (start) startSlider = slider;
        else endSlider = slider;
    }

}
