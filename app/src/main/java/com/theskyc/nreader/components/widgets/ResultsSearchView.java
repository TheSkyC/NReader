package com.theskyc.nreader.components.widgets;

import android.content.Context;
import android.util.AttributeSet;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewParent;

import androidx.activity.BackEventCompat;

import com.google.android.material.search.SearchView;
import com.theskyc.nreader.components.feedback.FeedbackCenter;

import java.util.LinkedHashMap;
import java.util.Map;

public class ResultsSearchView extends SearchView {
    private Runnable prepareResults;
    private final Map<View, Integer> feedbackAccessibility = new LinkedHashMap<>();
    private boolean modalAccessibilityActive;

    public ResultsSearchView(Context context, AttributeSet attrs) {
        super(context, attrs);
    }

    void setPrepareResults(Runnable prepareResults) {
        this.prepareResults = prepareResults;
    }

    @Override
    public void setModalForAccessibility(boolean modal) {
        if (modal && modalAccessibilityActive) {
            refreshFeedbackAccessibility();
            return;
        }
        clearFeedbackAccessibility();
        super.setModalForAccessibility(modal);
        modalAccessibilityActive = modal;
        if (modal) refreshFeedbackAccessibility();
    }

    public void refreshFeedbackAccessibility() {
        if (feedbackAccessibility == null || !modalAccessibilityActive) return;
        clearFeedbackAccessibility();
        View host = FeedbackCenter.accessibilityHostFor(this);
        if (host == null) return;
        View hidden = null;
        for (View current = host; current != null; ) {
            if (current.getImportantForAccessibility() == View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS) {
                hidden = current;
            }
            ViewParent parent = current.getParent();
            current = parent instanceof View ? (View) parent : null;
        }
        if (hidden == null) return;
        // Preserve the modal boundary while reopening only the path to the feedback host.
        View current = host;
        while (current != hidden) {
            if (current.getImportantForAccessibility() == View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS) {
                setFeedbackAccessibility(current, View.IMPORTANT_FOR_ACCESSIBILITY_NO);
            }
            ViewParent parent = current.getParent();
            if (!(parent instanceof ViewGroup)) return;
            ViewGroup group = (ViewGroup) parent;
            for (int index = 0; index < group.getChildCount(); index++) {
                View sibling = group.getChildAt(index);
                if (sibling != current) setFeedbackAccessibility(sibling,
                    View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);
            }
            current = group;
        }
        setFeedbackAccessibility(hidden, View.IMPORTANT_FOR_ACCESSIBILITY_NO);
    }

    public void clearFeedbackAccessibility() {
        if (feedbackAccessibility == null) return;
        for (Map.Entry<View, Integer> entry : feedbackAccessibility.entrySet()) {
            entry.getKey().setImportantForAccessibility(entry.getValue());
        }
        feedbackAccessibility.clear();
    }

    private void setFeedbackAccessibility(View view, int value) {
        if (view.getImportantForAccessibility() == value) return;
        feedbackAccessibility.put(view, view.getImportantForAccessibility());
        view.setImportantForAccessibility(value);
    }

    @Override
    public void show() {
        if (prepareResults == null) {
            super.show();
        } else if (!isShowing()) {
            prepareResults.run();
            setVisible(true);
            if (isAutoShowKeyboard()) requestFocusAndShowKeyboard();
        }
    }

    @Override
    public void hide() {
        if (prepareResults == null) {
            super.hide();
        } else if (isShowing()) {
            clearFocusAndHideKeyboard();
            setVisible(false);
        }
    }

    @Override
    public void startBackProgress(BackEventCompat event) {
        if (prepareResults == null) super.startBackProgress(event);
    }

    @Override
    public void updateBackProgress(BackEventCompat event) {
        if (prepareResults == null) super.updateBackProgress(event);
    }

    @Override
    public void cancelBackProgress() {
        if (prepareResults == null) super.cancelBackProgress();
    }

    @Override
    public void handleBackInvoked() {
        if (prepareResults == null) super.handleBackInvoked();
        else hide();
    }
}
