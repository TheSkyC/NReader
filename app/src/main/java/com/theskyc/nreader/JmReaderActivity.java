// NReader modifications by TheSkyC (2026); see NOTICE.
package com.theskyc.nreader;

import android.content.Context;
import android.content.Intent;

import androidx.annotation.NonNull;

import com.theskyc.nreader.async.database.SourceDownloadTask;

/** Compatibility entry point retained for existing JM reader notifications. */
public final class JmReaderActivity extends ReaderActivity {
    @NonNull
    public static Intent createDownloadIntent(@NonNull Context context, @NonNull SourceDownloadTask task) {
        return ReaderActivity.createDownloadIntent(context, task);
    }
}
