package com.alma.mvp;

import java.net.URL;
import java.net.URLEncoder;
import java.net.HttpURLConnection;
import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.text.Normalizer;
import java.util.Locale;
import org.json.JSONObject;
import org.json.JSONArray;

public final class AlmaGeoResolver {
    private AlmaGeoResolver() {}

    private static String norm(String s) {
        return Normalizer.normalize(s, Normalizer.Form.NFD)
            .replaceAll("\\p{M}+", "")
            .toLowerCase(Locale.ROOT)
            .replaceAll("[^\\p{L}\\p{N}]+", " ")
            .trim();
    }

    private static String admin(String s) {
        return norm(s).replaceFirst(
            "^(provincia|estado|region|departamento|pais|comunidad autonoma)( de| del)? ",
            "");
    }

    public static JSONArray search(String place)
            throws Exception {
        try {
            return searchOnce(place);
        } catch (java.net.SocketTimeoutException |
                 java.net.ConnectException e) {
            return searchOnce(place);
        }
    }

    private static JSONArray searchOnce(String place)
            throws Exception {

        String[] parts = place.split(",");
        String name = parts[0].trim();

        if (name.isEmpty()) return new JSONArray();

        String query = URLEncoder.encode(name, "UTF-8");

        HttpURLConnection c =
            (HttpURLConnection) new URL(
                "https://geocoding-api.open-meteo.com/v1/search"
                + "?name=" + query
                + "&count=100&language=es"
            ).openConnection();

        try {
            c.setConnectTimeout(7000);
            c.setReadTimeout(7000);

            StringBuilder body = new StringBuilder();

            try (BufferedReader r = new BufferedReader(
                new InputStreamReader(c.getInputStream(),
                    StandardCharsets.UTF_8))) {
                String line;
                while ((line = r.readLine()) != null) {
                    body.append(line);
                    if (body.length() > 2000000)
                        throw new IllegalStateException();
                }
            }

            JSONArray all = new JSONObject(body.toString())
                .optJSONArray("results");

            JSONArray filtered = new JSONArray();
            JSONArray exact = new JSONArray();

            if (all == null) return filtered;

            String[] fields = {"country", "country_code",
                "admin1", "admin2", "admin3", "admin4"};

            for (int i = 0; i < all.length(); i++) {
                JSONObject city = all.getJSONObject(i);
                boolean valid = true;

                for (int j = 1; j < parts.length; j++) {
                    String wanted = admin(parts[j]);
                    if (wanted.isEmpty()) continue;

                    boolean found = false;
                    for (String field : fields) {
                        if (wanted.equals(admin(
                            city.optString(field, "")))) {
                            found = true;
                        }
                    }
                    if (!found) valid = false;
                }

                if (valid) {
                    filtered.put(city);
                    if (norm(name).equals(norm(
                        city.optString("name", ""))))
                        exact.put(city);
                }
            }

            return exact.length() > 0 ? exact : filtered;

        } finally {
            c.disconnect();
        }
    }
}
