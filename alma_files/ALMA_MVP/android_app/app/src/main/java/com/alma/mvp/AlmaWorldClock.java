package com.alma.mvp;

import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.net.URL;
import java.net.URLEncoder;
import java.net.HttpURLConnection;
import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.Locale;
import org.json.JSONObject;
import org.json.JSONArray;

public final class AlmaWorldClock {

    private AlmaWorldClock() {}

    public static String format(Instant instant, String zone) {
        return instant.atZone(ZoneId.of(zone))
            .format(DateTimeFormatter.ofPattern(
                "HH:mm 'del' dd/MM/yyyy",
                Locale.forLanguageTag("es-AR")));
    }

    public static String timeAt(String place, Instant now) {

        if (place == null || place.trim().isEmpty())
            return "Hora local: " + format(
                now, ZoneId.systemDefault().getId());

        String country =
            AlmaCountryClock.resolve(place, now);

        if (country != null)
            return country;

        HttpURLConnection c = null;

        try {
            String query = URLEncoder.encode(
                place.trim(), "UTF-8");

            c = (HttpURLConnection) new URL(
                "https://geocoding-api.open-meteo.com/v1/search"
                + "?name=" + query
                + "&count=10&language=es"
            ).openConnection();

            c.setConnectTimeout(7000);
            c.setReadTimeout(7000);

            StringBuilder body = new StringBuilder();

            try (BufferedReader r = new BufferedReader(
                    new InputStreamReader(
                        c.getInputStream(),
                        StandardCharsets.UTF_8))) {
                String line;
                while ((line = r.readLine()) != null)
                    body.append(line);
            }

            JSONArray results = new JSONObject(
                body.toString()).optJSONArray("results");

            if (results == null || results.length() == 0)
                return "No encontre la ubicacion: " + place;

            JSONObject city = results.getJSONObject(0);

            if (results.length() > 1) {
                long a = city.optLong("population", 0);
                long b = results.getJSONObject(1)
                    .optLong("population", 0);

                if (a < 100000 || a < 10 * Math.max(1, b))
                    return "Necesito el pais o provincia de " + place;
            }

            return city.getString("name") + ", "
                + city.optString("country", "")
                + ": " + format(now,
                    city.getString("timezone"));

        } catch (Exception e) {
            return "No pude verificar la hora de " + place;
        } finally {
            if (c != null) c.disconnect();
        }
    }
}
