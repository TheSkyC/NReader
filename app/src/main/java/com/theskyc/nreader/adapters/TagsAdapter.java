// Modified for NReader by TheSkyC (2026); see NOTICE.
package com.theskyc.nreader.adapters;

import android.content.SharedPreferences;
import android.text.format.DateUtils;
import android.util.JsonWriter;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.constraintlayout.widget.ConstraintLayout;
import androidx.core.view.ViewCompat;
import androidx.recyclerview.widget.RecyclerView;

import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.theskyc.nreader.R;
import com.theskyc.nreader.TagFilterActivity;
import com.theskyc.nreader.api.components.Tag;
import com.theskyc.nreader.api.ApiRateLimitException;
import com.theskyc.nreader.api.ApiRateLimiter;
import com.theskyc.nreader.api.enums.TagStatus;
import com.theskyc.nreader.api.enums.TagType;
import com.theskyc.nreader.async.database.Queries;
import com.theskyc.nreader.async.database.TagRowPages;
import com.theskyc.nreader.async.database.TagRuleEdits;
import com.theskyc.nreader.components.feedback.FeedbackCenter;
import com.theskyc.nreader.components.feedback.FeedbackMessage;
import com.theskyc.nreader.loginapi.LoadTags;
import com.theskyc.nreader.settings.ApiAuthInterceptor;
import com.theskyc.nreader.settings.AuthStore;
import com.theskyc.nreader.settings.Global;
import com.theskyc.nreader.settings.Login;
import com.theskyc.nreader.settings.TagLanguage;
import com.theskyc.nreader.settings.TagV2;
import com.theskyc.nreader.ui.TagLabel;
import com.theskyc.nreader.utility.ImageDownloadUtility;
import com.theskyc.nreader.utility.Utility;

import java.io.IOException;
import java.io.StringWriter;
import java.util.Locale;
import java.util.Objects;

import org.json.JSONException;
import org.json.JSONObject;

import okhttp3.Call;
import okhttp3.Callback;
import okhttp3.MediaType;
import okhttp3.Request;
import okhttp3.RequestBody;
import okhttp3.Response;

public class TagsAdapter extends RecyclerView.Adapter<TagsAdapter.ViewHolder> {
    private static final int VIEW_TYPE_STANDARD = 0;
    private static final int VIEW_TYPE_COMPACT = 1;
    @NonNull
    private final TagFilterActivity context;
    private final boolean logged = Login.isLogged();
    private final String identity;
    private volatile boolean closed;
    private final Runnable authObserver;
    private final TagType type;
    private final TagMode tagMode;
    private String lastQuery = null;
    private final TagRowPages rows;
    private long displayedOnlineRevision = -1;
    private boolean resultsReady;
    private boolean compactRows;
    @Nullable private Runnable resultsChangedListener;

    public TagsAdapter(@NonNull TagFilterActivity cont, String query, boolean online) {
        this(cont, query, online, new TagRowPages());
    }

    TagsAdapter(@NonNull TagFilterActivity cont, String query, boolean online, TagRowPages rows) {
        this.context = cont;
        this.rows = rows;
        this.identity = AuthStore.activeIdentity(cont);
        this.authObserver = createAuthObserver();
        this.type = null;
        this.tagMode = online ? TagMode.ONLINE : TagMode.OFFLINE;
        AuthStore.observeIdentityChanges(authObserver);
        filter(query);
    }

    public TagsAdapter(@NonNull TagFilterActivity cont, String query, TagType type) {
        this(cont, query, type, new TagRowPages());
    }

    TagsAdapter(@NonNull TagFilterActivity cont, String query, TagType type, TagRowPages rows) {
        this.context = cont;
        this.rows = rows;
        this.identity = AuthStore.activeIdentity(cont);
        this.authObserver = createAuthObserver();
        this.type = type;
        this.tagMode = TagMode.TYPE;
        AuthStore.observeIdentityChanges(authObserver);
        filter(query);
    }

    public void filter(String query) {
        lastQuery = query == null ? "" : query;
        resultsReady = false;
        notifyResultsChanged();
        String requestedQuery = lastQuery;
        boolean sortedByName = TagV2.isSortedByName();
        TagStatus statusFilter = tagMode == TagMode.TYPE ? TagV2.getStatusFilter() : null;
        boolean translatedOnly = tagMode == TagMode.TYPE && TagV2.isTranslatedOnly();
        Locale uiLocale = TagLanguage.current(context);
        long requestedRevision = tagMode == TagMode.ONLINE ? Login.currentOnlineTagsRevision() : -1;
        if (tagMode == TagMode.ONLINE && displayedOnlineRevision != requestedRevision && rows.size() > 0) {
            clearVisibleRows();
        }
        rows.load(() -> Queries.TagTable.getFilterCursor(requestedQuery, type, tagMode == TagMode.ONLINE,
                sortedByName, uiLocale, statusFilter, translatedOnly),
            () -> tagMode != TagMode.ONLINE || (Objects.equals(identity, AuthStore.activeIdentity(context))
                && requestedRevision >= 0 && requestedRevision == Login.currentOnlineTagsRevision()), (oldCount, newCount) -> {
            displayedOnlineRevision = newCount == 0 ? -1 : requestedRevision;
            if (newCount > oldCount) notifyItemRangeInserted(oldCount, newCount - oldCount);
            else if (oldCount > newCount) notifyItemRangeRemoved(newCount, oldCount - newCount);
            notifyItemRangeChanged(0, Math.min(newCount, oldCount));
            resultsReady = true;
            notifyResultsChanged();
        }, this::notifyItemRangeChanged);
    }

    public boolean areResultsReady() {
        return resultsReady;
    }

    public void setResultsChangedListener(@Nullable Runnable listener) {
        resultsChangedListener = listener;
        notifyResultsChanged();
    }

    public void setCompactRows(boolean compactRows) {
        if (this.compactRows == compactRows) return;
        this.compactRows = compactRows;
        notifyDataSetChanged();
    }

    private void notifyResultsChanged() {
        if (resultsChangedListener != null) resultsChangedListener.run();
    }

    public void close() {
        closed = true;
        resultsChangedListener = null;
        AuthStore.removeIdentityObserver(authObserver);
        rows.close();
    }


    private Runnable createAuthObserver() {
        return () -> {
            if (tagMode == TagMode.ONLINE && !Objects.equals(identity, AuthStore.activeIdentity(context))) context.runOnUiThread(() -> {
                if (closed) return;
                clearVisibleRows();
            });
        };
    }

    private void clearVisibleRows() {
        int previous = rows.size();
        displayedOnlineRevision = -1;
        rows.clear();
        if (previous > 0) notifyItemRangeRemoved(0, previous);
    }

    @NonNull
    @Override
    public TagsAdapter.ViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        int layout = viewType == VIEW_TYPE_COMPACT ? R.layout.entry_tag_compact_layout : R.layout.entry_tag_layout;
        return new TagsAdapter.ViewHolder(LayoutInflater.from(parent.getContext()).inflate(layout, parent, false));
    }

    @Override
    public int getItemViewType(int position) {
        return compactRows ? VIEW_TYPE_COMPACT : VIEW_TYPE_STANDARD;
    }

    @Override
    public void onBindViewHolder(@NonNull final TagsAdapter.ViewHolder holder, int position) {
        TagRowPages.Row row = rows.get(position);
        if (row == null) {
            holder.title.setText(null);
            holder.count.setText(null);
            holder.imgView.setImageDrawable(null);
            holder.master.setOnClickListener(null);
            holder.master.setOnLongClickListener(null);
            holder.master.setClickable(false);
            holder.master.setLongClickable(false);
            holder.master.setFocusable(false);
            ViewCompat.setStateDescription(holder.master, null);
            holder.master.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);
            return;
        }
        holder.master.setFocusable(true);
        holder.master.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_AUTO);
        final Tag ent = row.tag;
        String canonical = ent.getName().isEmpty() ? Integer.toString(ent.getId()) : ent.getName();
        holder.title.setText(TagLabel.format(holder.title, canonical, row.displayName));
        holder.count.setText(holder.itemView.getContext().getString(R.string.display_integer, ent.getCount()));
        holder.master.setOnClickListener(v -> {
            switch (tagMode) {
                case OFFLINE:
                case TYPE:
                    if (closed) break;
                    TagV2.recordRecentTag(context, ent);
                    TagRuleEdits.cycle(ent, true, result -> {
                        if (closed || context.isFinishing() || context.isDestroyed()) return;
                        if (result.outcome == TagRuleEdits.Outcome.LIMIT_REACHED) {
                            showTagFeedback(context.getResources().getQuantityString(
                                R.plurals.tags_max_reached, TagV2.MAXTAGS, TagV2.MAXTAGS),
                                FeedbackMessage.Category.WARNING, FeedbackMessage.Priority.NORMAL,
                                "tag-rule-limit", 5000);
                        } else if (result.outcome == TagRuleEdits.Outcome.FAILED
                            || result.outcome == TagRuleEdits.Outcome.SUPERSEDED) {
                            showTagFeedback(context.getString(R.string.local_tag_rule_save_error),
                                FeedbackMessage.Category.ERROR, FeedbackMessage.Priority.ROUTINE,
                                "tag-rule-error", 4000);
                        }
                    });
                    break;
                case ONLINE:
                    onlineTagUpdate(ent, false);
                    break;
            }

        });
        if (tagMode != TagMode.ONLINE && logged) holder.master.setOnLongClickListener(view -> {
            if (!Login.isOnlineTags(ent)) showBlacklistDialog(ent);
            else
                showTagFeedback(context.getString(R.string.tag_already_in_blacklist),
                    FeedbackMessage.Category.NEUTRAL, FeedbackMessage.Priority.ROUTINE,
                    "online-blacklist-already-set", 2800);
            return true;
        });
        TagStatus status = tagMode == TagMode.ONLINE ? TagStatus.AVOIDED : ent.getStatus();
        int statusLabel = tagMode == TagMode.ONLINE ? R.string.tag_rule_online_blocked
            : status == TagStatus.ACCEPTED ? R.string.tag_rule_accepted
            : status == TagStatus.AVOIDED ? R.string.tag_rule_avoided : R.string.tag_rule_unset;
        ViewCompat.setStateDescription(holder.master, context.getString(statusLabel));
        updateLogo(holder.imgView, status);
    }

    @Override
    public int getItemCount() {
        return rows.size();
    }

    private void showBlacklistDialog(final Tag tag) {
        MaterialAlertDialogBuilder builder = new MaterialAlertDialogBuilder(context);
        builder.setIcon(R.drawable.ic_star_border).setTitle(R.string.add_to_online_blacklist).setMessage(R.string.are_you_sure);
        builder.setPositiveButton(R.string.yes, (dialogInterface, i) -> {
            onlineTagUpdate(tag, true);
        }).setNegativeButton(R.string.no, null).show();
    }

    private void onlineTagUpdate(final Tag tag, final boolean add) {
        long operation = identity == null ? -1 : Login.beginOnlineTagMutation(context, identity);
        if (operation < 0) {
            showTagFeedback(context.getString(R.string.online_blacklist_update_error),
                FeedbackMessage.Category.ERROR, FeedbackMessage.Priority.NORMAL,
                "online-blacklist-update", 4500);
            return;
        }
        try {
        StringWriter sw = new StringWriter();
        JsonWriter jw = new JsonWriter(sw);
        jw.beginObject().name("added").beginArray();
        if (add) jw.value(tag.getId());
        jw.endArray().name("removed").beginArray();
        if (!add) jw.value(tag.getId());
        jw.endArray().endObject();

        final String url = Utility.getAuthenticatedApiBaseUrl(context) + "blacklist";
        final RequestBody ss = RequestBody.create(sw.toString(), MediaType.get("application/json"));
        Global.getClient(context).newBuilder().retryOnConnectionFailure(false)
            .followRedirects(false).followSslRedirects(false).build()
            .newCall(new Request.Builder().url(url).post(ss)
                .tag(ApiAuthInterceptor.ExpectedIdentity.class, new ApiAuthInterceptor.ExpectedIdentity(identity,
                    () -> Login.isOnlineTagMutationCurrent(context, identity, operation))).build())
            .enqueue(new Callback() {
                @Override
                public void onFailure(@NonNull Call call, @NonNull IOException e) {
                    failedOnlineTagUpdate(operation, e instanceof ApiRateLimitException
                        ? Math.max(0, ((ApiRateLimitException) e).getRetryAfterMillis()) : -1);
                }

                @Override
                public void onResponse(@NonNull Call call, @NonNull Response response) {
                    try (response) {
                        if (response.code() == 429) {
                            failedOnlineTagUpdate(operation, Math.max(0, ApiRateLimiter.parseRetryAfter(
                                response.header("Retry-After"), System.currentTimeMillis())));
                            return;
                        }
                        if (!response.isSuccessful() || response.body() == null
                            || response.body().contentLength() > 65536
                            || response.body().source().request(65537)) throw new IOException("Blacklist update failed");
                        JSONObject result = new JSONObject(response.body().source().readUtf8());
                        if (!(result.opt("success") instanceof Boolean) || !result.getBoolean("success")
                            || result.getInt("count") < 0)
                            throw new IOException("Blacklist update rejected");
                        if (!Login.finishOnlineTagMutation(context, identity, operation, tag, add)) return;
                        context.runOnUiThread(() -> {
                            if (!closed && !context.isFinishing() && !context.isDestroyed()) filter(lastQuery);
                        });
                    } catch (IOException | JSONException | RuntimeException exception) {
                        failedOnlineTagUpdate(operation, -1);
                    }
                }
            });
        } catch (IOException | RuntimeException exception) {
            failedOnlineTagUpdate(operation, -1);
        }
    }

    private void failedOnlineTagUpdate(long operation, long retryAfterMillis) {
        if (!Login.invalidateOnlineTags(identity, operation)) return;
        if (identity.equals(AuthStore.activeIdentity(context)))
            new LoadTags(context, (successful, rateLimit) -> context.runOnUiThread(() -> {
                if (!closed && !context.isFinishing() && !context.isDestroyed()) {
                    filter(lastQuery);
                }
            })).start();
        context.runOnUiThread(() -> {
            if (!closed && !context.isFinishing() && !context.isDestroyed()) {
                showTagFeedback(retryAfterMillis > 0 && retryAfterMillis <= 7L * 24 * 60 * 60 * 1000
                        ? context.getString(R.string.api_rate_limited_until, DateUtils.formatDateTime(context,
                            System.currentTimeMillis() + retryAfterMillis,
                            DateUtils.FORMAT_SHOW_DATE | DateUtils.FORMAT_SHOW_TIME))
                        : retryAfterMillis >= 0 ? context.getString(R.string.api_rate_limited)
                            : context.getString(R.string.online_blacklist_update_error),
                    FeedbackMessage.Category.ERROR, FeedbackMessage.Priority.NORMAL,
                    "online-blacklist-update", 4500);
                filter(lastQuery);
            }
        });
    }

    private void showTagFeedback(String text, FeedbackMessage.Category category,
            FeedbackMessage.Priority priority, String key, long lifetimeMillis) {
        FeedbackCenter.show(context, new FeedbackMessage(text, category, priority, key,
            lifetimeMillis, false, null, null));
    }

    private void updateLogo(ImageView img, TagStatus s) {
        context.runOnUiThread(() -> {
            switch (s) {
                case DEFAULT:
                    img.setImageDrawable(null);
                    break;//ImageDownloadUtility.loadImage(R.drawable.ic_void,img); break;
                case ACCEPTED:
                    ImageDownloadUtility.loadImage(R.drawable.ic_check, img);
                    Global.setTint(context, img.getDrawable());
                    break;
                case AVOIDED:
                    ImageDownloadUtility.loadImage(R.drawable.ic_close, img);
                    Global.setTint(context, img.getDrawable());
                    break;
            }
        });

    }

    public void addItem() {
        filter(lastQuery);
    }

    private enum TagMode {ONLINE, OFFLINE, TYPE}

    public static class ViewHolder extends RecyclerView.ViewHolder {
        final ImageView imgView;
        final TextView title, count;
        final ConstraintLayout master;

        ViewHolder(View v) {
            super(v);
            imgView = v.findViewById(R.id.image);
            title = v.findViewById(R.id.title);
            count = v.findViewById(R.id.count);
            master = v.findViewById(R.id.master_layout);
        }
    }


}
