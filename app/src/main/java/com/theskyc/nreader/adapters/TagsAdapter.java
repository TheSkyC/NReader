// Modified for NReader by TheSkyC (2026); see NOTICE.
package com.theskyc.nreader.adapters;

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

import com.theskyc.nreader.R;
import com.theskyc.nreader.TagFilterActivity;
import com.theskyc.nreader.api.components.Tag;
import com.theskyc.nreader.api.enums.TagStatus;
import com.theskyc.nreader.api.enums.TagType;
import com.theskyc.nreader.async.database.Queries;
import com.theskyc.nreader.async.database.TagRowPages;
import com.theskyc.nreader.settings.AuthStore;
import com.theskyc.nreader.settings.Global;
import com.theskyc.nreader.settings.Login;
import com.theskyc.nreader.settings.TagLanguage;
import com.theskyc.nreader.settings.TagV2;
import com.theskyc.nreader.ui.TagLabel;
import com.theskyc.nreader.utility.ImageDownloadUtility;

import java.util.Locale;
import java.util.Objects;


public class TagsAdapter extends RecyclerView.Adapter<TagsAdapter.ViewHolder> {
    private static final int VIEW_TYPE_STANDARD = 0;
    private static final int VIEW_TYPE_COMPACT = 1;
    @NonNull
    private final TagFilterActivity context;
    private final String identity;
    private final long identityGeneration;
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
        this.identityGeneration = AuthStore.identityGeneration();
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
        this.identityGeneration = AuthStore.identityGeneration();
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
            () -> !closed && (tagMode != TagMode.ONLINE || (identityGeneration == AuthStore.identityGeneration()
                && Objects.equals(identity, AuthStore.activeIdentity(context))
                && requestedRevision >= 0 && requestedRevision == Login.currentOnlineTagsRevision())), (oldCount, newCount) -> {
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
            if (tagMode == TagMode.ONLINE && (identityGeneration != AuthStore.identityGeneration()
                || !Objects.equals(identity, AuthStore.activeIdentity(context)))) context.runOnUiThread(() -> {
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
        TagActionMenu.clear(holder.master);
        TagActionMenu.clear(holder.rule);
        TagActionMenu.clear(holder.overflow);
        TagRowPages.Row row = rows.get(position);
        if (row == null) {
            holder.title.setText(null);
            holder.count.setText(null);
            holder.imgView.setImageDrawable(null);
            holder.rule.setEnabled(false);
            holder.overflow.setEnabled(false);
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
        holder.rule.setEnabled(true);
        holder.overflow.setEnabled(true);
        String canonical = ent.getName().isEmpty() ? Integer.toString(ent.getId()) : ent.getName();
        holder.title.setText(TagLabel.format(holder.title, canonical, row.displayName));
        holder.count.setText(holder.itemView.getContext().getString(R.string.display_integer, ent.getCount()));
        holder.master.setOnClickListener(v -> {
            if (!canAct()) return;
            switch (tagMode) {
                case OFFLINE:
                    TagActionMenu.editRule(v, ent, holder.title.getText());
                    break;
                case TYPE:
                    TagActionMenu.viewResults(v, ent);
                    break;
                case ONLINE:
                    TagActionMenu.show(v, ent, holder.title.getText(), true, true);
                    break;
            }

        });
        CharSequence displayName = holder.title.getText();
        com.theskyc.nreader.components.views.ContextActionMenu.bindLongPress(holder.master,
            R.string.context_tag_actions, view -> {
                if (canAct()) TagActionMenu.show(view, ent, displayName, true, tagMode == TagMode.ONLINE);
            });
        holder.overflow.setOnClickListener(view -> {
            if (canAct()) TagActionMenu.show(view, ent, displayName, true, tagMode == TagMode.ONLINE);
        });
        holder.rule.setVisibility(tagMode == TagMode.ONLINE ? View.GONE : View.VISIBLE);
        holder.rule.setOnClickListener(view -> {
            if (canAct()) TagActionMenu.editRule(view, ent, displayName);
        });
        TagStatus status = tagMode == TagMode.ONLINE ? TagStatus.AVOIDED : ent.getStatus();
        int statusLabel = tagMode == TagMode.ONLINE ? R.string.tag_rule_online_blocked
            : status == TagStatus.ACCEPTED ? R.string.tag_rule_accepted
            : status == TagStatus.AVOIDED ? R.string.tag_rule_avoided : R.string.tag_rule_unset;
        ViewCompat.setStateDescription(holder.master, context.getString(statusLabel));
        holder.rule.setText(context.getString(R.string.context_rule_state, context.getString(statusLabel)));
        updateLogo(holder.imgView, status);
    }

    @Override
    public int getItemCount() {
        return rows.size();
    }

    private boolean canAct() {
        return !closed && (tagMode != TagMode.ONLINE || (identityGeneration == AuthStore.identityGeneration()
            && Objects.equals(identity, AuthStore.activeIdentity(context))));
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
        final android.widget.Button rule;
        final View overflow;

        ViewHolder(View v) {
            super(v);
            imgView = v.findViewById(R.id.image);
            title = v.findViewById(R.id.title);
            count = v.findViewById(R.id.count);
            master = v.findViewById(R.id.master_layout);
            rule = v.findViewById(R.id.tag_rule);
            overflow = v.findViewById(R.id.tag_actions);
        }
    }


}
