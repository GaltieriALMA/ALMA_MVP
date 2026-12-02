package com.alma.mvp;

import android.content.Context;
import android.content.SharedPreferences;
import java.text.Normalizer;
import java.util.Locale;

public final class AlmaInitiativeControl {

    private AlmaInitiativeControl() {}

    private static SharedPreferences prefs(Context context) {
        return context.getSharedPreferences(
            "alma_initiative", Context.MODE_PRIVATE);
    }

    public static boolean enabled(Context context) {
        return prefs(context).getBoolean("enabled", false);
    }

    public static String handle(
            Context context, String message) {

        if (message == null) return null;

        String text = Normalizer.normalize(
            message.toLowerCase(Locale.ROOT),
            Normalizer.Form.NFD)
            .replaceAll("\\p{M}", "")
            .replaceAll("[^a-z0-9 ]", " ")
            .replaceAll("\\s+", " ")
            .trim()
            .replaceFirst("^alma ", "");

        if (text.matches(
                "(activa|habilita) tu iniciativa")) {

            if (!prefs(context).edit()
                    .putBoolean("enabled", true).commit())
                return "No pude guardar tu autorizacion.";

            return "Autorizacion de iniciativa guardada.";
        }

        if (text.matches(
                "(desactiva|deshabilita|pausa) tu iniciativa")) {

            if (!prefs(context).edit()
                    .putBoolean("enabled", false).commit())
                return "No pude guardar la desactivacion.";

            return "Mi iniciativa conversacional esta desactivada.";
        }

        if (text.equals("estado de tu iniciativa"))
            return enabled(context)
                ? "Mi iniciativa esta autorizada."
                : "Mi iniciativa esta desactivada.";

        return null;
    }
}
