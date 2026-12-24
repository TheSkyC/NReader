// NReader modifications by TheSkyC (2026); see NOTICE.
package com.theskyc.nreader.async.downloader;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.BooleanSupplier;

public class ArchiveResumeGuardTest {
    @Test
    public void identityChangeInvalidatesRecoveredAttemptEvenAfterSwitchingBack() {
        AtomicLong authGeneration = new AtomicLong(4);
        AtomicLong accountGeneration = new AtomicLong(8);
        AtomicReference<String> binding = new AtomicReference<>("account-a-binding");
        AtomicBoolean attemptCurrent = new AtomicBoolean(true);
        BooleanSupplier guard = ArchiveResumeGuard.capture(() -> true, 4, authGeneration::get,
            8, accountGeneration::get, "account-a-binding", binding::get, attemptCurrent::get);

        assertTrue(guard.getAsBoolean());
        authGeneration.incrementAndGet();
        accountGeneration.incrementAndGet();
        binding.set("account-b-binding");
        assertFalse(guard.getAsBoolean());

        authGeneration.incrementAndGet();
        accountGeneration.incrementAndGet();
        binding.set("account-a-binding");
        assertFalse(guard.getAsBoolean());
    }

    @Test
    public void taskCancellationAndAttemptReplacementInvalidateRecoveredAttempt() {
        AtomicBoolean taskCurrent = new AtomicBoolean(true);
        AtomicBoolean attemptCurrent = new AtomicBoolean(true);
        BooleanSupplier guard = ArchiveResumeGuard.capture(taskCurrent::get, 4, () -> 4,
            8, () -> 8, "account-binding", () -> "account-binding", attemptCurrent::get);

        assertTrue(guard.getAsBoolean());
        taskCurrent.set(false);
        assertFalse(guard.getAsBoolean());
        taskCurrent.set(true);
        attemptCurrent.set(false);
        assertFalse(guard.getAsBoolean());
    }
}
