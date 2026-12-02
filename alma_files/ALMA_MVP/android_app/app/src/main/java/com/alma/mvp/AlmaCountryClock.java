package com.alma.mvp;

import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.text.Normalizer;
import java.util.Locale;

public final class AlmaCountryClock {

    private static String time(Instant now, String zone) {
        return now.atZone(ZoneId.of(zone))
            .format(DateTimeFormatter.ofPattern(
                "HH:mm 'del' dd/MM/yyyy"));
    }

    public static String resolve(String place, Instant now) {

        if (place == null) return null;

        String name = Normalizer.normalize(
            place.toLowerCase(Locale.ROOT),
            Normalizer.Form.NFD)
            .replaceAll("\\p{M}", "").trim();

        switch (name) {
            case "argentina":
                return "Argentina: " + time(now,
                    "America/Argentina/Buenos_Aires");
            case "japon":
                return "Japon: " + time(now, "Asia/Tokyo");
            case "china":
                return "China: " + time(now, "Asia/Shanghai");
            case "espana":
                return "Espana peninsular: "
                    + time(now, "Europe/Madrid")
                    + ". Islas Canarias: "
                    + time(now, "Atlantic/Canary");
            case "uruguay":
                return "Uruguay: "
                    + time(now, "America/Montevideo");
            case "estados unidos":
            case "eeuu":
            case "ee uu":
            case "usa":
            case "rusia":
            case "canada":
            case "brasil":
            case "australia":
            case "mexico":
                return "Necesito saber que ciudad de "
                    + place + " queres consultar, "
                    + "porque tiene varias zonas horarias.";
            default:
                return null;
        }
    }
}
