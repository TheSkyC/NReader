package com.theskyc.nreader.components.views;

import android.view.View;

import androidx.annotation.Nullable;

import com.theskyc.nreader.CopyToClipboardActivity;
import com.theskyc.nreader.R;
import com.theskyc.nreader.components.feedback.FeedbackCenter;
import com.theskyc.nreader.components.feedback.FeedbackMessage;

/** Detail-title actions; the menu only reads the captured title and the gallery identity. */
public final class GalleryTitleMenu {
    private GalleryTitleMenu() {}

    public static void show(View anchor, CharSequence title, long galleryId, @Nullable Runnable share) {
        show(anchor, title, galleryId, null, share);
    }

    public static void show(View anchor, CharSequence title, long galleryId, @Nullable Float touchX,
                            @Nullable Runnable share) {
        ContextActionMenu menu = new ContextActionMenu(anchor,
            anchor.getResources().getString(R.string.context_title_actions), touchX);
        menu.action(R.string.context_copy_title,
            () -> copy(anchor, title.toString(), R.string.title_copied_to_clipboard));
        if (galleryId > 0) {
            menu.action(R.string.context_copy_gallery_id,
                () -> copy(anchor, Long.toString(galleryId), R.string.id_copied_to_clipboard));
        }
        if (share != null) menu.action(R.string.context_share_link, share);
        menu.show();
    }

    private static void copy(View anchor, String text, int feedback) {
        CopyToClipboardActivity.copyTextToClipboard(anchor.getContext(), text);
        FeedbackCenter.show(anchor.getContext(), new FeedbackMessage(anchor.getResources().getString(feedback),
            FeedbackMessage.Category.SUCCESS, FeedbackMessage.Priority.ROUTINE,
            "clipboard-copy", 2800, false, null, null));
    }
}
