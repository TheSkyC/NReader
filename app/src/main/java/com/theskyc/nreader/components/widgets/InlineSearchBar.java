package com.theskyc.nreader.components.widgets;

import android.content.Context;
import android.content.res.ColorStateList;
import android.text.Editable;
import android.util.AttributeSet;
import android.util.TypedValue;
import android.view.View;
import android.view.ViewGroup;
import android.view.inputmethod.InputMethodManager;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.TextView;

import androidx.appcompat.widget.AppCompatEditText;

import com.google.android.material.color.MaterialColors;
import com.google.android.material.search.SearchBar;
import com.theskyc.nreader.R;

/** A toolbar whose search field remains in place while editing. */
public class InlineSearchBar extends SearchBar {
    private final EditText editor;

    public InlineSearchBar(Context context, AttributeSet attrs) {
        super(context, attrs);
        TextView label = getTextView();
        FrameLayout labelContainer = (FrameLayout) label.getParent();
        label.setVisibility(GONE);
        ViewGroup.LayoutParams containerParams = labelContainer.getLayoutParams();
        containerParams.width = ViewGroup.LayoutParams.MATCH_PARENT;
        labelContainer.setLayoutParams(containerParams);

        editor = new AppCompatEditText(getContext());
        editor.setSingleLine(true);
        editor.setBackground(null);
        editor.setPadding(0, 0, 0, 0);
        editor.setTextColor(MaterialColors.getColor(this, com.google.android.material.R.attr.colorOnSurface));
        editor.setHintTextColor(ColorStateList.valueOf(MaterialColors.getColor(this,
            com.google.android.material.R.attr.colorOnSurfaceVariant)));
        editor.setTextSize(TypedValue.COMPLEX_UNIT_PX, label.getTextSize());
        editor.setTypeface(label.getTypeface());
        editor.setHint(getHint());
        editor.setFocusable(false);
        editor.setOnClickListener(view -> show());
        FrameLayout.LayoutParams params = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.WRAP_CONTENT);
        labelContainer.addView(editor, params);
        setOnClickListener(view -> show());
        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
    }

    public void setBackAction(Runnable action) {
        setNavigationIcon(R.drawable.ic_arrow_back);
        setNavigationContentDescription(androidx.appcompat.R.string.abc_action_bar_up_description);
        setNavigationOnClickListener(view -> action.run());
    }

    public EditText getEditText() {
        return editor;
    }

    public Editable getQuery() {
        return editor.getText();
    }

    public void setQuery(CharSequence query) {
        if (!android.text.TextUtils.equals(editor.getText(), query)) editor.setText(query);
    }

    public boolean isEditing() {
        return editor.hasFocus();
    }

    public void show() {
        if (!editor.isEnabled()) return;
        editor.setFocusableInTouchMode(true);
        if (!editor.requestFocus()) return;
        editor.post(() -> {
            if (!editor.hasFocus() || !editor.isAttachedToWindow()) return;
            InputMethodManager imm = (InputMethodManager) getContext().getSystemService(Context.INPUT_METHOD_SERVICE);
            if (imm != null) imm.showSoftInput(editor, InputMethodManager.SHOW_IMPLICIT);
        });
    }

    public void hide() {
        InputMethodManager imm = (InputMethodManager) getContext().getSystemService(Context.INPUT_METHOD_SERVICE);
        if (imm != null && editor.getWindowToken() != null) imm.hideSoftInputFromWindow(editor.getWindowToken(), 0);
        editor.setFocusable(false);
    }
}
