package com.theskyc.nreader.async.database;

import static org.junit.Assert.*;

import android.app.Application;
import android.database.sqlite.SQLiteDatabase;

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
        database.execSQL("DROP TABLE ReadingProgress");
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

    private ReadingProgress.Snapshot read() throws Exception {
        CountDownLatch done = new CountDownLatch(1);
        AtomicReference<ReadingProgress.Snapshot> result = new AtomicReference<>();
        ReadingProgress.loadSnapshot(71, snapshot -> { result.set(snapshot); done.countDown(); });
        assertTrue(done.await(5, TimeUnit.SECONDS));
        return result.get();
    }
}
