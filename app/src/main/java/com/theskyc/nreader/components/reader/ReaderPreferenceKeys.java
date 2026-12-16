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
    private static final String NH_BACKGROUND_PREFIX = "reader_background_";
    private static final String SOURCE_BACKGROUND_PREFIX = "reader_background_source_";
    private static final String NH_SCALE_MODE_PREFIX = "reader_scale_mode_";
    private static final String SOURCE_SCALE_MODE_PREFIX = "reader_scale_mode_source_";
    private static final String NH_BRIGHTNESS_PREFIX = "reader_brightness_";
    private static final String SOURCE_BRIGHTNESS_PREFIX = "reader_brightness_source_";
    private static final String NH_CONTRAST_PREFIX = "reader_contrast_";
    private static final String SOURCE_CONTRAST_PREFIX = "reader_contrast_source_";
    private static final String NH_SATURATION_PREFIX = "reader_saturation_";
    private static final String SOURCE_SATURATION_PREFIX = "reader_saturation_source_";
    private static final String NH_PAGING_ORIENTATION_PREFIX = "reader_paging_orientation_";
    private static final String SOURCE_PAGING_ORIENTATION_PREFIX = "reader_paging_orientation_source_";
    private static final String NH_AUTO_CROP_PREFIX = "reader_auto_crop_";
    private static final String SOURCE_AUTO_CROP_PREFIX = "reader_auto_crop_source_";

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
        return workPreferenceKey(workKey, NH_FILTER_PREFIX, SOURCE_FILTER_PREFIX);
    }

    @NonNull
    public static String background(@NonNull WorkKey workKey) {
        return workPreferenceKey(workKey, NH_BACKGROUND_PREFIX, SOURCE_BACKGROUND_PREFIX);
    }

    @NonNull
    public static String scaleMode(@NonNull WorkKey workKey) {
        return workPreferenceKey(workKey, NH_SCALE_MODE_PREFIX, SOURCE_SCALE_MODE_PREFIX);
    }

    @NonNull
    public static String brightness(@NonNull WorkKey workKey) {
        return workPreferenceKey(workKey, NH_BRIGHTNESS_PREFIX, SOURCE_BRIGHTNESS_PREFIX);
    }

    @NonNull
    public static String contrast(@NonNull WorkKey workKey) {
        return workPreferenceKey(workKey, NH_CONTRAST_PREFIX, SOURCE_CONTRAST_PREFIX);
    }

    @NonNull
    public static String saturation(@NonNull WorkKey workKey) {
        return workPreferenceKey(workKey, NH_SATURATION_PREFIX, SOURCE_SATURATION_PREFIX);
    }

    @NonNull
    public static String pagingOrientation(@NonNull WorkKey workKey) {
        return workPreferenceKey(workKey, NH_PAGING_ORIENTATION_PREFIX, SOURCE_PAGING_ORIENTATION_PREFIX);
    }

    @NonNull
    public static String autoCrop(@NonNull WorkKey workKey) {
        return workPreferenceKey(workKey, NH_AUTO_CROP_PREFIX, SOURCE_AUTO_CROP_PREFIX);
    }

    @NonNull
    private static String workPreferenceKey(@NonNull WorkKey workKey, @NonNull String nhPrefix,
                                            @NonNull String sourcePrefix) {
        WorkKey checked = Objects.requireNonNull(workKey, "workKey");
        String nativeId = checked.nativeId();
        if (SourceId.NHENTAI.equals(checked.sourceId()) && nativeId.matches("[1-9][0-9]{0,8}")) {
            return nhPrefix + nativeId;
        }
        return sourcePrefix + checked.sourceId().value() + "_" + nativeId;
    }
}
