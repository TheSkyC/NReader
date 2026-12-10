package com.theskyc.nreader.async.database;

import static org.junit.Assert.*;

import android.app.Application;
import android.database.sqlite.SQLiteDatabase;

import com.theskyc.nreader.api.source.SourceId;
import com.theskyc.nreader.api.source.UnitKey;
import com.theskyc.nreader.api.source.WorkKey;
import com.theskyc.nreader.components.classes.ReadingPosition;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import java.util.List;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28, application = Application.class)
public class ReadingProgressSnapshotTest {
    private SQLiteDatabase database;

    @Before public void open() {
        database = SQLiteDatabase.create(null);
        database.execSQL(Queries.ReadingProgressTable.CREATE_TABLE);
        Queries.setDb(database);
    }

    @After public void close() {
        Queries.setDb(null);
        database.close();
    }

    @Test public void absentPositionAndFailedLookupHaveDifferentStates() throws Exception {
        ReadingProgress.Snapshot absent = read();
        assertTrue(absent.available);
        assertNull(absent.position);
        database.execSQL("DROP TABLE SourceReadingProgress");
        ReadingProgress.Snapshot failed = read();
        assertFalse(failed.available);
        assertNull(failed.position);
    }

    @Test public void restoreInvalidatesAPreviouslyReadPosition() throws Exception {
        Queries.ReadingProgressTable.insert(71, new ReadingPosition(8, .4f));
        ReadingProgress.Snapshot snapshot = read();
        assertEquals(8, snapshot.position.page);
        assertEquals(.4f, snapshot.position.offset, .001f);
        assertTrue(snapshot.isCurrent());
        ReadingProgress.restore(() -> { });
        assertFalse(snapshot.isCurrent());
    }

    @Test public void positionsAreIsolatedBySourceAndReadingUnit() {
        UnitKey nhGallery = UnitKey.defaultUnit(new WorkKey(SourceId.NHENTAI, "71"));
        WorkKey jmWork = new WorkKey(SourceId.JMCOMIC, "71");
        UnitKey firstChapter = UnitKey.nativeUnit(jmWork, "438516");
        UnitKey secondChapter = UnitKey.nativeUnit(jmWork, "438517");
        Queries.ReadingProgressTable.insert(nhGallery, new ReadingPosition(3, 0));
        Queries.ReadingProgressTable.insert(firstChapter, new ReadingPosition(8, 0));
        Queries.ReadingProgressTable.insert(secondChapter, new ReadingPosition(12, 0));

        assertEquals(3, Queries.ReadingProgressTable.fromUnit(nhGallery).page);
        assertEquals(8, Queries.ReadingProgressTable.fromUnit(firstChapter).page);
        assertEquals(12, Queries.ReadingProgressTable.fromUnit(secondChapter).page);
    }

    @Test public void workPositionsAreOrderedAndScopedToTheWork() {
        WorkKey jmWork = new WorkKey(SourceId.JMCOMIC, "71");
        WorkKey otherJmWork = new WorkKey(SourceId.JMCOMIC, "72");
        UnitKey firstChapter = UnitKey.nativeUnit(jmWork, "438516");
        UnitKey secondChapter = UnitKey.nativeUnit(jmWork, "438517");
        Queries.ReadingProgressTable.insert(firstChapter, new ReadingPosition(8, 0));
        Queries.ReadingProgressTable.insert(secondChapter, new ReadingPosition(12, 0));
        Queries.ReadingProgressTable.insert(UnitKey.nativeUnit(otherJmWork, "438518"), new ReadingPosition(4, 0));
        database.execSQL("UPDATE SourceReadingProgress SET updated_at=10 WHERE unit_id='438516'");
        database.execSQL("UPDATE SourceReadingProgress SET updated_at=20 WHERE unit_id='438517'");

        List<ReadingProgress.UnitSnapshot> positions = Queries.ReadingProgressTable.forWork(jmWork);

        assertEquals(2, positions.size());
        assertEquals(secondChapter, positions.get(0).unitKey);
        assertEquals(12, positions.get(0).position.page);
        assertEquals(firstChapter, positions.get(1).unitKey);
    }

    private ReadingProgress.Snapshot read() throws Exception {
        CountDownLatch done = new CountDownLatch(1);
        AtomicReference<ReadingProgress.Snapshot> result = new AtomicReference<>();
        ReadingProgress.loadSnapshot(71, snapshot -> { result.set(snapshot); done.countDown(); });
        assertTrue(done.await(5, TimeUnit.SECONDS));
        return result.get();
    }
}
