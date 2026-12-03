package com.alma.mvp;

import android.content.Context;
import android.net.Uri;
import java.io.InputStream;
import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import org.json.JSONObject;
import org.json.JSONArray;

final class PortableHistoryReader {

    private static final int FILE_LIMIT = 12 * 1024 * 1024;
    private static final int MEMORY_LIMIT = 8 * 1024 * 1024;

    private PortableHistoryReader() {}

    static JSONObject read(Context context,
            Uri uri, char[] password) throws Exception {

        ByteArrayOutputStream bytes =
            new ByteArrayOutputStream();

        try (InputStream in = context
                .getContentResolver().openInputStream(uri)) {

            if (in == null)
                throw new IllegalStateException(
                    "Archivo no disponible");

            byte[] buffer = new byte[8192];
            int n;

            while ((n = in.read(buffer)) != -1) {

                if (bytes.size() + n > FILE_LIMIT)
                    throw new IllegalArgumentException(
                        "Respaldo demasiado grande");

                bytes.write(buffer, 0, n);
            }
        }

        String encrypted = new String(
            bytes.toByteArray(),
            StandardCharsets.UTF_8);

        String content = PortableHistoryCrypto.decrypt(
            encrypted, password);

        if (content.getBytes(
                StandardCharsets.UTF_8).length > MEMORY_LIMIT)
            throw new IllegalArgumentException(
                "Memoria demasiado grande");

        return validate(content);
    }

    static JSONObject validate(String content)
            throws Exception {

        JSONObject data = new JSONObject(content);

        if (!"ALMA_MEMORY_V1".equals(
                data.getString("format")))
            throw new IllegalArgumentException(
                "Formato de memoria incompatible");

        for (String key : new String[]{
                "history", "previous_backup", "session_id"}) {

            if (!(data.get(key) instanceof String))
                throw new IllegalArgumentException(
                    "Contenido de memoria invalido");
        }

        if (!(data.get("archive_pending") instanceof Boolean))
            throw new IllegalArgumentException(
                "Estado de memoria invalido");

        JSONArray records = data.getJSONArray("archive");

        if (data.getInt("archive_count") != records.length())
            throw new IllegalArgumentException(
                "Archivo historico incompleto");

        long previous = 0;

        for (int i = 0; i < records.length(); i++) {

            JSONObject row = records.getJSONObject(i);

            long id = row.getLong("id");
            long date = row.getLong("created_at");
            String kind = row.getString("kind");

            if (id <= previous || date < 0)
                throw new IllegalArgumentException(
                    "Registro historico invalido");

            if (!"initial".equals(kind) &&
                !"message".equals(kind))
                throw new IllegalArgumentException(
                    "Tipo de registro incompatible");

            if (!(row.get("content") instanceof String))
                throw new IllegalArgumentException(
                    "Recuerdo invalido");

            previous = id;
        }

        return data;
    }
}
