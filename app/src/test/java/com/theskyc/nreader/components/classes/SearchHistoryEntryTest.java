package com.theskyc.nreader.components.classes;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import com.theskyc.nreader.api.components.Ranges;
import com.theskyc.nreader.api.components.Tag;
import com.theskyc.nreader.api.enums.TagStatus;
import com.theskyc.nreader.api.enums.TagType;

import org.json.JSONArray;
import org.json.JSONObject;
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
        assertNull(restored.getExactTagMatching());
        assertTrue(restored.usesAccountRules());
        assertTrue(restored.hasAppliedAccountRules());
        assertArrayEquals(new int[]{862}, restored.getManualTagIds());
        assertArrayEquals(new int[]{317}, restored.getLocalRuleIds());
    }

    @Test
    public void legacyLocalExclusionIsRemovedFromHistoryAndDeduplication() throws Exception {
        ArrayList<Tag> tags = new ArrayList<>();
        tags.add(new Tag("selected", 3, 317, TagType.ARTIST, TagStatus.ACCEPTED));
        tags.add(new Tag("manually excluded", 3, 862, TagType.TAG, TagStatus.AVOIDED));
        SearchHistoryEntry clean = new SearchHistoryEntry(0, "", tags, new Ranges(), null,
            false, false, new int[]{862}, new int[0], 317, true, 10);
        JSONObject legacy = new JSONObject(clean.toJson());
        legacy.getJSONArray("tags").put(new JSONObject()
            .put("id", 863).put("name", "locally ignored").put("count", 3)
            .put("type", "tag").put("status", "AVOIDED"));
        legacy.put("localRuleIds", new JSONArray().put(863));

        SearchHistoryEntry restored = SearchHistoryEntry.fromJson(1, legacy.toString(), 10);

        assertNotNull(restored);
        assertEquals(clean.toJson(), restored.toJson());
        assertEquals(clean.deduplicationKey(), restored.deduplicationKey());
        assertArrayEquals(new int[]{862}, restored.getManualTagIds());
        assertArrayEquals(new int[0], restored.getLocalRuleIds());
    }

    @Test
    public void explicitMatchingModeIsSavedAndChangesHistoryIdentity() {
        ArrayList<Tag> tags = new ArrayList<>();
        tags.add(new Tag("sample", 1, 317, TagType.ARTIST, TagStatus.ACCEPTED));
        SearchHistoryEntry enabled = new SearchHistoryEntry(0, "", tags, new Ranges(), null,
            false, false, new int[0], new int[0], 0, true, 10);
        SearchHistoryEntry disabled = new SearchHistoryEntry(0, "", tags, new Ranges(), null,
            false, false, new int[0], new int[0], 0, false, 10);
        assertEquals(Boolean.TRUE, SearchHistoryEntry.fromJson(1, enabled.toJson(), 10).getExactTagMatching());
        assertEquals(Boolean.FALSE, SearchHistoryEntry.fromJson(2, disabled.toJson(), 10).getExactTagMatching());
        assertNotEquals(enabled.deduplicationKey(), disabled.deduplicationKey());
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
