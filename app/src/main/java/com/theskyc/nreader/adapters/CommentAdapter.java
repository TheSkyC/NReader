// Modified for NReader by TheSkyC (2026); see NOTICE.
package com.theskyc.nreader.adapters;

import android.text.Layout;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.ImageButton;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AppCompatActivity;
import androidx.constraintlayout.widget.ConstraintLayout;
import androidx.recyclerview.widget.RecyclerView;

import com.theskyc.nreader.R;
import com.theskyc.nreader.CopyToClipboardActivity;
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
import java.util.Set;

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
    private java.util.function.LongSupplier commentOwner;
    private java.util.function.Consumer<Comment> deleteComment;
    private boolean hasMore;
    private boolean loadingMore;
    private Runnable loadMore;

    public CommentAdapter(AppCompatActivity context, List<Comment> comments) {
        this(context, comments, false);
    }

    public CommentAdapter(AppCompatActivity context, List<Comment> comments, boolean readOnly) {
        this.context = context;
        this.readOnly = readOnly;
        format = android.text.format.DateFormat.getDateFormat(context);
        this.comments = comments == null ? new ArrayList<>() : comments;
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
            holder.loadMore.setEnabled(!loadingMore);
            holder.loadMore.setOnClickListener(v -> {
                if (!loadingMore && loadMore != null) loadMore.run();
            });
            return;
        }
        int position = holder.getBindingAdapterPosition();
        Comment c = comments.get(position);
        View.OnClickListener toggle = view -> {
            if (holder.expand.getVisibility() != View.VISIBLE) return;
            boolean expanded = !expandedComments.contains(c.getId());
            if (expanded) expandedComments.add(c.getId());
            else expandedComments.remove(c.getId());
            holder.bindExpansion(expanded);
        };
        holder.layout.setOnClickListener(toggle);
        holder.expand.setOnClickListener(toggle);
        long currentOwner = commentOwner == null ? userId : commentOwner.getAsLong();
        holder.close.setVisibility((readOnly && deleteComment == null) || c.getPosterId() != currentOwner
            ? View.GONE : View.VISIBLE);
        holder.user.setText(c.getUsername());
        holder.body.setText(c.getComment());
        holder.bindExpansion(expandedComments.contains(c.getId()));
        holder.date.setText(format.format(c.getPostDate()));
        holder.close.setOnClickListener(v -> delete(c));
        ContextActionMenu.bindLongPress(holder.layout, R.string.context_comment_actions,
            (anchor, touchX) -> showActions(anchor, c, touchX));
        ImageDownloadUtility.loadAvatarImage(context,
            Global.getDownloadPolicy() == Global.DataUsageType.FULL ? c.getAvatarUrl() : null, holder.userImage);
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

    private void delete(Comment comment) {
        delete(comment, AuthStore.activeIdentity(context), AuthStore.identityGeneration());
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
                        context.runOnUiThread(() -> remove(comment));
                    } catch (IOException exception) {
                        LogUtility.w("Unable to confirm comment deletion", exception);
                    }
                }
            });
    }

    private void remove(Comment comment) {
        int index = comments.indexOf(comment);
        if (index < 0) return;
        comments.remove(index);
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
        comments.addAll(additional);
        notifyDataSetChanged();
    }

    public List<Comment> getComments() {
        return new ArrayList<>(comments);
    }

    public void setCommentActions(@NonNull java.util.function.LongSupplier owner,
                                  @NonNull java.util.function.Consumer<Comment> delete) {
        commentOwner = owner;
        deleteComment = delete;
        notifyDataSetChanged();
    }

    public void setLoadMore(boolean hasMore, boolean loading, @NonNull Runnable action) {
        this.hasMore = hasMore;
        loadingMore = loading;
        loadMore = action;
        notifyDataSetChanged();
    }

    @Override
    public void onViewAttachedToWindow(@NonNull ViewHolder holder) {
        super.onViewAttachedToWindow(holder);
        if (holder.body != null) holder.scheduleExpansionCheck();
    }

    @Override
    public void onViewRecycled(@NonNull ViewHolder holder) {
        if (holder.body != null) holder.body.removeCallbacks(holder.checkExpansion);
        super.onViewRecycled(holder);
    }

    public static class ViewHolder extends RecyclerView.ViewHolder {
        final ImageButton userImage;
        final ImageButton close;
        final TextView user;
        final TextView body;
        final TextView date;
        final ConstraintLayout layout;
        final Button loadMore;
        final Button expand;
        boolean expanded;
        final Runnable checkExpansion = this::updateExpansionControl;

        public ViewHolder(@NonNull View v) {
            super(v);
            layout = v.findViewById(R.id.master_layout);
            userImage = v.findViewById(R.id.propic);
            close = v.findViewById(R.id.close);
            user = v.findViewById(R.id.username);
            body = v.findViewById(R.id.body);
            date = v.findViewById(R.id.date);
            loadMore = v.findViewById(R.id.comments_more);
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
