// Modified for NReader by TheSkyC (2026); see NOTICE.
package com.theskyc.nreader.api;

import android.content.Context;
import android.net.Uri;
import android.os.Build;
import android.os.Parcel;
import android.os.Parcelable;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.theskyc.nreader.api.components.Gallery;
import com.theskyc.nreader.api.components.GenericGallery;
import com.theskyc.nreader.api.components.Ranges;
import com.theskyc.nreader.api.components.Tag;
import com.theskyc.nreader.api.enums.ApiRequestType;
import com.theskyc.nreader.api.enums.Language;
import com.theskyc.nreader.api.enums.SortType;
import com.theskyc.nreader.api.enums.SpecialTagIds;
import com.theskyc.nreader.api.enums.TagStatus;
import com.theskyc.nreader.api.enums.TagType;
import com.theskyc.nreader.api.local.LocalGallery;
import com.theskyc.nreader.async.database.GalleryDetailCacheStore;
import com.theskyc.nreader.async.database.OnlineFavoritePageStore;
import com.theskyc.nreader.async.database.Queries;
import com.theskyc.nreader.async.database.BlockingRules;
import com.theskyc.nreader.async.database.SearchPageStore;
import com.theskyc.nreader.async.database.TagCatalog;
import com.theskyc.nreader.settings.ApiAuthInterceptor;
import com.theskyc.nreader.settings.AuthSessionStore;
import com.theskyc.nreader.settings.AuthStore;
import com.theskyc.nreader.settings.Global;
import com.theskyc.nreader.settings.Login;
import com.theskyc.nreader.utility.LogUtility;
import com.theskyc.nreader.utility.Utility;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.IOException;
import java.io.UnsupportedEncodingException;
import java.lang.ref.WeakReference;
import java.net.HttpURLConnection;
import java.net.URLEncoder;
import java.nio.charset.Charset;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.StringJoiner;

import okhttp3.Request;
import okhttp3.Response;
import okhttp3.ResponseBody;
import okio.BufferedSource;

public class InspectorV3 extends Thread implements Parcelable {
    private static final long MAX_LIST_RESPONSE_BYTES = 1024L * 1024L;
    private static final long MAX_DETAIL_RESPONSE_BYTES = 2L * 1024L * 1024L;
    private static final int PARCEL_CUSTOM_SEARCH = 1;
    private static final int PARCEL_SUBMITTED_SEARCH = 2;
    private static final int PARCEL_MANUAL_TAGS = 4;
    public static final Creator<InspectorV3> CREATOR = new Creator<>() {
        @Override
        public InspectorV3 createFromParcel(Parcel in) {
            return new InspectorV3(in);
        }

        @Override
        public InspectorV3[] newArray(int size) {
            return new InspectorV3[size];
        }
    };
    private SortType sortType;
    private boolean custom;
    private int page, pageCount = -1, id;
    private String query, url;
    private ApiRequestType requestType;
    private Set<Tag> tags;
    @Nullable private Tag browsedTag;
    @Nullable private Boolean exactTagMatching;
    private Set<Integer> localSearchRuleIds = Collections.emptySet();
    private int[] manualSearchTagIds = new int[0];
    @Nullable private volatile List<Tag> localSearchExclusions;
    @Nullable private Login.OnlineTagScope accountTagScope;
    private boolean accountTagSelectionMissing;
    private boolean submittedSearch;
    @Nullable private Set<Tag> tagsWithoutAccount;
    private ArrayList<GenericGallery> galleries = null;
    private Ranges ranges = null;
    private InspectorResponse response;
    private InspectorResponse deliveryResponse;
    private WeakReference<Context> context;
    private String jsonResponse;
    private int responseCode;
    private String retryAfter;
    private volatile okhttp3.Call activeCall;
    private final java.util.concurrent.atomic.AtomicBoolean networkExchangeStarted = new java.util.concurrent.atomic.AtomicBoolean();
    private boolean trackNetworkExchanges;

    public void trackNetworkExchanges() {
        trackNetworkExchanges = true;
    }

    public boolean hasStartedNetworkExchange() {
        return networkExchangeStarted.get();
    }
    @Nullable private volatile ListRequestCoalescer.Lease listRequestLease;
    @Nullable private volatile Runnable listRequestJoinedCallback;
    private volatile boolean canceled;
    private java.util.function.BooleanSupplier resultCurrent = () -> true;
    @Nullable private java.util.function.Consumer<List<SimpleGallery>> deferredRelatedResponse;
    private java.util.function.BooleanSupplier wantsDeferredRelated = () -> true;
    @Nullable private JSONArray pendingRelated;
    private OnlineFavoriteClient.FavoriteListSnapshot favoriteListSnapshot;
    private volatile long favoriteAuthGeneration = -1;
    @Nullable private OnlineFavoritePageStore favoritePageStore;
    @Nullable private OnlineFavoritePageStore.Request favoritePageRequest;
    @Nullable private volatile OnlineFavoritePageStore.Request favoritePageDeliveryRequest;
    @Nullable private SearchPageStore searchPageStore;
    @Nullable private SearchPageStore.Request searchPageRequest;
    @Nullable private String searchCacheIdentity;
    private long searchAuthGeneration = -1;
    private boolean searchAccountScopedCache;
    private boolean favoriteCacheHit;
    private boolean favoriteCacheDelivered;
    private boolean favoritePageCacheUnavailable;
    private boolean favoriteNetworkRequestAttempted;
    private boolean favoriteRefreshSucceeded;
    private boolean searchNetworkRequestAttempted;
    private boolean searchRefreshSucceeded;
    private boolean searchCacheDelivered;
    private boolean galleryDetailCacheDelivered;
    @Nullable private List<GenericGallery> cachedSearchGalleries;
    private long cachedSearchSyncedAt;
    @Nullable private String galleryCacheSource;
    @Nullable private java.util.function.BooleanSupplier galleryCacheScopeCurrent;
    @Nullable private GalleryDetailCacheStore galleryDetailStore;
    @Nullable private GalleryDetailCacheStore.Request galleryDetailRequest;
    @Nullable private String galleryCacheIdentity;
    private long galleryCacheAuthGeneration = -1;

    public boolean isFavoriteIdentityCurrent() {
        if (requestType != ApiRequestType.FAVORITE && requestType != ApiRequestType.RANDOM_FAVORITE) return true;
        return favoriteAuthGeneration < 0
            || favoriteAuthGeneration == com.theskyc.nreader.settings.AuthStore.identityGeneration();
    }

    public boolean isFavoritePageDeliveryCurrent() {
        OnlineFavoritePageStore.Request request = favoritePageDeliveryRequest;
        return request == null || OnlineFavoritePageStore.isDeliveryCurrent(request);
    }

    public boolean isFavoritePageCacheDeliveryCurrent() {
        OnlineFavoritePageStore.Request request = favoritePageDeliveryRequest;
        return request == null || OnlineFavoritePageStore.isCachedDeliveryCurrent(request);
    }

    @Nullable
    public OnlineFavoritePageStore.Request getFavoritePageDeliveryRequest() {
        return favoritePageDeliveryRequest;
    }

    static boolean isCacheableListRequest(@Nullable ApiRequestType requestType) {
        return requestType == ApiRequestType.BYALL || requestType == ApiRequestType.BYTAG
            || requestType == ApiRequestType.BYSEARCH;
    }

    private boolean isSearchIdentityCurrent() {
        if (!searchAccountScopedCache) return true;
        Context requestContext = context.get();
        return searchAuthGeneration >= 0 && requestContext != null
            && searchAuthGeneration == AuthStore.identityGeneration()
            && Objects.equals(searchCacheIdentity, AuthStore.activeIdentity(requestContext));
    }

    public void cancelRequest() {
        canceled = true;
        ListRequestCoalescer.Lease lease = listRequestLease;
        if (lease != null) {
            lease.cancel();
            return;
        }
        okhttp3.Call call = activeCall;
        if (call != null) call.cancel();
    }

    public void setResultCurrent(@NonNull java.util.function.BooleanSupplier resultCurrent) {
        this.resultCurrent = resultCurrent;
    }

    void setListRequestJoinedCallback(@Nullable Runnable callback) {
        listRequestJoinedCallback = callback;
    }

    public void setDeferredRelatedResponse(@NonNull java.util.function.Consumer<List<SimpleGallery>> callback) {
        deferredRelatedResponse = callback;
    }

    void setWantsDeferredRelated(@NonNull java.util.function.BooleanSupplier wantsRelated) {
        wantsDeferredRelated = wantsRelated;
    }

    void setGalleryCacheScope(@NonNull String source, @NonNull java.util.function.BooleanSupplier current) {
        galleryCacheSource = source;
        galleryCacheScopeCurrent = current;
    }

    public int getResponseCode() {
        return responseCode;
    }

    public String getRetryAfter() {
        return retryAfter;
    }

    protected InspectorV3(Parcel in) {
        sortType = SortType.values()[in.readByte()];
        int searchFlags = in.readByte();
        custom = (searchFlags & PARCEL_CUSTOM_SEARCH) != 0;
        submittedSearch = (searchFlags & PARCEL_SUBMITTED_SEARCH) != 0;
        page = in.readInt();
        pageCount = in.readInt();
        id = in.readInt();
        query = in.readString();
        in.readString(); // Retain the parcel slot for URLs written by older versions.
        requestType = ApiRequestType.values[in.readByte()];
        List<? extends GenericGallery> tmpList = null;
        switch (GenericGallery.Type.values()[in.readByte()]) {
            case LOCAL:
                tmpList = in.createTypedArrayList(LocalGallery.CREATOR);
                break;
            case SIMPLE:
                tmpList = in.createTypedArrayList(SimpleGallery.CREATOR);
                break;
            case COMPLETE:
                tmpList = in.createTypedArrayList(Gallery.CREATOR);
                break;
        }
        if (tmpList != null)
        {
            galleries = new ArrayList<>();
            galleries.addAll(tmpList);
        }
        tags = new HashSet<>(Objects.requireNonNull(in.createTypedArrayList(Tag.CREATOR)));
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            ranges = in.readParcelable(Ranges.class.getClassLoader(), Ranges.class);
        } else {
            ranges = in.readParcelable(Ranges.class.getClassLoader());
        }
        browsedTag = in.readTypedObject(Tag.CREATOR);
        byte matching = in.readByte();
        exactTagMatching = matching == 0 ? null : matching == 1;
        int[] ruleIds = in.createIntArray();
        if (ruleIds != null) setLocalSearchRuleIds(ruleIds);
        if ((searchFlags & PARCEL_MANUAL_TAGS) != 0) {
            manualSearchTagIds = Objects.requireNonNull(in.createIntArray());
        }
        createUrl();
    }

    private InspectorV3(Context context, InspectorResponse response) {
        initialize(context, response);
    }

    /**
     * This method will not run, but a WebView inside MainActivity will do it in its place
     */
    public static InspectorV3 favoriteInspector(Context context, String query, int page, InspectorResponse response) {
        InspectorV3 inspector = new InspectorV3(context, response);
        inspector.page = page;
        inspector.pageCount = 0;
        inspector.query = query == null ? "" : query;
        inspector.requestType = ApiRequestType.FAVORITE;
        inspector.tags = new HashSet<>(1);
        inspector.createUrl();
        return inspector;
    }

    /**
     * @param favorite true if random online favorite, false for general random manga
     */
    public static InspectorV3 randomInspector(Context context, InspectorResponse response, boolean favorite) {
        InspectorV3 inspector = new InspectorV3(context, response);
        inspector.requestType = favorite ? ApiRequestType.RANDOM_FAVORITE : ApiRequestType.RANDOM;
        inspector.createUrl();
        return inspector;
    }

    public static InspectorV3 galleryInspector(Context context, int id, InspectorResponse response) {
        InspectorV3 inspector = new InspectorV3(context, response);
        inspector.id = id;
        inspector.requestType = ApiRequestType.BYSINGLE;
        inspector.createUrl();
        return inspector;
    }

    public static InspectorV3 basicInspector(Context context, int page, InspectorResponse response) {
        return searchInspector(context, null, null, page, Global.getSortType(), null, response);
    }

    public static InspectorV3 tagInspector(Context context, Tag tag, int page, SortType sortType, InspectorResponse response) {
        tag = new Tag(tag.getName(), tag.getCount(), tag.getId(), tag.getType(), TagStatus.DEFAULT);
        Collection<Tag> localRules = Global.isOnlyTag() ? Collections.emptySet() : null;
        InspectorV3 inspector = buildSearch(context, null, localRules, tag, page, sortType, null, response, false, null);
        int browsedId = tag.getId();
        inspector.setLocalSearchRuleIds(inspector.copyPortableTags().stream()
            .filter(condition -> condition.getId() > 0 && condition.getId() != browsedId)
            .mapToInt(Tag::getId).toArray());
        return inspector;
    }

    public static InspectorV3 searchInspector(Context context, String query, Collection<Tag> tags, int page, SortType sortType, @Nullable Ranges ranges, InspectorResponse response) {
        return buildSearch(context, query, tags, null, page, sortType, ranges, response, false, null);
    }

    public static InspectorV3 submittedSearchInspector(Context context, String query, @Nullable Collection<Tag> tags,
        SortType sortType, @Nullable Ranges ranges, InspectorResponse response,
        boolean expectsAccountTags, @Nullable AccountSearchTags accountTags) {
        return submittedSearchInspector(context, query, tags, sortType, ranges, response, expectsAccountTags,
            accountTags, 0);
    }

    public static InspectorV3 submittedSearchInspector(Context context, String query, @Nullable Collection<Tag> tags,
        SortType sortType, @Nullable Ranges ranges, InspectorResponse response,
        boolean expectsAccountTags, @Nullable AccountSearchTags accountTags, int exactTagId) {
        return submittedSearchInspector(context, query, tags, sortType, ranges, response, expectsAccountTags,
            accountTags, exactTagId, null, new int[0]);
    }

    public static InspectorV3 submittedSearchInspector(Context context, String query, @Nullable Collection<Tag> tags,
        SortType sortType, @Nullable Ranges ranges, InspectorResponse response,
        boolean expectsAccountTags, @Nullable AccountSearchTags accountTags, int exactTagId,
        @Nullable Boolean exactTagMatching, int[] localRuleIds) {
        return submittedSearchInspector(context, query, tags, sortType, ranges, response, expectsAccountTags,
            accountTags, exactTagId, exactTagMatching, localRuleIds, new int[0]);
    }

    public static InspectorV3 submittedSearchInspector(Context context, String query, @Nullable Collection<Tag> tags,
        SortType sortType, @Nullable Ranges ranges, InspectorResponse response,
        boolean expectsAccountTags, @Nullable AccountSearchTags accountTags, int exactTagId,
        @Nullable Boolean exactTagMatching, int[] localRuleIds, int[] manualTagIds) {
        InspectorV3 inspector = buildSubmittedSearch(context, query, tags, 1, sortType, ranges, response, accountTags,
            exactTagId, exactTagMatching, localRuleIds, manualTagIds);
        inspector.accountTagSelectionMissing = expectsAccountTags && accountTags == null;
        return inspector;
    }

    private static InspectorV3 buildSubmittedSearch(Context context, String query, @Nullable Collection<Tag> tags,
        int page, SortType sortType, @Nullable Ranges ranges, InspectorResponse response,
        @Nullable AccountSearchTags accountTags, int exactTagId, @Nullable Boolean exactTagMatching,
        int[] localRuleIds, int[] manualTagIds) {
        Set<Integer> localIds = toRuleIdSet(localRuleIds);
        if (tags != null && !localIds.isEmpty()) {
            tags = new ArrayList<>(tags);
            tags.removeIf(tag -> tag.getStatus() == TagStatus.AVOIDED
                && localIds.contains(tag.getId()));
        }
        Tag selected = findBrowsedTag(tags, exactTagId, exactTagMatching);
        InspectorV3 inspector = buildSearch(context, query, tags, selected, page, sortType, ranges, response,
            true, accountTags);
        inspector.localSearchRuleIds = localIds;
        inspector.exactTagMatching = exactTagMatching;
        inspector.manualSearchTagIds = manualTagIds.clone();
        Arrays.sort(inspector.manualSearchTagIds);
        inspector.selectSearchRequestType();
        inspector.createUrl();
        return inspector;
    }

    @Nullable
    private static Tag findBrowsedTag(@Nullable Collection<Tag> tags, int exactTagId,
                                      @Nullable Boolean exactTagMatching) {
        if (exactTagId > 0 && tags != null && !Boolean.FALSE.equals(exactTagMatching)) {
            for (Tag tag : tags) {
                if (isSiteQueryTag(tag) && tag.getId() == exactTagId && tag.getStatus() == TagStatus.ACCEPTED) {
                    return tag;
                }
            }
        }
        return null;
    }

    private void setLocalSearchRuleIds(int[] ruleIds) {
        localSearchRuleIds = toRuleIdSet(ruleIds);
    }

    private static Set<Integer> toRuleIdSet(int[] ruleIds) {
        if (ruleIds.length == 0) return Collections.emptySet();
        Set<Integer> ids = new HashSet<>();
        for (int id : ruleIds) ids.add(id);
        return ids;
    }

    private static InspectorV3 buildSearch(Context context, @Nullable String query,
                                           @Nullable Collection<Tag> tags, @Nullable Tag browsedTag, int page,
                                           SortType sortType, @Nullable Ranges ranges, InspectorResponse response,
                                           boolean submittedSearch, @Nullable AccountSearchTags accountSelection) {
        InspectorV3 inspector = new InspectorV3(context, response);
        inspector.submittedSearch = submittedSearch;
        inspector.custom = tags != null;
        inspector.tags = inspector.custom ? new HashSet<>(tags) : getDefaultTags(!submittedSearch);
        if (!submittedSearch && inspector.custom) {
            inspector.tags.addAll(getLanguageTags(Global.getOnlyLanguage()));
        }
        if (accountSelection != null) {
            inspector.applyAccountTags(accountSelection.scope, accountSelection.tags);
        } else if (!submittedSearch && (!inspector.custom || browsedTag != null)) {
            Login.OnlineTagScope scope = Login.currentOnlineTagScope();
            if (scope != null) inspector.applyAccountTags(scope, Queries.TagTable.getAllOnlineBlacklisted());
        }
        if (browsedTag != null) {
            inspector.browsedTag = browsedTag;
            inspector.tags.add(browsedTag);
            if (inspector.tagsWithoutAccount != null) inspector.tagsWithoutAccount.add(browsedTag);
        }
        inspector.page = page;
        inspector.pageCount = 0;
        inspector.ranges = ranges;
        inspector.query = query == null ? "" : query;
        inspector.sortType = sortType;
        inspector.selectSearchRequestType();
        inspector.createUrl();
        return inspector;
    }

    private void applyAccountTags(Login.OnlineTagScope scope, Collection<Tag> onlineTags) {
        accountTagScope = scope;
        Set<Tag> combined = new HashSet<>(tags);
        List<Tag> queryTags = BlockingRules.accountQueryRules(new ArrayList<>(onlineTags));
        if (scope.isCurrent() && combined.addAll(queryTags)) {
            tagsWithoutAccount = tags;
            tags = combined;
        }
    }

    public boolean isAccountTagScopeCurrent() {
        return !accountTagSelectionMissing && (accountTagScope == null || accountTagScope.isCurrent());
    }

    public boolean usesAccountTagsFrom(@Nullable String account) {
        return accountTagScope != null && accountTagScope.belongsTo(account);
    }

    @Nullable
    public InspectorV3 resumeAccountTags(@NonNull Context context, @NonNull String account, InspectorResponse response) {
        Login.OnlineTagScope scope = Login.currentOnlineTagScope();
        if (!usesAccountTagsFrom(account) || scope == null || !scope.belongsTo(account)) return null;
        InspectorV3 resumed = withoutAccountTags(context, response);
        resumed.applyAccountTags(scope, Queries.TagTable.getAllOnlineBlacklisted());
        resumed.selectSearchRequestType();
        resumed.createUrl();
        return resumed.isAccountTagScopeCurrent() ? resumed : null;
    }

    public boolean excludesTag(@Nullable Tag target) {
        if (target == null || !isSiteQueryTag(target)) return false;
        for (Tag tag : tags)
            if (isSiteQueryTag(tag) && tag.equals(target) && tag.getStatus() == TagStatus.AVOIDED) return true;
        return false;
    }

    public ArrayList<Tag> copyPortableTags() {
        ArrayList<Tag> copy = new ArrayList<>();
        for (Tag tag : tagsWithoutAccount == null ? tags : tagsWithoutAccount)
            if (isSiteQueryTag(tag))
                copy.add(new Tag(tag.getName(), tag.getCount(), tag.getId(), tag.getType(), tag.getStatus()));
        return copy;
    }

    public void requireAccountTagFallback() {
        accountTagSelectionMissing = true;
    }

    public boolean usesCurrentDefaultAccountTags() {
        return accountTagScope == null ? !Login.useAccountTag() : accountTagScope.isCurrent();
    }

    public InspectorV3 withoutAccountTags() {
        if (accountTagScope == null && !accountTagSelectionMissing) return this;
        return withoutAccountTags(context.get(), response);
    }

    private InspectorV3 withoutAccountTags(Context context, InspectorResponse response) {
        InspectorV3 portable = cloneInspector(context, response);
        if (tagsWithoutAccount != null) {
            portable.tags = tagsWithoutAccount;
            portable.selectSearchRequestType();
            portable.createUrl();
        }
        portable.tagsWithoutAccount = null;
        portable.accountTagScope = null;
        portable.accountTagSelectionMissing = false;
        portable.pageCount = 0;
        return portable;
    }

    private void selectSearchRequestType() {
        if (query.isEmpty() && (ranges == null || ranges.isDefault())) {
            switch (tags.size()) {
                case 0:
                    requestType = submittedSearch ? ApiRequestType.BYSEARCH : ApiRequestType.BYALL;
                    if (!submittedSearch) tryByAllPopular();
                    break;
                case 1:
                    Tag tag = tags.iterator().next();
                    if (tag != null && tag.getId() > 0 && tag.getStatus() != TagStatus.AVOIDED
                        && (browsedTag != null || exactTagMatching == null)) {
                        requestType = ApiRequestType.BYTAG;
                        break;
                    }
                default:
                    requestType = ApiRequestType.BYSEARCH;
                    break;
            }
        } else requestType = ApiRequestType.BYSEARCH;
    }

    public static InspectorV3 savedStructuredSearchInspector(Context context, String query,
        Collection<Tag> conditions, int page, SortType sortType, Ranges ranges, InspectorResponse response,
        int browsedTagId, @Nullable Boolean exactTagMatching, int[] localRuleIds, int[] manualTagIds) {
        return buildSubmittedSearch(context, query, conditions, page, sortType, ranges, response, null,
            browsedTagId, exactTagMatching, localRuleIds, manualTagIds);
    }

    public static InspectorV3 savedSearchInspector(Context context, String query, int page, SortType sortType, InspectorResponse response) {
        return savedInspector(context, query, null, page, sortType, response);
    }

    public static InspectorV3 savedHomeInspector(Context context, int page, InspectorResponse response) {
        InspectorV3 inspector = savedSearchInspector(context, "", page, SortType.RECENT_ALL_TIME, response);
        inspector.requestType = ApiRequestType.BYALL;
        inspector.createUrl();
        return inspector;
    }

    public static InspectorV3 savedTagInspector(Context context, Tag tag, int page, SortType sortType, InspectorResponse response) {
        Tag canonical = new Tag(tag.getName(), tag.getCount(), tag.getId(), tag.getType(), TagStatus.DEFAULT);
        return savedInspector(context, "", canonical, page, sortType, response);
    }

    public static InspectorV3 savedTagSearchInspector(Context context, Tag tag, String query,
        Collection<Tag> conditions, int page, SortType sortType, Ranges ranges, InspectorResponse response) {
        return buildSearch(context, query, conditions, tag, page, sortType, ranges, response, true, null);
    }

    private static InspectorV3 savedInspector(Context context, String query, @Nullable Tag tag, int page,
                                               SortType sortType, InspectorResponse response) {
        InspectorV3 inspector = new InspectorV3(context, response);
        inspector.custom = true;
        inspector.tags = new HashSet<>();
        inspector.page = page;
        inspector.pageCount = 0;
        inspector.query = query == null ? "" : query;
        inspector.sortType = sortType;
        inspector.requestType = tag == null ? ApiRequestType.BYSEARCH : ApiRequestType.BYTAG;
        inspector.browsedTag = tag;
        if (tag != null) inspector.tags.add(tag);
        inspector.createUrl();
        return inspector;
    }

    @NonNull
    private static HashSet<Tag> getDefaultTags(boolean includeExclusions) {
        HashSet<Tag> tags = new HashSet<>(Queries.TagTable.getAllStatus(TagStatus.ACCEPTED));
        tags.addAll(getLanguageTags(Global.getOnlyLanguage()));
        if (includeExclusions && Global.removeAvoidedGalleries())
            tags.addAll(BlockingRules.localQueryRules(Queries.TagTable.getAllStatus(TagStatus.AVOIDED)));
        return tags;
    }

    private static Set<Tag> getLanguageTags(Language onlyLanguage) {
        Set<Tag> tags = new HashSet<>();
        if (onlyLanguage == null) return tags;
        switch (onlyLanguage) {
            case ENGLISH:
                tags.add(Queries.TagTable.getTagById(SpecialTagIds.LANGUAGE_ENGLISH));
                break;
            case JAPANESE:
                tags.add(Queries.TagTable.getTagById(SpecialTagIds.LANGUAGE_JAPANESE));
                break;
            case CHINESE:
                tags.add(Queries.TagTable.getTagById(SpecialTagIds.LANGUAGE_CHINESE));
                break;
        }
        return tags;
    }

    @Override
    public int describeContents() {
        return 0;
    }

    @Override
    public void writeToParcel(Parcel dest, int flags) {
        if (accountTagScope != null || accountTagSelectionMissing) {
            withoutAccountTags().writeToParcel(dest, flags);
            return;
        }
        dest.writeByte((byte) (Objects.requireNonNullElse(sortType, SortType.RECENT_ALL_TIME).ordinal()));
        int searchFlags = (custom ? PARCEL_CUSTOM_SEARCH : 0) | (submittedSearch ? PARCEL_SUBMITTED_SEARCH : 0)
            | (manualSearchTagIds.length > 0 ? PARCEL_MANUAL_TAGS : 0);
        dest.writeByte((byte) searchFlags);
        dest.writeInt(page);
        dest.writeInt(pageCount);
        dest.writeInt(id);
        dest.writeString(query);
        dest.writeString(url);
        dest.writeByte(requestType.ordinal());
        if (galleries == null || galleries.isEmpty())
            dest.writeByte((byte) GenericGallery.Type.SIMPLE.ordinal());
        else dest.writeByte((byte) galleries.get(0).getType().ordinal());
        dest.writeTypedList(galleries);
        dest.writeTypedList(new ArrayList<>(tags));
        dest.writeParcelable(ranges, flags);
        dest.writeTypedObject(browsedTag, flags);
        dest.writeByte((byte) (exactTagMatching == null ? 0 : exactTagMatching ? 1 : 2));
        dest.writeIntArray(getLocalSearchRuleIds());
        if (manualSearchTagIds.length > 0) dest.writeIntArray(manualSearchTagIds);
    }

    @Nullable
    public Boolean getExactTagMatching() {
        return exactTagMatching;
    }

    public int[] getLocalSearchRuleIds() {
        return localSearchRuleIds.stream().mapToInt(Integer::intValue).toArray();
    }

    public int[] getManualSearchTagIds() {
        return manualSearchTagIds.clone();
    }

    public String getSearchQuery() {
        return query;
    }

    @Nullable
    public Ranges getSearchRanges() {
        return ranges == null ? null : new Ranges(ranges);
    }

    public boolean hasCurrentAccountTagScope() {
        return accountTagScope != null && isAccountTagScopeCurrent();
    }

    public void initialize(Context context, InspectorResponse response) {
        this.response = response;
        this.deliveryResponse = response;
        this.context = new WeakReference<>(context);
    }

    public InspectorResponse getResponse() {
        return response;
    }

    public void setDeliveryResponse(@NonNull InspectorResponse response) {
        deliveryResponse = response;
    }

    public InspectorV3 cloneInspector(Context context, InspectorResponse response) {
        InspectorV3 inspectorV3 = new InspectorV3(context, response);
        inspectorV3.query = query;
        inspectorV3.url = url;
        inspectorV3.tags = tags;
        inspectorV3.browsedTag = browsedTag;
        inspectorV3.exactTagMatching = exactTagMatching;
        inspectorV3.localSearchRuleIds = localSearchRuleIds;
        inspectorV3.manualSearchTagIds = manualSearchTagIds;
        inspectorV3.tagsWithoutAccount = tagsWithoutAccount;
        inspectorV3.accountTagScope = accountTagScope;
        inspectorV3.accountTagSelectionMissing = accountTagSelectionMissing;
        inspectorV3.submittedSearch = submittedSearch;
        inspectorV3.requestType = requestType;
        inspectorV3.sortType = sortType;
        inspectorV3.pageCount = pageCount;
        inspectorV3.page = page;
        inspectorV3.id = id;
        inspectorV3.custom = custom;
        inspectorV3.ranges = ranges;
        return inspectorV3;
    }

    private void tryByAllPopular() {
        if (sortType != SortType.RECENT_ALL_TIME) {
            requestType = ApiRequestType.BYSEARCH;
            query = "-nclientv3";
        }
    }

    public static boolean isSiteQueryTag(Tag tag) {
        return tag != null && tag.getType() != null && tag.getType().getId() > 0
            && TagCatalog.isCanonicalName(tag.getName());
    }

    private void createUrl() {
        url = buildUrl(true);
    }

    public String getSearchEquivalentUrl() {
        return buildUrl(false);
    }

    private boolean isExplicitSiteTag(Tag tag) {
        return isSiteQueryTag(tag) && tag.getId() > 0 && !localSearchRuleIds.contains(tag.getId())
            && (tagsWithoutAccount == null || tagsWithoutAccount.contains(tag));
    }

    private boolean isExactExplicitTag(Tag tag) {
        return Boolean.TRUE.equals(exactTagMatching) && isExplicitSiteTag(tag);
    }

    @Nullable
    private Tag getTaggedListingTag() {
        if (!query.isEmpty() || (ranges != null && !ranges.isDefault())) return null;
        Tag only = null;
        for (Tag tag : tags) {
            if (!isSiteQueryTag(tag)) continue;
            if (only != null || tag.getStatus() == TagStatus.AVOIDED) return null;
            if (!(tag.getId() > 0 && tag.equals(browsedTag)) && !isExactExplicitTag(tag)) return null;
            only = tag;
        }
        return only;
    }

    private String buildUrl(boolean forRequest) {
        return buildUrl(forRequest, Collections.emptyList());
    }

    private String buildUrl(boolean forRequest, List<Tag> localExclusions) {
        String query;
        try {
            query = this.query == null ? null : URLEncoder.encode(this.query, Charset.defaultCharset().name());
        } catch (UnsupportedEncodingException ignore) {
            query = this.query;
        }
        boolean search = requestType == ApiRequestType.BYSEARCH || requestType == ApiRequestType.BYTAG;
        Tag listingTag = forRequest && search ? getTaggedListingTag() : null;
        // Keep the search identity for bookmarks and account-rule fallback while using the browse endpoint.
        StringBuilder builder = new StringBuilder(Utility.getBaseUrl()).append("api/v2/");
        if (listingTag != null) {
            builder.append("galleries/tagged?tag_id=").append(listingTag.getId())
                .append("&page=").append(page);
            if (sortType != null && sortType.getUrlAddition() != null) {
                builder.append("&sort=").append(sortType.getUrlAddition());
            }
        } else if (requestType == ApiRequestType.BYALL) {
            builder.append("galleries?page=").append(page);
        } else if (requestType == ApiRequestType.RANDOM) {
            builder.append("galleries/random");
        } else if (requestType == ApiRequestType.RANDOM_FAVORITE) {
            builder.append("favorites/random");
        } else if (requestType == ApiRequestType.BYSINGLE) {
            builder.append("galleries/").append(id).append("?include=related,favorite");
        } else if (requestType == ApiRequestType.FAVORITE) {
            builder.append("favorites?page=").append(page);
            if (query != null && !query.isEmpty())
                builder.append("&q=").append(query);
        } else if (search) {
            StringJoiner clauses = new StringJoiner("+");
            if (query != null && !query.isEmpty()) clauses.add(query);
            Set<String> emittedTerms = new HashSet<>();
            List<Tag> queryTags = new ArrayList<>(tags);
            queryTags.addAll(localExclusions);
            for (Tag tt : queryTags) {
                if (!isSiteQueryTag(tt)) continue;
                if (forRequest && tt.getStatus() == TagStatus.AVOIDED && tags.contains(tt)
                    && isExactExplicitTag(tt)) continue;
                String term = tt.toQueryTag();
                if (!emittedTerms.add(term)) continue;
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    clauses.add(URLEncoder.encode(term, Charset.defaultCharset()));
                } else {
                    try {
                        //noinspection CharsetObjectCanBeUsed
                        clauses.add(URLEncoder.encode(term, Charset.defaultCharset().name()));
                    } catch (UnsupportedEncodingException e) {
                        throw new IllegalStateException("Default charset unavailable", e);
                    }
                }
            }
            if (ranges != null && !ranges.isDefault())
                clauses.add(ranges.toQuery());
            if (clauses.length() == 0 && (sortType == null || sortType == SortType.RECENT_ALL_TIME)) {
                return builder.append("galleries?page=").append(page).toString();
            }
            if (clauses.length() == 0) {
                // Search requires a query when the tagged filters are applied only on the client.
                clauses.add(forRequest && Boolean.TRUE.equals(exactTagMatching) && !tags.isEmpty()
                    ? Uri.encode("favorites:>=0") : "-nclientv3");
            }
            builder.append("search?query=").append(clauses);
            builder.append("&page=").append(page);
            if (sortType != null && sortType.getUrlAddition() != null) {
                builder.append("&sort=").append(sortType.getUrlAddition());
            }
        }
        return builder.toString().replace(' ', '+');
    }

    public boolean createDocument() throws IOException {
        if (!isAccountTagScopeCurrent()) throw new IOException("Online tag selection expired");
        if (jsonResponse != null) return true;
        Context requestContext = context.get();
        if (requestContext == null) throw new IOException("Request context unavailable");
        boolean accountFavorites = requestType == ApiRequestType.FAVORITE || requestType == ApiRequestType.RANDOM_FAVORITE;
        String requestUrl = resolveRequestUrl(requestContext, accountFavorites);
        Request.Builder builder = new Request.Builder().url(requestUrl);
        if (accountFavorites) {
            prepareFavoriteList(requestContext);
            builder.tag(ApiAuthInterceptor.ExpectedIdentity.class,
                new ApiAuthInterceptor.ExpectedIdentity(favoriteListSnapshot.identity, this::isFavoriteIdentityCurrent));
        } else if (accountTagScope != null) {
            builder.tag(ApiAuthInterceptor.ExpectedIdentity.class, accountTagScope.expectedIdentity());
        }
        if (requestType == ApiRequestType.FAVORITE) favoriteNetworkRequestAttempted = true;
        else if (isCacheableListRequest(requestType)) searchNetworkRequestAttempted = true;
        if (requestType == ApiRequestType.FAVORITE || isCacheableListRequest(requestType)) {
            String activeIdentity = AuthStore.activeIdentity(requestContext);
            long authGeneration = AuthStore.identityGeneration();
            boolean identityStable = authGeneration >= 0 && (activeIdentity != null
                || (!AuthSessionStore.hasStoredSession(requestContext) && !AuthStore.hasCredentials(requestContext)));
            String identityScope = requestType == ApiRequestType.FAVORITE
                ? ApiAuthInterceptor.fingerprint(favoriteListSnapshot.identity)
                : activeIdentity == null ? "guest" : ApiAuthInterceptor.fingerprint(activeIdentity);
            if (accountTagScope != null) identityScope += ":" + accountTagScope.cacheScopeKey();
            if (identityStable) {
                ListRequestCoalescer.Result shared = ListRequestCoalescer.execute(requestUrl, identityScope,
                    authGeneration, Global.getMirrorGeneration(), Global.getClient(requestContext), builder.build(),
                    () -> canceled, lease -> {
                        listRequestLease = lease;
                        if (canceled) lease.cancel();
                        Runnable callback = listRequestJoinedCallback;
                        if (callback != null) callback.run();
                    });
                responseCode = shared.responseCode;
                retryAfter = shared.retryAfter;
                jsonResponse = shared.body;
                return responseCode == HttpURLConnection.HTTP_OK;
            }
        }

        okhttp3.OkHttpClient client = Global.getClient(requestContext);
        if (trackNetworkExchanges) {
            client = client.newBuilder().addNetworkInterceptor(chain -> {
                networkExchangeStarted.set(true);
                return chain.proceed(chain.request());
            }).build();
        }
        okhttp3.Call call = client.newCall(builder.build());
        activeCall = call;
        if (canceled) call.cancel();
        try (Response response = call.execute()) {
            responseCode = response.code();
            retryAfter = response.header("Retry-After");
            jsonResponse = readResponseBody(response);
            return response.code() == HttpURLConnection.HTTP_OK;
        } finally {
            activeCall = null;
            listRequestLease = null;
        }
    }

    private String readResponseBody(Response response) throws IOException {
        ResponseBody body = response.body();
        if (body == null) throw new IOException("API response body is unavailable");
        return readApiResponseBody(requestType, body);
    }

    static String readApiResponseBody(ApiRequestType requestType, ResponseBody body) throws IOException {
        if (requestType.isSingle())
            return readBoundedResponse(body, MAX_DETAIL_RESPONSE_BYTES, "Gallery detail response");
        return readBoundedListResponse(body);
    }

    static String readListResponseBody(Response response) throws IOException {
        ResponseBody body = response.body();
        if (body == null) throw new IOException("API response body is unavailable");
        return readBoundedListResponse(body);
    }

    private static String readBoundedListResponse(ResponseBody body) throws IOException {
        return readBoundedResponse(body, MAX_LIST_RESPONSE_BYTES, "List response");
    }

    private static String readBoundedResponse(ResponseBody body, long maxBytes, String responseType)
        throws IOException {
        if (body.contentLength() > maxBytes)
            throw new IOException(responseType + " exceeds the supported size limit");

        BufferedSource source = body.source();
        if (source.request(maxBytes + 1) && source.getBuffer().size() > maxBytes)
            throw new IOException(responseType + " exceeds the supported size limit");
        return ResponseBody.create(body.contentType(), source.getBuffer().readByteArray()).string();
    }

    private String resolveRequestUrl(Context requestContext, boolean accountFavorites) {
        String requestUrl = url;
        if (submittedSearch && getTaggedListingTag() == null) {
            List<Tag> exclusions = loadLocalSearchExclusions();
            if (!exclusions.isEmpty()) requestUrl = buildUrl(true, exclusions);
        }
        if (!accountFavorites && accountTagScope == null) return requestUrl;
        okhttp3.HttpUrl parsed = okhttp3.HttpUrl.get(requestUrl);
        okhttp3.HttpUrl base = okhttp3.HttpUrl.get(Utility.getAuthenticatedApiBaseUrl(requestContext));
        return parsed.newBuilder().host(base.host()).port(base.port()).build().toString();
    }

    private void prepareFavoriteList(Context requestContext) throws IOException {
        if (favoriteListSnapshot == null) {
            favoriteAuthGeneration = AuthStore.identityGeneration();
            favoriteListSnapshot = OnlineFavoriteClient.beginFavoriteList(requestContext);
        }
        if (favoriteListSnapshot == null || favoriteAuthGeneration < 0 || !isFavoriteIdentityCurrent())
            throw new IOException("Online identity is unavailable");
    }

    public void parseDocument() throws IOException, InvalidResponseException {
        try {
            if (requestType.isSingle()) doSingleV2();
            else doSearchV2();
        } catch (JSONException e) {
            LogUtility.e("JSON parse error: " + e.getClass().getSimpleName());
            throw new InvalidResponseException();
        }
        jsonResponse = null;
    }

    private void ensureRequestCurrent() throws IOException {
        if (canceled || !resultCurrent.getAsBoolean())
            throw new IOException("API operation expired");
    }

    @Override
    public synchronized void start() {
        if (getState() != State.NEW) return;
        if (deliveryResponse.shouldStart(this))
            super.start();
    }

    @Override
    public void run() {
        LogUtility.d("Starting API request: " + requestType);
        if (deliveryResponse != null) deliveryResponse.onStart();
        try {
            if (requestType == ApiRequestType.BYSINGLE) {
                try {
                    prepareGalleryDetailCache();
                    loadGalleryDetailCache();
                } catch (RuntimeException error) {
                    LogUtility.w("Gallery detail cache is unavailable", error);
                }
            }
            if (requestType == ApiRequestType.FAVORITE) loadFavoritePageCache();
            else if (isCacheableListRequest(requestType)) loadSearchPageCache();
            deliverCachedSearchPage();
            favoriteCacheHit = false;
            if (!createDocument()) {
                if (responseCode == 429) throw new ApiRateLimitException(retryAfter);
                throw new IOException("API request failed: HTTP " + responseCode);
            }
            String favoriteResponseForCache = requestType == ApiRequestType.FAVORITE ? jsonResponse : null;
            String searchResponseForCache = isCacheableListRequest(requestType) ? jsonResponse : null;
            String detailResponseForCache = galleryDetailRequest == null ? null : jsonResponse;
            parseDocument();
            if (requestType == ApiRequestType.FAVORITE && favoritePageCacheUnavailable
                && !isFavoritePageDeliveryCurrent())
                throw new IOException("Unable to maintain online favorite page consistency");
            try {
                saveGalleryDetailCache(detailResponseForCache);
            } catch (RuntimeException error) {
                LogUtility.w("Unable to update gallery detail cache", error);
            }
            if (favoritePageStore != null && favoritePageRequest != null && favoriteResponseForCache != null
                && responseCode == HttpURLConnection.HTTP_OK && !canceled && resultCurrent.getAsBoolean()
                && isFavoriteIdentityCurrent()) {
                OnlineFavoritePageStore.NetworkPageResult cacheResult;
                try {
                    cacheResult = favoritePageStore.saveNetworkPage(favoritePageRequest, favoriteResponseForCache, pageCount,
                        System.currentTimeMillis());
                } catch (RuntimeException error) {
                    LogUtility.w("Unable to update online favorite page cache", error);
                    cacheResult = OnlineFavoritePageStore.NetworkPageResult.FAILED;
                }
                if (cacheResult == OnlineFavoritePageStore.NetworkPageResult.FAILED && page == 1)
                    throw new IOException("Unable to maintain online favorite page consistency");
                if (cacheResult != OnlineFavoritePageStore.NetworkPageResult.INVALIDATED) {
                    favoritePageStore.recordRefreshSuccess(favoritePageRequest);
                    favoriteRefreshSucceeded = true;
                }
            }
            if (searchPageStore != null && searchPageRequest != null && searchResponseForCache != null
                && responseCode == HttpURLConnection.HTTP_OK && !canceled && resultCurrent.getAsBoolean()
                && isSearchIdentityCurrent() && isAccountTagScopeCurrent()
                && searchPageStore.recordRefreshSuccess(searchPageRequest)) {
                searchRefreshSucceeded = true;
                try {
                    searchPageStore.save(searchPageRequest, searchResponseForCache, pageCount,
                        System.currentTimeMillis());
                } catch (RuntimeException error) {
                    LogUtility.w("Unable to update search page cache", error);
                }
            }
            if (deliveryResponse != null && resultCurrent.getAsBoolean() && isFavoriteIdentityCurrent()
                && isSearchIdentityCurrent() && isAccountTagScopeCurrent()
                && isFavoritePageDeliveryCurrent()) {
                deliveryResponse.onSuccess(galleries);
            }
            if (pendingRelated != null && deferredRelatedResponse != null && !canceled
                && wantsDeferredRelated.getAsBoolean()) {
                try {
                    List<SimpleGallery> related = parseDeferredRelated(pendingRelated);
                    hydrateRelatedTags(related);
                    applyRelatedBlocking(related);
                    if (!canceled && resultCurrent.getAsBoolean() && isFavoriteIdentityCurrent())
                        deferredRelatedResponse.accept(related);
                } catch (IOException | RuntimeException error) {
                    if (!canceled) LogUtility.w("Unable to prepare related galleries", error);
                }
            }
        } catch (Exception e) {
            if (galleryDetailStore != null && galleryDetailRequest != null && isGalleryCacheScopeCurrent()
                && galleryDetailStore.recordRefreshFailure(galleryDetailRequest) && galleryDetailCacheDelivered)
                galleryDetailStore.recordCachedFallback(galleryDetailRequest);
            recordFavoriteRefreshFailure();
            recordSearchRefreshFailure();
            if (deliveryResponse != null && resultCurrent.getAsBoolean() && isAccountTagScopeCurrent()
                && (favoriteAuthGeneration < 0 || isFavoriteIdentityCurrent()) && isSearchIdentityCurrent())
                deliveryResponse.onFailure(e);
        } finally {
            if (galleryDetailRequest != null) GalleryDetailCacheStore.finishRequest(galleryDetailRequest);
            if (galleryDetailStore != null) {
                try {
                    galleryDetailStore.close();
                } catch (RuntimeException error) {
                    LogUtility.w("Unable to close gallery detail cache", error);
                }
                galleryDetailStore = null;
                galleryDetailRequest = null;
            }
            if (favoritePageStore != null) {
                if (favoritePageRequest != null) favoritePageStore.finishRequest(favoritePageRequest);
                favoritePageStore.close();
                favoritePageStore = null;
                favoritePageRequest = null;
            } else if (favoritePageRequest != null) {
                OnlineFavoritePageStore.finishNetworkOnlyRequest(favoritePageRequest);
                favoritePageRequest = null;
            }
            if (searchPageStore != null) {
                if (searchPageRequest != null) searchPageStore.finishRequest(searchPageRequest);
                searchPageStore.close();
                searchPageStore = null;
                searchPageRequest = null;
            }
            ListRequestCoalescer.Lease listLease = listRequestLease;
            listRequestLease = null;
            if (listLease != null) listLease.release();
        }
        if (deliveryResponse != null) deliveryResponse.onEnd();
        LogUtility.d("Finished API request: " + requestType);
    }

    private void prepareGalleryDetailCache() {
        Context requestContext = context.get();
        if (galleryCacheSource == null || galleryCacheScopeCurrent == null || requestContext == null
            || canceled || !galleryCacheScopeCurrent.getAsBoolean()) return;
        long generation = AuthStore.identityGeneration();
        if (generation < 0) return;
        String identity = AuthStore.activeIdentity(requestContext);
        if (identity == null && (AuthSessionStore.hasStoredSession(requestContext)
            || AuthStore.hasCredentials(requestContext))) return;
        if (generation != AuthStore.identityGeneration() || !galleryCacheScopeCurrent.getAsBoolean()) return;
        try {
            galleryDetailStore = GalleryDetailCacheStore.open(requestContext);
            galleryDetailRequest = GalleryDetailCacheStore.beginRequest(galleryCacheSource, identity, id);
            galleryCacheIdentity = identity;
            galleryCacheAuthGeneration = generation;
        } catch (RuntimeException error) {
            if (galleryDetailStore != null) {
                try {
                    galleryDetailStore.close();
                } catch (RuntimeException closeError) {
                    error.addSuppressed(closeError);
                }
            }
            galleryDetailStore = null;
            LogUtility.w("Gallery detail cache is unavailable", error);
        }
    }

    private boolean isGalleryCacheScopeCurrent() {
        Context requestContext = context.get();
        if (requestContext == null || galleryCacheScopeCurrent == null || canceled
            || galleryCacheAuthGeneration < 0 || galleryCacheAuthGeneration != AuthStore.identityGeneration()
            || !galleryCacheScopeCurrent.getAsBoolean()
            || !Objects.equals(galleryCacheIdentity, AuthStore.activeIdentity(requestContext))) return false;
        return galleryCacheIdentity != null || (!AuthSessionStore.hasStoredSession(requestContext)
            && !AuthStore.hasCredentials(requestContext));
    }

    private void loadGalleryDetailCache() {
        GalleryDetailCacheStore store = galleryDetailStore;
        GalleryDetailCacheStore.Request request = galleryDetailRequest;
        Context requestContext = context.get();
        if (store == null || request == null || requestContext == null || !isGalleryCacheScopeCurrent()) return;
        GalleryDetailCacheStore.CachedDetail cached = store.load(request, System.currentTimeMillis());
        if (cached == null || !isGalleryCacheScopeCurrent() || !GalleryDetailCacheStore.isCurrent(request)) return;
        Gallery gallery;
        try {
            gallery = Gallery.fromCachedDetail(requestContext, cached.payload);
            if (gallery.getId() != id || !gallery.isValid() || gallery.getGalleryData().isIncomplete()
                || gallery.getPageCount() <= 0 || gallery.getPageCount() != gallery.getGalleryData().getPages().size())
                throw new IOException("Invalid cached gallery detail");
        } catch (IOException | RuntimeException error) {
            store.delete(request);
            store.recordCacheMiss(request);
            LogUtility.w("Discarded invalid cached gallery detail", error);
            return;
        }
        if (deliveryResponse != null && isGalleryCacheScopeCurrent() && GalleryDetailCacheStore.isCurrent(request)) {
            java.util.function.BooleanSupplier valid = () -> isGalleryCacheScopeCurrent()
                && GalleryDetailCacheStore.canDeliverCached(request);
            if (deliveryResponse.onGalleryDetailCacheHit(Collections.singletonList(gallery), cached.syncedAt, valid)) {
                store.recordCacheHit(request);
                galleryDetailCacheDelivered = true;
            }
        }
    }

    private void saveGalleryDetailCache(@Nullable String response) {
        if (response == null || galleryDetailStore == null || galleryDetailRequest == null
            || responseCode != HttpURLConnection.HTTP_OK || !isGalleryCacheScopeCurrent()
            || galleries == null || galleries.size() != 1 || !(galleries.get(0) instanceof Gallery)) return;
        GenericGallery gallery = galleries.get(0);
        if (gallery.getId() != id || !gallery.isValid() || gallery.getGalleryData().isIncomplete()
            || gallery.getPageCount() <= 0 || gallery.getPageCount() != gallery.getGalleryData().getPages().size()) return;
        galleryDetailStore.recordRefreshSuccess(galleryDetailRequest);
        galleryDetailStore.save(galleryDetailRequest, response, System.currentTimeMillis());
    }

    private void loadFavoritePageCache() throws IOException {
        Context requestContext = context.get();
        if (requestContext == null) return;
        String requestUrl = resolveRequestUrl(requestContext, true);
        prepareFavoriteList(requestContext);
        try {
            favoritePageStore = OnlineFavoritePageStore.open(requestContext);
            favoritePageRequest = favoritePageStore.beginRequest(favoriteListSnapshot.identity, requestUrl);
            favoritePageDeliveryRequest = favoritePageRequest;
        } catch (RuntimeException error) {
            if (favoritePageStore != null) favoritePageStore.close();
            favoritePageStore = null;
            favoritePageCacheUnavailable = true;
            LogUtility.w("Online favorite page cache is unavailable", error);
            try {
                favoritePageRequest = OnlineFavoritePageStore.beginNetworkOnlyRequest(
                    requestContext, favoriteListSnapshot.identity, requestUrl);
            } catch (RuntimeException journalError) {
                LogUtility.w("Unable to verify online favorite page delivery", journalError);
            }
            if (favoritePageRequest == null)
                throw new IOException("Unable to verify online favorite page consistency");
            favoritePageDeliveryRequest = favoritePageRequest;
            return;
        }
        OnlineFavoritePageStore.CachedPage cached = favoritePageStore.load(favoritePageRequest,
            System.currentTimeMillis());
        if (cached == null || canceled || !resultCurrent.getAsBoolean() || !isFavoriteIdentityCurrent()
            || !favoritePageStore.isCurrent(favoritePageRequest)) return;

        favoriteCacheHit = true;
        responseCode = HttpURLConnection.HTTP_OK;
        jsonResponse = cached.payload;
        try {
            parseDocument();
        } catch (Exception error) {
            favoritePageStore.recordCacheMiss(favoritePageRequest);
            favoritePageStore.delete(favoritePageRequest);
            favoriteCacheHit = false;
            galleries = null;
            pageCount = -1;
            jsonResponse = null;
            LogUtility.w("Discarded invalid online favorite page cache", error);
            return;
        }
        if (deliveryResponse != null && resultCurrent.getAsBoolean() && !canceled
            && isFavoriteIdentityCurrent() && isFavoritePageCacheDeliveryCurrent()
            && favoritePageStore.recordCacheHit(favoritePageRequest)) {
            deliveryResponse.onCacheHit(galleries, cached.syncedAt);
            favoriteCacheDelivered = true;
        }
    }

    private void recordFavoriteRefreshFailure() {
        if (!favoriteNetworkRequestAttempted || favoriteRefreshSucceeded || canceled
            || !resultCurrent.getAsBoolean() || !isFavoriteIdentityCurrent()
            || favoritePageStore == null || favoritePageRequest == null) return;
        if (favoritePageStore.recordRefreshFailure(favoritePageRequest) && favoriteCacheDelivered)
            favoritePageStore.recordCachedFallback(favoritePageRequest);
    }

    private void loadSearchPageCache() {
        Context requestContext = context.get();
        if (requestContext == null || canceled || !resultCurrent.getAsBoolean()
            || !isAccountTagScopeCurrent()) return;

        searchAccountScopedCache = accountTagScope != null;
        if (searchAccountScopedCache) {
            searchAuthGeneration = AuthStore.identityGeneration();
            searchCacheIdentity = AuthStore.activeIdentity(requestContext);
            if (searchAuthGeneration < 0 || searchCacheIdentity == null) return;
        } else {
            searchAuthGeneration = -1;
            searchCacheIdentity = null;
        }

        String requestUrl = resolveRequestUrl(requestContext, false);
        try {
            searchPageStore = SearchPageStore.open(requestContext);
            searchPageRequest = searchPageStore.beginRequest(searchCacheIdentity, requestUrl);
        } catch (RuntimeException error) {
            if (searchPageStore != null) searchPageStore.close();
            searchPageStore = null;
            LogUtility.w("Search page cache is unavailable", error);
            return;
        }

        SearchPageStore.CachedPage cached = searchPageStore.load(searchPageRequest,
            System.currentTimeMillis());
        if (cached == null || canceled || !resultCurrent.getAsBoolean() || !isSearchIdentityCurrent()
            || !isAccountTagScopeCurrent() || !searchPageStore.isCurrent(searchPageRequest)) return;

        responseCode = HttpURLConnection.HTTP_OK;
        pageCount = cached.pageCount;
        jsonResponse = cached.payload;
        try {
            parseDocument();
        } catch (Exception error) {
            searchPageStore.recordCacheMiss(searchPageRequest);
            searchPageStore.delete(searchPageRequest);
            galleries = null;
            pageCount = -1;
            jsonResponse = null;
            LogUtility.w("Discarded invalid search page cache", error);
            return;
        }
        cachedSearchGalleries = new ArrayList<>(galleries);
        cachedSearchSyncedAt = cached.syncedAt;
    }

    private void deliverCachedSearchPage() {
        List<GenericGallery> cached = cachedSearchGalleries;
        cachedSearchGalleries = null;
        if (cached == null || deliveryResponse == null || canceled || !resultCurrent.getAsBoolean()
            || !isSearchIdentityCurrent() || !isAccountTagScopeCurrent() || searchPageStore == null
            || searchPageRequest == null || !searchPageStore.isCurrent(searchPageRequest)) return;
        if (searchPageStore.recordCacheHit(searchPageRequest)) {
            deliveryResponse.onCacheHit(cached, cachedSearchSyncedAt);
            searchCacheDelivered = true;
        }
    }

    private void recordSearchRefreshFailure() {
        if (!searchNetworkRequestAttempted || searchRefreshSucceeded || canceled
            || !resultCurrent.getAsBoolean() || !isSearchIdentityCurrent() || !isAccountTagScopeCurrent()
            || searchPageStore == null || searchPageRequest == null) return;
        if (searchPageStore.recordRefreshFailure(searchPageRequest) && searchCacheDelivered)
            searchPageStore.recordCachedFallback(searchPageRequest);
    }

    private void filterDocumentTags() {
        if (galleries.isEmpty() || tags == null || tags.isEmpty()) return;
        List<Tag> identifiedTags = new ArrayList<>();
        for (Tag tag : tags) {
            if (isSiteQueryTag(tag) && tag.getId() > 0
                && (exactTagMatching == null || !isExplicitSiteTag(tag))) identifiedTags.add(tag);
        }
        if (identifiedTags.isEmpty()) return;
        galleries.removeIf(result -> {
            SimpleGallery gallery = (SimpleGallery) result;
            for (Tag tag : identifiedTags) {
                boolean include = tag.getStatus() != TagStatus.AVOIDED;
                if (gallery.hasSiteTag(tag) != include) return true;
            }
            return false;
        });
    }

    private List<Tag> getExactMatchTags() {
        ArrayList<Tag> exact = new ArrayList<>();
        if (isSiteQueryTag(browsedTag) && browsedTag.getId() > 0) exact.add(browsedTag);
        for (Tag tag : tags) {
            if (!tag.equals(browsedTag) && isExactExplicitTag(tag)) exact.add(tag);
        }
        return exact;
    }

    private static boolean matchesExactTags(SimpleGallery gallery, List<Tag> exact) {
        for (Tag tag : exact) {
            boolean included = tag.getStatus() != TagStatus.AVOIDED;
            if (gallery.hasReturnedTagId(tag.getId()) != included) return false;
        }
        return true;
    }

    private List<Tag> loadLocalSearchExclusions() {
        if (localSearchExclusions != null) return localSearchExclusions;
        if (!custom && !Global.removeAvoidedGalleries()) {
            localSearchExclusions = Collections.emptyList();
        } else {
            Set<Tag> conditions = tagsWithoutAccount == null ? tags : tagsWithoutAccount;
            List<Tag> exclusions = BlockingRules.localQueryRules(Queries.TagTable.getAllStatus(TagStatus.AVOIDED));
            exclusions.removeIf(rule -> conditions.contains(rule)
                || Arrays.binarySearch(manualSearchTagIds, rule.getId()) >= 0);
            localSearchExclusions = exclusions;
        }
        return localSearchExclusions;
    }

    private Set<Integer> getLocalExclusionIds() {
        if (!submittedSearch || getTaggedListingTag() == null) return Collections.emptySet();
        Set<Integer> excludedIds = new HashSet<>();
        for (Tag rule : loadLocalSearchExclusions()) {
            if (rule.getId() > 0) excludedIds.add(rule.getId());
        }
        return excludedIds;
    }

    /**
     * Parse single gallery from API v2 response.
     * For RANDOM, the response is just {"id": N}, so we fetch the full detail.
     */
    private void doSingleV2() throws IOException, JSONException {
        galleries = new ArrayList<>(1);
        JSONObject v2 = new JSONObject(jsonResponse);
        if (v2.has("error")) return;

        // Random endpoint returns only {"id": N} — fetch full gallery detail
        if (!v2.has("title") && v2.has("id")) {
            ensureRequestCurrent();
            int galleryId = v2.getInt("id");
            String detailUrl = Utility.getBaseUrl() + "api/v2/galleries/" + galleryId + "?include=related,favorite";
            okhttp3.Call call = Global.getClient(context.get()).newCall(new Request.Builder().url(detailUrl).build());
            activeCall = call;
            if (canceled) call.cancel();
            try (Response resp = call.execute()) {
                ensureRequestCurrent();
                ResponseBody detailBody = resp.body();
                if (detailBody == null) throw new IOException("Gallery detail response body is unavailable");
                String body = readBoundedResponse(detailBody, MAX_DETAIL_RESPONSE_BYTES, "Gallery detail response");
                if (resp.code() != HttpURLConnection.HTTP_OK) return;
                v2 = new JSONObject(body);
            } finally {
                activeCall = null;
            }
        }

        // Handle related galleries
        List<SimpleGallery> relatedList = new ArrayList<>();
        JSONArray relatedArr = v2.optJSONArray("related");
        if (deferredRelatedResponse != null) {
            pendingRelated = relatedArr == null ? new JSONArray() : relatedArr;
        } else if (relatedArr != null) {
            for (int i = 0; i < relatedArr.length(); i++) {
                relatedList.add(SimpleGallery.fromV2ListItem(context.get(), relatedArr.getJSONObject(i)));
            }
            hydrateRelatedTags(relatedList);
            applyRelatedBlocking(relatedList);
        }

        Object favoriteValue = v2.opt("is_favorited");
        Boolean isFavorite = favoriteValue instanceof Boolean ? (Boolean) favoriteValue : null;

        Gallery gallery = new Gallery(context.get(), v2.toString(), relatedList, isFavorite);
        galleries.add(gallery);
    }

    private List<SimpleGallery> parseDeferredRelated(JSONArray related) {
        List<SimpleGallery> result = new ArrayList<>();
        for (int index = 0; index < related.length() && !canceled; index++) {
            try {
                result.add(SimpleGallery.fromV2ListItem(context.get(), related.getJSONObject(index)));
            } catch (JSONException | RuntimeException error) {
                LogUtility.w("Unable to parse related gallery at index " + index);
            }
        }
        return result;
    }

    private static void applyRelatedBlocking(List<SimpleGallery> related) {
        if (!related.isEmpty()) {
            BlockingPolicy policy = BlockingPolicy.read(true, Collections.emptySet());
            related.removeIf(policy::hideOrMark);
        }
    }

    private void hydrateRelatedTags(List<SimpleGallery> related) throws IOException {
        Set<Integer> missingIds = new LinkedHashSet<>();
        for (SimpleGallery gallery : related) missingIds.addAll(gallery.getTagIds());
        if (missingIds.isEmpty() || context.get() == null) return;

        ArrayList<Integer> batch = new ArrayList<>(100);
        ArrayList<Tag> fetched = new ArrayList<>();
        for (int id : missingIds) {
            ensureRequestCurrent();
            batch.add(id);
            if (batch.size() == 100) {
                fetchTagBatch(batch, fetched);
                batch.clear();
            }
        }
        if (!batch.isEmpty()) fetchTagBatch(batch, fetched);
        for (SimpleGallery gallery : related) gallery.replaceTagsFromLookup(fetched);
    }

    private void fetchTagBatch(List<Integer> ids, List<Tag> destination) throws IOException {
        ensureRequestCurrent();
        StringBuilder query = new StringBuilder();
        for (int id : ids) {
            if (query.length() > 0) query.append(',');
            query.append(id);
        }
        String url = Utility.getBaseUrl() + "api/v2/tags/ids?ids=" + query;
        okhttp3.Call call = Global.getClient(context.get()).newCall(new Request.Builder().url(url).build());
        activeCall = call;
        if (canceled) call.cancel();
        try (Response response = call.execute()) {
            ensureRequestCurrent();
            if (!response.isSuccessful() || response.body() == null) {
                LogUtility.w("Unable to load related gallery tags: HTTP " + response.code());
                return;
            }
            JSONArray tags = new JSONArray(readBoundedResponse(response.body(), MAX_LIST_RESPONSE_BYTES,
                "Tag ID response"));
            for (int i = 0; i < tags.length(); i++) {
                JSONObject json = tags.getJSONObject(i);
                Tag tag = new Tag(json.getString("name"), json.optInt("count"), json.getInt("id"),
                    TagType.typeByName(json.getString("type")), TagStatus.DEFAULT);
                Queries.TagTable.insert(tag);
                destination.add(tag);
            }
        } catch (IOException | JSONException e) {
            if (!canceled && resultCurrent.getAsBoolean())
                LogUtility.w("Unable to load missing related gallery tags", e);
            if (!canceled && !resultCurrent.getAsBoolean()) throw new IOException("API operation expired");
        } finally {
            activeCall = null;
        }
    }

    /**
     * Parse search/list results from API v2 response.
     * v2 list items have: id, media_id, thumbnail, english_title, japanese_title, tag_ids, num_pages
     */
    private void doSearchV2() throws InvalidResponseException, JSONException {
        JSONObject json = new JSONObject(jsonResponse);
        if (!json.has("result"))
            throw new InvalidResponseException();
        JSONArray results = json.getJSONArray("result");
        galleries = new ArrayList<>(results.length());
        List<Tag> exact = getExactMatchTags();
        Set<Integer> localExclusions = results.length() == 0 ? Collections.emptySet() : getLocalExclusionIds();
        Set<Integer> explicitIds = toRuleIdSet(manualSearchTagIds);
        if (submittedSearch) {
            explicitIds = new HashSet<>(explicitIds);
            for (Tag tag : tags) if (isExplicitSiteTag(tag)) explicitIds.add(tag.getId());
        }
        BlockingPolicy blocking = BlockingPolicy.read(accountTagScope != null || requestType == ApiRequestType.FAVORITE,
            explicitIds);
        boolean trackFavorites = requestType == ApiRequestType.FAVORITE && responseCode == HttpURLConnection.HTTP_OK
            && !favoriteCacheHit && !canceled && context.get() != null;
        List<Integer> favoriteIds = trackFavorites ? new ArrayList<>(results.length()) : Collections.emptyList();
        for (int i = 0; i < results.length(); i++) {
            JSONObject item = results.getJSONObject(i);
            if (!exact.isEmpty() && item.optJSONArray("tag_ids") == null) continue;
            SimpleGallery gallery = SimpleGallery.fromV2ListItem(context.get(), item);
            if (trackFavorites) favoriteIds.add(gallery.getId());
            if (matchesExactTags(gallery, exact) && !gallery.hasAnyReturnedTagId(localExclusions)
                && !blocking.hideOrMark(gallery))
                galleries.add(gallery);
        }
        Context resultContext = context.get();
        if (trackFavorites && resultContext != null) {
            OnlineFavoriteClient.acceptFavoriteList(resultContext, favoriteListSnapshot, favoriteIds);
        }
        pageCount = json.optInt("num_pages", Math.max(1, page));
        if (Global.isExactTagMatch())
            filterDocumentTags();
    }

    public void setSortType(SortType sortType) {
        this.sortType = sortType;
        if (this.requestType == ApiRequestType.BYALL)
            tryByAllPopular();
        createUrl();
    }

    @Nullable
    public SortType getSortType() {
        return sortType;
    }

    public int getPage() {
        return page;
    }

    public void setPage(int page) {
        this.page = page;
        createUrl();
    }

    public List<GenericGallery> getGalleries() {
        return galleries;
    }

    public String getUrl() {
        return url;
    }

    public String getBrowserUrl() {
        InspectorV3 portable = withoutAccountTags();
        List<Tag> exclusions = localSearchExclusions;
        return exclusions == null || exclusions.isEmpty() ? portable.getUrl() : portable.buildUrl(true, exclusions);
    }

    public ApiRequestType getRequestType() {
        return requestType;
    }

    public int getPageCount() {
        return pageCount;
    }

    public Tag getTag() {
        if (browsedTag != null) return browsedTag;
        Tag t = null;
        if (tags == null) return null;
        for (Tag tt : tags) {
            if (tt.getType() != TagType.LANGUAGE)
                return tt;
            t = tt;
        }
        return t;
    }

    @Nullable
    public Tag getBrowsedTag() {
        return browsedTag;
    }

    public static class InvalidResponseException extends Exception {
        public InvalidResponseException() {
            super();
        }
    }

    public interface InspectorResponse {
        boolean shouldStart(InspectorV3 inspector);

        void onSuccess(List<GenericGallery> galleries);

        default void onCacheHit(List<GenericGallery> galleries, long syncedAt) {
        }

        default boolean onGalleryDetailCacheHit(List<GenericGallery> galleries, long syncedAt,
                                                java.util.function.BooleanSupplier valid) {
            return false;
        }

        void onFailure(Exception e);

        void onStart();

        void onEnd();
    }

    public static abstract class DefaultInspectorResponse implements InspectorResponse {
        @Override
        public boolean shouldStart(InspectorV3 inspector) {
            return true;
        }

        @Override
        public void onStart() {
        }

        @Override
        public void onEnd() {
        }

        @Override
        public void onSuccess(List<GenericGallery> galleries) {
        }

        @Override
        public void onFailure(Exception e) {
            LogUtility.e("Inspector request failed: " + e.getClass().getSimpleName());
        }
    }
}
