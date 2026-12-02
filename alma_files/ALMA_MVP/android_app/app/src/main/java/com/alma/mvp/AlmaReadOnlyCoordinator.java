package com.alma.mvp;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import org.json.JSONArray;
import org.json.JSONObject;
import com.alma.mvp.alarm.AlmaWakeWeather;

public final class AlmaReadOnlyCoordinator {

    private AlmaReadOnlyCoordinator() {}

    private static AlmaLearningStore learningStore;

    private static synchronized AlmaLearningStore learning(
            android.content.Context context) {

        if (learningStore == null)
            learningStore = new AlmaLearningStore(
                context.getNoBackupFilesDir().toPath()
                    .resolve("alma_learning.properties"));

        return learningStore;
    }


    private static String learningSummary(
            android.content.Context context) {

        try {
            return learning(context).describe("hora")
                + "\n"
                + learning(context).describe("clima");

        } catch (Exception e) {
            return "Experiencias no disponibles.";
        }
    }

    private static void recordExperience(
            android.content.Context context,
            String kind, boolean success) {

        if (!"hora".equals(kind)
                && !"clima".equals(kind))
            return;

        try {
            learning(context).register(kind, success);

            android.util.Log.i("ALMA-Learning",
                learning(context).describe(kind));

        } catch (Exception e) {
            android.util.Log.w("ALMA-Learning",
                "No pude guardar la experiencia", e);
        }
    }


    public static String reply(
            android.content.Context context,
            AlmaApiClient api,
            String userId,
            String sessionId,
            String message,
            String token) throws Exception {

        JSONArray steps;

        try {
            steps = api.planIntent(
                "Catalogo de capacidades de ALMA:\n"
                + AlmaCapabilityCatalog.describe()
                + "\\nExperiencias operativas anteriores:\\n"
                + learningSummary(context)
                + "\\nSon registros de resultados anteriores."
                + " No garantizan resultados futuros."
                + " No omitas tareas por fallos anteriores."

                + "\nInterpreta solamente la siguiente solicitud:\n"
                + message, token);

        } catch (Exception e) {

            android.util.Log.w("ALMA-Coordinator",
                "Interprete no disponible", e);

            if (AlmaLocalInfoCommand.isWeatherRequest(message))
                return "No pude verificar el clima ahora.";

            return api.chat(userId, sessionId,
                AlmaTimeCommand.withClockContext(message),
                token);
        }

        if (steps.length() == 1) {
            String kind = steps.getJSONObject(0)
                .getString("kind");

            if ("conversacion".equals(kind)
                    || "memoria".equals(kind)
                    || "otra".equals(kind))
                return api.chat(userId, sessionId,
                    message, token);
        }

        List<Callable<AlmaTaskRunner.Result>> tasks =
            new ArrayList<>();

        final AlmaRecoveryPolicy recovery =
            new AlmaRecoveryPolicy();

        for (int i = 0; i < steps.length(); i++) {

            final JSONObject step = steps.getJSONObject(i);

            tasks.add(() -> {

                String kind = step.getString("kind");
                String request = step.getString("request");

                if ("hora".equals(kind)
                        || "clima".equals(kind)) {

                    JSONArray cities =
                        step.getJSONArray("locations");

                    if (cities.length() > 12)
                        return new AlmaTaskRunner.Result(
                            false, "Demasiadas ubicaciones.");

                    StringBuilder out = new StringBuilder();
                    Instant now = Instant.now();
                    boolean complete = true;

                    for (int j = 0;
                         j < Math.max(1, cities.length());
                         j++) {

                        String city =
                            cities.optString(j, "").trim();

                        try {
                            String result = recovery.attempt(() ->
                                "hora".equals(kind)
                                ? AlmaWorldClock.timeAt(city, Instant.now())
                                : AlmaWakeWeather.todaySummary(city));

                            if (!AlmaRecoveryPolicy.successful(result))
                                complete = false;

                            if (result == null || result.trim().isEmpty())
                                result = "No obtuve un resultado verificable.";

                            out.append(result).append("\n");

                        } catch (Exception e) {
                            complete = false;
                            out.append("No pude consultar ")
                                .append(city).append("\n");
                        }
                    }

                    return new AlmaTaskRunner.Result(
                        complete, out.toString().trim());
                }

                if ("conversacion".equals(kind)
                        || "memoria".equals(kind)) {

                    String answer = api.chat(
                        userId, sessionId, request, token);

                    return new AlmaTaskRunner.Result(
                        answer != null && !answer.trim().isEmpty(),
                        answer);
                }

                if ("aclaracion".equals(kind))
                    return new AlmaTaskRunner.Result(
                        false, request);

                return new AlmaTaskRunner.Result(false,
                    "Tarea pendiente de ejecucion: "
                    + kind);
            });
        }

        StringBuilder answer = new StringBuilder();

        List<AlmaTaskRunner.Result> results =
            AlmaTaskRunner.execute(tasks);

        for (int i = 0; i < results.size(); i++) {

            AlmaTaskRunner.Result result = results.get(i);

            recordExperience(context,
                steps.getJSONObject(i).getString("kind"),
                result.success);

            if (result.text != null)
                answer.append(result.text)
                    .append("\n\n");
        }

        return answer.toString().trim();
    }
}
