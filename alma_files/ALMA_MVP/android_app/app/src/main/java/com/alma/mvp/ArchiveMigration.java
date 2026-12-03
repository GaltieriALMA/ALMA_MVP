package com.alma.mvp;

import android.database.Cursor;
import android.database.DatabaseUtils;
import android.database.sqlite.SQLiteDatabase;
import android.content.ContentValues;

public final class ArchiveMigration {

    private ArchiveMigration() {}

    public static synchronized void stage(
            SQLiteDatabase db) throws Exception {

        synchronizeArchive(db, true);
    }

    public static synchronized void syncNew(
            SQLiteDatabase db) throws Exception {

        synchronizeArchive(db, false);
    }

    private static void synchronizeArchive(
            SQLiteDatabase db,
            boolean verifyAll) throws Exception {

        db.beginTransaction();

        try {
            db.execSQL(
                "CREATE TABLE IF NOT EXISTS history_encrypted_v1 (" +
                "id INTEGER PRIMARY KEY, " +
                "kind TEXT NOT NULL, " +
                "content TEXT NOT NULL, " +
                "created_at INTEGER NOT NULL)"
            );

            try (Cursor c = db.rawQuery(
                    "SELECT id, kind, content, created_at " +
                    "FROM history " +
                    (verifyAll ? "" :
                        "WHERE NOT EXISTS (" +
                        "SELECT 1 FROM history_encrypted_v1 e " +
                        "WHERE e.id=history.id) ") +
                    "ORDER BY id", null)) {

                while (c.moveToNext()) {

                    long id = c.getLong(0);
                    String kind = c.getString(1);
                    String original = c.getString(2);
                    long date = c.getLong(3);

                    String purpose =
                        "archive:" + id + ":" + kind + ":" + date;

                    try (Cursor saved = db.rawQuery(
                            "SELECT kind, content, created_at " +
                            "FROM history_encrypted_v1 WHERE id=?",
                            new String[]{Long.toString(id)})) {

                        if (saved.moveToFirst()) {
                            if (!kind.equals(saved.getString(0))
                                || date != saved.getLong(2)
                                || !original.equals(
                                    MemoryCrypto.decrypt(
                                        saved.getString(1), purpose))) {

                                throw new IllegalStateException(
                                    "Recuerdo cifrado no coincide");
                            }

                            continue;
                        }
                    }

                    String encrypted =
                        MemoryCrypto.encrypt(original, purpose);

                    if (!original.equals(
                            MemoryCrypto.decrypt(encrypted, purpose))) {

                        throw new IllegalStateException(
                            "Error de recuperacion historica");
                    }

                    ContentValues values = new ContentValues();
                    values.put("id", id);
                    values.put("kind", kind);
                    values.put("content", encrypted);
                    values.put("created_at", date);

                    db.insertOrThrow(
                        "history_encrypted_v1", null, values);
                }
            }

            long originals = DatabaseUtils.longForQuery(
                db, "SELECT COUNT(*) FROM history", null);

            long copies = DatabaseUtils.longForQuery(
                db, "SELECT COUNT(*) FROM history_encrypted_v1", null);

            if (originals != copies) {
                throw new IllegalStateException(
                    "Cantidad de recuerdos no coincide");
            }

            db.setTransactionSuccessful();

        } finally {
            db.endTransaction();
        }
    }
}
