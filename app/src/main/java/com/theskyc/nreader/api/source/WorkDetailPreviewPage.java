// NReader modifications by TheSkyC (2026); see NOTICE.
package com.theskyc.nreader.api.source;

import android.net.Uri;

import androidx.annotation.NonNull;

import java.util.Objects;

/** Safe image reference for a source-provided work-detail page preview. */
public final class WorkDetailPreviewPage {
    private final long ordinal;
    @NonNull private final Uri imageUri;

    public WorkDetailPreviewPage(long ordinal, @NonNull Uri imageUri) {
        if (ordinal < 1) throw new IllegalArgumentException("Preview page ordinals are one-based");
        Uri normalized = Objects.requireNonNull(imageUri, "imageUri");
        if (!"https".equalsIgnoreCase(normalized.getScheme()) || normalized.getHost() == null)
            throw new IllegalArgumentException("Preview images must use an HTTPS URL");
        this.ordinal = ordinal;
        this.imageUri = normalized;
    }

    public long ordinal() { return ordinal; }

    @NonNull public Uri imageUri() { return imageUri; }
}
