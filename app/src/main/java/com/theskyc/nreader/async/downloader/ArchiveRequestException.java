// NReader modifications by TheSkyC (2026); see NOTICE.
package com.theskyc.nreader.async.downloader;

import java.io.IOException;

/** An archive request rejected by the account preflight or the download endpoint. */
public final class ArchiveRequestException extends IOException {
    public final int statusCode;
    public final String retryAfter;

    ArchiveRequestException(int statusCode, String retryAfter, String message) {
        super(message);
        this.statusCode = statusCode;
        this.retryAfter = retryAfter;
    }
}
