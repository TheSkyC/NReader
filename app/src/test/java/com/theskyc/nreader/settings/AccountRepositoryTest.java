package com.theskyc.nreader.settings;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

import java.io.File;
import java.io.IOException;

import javax.crypto.KeyGenerator;
import javax.crypto.SecretKey;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28, application = android.app.Application.class)
public class AccountRepositoryTest {
    @Rule public final TemporaryFolder folder = new TemporaryFolder();
    private AccountVault vault;
    private AccountRepository repository;

    @Before public void setUp() throws Exception {
        KeyGenerator generator = KeyGenerator.getInstance("AES");
        generator.init(256);
        SecretKey key = generator.generateKey();
        vault = new AccountVault(new File(folder.getRoot(), "vault"), () -> key);
        repository = new AccountRepository(vault);
        repository.open();
    }

    private AccountVault.Account account(String id) {
        return new AccountVault.Account(id, AccountVault.Type.PASSWORD, id, null, null,
            "access-" + id, "refresh-" + id, 100, 200, false, 0);
    }

    @Test public void onlyCompletedTemporaryFailuresConsumeAutomaticRetries() throws Exception {
        assertTrue(repository.putAndSelect(account("first"), repository.identityGeneration()));
        long generation = repository.identityGeneration();
        long revision = repository.accountRevision("first");
        assertNull(vault.load().activeAccount().recovery);

        long now = System.currentTimeMillis();
        AccountVault.Recovery failure = AccountVault.Recovery.temporaryFailure(null, true, now);
        assertTrue(repository.recordRecovery("first", revision, failure));
        assertEquals(generation, repository.identityGeneration());
        assertEquals(revision, repository.accountRevision("first"));

        AccountRepository reopened = new AccountRepository(vault);
        reopened.open();
        AccountVault.Recovery previous = reopened.account("first").recovery;
        long deadline = now + 300_000;
        assertEquals(deadline, previous.retryAt);
        assertFalse(previous.allowsAutomaticRetry(deadline - 1, true));
        assertFalse(previous.allowsAutomaticRetry(deadline, false));
        assertTrue(previous.allowsAutomaticRetry(deadline, true));

        // Starting the retry leaves the previous outcome intact until another outcome is saved.
        AccountRepository afterInterruption = new AccountRepository(vault);
        afterInterruption.open();
        assertTrue(afterInterruption.account("first").recovery.allowsAutomaticRetry(deadline, true));
        AccountVault.Recovery exhausted = AccountVault.Recovery.temporaryFailure(previous, true, deadline);
        assertTrue(afterInterruption.recordRecovery("first", afterInterruption.accountRevision("first"), exhausted));
        assertFalse(vault.load().activeAccount().recovery.allowsAutomaticRetry(deadline + 300_000, true));
    }

    @Test public void cancellationSurvivesAccountSwitchAndReopenUntilSessionReplacement() throws Exception {
        assertTrue(repository.putAndSelect(account("first"), repository.identityGeneration()));
        long revision = repository.accountRevision("first");
        AccountVault.Recovery paused = new AccountVault.Recovery(AccountVault.Recovery.Result.PAUSED, 0);
        assertTrue(repository.recordRecovery("first", revision, paused));
        assertTrue(repository.putAndSelect(account("second"), repository.identityGeneration()));
        assertNull(repository.account("second").recovery);
        repository.select("first");
        assertTrue(repository.updateProfile("first", repository.identityGeneration(), 7, "first", null));

        AccountRepository reopened = new AccountRepository(vault);
        reopened.open();
        AccountVault.Recovery recovery = reopened.account("first").recovery;
        assertEquals(AccountVault.Recovery.Result.PAUSED, recovery.result);
        assertFalse(recovery.allowsAutomaticRetry(Long.MAX_VALUE, true));
        long oldRevision = reopened.accountRevision("first");
        assertTrue(reopened.putAndSelect(account("first"), reopened.identityGeneration()));
        assertFalse(reopened.recordRecovery("first", oldRevision, paused));
        assertNull(vault.load().activeAccount().recovery);
    }

    @Test public void archiveBindingSurvivesReopenAndPasswordRefreshButNotRemoval() throws Exception {
        AccountVault.Account verified = new AccountVault.Account("verified", AccountVault.Type.PASSWORD,
            "fixture", null, null, "access", "refresh", 100, 200, false, 42);
        assertTrue(repository.putAndSelect(verified, repository.identityGeneration()));
        String binding = repository.ensureArchiveBinding(repository.identityGeneration());
        assertTrue(binding.matches("[0-9a-f]{32}"));
        assertEquals(binding, vault.load().activeAccount().archiveBinding);
        assertTrue(repository.updateSession(verified.id, repository.identityGeneration(), "refresh",
            "new-access", "new-refresh", 300, 400));
        AccountRepository reopened = new AccountRepository(vault);
        reopened.open();
        assertEquals(binding, reopened.ensureArchiveBinding(reopened.identityGeneration()));
        reopened.remove(verified.id);
        assertTrue(reopened.putAndSelect(verified, reopened.identityGeneration()));
        assertNotEquals(binding, reopened.ensureArchiveBinding(reopened.identityGeneration()));
    }

    @Test public void archiveBindingRejectsUnverifiedRejectedAndStaleAccounts() throws Exception {
        assertNull(repository.ensureArchiveBinding(repository.identityGeneration()));
        assertTrue(repository.putAndSelect(account("unverified"), repository.identityGeneration()));
        assertNull(repository.ensureArchiveBinding(repository.identityGeneration()));
        AccountVault.Account first = apiKey("binding-first", 42);
        assertTrue(repository.putAndSelect(first, repository.identityGeneration()));
        long generation = repository.identityGeneration();
        assertTrue(repository.putAndSelect(apiKey("binding-second", 43), generation));
        repository.select(first.id);
        assertNull(repository.ensureArchiveBinding(generation));
        assertTrue(repository.reject(first.id, repository.identityGeneration()));
        assertNull(repository.ensureArchiveBinding(repository.identityGeneration()));
    }

    @Test public void archiveBindingSurvivesVerifiedApiKeyRotation() throws Exception {
        AccountVault.Account first = apiKey("binding-key-first", 42);
        assertTrue(repository.putAndSelect(first, repository.identityGeneration()));
        String binding = repository.ensureArchiveBinding(repository.identityGeneration());
        AccountVault.Account second = apiKey("binding-key-second", 42);
        assertTrue(repository.putApiKeyAndSelect(second, first.id, repository.identityGeneration()));
        assertEquals(binding, vault.load().activeAccount().archiveBinding);
        assertEquals(binding, repository.ensureArchiveBinding(repository.identityGeneration()));
    }

    @Test public void rotationCannotDiscardAnotherAccountsArchiveBinding() throws Exception {
        AccountVault.Account first = apiKey("binding-collision-first", 42);
        AccountVault.Account second = apiKey("binding-collision-second", 42);
        assertTrue(repository.putAndSelect(first, repository.identityGeneration()));
        String firstBinding = repository.ensureArchiveBinding(repository.identityGeneration());
        assertTrue(repository.putAndSelect(second, repository.identityGeneration()));
        String secondBinding = repository.ensureArchiveBinding(repository.identityGeneration());
        assertNotEquals(firstBinding, secondBinding);
        org.junit.Assert.assertThrows(IOException.class,
            () -> repository.putApiKeyAndSelect(second, first.id, repository.identityGeneration()));
        assertEquals(secondBinding, vault.load().activeAccount().archiveBinding);
        repository.select(first.id);
        assertEquals(firstBinding, repository.ensureArchiveBinding(repository.identityGeneration()));
    }

    @Test public void automaticReauthenticationRequiresSavedPasswordAndExpiredSession() {
        AccountVault.Account saved = new AccountVault.Account("saved", AccountVault.Type.PASSWORD, "saved",
            "password", null, null, "refresh", 0, 1, true, 1);
        AccountVault.Account noPassword = new AccountVault.Account("manual", AccountVault.Type.PASSWORD, "manual",
            null, null, null, "refresh", 0, 1, true, 2);
        assertTrue(com.theskyc.nreader.components.activities.AccountReauthCoordinator
            .canAutoReauthenticate(saved, 10));
        assertFalse(com.theskyc.nreader.components.activities.AccountReauthCoordinator
            .canAutoReauthenticate(noPassword, 10));
    }

    @Test public void departureCleanupRunsBeforeSwitchAndFailurePreservesSelection() throws Exception {
        java.util.List<String> departures = new java.util.ArrayList<>();
        java.util.concurrent.atomic.AtomicBoolean fail = new java.util.concurrent.atomic.AtomicBoolean();
        AccountRepository guarded = new AccountRepository(vault, (previous, clearCurrent) -> {
            departures.add(previous.id);
            if (fail.get()) throw new IOException("Fixture cleanup failed");
            return true;
        });
        guarded.open();
        guarded.putAndSelect(account("one"), guarded.identityGeneration());
        guarded.putAccount(account("two"), guarded.identityGeneration(), false);
        guarded.select("one");
        assertTrue(departures.isEmpty());
        fail.set(true);
        try {
            guarded.select("two");
            org.junit.Assert.fail("Failed cleanup must prevent the account switch");
        } catch (IOException expected) {
            assertEquals("one", guarded.snapshot().activeId);
            assertEquals("one", vault.load().activeId);
        }
        fail.set(false);
        guarded.select("two");
        assertEquals(java.util.Arrays.asList("one", "one"), departures);
        guarded.select(null);
        assertEquals(java.util.Arrays.asList("one", "one", "two"), departures);
    }

    @Test public void keyRotationRetainsOldIdentityUntilAccountDeparture() throws Exception {
        java.util.List<String> departures = new java.util.ArrayList<>();
        AccountRepository guarded = new AccountRepository(vault, (previous, clearCurrent) -> departures.add(previous.id));
        guarded.open();
        AccountVault.Account original = apiKey("rotation-old", 42);
        guarded.putAndSelect(original, guarded.identityGeneration());
        assertTrue(guarded.putApiKeyAndSelect(apiKey("rotation-new", 42), original.id,
            guarded.identityGeneration()));
        assertTrue(departures.isEmpty());
        AccountRepository reopened = new AccountRepository(vault, (previous, clearCurrent) -> {
            departures.addAll(previous.retiredCacheIdentities);
            return true;
        });
        reopened.open();
        assertEquals(java.util.Collections.singletonList(original.id), reopened.snapshot().activeAccount().retiredCacheIdentities);
        reopened.select(null);
        assertEquals(java.util.Collections.singletonList(original.id), departures);
        assertTrue(vault.load().accounts.get(0).retiredCacheIdentities.isEmpty());
    }

    @Test public void rotatingInactiveKeyCleansOnlyDepartedAccount() throws Exception {
        java.util.List<String> cleared = new java.util.ArrayList<>();
        AccountRepository guarded = new AccountRepository(vault, (previous, clearCurrent) -> cleared.add(previous.id));
        guarded.open();
        AccountVault.Account original = apiKey("inactive-rotation-old", 42);
        guarded.putAndSelect(original, guarded.identityGeneration());
        guarded.putAndSelect(account("other"), guarded.identityGeneration());
        cleared.clear();
        assertTrue(guarded.putApiKeyAndSelect(apiKey("inactive-rotation-new", 42), original.id,
            guarded.identityGeneration()));
        assertEquals(java.util.Collections.singletonList("other"), cleared);
        assertEquals(java.util.Collections.singletonList(original.id), guarded.snapshot().activeAccount().retiredCacheIdentities);
    }

    @Test public void retiredIdentitiesSurviveDisabledCleanupAndFailedDeparture() throws Exception {
        java.util.concurrent.atomic.AtomicBoolean enabled = new java.util.concurrent.atomic.AtomicBoolean();
        java.util.concurrent.atomic.AtomicBoolean fail = new java.util.concurrent.atomic.AtomicBoolean();
        AccountRepository guarded = new AccountRepository(vault, (previous, clearCurrent) -> {
            if (fail.get()) throw new IOException("Fixture cleanup failure");
            return enabled.get();
        });
        guarded.open();
        AccountVault.Account first = apiKey("history-first", 42);
        AccountVault.Account second = apiKey("history-second", 42);
        AccountVault.Account third = apiKey("history-third", 42);
        guarded.putAndSelect(first, guarded.identityGeneration());
        guarded.putApiKeyAndSelect(second, first.id, guarded.identityGeneration());
        guarded.select(null);
        guarded.select(second.id);
        guarded.putApiKeyAndSelect(third, second.id, guarded.identityGeneration());
        guarded.updateProfile(third.id, guarded.identityGeneration(), 42, "updated", null);
        java.util.List<String> expected = java.util.Arrays.asList(first.id, second.id);
        assertEquals(expected, vault.load().activeAccount().retiredCacheIdentities);
        enabled.set(true);
        fail.set(true);
        try {
            guarded.select(null);
            org.junit.Assert.fail("Failed cleanup must prevent the account switch");
        } catch (IOException expectedFailure) {
            assertEquals(expected, vault.load().activeAccount().retiredCacheIdentities);
        }
        fail.set(false);
        guarded.select(null);
        assertTrue(vault.load().accounts.get(0).retiredCacheIdentities.isEmpty());
    }

    @Test public void retiredIdentityClaimedByAnotherAccountIsNotCleaned() throws Exception {
        java.util.List<String> retired = new java.util.ArrayList<>();
        AccountRepository guarded = new AccountRepository(vault, (previous, clearCurrent) -> {
            retired.addAll(previous.retiredCacheIdentities);
            return true;
        });
        guarded.open();
        AccountVault.Account first = apiKey("shared-history-first", 42);
        AccountVault.Account second = apiKey("shared-history-second", 42);
        guarded.putAndSelect(first, guarded.identityGeneration());
        guarded.putApiKeyAndSelect(second, first.id, guarded.identityGeneration());
        guarded.putAccount(first, guarded.identityGeneration(), false);
        guarded.select(first.id);
        assertTrue(retired.isEmpty());
    }

    @Test public void sharedCurrentIdentityAndUnclearedHistoryRemainProtected() throws Exception {
        java.util.concurrent.atomic.AtomicBoolean enabled = new java.util.concurrent.atomic.AtomicBoolean();
        java.util.List<String> cleared = new java.util.ArrayList<>();
        AccountRepository guarded = new AccountRepository(vault, (previous, clearCurrent) -> {
            if (!enabled.get()) return false;
            if (clearCurrent) cleared.add(previous.id);
            cleared.addAll(previous.retiredCacheIdentities);
            return true;
        });
        guarded.open();
        AccountVault.Account first = apiKey("shared-first", 42);
        AccountVault.Account second = apiKey("shared-second", 42);
        AccountVault.Account third = apiKey("shared-third", 42);
        guarded.putAndSelect(first, guarded.identityGeneration());
        guarded.putApiKeyAndSelect(second, first.id, guarded.identityGeneration());
        guarded.putAndSelect(first, guarded.identityGeneration());
        enabled.set(true);
        guarded.select(second.id);
        assertFalse(cleared.contains(first.id));
        enabled.set(false);
        guarded.select(first.id);
        guarded.putApiKeyAndSelect(third, first.id, guarded.identityGeneration());
        enabled.set(true);
        guarded.select(second.id);
        assertEquals(java.util.Collections.singletonList(first.id), guarded.account(third.id).retiredCacheIdentities);
        guarded.select(third.id);
        assertFalse(cleared.contains(first.id));
        assertEquals(java.util.Collections.singletonList(first.id), guarded.account(second.id).retiredCacheIdentities);
    }

    @Test public void rotationRecordsFingerprintForLegacyApiKeyAccountId() throws Exception {
        AccountVault.Account legacy = new AccountVault.Account("legacy-id", AccountVault.Type.API_KEY,
            "fixture", null, "legacy-key", null, null, 0, 0, false, 42);
        AccountVault.Account replacement = apiKey("new-legacy-key", 42);
        repository.putAndSelect(legacy, repository.identityGeneration());
        repository.putApiKeyAndSelect(replacement, legacy.id, repository.identityGeneration());
        assertEquals(java.util.Collections.singletonList(ApiAuthInterceptor.fingerprint("legacy-key")),
            vault.load().activeAccount().retiredCacheIdentities);
    }

    @Test public void fullIdentityHistoryRejectsRotationWithoutLosingAccount() throws Exception {
        AccountVault.Account original = apiKey("history-full-current", 42);
        java.util.List<String> identities = new java.util.ArrayList<>();
        for (int i = 0; i < AccountVault.MAX_RETIRED_CACHE_IDENTITIES; i++)
            identities.add(ApiAuthInterceptor.fingerprint("history-full-" + i));
        original = original.withRetiredCacheIdentities(identities);
        repository.putAndSelect(original, repository.identityGeneration());
        try {
            repository.putApiKeyAndSelect(apiKey("history-full-next", 42), original.id, repository.identityGeneration());
            org.junit.Assert.fail("A full history must not lose track of an identity");
        } catch (AccountRepository.CacheIdentityHistoryFullException expected) {
            assertEquals(original.id, vault.load().activeId);
            assertEquals(identities, vault.load().activeAccount().retiredCacheIdentities);
        }
    }

    @Test public void switchAndRemoveSurviveReopenWithoutChangingOtherRecords() throws Exception {
        assertTrue(repository.putAndSelect(account("one"), repository.identityGeneration()));
        assertTrue(repository.putAndSelect(account("two"), repository.identityGeneration()));
        repository.select("one");
        AccountRepository reopened = new AccountRepository(vault);
        reopened.open();
        assertEquals("one", reopened.snapshot().activeId);
        assertEquals("refresh-one", reopened.snapshot().activeAccount().refreshToken);
        reopened.remove("one");
        assertNull(reopened.snapshot().activeId);
        assertEquals("two", reopened.snapshot().accounts.get(0).id);
        AccountRepository afterRemoval = new AccountRepository(vault);
        afterRemoval.open();
        assertNull(afterRemoval.snapshot().activeId);
        assertEquals("refresh-two", afterRemoval.snapshot().accounts.get(0).refreshToken);
    }

    @Test public void staleLoginAndRefreshCannotAffectAccountAfterSwitchAwayAndBack() throws Exception {
        assertTrue(repository.putAndSelect(account("one"), repository.identityGeneration()));
        assertTrue(repository.putAndSelect(account("two"), repository.identityGeneration()));
        repository.select("one");
        long oldGeneration = repository.identityGeneration();
        repository.select("two");
        repository.select("one");
        assertNotEquals(oldGeneration, repository.identityGeneration());
        assertFalse(repository.putAndSelect(account("late-login"), oldGeneration));
        assertFalse(repository.updateSession("one", oldGeneration, "refresh-one", "new-access", "new-refresh", 300, 400));
        assertFalse(repository.reject("one", oldGeneration));
        assertEquals("refresh-one", repository.snapshot().activeAccount().refreshToken);
        assertEquals(2, repository.snapshot().accounts.size());
        assertTrue(repository.updateSession("one", repository.identityGeneration(), "refresh-one",
            "new-access", "new-refresh", 300, 400));
        assertEquals("new-refresh", repository.snapshot().activeAccount().refreshToken);
    }

    @Test public void accountScopedRefreshSurvivesBrowsingSwitchButRejectsRemovedOrReplacedAccount() throws Exception {
        repository.putAndSelect(account("one"), repository.identityGeneration());
        long revision = repository.accountRevision("one");
        repository.putAndSelect(account("two"), repository.identityGeneration());
        assertTrue(repository.updateAccountSession("one", revision, "refresh-one",
            "new-access", "new-refresh", 300, 400));
        assertEquals("two", repository.snapshot().activeId);
        assertFalse(repository.rejectAccountSession("one", revision, "refresh-one"));
        repository.remove("one");
        repository.putAndSelect(account("one"), repository.identityGeneration());
        assertFalse(repository.updateAccountSession("one", revision, "new-refresh",
            "stale-access", "stale-refresh", 500, 600));
        assertEquals("refresh-one", repository.account("one").refreshToken);
    }

    @Test public void savingCommentAccountDoesNotChangeBrowsingAccount() throws Exception {
        repository.putAndSelect(account("browser"), repository.identityGeneration());
        assertTrue(repository.putAccount(account("commenter"), repository.identityGeneration(), false));
        assertEquals("browser", repository.snapshot().activeId);
        assertEquals("commenter", repository.account("commenter").username);
    }

    @Test public void failedDiskWriteKeepsPreviouslyActiveAccount() throws Exception {
        assertTrue(repository.putAndSelect(account("one"), repository.identityGeneration()));
        assertTrue(repository.putAndSelect(account("two"), repository.identityGeneration()));
        java.nio.file.Files.write(new File(folder.getRoot(), "vault").toPath(), new byte[]{1, 2, 3});
        long generation = repository.identityGeneration();
        try {
            repository.select("one");
            org.junit.Assert.fail("Unreadable persistent state must fail closed");
        } catch (IOException expected) {
            assertEquals("two", repository.snapshot().activeId);
            assertNotEquals(generation, repository.identityGeneration());
        }
    }

    private AccountVault.Account apiKey(String key, long userId) {
        return new AccountVault.Account(ApiAuthInterceptor.fingerprint(key), AccountVault.Type.API_KEY,
            "Verified", null, key, null, null, 0, 0, false, userId);
    }

    @Test public void rotatedKeyReplacesOnlyTheSameConfirmedUserAndSurvivesReopen() throws Exception {
        AccountVault.Account original = apiKey("old-key", 42);
        repository.putAndSelect(account("other"), repository.identityGeneration());
        repository.putAndSelect(original, repository.identityGeneration());
        AccountVault.Account replacement = apiKey("new-key", 42);
        assertTrue(repository.putApiKeyAndSelect(replacement, original.id, repository.identityGeneration()));
        assertEquals(2, repository.snapshot().accounts.size());
        assertEquals(replacement.id, repository.snapshot().activeId);
        AccountRepository reopened = new AccountRepository(vault);
        reopened.open();
        assertEquals("new-key", reopened.snapshot().activeAccount().apiKey);
        assertEquals("other", reopened.snapshot().accounts.get(0).id);
    }

    @Test public void revalidationCannotActivateKeyForAnotherOrUnconfirmedUser() throws Exception {
        AccountVault.Account original = apiKey("old-key", 42);
        repository.putAndSelect(original, repository.identityGeneration());
        repository.reject(original.id, repository.identityGeneration());
        try {
            repository.putApiKeyAndSelect(apiKey("old-key", 43), original.id, repository.identityGeneration());
            org.junit.Assert.fail("A different user must not activate the stored key");
        } catch (AuthSessionStore.AccountMismatchException expected) {
            assertTrue(repository.snapshot().activeAccount().rejected);
            assertEquals(42, repository.snapshot().activeAccount().userId);
        }
        AccountVault.Account unknown = apiKey("unknown-key", 0);
        repository.putAndSelect(unknown, repository.identityGeneration());
        try {
            repository.putApiKeyAndSelect(apiKey("replacement-key", 42), unknown.id, repository.identityGeneration());
            org.junit.Assert.fail("An unconfirmed account must not be rebound");
        } catch (AuthSessionStore.AccountMismatchException expected) {
            assertEquals(unknown.id, repository.snapshot().activeId);
        }
    }

    @Test public void lateKeyValidationCannotOverwriteAChangedSelection() throws Exception {
        repository.putAndSelect(account("other"), repository.identityGeneration());
        long generation = repository.identityGeneration();
        repository.select(null);
        assertFalse(repository.putApiKeyAndSelect(apiKey("new-key", 42), null, generation));
        assertNull(repository.snapshot().activeId);
        assertEquals(1, repository.snapshot().accounts.size());
    }

    @Test public void profileCannotChangeAnEstablishedUserIdentity() throws Exception {
        assertTrue(repository.putAndSelect(account("one"), repository.identityGeneration()));
        assertTrue(repository.updateProfile("one", repository.identityGeneration(), 42, "First", null));
        long generation = repository.identityGeneration();
        assertTrue(repository.updateProfile("one", generation, 42, "Updated", null));
        assertFalse(repository.updateProfile("one", generation, 43, "Other", null));
        assertTrue(repository.snapshot().activeAccount().rejected);
        assertEquals(42, repository.snapshot().activeAccount().userId);
        assertEquals("Updated", repository.snapshot().activeAccount().username);
        assertNotEquals(generation, repository.identityGeneration());
        AccountRepository reopened = new AccountRepository(vault);
        reopened.open();
        assertTrue(reopened.snapshot().activeAccount().rejected);
        assertEquals(42, reopened.snapshot().activeAccount().userId);
    }
}
