// Modified for NReader by TheSkyC (2026); see NOTICE.
package com.theskyc.nreader.adapters;

import android.content.Intent;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.appcompat.widget.AppCompatImageButton;
import androidx.constraintlayout.widget.ConstraintLayout;
import androidx.recyclerview.widget.RecyclerView;

import com.theskyc.nreader.BookmarkActivity;
import com.theskyc.nreader.MainActivity;
import com.theskyc.nreader.R;
import com.theskyc.nreader.api.InspectorV3;
import com.theskyc.nreader.async.database.Queries;
import com.theskyc.nreader.components.classes.Bookmark;
import com.theskyc.nreader.components.feedback.FeedbackCenter;
import com.theskyc.nreader.components.feedback.FeedbackMessage;
import com.theskyc.nreader.utility.IntentUtility;

import java.util.List;

public class BookmarkAdapter extends RecyclerView.Adapter<BookmarkAdapter.ViewHolder> {
    private static final int LAYOUT = R.layout.bookmark_layout;

    private final List<Bookmark> bookmarks;
    private final BookmarkActivity bookmarkActivity;

    public BookmarkAdapter(BookmarkActivity bookmarkActivity) {
        this.bookmarkActivity = bookmarkActivity;
        this.bookmarks = Queries.BookmarkTable.getBookmarks();
    }


    @NonNull
    @Override
    public ViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        return new ViewHolder(LayoutInflater.from(parent.getContext()).inflate(LAYOUT, parent, false));
    }


    @Override
    public void onBindViewHolder(@NonNull ViewHolder holder, int pos) {
        Bookmark bookmark = bookmarks.get(pos);

        holder.queryText.setText(bookmark.getDisplayName(bookmarkActivity));
        holder.pageLabel.setText(bookmarkActivity.getString(R.string.bookmark_page_format, bookmark.page));

        holder.deleteButton.setOnClickListener(v -> {
            int position = holder.getBindingAdapterPosition();
            if (position != RecyclerView.NO_POSITION) removeBookmarkAtPosition(position);
        });

        holder.rootLayout.setOnClickListener(v -> loadBookmark(bookmark));
    }

    /**
     * Start an {@link MainActivity} with <code>bookmark</code> as query and page
     *
     * @param bookmark bookmark to load
     */
    private void loadBookmark(Bookmark bookmark) {
        InspectorV3 inspector = bookmark.createInspector(bookmarkActivity, null);
        if (inspector == null) {
            FeedbackCenter.show(bookmarkActivity, new FeedbackMessage(
                bookmarkActivity.getString(R.string.search_bookmark_unavailable),
                FeedbackMessage.Category.WARNING, FeedbackMessage.Priority.ROUTINE,
                "bookmark-unavailable", 3500, false, null, null));
            return;
        }
        Intent i = new Intent(bookmarkActivity, MainActivity.class);
        i.putExtra(bookmarkActivity.getPackageName() + ".BYBOOKMARK", true);
        i.putExtra(bookmarkActivity.getPackageName() + ".INSPECTOR", inspector);
        IntentUtility.startAnotherActivity(bookmarkActivity, i);
    }

    /**
     * remove bookmark from the adapter at <code>position</code>
     *
     * @param position index to delete
     */
    private void removeBookmarkAtPosition(int position) {
        if (position < 0 || position >= bookmarks.size()) return;
        Bookmark bookmark = bookmarks.get(position);
        bookmark.deleteBookmark();
        bookmarks.remove(bookmark);
        bookmarkActivity.runOnUiThread(() -> notifyItemRemoved(position));
    }

    @Override
    public int getItemCount() {
        return bookmarks.size();
    }

    public static class ViewHolder extends RecyclerView.ViewHolder {
        final AppCompatImageButton deleteButton;
        final TextView queryText;
        final TextView pageLabel;
        final ConstraintLayout rootLayout;

        ViewHolder(@NonNull View itemView) {
            super(itemView);
            deleteButton = itemView.findViewById(R.id.remove_button);
            pageLabel = itemView.findViewById(R.id.page);
            queryText = itemView.findViewById(R.id.title);
            rootLayout = itemView.findViewById(R.id.master_layout);
        }
    }

}
