package com.theskyc.nreader;

import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.net.Uri;
import android.os.Bundle;
import com.theskyc.nreader.components.activities.GeneralActivity;
import com.theskyc.nreader.components.feedback.FeedbackCenter;
import com.theskyc.nreader.components.feedback.FeedbackMessage;

public class CopyToClipboardActivity extends GeneralActivity {
    public static void copyTextToClipboard(Context context, String text) {
        ClipboardManager clipboard = (ClipboardManager) context.getSystemService(Context.CLIPBOARD_SERVICE);
        ClipData clip = ClipData.newPlainText("text", text);
        if (clipboard != null)
            clipboard.setPrimaryClip(clip);
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        Uri uri = getIntent().getData();
        if (uri != null) {
            copyTextToClipboard(this, uri.toString());
            FeedbackCenter.show(this, new FeedbackMessage(getString(R.string.link_copied_to_clipboard),
                FeedbackMessage.Category.SUCCESS, FeedbackMessage.Priority.ROUTINE,
                "clipboard-copy", 2800, true, null, null));
        }
        finish();
    }
}
