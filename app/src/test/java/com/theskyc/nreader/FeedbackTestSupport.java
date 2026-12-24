package com.theskyc.nreader;

import android.text.TextUtils;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

import androidx.annotation.Nullable;

import com.google.android.material.button.MaterialButton;

public final class FeedbackTestSupport {
    private FeedbackTestSupport() { }

    @Nullable
    public static TextView findText(View root, CharSequence text) {
        if (root instanceof TextView && TextUtils.equals(text, ((TextView) root).getText())) {
            return (TextView) root;
        }
        if (root instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) root;
            for (int index = 0; index < group.getChildCount(); index++) {
                TextView found = findText(group.getChildAt(index), text);
                if (found != null) return found;
            }
        }
        return null;
    }

    @Nullable
    public static MaterialButton findButton(View root, CharSequence text) {
        if (root instanceof MaterialButton && TextUtils.equals(text, ((MaterialButton) root).getText())) {
            return (MaterialButton) root;
        }
        if (root instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) root;
            for (int index = 0; index < group.getChildCount(); index++) {
                MaterialButton found = findButton(group.getChildAt(index), text);
                if (found != null) return found;
            }
        }
        return null;
    }
}
