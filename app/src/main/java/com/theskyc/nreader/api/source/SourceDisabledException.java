// NReader modifications by TheSkyC (2026); see NOTICE.
package com.theskyc.nreader.api.source;

import java.io.IOException;

/** Indicates that remote access for a source was disabled by the user. */
public final class SourceDisabledException extends IOException {
    public SourceDisabledException(String sourceName) {
        super(sourceName + " is disabled");
    }
}
