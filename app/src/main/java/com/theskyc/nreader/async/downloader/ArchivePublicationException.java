// NReader modifications by TheSkyC (2026); see NOTICE.
package com.theskyc.nreader.async.downloader;

import androidx.annotation.NonNull;

import java.io.IOException;

/** Classifies local failures while publishing an already verified archive. */
final class ArchivePublicationException extends IOException {
    enum Kind {
        CONFLICT,
        STORAGE,
        CANCELED
    }

    final Kind kind;

    ArchivePublicationException(@NonNull Kind kind, @NonNull String message) {
        super(message);
        this.kind = kind;
    }

    ArchivePublicationException(@NonNull Kind kind, @NonNull String message, @NonNull Throwable cause) {
        super(message, cause);
        this.kind = kind;
    }
}
