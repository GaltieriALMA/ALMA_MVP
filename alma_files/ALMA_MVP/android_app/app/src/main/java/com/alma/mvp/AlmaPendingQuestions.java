package com.alma.mvp;

import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.Properties;
import java.io.IOException;

public final class AlmaPendingQuestions {

    private final Path file;

    public AlmaPendingQuestions(Path file) {
        this.file = file.toAbsolutePath();
    }

    private Properties load() throws IOException {
        Properties p = new Properties();

        if (Files.exists(file)) {
            try (var in = Files.newInputStream(file)) {
                p.load(in);
            }
        }

        return p;
    }

    private void save(Properties p) throws IOException {

        Files.createDirectories(file.getParent());

        Path temp = Files.createTempFile(
            file.getParent(), "question-", ".tmp");

        try {
            try (var out = Files.newOutputStream(temp)) {
                p.store(out, "ALMA preguntas pendientes");
            }

            Files.move(temp, file,
                StandardCopyOption.REPLACE_EXISTING,
                StandardCopyOption.ATOMIC_MOVE);

        } finally {
            Files.deleteIfExists(temp);
        }
    }

    public synchronized boolean offer(String question)
            throws IOException {

        if (question == null
                || question.trim().isEmpty()
                || question.length() > 500)
            return false;

        Properties p = load();

        if (p.containsKey("question"))
            return false;

        if (learnedAnswerFor(question) != null)
            return false;

        p.setProperty("question", question.trim());
        p.setProperty("after", "0");

        save(p);
        return true;
    }

    public synchronized String ready(long now)
            throws IOException {

        Properties p = load();

        long after = Long.parseLong(
            p.getProperty("after", "0"));

        return now >= after
            ? p.getProperty("question") : null;
    }

    public synchronized void defer(long until)
            throws IOException {

        Properties p = load();

        if (p.containsKey("question")) {
            p.setProperty("after",
                Long.toString(until));
            save(p);
        }
    }


    public synchronized String claimForConversation(
            long now,
            boolean enabled,
            boolean busy,
            java.time.ZoneId zone) throws IOException {

        if (!enabled || busy)
            return null;

        int hour = java.time.Instant
            .ofEpochMilli(now)
            .atZone(zone).getHour();

        if (hour < 9 || hour >= 21)
            return null;

        Properties p = load();

        String question = p.getProperty("question");

        long after = Long.parseLong(
            p.getProperty("after", "0"));

        if (question == null || now < after)
            return null;

        p.setProperty("after",
            Long.toString(now + 86400000L));

        save(p);

        return question;
    }


    public synchronized String peek()
            throws IOException {

        return load().getProperty("question");
    }


    public synchronized boolean answer(String response)
            throws IOException {

        if (response == null
                || response.trim().isEmpty()
                || response.length() > 1000)
            return false;

        Properties p = load();

        String question = p.getProperty("question");

        if (question == null)
            return false;

        String normalized = normalizeQuestion(question);

        if (normalized.isEmpty())
            return false;

        String key = "knowledge." + normalized;

        long count = p.stringPropertyNames().stream()
            .filter(k -> k.startsWith("knowledge."))
            .count();

        if (!p.containsKey(key) && count >= 100)
            return false;

        p.setProperty(key, response.trim());

        p.setProperty("learned_question", question);
        p.setProperty("learned_answer", response.trim());

        p.remove("question");
        p.remove("after");

        save(p);
        return true;
    }


    private static String normalizeQuestion(String text) {

        if (text == null) return "";

        return java.text.Normalizer.normalize(
            text.toLowerCase(java.util.Locale.ROOT),
            java.text.Normalizer.Form.NFD)
            .replaceAll("\\p{M}", "")
            .replaceAll("[^a-z0-9 ]", " ")
            .replaceAll("\\s+", " ")
            .trim();
    }

    public synchronized String learnedAnswerFor(
            String question) throws IOException {

        Properties p = load();

        String normalized = normalizeQuestion(question);

        if (normalized.isEmpty())
            return null;

        String saved = p.getProperty(
            "knowledge." + normalized);

        if (saved != null)
            return saved;

        String previous =
            p.getProperty("learned_question");

        if (previous == null || question == null)
            return null;

        if (!normalizeQuestion(previous).equals(
                normalizeQuestion(question)))
            return null;

        return p.getProperty("learned_answer");
    }

    public synchronized String lastLearning()
            throws IOException {

        Properties p = load();

        String question =
            p.getProperty("learned_question");

        if (question == null)
            return "";

        return "Pregunta: " + question
            + "\nRespuesta: "
            + p.getProperty("learned_answer", "");
    }

    public synchronized void resolve()
            throws IOException {

        Properties p = load();

        p.remove("question");
        p.remove("after");

        save(p);
    }
}
