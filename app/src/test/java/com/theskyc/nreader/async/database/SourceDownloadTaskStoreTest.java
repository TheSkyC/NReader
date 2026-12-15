package com.theskyc.nreader.async.database;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import android.database.sqlite.SQLiteDatabase;

import com.theskyc.nreader.ReaderActivity;
import com.theskyc.nreader.api.source.SourceId;
import com.theskyc.nreader.api.source.UnitKey;
import com.theskyc.nreader.api.source.WorkDetailRoute;
import com.theskyc.nreader.api.source.WorkKey;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;

import java.util.List;

@RunWith(RobolectricTestRunner.class)
@org.robolectric.annotation.Config(sdk = 28, application = android.app.Application.class)
public class SourceDownloadTaskStoreTest {
    private SQLiteDatabase database;

    @Before
    public void setUp() {
        database = SQLiteDatabase.create(null);
        SourceDownloadTaskStore.createTable(database);
    }

    @After
    public void tearDown() {
        database.close();
    }

    @Test
    public void identicalNativeNumbersRemainIndependentAcrossSources() {
        UnitKey nhentai = UnitKey.defaultUnit(new WorkKey(SourceId.NHENTAI, "123"));
        UnitKey jmChapter = UnitKey.nativeUnit(new WorkKey(SourceId.JMCOMIC, "123"), "123");

        SourceDownloadTask first = SourceDownloadTaskStore.create(database, nhentai, "NH work", null, 100);
        SourceDownloadTask second = SourceDownloadTaskStore.create(database, jmChapter, "JM chapter", null, 101);

        assertNotEquals(first.taskId(), second.taskId());
        assertEquals(nhentai, SourceDownloadTaskStore.find(database, nhentai).unitKey());
        assertEquals(jmChapter, SourceDownloadTaskStore.find(database, jmChapter).unitKey());
        assertEquals(2, SourceDownloadTaskStore.list(database).size());
    }

    @Test
    public void downloadReaderRouteKeepsItsSourceQualifiedUnit() {
        UnitKey nhentai = UnitKey.defaultUnit(new WorkKey(SourceId.NHENTAI, "123"));
        UnitKey jmChapter = UnitKey.nativeUnit(new WorkKey(SourceId.JMCOMIC, "123"), "chapter-7");
        SourceDownloadTask nhTask = SourceDownloadTaskStore.create(database, nhentai, "NH work", null, 100);
        SourceDownloadTask jmTask = SourceDownloadTaskStore.create(database, jmChapter, "JM chapter", null, 101);

        WorkDetailRoute nhRoute = WorkDetailRoute.readFrom(ReaderActivity.createDownloadIntent(
            RuntimeEnvironment.getApplication(), nhTask));
        WorkDetailRoute jmRoute = WorkDetailRoute.readFrom(ReaderActivity.createDownloadIntent(
            RuntimeEnvironment.getApplication(), jmTask));

        assertNotNull(nhRoute);
        assertEquals(nhentai, nhRoute.requestedUnit());
        assertNotNull(jmRoute);
        assertEquals(jmChapter, jmRoute.requestedUnit());
    }

    @Test
    public void repeatedCreateReturnsExistingTaskAndProgressIsStored() {
        UnitKey unit = UnitKey.nativeUnit(new WorkKey(SourceId.JMCOMIC, "work-1"), "chapter-2");
        SourceDownloadTask initial = SourceDownloadTaskStore.create(database, unit, "Chapter 2", null, 100);
        SourceDownloadTask duplicate = SourceDownloadTaskStore.create(database, unit, "Changed title", null, 101);

        assertEquals(initial.taskId(), duplicate.taskId());
        SourceDownloadTask claimed = SourceDownloadTaskStore.claim(database, initial.taskId(),
            "11111111111111111111111111111111", 102);
        assertNotNull(claimed);
        assertEquals(1, claimed.revision());
        assertTrue(SourceDownloadTaskStore.updateProgress(database, initial.taskId(), claimed.claimId(),
            claimed.revision(), SourceDownloadTask.State.DOWNLOADING, 2, 8, null, 103));

        SourceDownloadTask restored = SourceDownloadTaskStore.find(database, unit);
        assertNotNull(restored);
        assertEquals(SourceDownloadTask.State.DOWNLOADING, restored.state());
        assertEquals(2, restored.completedPages());
        assertEquals(8, restored.totalPages());
        assertEquals(103, restored.updatedAt());
        assertTrue(SourceDownloadTaskStore.updateProgress(database, initial.taskId(), claimed.claimId(),
            claimed.revision(), SourceDownloadTask.State.COMPLETE, 8, 8, null, 104));
        assertFalse(SourceDownloadTaskStore.updateProgress(database, initial.taskId(), claimed.claimId(),
            claimed.revision(), SourceDownloadTask.State.DOWNLOADING, 8, 8, null, 105));
    }

    @Test
    public void removingUnitDeletesOnlyItsTask() {
        UnitKey first = UnitKey.nativeUnit(new WorkKey(SourceId.JMCOMIC, "same-work"), "chapter-1");
        UnitKey second = UnitKey.nativeUnit(new WorkKey(SourceId.JMCOMIC, "same-work"), "chapter-2");
        SourceDownloadTaskStore.create(database, first, "Chapter 1", null, 100);
        SourceDownloadTaskStore.create(database, second, "Chapter 2", null, 101);

        assertTrue(SourceDownloadTaskStore.remove(database, first));
        List<SourceDownloadTask> remaining = SourceDownloadTaskStore.list(database);

        assertEquals(1, remaining.size());
        assertEquals(second, remaining.get(0).unitKey());
    }

    @Test
    public void pauseAndRecoveryFenceLateWorkerUpdates() {
        UnitKey unit = UnitKey.nativeUnit(new WorkKey(SourceId.JMCOMIC, "recover-work"), "chapter-1");
        SourceDownloadTask queued = SourceDownloadTaskStore.create(database, unit, "Chapter 1", null, 100);
        SourceDownloadTask firstClaim = SourceDownloadTaskStore.claim(database, queued.taskId(),
            "11111111111111111111111111111111", 101);
        assertNotNull(firstClaim);
        assertTrue(SourceDownloadTaskStore.updateProgress(database, queued.taskId(), firstClaim.claimId(),
            firstClaim.revision(), SourceDownloadTask.State.DOWNLOADING, 1, 4, null, 102));
        assertTrue(SourceDownloadTaskStore.updateProgress(database, queued.taskId(), firstClaim.claimId(),
            firstClaim.revision(), SourceDownloadTask.State.PAUSED, 0, 0, null, 103));
        assertFalse(SourceDownloadTaskStore.updateProgress(database, queued.taskId(), firstClaim.claimId(),
            firstClaim.revision(), SourceDownloadTask.State.COMPLETE, 4, 4, null, 104));

        SourceDownloadTask requeued = SourceDownloadTaskStore.create(database, unit, "Chapter 1", null, 105);
        SourceDownloadTask secondClaim = SourceDownloadTaskStore.claim(database, requeued.taskId(),
            "22222222222222222222222222222222", 106);
        assertNotNull(secondClaim);
        assertNotEquals(firstClaim.claimId(), secondClaim.claimId());
        assertTrue(SourceDownloadTaskStore.updateProgress(database, requeued.taskId(), secondClaim.claimId(),
            secondClaim.revision(), SourceDownloadTask.State.COMPLETE, 4, 4, null, 107));
    }

    @Test
    public void recoverInterruptedClaimsResetsUnpublishedProgressAndFencesOldClaim() {
        UnitKey unit = UnitKey.nativeUnit(new WorkKey(SourceId.JMCOMIC, "interrupted-work"), "chapter-2");
        SourceDownloadTask queued = SourceDownloadTaskStore.create(database, unit, "Chapter 2", null, 100);
        SourceDownloadTask claim = SourceDownloadTaskStore.claim(database, queued.taskId(),
            "33333333333333333333333333333333", 101);
        assertNotNull(claim);
        assertTrue(SourceDownloadTaskStore.updateProgress(database, claim.taskId(), claim.claimId(),
            claim.revision(), SourceDownloadTask.State.DOWNLOADING, 2, 5, null, 102));

        assertEquals(1, SourceDownloadTaskStore.requeueInterrupted(database, 103));
        SourceDownloadTask recovered = SourceDownloadTaskStore.find(database, unit);
        assertEquals(SourceDownloadTask.State.QUEUED, recovered.state());
        assertEquals(0, recovered.completedPages());
        assertNull(recovered.claimId());
        assertFalse(SourceDownloadTaskStore.updateProgress(database, claim.taskId(), claim.claimId(),
            claim.revision(), SourceDownloadTask.State.COMPLETE, 5, 5, null, 104));
    }

    @Test
    public void retryKeepsTaskIdentityAndStaleQueuedWorkCannotClaimIt() {
        UnitKey unit = UnitKey.nativeUnit(new WorkKey(SourceId.JMCOMIC, "retry-work"), "chapter-4");
        SourceDownloadTask original = SourceDownloadTaskStore.create(database, unit, "Chapter 4", null, 100);
        assertTrue(SourceDownloadTaskStore.pause(database, original.taskId(), 101));
        assertFalse(SourceDownloadTaskStore.claim(database, original.taskId(),
            "44444444444444444444444444444444", original.revision(), 102) != null);
        assertTrue(SourceDownloadTaskStore.requeue(database, original.taskId(), 103));

        SourceDownloadTask queued = SourceDownloadTaskStore.find(database, unit);
        assertEquals(original.taskId(), queued.taskId());
        assertEquals(SourceDownloadTask.State.QUEUED, queued.state());
        assertNull(queued.claimId());
        assertNull(queued.failureCode());
        assertEquals(0, queued.completedPages());
        assertNotNull(SourceDownloadTaskStore.claim(database, queued.taskId(),
            "55555555555555555555555555555555", queued.revision(), 104));
    }

    @Test
    public void disablingSourcePausesOnlyItsActiveTasksAndReenableResumesThem() {
        UnitKey jm = UnitKey.nativeUnit(new WorkKey(SourceId.JMCOMIC, "shared-work"), "chapter-1");
        UnitKey nh = UnitKey.defaultUnit(new WorkKey(SourceId.NHENTAI, "shared-work"));
        SourceDownloadTask jmTask = SourceDownloadTaskStore.create(database, jm, "JM chapter", null, 100);
        SourceDownloadTask nhTask = SourceDownloadTaskStore.create(database, nh, "NH work", null, 101);
        SourceDownloadTask claim = SourceDownloadTaskStore.claim(database, jmTask.taskId(),
            "77777777777777777777777777777777", 102);
        assertNotNull(claim);
        assertTrue(SourceDownloadTaskStore.updateProgress(database, jmTask.taskId(), claim.claimId(),
            claim.revision(), SourceDownloadTask.State.DOWNLOADING, 3, 8, null, 103));

        assertTrue(SourceDownloadTaskStore.pauseForDisabledSource(database, jmTask.taskId(), claim.claimId(), 104));
        assertEquals(SourceDownloadTask.State.PAUSED, SourceDownloadTaskStore.find(database, jm).state());
        assertEquals("SOURCE_DISABLED", SourceDownloadTaskStore.find(database, jm).failureCode());
        assertEquals(3, SourceDownloadTaskStore.find(database, jm).completedPages());
        assertEquals(8, SourceDownloadTaskStore.find(database, jm).totalPages());
        assertEquals(SourceDownloadTask.State.QUEUED, SourceDownloadTaskStore.find(database, nh).state());

        assertTrue(SourceDownloadTaskStore.resumeForEnabledSource(database, jmTask.taskId(), 105));
        assertEquals(SourceDownloadTask.State.QUEUED, SourceDownloadTaskStore.find(database, jm).state());
        assertNull(SourceDownloadTaskStore.find(database, jm).failureCode());
        assertEquals(3, SourceDownloadTaskStore.find(database, jm).completedPages());
        assertEquals(8, SourceDownloadTaskStore.find(database, jm).totalPages());
        assertEquals(nhTask.taskId(), SourceDownloadTaskStore.find(database, nh).taskId());
    }

    @Test
    public void enablingSourceDoesNotResumeUserPausedTask() {
        UnitKey jm = UnitKey.nativeUnit(new WorkKey(SourceId.JMCOMIC, "user-paused"), "chapter-1");
        SourceDownloadTask task = SourceDownloadTaskStore.create(database, jm, "JM chapter", null, 100);
        assertTrue(SourceDownloadTaskStore.pause(database, task.taskId(), 101));

        assertFalse(SourceDownloadTaskStore.resumeForEnabledSource(database, task.taskId(), 102));
        assertEquals(SourceDownloadTask.State.PAUSED, SourceDownloadTaskStore.find(database, jm).state());
    }

    @Test
    public void completedTaskCannotBeRecreatedAndRemovedUnitCanBeQueuedAgain() {
        UnitKey unit = UnitKey.nativeUnit(new WorkKey(SourceId.JMCOMIC, "repeat-work"), "chapter-3");
        SourceDownloadTask original = SourceDownloadTaskStore.create(database, unit, "Chapter 3", null, 100);
        SourceDownloadTask claim = SourceDownloadTaskStore.claim(database, original.taskId(),
            "66666666666666666666666666666666", 0, 101);
        assertNotNull(claim);
        assertTrue(SourceDownloadTaskStore.updateProgress(database, claim.taskId(), claim.claimId(),
            claim.revision(), SourceDownloadTask.State.COMPLETE, 1, 1, null, 102));
        assertEquals(original.taskId(), SourceDownloadTaskStore.create(database, unit, "Chapter 3", null, 103).taskId());
        assertTrue(SourceDownloadTaskStore.remove(database, unit));
        assertNotEquals(original.taskId(), SourceDownloadTaskStore.create(database, unit, "Chapter 3", null, 104).taskId());
    }
}
