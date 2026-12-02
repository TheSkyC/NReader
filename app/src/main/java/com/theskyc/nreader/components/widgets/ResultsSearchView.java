package com.theskyc.nreader.components.widgets;

import android.content.Context;
import android.content.res.ColorStateList;
import android.util.AttributeSet;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewParent;
import android.view.inputmethod.InputMethodManager;
import android.widget.EditText;
import android.widget.TextView;

import com.google.android.material.search.SearchBar;
import com.google.android.material.search.SearchView;
import com.google.android.material.color.MaterialColors;
import com.theskyc.nreader.components.feedback.FeedbackCenter;

import java.util.LinkedHashMap;
import java.util.Map;

public class ResultsSearchView extends SearchView {
    private static final int INLINE_EDITOR_START_DP = 52;
    private static final int INLINE_EDITOR_END_DP = 166;
    private boolean inlineEditorAttached;
    private boolean inlineEditorActive;
    private View inlineEditor;
    private TextView searchLabel;
    private final Map<View, Integer> feedbackAccessibility = new LinkedHashMap<>();
    private boolean modalAccessibilityActive;

    public ResultsSearchView(Context context, AttributeSet attrs) {
        super(context, attrs);
    }

    @Override
    public void setupWithSearchBar(SearchBar searchBar) {
        super.setupWithSearchBar(searchBar);
        if (inlineEditorAttached) return;

        TextView label = searchBar.getTextView();
        searchLabel = label;
        label.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        label.setVisibility(View.INVISIBLE);

        View editText = getEditText();
        ViewParent parent = editText.getParent();
        if (!(parent instanceof ViewGroup)) return;
        ((ViewGroup) parent).removeView(editText);

        SearchBar.LayoutParams layoutParams = new SearchBar.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.MATCH_PARENT);
        layoutParams.gravity = android.view.Gravity.CENTER_VERTICAL;
        searchBar.addView(editText, layoutParams);
        EditText input = (EditText) editText;
        input.setBackground(null);
        input.setTextColor(MaterialColors.getColor(searchBar, com.google.android.material.R.attr.colorOnSurface));
        input.setHintTextColor(ColorStateList.valueOf(MaterialColors.getColor(searchBar,
            com.google.android.material.R.attr.colorOnSurfaceVariant)));
        input.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, label.getTextSize());
        input.setTypeface(label.getTypeface());
        editText.setAlpha(1f);
        editText.setVisibility(View.VISIBLE);
        editText.setOnClickListener(view -> show());
        inlineEditor = editText;
        searchBar.addOnLayoutChangeListener((view, left, top, right, bottom,
                                             oldLeft, oldTop, oldRight, oldBottom) -> updateInlineEditorBounds(searchBar));
        updateInlineEditorBounds(searchBar);
        setVisibility(View.GONE);
        inlineEditorAttached = true;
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
        if (!inlineEditorAttached) {
            super.show();
            return;
        }
        inlineEditorActive = true;
        EditText input = getEditText();
        input.requestFocus();
        input.postDelayed(() -> {
            if (inlineEditorAttached && input.hasFocus()) {
                InputMethodManager inputMethodManager = (InputMethodManager) getContext()
                    .getSystemService(Context.INPUT_METHOD_SERVICE);
                if (inputMethodManager != null) {
                    inputMethodManager.showSoftInput(input, InputMethodManager.SHOW_IMPLICIT);
                }
            }
        }, 100L);
    }

    @Override
    public void hide() {
        if (!inlineEditorAttached) {
            super.hide();
            return;
        }
        inlineEditorActive = false;
        EditText input = getEditText();
        input.clearFocus();
        InputMethodManager inputMethodManager = (InputMethodManager) getContext()
            .getSystemService(Context.INPUT_METHOD_SERVICE);
        if (inputMethodManager != null && input.getWindowToken() != null) {
            inputMethodManager.hideSoftInputFromWindow(input.getWindowToken(), 0);
        }
    }

    @Override
    public boolean isShowing() {
        return inlineEditorAttached ? inlineEditorActive : super.isShowing();
    }

    private void updateInlineEditorBounds(SearchBar searchBar) {
        if (inlineEditor == null || searchBar.getWidth() == 0) return;
        ViewGroup.LayoutParams params = inlineEditor.getLayoutParams();
        int width = Math.max(0, searchBar.getWidth() - dp(INLINE_EDITOR_END_DP));
        int height = searchLabel.getHeight();
        if (width <= 0 || height <= 0) return;
        if (params.width != width || params.height != height) {
            params.width = width;
            params.height = height;
            inlineEditor.setLayoutParams(params);
        }
        inlineEditor.setTranslationX(dp(INLINE_EDITOR_START_DP));
        inlineEditor.setTranslationY(searchLabel.getTop() - inlineEditor.getTop());
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }
}
