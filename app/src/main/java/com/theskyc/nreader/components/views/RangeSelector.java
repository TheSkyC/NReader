// NReader modifications by TheSkyC (2026); see NOTICE.
package com.theskyc.nreader.components.views;

import android.content.Context;
import android.text.Editable;
import android.text.InputType;
import android.text.TextWatcher;
import android.text.method.DigitsKeyListener;
import android.view.View;
import android.view.WindowManager;
import android.view.inputmethod.InputMethodManager;
import android.widget.RadioGroup;
import android.widget.TextView;

import androidx.annotation.NonNull;

import com.google.android.material.bottomsheet.BottomSheetBehavior;
import com.google.android.material.bottomsheet.BottomSheetDialog;
import com.google.android.material.button.MaterialButton;
import com.google.android.material.checkbox.MaterialCheckBox;
import com.google.android.material.textfield.TextInputEditText;
import com.theskyc.nreader.R;
import com.theskyc.nreader.api.components.Gallery;
import com.theskyc.nreader.async.downloader.ArchiveRequestClient;
import com.theskyc.nreader.async.downloader.DownloadGalleryV2;
import com.theskyc.nreader.settings.DownloadPreferences;

public final class RangeSelector extends BottomSheetDialog {
    private final TextView title;
    private final TextView detail;
    private final RadioGroup choices;
    private final View archive;
    private final View range;
    private final TextInputEditText firstPage;
    private final TextInputEditText lastPage;
    private final TextView rangeError;
    private final MaterialCheckBox saveDefault;
    private final MaterialCheckBox hideOptions;
    private final MaterialButton download;
    private Gallery gallery;

    public RangeSelector(@NonNull Context context, @NonNull Gallery gallery) {
        this(context, gallery.getTitle());
        bindGallery(gallery);
    }

    public RangeSelector(@NonNull Context context, @NonNull String galleryTitle) {
        super(context);
        setContentView(R.layout.range_selector);
        getBehavior().setState(BottomSheetBehavior.STATE_EXPANDED);
        setTitle(R.string.download_gallery);
        title = findViewById(R.id.download_gallery_title);
        detail = findViewById(R.id.download_gallery_detail);
        choices = findViewById(R.id.download_choices);
        archive = findViewById(R.id.download_mode_archive);
        range = findViewById(R.id.download_range_group);
        firstPage = findViewById(R.id.download_first_page);
        lastPage = findViewById(R.id.download_last_page);
        DigitsKeyListener pageDigits = DigitsKeyListener.getInstance("0123456789"
            + context.getString(R.string.display_integer, 1234567890));
        firstPage.setKeyListener(pageDigits);
        firstPage.setRawInputType(InputType.TYPE_CLASS_NUMBER);
        lastPage.setKeyListener(pageDigits);
        lastPage.setRawInputType(InputType.TYPE_CLASS_NUMBER);
        rangeError = findViewById(R.id.download_range_error);
        saveDefault = findViewById(R.id.download_save_default);
        hideOptions = findViewById(R.id.download_hide_options);
        TextView hideOptionsSummary = findViewById(R.id.download_hide_options_summary);
        hideOptionsSummary.setText(context.getString(R.string.download_hide_options_summary,
            context.getString(R.string.settings), context.getString(R.string.settings_downloads)));
        hideOptions.setOnCheckedChangeListener((button, checked) ->
            hideOptionsSummary.setVisibility(checked ? View.VISIBLE : View.GONE));
        download = findViewById(R.id.download_submit);
        title.setText(galleryTitle);
        findViewById(R.id.download_cancel).setOnClickListener(view -> cancel());
        getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE
            | WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN);
        choices.setOnCheckedChangeListener((group, checked) -> {
            saveDefault.setChecked(false);
            if (checked != R.id.download_scope_selected) {
                View focused = range.findFocus();
                if (focused != null) {
                    InputMethodManager keyboard = getContext().getSystemService(InputMethodManager.class);
                    if (keyboard != null) keyboard.hideSoftInputFromWindow(focused.getWindowToken(), 0);
                    focused.clearFocus();
                }
            }
            updateSelection();
        });
        TextWatcher onPageChanged = new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence text, int start, int count, int after) { }
            @Override public void onTextChanged(CharSequence text, int start, int before, int count) {
                updateSelection();
            }
            @Override public void afterTextChanged(Editable text) { }
        };
        firstPage.addTextChangedListener(onPageChanged);
        lastPage.addTextChangedListener(onPageChanged);
        download.setOnClickListener(view -> enqueue());
    }

    public void bindGallery(@NonNull Gallery gallery) {
        this.gallery = gallery;
        Context context = getContext();
        int pages = gallery.getPageCount();
        title.setText(gallery.getTitle());
        detail.setText(context.getResources().getQuantityString(R.plurals.download_total_pages, pages, pages));
        firstPage.setText(context.getString(R.string.display_integer, 1));
        lastPage.setText(context.getString(R.string.display_integer, pages));
        findViewById(R.id.download_scope_selected).setEnabled(pages > 1);
        archive.setEnabled(ArchiveRequestClient.canRequestArchive(context));
        int defaultChoice = archive.isEnabled() && DownloadPreferences.prefersZip(context)
            ? R.id.download_mode_archive : R.id.download_scope_all;
        choices.setVisibility(View.VISIBLE);
        choices.check(defaultChoice);
        download.setVisibility(View.VISIBLE);
        hideOptions.setVisibility(DownloadPreferences.showOptions(context) ? View.VISIBLE : View.GONE);
        findViewById(R.id.download_loading).setVisibility(View.GONE);
        updateSelection();
    }

    private void updateSelection() {
        if (gallery == null) return;
        int choice = choices.getCheckedRadioButtonId();
        boolean selectedRange = choice == R.id.download_scope_selected;
        boolean zip = choice == R.id.download_mode_archive;
        range.setVisibility(selectedRange ? View.VISIBLE : View.GONE);
        saveDefault.setVisibility(selectedRange || zip == DownloadPreferences.prefersZip(getContext())
            ? View.GONE : View.VISIBLE);

        Context context = getContext();
        int pages = gallery.getPageCount();
        int first = page(firstPage);
        int last = page(lastPage);
        boolean valid = !selectedRange || validRange(first, last, pages);
        boolean showError = selectedRange && !valid && firstPage.length() > 0 && lastPage.length() > 0;
        rangeError.setVisibility(showError ? View.VISIBLE : View.GONE);
        if (showError) rangeError.setText(context.getString(R.string.download_invalid_pages, pages));
        download.setEnabled(valid);
        if (zip) download.setText(R.string.download_mode_archive);
        else if (!valid) download.setText(R.string.start_download);
        else {
            int count = selectedRange ? last - first + 1 : pages;
            download.setText(context.getResources().getQuantityString(
                selectedRange ? R.plurals.download_selected_count : R.plurals.download_all_count, count, count));
        }
    }

    private void enqueue() {
        if (gallery == null) return;
        int choice = choices.getCheckedRadioButtonId();
        boolean selectedRange = choice == R.id.download_scope_selected;
        boolean zip = choice == R.id.download_mode_archive;
        Context context = getContext();
        if (zip && !ArchiveRequestClient.canRequestArchive(context)) {
            archive.setEnabled(false);
            choices.check(R.id.download_scope_all);
            return;
        }
        int first = selectedRange ? page(firstPage) : 1;
        int last = selectedRange ? page(lastPage) : gallery.getPageCount();
        if (!validRange(first, last, gallery.getPageCount())) return;
        if (!selectedRange && saveDefault.isShown() && saveDefault.isChecked())
            DownloadPreferences.setDefaultMethod(context, zip ? DownloadPreferences.ZIP : DownloadPreferences.PAGES);
        if (hideOptions.isShown() && hideOptions.isChecked()) DownloadPreferences.setShowOptions(context, false);
        if (zip) DownloadGalleryV2.downloadArchive(context, gallery);
        else DownloadGalleryV2.downloadRange(context, gallery, first - 1, last - 1);
        dismiss();
    }

    private static boolean validRange(int first, int last, int pages) {
        return first >= 1 && first <= last && last <= pages;
    }

    private static int page(TextInputEditText input) {
        try {
            return Integer.parseInt(input.getText().toString());
        } catch (NumberFormatException exception) {
            return 0;
        }
    }
}
