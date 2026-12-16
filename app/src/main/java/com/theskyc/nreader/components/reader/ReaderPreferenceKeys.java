// NReader modifications by TheSkyC (2026); see NOTICE.
package com.theskyc.nreader.components.reader;

import androidx.annotation.NonNull;

import com.theskyc.nreader.api.source.SourceId;
import com.theskyc.nreader.api.source.WorkKey;

import java.util.Objects;

/** Builds source-qualified reader preference keys while preserving NH work keys. */
public final class ReaderPreferenceKeys {
    private static final String NH_TAP_ACTION_PREFIX = "reader_tap_action_";
    private static final String SOURCE_TAP_ACTION_PREFIX = "reader_tap_action_source_";
    private static final String NH_FILTER_PREFIX = "reader_filter_";
    private static final String SOURCE_FILTER_PREFIX = "reader_filter_source_";

    private ReaderPreferenceKeys() {}

    @NonNull
    public static String tapAction(@NonNull WorkKey workKey) {
        WorkKey checked = Objects.requireNonNull(workKey, "workKey");
        String nativeId = checked.nativeId();
        if (SourceId.NHENTAI.equals(checked.sourceId()) && nativeId.matches("[1-9][0-9]{0,8}")) {
            return NH_TAP_ACTION_PREFIX + nativeId;
        }
        return SOURCE_TAP_ACTION_PREFIX + checked.sourceId().value() + "_" + nativeId;
    }

    @NonNull
    public static String imageFilter(@NonNull WorkKey workKey) {
        WorkKey checked = Objects.requireNonNull(workKey, "workKey");
        String nativeId = checked.nativeId();
        if (SourceId.NHENTAI.equals(checked.sourceId()) && nativeId.matches("[1-9][0-9]{0,8}")) {
            return NH_FILTER_PREFIX + nativeId;
        }
        return SOURCE_FILTER_PREFIX + checked.sourceId().value() + "_" + nativeId;
    }
}
