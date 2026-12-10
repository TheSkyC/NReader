// NReader modifications by TheSkyC (2026); see NOTICE.
package com.theskyc.nreader.api.source.jm;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import org.json.JSONObject;

/** An endpoint-specific result. Empty data is distinct from a malformed response. */
final class JmApiResult {
    @Nullable private final JSONObject data;

    private JmApiResult(@Nullable JSONObject data) {
        this.data = data;
    }

    static JmApiResult present(@NonNull JSONObject data) {
        return new JmApiResult(data);
    }

    static JmApiResult missing() {
        return new JmApiResult(null);
    }

    boolean isMissing() {
        return data == null;
    }

    @NonNull
    JSONObject data() {
        if (data == null) throw new IllegalStateException("JM response has no object payload");
        return data;
    }
}
