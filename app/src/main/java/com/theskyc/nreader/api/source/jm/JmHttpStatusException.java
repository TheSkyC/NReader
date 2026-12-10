// NReader modifications by TheSkyC (2026); see NOTICE.
package com.theskyc.nreader.api.source.jm;

import java.io.IOException;

final class JmHttpStatusException extends IOException {
    private final int statusCode;

    JmHttpStatusException(int statusCode) {
        super("JM request failed with HTTP status " + statusCode);
        this.statusCode = statusCode;
    }

    int statusCode() {
        return statusCode;
    }
}
