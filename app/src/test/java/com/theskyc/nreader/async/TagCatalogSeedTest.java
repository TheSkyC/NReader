package com.theskyc.nreader.async;

import android.app.Application;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.util.JsonReader;

import com.theskyc.nreader.api.enums.TagType;
import com.theskyc.nreader.async.database.DatabaseHelper;
import com.theskyc.nreader.async.database.Queries;
import com.theskyc.nreader.async.database.TagCatalog;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Paths;
import java.util.Map;
import java.util.TreeMap;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28, application = Application.class)
public class TagCatalogSeedTest {
    @Test public void freshDatabaseCanSearchBundledCatalogWithoutNetwork() throws Exception {
        Application context = RuntimeEnvironment.getApplication();
        context.deleteDatabase("Entries.db");
        try (DatabaseHelper helper = new DatabaseHelper(context)) {
            SQLiteDatabase database = helper.getWritableDatabase();
            assertTrue(TagCatalogSeedWorker.install(database, context.getAssets(), () -> false));
            assertCatalogMatchesSource(database);
            assertTrue(Queries.TagTable.getTagById(12227).getCount() > 0);
            assertNotNull(Queries.TagTable.searchTag("english", TagType.LANGUAGE));
            assertEquals(0, TagCatalog.installedRevision(database));
        }
        try (DatabaseHelper helper = new DatabaseHelper(context)) {
            assertFalse(TagCatalogSeedWorker.install(helper.getWritableDatabase(), context.getAssets(), () -> false));
            assertNotNull(Queries.TagTable.searchTag("english", TagType.LANGUAGE));
        } finally {
            Queries.setDb(null);
            context.deleteDatabase("Entries.db");
        }
    }

    private static void assertCatalogMatchesSource(SQLiteDatabase database) throws IOException {
        Map<Integer, SeedRow> expected = new TreeMap<>();
        try (JsonReader source = new JsonReader(Files.newBufferedReader(
            Paths.get(System.getProperty("nreader.tagCatalogJson")), StandardCharsets.UTF_8))) {
            source.beginArray();
            while (source.hasNext()) {
                source.beginArray();
                int id = source.nextInt();
                expected.put(id, new SeedRow(source.nextString(), source.nextInt(), source.nextInt()));
                source.endArray();
            }
            source.endArray();
        }
        try (Cursor actual = database.rawQuery("SELECT idTag, name, count, type FROM Tags ORDER BY idTag", null)) {
            assertEquals(expected.size(), actual.getCount());
            for (Map.Entry<Integer, SeedRow> entry : expected.entrySet()) {
                assertTrue(actual.moveToNext());
                assertEquals(entry.getKey().intValue(), actual.getInt(0));
                SeedRow row = entry.getValue();
                assertEquals(row.name, actual.getString(1));
                assertEquals(row.count, actual.getInt(2));
                assertEquals(row.type, actual.getInt(3));
            }
        }
    }

    private static final class SeedRow {
        final String name;
        final int count;
        final int type;

        SeedRow(String name, int count, int type) {
            this.name = name;
            this.count = count;
            this.type = type;
        }
    }
}
