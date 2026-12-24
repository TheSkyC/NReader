// NReader modifications by TheSkyC (2026); see NOTICE.
package com.theskyc.nreader.async.downloader;

import java.util.Objects;
import java.util.function.BooleanSupplier;
import java.util.function.LongSupplier;
import java.util.function.Supplier;

/** Keeps recovered archive processing bound to the identity that resumed it. */
final class ArchiveResumeGuard {
    private ArchiveResumeGuard() { }

    static BooleanSupplier capture(BooleanSupplier taskCurrent, long expectedAuthGeneration,
                                   LongSupplier authGeneration, long expectedAccountGeneration,
                                   LongSupplier accountGeneration, String expectedBinding,
                                   Supplier<String> activeBinding, BooleanSupplier attemptCurrent) {
        Objects.requireNonNull(taskCurrent);
        Objects.requireNonNull(authGeneration);
        Objects.requireNonNull(accountGeneration);
        Objects.requireNonNull(expectedBinding);
        Objects.requireNonNull(activeBinding);
        Objects.requireNonNull(attemptCurrent);
        return () -> taskCurrent.getAsBoolean()
            && expectedAuthGeneration >= 0 && authGeneration.getAsLong() == expectedAuthGeneration
            && expectedAccountGeneration >= 0 && accountGeneration.getAsLong() == expectedAccountGeneration
            && expectedBinding.equals(activeBinding.get())
            && attemptCurrent.getAsBoolean();
    }
}
