package com.alma.mvp;

import android.content.Context;
import android.content.SharedPreferences;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import java.io.File;
import org.json.JSONObject;
import org.json.JSONArray;

final class PortableHistoryRestore {

    private PortableHistoryRestore() {}

    static void restore(Context context,
            JSONObject backup) throws Exception {

        PortableHistoryReader.validate(backup.toString());

        synchronized (ChatHistoryArchive.class) {

            SharedPreferences prefs =
                context.getSharedPreferences(
                    "alma_chat", Context.MODE_PRIVATE);

            JSONObject journal =
                PortableRecoveryJournal.read(context);

            boolean retry = journal != null &&
                journal.toString().equals(backup.toString());

            if (journal != null && !retry)
                throw new IllegalStateException(
                    "Existe otra recuperacion pendiente");

            boolean emptyPrefs =
                prefs.getString("history", "").isEmpty() &&
                prefs.getString(
                    "history_pre_0816_diag_backup", "").isEmpty() &&
                !prefs.getBoolean("archive_pending", false);

            boolean restoredPrefs =
                prefs.getString("history", "").equals(
                    backup.getString("history")) &&
                prefs.getString(
                    "history_pre_0816_diag_backup", "").equals(
                    backup.getString("previous_backup")) &&
                prefs.getBoolean("archive_pending", false) ==
                    backup.getBoolean("archive_pending");

            if (!emptyPrefs && !(retry && restoredPrefs))
                throw new IllegalStateException(
                    "La instalacion ya contiene recuerdos");

            for (String key : new String[]{
                    "history", "history_pre_0816_diag_backup"}) {

                String target = key + "_encrypted_v1";

                if (!prefs.contains(target)) continue;

                String saved = MemoryCrypto.decrypt(
                    prefs.getString(target, ""),
                    "alma_chat:" + key);

                if (!saved.isEmpty() &&
                    !(retry && restoredPrefs &&
                        saved.equals(prefs.getString(key, "")))) {

                    throw new IllegalStateException(
                        "Existen recuerdos cifrados");
                }
            }

            File file = new File(
                context.getNoBackupFilesDir(),
                "alma_history_archive.db");

            JSONArray records = backup.getJSONArray("archive");

            try (SQLiteDatabase db =
                    SQLiteDatabase.openOrCreateDatabase(file, null)) {

                db.beginTransaction();

                try {

                    db.execSQL(
                        "CREATE TABLE IF NOT EXISTS history (" +
                        "id INTEGER PRIMARY KEY AUTOINCREMENT, " +
                        "kind TEXT NOT NULL, content TEXT NOT NULL, " +
                        "created_at INTEGER NOT NULL)");

                    boolean empty = true;

                    try (Cursor c = db.rawQuery(
                            "SELECT kind, content FROM history", null)) {

                        if (c.moveToFirst()) {
                            empty = "initial".equals(c.getString(0))
                                && c.getString(1).isEmpty()
                                && !c.moveToNext();
                        }
                    }

                    JSONObject pending =
                        PortableRecoveryJournal.read(context);

                    boolean alreadyRestored =
                        pending != null &&
                        pending.toString().equals(backup.toString()) &&
                        matches(db, records);

                    if (!emptyPrefs && !alreadyRestored)
                        throw new IllegalStateException(
                            "Recuperacion previa inconsistente");

                    if (!empty && !alreadyRestored)
                        throw new IllegalStateException(
                            "El archivo ya contiene recuerdos");

                    PortableRecoveryJournal.stage(context, backup);

                    ArchiveMigration.stage(db);

                    if (!alreadyRestored) {

                        db.delete("history_encrypted_v1", null, null);
                        db.delete("history", null, null);

                        for (int i = 0; i < records.length(); i++) {

                            JSONObject row =
                                records.getJSONObject(i);

                            db.execSQL(
                                "INSERT INTO history " +
                                "(id, kind, content, created_at) " +
                                "VALUES (?, ?, ?, ?)",
                                new Object[]{
                                    row.getLong("id"),
                                    row.getString("kind"),
                                    row.getString("content"),
                                    row.getLong("created_at")
                                });
                        }
                    }

                    ArchiveMigration.stage(db);

                    if (!matches(db, records))
                        throw new IllegalStateException(
                            "Recuperacion historica inconsistente");

                    db.setTransactionSuccessful();

                } finally {
                    db.endTransaction();
                }
            }

            if (!prefs.edit()
                    .putString("history",
                        backup.getString("history"))
                    .putString("history_pre_0816_diag_backup",
                        backup.getString("previous_backup"))
                    .putBoolean("archive_pending",
                        backup.getBoolean("archive_pending"))
                    .commit()) {

                throw new IllegalStateException(
                    "No se pudo guardar el historial");
            }

            HistoryMigration.mirrorLatest(prefs);

            PortableRecoveryJournal.complete(
                context, backup);

        }
    }

    private static boolean matches(SQLiteDatabase db,
            JSONArray records) throws Exception {

        try (Cursor c = db.rawQuery(
                "SELECT id, kind, content, created_at " +
                "FROM history ORDER BY id", null)) {

            int i = 0;

            while (c.moveToNext()) {

                if (i >= records.length()) return false;

                JSONObject row = records.getJSONObject(i++);

                if (c.getLong(0) != row.getLong("id") ||
                    !c.getString(1).equals(row.getString("kind")) ||
                    !c.getString(2).equals(row.getString("content")) ||
                    c.getLong(3) != row.getLong("created_at")) {

                    return false;
                }
            }

            return i == records.length();
        }
    }
}
