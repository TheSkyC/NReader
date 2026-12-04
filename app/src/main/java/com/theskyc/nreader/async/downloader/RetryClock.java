// NReader modifications by TheSkyC (2026); see NOTICE.
package com.theskyc.nreader.async.downloader;

import androidx.annotation.Nullable;

final class RetryClock {
    private RetryClock() {}

    @Nullable
    static Recovery recover(long duration, long startedAt, long deadline, int savedBoot,
                            String savedInstallation, long elapsedNow, int currentBoot,
                            String currentInstallation) {
        if (duration <= 0 || startedAt < 0 || elapsedNow < 0 || savedBoot < 0 || currentBoot < 0
            || savedInstallation == null || savedInstallation.isEmpty()
            || currentInstallation == null || currentInstallation.isEmpty()
            || duration >= Long.MAX_VALUE - startedAt || deadline != startedAt + duration) return null;

        if (savedBoot == currentBoot && savedInstallation.equals(currentInstallation)) {
            if (elapsedNow < startedAt) return null;
            return new Recovery(startedAt, deadline, false);
        }
        if (duration >= Long.MAX_VALUE - elapsedNow) return null;
        return new Recovery(elapsedNow, elapsedNow + duration, true);
    }

    static final class Recovery {
        final long startedAt;
        final long deadline;
        final boolean rebased;

        Recovery(long startedAt, long deadline, boolean rebased) {
            this.startedAt = startedAt;
            this.deadline = deadline;
            this.rebased = rebased;
        }
    }
}
