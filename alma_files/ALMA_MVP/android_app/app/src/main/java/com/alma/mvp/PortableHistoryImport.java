package com.alma.mvp;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.net.Uri;
import android.widget.EditText;
import android.text.InputType;
import android.view.WindowManager;
import java.util.Arrays;
import org.json.JSONObject;

final class PortableHistoryImport {

    static final int REQUEST = 19462;

    static void start(Activity activity) {

        Intent intent = new Intent(
            Intent.ACTION_OPEN_DOCUMENT);

        intent.addCategory(Intent.CATEGORY_OPENABLE);
        intent.setType("application/octet-stream");

        activity.startActivityForResult(intent, REQUEST);
    }

    static void password(Activity activity, Uri uri) {

        EditText input = new EditText(activity);

        input.setInputType(
            InputType.TYPE_CLASS_TEXT |
            InputType.TYPE_TEXT_VARIATION_PASSWORD);

        input.setHint("Clave de recuperacion");
        input.setSaveEnabled(false);

        AlertDialog dialog =
            new AlertDialog.Builder(activity)
            .setTitle("Verificar respaldo")
            .setView(input)
            .setNegativeButton("Cancelar", null)
            .setPositiveButton("Verificar", null)
            .create();

        dialog.setOnShowListener(v -> {

            dialog.getWindow().addFlags(
                WindowManager.LayoutParams.FLAG_SECURE);

            dialog.getButton(AlertDialog.BUTTON_POSITIVE)
                .setOnClickListener(button -> {

                    if (input.length() < 12) {
                        input.setError("Clave invalida");
                        return;
                    }

                    char[] password = new char[input.length()];

                    input.getText().getChars(
                        0, password.length, password, 0);

                    input.getText().clear();
                    dialog.dismiss();

                    new Thread(() ->
                        verify(activity, uri, password)).start();
                });
        });

        dialog.setOnDismissListener(v ->
            input.getText().clear());

        dialog.show();
    }

    private static void verify(Activity activity,
            Uri uri, char[] password) {

        String result;

        try {
            JSONObject backup =
                PortableHistoryReader.read(
                    activity, uri, password);

            activity.runOnUiThread(() ->
                confirmRestore(activity, backup));

            return;


        } catch (Exception e) {
            result = "No se pudo verificar el respaldo. Revisa el archivo y la clave.";
        } finally {
            Arrays.fill(password, (char)0);
        }

        final String message = result;

        activity.runOnUiThread(() -> {
            if (activity.isFinishing() ||
                activity.isDestroyed()) return;

            new AlertDialog.Builder(activity)
                .setTitle("Memoria de ALMA")
                .setMessage(message)
                .setPositiveButton("Cerrar", null)
                .show();
        });
    }


    private static void confirmRestore(
            Activity activity, JSONObject backup) {

        if (activity.isFinishing() ||
            activity.isDestroyed()) return;

        new AlertDialog.Builder(activity)
            .setTitle("Respaldo verificado")
            .setMessage(
                "Registros historicos: " +
                backup.optInt("archive_count") +
                System.lineSeparator() +
                "Memoria actual intacta. Restauracion temporalmente deshabilitada.")
            .setPositiveButton("Cerrar", null)
            .show();
    }

    private static void restore(
            Activity activity, JSONObject backup) {

        String result;

        try {
            ChatHistoryStore.restorePortable(
                activity, backup);

            result = "Recuperacion finalizada. Cerra y volve a abrir ALMA.";

        } catch (Exception e) {
            result = "Recuperacion detenida. Puede existir memoria previa o una recuperacion pendiente. Conserva el respaldo original.";
        }

        final String message = result;

        activity.runOnUiThread(() -> {

            if (activity.isFinishing() ||
                activity.isDestroyed()) return;

            new AlertDialog.Builder(activity)
                .setTitle("Recuperacion de memoria")
                .setMessage(message)
                .setPositiveButton("Cerrar", null)
                .show();
        });
    }
}
