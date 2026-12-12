package com.theskyc.nreader.adapters;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

import android.database.sqlite.SQLiteDatabase;

import com.theskyc.nreader.R;
import com.theskyc.nreader.api.source.SourceId;
import com.theskyc.nreader.api.source.UnitKey;
import com.theskyc.nreader.api.source.WorkKey;
import com.theskyc.nreader.async.database.SourceDownloadTaskStore;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

import java.util.List;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28, application = android.app.Application.class)
public class SourceDownloadsAdapterTest {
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
    public void groupsTasksUnderTheirOwnSourceLabels() {
        UnitKey nhUnit = UnitKey.defaultUnit(new WorkKey(SourceId.NHENTAI, "123"));
        UnitKey jmUnit = UnitKey.nativeUnit(new WorkKey(SourceId.JMCOMIC, "123"), "123");
        SourceDownloadTaskStore.create(database, nhUnit, "NH work", null, 100);
        SourceDownloadTaskStore.create(database, jmUnit, "JM chapter", null, 101);

        List<SourceDownloadsAdapter.Row> rows = SourceDownloadsAdapter.buildRows(
            SourceDownloadTaskStore.list(database), null, 0, null);

        assertEquals(4, rows.size());
        assertEquals(R.string.source_nhentai, rows.get(0).text);
        assertEquals(nhUnit, rows.get(1).task.unitKey());
        assertEquals(R.string.source_jmcomic, rows.get(2).text);
        assertEquals(jmUnit, rows.get(3).task.unitKey());
    }

    @Test
    public void labelsAnEmptySourceFilterState() {
        List<SourceDownloadsAdapter.Row> rows = SourceDownloadsAdapter.buildRows(
            java.util.Collections.emptyList(), null, R.string.source_download_empty, SourceId.JMCOMIC);

        assertEquals(2, rows.size());
        assertEquals(R.string.source_jmcomic, rows.get(0).text);
        assertEquals(R.string.source_download_empty, rows.get(1).text);
        assertNull(rows.get(1).task);
    }
}
