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
        try {
            return executeWeatherRequest(message);
        } catch (RuntimeException e) {
            android.util.Log.e("ALMA-Coordinator",
                "Error recuperable en consulta meteorologica", e);
            return "No pude completar la consulta del clima. "
                + "Sigo disponible para ayudarte.";
        }
    }

    private static String executeWeatherRequest(String message) {
        String timeOrDate = AlmaTimeCommand.respond(message);
        String weather = weatherSummary(weatherPlaces(message));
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


    public static String weatherPlaces(String message) {
        if (message == null) return "";

        String[] parts = message.split(
            "(?iu)(?:\\s*[,;]\\s*|\\s+y\\s+)"
            + "(?=(?:(?:el|la)\\s+)?"
            + "(?:clima|pronostico|pronóstico|temperatura|tiempo|"
            + "decime|dime|contame|explicame|"
            + "enseñame|traducime|poné|pone|reproducí)(?![\\p{L}\\p{M}\\p{N}_]))"
        );

        java.util.Set<String> places =
            new java.util.LinkedHashSet<>();

        for (String part : parts) {
            if (!isWeatherRequest(part)) continue;
            String city = weatherPlace(part);
            places.add(city.isEmpty() ? "__ALMA_CURRENT_LOCATION__" : city);
        }

        return String.join("\n", places);
    }


    public static String weatherSummary(String places) {
        return weatherSummary(null, places);
    }

    public static String weatherSummary(
            android.content.Context context, String places) {

        java.util.List<String> reports =
            new java.util.ArrayList<>();

        String requested =
            places == null || places.trim().isEmpty()
                ? "__ALMA_CURRENT_LOCATION__" : places;

        for (String city : requested.split("\\n")) {

            city = city.trim();

            if (city.isEmpty()) continue;

            if ("__ALMA_CURRENT_LOCATION__".equals(city)) {
                try {
                    reports.add(context == null
                        ? "No pude verificar tu ubicacion actual."
                        : AlmaLocationResolver.weatherHere(context));
                } catch (RuntimeException e) {
                    reports.add(
                        "No pude consultar el clima de tu ubicacion.");
                }
            } else {
                reports.add(AlmaWakeWeather.todaySummary(city));
            }
        }

        return String.join("\n", reports);
    }


}
