package com.alma.mvp;

import android.content.Context;
import android.content.SharedPreferences;

public final class HistoryMigration {

    private HistoryMigration() {}

    private static final String[] KEYS = {
        "history",
        "history_pre_0816_diag_backup"
    };

    public static synchronized void stage(
            Context context) throws Exception {

        SharedPreferences prefs =
            context.getSharedPreferences(
                "alma_chat", Context.MODE_PRIVATE);

        stage(prefs, MemoryCrypto::encrypt,
            MemoryCrypto::decrypt);
    }

    interface Transform {
        String apply(String text, String purpose)
            throws Exception;
    }

    static synchronized void stage(
            SharedPreferences prefs,
            Transform encrypt,
            Transform decrypt) throws Exception {

        SharedPreferences.Editor edit = prefs.edit();

        for (String key : KEYS) {

            if (!prefs.contains(key)) continue;

            String original = prefs.getString(key, "");
            String target = key + "_encrypted_v1";
            String purpose = "alma_chat:" + key;

            if (prefs.contains(target)) {
                String previous = prefs.getString(target, "");

                if (!original.equals(
                    decrypt.apply(previous, purpose))) {

                    throw new IllegalStateException(
                        "Copia cifrada no coincide");
                }

                continue;
            }

            String encrypted =
                encrypt.apply(original, purpose);

            String recovered =
                decrypt.apply(encrypted, purpose);

            if (!original.equals(recovered)) {
                throw new IllegalStateException(
                    "Verificacion de memoria fallida");
            }

            edit.putString(target, encrypted);
        }

        if (!edit.commit()) {
            throw new IllegalStateException(
                "No se pudo guardar la copia cifrada");
        }

        for (String key : KEYS) {
            if (!prefs.contains(key)) continue;

            String original = prefs.getString(key, "");
            String encrypted = prefs.getString(
                key + "_encrypted_v1", "");

            if (!original.equals(decrypt.apply(
                    encrypted, "alma_chat:" + key))) {

                throw new IllegalStateException(
                    "Verificacion final fallida");
            }
        }
    }

    static synchronized void mirrorLatest(
            SharedPreferences prefs) throws Exception {

        SharedPreferences.Editor edit = prefs.edit();
        boolean changed = false;

        for (String key : KEYS) {

            if (!prefs.contains(key)) continue;

            String original = prefs.getString(key, "");
            String target = key + "_encrypted_v1";
            String purpose = "alma_chat:" + key;

            if (prefs.contains(target)) {
                String previous = MemoryCrypto.decrypt(
                    prefs.getString(target, ""), purpose);

                if (original.equals(previous)) continue;
            }

            String encrypted =
                MemoryCrypto.encrypt(original, purpose);

            if (!original.equals(
                    MemoryCrypto.decrypt(encrypted, purpose))) {

                throw new IllegalStateException(
                    "Verificacion de memoria fallida");
            }

            edit.putString(target, encrypted);
            changed = true;
        }

        if (changed && !edit.commit()) {
            throw new IllegalStateException(
                "Copia cifrada no guardada");
        }

        for (String key : KEYS) {
            if (!prefs.contains(key)) continue;

            if (!prefs.getString(key, "").equals(
                    MemoryCrypto.decrypt(
                        prefs.getString(
                            key + "_encrypted_v1", ""),
                        "alma_chat:" + key))) {

                throw new IllegalStateException(
                    "Copia cifrada inconsistente");
            }
        }
    }
}
