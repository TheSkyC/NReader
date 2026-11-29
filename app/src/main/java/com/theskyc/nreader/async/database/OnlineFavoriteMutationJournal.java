// NReader modifications by TheSkyC (2026); see NOTICE.
package com.theskyc.nreader.async.database;

import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.database.sqlite.SQLiteException;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

/** Durable intents for favorite mutations, independent of the disposable page database. */
public final class OnlineFavoriteMutationJournal implements AutoCloseable {
    private static final String DATABASE_NAME = "online_favorite_mutations.db";
    private static final String TABLE_NAME = "FavoriteMutationIntents";
    private static final int DATABASE_VERSION = 1;
    static final int MAX_IDENTITIES = 200;
    private static final Object LOCK = new Object();

    private final SQLiteDatabase database;
    private final boolean ownsDatabase;

    OnlineFavoriteMutationJournal(SQLiteDatabase database) {
        this(database, false);
    }

    private OnlineFavoriteMutationJournal(SQLiteDatabase database, boolean ownsDatabase) {
        this.database = database;
        this.ownsDatabase = ownsDatabase;
    }

    public static OnlineFavoriteMutationJournal open(Context context) {
        SQLiteDatabase database = context.getApplicationContext().openOrCreateDatabase(
            DATABASE_NAME, Context.MODE_PRIVATE, null, corrupted -> {
                // Keep unreadable intent data for safe failure and diagnosis.
            });
        boolean initialized = false;
        try {
            initializeDatabase(database);
            initialized = true;
            return new OnlineFavoriteMutationJournal(database, true);
        } finally {
            if (!initialized) database.close();
        }
    }

    static void initializeDatabase(SQLiteDatabase database) {
        synchronized (LOCK) {
            int version = database.getVersion();
            if (version == DATABASE_VERSION) return;
            if (version != 0) throw new IllegalStateException("Unsupported favorite mutation journal version");
            if (database.inTransaction()) throw new IllegalStateException("Cannot initialize journal in an outer transaction");
            database.beginTransactionNonExclusive();
            try {
                database.execSQL("CREATE TABLE `" + TABLE_NAME + "` ("
                    + "`identity_hash` TEXT PRIMARY KEY NOT NULL, `token` TEXT NOT NULL)");
                database.setVersion(DATABASE_VERSION);
                database.setTransactionSuccessful();
            } finally {
                database.endTransaction();
            }
        }
    }

    public Intent mark(String identity) {
        String identityHash = hashIdentity(identity);
        String token = UUID.randomUUID().toString();
        synchronized (LOCK) {
            if (database.inTransaction()) throw new IllegalStateException("Cannot mark journal in an outer transaction");
            database.beginTransactionNonExclusive();
            try {
                List<Intent> current = pending();
                boolean existing = false;
                for (Intent intent : current) existing |= intent.identityHash.equals(identityHash);
                if (!existing && current.size() >= MAX_IDENTITIES)
                    throw new IllegalStateException("Favorite mutation journal is full");
                ContentValues values = new ContentValues();
                values.put("identity_hash", identityHash);
                values.put("token", token);
                if (database.insertWithOnConflict(TABLE_NAME, null, values, SQLiteDatabase.CONFLICT_REPLACE) < 0)
                    throw new SQLiteException("Unable to record favorite mutation intent");
                database.setTransactionSuccessful();
            } finally {
                database.endTransaction();
            }
        }
        return new Intent(identityHash, token);
    }

    public List<Intent> pending() {
        synchronized (LOCK) {
            List<Intent> result = new ArrayList<>();
            try (Cursor cursor = database.rawQuery("SELECT identity_hash, token FROM `" + TABLE_NAME + "`", null)) {
                while (cursor.moveToNext()) {
                    String identityHash = cursor.getString(0);
                    String token = cursor.getString(1);
                    if (result.size() >= MAX_IDENTITIES || !isValidHash(identityHash) || !isValidToken(token))
                        throw new InvalidJournalException();
                    result.add(new Intent(identityHash, token));
                }
            }
            return result;
        }
    }

    public boolean clear(Intent intent) {
        synchronized (LOCK) {
            if (database.inTransaction()) throw new IllegalStateException("Cannot clear journal in an outer transaction");
            return database.delete(TABLE_NAME, "identity_hash=? AND token=?",
                new String[]{intent.identityHash, intent.token}) == 1;
        }
    }

    void clearAllForRepair() {
        synchronized (LOCK) {
            if (database.inTransaction()) throw new IllegalStateException("Cannot repair journal in an outer transaction");
            database.beginTransactionNonExclusive();
            try {
                database.delete(TABLE_NAME, null, null);
                database.setTransactionSuccessful();
            } finally {
                database.endTransaction();
            }
        }
    }

    public static final class InvalidJournalException extends IllegalStateException {
        private InvalidJournalException() {
            super("Invalid favorite mutation journal");
        }
    }

    @Override public void close() {
        if (ownsDatabase) database.close();
    }

    private static String hashIdentity(String identity) {
        if (identity == null || identity.isEmpty()) throw new IllegalArgumentException("Missing favorite identity");
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(identity.getBytes(StandardCharsets.UTF_8));
            StringBuilder hash = new StringBuilder(64);
            for (byte value : digest) hash.append(String.format(Locale.ROOT, "%02x", value & 0xff));
            return hash.toString();
        } catch (NoSuchAlgorithmException error) {
            throw new IllegalStateException("SHA-256 unavailable", error);
        }
    }

    private static boolean isValidHash(String value) {
        return value != null && value.matches("[0-9a-f]{64}");
    }

    private static boolean isValidToken(String value) {
        if (value == null) return false;
        try {
            return UUID.fromString(value).toString().equals(value);
        } catch (IllegalArgumentException error) {
            return false;
        }
    }

    public static final class Intent {
        public final String identityHash;
        private final String token;

        private Intent(String identityHash, String token) {
            this.identityHash = identityHash;
            this.token = token;
        }
    }
}
