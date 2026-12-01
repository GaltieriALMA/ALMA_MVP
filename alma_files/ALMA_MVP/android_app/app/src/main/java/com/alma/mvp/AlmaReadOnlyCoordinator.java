package com.alma.mvp;

import java.time.Instant;
import org.json.JSONArray;
import org.json.JSONObject;
import com.alma.mvp.alarm.AlmaWakeWeather;

public final class AlmaReadOnlyCoordinator {

    private AlmaReadOnlyCoordinator() {}

    public static String reply(
            AlmaApiClient api,
            String userId,
            String sessionId,
            String message,
            String token) throws Exception {

        try {
            String result = execute(api, message, token);

            if (result != null && !result.isEmpty())
                return result;

        } catch (Exception e) {
            android.util.Log.w(
                "ALMA-Coordinator",
                "Interprete no disponible", e);
        }

        if (AlmaLocalInfoCommand.isWeatherRequest(message))
            return "No pude verificar todos los datos "
                + "de esta consulta meteorologica. "
                + "Sigo disponible para ayudarte.";

        return api.chat(userId, sessionId,
            AlmaTimeCommand.withClockContext(message),
            token);
    }


    public static String execute(
            AlmaApiClient api,
            String message,
            String token) throws Exception {

        JSONArray steps = api.planIntent(message, token);

        for (int i = 0; i < steps.length(); i++) {
            String kind = steps.getJSONObject(i)
                .getString("kind");

            if (!kind.equals("hora")
                    && !kind.equals("clima"))
                return null;
        }

        Instant now = Instant.now();
        StringBuilder result = new StringBuilder();

        for (int i = 0; i < steps.length(); i++) {

            JSONObject step = steps.getJSONObject(i);
            String kind = step.getString("kind");
            JSONArray cities = step.getJSONArray("locations");

            int count = Math.max(1, cities.length());

            for (int j = 0; j < count; j++) {

                String city = cities.optString(j, "").trim();

                try {
                    if (kind.equals("hora")) {
                        result.append(
                            AlmaWorldClock.timeAt(city, now));
                    } else {
                        result.append(city.isEmpty()
                            ? AlmaWakeWeather.todaySummary()
                            : AlmaWakeWeather.todaySummary(city));
                    }
                } catch (RuntimeException e) {
                    result.append(
                        "No pude completar la consulta de " + city);
                }

                result.append("\n");
            }
        }

        return result.toString().trim();
    }
}
