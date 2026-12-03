package com.alma.mvp;

import android.content.Context;
import android.content.SharedPreferences;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import java.io.File;
import org.json.JSONObject;
import org.json.JSONArray;

final class PortableHistorySnapshot {

    private PortableHistorySnapshot() {}

    static String capture(Context context)
            throws Exception {

        synchronized (ChatHistoryArchive.class) {

            SharedPreferences prefs =
                context.getSharedPreferences(
                    "alma_chat", Context.MODE_PRIVATE);

            JSONObject backup = new JSONObject();

            backup.put("format", "ALMA_MEMORY_V1");
            backup.put("created_at", System.currentTimeMillis());
            backup.put("session_id",
                prefs.getString("session_id", ""));

            backup.put("history",
                prefs.getString("history", ""));

            backup.put("previous_backup",
                prefs.getString("history_pre_0816_diag_backup", ""));

            backup.put("archive_pending",
                prefs.getBoolean("archive_pending", false));

            JSONArray records = new JSONArray();

            File file = new File(
                context.getNoBackupFilesDir(),
                "alma_history_archive.db");

            if (file.exists()) {

                try (SQLiteDatabase db =
                        SQLiteDatabase.openDatabase(
                            file.getAbsolutePath(), null,
                            SQLiteDatabase.OPEN_READONLY);

                     Cursor c = db.rawQuery(
                        "SELECT id, kind, content, created_at " +
                        "FROM history ORDER BY id", null)) {

                    while (c.moveToNext()) {
                        JSONObject record = new JSONObject();

                        record.put("id", c.getLong(0));
                        record.put("kind", c.getString(1));
                        record.put("content", c.getString(2));
                        record.put("created_at", c.getLong(3));

                        records.put(record);
                    }
                }
            }

            backup.put("archive", records);
            backup.put("archive_count", records.length());

            return backup.toString();
        }
    }
}
