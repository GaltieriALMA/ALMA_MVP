package com.alma.mvp;

import java.util.HashMap;
import java.util.Map;

public final class AlmaLearningMemory {

    private final Map<String, int[]> records =
        new HashMap<>();

    public synchronized void register(
            String tool, boolean verifiedSuccess) {

        if (!tool.matches("[a-z_]{1,40}"))
            throw new IllegalArgumentException(
                "Herramienta invalida");

        if (!records.containsKey(tool)
                && records.size() >= 100)
            throw new IllegalStateException(
                "Limite de registros");

        int[] stats = records.computeIfAbsent(
            tool, k -> new int[2]);

        stats[verifiedSuccess ? 0 : 1]++;
    }

    public synchronized String describe(String tool) {

        int[] stats = records.get(tool);

        if (stats == null)
            return tool + ": sin experiencia registrada";

        return tool + ": "
            + stats[0] + " exitos, "
            + stats[1] + " fallos";
    }
}
