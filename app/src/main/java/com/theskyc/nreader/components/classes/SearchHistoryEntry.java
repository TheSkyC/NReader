package com.theskyc.nreader.components.classes;

import android.content.Context;
import android.content.Intent;

import androidx.annotation.Nullable;

import com.theskyc.nreader.SearchActivity;
import com.theskyc.nreader.api.InspectorV3;
import com.theskyc.nreader.api.components.Ranges;
import com.theskyc.nreader.api.components.Tag;
import com.theskyc.nreader.api.enums.SortType;
import com.theskyc.nreader.api.enums.TagStatus;
import com.theskyc.nreader.api.enums.TagType;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;

public final class SearchHistoryEntry {
    private static final Comparator<Tag> TAG_ORDER = Comparator.comparingInt((Tag tag) -> tag.getType().getId())
        .thenComparingInt(Tag::getId).thenComparing(Tag::getName).thenComparing(Tag::getStatus);
    private final long id;
    private final String query;
    private final ArrayList<Tag> tags;
    private final Ranges ranges;
    private final String sort;
    private final boolean useAccountRules;
    private final boolean accountRulesApplied;
    private final int[] manualTagIds;
    private final int[] localRuleIds;
    private final int exactTagId;
    @Nullable private final Boolean exactTagMatching;
    private final long lastUsed;

    public SearchHistoryEntry(long id, String query, ArrayList<Tag> tags, Ranges ranges, String sort,
                              boolean useAccountRules, boolean accountRulesApplied, int[] manualTagIds,
                              int[] localRuleIds, long lastUsed) {
        this(id, query, tags, ranges, sort, useAccountRules, accountRulesApplied, manualTagIds, localRuleIds, 0, lastUsed);
    }

    public SearchHistoryEntry(long id, String query, ArrayList<Tag> tags, Ranges ranges, String sort,
                              boolean useAccountRules, boolean accountRulesApplied, int[] manualTagIds,
                              int[] localRuleIds, int exactTagId, long lastUsed) {
        this(id, query, tags, ranges, sort, useAccountRules, accountRulesApplied, manualTagIds, localRuleIds,
            exactTagId, null, lastUsed);
    }

    public SearchHistoryEntry(long id, String query, ArrayList<Tag> tags, Ranges ranges, String sort,
                              boolean useAccountRules, boolean accountRulesApplied, int[] manualTagIds,
                              int[] localRuleIds, int exactTagId, @Nullable Boolean exactTagMatching, long lastUsed) {
        this.id = id;
        this.query = query;
        Set<Integer> legacyLocalIds = new HashSet<>();
        for (int localRuleId : localRuleIds) legacyLocalIds.add(localRuleId);
        this.tags = new ArrayList<>(tags.size());
        Set<Integer> retainedLocalIds = new HashSet<>();
        for (Tag tag : tags) {
            if (legacyLocalIds.contains(tag.getId())) {
                if (tag.getStatus() == TagStatus.AVOIDED) continue;
                retainedLocalIds.add(tag.getId());
            }
            this.tags.add(tag);
        }
        this.ranges = new Ranges(ranges);
        this.sort = sort == null ? "" : sort;
        this.useAccountRules = useAccountRules;
        this.accountRulesApplied = accountRulesApplied;
        this.manualTagIds = manualTagIds.clone();
        this.localRuleIds = retainedLocalIds.stream().mapToInt(Integer::intValue).toArray();
        this.exactTagId = exactTagId;
        this.exactTagMatching = exactTagMatching;
        Arrays.sort(this.manualTagIds);
        Arrays.sort(this.localRuleIds);
        this.lastUsed = lastUsed;
    }

    public long getId() {
        return id;
    }

    public String getQuery() {
        return query;
    }

    public ArrayList<Tag> getTags() {
        return new ArrayList<>(tags);
    }

    public Ranges getRanges() {
        return new Ranges(ranges);
    }

    public String getSort() {
        return sort;
    }

    public boolean usesAccountRules() {
        return useAccountRules;
    }

    public boolean hasAppliedAccountRules() {
        return accountRulesApplied;
    }

    public int[] getManualTagIds() {
        return manualTagIds.clone();
    }

    public int[] getLocalRuleIds() {
        return localRuleIds.clone();
    }

    public int getExactTagId() {
        return exactTagId;
    }

    @Nullable
    public Boolean getExactTagMatching() {
        return exactTagMatching;
    }

    public long getLastUsed() {
        return lastUsed;
    }

    public boolean isAdvanced() {
        return query.isEmpty() || !tags.isEmpty() || !ranges.isDefault() || !sort.isEmpty() || accountRulesApplied;
    }

    public Intent editorIntent(Context context) {
        return SearchActivity.historyEditorIntent(context, this);
    }

    public String toJson() {
        return serialize(tags, true);
    }

    public String deduplicationKey() {
        ArrayList<Tag> sortedTags = new ArrayList<>(tags);
        sortedTags.sort(TAG_ORDER);
        return serialize(sortedTags, false);
    }

    @Nullable
    public static SearchHistoryEntry capturePortableSearch(InspectorV3 portable) {
        Tag browsed = portable.getBrowsedTag();
        int browsedId = InspectorV3.isSiteQueryTag(browsed) ? Math.max(0, browsed.getId()) : 0;
        Boolean matching = portable.getExactTagMatching();
        if (browsedId == 0 && matching == null) return null;
        ArrayList<Tag> conditions = portable.copyPortableTags();
        for (Tag tag : conditions) {
            if (tag.getStatus() == TagStatus.DEFAULT) tag.setStatus(TagStatus.ACCEPTED);
        }
        // Keep a directly browsed tag first when reopening the editor.
        conditions.sort(Comparator.comparing((Tag tag) -> tag.getId() != browsedId).thenComparing(TAG_ORDER));
        SortType sort = Objects.requireNonNullElse(portable.getSortType(), SortType.RECENT_ALL_TIME);
        return new SearchHistoryEntry(0, portable.getSearchQuery(), conditions,
            Objects.requireNonNullElseGet(portable.getSearchRanges(), Ranges::new), sort.getUrlAddition(),
            false, false, portable.getManualSearchTagIds(), portable.getLocalSearchRuleIds(), browsedId, matching, 0);
    }

    public SearchHistoryEntry withQueryAndSort(String query, SortType sort) {
        return new SearchHistoryEntry(id, query, tags, ranges, sort.getUrlAddition(), useAccountRules,
            accountRulesApplied, manualTagIds, localRuleIds, exactTagId, exactTagMatching, lastUsed);
    }

    public InspectorV3 createSavedInspector(Context context, int page, @Nullable InspectorV3.InspectorResponse response) {
        return InspectorV3.savedStructuredSearchInspector(context, query, tags, page, SortType.findFromAddition(sort),
            ranges, response, exactTagId, exactTagMatching, localRuleIds, manualTagIds);
    }

    private String serialize(List<Tag> orderedTags, boolean includeReplayMetadata) {
        JSONObject value = new JSONObject();
        JSONArray serializedTags = new JSONArray();
        for (Tag tag : orderedTags) {
            JSONObject serializedTag = new JSONObject();
            try {
                serializedTag.put("id", tag.getId());
                serializedTag.put("name", tag.getName());
                if (includeReplayMetadata) serializedTag.put("count", tag.getCount());
                serializedTag.put("type", tag.getType().getSingle());
                serializedTag.put("status", tag.getStatus().name());
                serializedTags.put(serializedTag);
            } catch (JSONException impossible) {
                throw new IllegalStateException(impossible);
            }
        }
        try {
            value.put("version", exactTagMatching == null ? 1 : 2);
            value.put("query", query);
            value.put("tags", serializedTags);
            value.put("fromPage", ranges.getFromPage());
            value.put("toPage", ranges.getToPage());
            value.put("fromDate", ranges.getFromDate());
            value.put("toDate", ranges.getToDate());
            value.put("fromDateUnit", ranges.getFromDateUnit() == null ? -1 : ranges.getFromDateUnit().ordinal());
            value.put("toDateUnit", ranges.getToDateUnit() == null ? -1 : ranges.getToDateUnit().ordinal());
            value.put("sort", sort);
            if (includeReplayMetadata) value.put("useAccountRules", useAccountRules);
            value.put("accountRulesApplied", accountRulesApplied);
            value.put("manualTagIds", new JSONArray(manualTagIds));
            value.put("localRuleIds", new JSONArray(localRuleIds));
            if (exactTagId > 0) value.put("exactTagId", exactTagId);
            if (exactTagMatching != null) value.put("exactTagMatching", exactTagMatching);
        } catch (JSONException impossible) {
            throw new IllegalStateException(impossible);
        }
        return value.toString();
    }

    @Nullable
    public static SearchHistoryEntry fromJson(long id, String json, long lastUsed) {
        try {
            JSONObject value = new JSONObject(json);
            int version = value.optInt("version", 0);
            if (version != 1 && version != 2) return null;
            Object matching = version == 2 ? value.get("exactTagMatching") : null;
            if (version == 2 && !(matching instanceof Boolean)) return null;
            ArrayList<Tag> tags = new ArrayList<>();
            JSONArray serializedTags = value.getJSONArray("tags");
            for (int i = 0; i < serializedTags.length(); i++) {
                JSONObject serializedTag = serializedTags.getJSONObject(i);
                TagType type = TagType.typeByName(serializedTag.getString("type"));
                TagStatus status = TagStatus.valueOf(serializedTag.getString("status"));
                if (type == TagType.UNKNOWN || status == TagStatus.DEFAULT) return null;
                tags.add(new Tag(serializedTag.getString("name"), serializedTag.getInt("count"),
                    serializedTag.getInt("id"), type, status));
            }
            Ranges ranges = new Ranges();
            ranges.setFromPage(value.getInt("fromPage"));
            ranges.setToPage(value.getInt("toPage"));
            ranges.setFromDate(value.getInt("fromDate"));
            ranges.setToDate(value.getInt("toDate"));
            int fromUnit = value.getInt("fromDateUnit");
            int toUnit = value.getInt("toDateUnit");
            ranges.setFromDateUnit(fromUnit < 0 ? null : Ranges.TimeUnit.values()[fromUnit]);
            ranges.setToDateUnit(toUnit < 0 ? null : Ranges.TimeUnit.values()[toUnit]);
            return new SearchHistoryEntry(id, value.getString("query"), tags, ranges,
                value.getString("sort"), value.getBoolean("useAccountRules"),
                value.optBoolean("accountRulesApplied", false),
                readIds(value.getJSONArray("manualTagIds")), readIds(value.getJSONArray("localRuleIds")),
                value.optInt("exactTagId"), (Boolean) matching, lastUsed);
        } catch (JSONException | IllegalArgumentException | IndexOutOfBoundsException error) {
            return null;
        }
    }

    private static int[] readIds(JSONArray values) throws JSONException {
        int[] ids = new int[values.length()];
        for (int i = 0; i < values.length(); i++) ids[i] = values.getInt(i);
        return ids;
    }

    public static SearchHistoryEntry legacy(String query, long lastUsed) {
        return new SearchHistoryEntry(0, query, new ArrayList<>(), new Ranges(), "", false,
            false, new int[0], new int[0], lastUsed);
    }
}
