package com.alma.mvp;

import java.util.Locale;

public final class HistoryPrivacy {

    private HistoryPrivacy() {}

    public static boolean isPrivate(String message) {
        if (message == null) return false;

        String text = message.toLowerCase(Locale.ROOT);

        return text.contains("no guardes")
            || text.contains("no recuerdes")
            || text.contains("olvidá esto")
            || text.contains("olvida esto");
    }
}
