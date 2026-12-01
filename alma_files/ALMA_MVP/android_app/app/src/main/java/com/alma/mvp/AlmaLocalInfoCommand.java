package com.alma.mvp;

import com.alma.mvp.alarm.AlmaWakeWeather;
import java.text.Normalizer;
import java.util.Locale;
import java.util.regex.Pattern;

/** Consulta meteorológica local. Nunca inventa pronósticos. Ejecutar fuera del hilo UI. */
public final class AlmaLocalInfoCommand {
    private AlmaLocalInfoCommand() {}

    public static boolean isWeatherRequest(String message) {
        if (message == null) return false;
        String text = Normalizer.normalize(message.toLowerCase(Locale.forLanguageTag("es-AR")),
                Normalizer.Form.NFD).replaceAll("\\p{M}", "");
        return Pattern.compile("\\b(?:clima|pronostico|temperatura|"
                + "tiempo (?:de hoy|actual|en|para hoy)|"
                + "(?:como|que) (?:esta|estara|va a estar) el tiempo)\\b")
                .matcher(text).find();
    }

    public static String respond(String message) {
        String timeOrDate = AlmaTimeCommand.respond(message);
        String weather = AlmaWakeWeather.todaySummary(weatherPlace(message));
        return timeOrDate == null ? weather : timeOrDate + ". " + weather;
    }

    public static String weatherPlace(String message) {
        if (message == null) return "";

        java.util.regex.Matcher m =
            java.util.regex.Pattern.compile(
                "(?iu)\\b(?:clima|pron[oó]stico|temperatura|tiempo)"
                + "(?: de hoy)?(?:\\s+(?:hay|hace|actual|va a hacer))?\\s+(?:en|de|para)\\s+(.+)"
            ).matcher(message);

        if (!m.find()) return "";

        return m.group(1)
            .split("(?iu)\\s+y\\s+(?:decime|dime|contame|pon[eé])\\s+", 2)[0]
            .replaceAll("(?iu)\\s+hoy\\s*$", "")
            .replaceAll("[?!.]+$", "").trim();
    }

}
