package com.alma.mvp;

import java.util.concurrent.Callable;

public final class AlmaRecoveryPolicy {

    private int remainingRetries = 1;

    public static boolean successful(String text) {
        return text != null
            && !text.trim().isEmpty()
            && !text.startsWith("No ")
            && !text.startsWith("Necesito")
            && !text.startsWith("Encontré")
            && !text.startsWith("¿");
    }

    private boolean temporaryFailure(String text) {
        return text.startsWith("No pude verificar")
            || text.startsWith("No pude consultar")
            || text.startsWith("No pude localizar");
    }

    public String attempt(Callable<String> tool)
            throws Exception {

        String result = tool.call();

        if (result != null
                && temporaryFailure(result)
                && remainingRetries > 0) {

            remainingRetries--;

            result = tool.call();
        }

        return result;
    }
}
