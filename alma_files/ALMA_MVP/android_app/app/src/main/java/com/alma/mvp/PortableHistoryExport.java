package com.alma.mvp;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.net.Uri;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.Toast;
import android.text.InputType;
import android.view.WindowManager;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;

final class PortableHistoryExport {

    static final int REQUEST = 19461;
    private static final int LIMIT = 8 * 1024 * 1024;

    static void start(Activity activity) {

        Intent intent = new Intent(
            Intent.ACTION_CREATE_DOCUMENT);

        intent.addCategory(Intent.CATEGORY_OPENABLE);
        intent.setType("application/octet-stream");
        intent.putExtra(Intent.EXTRA_TITLE,
            "ALMA_MEMORIA_" + System.currentTimeMillis() + ".alma");

        activity.startActivityForResult(intent, REQUEST);
    }

    static void password(Activity activity, Uri uri) {

        LinearLayout layout = new LinearLayout(activity);
        layout.setOrientation(LinearLayout.VERTICAL);
        layout.setPadding(32, 16, 32, 16);

        EditText first = new EditText(activity);
        EditText second = new EditText(activity);

        int type = InputType.TYPE_CLASS_TEXT |
            InputType.TYPE_TEXT_VARIATION_PASSWORD;

        first.setInputType(type);
        second.setInputType(type);

        first.setHint("Clave de recuperacion");
        second.setHint("Repetir clave");

        first.setSaveEnabled(false);
        second.setSaveEnabled(false);

        layout.addView(first);
        layout.addView(second);

        AlertDialog dialog = new AlertDialog.Builder(activity)
            .setTitle("Respaldar memoria")
            .setMessage("Usa una clave de al menos 12 caracteres. Guardala en un lugar seguro.")
            .setView(layout)
            .setNegativeButton("Cancelar", null)
            .setPositiveButton("Guardar", null)
            .create();

        dialog.setOnShowListener(v -> {

            dialog.getWindow().addFlags(
                WindowManager.LayoutParams.FLAG_SECURE);

            dialog.getButton(AlertDialog.BUTTON_POSITIVE)
                .setOnClickListener(button -> {

                    char[] a = new char[first.length()];
                    char[] b = new char[second.length()];

                    first.getText().getChars(0, a.length, a, 0);
                    second.getText().getChars(0, b.length, b, 0);

                    boolean valid = a.length >= 12 &&
                        Arrays.equals(a, b);

                    Arrays.fill(b, (char)0);

                    if (!valid) {
                        Arrays.fill(a, (char)0);
                        second.setError("Las claves deben coincidir");
                        return;
                    }

                    first.getText().clear();
                    second.getText().clear();

                    dialog.dismiss();

                    new Thread(() -> save(
                        activity, uri, a)).start();
                });
        });

        dialog.setOnDismissListener(v -> {
            first.getText().clear();
            second.getText().clear();
        });

        dialog.show();
    }

    private static void save(Activity activity,
            Uri uri, char[] password) {

        String result;

        try {
            String snapshot =
                ChatHistoryStore.portableSnapshot(activity);

            if (snapshot.getBytes(
                    StandardCharsets.UTF_8).length > LIMIT) {

                throw new IllegalStateException(
                    "Memoria supera limite de respaldo");
            }

            String encrypted =
                PortableHistoryCrypto.encrypt(snapshot, password);

            if (!snapshot.equals(
                PortableHistoryCrypto.decrypt(encrypted, password))) {

                throw new IllegalStateException(
                    "Verificacion criptografica fallida");
            }

            byte[] bytes =
                encrypted.getBytes(StandardCharsets.UTF_8);

            try (OutputStream out =
                    activity.getContentResolver()
                        .openOutputStream(uri, "wt")) {

                if (out == null)
                    throw new IllegalStateException();

                out.write(bytes);
                out.flush();
            }

            try (InputStream in =
                    activity.getContentResolver()
                        .openInputStream(uri)) {

                if (in == null)
                    throw new IllegalStateException();

                byte[] buffer = new byte[8192];
                int offset = 0;
                int n;

                while ((n = in.read(buffer)) != -1) {

                    for (int i = 0; i < n; i++) {

                        if (offset >= bytes.length ||
                            bytes[offset++] != buffer[i]) {

                            throw new IllegalStateException(
                                "Respaldo inconsistente");
                        }
                    }
                }

                if (offset != bytes.length)
                    throw new IllegalStateException();
            }

            result = "Memoria cifrada guardada y verificada";

        } catch (Exception e) {
            result = "No se pudo verificar el respaldo. No se borraron recuerdos.";
        } finally {
            Arrays.fill(password, (char)0);
        }

        final String message = result;

        activity.runOnUiThread(() ->
            Toast.makeText(activity, message,
                Toast.LENGTH_LONG).show());
    }
}
