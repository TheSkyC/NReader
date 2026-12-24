package com.theskyc.nreader.ui;

import android.text.BidiFormatter;
import android.view.View;

import androidx.annotation.Nullable;

import com.theskyc.nreader.R;
import com.theskyc.nreader.settings.TagDisplayMode;

import java.util.regex.Pattern;

/** Formats tag names for display without changing the tag used for actions. */
public final class TagLabel {
    private static final Pattern BIDI_CONTROLS =
        Pattern.compile("[\\u061C\\u200E\\u200F\\u202A-\\u202E\\u2066-\\u2069]");

    private TagLabel() {}

    public static String format(View view, @Nullable String canonical, @Nullable String translation) {
        return format(view, canonical, translation, false);
    }

    public static String formatActionTitle(View view, String canonical, @Nullable String translation) {
        return format(view, canonical, translation, true);
    }

    private static String format(View view, @Nullable String canonical, @Nullable String translation,
                                 boolean actionTitle) {
        if (canonical == null || canonical.isEmpty()) return "";
        if (translation == null || translation.equals(canonical)) {
            return actionTitle ? BIDI_CONTROLS.matcher(canonical).replaceAll("") : canonical;
        }
        String canonicalName = BIDI_CONTROLS.matcher(canonical).replaceAll("");
        String displayName = BIDI_CONTROLS.matcher(translation).replaceAll("").trim();
        if (displayName.isEmpty() || displayName.equals(canonicalName)) return canonicalName;
        if (!actionTitle && !TagDisplayMode.isBilingual(view.getContext())) return displayName;
        BidiFormatter bidi = BidiFormatter.getInstance(view.getLayoutDirection() == View.LAYOUT_DIRECTION_RTL);
        if (actionTitle) return bidi.unicodeWrap(displayName) + "\n" + bidi.unicodeWrap(canonicalName);
        return view.getContext().getString(R.string.tag_translation_display_pair,
            bidi.unicodeWrap(displayName), bidi.unicodeWrap(canonicalName));
    }
}
