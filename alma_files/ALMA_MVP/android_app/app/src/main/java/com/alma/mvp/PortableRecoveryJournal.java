package com.alma.mvp;

import android.content.Context;
import android.util.AtomicFile;
import java.io.File;
import java.io.FileOutputStream;
import java.nio.charset.StandardCharsets;
import org.json.JSONObject;

final class PortableRecoveryJournal {

    private static final String PURPOSE =
        "alma-portable-recovery-v1";

    private static final int LIMIT = 8 * 1024 * 1024;

    private PortableRecoveryJournal() {}

    private static AtomicFile file(Context context) {

        return new AtomicFile(new File(
            context.getNoBackupFilesDir(),
            "alma_recovery_pending.enc"));
    }

    static synchronized JSONObject read(
            Context context) throws Exception {

        AtomicFile storage = file(context);
        File base = storage.getBaseFile();

        if (!base.exists() &&
            !new File(base.getPath() + ".bak").exists())
            return null;

        String encrypted = new String(
            storage.readFully(),
            StandardCharsets.UTF_8);

        String content = MemoryCrypto.decrypt(
            encrypted, PURPOSE);

        return PortableHistoryReader.validate(content);
    }

    static synchronized void stage(
            Context context,
            JSONObject backup) throws Exception {

        String content = backup.toString();

        if (content.getBytes(
                StandardCharsets.UTF_8).length > LIMIT)
            throw new IllegalArgumentException(
                "Memoria demasiado grande");

        PortableHistoryReader.validate(content);

        JSONObject previous = read(context);

        if (previous != null) {

            if (!content.equals(previous.toString()))
                throw new IllegalStateException(
                    "Existe otra recuperacion pendiente");

            return;
        }

        String encrypted = MemoryCrypto.encrypt(
            content, PURPOSE);

        if (!content.equals(MemoryCrypto.decrypt(
                encrypted, PURPOSE)))
            throw new IllegalStateException(
                "Verificacion de recuperacion fallida");

        AtomicFile storage = file(context);
        FileOutputStream out = storage.startWrite();

        try {
            out.write(encrypted.getBytes(
                StandardCharsets.UTF_8));

            storage.finishWrite(out);

        } catch (Exception e) {
            storage.failWrite(out);
            throw e;
        }

        JSONObject saved = read(context);

        if (saved == null ||
            !content.equals(saved.toString()))
            throw new IllegalStateException(
                "Recuperacion pendiente inconsistente");
    }

    static synchronized void complete(
            Context context,
            JSONObject backup) throws Exception {

        JSONObject pending = read(context);

        if (pending == null ||
            !pending.toString().equals(backup.toString()))
            throw new IllegalStateException(
                "Registro de recuperacion inconsistente");

        AtomicFile storage = file(context);
        storage.delete();

        if (read(context) != null)
            throw new IllegalStateException(
                "Recuperacion pendiente de cierre");
    }

    static synchronized boolean hasPending(
            Context context) {

        File base = file(context).getBaseFile();

        return base.exists() ||
            new File(base.getPath() + ".bak").exists();
    }
}
