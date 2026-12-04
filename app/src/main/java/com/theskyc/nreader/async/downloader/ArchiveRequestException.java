// NReader modifications by TheSkyC (2026); see NOTICE.
package com.theskyc.nreader.async.downloader;

import java.io.IOException;

/** A definitive non-success HTTP response from the archive request endpoint. */
final class ArchiveRequestException extends IOException {
    final int statusCode;
    final String retryAfter;

    ArchiveRequestException(int statusCode, String retryAfter, String message) {
        super(message);
        this.statusCode = statusCode;
        this.retryAfter = retryAfter;
    }
}
