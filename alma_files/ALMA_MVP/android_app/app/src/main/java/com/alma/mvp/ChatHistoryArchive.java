package com.alma.mvp;

import android.content.Context;
import android.database.sqlite.SQLiteDatabase;
import java.io.File;

public final class ChatHistoryArchive {

    private ChatHistoryArchive() {}

    public static synchronized void append(
            Context context, String initial, String entry) {

        File file = new File(
            context.getNoBackupFilesDir(),
            "alma_history_archive.db");

        SQLiteDatabase db =
            SQLiteDatabase.openOrCreateDatabase(file, null);

        try {
            db.beginTransaction();
            try {
                db.execSQL("CREATE TABLE IF NOT EXISTS history (id INTEGER PRIMARY KEY AUTOINCREMENT, kind TEXT NOT NULL, content TEXT NOT NULL, created_at INTEGER NOT NULL)");

                db.execSQL("INSERT INTO history (kind, content, created_at) SELECT 'initial', ?, ? WHERE NOT EXISTS (SELECT 1 FROM history WHERE kind='initial')",
                    new Object[]{initial == null ? "" : initial,
                    System.currentTimeMillis()});

                if (entry != null && !entry.trim().isEmpty()) {
                    db.execSQL("INSERT INTO history (kind, content, created_at) VALUES ('message', ?, ?)",
                        new Object[]{entry,
                        System.currentTimeMillis()});
                }

                db.setTransactionSuccessful();
            } finally {
                db.endTransaction();
            }

            try {
                if (entry == null) {
                    ArchiveMigration.stage(db);
                } else {
                    ArchiveMigration.syncNew(db);
                }
            } catch (Exception e) {
                android.util.Log.e(
                    "ALMA-Memory",
                    "Encrypted archive backup failed");
            }

        } finally {
            db.close();
        }
    }
}
