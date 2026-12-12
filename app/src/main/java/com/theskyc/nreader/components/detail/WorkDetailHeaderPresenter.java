// NReader modifications by TheSkyC (2026); see NOTICE.
package com.theskyc.nreader.components.detail;

import android.view.View;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.google.android.material.button.MaterialButton;
import com.theskyc.nreader.R;

/** Binds the shared header's normalized presentation without source-specific rendering. */
public final class WorkDetailHeaderPresenter {
    private WorkDetailHeaderPresenter() { }

    public static void bind(@NonNull View header, @NonNull WorkDetailHeaderPresentation presentation) {
        bindTitle(header, presentation.title());
        bindFacts(header, presentation.facts());
        bindActions(header, presentation.primaryAction(), presentation.secondaryAction(),
            presentation.primaryLoading());
    }

    public static void bindTitle(@NonNull View header, @NonNull CharSequence title) {
        TextView titleView = header.findViewById(R.id.gallery_title);
        if (titleView != null) titleView.setText(title);
    }

    public static void bindActions(@NonNull View header,
                                   @Nullable WorkDetailHeaderPresentation.Action primary,
                                   @Nullable WorkDetailHeaderPresentation.Action secondary,
                                   boolean primaryLoading) {
        bindAction(header, R.id.gallery_read, primary);
        bindAction(header, R.id.gallery_read_from_start, secondary);
        View loading = header.findViewById(R.id.gallery_read_loading);
        if (loading != null) loading.setVisibility(primaryLoading ? View.VISIBLE : View.GONE);
    }

    private static void bindFacts(@NonNull View header, @Nullable CharSequence facts) {
        TextView view = header.findViewById(R.id.gallery_work_facts);
        if (view == null) return;
        if (facts == null || facts.length() == 0) {
            view.setText(null);
            view.setVisibility(View.GONE);
        } else {
            view.setText(facts);
            view.setVisibility(View.VISIBLE);
        }
    }

    private static void bindAction(@NonNull View header, int viewId,
                                   @Nullable WorkDetailHeaderPresentation.Action action) {
        MaterialButton button = header.findViewById(viewId);
        if (button == null) return;
        if (action == null) {
            button.setVisibility(View.GONE);
            button.setOnClickListener(null);
            return;
        }
        button.setVisibility(View.VISIBLE);
        button.setText(action.label());
        button.setContentDescription(action.contentDescription());
        button.setEnabled(action.enabled());
        button.setOnClickListener(action.listener());
    }
}
