package com.theskyc.nreader.components.classes;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import com.theskyc.nreader.api.components.Ranges;
import com.theskyc.nreader.api.components.Tag;
import com.theskyc.nreader.api.enums.TagStatus;
import com.theskyc.nreader.api.enums.TagType;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

import java.util.ArrayList;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28)
public class SearchHistoryEntryTest {
    @Test
    public void serializesAndRestoresCompleteAdvancedSearch() {
        ArrayList<Tag> tags = new ArrayList<>();
        tags.add(new Tag("sample artist", 42, 317, TagType.ARTIST, TagStatus.ACCEPTED));
        tags.add(new Tag("watermark", 18, 862, TagType.TAG, TagStatus.AVOIDED));
        Ranges ranges = new Ranges();
        ranges.setFromPage(10);
        ranges.setToPage(20);
        ranges.setFromDate(2);
        ranges.setFromDateUnit(Ranges.TimeUnit.MONTH);
        SearchHistoryEntry source = new SearchHistoryEntry(0, "fixture", tags, ranges, "popular-week",
            true, true, new int[]{862}, new int[]{317}, 317, 123456L);

        SearchHistoryEntry restored = SearchHistoryEntry.fromJson(7, source.toJson(), 234567L);

        assertNotNull(restored);
        assertEquals(7, restored.getId());
        assertEquals("fixture", restored.getQuery());
        assertEquals(2, restored.getTags().size());
        assertEquals(TagType.ARTIST, restored.getTags().get(0).getType());
        assertEquals(TagStatus.ACCEPTED, restored.getTags().get(0).getStatus());
        assertEquals(TagType.TAG, restored.getTags().get(1).getType());
        assertEquals(TagStatus.AVOIDED, restored.getTags().get(1).getStatus());
        assertEquals(10, restored.getRanges().getFromPage());
        assertEquals(20, restored.getRanges().getToPage());
        assertEquals(Ranges.TimeUnit.MONTH, restored.getRanges().getFromDateUnit());
        assertEquals("popular-week", restored.getSort());
        assertEquals(317, restored.getExactTagId());
        assertTrue(restored.usesAccountRules());
        assertTrue(restored.hasAppliedAccountRules());
        assertArrayEquals(new int[]{862}, restored.getManualTagIds());
        assertArrayEquals(new int[]{317}, restored.getLocalRuleIds());
    }

    @Test
    public void legacySearchHistoryCreatesKeywordOnlyEntry() {
        SearchHistoryEntry entry = SearchHistoryEntry.legacy("old query", 123456L);
        SearchHistoryEntry restored = SearchHistoryEntry.fromJson(1, entry.toJson(), 123456L);

        assertNotNull(restored);
        assertEquals("old query", restored.getQuery());
        assertTrue(restored.getTags().isEmpty());
        assertTrue(restored.getRanges().isDefault());
        assertEquals(0, restored.getExactTagId());
    }
}
