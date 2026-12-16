package com.theskyc.nreader;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotEquals;

import com.theskyc.nreader.api.source.SourceId;
import com.theskyc.nreader.api.source.UnitKey;
import com.theskyc.nreader.api.source.WorkKey;
import com.theskyc.nreader.components.reader.ReaderPreferenceKeys;

import org.junit.Test;

public class ReaderPreferenceKeysTest {
    @Test public void preservesExistingNhWorkPreferenceKey() {
        UnitKey nhUnit = UnitKey.defaultUnit(new WorkKey(SourceId.NHENTAI, "12345"));

        assertEquals("reader_tap_action_12345", ReaderPreferenceKeys.tapAction(nhUnit.workKey()));
    }

    @Test public void sameNativeIdUsesDifferentPreferenceKeysForEachSource() {
        WorkKey nhWork = new WorkKey(SourceId.NHENTAI, "12345");
        WorkKey jmWork = new WorkKey(SourceId.JMCOMIC, "12345");

        assertNotEquals(ReaderPreferenceKeys.tapAction(nhWork), ReaderPreferenceKeys.tapAction(jmWork));
        assertEquals("reader_tap_action_source_jmcomic_12345", ReaderPreferenceKeys.tapAction(jmWork));
        assertEquals("reader_paging_orientation_12345", ReaderPreferenceKeys.pagingOrientation(nhWork));
        assertEquals("reader_paging_orientation_source_jmcomic_12345",
            ReaderPreferenceKeys.pagingOrientation(jmWork));
        assertEquals("reader_auto_crop_12345", ReaderPreferenceKeys.autoCrop(nhWork));
        assertEquals("reader_auto_crop_source_jmcomic_12345", ReaderPreferenceKeys.autoCrop(jmWork));
    }

    @Test public void imageFiltersKeepNhKeysAndIsolateOtherSources() {
        WorkKey nhWork = new WorkKey(SourceId.NHENTAI, "12345");
        WorkKey jmWork = new WorkKey(SourceId.JMCOMIC, "12345");

        assertEquals("reader_filter_12345", ReaderPreferenceKeys.imageFilter(nhWork));
        assertEquals("reader_filter_source_jmcomic_12345", ReaderPreferenceKeys.imageFilter(jmWork));
        assertEquals("reader_background_12345", ReaderPreferenceKeys.background(nhWork));
        assertEquals("reader_background_source_jmcomic_12345", ReaderPreferenceKeys.background(jmWork));
        assertEquals("reader_scale_mode_12345", ReaderPreferenceKeys.scaleMode(nhWork));
        assertEquals("reader_scale_mode_source_jmcomic_12345", ReaderPreferenceKeys.scaleMode(jmWork));
        assertEquals("reader_brightness_12345", ReaderPreferenceKeys.brightness(nhWork));
        assertEquals("reader_brightness_source_jmcomic_12345", ReaderPreferenceKeys.brightness(jmWork));
        assertEquals("reader_contrast_12345", ReaderPreferenceKeys.contrast(nhWork));
        assertEquals("reader_contrast_source_jmcomic_12345", ReaderPreferenceKeys.contrast(jmWork));
        assertEquals("reader_saturation_12345", ReaderPreferenceKeys.saturation(nhWork));
        assertEquals("reader_saturation_source_jmcomic_12345", ReaderPreferenceKeys.saturation(jmWork));
    }
}
