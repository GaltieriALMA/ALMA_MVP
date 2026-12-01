package com.alma.mvp.alarm;

import java.text.Normalizer;
import java.util.Locale;
import java.util.ArrayList;
import java.util.List;

public final class AlmaAlarmSpeechTasks {

    private AlmaAlarmSpeechTasks() {}

    public static String extract(String message) {
        if (message == null) return "";

        String[] parts = message.split(
            "(?iu)(?:\\s*[,;]\\s*|\\s+(?:y\\s+)?)"
            + "(?=(?:contame|cuéntame|cuentame|decime|dime|"
            + "explicame|explícame|traducime|tradúceme|"
            + "enseñame|enséñame|recordame|acordame|"
            + "avisame|poné|pone|reproducí|reproduce)(?![\\p{L}\\p{M}\\p{N}_]))"
        );

        List<String> tasks = new ArrayList<>();

        for (String part : parts) {
            String n = Normalizer.normalize(
                part.toLowerCase(Locale.ROOT),
                Normalizer.Form.NFD
            ).replaceAll("\\p{M}", "").trim();

            if (!n.matches(
                "^(?:contame|cuentame|decime|dime|"
                + "explicame|traducime|traduceme|"
                + "ensename)\\b.*")) continue;

            if (n.matches(
                ".*\\b(?:clima|pronostico|temperatura|radio)\\b.*"))
                continue;

            tasks.add(part.trim());
        }

        return String.join("\n", tasks);
    }
}
