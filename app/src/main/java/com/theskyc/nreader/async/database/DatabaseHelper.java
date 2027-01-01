// Modified for NReader by TheSkyC (2026); see NOTICE.
package com.theskyc.nreader.async.database;

import android.annotation.SuppressLint;
import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.database.sqlite.SQLiteException;
import android.database.sqlite.SQLiteOpenHelper;
import android.graphics.Color;

import com.theskyc.nreader.R;
import com.theskyc.nreader.api.components.Gallery;
import com.theskyc.nreader.api.components.Tag;
import com.theskyc.nreader.api.enums.SpecialTagIds;
import com.theskyc.nreader.api.enums.TagStatus;
import com.theskyc.nreader.api.enums.TagType;
import com.theskyc.nreader.components.status.StatusManager;
import com.theskyc.nreader.settings.Database;

import org.json.JSONException;

import java.io.IOException;
import java.util.Date;
import java.util.List;

public class DatabaseHelper extends SQLiteOpenHelper {
    static final String DATABASE_NAME = "Entries.db";
    static final int DATABASE_VERSION = 44;
    private final Context context;

    public DatabaseHelper(Context context1) {
        super(context1, DATABASE_NAME, null, DATABASE_VERSION);
        this.context = context1;
    }

    @Override
    public void onCreate(SQLiteDatabase db) {
        createAllTables(db);
        Database.setDatabase(db);
        insertLanguageTags();
        insertCategoryTags();
        insertDefaultStatus();
        //Queries.DebugDatabase.dumpDatabase(db);
    }

    private void createAllTables(SQLiteDatabase db) {
        db.execSQL(Queries.GalleryTable.CREATE_TABLE);
        Queries.TagTable.createTables(db);
        db.execSQL(TagCatalog.CREATE_STATE);
        TagTranslationCatalog.createTables(db);
        db.execSQL(Queries.GalleryBridgeTable.CREATE_TABLE);
        db.execSQL(Queries.BookmarkTable.CREATE_TABLE);
        db.execSQL(SearchPlanStore.CREATE_TABLE);
        db.execSQL(SearchHistoryStore.CREATE_TABLE);
        db.execSQL(TagViewStore.CREATE_TABLE);
        db.execSQL(Queries.DownloadTable.CREATE_TABLE);
        db.execSQL(DownloadTaskStore.CREATE_TABLE);
        db.execSQL(DownloadTaskStore.CREATE_CANCELED_ARCHIVES);
        db.execSQL(Queries.HistoryTable.CREATE_TABLE);
        db.execSQL(Queries.FavoriteTable.CREATE_TABLE);
        db.execSQL(Queries.ResumeTable.CREATE_TABLE);
        db.execSQL(Queries.ReaderBookmarkTable.CREATE_TABLE);
        db.execSQL(Queries.ReadingProgressTable.CREATE_TABLE);
        db.execSQL(Queries.StatusTable.CREATE_TABLE);
        db.execSQL(Queries.StatusMangaTable.CREATE_TABLE);

    }

    private void insertCategoryTags() {
        Tag[] types = {
            new Tag("doujinshi", 0, 33172, TagType.CATEGORY, TagStatus.DEFAULT),
            new Tag("manga", 0, 33173, TagType.CATEGORY, TagStatus.DEFAULT),
            new Tag("misc", 0, 97152, TagType.CATEGORY, TagStatus.DEFAULT),
            new Tag("western", 0, 34125, TagType.CATEGORY, TagStatus.DEFAULT),
            new Tag("non-h", 0, 34065, TagType.CATEGORY, TagStatus.DEFAULT),
            new Tag("artistcg", 0, 36320, TagType.CATEGORY, TagStatus.DEFAULT),
        };
        for (Tag t : types) Queries.TagTable.insert(t);
    }

    private void insertLanguageTags() {
        Tag[] languages = {
            new Tag("english", 0, SpecialTagIds.LANGUAGE_ENGLISH, TagType.LANGUAGE, TagStatus.DEFAULT),
            new Tag("japanese", 0, SpecialTagIds.LANGUAGE_JAPANESE, TagType.LANGUAGE, TagStatus.DEFAULT),
            new Tag("chinese", 0, SpecialTagIds.LANGUAGE_CHINESE, TagType.LANGUAGE, TagStatus.DEFAULT),
        };
        for (Tag t : languages) Queries.TagTable.insert(t);
    }

    @Override
    public void onUpgrade(SQLiteDatabase db, int oldVersion, int newVersion) {
        Queries.setDb(db);
        if (oldVersion <= 20) upgradeTagStorage(db);
        if (oldVersion <= 21) db.execSQL(Queries.TagTable.CREATE_SUGGESTION_INDEX);
        if (oldVersion <= 22) TagTranslationCatalog.createTables(db);
        if (oldVersion == 23 && newVersion < 29) TagTranslationCatalog.upgradeSearchKeys(db);
        if (oldVersion <= 24) TagTranslationCatalog.createGenerationTable(db);
        if (oldVersion >= 23 && oldVersion <= 25) TagTranslationCatalog.upgradeAliasOrder(db);
        if (oldVersion >= 23 && oldVersion <= 26) TagTranslationCatalog.upgradeAliasIdentity(db);
        if (oldVersion <= 27 && newVersion == 28) TagTranslationCatalog.rebuildUnicodeKeys(db);
        if (oldVersion < 29 && newVersion >= 29) {
            TagTranslationCatalog.createKeyRebuildState(db);
            if (oldVersion >= 23 && oldVersion <= 27) TagTranslationCatalog.scheduleKeyRebuild(db);
        }
        if (oldVersion < 30) db.execSQL(TagViewStore.CREATE_TABLE);
        if (oldVersion == 2) insertLanguageTags();
        if (oldVersion <= 3) insertCategoryTags();
        if (oldVersion <= 4) db.execSQL(Queries.BookmarkTable.CREATE_TABLE);
        if (oldVersion <= 5) updateGalleryWithSizes(db);
        if (oldVersion <= 6) db.execSQL(Queries.DownloadTable.CREATE_TABLE);
        if (oldVersion <= 7) db.execSQL(Queries.HistoryTable.CREATE_TABLE);
        else if (oldVersion < 31 && newVersion >= 31 && !hasColumn(db, Queries.HistoryTable.TABLE_NAME, Queries.HistoryTable.TAGS))
            db.execSQL("ALTER TABLE History ADD COLUMN tags TEXT");
        if (oldVersion < 41 && newVersion >= 41
            && !hasColumn(db, Queries.HistoryTable.TABLE_NAME, Queries.HistoryTable.PAGE_COUNT)) {
            db.execSQL("ALTER TABLE History ADD COLUMN " + Queries.HistoryTable.PAGE_COUNT_DEFINITION);
        }
        if (oldVersion <= 8) insertFavorite(context, db);
        if (oldVersion <= 9) addRangeColumn(db);
        if (oldVersion <= 10) db.execSQL(Queries.ResumeTable.CREATE_TABLE);
        if (oldVersion <= 11) updateFavoriteTable(db);
        if (oldVersion <= 12) addStatusTables(db);
        if (oldVersion <= 13) db.execSQL(Queries.ReadingProgressTable.CREATE_TABLE);
        if (oldVersion <= 14) {
            db.execSQL(DownloadTaskStore.CREATE_TABLE);
            DownloadTaskStore.migrateLegacy(db);
        }
        if (oldVersion <= 15) DownloadTaskStore.addRepairColumns(db);
        if (oldVersion < 32 && newVersion >= 32) DownloadTaskStore.addRetryClockColumns(db);
        if (oldVersion < 33 && newVersion >= 33) DownloadTaskStore.addAttemptColumn(db);
        if (oldVersion < 34 && newVersion >= 34) DownloadTaskStore.addTaskIdentityColumn(db);
        if (oldVersion < 35 && newVersion >= 35) DownloadTaskStore.addArchiveAttemptColumns(db);
        if (oldVersion < 36 && newVersion >= 36) DownloadTaskStore.addArchiveBindingColumn(db);
        if (oldVersion < 37 && newVersion >= 37) DownloadTaskStore.addArchiveDownloadColumns(db);
        if (oldVersion < 38 && newVersion >= 38) DownloadTaskStore.addArchiveRateLimitRetryColumn(db);
        if (oldVersion < 39 && newVersion >= 39) DownloadTaskStore.addArchiveCancellation(db);
        if (oldVersion < 40 && newVersion >= 40) db.execSQL(SearchHistoryStore.CREATE_TABLE);
        if (oldVersion <= 16) db.execSQL(SearchPlanStore.CREATE_TABLE);
        else if (oldVersion < 42 && newVersion >= 42
            && !hasColumn(db, SearchPlanStore.TABLE_NAME, SearchPlanStore.STRUCTURED_SEARCH)) {
            db.execSQL("ALTER TABLE " + SearchPlanStore.TABLE_NAME
                + " ADD COLUMN " + SearchPlanStore.STRUCTURED_SEARCH + " TEXT");
        }
        if (oldVersion <= 17) db.execSQL(Queries.ReaderBookmarkTable.CREATE_TABLE);
        if (oldVersion <= 19) TagCatalog.upgradeState(db);
        if (oldVersion < 43 && newVersion >= 43
            && !hasColumn(db, Queries.GalleryTable.TABLE_NAME, Queries.GalleryTable.DETAIL_TAG_IDS)) {
            db.execSQL("ALTER TABLE " + Queries.GalleryTable.TABLE_NAME
                + " ADD COLUMN " + Queries.GalleryTable.DETAIL_TAG_IDS + " TEXT");
        }
        if (oldVersion < 44 && newVersion >= 44) {
            if (!hasColumn(db, Queries.TagTable.RULES_TABLE, "blockingAction")) {
                db.execSQL("ALTER TABLE TagRules ADD COLUMN " + BlockingRules.ACTION_COLUMN);
            }
            BlockingRules.createTables(db);
        }

    }

    private void upgradeTagStorage(SQLiteDatabase db) {
        Queries.TagTable.createTables(db);
        if (!hasColumn(db, Queries.TagTable.TABLE_NAME, "status")) return;

        db.execSQL("INSERT INTO TagRules (idTag, name, type, status)"
            + " SELECT idTag, name, type, status FROM Tags"
            + " WHERE idTag > 0 AND type BETWEEN 1 AND 7 AND status IN (1, 2)");
        db.execSQL("CREATE TEMP TABLE OldTagMetadata AS SELECT idTag, name, type, count FROM Tags");
        // The old Android SQLite versions cannot drop columns from the referenced table.
        // Preserve both the table name and every gallery tag reference.
        db.execSQL(Queries.TagTable.DROP_TABLE);
        db.execSQL(Queries.TagTable.CREATE_TABLE);
        db.execSQL("INSERT INTO Tags (idTag, name, type, count)"
            + " SELECT idTag, name, type, count FROM temp.OldTagMetadata");
        db.execSQL("DROP TABLE temp.OldTagMetadata");
    }

    private void addStatusTables(SQLiteDatabase db) {
        db.execSQL(Queries.StatusTable.CREATE_TABLE);
        db.execSQL(Queries.StatusMangaTable.CREATE_TABLE);
        insertDefaultStatus();
    }

    private void insertDefaultStatus() {
        StatusManager.add(context.getString(R.string.default_status_1), Color.BLUE);
        StatusManager.add(context.getString(R.string.default_status_2), Color.GREEN);
        StatusManager.add(context.getString(R.string.default_status_3), Color.YELLOW);
        StatusManager.add(context.getString(R.string.default_status_4), Color.RED);
        StatusManager.add(context.getString(R.string.default_status_5), Color.GRAY);
        StatusManager.add(StatusManager.DEFAULT_STATUS, Color.BLACK);
    }

    private void updateFavoriteTable(SQLiteDatabase db) {
        if (!hasColumn(db, Queries.FavoriteTable.TABLE_NAME, "time"))
            db.execSQL("ALTER TABLE Favorite ADD COLUMN `time` INT NOT NULL DEFAULT " + new Date().getTime());
    }

    private void addRangeColumn(SQLiteDatabase db) {
        if (!hasColumn(db, Queries.DownloadTable.TABLE_NAME, "range_start"))
            db.execSQL("ALTER TABLE Downloads ADD COLUMN `range_start` INT NOT NULL DEFAULT -1");
        if (!hasColumn(db, Queries.DownloadTable.TABLE_NAME, "range_end"))
            db.execSQL("ALTER TABLE Downloads ADD COLUMN `range_end` INT NOT NULL DEFAULT -1");
    }

    private boolean hasColumn(SQLiteDatabase db, String table, String column) {
        try (Cursor cursor = db.rawQuery("PRAGMA table_info(`" + table + "`)", null)) {
            int nameIndex = cursor.getColumnIndexOrThrow("name");
            while (cursor.moveToNext()) {
                if (column.equals(cursor.getString(nameIndex))) return true;
            }
        }
        return false;
    }

    /**
     * Add all item which are favorite into the favorite table
     */
    @SuppressLint("Range")
    private int[] getAllFavoriteIndex() {
        //noinspection deprecation
        try (Cursor c = Queries.GalleryTable.getAllFavoriteCursorDeprecated()) {
            int[] favorites = new int[c.getCount()];
            int i = 0;
            if (c.moveToFirst()) {
                do {
                    favorites[i++] = c.getInt(c.getColumnIndex(Queries.GalleryTable.IDGALLERY));
                } while (c.moveToNext());
            }
            return favorites;
        }
    }

    /**
     * Create favorite table
     * Get all id of favorite gallery
     * save all galleries
     * delete and recreate table without favorite column
     * insert all galleries again
     * populate favorite
     */
    private void insertFavorite(Context context, SQLiteDatabase db) {
        Queries.setDb(db);
        db.execSQL(Queries.FavoriteTable.CREATE_TABLE);
        int[] favorites = getAllFavoriteIndex();
        List<Gallery> allGalleries = Queries.GalleryTable.getAllGalleries(context);
        db.execSQL(Queries.GalleryTable.DROP_TABLE);
        db.execSQL(Queries.GalleryTable.CREATE_TABLE);
        for (Gallery g : allGalleries) Queries.GalleryTable.insert(g);
        for (int i : favorites) Queries.FavoriteTable.insert(i);
    }

    /**
     * Add the columns which contains the sizes of the images
     */
    private void updateGalleryWithSizes(SQLiteDatabase db) {
        db.execSQL("ALTER TABLE Gallery ADD COLUMN `maxW` INT NOT NULL DEFAULT 0");
        db.execSQL("ALTER TABLE Gallery ADD COLUMN `maxH` INT NOT NULL DEFAULT 0");
        db.execSQL("ALTER TABLE Gallery ADD COLUMN `minW` INT NOT NULL DEFAULT 0");
        db.execSQL("ALTER TABLE Gallery ADD COLUMN `minH` INT NOT NULL DEFAULT 0");
    }

    @Override
    public void onDowngrade(SQLiteDatabase db, int oldVersion, int newVersion) {
        throw new SQLiteException("Database downgrade from " + oldVersion + " to " + newVersion + " is not supported");
    }

    @Override
    public void onOpen(SQLiteDatabase db) {
        super.onOpen(db);
        Database.setDatabase(db);
        Queries.GalleryTable.clearGalleries();
    }
}
