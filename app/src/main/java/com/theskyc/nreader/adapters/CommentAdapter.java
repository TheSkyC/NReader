// Modified for NReader by TheSkyC (2026); see NOTICE.
package com.theskyc.nreader.adapters;

import android.text.Layout;
import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.style.BackgroundColorSpan;
import android.text.style.ForegroundColorSpan;
import android.text.style.RelativeSizeSpan;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.text.BidiFormatter;
import androidx.constraintlayout.widget.ConstraintLayout;
import androidx.recyclerview.widget.DiffUtil;
import androidx.recyclerview.widget.RecyclerView;

import com.google.android.material.color.MaterialColors;
import com.theskyc.nreader.CopyToClipboardActivity;
import com.theskyc.nreader.ImageViewerActivity;
import com.theskyc.nreader.R;
import com.theskyc.nreader.api.comments.Comment;
import com.theskyc.nreader.api.comments.CommentMutationClient;
import com.theskyc.nreader.components.feedback.FeedbackCenter;
import com.theskyc.nreader.components.feedback.FeedbackMessage;
import com.theskyc.nreader.components.views.ContextActionMenu;
import com.theskyc.nreader.settings.ApiAuthInterceptor;
import com.theskyc.nreader.settings.AuthStore;
import com.theskyc.nreader.settings.Global;
import com.theskyc.nreader.settings.Login;
import com.theskyc.nreader.utility.ImageDownloadUtility;
import com.theskyc.nreader.utility.LogUtility;
import com.theskyc.nreader.utility.Utility;

import org.json.JSONException;
import org.json.JSONObject;

import java.io.IOException;
import java.text.DateFormat;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Set;
import java.util.function.Consumer;
import java.util.function.LongSupplier;

import okhttp3.Call;
import okhttp3.Callback;
import okhttp3.Request;
import okhttp3.Response;
import okio.BufferedSource;

public class CommentAdapter extends RecyclerView.Adapter<CommentAdapter.ViewHolder> {
    private static final int VIEW_COMMENT = 0;
    private static final int VIEW_MORE = 1;
    private final List<Comment> comments;
    private final DateFormat format;
    private final int userId;
    private final AppCompatActivity context;
    private final boolean readOnly;
    private final Set<Integer> expandedComments = new HashSet<>();
    private LongSupplier postingAccount;
    private LongSupplier commentOwner;
    private Consumer<Comment> deleteComment;
    private long knownPostingAccount = -1;
    private long knownCommentOwner = -1;
    private boolean hasMore;
    private boolean loadingMore;
    @Nullable private CharSequence moreStatus;
    private Runnable loadMore;

    public CommentAdapter(AppCompatActivity context, List<Comment> comments) {
        this(context, comments, false);
    }

    public CommentAdapter(AppCompatActivity context, List<Comment> comments, boolean readOnly) {
        this.context = context;
        this.readOnly = readOnly;
        format = android.text.format.DateFormat.getDateFormat(context);
        this.comments = comments == null ? new ArrayList<>() : new ArrayList<>(comments);
        if (Login.isLogged() && Login.getUser() != null) {
            userId = Login.getUser().getId();
        } else userId = -1;
    }

    @NonNull
    @Override
    public CommentAdapter.ViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        int layout = viewType == VIEW_MORE ? R.layout.item_comments_more : R.layout.comment_layout;
        return new ViewHolder(LayoutInflater.from(parent.getContext()).inflate(layout, parent, false));
    }

    @Override
    public void onBindViewHolder(@NonNull CommentAdapter.ViewHolder holder, int pos) {
        if (holder.getItemViewType() == VIEW_MORE) {
            holder.moreStatus.setText(moreStatus);
            holder.moreStatus.setVisibility(moreStatus == null ? View.GONE : View.VISIBLE);
            holder.loadMore.setVisibility(loadingMore ? View.GONE : View.VISIBLE);
            holder.loadMore.setText(moreStatus == null ? R.string.gallery_comments_more : R.string.retry);
            holder.loadMore.setOnClickListener(v -> {
                if (!loadingMore && loadMore != null) loadMore.run();
            });
            return;
        }
        Comment c = comments.get(pos);
        View.OnClickListener toggle = view -> {
            if (holder.expand.getVisibility() != View.VISIBLE) return;
            boolean expanded = !expandedComments.contains(c.getId());
            if (expanded) expandedComments.add(c.getId());
            else expandedComments.remove(c.getId());
            holder.bindExpansion(expanded);
        };
        holder.layout.setOnClickListener(toggle);
        holder.expand.setOnClickListener(toggle);
        long postingUserId = postingAccount == null ? userId : postingAccount.getAsLong();
        bindHeader(holder.header, c, postingUserId > 0 && c.getPosterId() == postingUserId);
        holder.date.setText(format.format(c.getPostDate()));
        holder.body.setText(c.getComment());
        holder.bindExpansion(expandedComments.contains(c.getId()));
        ContextActionMenu.clear(holder.actions);
        holder.actions.setOnClickListener(anchor -> showActions(anchor, c, null));
        ContextActionMenu.bindLongPress(holder.layout, R.string.context_comment_actions,
            (anchor, touchX) -> showActions(anchor, c, touchX));
        android.net.Uri avatar = Global.getDownloadPolicy() == Global.DataUsageType.FULL ? c.getAvatarUrl() : null;
        ImageDownloadUtility.loadAvatarImage(context, avatar, holder.userImage);
        holder.userImage.setOnClickListener(avatar == null ? null : view -> ImageViewerActivity.openAvatar(context, avatar));
        holder.userImage.setClickable(avatar != null);
        holder.userImage.setFocusable(avatar != null);
        holder.userImage.setContentDescription(avatar == null ? null : context.getText(R.string.viewer_view_avatar));
    }

    private void bindHeader(TextView view, Comment comment, boolean ownComment) {
        BidiFormatter bidi = BidiFormatter.getInstance(view.getLayoutDirection() == View.LAYOUT_DIRECTION_RTL);
        SpannableStringBuilder header = new SpannableStringBuilder(bidi.unicodeWrap(comment.getUsername()));
        if (ownComment) {
            int start = header.append("  ").length();
            header.append('\u00a0').append(view.getResources().getText(R.string.comment_author_self)).append('\u00a0');
            header.setSpan(new BackgroundColorSpan(MaterialColors.getColor(view,
                com.google.android.material.R.attr.colorSurfaceContainerHigh)), start, header.length(),
                Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            header.setSpan(new ForegroundColorSpan(MaterialColors.getColor(view,
                com.google.android.material.R.attr.colorOnSurfaceVariant)), start, header.length(),
                Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            header.setSpan(new RelativeSizeSpan(0.86f), start, header.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        }
        view.setText(header);
    }

    private long ownerId() {
        return commentOwner == null ? userId : commentOwner.getAsLong();
    }

    private boolean deletable(Comment comment) {
        return !(readOnly && deleteComment == null) && comment.getPosterId() == ownerId();
    }

    private void showActions(View anchor, Comment comment, @Nullable Float touchX) {
        boolean deleteAllowed = deletable(comment);
        String identity = AuthStore.activeIdentity(anchor.getContext());
        long generation = AuthStore.identityGeneration();
        ContextActionMenu menu = new ContextActionMenu(anchor,
            anchor.getResources().getString(R.string.context_comment_actions), touchX);
        menu.action(R.string.context_copy_comment, () -> copyComment(anchor, comment));
        if (deleteAllowed && (deleteComment != null || identity != null)) {
            menu.action(R.string.context_delete_comment, () -> {
                if (!deleteAllowed || !deletable(comment)
                    || !java.util.Objects.equals(identity, AuthStore.activeIdentity(anchor.getContext()))
                    || generation != AuthStore.identityGeneration()) {
                    FeedbackCenter.show(anchor.getContext(), new FeedbackMessage(
                        anchor.getResources().getString(R.string.context_account_changed),
                        FeedbackMessage.Category.WARNING, FeedbackMessage.Priority.ROUTINE,
                        "context-account-changed", 3000, false, null, null));
                    return;
                }
                delete(comment, identity, generation);
            });
        }
        menu.show();
    }

    private void copyComment(View anchor, Comment comment) {
        CopyToClipboardActivity.copyTextToClipboard(anchor.getContext(), comment.getComment());
        FeedbackCenter.show(anchor.getContext(), new FeedbackMessage(
            anchor.getResources().getString(R.string.copied_to_clipboard),
            FeedbackMessage.Category.SUCCESS, FeedbackMessage.Priority.ROUTINE,
            "clipboard-copy", 2800, false, null, null));
    }

    private void delete(Comment comment, @Nullable String expectedIdentity, long expectedGeneration) {
        if (!deletable(comment)) return;
        if (deleteComment != null) {
            deleteComment.accept(comment);
            return;
        }
        String submitUrl = String.format(Locale.US, Utility.getApiBaseUrl() + "comments/%d", comment.getId());
        Request.Builder request = new Request.Builder().url(submitUrl).delete();
        if (expectedIdentity != null) {
            request.tag(ApiAuthInterceptor.ExpectedIdentity.class, new ApiAuthInterceptor.ExpectedIdentity(
                expectedIdentity, () -> expectedGeneration == AuthStore.identityGeneration()
                    && java.util.Objects.equals(expectedIdentity, AuthStore.activeIdentity(context))));
        }
        CommentMutationClient.noAutomaticMutationReplay(Global.getClient(context))
            .newCall(request.build())
            .enqueue(new Callback() {
                @Override
                public void onFailure(@NonNull Call call, @NonNull IOException e) {

                }

                @Override
                public void onResponse(@NonNull Call call, @NonNull Response response) {
                    try (Response received = response) {
                        if (!deleteConfirmed(received)) return;
                        context.runOnUiThread(() -> removeComment(comment.getId()));
                    } catch (IOException exception) {
                        LogUtility.w("Unable to confirm comment deletion", exception);
                    }
                }
            });
    }

    public void removeComment(int id) {
        int index = positionOfComment(id);
        if (index < 0) return;
        comments.remove(index);
        expandedComments.remove(id);
        notifyItemRemoved(index);
    }

    static boolean deleteConfirmed(@NonNull Response response) throws IOException {
        if (!response.isSuccessful() || response.body() == null || response.body().contentLength() > 65536)
            return false;
        BufferedSource source = response.body().source();
        if (source.request(65537) && source.getBuffer().size() > 65536) return false;
        try {
            Object success = new JSONObject(source.readUtf8()).opt("success");
            return success instanceof Boolean && (Boolean) success;
        } catch (JSONException exception) {
            return false;
        }
    }

    @Override
    public int getItemCount() {
        return comments.size() + (hasMore ? 1 : 0);
    }

    @Override
    public int getItemViewType(int position) {
        return hasMore && position == comments.size() ? VIEW_MORE : VIEW_COMMENT;
    }

    public void addComment(Comment c) {
        comments.add(0, c);
        context.runOnUiThread(this::notifyDataSetChanged);
    }

    public void addComments(List<Comment> additional) {
        Set<Integer> seen = new HashSet<>();
        for (Comment comment : comments) seen.add(comment.getId());
        int position = comments.size();
        for (Comment comment : additional) {
            if (seen.add(comment.getId())) comments.add(comment);
        }
        if (position < comments.size()) notifyItemRangeInserted(position, comments.size() - position);
    }

    public void replaceComments(List<Comment> updated) {
        List<Comment> unique = new ArrayList<>(updated.size());
        Set<Integer> seen = new HashSet<>();
        for (Comment comment : updated) {
            if (seen.add(comment.getId())) unique.add(comment);
        }
        DiffUtil.DiffResult diff = DiffUtil.calculateDiff(new DiffUtil.Callback() {
            @Override public int getOldListSize() { return comments.size(); }
            @Override public int getNewListSize() { return unique.size(); }
            @Override public boolean areItemsTheSame(int oldPosition, int newPosition) {
                return comments.get(oldPosition).getId() == unique.get(newPosition).getId();
            }
            @Override public boolean areContentsTheSame(int oldPosition, int newPosition) {
                Comment old = comments.get(oldPosition);
                Comment fresh = unique.get(newPosition);
                return old.getPosterId() == fresh.getPosterId()
                    && old.getPostDate().equals(fresh.getPostDate())
                    && Objects.equals(old.getUsername(), fresh.getUsername())
                    && Objects.equals(old.getComment(), fresh.getComment())
                    && Objects.equals(old.getAvatarUrl(), fresh.getAvatarUrl());
            }
        });
        comments.clear();
        comments.addAll(unique);
        expandedComments.retainAll(seen);
        diff.dispatchUpdatesTo(this);
    }

    public void revealPostedComment(Comment comment) {
        int existing = positionOfComment(comment.getId());
        if (existing != RecyclerView.NO_POSITION) comments.remove(existing);
        comments.add(0, comment);
        if (existing == RecyclerView.NO_POSITION) {
            notifyItemInserted(0);
        } else {
            if (existing > 0) notifyItemMoved(existing, 0);
            notifyItemChanged(0);
        }
    }

    public int positionOfComment(int id) {
        for (int position = 0; position < comments.size(); position++) {
            if (comments.get(position).getId() == id) return position;
        }
        return RecyclerView.NO_POSITION;
    }

    public int commentIdAt(int position) {
        return position >= 0 && position < comments.size() ? comments.get(position).getId() : -1;
    }

    public ArrayList<Integer> getExpandedComments() {
        return new ArrayList<>(expandedComments);
    }

    public void restoreExpandedComments(@Nullable List<Integer> expanded) {
        if (expanded != null) expandedComments.addAll(expanded);
    }

    public List<Comment> getComments() {
        return new ArrayList<>(comments);
    }

    public void setCommentActions(@NonNull LongSupplier postingAccount, @NonNull LongSupplier owner,
                                  @NonNull Consumer<Comment> delete) {
        this.postingAccount = postingAccount;
        commentOwner = owner;
        deleteComment = delete;
        long postingId = postingAccount.getAsLong();
        long ownerId = owner.getAsLong();
        if (knownPostingAccount != postingId || knownCommentOwner != ownerId) {
            knownPostingAccount = postingId;
            knownCommentOwner = ownerId;
            notifyItemRangeChanged(0, comments.size());
        }
    }

    public void setLoadMore(boolean hasMore, boolean loading, @NonNull Runnable action) {
        setLoadMore(hasMore, loading, loading ? context.getText(R.string.gallery_comments_loading) : null, action);
    }

    public void setLoadMore(boolean hasMore, boolean loading, @Nullable CharSequence status, @NonNull Runnable action) {
        boolean previous = this.hasMore;
        boolean changed = loadingMore != loading || !android.text.TextUtils.equals(moreStatus, status);
        this.hasMore = hasMore;
        loadingMore = loading;
        moreStatus = status;
        loadMore = action;
        if (previous && !hasMore) notifyItemRemoved(comments.size());
        else if (!previous && hasMore) notifyItemInserted(comments.size());
        else if (hasMore && changed) notifyItemChanged(comments.size());
    }

    @Override
    public void onViewAttachedToWindow(@NonNull ViewHolder holder) {
        super.onViewAttachedToWindow(holder);
        if (holder.body != null) holder.scheduleExpansionCheck();
    }

    @Override
    public void onViewRecycled(@NonNull ViewHolder holder) {
        if (holder.body != null) {
            holder.body.removeCallbacks(holder.checkExpansion);
            ContextActionMenu.clear(holder.layout);
            ContextActionMenu.clear(holder.actions);
        }
        super.onViewRecycled(holder);
    }

    public static class ViewHolder extends RecyclerView.ViewHolder {
        final ImageView userImage;
        final ImageButton actions;
        final TextView header;
        final TextView date;
        final TextView body;
        final ConstraintLayout layout;
        final Button loadMore;
        final TextView moreStatus;
        final Button expand;
        boolean expanded;
        final Runnable checkExpansion = this::updateExpansionControl;

        public ViewHolder(@NonNull View v) {
            super(v);
            layout = v.findViewById(R.id.master_layout);
            userImage = v.findViewById(R.id.propic);
            if (userImage != null) userImage.setClipToOutline(true);
            actions = v.findViewById(R.id.comment_actions);
            header = v.findViewById(R.id.comment_header);
            date = v.findViewById(R.id.comment_date);
            body = v.findViewById(R.id.body);
            loadMore = v.findViewById(R.id.comments_more);
            moreStatus = v.findViewById(R.id.comments_more_status);
            expand = v.findViewById(R.id.comment_expand);
            if (body != null) body.addOnLayoutChangeListener((view, left, top, right, bottom,
                                                              oldLeft, oldTop, oldRight, oldBottom) -> scheduleExpansionCheck());
        }

        void bindExpansion(boolean isExpanded) {
            expanded = isExpanded;
            body.setMaxLines(expanded ? Integer.MAX_VALUE : 7);
            expand.setText(expanded ? R.string.comment_show_less : R.string.comment_show_more);
            expand.setVisibility(expanded ? View.VISIBLE : View.GONE);
            layout.setClickable(expanded);
            layout.setFocusable(expanded);
            scheduleExpansionCheck();
        }

        void scheduleExpansionCheck() {
            body.removeCallbacks(checkExpansion);
            body.post(checkExpansion);
        }

        void updateExpansionControl() {
            Layout textLayout = body.getLayout();
            if (textLayout == null || textLayout.getLineCount() == 0) return;
            boolean truncated = !expanded && textLayout.getEllipsisCount(textLayout.getLineCount() - 1) > 0;
            int visibility = expanded || truncated ? View.VISIBLE : View.GONE;
            if (expand.getVisibility() != visibility) expand.setVisibility(visibility);
            layout.setClickable(visibility == View.VISIBLE);
            layout.setFocusable(visibility == View.VISIBLE);
        }
    }
}
