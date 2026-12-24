// NReader modifications by TheSkyC (2026); see NOTICE.
package com.theskyc.nreader.async.database;

import android.app.Application;
import android.database.sqlite.SQLiteDatabase;

import com.theskyc.nreader.components.cache.CacheDirectories;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

import java.io.File;
import java.util.List;
import java.util.Locale;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28, application = Application.class)
public class OnlineFavoriteMutationJournalTest {
    private File file;
    private SQLiteDatabase database;
    private OnlineFavoriteMutationJournal journal;

    @Before public void setUp() {
        file = new File(RuntimeEnvironment.getApplication().getCacheDir(), "favorite-journal-fixture.db");
        assertTrue(!file.exists() || file.delete());
        reopen();
    }

    @After public void tearDown() {
        if (database != null && database.isOpen()) database.close();
        assertTrue(!file.exists() || file.delete());
    }

    private void reopen() {
        database = SQLiteDatabase.openOrCreateDatabase(file, null);
        OnlineFavoriteMutationJournal.initializeDatabase(database);
        journal = new OnlineFavoriteMutationJournal(database);
    }

    @Test public void committedIntentsSurviveReopenAndAreAccountScoped() {
        OnlineFavoriteMutationJournal.Intent first = journal.mark("fixture-account-a");
        OnlineFavoriteMutationJournal.Intent second = journal.mark("fixture-account-b");
        assertFalse(first.identityHash.equals(second.identityHash));
        assertEquals(64, first.identityHash.length());
        assertFalse(first.identityHash.contains("fixture"));
        database.close();
        reopen();

        List<OnlineFavoriteMutationJournal.Intent> recovered = journal.pending();
        assertEquals(2, recovered.size());
        assertTrue(journal.clear(first));
        assertEquals(1, journal.pending().size());
        assertEquals(second.identityHash, journal.pending().get(0).identityHash);
    }

    @Test public void olderIntentCannotRemoveNewerIntentForSameAccount() {
        OnlineFavoriteMutationJournal.Intent older = journal.mark("fixture-account");
        OnlineFavoriteMutationJournal.Intent newer = journal.mark("fixture-account");
        assertFalse(journal.clear(older));
        assertEquals(1, journal.pending().size());
        assertTrue(journal.clear(newer));
        assertTrue(journal.pending().isEmpty());
    }

    @Test public void applicationJournalCanBeReopenedWithoutPageCache() {
        Application application = RuntimeEnvironment.getApplication();
        application.deleteDatabase("online_favorite_mutations.db");
        try {
            OnlineFavoriteMutationJournal.Intent intent;
            try (OnlineFavoriteMutationJournal first = OnlineFavoriteMutationJournal.open(application)) {
                intent = first.mark("fixture-account");
            }
            try (OnlineFavoriteMutationJournal reopened = OnlineFavoriteMutationJournal.open(application)) {
                assertEquals(1, reopened.pending().size());
                assertTrue(reopened.clear(intent));
            }
        } finally {
            application.deleteDatabase("online_favorite_mutations.db");
        }
    }

    @Test public void reopeningPageStoreRecoversOnlyTheInterruptedAccount() {
        Application application = RuntimeEnvironment.getApplication();
        String interrupted = "fixture-interrupted-account";
        String other = "fixture-unaffected-account";
        String url = "https://example.test/favorites?page=1";
        OnlineFavoritePageStore store = OnlineFavoritePageStore.open(application);
        try {
            store.clearAccount(interrupted);
            store.clearAccount(other);
            for (String identity : new String[]{interrupted, other}) {
                OnlineFavoritePageStore.Request request = store.beginRequest(identity, url);
                assertTrue(store.save(request, "{\"result\":[{\"id\":1,\"media_id\":\"1\"}]}", 1, 100));
                store.finishRequest(request);
            }
        } finally {
            store.close();
        }
        try (OnlineFavoriteMutationJournal intents = OnlineFavoriteMutationJournal.open(application)) {
            intents.mark(interrupted);
        }

        store = OnlineFavoritePageStore.open(application);
        try {
            OnlineFavoritePageStore.Request interruptedRead = store.beginRequest(interrupted, url);
            OnlineFavoritePageStore.Request otherRead = store.beginRequest(other, url);
            assertNull(store.load(interruptedRead, 200));
            assertNotNull(store.load(otherRead, 200));
            store.finishRequest(interruptedRead);
            store.finishRequest(otherRead);
            try (OnlineFavoriteMutationJournal intents = OnlineFavoriteMutationJournal.open(application)) {
                assertTrue(intents.pending().isEmpty());
            }
        } finally {
            store.clearAccount(other);
            store.close();
        }
    }

    @Test public void accountCleanupDefersOtherAccountsInterruptedRecovery() {
        Application application = RuntimeEnvironment.getApplication();
        String departed = "fixture-departed-account";
        String other = "fixture-deferred-recovery-account";
        String url = "https://example.test/favorites?page=1";
        OnlineFavoritePageStore store = OnlineFavoritePageStore.open(application);
        try {
            store.clearAccount(departed);
            store.clearAccount(other);
            for (String identity : new String[]{departed, other}) {
                OnlineFavoritePageStore.Request request = store.beginRequest(identity, url);
                assertTrue(store.save(request, "{\"result\":[{\"id\":1,\"media_id\":\"1\"}]}", 1, 100));
                store.finishRequest(request);
            }
        } finally {
            store.close();
        }
        OnlineFavoriteMutationJournal.Intent pending;
        try (OnlineFavoriteMutationJournal intents = OnlineFavoriteMutationJournal.open(application)) {
            pending = intents.mark(other);
        }
        OnlineFavoritePageStore.clearAccountCache(application, departed);
        File pageFile = new File(CacheDirectories.favoritePageCache(application), "pages.db");
        SQLiteDatabase pages = SQLiteDatabase.openDatabase(pageFile.getAbsolutePath(), null, SQLiteDatabase.OPEN_READWRITE);
        try {
            assertEquals(1, android.database.DatabaseUtils.longForQuery(pages,
                "SELECT COUNT(*) FROM OnlineFavoritePages WHERE identity_hash=?", new String[]{pending.identityHash}));
            OnlineFavoritePageStore unchecked = new OnlineFavoritePageStore(pages);
            OnlineFavoritePageStore.Request blocked = unchecked.beginRequest(other, url);
            assertNull(unchecked.load(blocked, 200));
            unchecked.finishRequest(blocked);
            try (OnlineFavoriteMutationJournal intents = OnlineFavoriteMutationJournal.open(application)) {
                assertEquals(1, intents.pending().size());
            }
        } finally {
            pages.close();
        }
        store = OnlineFavoritePageStore.open(application);
        try {
            OnlineFavoritePageStore.Request recovered = store.beginRequest(other, url);
            assertNull(store.load(recovered, 201));
            store.finishRequest(recovered);
        } finally {
            store.close();
        }
    }

    @Test public void failedPageRecoveryRetainsIntentForRetry() {
        Application application = RuntimeEnvironment.getApplication();
        String identity = "fixture-recovery-failure";
        String url = "https://example.test/favorites?page=1";
        OnlineFavoritePageStore store = OnlineFavoritePageStore.open(application);
        try {
            store.clearAccount(identity);
            OnlineFavoritePageStore.Request write = store.beginRequest(identity, url);
            assertTrue(store.save(write, "{\"result\":[{\"id\":2,\"media_id\":\"1\"}]}", 1, 100));
            store.finishRequest(write);
        } finally {
            store.close();
        }
        OnlineFavoriteMutationJournal.Intent pending;
        try (OnlineFavoriteMutationJournal intents = OnlineFavoriteMutationJournal.open(application)) {
            pending = intents.mark(identity);
        }
        File pageFile = new File(CacheDirectories.favoritePageCache(application), "pages.db");
        SQLiteDatabase pages = SQLiteDatabase.openDatabase(pageFile.getAbsolutePath(), null, SQLiteDatabase.OPEN_READWRITE);
        try {
            pages.execSQL("INSERT INTO OnlineFavoriteLegacyInvalidations VALUES (?, '*')",
                new Object[]{pending.identityHash});
            pages.execSQL("CREATE TRIGGER reject_recovery BEFORE DELETE ON OnlineFavoritePages "
                + "WHEN OLD.identity_hash='" + pending.identityHash + "' "
                + "BEGIN SELECT RAISE(ABORT, 'fixture failure'); END");
            OnlineFavoritePageStore duringFailure = OnlineFavoritePageStore.open(application);
            try {
                OnlineFavoritePageStore.Request blocked = duringFailure.beginRequest(identity, url);
                assertFalse(OnlineFavoritePageStore.isDeliveryCurrent(blocked));
                assertNull(duringFailure.load(blocked, 200));
                duringFailure.finishRequest(blocked);
                OnlineFavoritePageStore.Request unaffected = duringFailure.beginRequest("fixture-unaffected-recovery", url);
                assertTrue(OnlineFavoritePageStore.isDeliveryCurrent(unaffected));
                assertTrue(duringFailure.save(unaffected,
                    "{\"result\":[{\"id\":8,\"media_id\":\"1\"}]}", 1, 100));
                duringFailure.finishRequest(unaffected);
                duringFailure.clearAccount("fixture-unaffected-recovery");
                try (OnlineFavoriteMutationJournal intents = OnlineFavoriteMutationJournal.open(application)) {
                    assertEquals(1, intents.pending().size());
                }
            } finally {
                duringFailure.close();
            }
        } finally {
            pages.execSQL("DROP TRIGGER reject_recovery");
            pages.close();
        }
        store = OnlineFavoritePageStore.open(application);
        try {
            OnlineFavoritePageStore.Request read = store.beginRequest(identity, url);
            assertNull(store.load(read, 200));
            store.finishRequest(read);
            try (OnlineFavoriteMutationJournal intents = OnlineFavoriteMutationJournal.open(application)) {
                assertTrue(intents.pending().isEmpty());
            }
        } finally {
            store.close();
        }
    }

    @Test public void concurrentMutationsKeepBarrierUntilBothResultsAreKnown() {
        Application application = RuntimeEnvironment.getApplication();
        String identity = "fixture-concurrent-mutations";
        String url = "https://example.test/favorites?page=1";
        OnlineFavoritePageStore store = OnlineFavoritePageStore.open(application);
        store.clearAccount(identity);
        OnlineFavoritePageStore.Request write = store.beginRequest(identity, url);
        assertTrue(store.save(write, "{\"result\":[{\"id\":3,\"media_id\":\"1\"}]}", 1, 100));
        store.finishRequest(write);

        OnlineFavoritePageStore.Mutation first = OnlineFavoritePageStore.beginMutation(application, identity);
        OnlineFavoritePageStore.Mutation second = OnlineFavoritePageStore.beginMutation(application, identity);
        try {
            OnlineFavoritePageStore reopened = OnlineFavoritePageStore.open(application);
            reopened.close();
            OnlineFavoritePageStore.Request blocked = store.beginRequest(identity, url);
            assertNull(store.load(blocked, 200));
            assertFalse(OnlineFavoritePageStore.isDeliveryCurrent(blocked));
            store.finishRequest(blocked);
            OnlineFavoritePageStore.finishMutation(application, second, true);
            try (OnlineFavoriteMutationJournal intents = OnlineFavoriteMutationJournal.open(application)) {
                assertEquals(1, intents.pending().size());
            }
            OnlineFavoritePageStore.Request stillBlocked = store.beginRequest(identity, url);
            assertFalse(OnlineFavoritePageStore.isDeliveryCurrent(stillBlocked));
            store.finishRequest(stillBlocked);
        } finally {
            OnlineFavoritePageStore.finishMutation(application, first, false);
        }
        try {
            OnlineFavoritePageStore.Request read = store.beginRequest(identity, url);
            assertNull(store.load(read, 300));
            assertTrue(OnlineFavoritePageStore.isDeliveryCurrent(read));
            store.finishRequest(read);
            try (OnlineFavoriteMutationJournal intents = OnlineFavoriteMutationJournal.open(application)) {
                assertTrue(intents.pending().isEmpty());
            }
        } finally {
            store.close();
        }
    }

    @Test public void requestStartedDuringMutationCannotDeliverOrSaveAfterBarrier() {
        Application application = RuntimeEnvironment.getApplication();
        String identity = "fixture-request-during-mutation";
        String url = "https://example.test/favorites?page=1";
        OnlineFavoritePageStore store = OnlineFavoritePageStore.open(application);
        try {
            store.clearAccount(identity);
            OnlineFavoritePageStore.Mutation mutation = OnlineFavoritePageStore.beginMutation(application, identity);
            OnlineFavoritePageStore.Request request = store.beginRequest(identity, url);
            assertFalse(OnlineFavoritePageStore.isDeliveryCurrent(request));
            OnlineFavoritePageStore.finishMutation(application, mutation, false);
            assertFalse(OnlineFavoritePageStore.isDeliveryCurrent(request));
            assertFalse(store.save(request, "{\"result\":[{\"id\":6,\"media_id\":\"1\"}]}", 1, 100));
            store.finishRequest(request);
            OnlineFavoritePageStore.Request fresh = store.beginRequest(identity, url);
            assertNull(store.load(fresh, 200));
            store.finishRequest(fresh);
        } finally {
            store.clearAccount(identity);
            store.close();
        }
    }

    @Test public void successfulRetryReleasesPendingBarrierAfterCleanupFailure() {
        Application application = RuntimeEnvironment.getApplication();
        String identity = "fixture-mutation-cleanup-retry";
        String url = "https://example.test/favorites?page=1";
        OnlineFavoritePageStore store = OnlineFavoritePageStore.open(application);
        File pageFile = new File(CacheDirectories.favoritePageCache(application), "pages.db");
        SQLiteDatabase pages = SQLiteDatabase.openDatabase(pageFile.getAbsolutePath(), null, SQLiteDatabase.OPEN_READWRITE);
        try {
            store.clearAccount(identity);
            OnlineFavoritePageStore.Request write = store.beginRequest(identity, url);
            assertTrue(store.save(write, "{\"result\":[{\"id\":7,\"media_id\":\"1\"}]}", 1, 100));
            store.finishRequest(write);
            pages.execSQL("CREATE TRIGGER reject_mutation_cleanup BEFORE DELETE ON OnlineFavoritePages "
                + "BEGIN SELECT RAISE(ABORT, 'fixture failure'); END");
            OnlineFavoritePageStore.Mutation first = OnlineFavoritePageStore.beginMutation(application, identity);
            try {
                OnlineFavoritePageStore.finishMutation(application, first, true);
                fail("Expected cleanup to fail");
            } catch (android.database.SQLException expected) {
                // The journal and barrier must survive until a successful retry.
            }
            pages.execSQL("DROP TRIGGER reject_mutation_cleanup");
            OnlineFavoritePageStore.Mutation retry = OnlineFavoritePageStore.beginMutation(application, identity);
            OnlineFavoritePageStore.finishMutation(application, retry, false);
            OnlineFavoritePageStore.Request read = store.beginRequest(identity, url);
            assertTrue(OnlineFavoritePageStore.isDeliveryCurrent(read));
            assertNull(store.load(read, 200));
            store.finishRequest(read);
        } finally {
            pages.execSQL("DROP TRIGGER IF EXISTS reject_mutation_cleanup");
            pages.close();
            store.clearAccount(identity);
            store.close();
        }
    }

    @Test public void rejectedMutationRetainsStoredPagesAfterBarrierIsReleased() {
        Application application = RuntimeEnvironment.getApplication();
        String identity = "fixture-rejected-mutation";
        String url = "https://example.test/favorites?page=1";
        OnlineFavoritePageStore store = OnlineFavoritePageStore.open(application);
        try {
            store.clearAccount(identity);
            OnlineFavoritePageStore.Request write = store.beginRequest(identity, url);
            assertTrue(store.save(write, "{\"result\":[{\"id\":4,\"media_id\":\"1\"}]}", 1, 100));
            store.finishRequest(write);
            OnlineFavoritePageStore.Mutation mutation = OnlineFavoritePageStore.beginMutation(application, identity);
            OnlineFavoritePageStore.finishMutation(application, mutation, false);
            OnlineFavoritePageStore.Request read = store.beginRequest(identity, url);
            assertNotNull(store.load(read, 200));
            store.finishRequest(read);
        } finally {
            store.clearAccount(identity);
            store.close();
        }
    }

    @Test public void previousInterruptedIntentIsNotDiscardedByRejectedMutation() {
        Application application = RuntimeEnvironment.getApplication();
        String identity = "fixture-prior-intent";
        String url = "https://example.test/favorites?page=1";
        OnlineFavoritePageStore store = OnlineFavoritePageStore.open(application);
        try {
            store.clearAccount(identity);
            OnlineFavoritePageStore.Request write = store.beginRequest(identity, url);
            assertTrue(store.save(write, "{\"result\":[{\"id\":5,\"media_id\":\"1\"}]}", 1, 100));
            store.finishRequest(write);
            try (OnlineFavoriteMutationJournal intents = OnlineFavoriteMutationJournal.open(application)) {
                intents.mark(identity);
            }
            OnlineFavoritePageStore.Mutation mutation = OnlineFavoritePageStore.beginMutation(application, identity);
            OnlineFavoritePageStore.finishMutation(application, mutation, false);
            OnlineFavoritePageStore.Request read = store.beginRequest(identity, url);
            assertNull(store.load(read, 200));
            store.finishRequest(read);
        } finally {
            store.clearAccount(identity);
            store.close();
        }
    }

    @Test public void failedReplacementRetainsPreviouslyCommittedIntent() {
        OnlineFavoriteMutationJournal.Intent first = journal.mark("fixture-account");
        database.execSQL("CREATE TRIGGER reject_intent BEFORE INSERT ON FavoriteMutationIntents "
            + "BEGIN SELECT RAISE(ABORT, 'fixture failure'); END");
        try {
            journal.mark("fixture-account");
            fail("Expected journal write to fail");
        } catch (android.database.SQLException expected) {
            assertEquals(1, journal.pending().size());
            assertTrue(journal.clear(first));
        }
    }

    @Test public void managedClearRepairsMalformedIntentsOnlyAfterClearingAllPages() throws Exception {
        Application application = RuntimeEnvironment.getApplication();
        String url = "https://example.test/favorites?page=1";
        String[] identities = {"fixture-repair-a", "fixture-repair-b"};
        OnlineFavoritePageStore store = OnlineFavoritePageStore.open(application);
        try {
            for (String identity : identities) {
                store.clearAccount(identity);
                OnlineFavoritePageStore.Request request = store.beginRequest(identity, url);
                assertTrue(store.save(request, "{\"result\":[{\"id\":9,\"media_id\":\"1\"}]}", 1, 100));
                store.finishRequest(request);
            }
        } finally {
            store.close();
        }
        SQLiteDatabase intents = application.openOrCreateDatabase("online_favorite_mutations.db", 0, null);
        try {
            intents.execSQL("INSERT INTO FavoriteMutationIntents VALUES ('bad-hash', 'bad-token')");
            assertTrue(clearManagedFavoritePages(application));
        } finally {
            intents.close();
        }
        store = OnlineFavoritePageStore.open(application);
        try {
            for (String identity : identities) {
                OnlineFavoritePageStore.Request read = store.beginRequest(identity, url);
                assertNull(store.load(read, 200));
                store.finishRequest(read);
            }
            try (OnlineFavoriteMutationJournal recovered = OnlineFavoriteMutationJournal.open(application)) {
                assertTrue(recovered.pending().isEmpty());
            }
        } finally {
            store.close();
        }
    }

    @Test public void malformedJournalRepairDoesNotDiscardActiveMutation() throws Exception {
        Application application = RuntimeEnvironment.getApplication();
        OnlineFavoritePageStore.Mutation mutation = OnlineFavoritePageStore.beginMutation(application, "fixture-active-repair");
        SQLiteDatabase intents = application.openOrCreateDatabase("online_favorite_mutations.db", 0, null);
        try {
            intents.execSQL("INSERT INTO FavoriteMutationIntents VALUES ('bad-hash', 'bad-token')");
            assertFalse(clearManagedFavoritePages(application));
            assertEquals(2, android.database.DatabaseUtils.longForQuery(intents,
                "SELECT COUNT(*) FROM FavoriteMutationIntents", null));
        } finally {
            intents.delete("FavoriteMutationIntents", "identity_hash=?", new String[]{"bad-hash"});
            intents.close();
            OnlineFavoritePageStore.finishMutation(application, mutation, false);
            OnlineFavoritePageStore.open(application).close();
        }
    }

    @Test public void malformedJournalRepairRetainsIntentWhenPageOrJournalClearFails() throws Exception {
        Application application = RuntimeEnvironment.getApplication();
        String identity = "fixture-repair-failure";
        String url = "https://example.test/favorites?page=1";
        OnlineFavoritePageStore store = OnlineFavoritePageStore.open(application);
        OnlineFavoritePageStore.Request queued;
        try {
            store.clearAccount(identity);
            OnlineFavoritePageStore.Request write = store.beginRequest(identity, url);
            assertTrue(store.save(write, "{\"result\":[{\"id\":10,\"media_id\":\"1\"}]}", 1, 100));
            store.finishRequest(write);
            queued = store.beginRequest(identity, url);
        } catch (RuntimeException error) {
            store.close();
            throw error;
        }
        File pageFile = new File(CacheDirectories.favoritePageCache(application), "pages.db");
        SQLiteDatabase pages = SQLiteDatabase.openDatabase(pageFile.getAbsolutePath(), null, SQLiteDatabase.OPEN_READWRITE);
        SQLiteDatabase intents = application.openOrCreateDatabase("online_favorite_mutations.db", 0, null);
        try {
            intents.execSQL("INSERT INTO FavoriteMutationIntents VALUES ('bad-hash', 'bad-token')");
            pages.execSQL("CREATE TRIGGER reject_repair_pages BEFORE DELETE ON OnlineFavoritePages "
                + "BEGIN SELECT RAISE(ABORT, 'fixture failure'); END");
            assertFalse(clearManagedFavoritePages(application));
            assertFalse(OnlineFavoritePageStore.isDeliveryCurrent(queued));
            OnlineFavoritePageStore.Request blocked = store.beginRequest(identity, url);
            assertFalse(OnlineFavoritePageStore.isDeliveryCurrent(blocked));
            assertNull(store.load(blocked, 200));
            assertFalse(store.save(blocked, "{\"result\":[{\"id\":11,\"media_id\":\"1\"}]}", 1, 100));
            assertEquals(1, android.database.DatabaseUtils.longForQuery(intents,
                "SELECT COUNT(*) FROM FavoriteMutationIntents", null));
            pages.execSQL("DROP TRIGGER reject_repair_pages");
            intents.execSQL("CREATE TRIGGER reject_repair_intents BEFORE DELETE ON FavoriteMutationIntents "
                + "BEGIN SELECT RAISE(ABORT, 'fixture failure'); END");
            assertFalse(clearManagedFavoritePages(application));
            assertEquals(1, android.database.DatabaseUtils.longForQuery(intents,
                "SELECT COUNT(*) FROM FavoriteMutationIntents", null));
            assertEquals(0, android.database.DatabaseUtils.longForQuery(pages,
                "SELECT COUNT(*) FROM OnlineFavoritePages", null));
            intents.execSQL("DROP TRIGGER reject_repair_intents");
            assertTrue(clearManagedFavoritePages(application));
            assertFalse(OnlineFavoritePageStore.isDeliveryCurrent(queued));
            assertFalse(OnlineFavoritePageStore.isDeliveryCurrent(blocked));
            store.finishRequest(blocked);
            OnlineFavoritePageStore.Request fresh = store.beginRequest(identity, url);
            assertTrue(OnlineFavoritePageStore.isDeliveryCurrent(fresh));
            assertNull(store.load(fresh, 200));
            store.finishRequest(fresh);
        } finally {
            pages.execSQL("DROP TRIGGER IF EXISTS reject_repair_pages");
            intents.execSQL("DROP TRIGGER IF EXISTS reject_repair_intents");
            intents.delete("FavoriteMutationIntents", "identity_hash=?", new String[]{"bad-hash"});
            pages.close();
            intents.close();
            store.finishRequest(queued);
            store.close();
            OnlineFavoritePageStore.open(application).close();
        }
    }

    @Test public void repairRejectsValidJournalWithoutRemovingIntent() {
        Application application = RuntimeEnvironment.getApplication();
        OnlineFavoritePageStore.open(application).close();
        try (OnlineFavoriteMutationJournal intents = OnlineFavoriteMutationJournal.open(application)) {
            OnlineFavoriteMutationJournal.Intent intent = intents.mark("fixture-valid-repair");
            try {
                OnlineFavoritePageStore.clearAllAndRepairMalformedJournal(application);
                fail("Expected a valid journal to be preserved");
            } catch (IllegalStateException expected) {
                assertEquals(1, intents.pending().size());
                assertTrue(intents.clear(intent));
            }
        }
    }

    @Test public void managedClearDoesNotRepairUnsupportedJournalVersion() throws Exception {
        Application application = RuntimeEnvironment.getApplication();
        OnlineFavoritePageStore.open(application).close();
        SQLiteDatabase intents = application.openOrCreateDatabase("online_favorite_mutations.db", 0, null);
        try {
            intents.execSQL("INSERT INTO FavoriteMutationIntents VALUES ('bad-hash', 'bad-token')");
            intents.setVersion(2);
            assertFalse(clearManagedFavoritePages(application));
            assertEquals(2, intents.getVersion());
            assertEquals(1, android.database.DatabaseUtils.longForQuery(intents,
                "SELECT COUNT(*) FROM FavoriteMutationIntents", null));
        } finally {
            intents.setVersion(1);
            intents.delete("FavoriteMutationIntents", "identity_hash=?", new String[]{"bad-hash"});
            intents.close();
            OnlineFavoritePageStore.open(application).close();
        }
    }

    @Test public void managedClearPreservesUnreadableJournalFile() throws Exception {
        Application application = RuntimeEnvironment.getApplication();
        OnlineFavoritePageStore.open(application).close();
        assertTrue(application.deleteDatabase("online_favorite_mutations.db"));
        File journalFile = application.getDatabasePath("online_favorite_mutations.db");
        byte[] corrupt = "not a sqlite database fixture".getBytes(java.nio.charset.StandardCharsets.UTF_8);
        java.nio.file.Files.write(journalFile.toPath(), corrupt);
        try {
            assertFalse(clearManagedFavoritePages(application));
            assertTrue(journalFile.isFile());
            org.junit.Assert.assertArrayEquals(corrupt, java.nio.file.Files.readAllBytes(journalFile.toPath()));
        } finally {
            application.deleteDatabase("online_favorite_mutations.db");
            OnlineFavoritePageStore.open(application).close();
        }
    }

    @Test public void managedClearRetainsBarrierWhenRecoveringValidIntentFails() throws Exception {
        Application application = RuntimeEnvironment.getApplication();
        String identity = "fixture-clear-valid-intent";
        String url = "https://example.test/favorites?page=1";
        OnlineFavoritePageStore store = OnlineFavoritePageStore.open(application);
        store.clearAccount(identity);
        try (OnlineFavoriteMutationJournal intents = OnlineFavoriteMutationJournal.open(application)) {
            intents.mark(identity);
        }
        SQLiteDatabase intents = application.openOrCreateDatabase("online_favorite_mutations.db", 0, null);
        try {
            intents.execSQL("CREATE TRIGGER reject_valid_clear BEFORE DELETE ON FavoriteMutationIntents "
                + "BEGIN SELECT RAISE(ABORT, 'fixture failure'); END");
            assertFalse(clearManagedFavoritePages(application));
            OnlineFavoritePageStore.Request blocked = store.beginRequest(identity, url);
            assertFalse(OnlineFavoritePageStore.isDeliveryCurrent(blocked));
            assertFalse(store.save(blocked, "{\"result\":[{\"id\":12,\"media_id\":\"1\"}]}", 1, 100));
            store.finishRequest(blocked);
            assertEquals(1, android.database.DatabaseUtils.longForQuery(intents,
                "SELECT COUNT(*) FROM FavoriteMutationIntents", null));
            intents.execSQL("DROP TRIGGER reject_valid_clear");
            assertTrue(clearManagedFavoritePages(application));
            OnlineFavoritePageStore.Request fresh = store.beginRequest(identity, url);
            assertTrue(OnlineFavoritePageStore.isDeliveryCurrent(fresh));
            store.finishRequest(fresh);
        } finally {
            intents.execSQL("DROP TRIGGER IF EXISTS reject_valid_clear");
            intents.close();
            store.close();
            OnlineFavoritePageStore.open(application).close();
        }
    }

    @Test public void accountClearRetainsBarrierWhenRecoveringValidIntentFails() {
        Application application = RuntimeEnvironment.getApplication();
        String identity = "fixture-account-clear-intent";
        String url = "https://example.test/favorites?page=1";
        OnlineFavoritePageStore store = OnlineFavoritePageStore.open(application);
        store.clearAccount(identity);
        try (OnlineFavoriteMutationJournal journal = OnlineFavoriteMutationJournal.open(application)) {
            journal.mark(identity);
        }
        SQLiteDatabase intents = application.openOrCreateDatabase("online_favorite_mutations.db", 0, null);
        try {
            intents.execSQL("CREATE TRIGGER reject_account_clear BEFORE DELETE ON FavoriteMutationIntents "
                + "BEGIN SELECT RAISE(ABORT, 'fixture failure'); END");
            OnlineFavoritePageStore recovered = OnlineFavoritePageStore.open(application);
            try {
                try {
                    recovered.clearAccount(identity);
                    fail("Expected unresolved intent to fail account clear");
                } catch (IllegalStateException expected) {
                    OnlineFavoritePageStore.Request blocked = store.beginRequest(identity, url);
                    assertFalse(OnlineFavoritePageStore.isDeliveryCurrent(blocked));
                    store.finishRequest(blocked);
                }
                try {
                    recovered.clearInvalidatedAccount(identity);
                    fail("Expected unresolved intent to retain the barrier");
                } catch (IllegalStateException expected) {
                    OnlineFavoritePageStore.Request blocked = store.beginRequest(identity, url);
                    assertFalse(OnlineFavoritePageStore.isDeliveryCurrent(blocked));
                    store.finishRequest(blocked);
                }
            } finally {
                recovered.close();
            }
            intents.execSQL("DROP TRIGGER reject_account_clear");
            OnlineFavoritePageStore.open(application).close();
            OnlineFavoritePageStore.Request fresh = store.beginRequest(identity, url);
            assertTrue(OnlineFavoritePageStore.isDeliveryCurrent(fresh));
            store.finishRequest(fresh);
        } finally {
            intents.execSQL("DROP TRIGGER IF EXISTS reject_account_clear");
            intents.close();
            store.close();
            OnlineFavoritePageStore.open(application).close();
        }
    }

    private static boolean clearManagedFavoritePages(Application application) throws Exception {
        java.lang.reflect.Method clear = com.theskyc.nreader.components.cache.ManagedCacheStorage.class
            .getDeclaredMethod("clearFavoritePages", android.content.Context.class);
        clear.setAccessible(true);
        return (Boolean) clear.invoke(null, application);
    }

    @Test public void corruptEntryPreventsBothReadingAndRecordingIntents() {
        database.execSQL("INSERT INTO FavoriteMutationIntents VALUES (?, ?)",
            new Object[]{"invalid-hash", "invalid-token"});
        try {
            journal.pending();
            fail("Expected corrupt journal to be rejected");
        } catch (IllegalStateException expected) {
            // No recovery decision can be made from malformed records.
        }
        try {
            journal.mark("fixture-account");
            fail("Expected journal write to reject corrupt state");
        } catch (IllegalStateException expected) {
            assertEquals(1, android.database.DatabaseUtils.longForQuery(database,
                "SELECT COUNT(*) FROM FavoriteMutationIntents", null));
        }
    }

    @Test public void journalBoundsAccountsButAllowsReplacingExistingIntent() {
        String token = "00000000-0000-4000-8000-000000000000";
        for (int index = 0; index < OnlineFavoriteMutationJournal.MAX_IDENTITIES - 1; index++) {
            database.execSQL("INSERT INTO FavoriteMutationIntents VALUES (?, ?)",
                new Object[]{String.format(Locale.ROOT, "%064x", index), token});
        }
        OnlineFavoriteMutationJournal.Intent existing = journal.mark("fixture-account");
        assertEquals(OnlineFavoriteMutationJournal.MAX_IDENTITIES, journal.pending().size());
        OnlineFavoriteMutationJournal.Intent newer = journal.mark("fixture-account");
        assertFalse(journal.clear(existing));
        try {
            journal.mark("another-fixture-account");
            fail("Expected journal capacity to be enforced");
        } catch (IllegalStateException expected) {
            assertTrue(journal.clear(newer));
        }
    }

    @Test public void unsupportedVersionDoesNotReplaceExistingJournal() {
        journal.mark("fixture-account");
        database.setVersion(2);
        try {
            OnlineFavoriteMutationJournal.initializeDatabase(database);
            fail("Expected unsupported journal version to be rejected");
        } catch (IllegalStateException expected) {
            assertEquals(1, journal.pending().size());
        }
    }
}
