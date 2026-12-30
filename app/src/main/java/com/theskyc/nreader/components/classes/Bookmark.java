// Modified for NReader by TheSkyC (2026); see NOTICE.
package com.theskyc.nreader.components.classes;

import android.content.Context;
import android.net.Uri;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.theskyc.nreader.R;
import com.theskyc.nreader.api.InspectorV3;
import com.theskyc.nreader.api.components.Ranges;
import com.theskyc.nreader.api.components.Tag;
import com.theskyc.nreader.api.enums.ApiRequestType;
import com.theskyc.nreader.api.enums.SortType;
import com.theskyc.nreader.api.enums.TagStatus;
import com.theskyc.nreader.async.database.Queries;

import java.util.ArrayList;

public class Bookmark {
    private static final String TAG_SEARCH_FRAGMENT = "nreader-tag-search=";
    private static final int[] TAG_TYPE_LABELS = {R.string.unknown, R.string.parodies,
        R.string.characters, R.string.tags, R.string.artists, R.string.groups,
        R.string.languages, R.string.categories};
    public final String url;
    public final int page, tag;
    private final ApiRequestType requestType;
    private final Tag tagVal;
    private final Uri uri;
    @Nullable private final SearchHistoryEntry tagSearch;

    public Bookmark(String url, int page, ApiRequestType requestType, int tag) {
        this.url = url;
        this.page = page;
        this.requestType = requestType;
        this.tag = tag;
        this.uri = Uri.parse(url);
        Tag metadata = requestType == ApiRequestType.BYTAG && tag > 0 ? Queries.TagTable.getTagById(tag) : null;
        String fragment = uri.getFragment();
        boolean structured = requestType == ApiRequestType.BYTAG && tag > 0
            && fragment != null && fragment.startsWith(TAG_SEARCH_FRAGMENT);
        tagSearch = structured ? SearchHistoryEntry.fromJson(0, fragment.substring(TAG_SEARCH_FRAGMENT.length()), 0) : null;
        Tag saved = null;
        if (tagSearch != null) {
            for (Tag condition : tagSearch.getTags()) {
                if (condition.getId() == tag && InspectorV3.isSiteQueryTag(condition)) {
                    saved = condition;
                    break;
                }
            }
        }
        if (saved != null) {
            tagVal = InspectorV3.isSiteQueryTag(metadata) && metadata.getType().equals(saved.getType())
                ? metadata : saved;
        } else {
            tagVal = !structured && InspectorV3.isSiteQueryTag(metadata) ? metadata : null;
        }
    }

    public static String captureUrl(InspectorV3 portable) {
        String url = portable.getSearchEquivalentUrl();
        Tag selected = portable.getBrowsedTag();
        if (!InspectorV3.isSiteQueryTag(selected) || selected.getId() <= 0) return url;

        ArrayList<Tag> conditions = portable.copyPortableTags();
        for (Tag condition : conditions) {
            if (condition.getStatus() == TagStatus.DEFAULT) condition.setStatus(TagStatus.ACCEPTED);
        }
        Ranges ranges = portable.getSearchRanges();
        Uri search = Uri.parse(url);
        SearchHistoryEntry snapshot = new SearchHistoryEntry(0, portable.getSearchQuery(), conditions,
            ranges == null ? new Ranges() : ranges, search.getQueryParameter("sort"), false, false,
            new int[0], new int[0], 0);
        return search.buildUpon().fragment(TAG_SEARCH_FRAGMENT + snapshot.toJson()).build().toString();
    }

    @Nullable
    private String getSearchQuery() {
        String query = uri.getQueryParameter("query");
        return query == null ? uri.getQueryParameter("q") : query;
    }

    @Nullable
    public InspectorV3 createInspector(Context context, InspectorV3.InspectorResponse response) {
        String query = getSearchQuery();
        SortType popular = SortType.findFromAddition(uri.getQueryParameter("sort"));
        if (requestType == ApiRequestType.FAVORITE)
            return InspectorV3.favoriteInspector(context, query, page, response);
        if (requestType == ApiRequestType.BYSEARCH)
            return InspectorV3.savedSearchInspector(context, query, page, popular, response);
        if (requestType == ApiRequestType.BYALL)
            return InspectorV3.savedHomeInspector(context, page, response);
        if (requestType == ApiRequestType.BYTAG) {
            if (tagVal == null) {
                return query == null || query.trim().isEmpty() ? null
                    : InspectorV3.savedSearchInspector(context, query, page, popular, response);
            }
            if (tagSearch != null) {
                ArrayList<Tag> conditions = tagSearch.getTags();
                for (int index = 0; index < conditions.size(); index++) {
                    Tag condition = conditions.get(index);
                    if (condition.getId() == tag) {
                        conditions.set(index, new Tag(tagVal.getName(), tagVal.getCount(), tagVal.getId(),
                            tagVal.getType(), condition.getStatus()));
                    }
                }
                return InspectorV3.savedTagSearchInspector(context, tagVal, tagSearch.getQuery(),
                    conditions, page, popular, tagSearch.getRanges(), response);
            }
            return InspectorV3.savedTagInspector(context, tagVal, page, popular, response);
        }
        return null;
    }

    public void deleteBookmark() {
        Queries.BookmarkTable.deleteBookmark(url);
    }

    @NonNull
    public String getDisplayName(Context context) {
        if (requestType == ApiRequestType.BYTAG && tagVal != null) {
            int typeId = tagVal.getType().getId();
            int label = typeId > 0 && typeId < TAG_TYPE_LABELS.length
                ? TAG_TYPE_LABELS[typeId] : R.string.unknown;
            return context.getString(R.string.search_selected_filter,
                context.getString(label), tagVal.getName());
        }
        if (requestType == ApiRequestType.FAVORITE)
            return context.getString(R.string.online_favorite_manga);
        if (requestType == ApiRequestType.BYALL)
            return context.getString(R.string.bookmark_home);
        if (requestType == ApiRequestType.BYSEARCH || requestType == ApiRequestType.BYTAG) {
            String query = getSearchQuery();
            if (query != null && !query.trim().isEmpty()) return query;
            if (requestType == ApiRequestType.BYSEARCH) return context.getString(R.string.search);
        }
        return context.getString(R.string.search_bookmark_unavailable);
    }

    @NonNull
    @Override
    public String toString() {
        if (requestType == ApiRequestType.BYTAG && tagVal != null)
            return tagVal.getType().getSingle() + ": " + tagVal.getName();
        if (requestType == ApiRequestType.FAVORITE) return "Favorite";
        if (requestType == ApiRequestType.BYSEARCH || requestType == ApiRequestType.BYTAG)
            return getSearchQuery() == null ? "" : getSearchQuery();
        if (requestType == ApiRequestType.BYALL) return "Main page";
        return "WTF";
    }
}
