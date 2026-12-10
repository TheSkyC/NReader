// NReader modifications by TheSkyC (2026); see NOTICE.
package com.theskyc.nreader.components.reader;

import android.net.Uri;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.io.File;
import java.util.Objects;

/** One displayable reader page represented by a local file or remote URI. */
public final class ReaderPage {
    @Nullable private final File localFile;
    @Nullable private final Uri remoteUri;

    private ReaderPage(@Nullable File localFile, @Nullable Uri remoteUri) {
        this.localFile = localFile;
        this.remoteUri = remoteUri;
    }

    @NonNull
    public static ReaderPage local(@NonNull File file) {
        File checked = Objects.requireNonNull(file, "file");
        if (!checked.isFile()) throw new IllegalArgumentException("Reader page file does not exist");
        return new ReaderPage(checked, null);
    }

    @NonNull
    public static ReaderPage remote(@NonNull Uri uri) {
        Uri checked = Objects.requireNonNull(uri, "uri");
        if (!checked.isHierarchical() || checked.getHost() == null || checked.getHost().isEmpty()
            || !("https".equalsIgnoreCase(checked.getScheme())
            || "http".equalsIgnoreCase(checked.getScheme()))) {
            throw new IllegalArgumentException("Reader page URI must use HTTP or HTTPS");
        }
        return new ReaderPage(null, checked);
    }

    public boolean isLocal() {
        return localFile != null;
    }

    @Nullable public File localFile() { return localFile; }
    @Nullable public Uri remoteUri() { return remoteUri; }

    @NonNull
    public Object glideModel() {
        return localFile != null ? localFile : Objects.requireNonNull(remoteUri);
    }
}
