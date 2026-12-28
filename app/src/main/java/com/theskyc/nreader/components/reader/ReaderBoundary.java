package com.theskyc.nreader.components.reader;

import androidx.annotation.Nullable;
import androidx.annotation.StringRes;

import com.theskyc.nreader.R;

public enum ReaderBoundary {
    START(R.string.reader_boundary_start),
    END(R.string.reader_boundary_end);

    @StringRes final int label;

    ReaderBoundary(@StringRes int label) {
        this.label = label;
    }

    public static int itemCount(int contentCount) {
        return contentCount == 0 ? 0 : contentCount + 2;
    }

    public static int adapterPosition(int contentPosition) {
        return contentPosition + 1;
    }

    public static int contentPosition(int adapterPosition, int contentCount) {
        return Math.max(0, Math.min(adapterPosition - 1, contentCount - 1));
    }

    @Nullable
    public static ReaderBoundary atPosition(int adapterPosition, int contentCount) {
        if (contentCount == 0) return null;
        if (adapterPosition == 0) return START;
        return adapterPosition == contentCount + 1 ? END : null;
    }
}
