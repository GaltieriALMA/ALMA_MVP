package com.alma.mvp;

import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.Properties;
import java.io.IOException;

public final class AlmaPendingQuestions {

    private final Path file;
    private final Transform encrypt;
    private final Transform decrypt;

    interface Transform {
        String apply(String text, String purpose) throws Exception;
    }

    public AlmaPendingQuestions(Path file) {
        this(file, AlmaPendingQuestions::unavailable,
            AlmaPendingQuestions::unavailable);
    }

    public AlmaPendingQuestions(Path file,
            Transform encrypt, Transform decrypt) {
        this.file = file.toAbsolutePath();
        this.encrypt = encrypt;
        this.decrypt = decrypt;
    }

    private static String unavailable(String text, String purpose)
            throws IOException {
        throw new IOException("Cifrado no disponible");
    }

    private String protectReason(String question, String reason)
            throws IOException {
        try {
            String purpose = "initiative:" + normalizeQuestion(question);
            String encrypted = encrypt.apply(reason, purpose);
            if (reason.equals(encrypted)
                    || !reason.equals(decrypt.apply(encrypted, purpose)))
                throw new IOException("Verificacion fallida");
            return encrypted;
        } catch (Exception e) {
            throw new IOException("No pude proteger la motivacion", e);
        }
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
        return offer(question, "");
    }

    public synchronized boolean offer(
            String question, String context)
            throws IOException {
        return offerInternal(question, context, null);
    }

    public synchronized boolean offerInitiative(
            String question, String reason) throws IOException {
        if (reason == null || reason.trim().isEmpty()
                || reason.length() > 500) return false;
        return offerInternal(question, "", reason.trim());
    }

    private boolean offerInternal(
            String question, String context, String reason)
            throws IOException {

        if (question == null
                || question.trim().isEmpty()
                || question.length() > 500)
            return false;

        Properties p = load();

        if (learnedAnswerFor(question) != null
                || p.containsKey("closed." + normalizeQuestion(question)))
            return false;

        String active = p.getProperty("question");

        if (active != null) {
            String key = normalizeQuestion(question);

            if (key.equals(normalizeQuestion(active)))
                return false;

            for (int i = 0; i < 15; i++) {
                String slot = "queue." + i;
                String queued = p.getProperty(slot);

                if (queued == null) {
                    p.setProperty(slot, question.trim());
                    saveContext(p, question, context);
        if (reason != null)
            p.setProperty("reason." + normalizeQuestion(question), protectReason(question, reason));
        else
            p.remove("reason." + normalizeQuestion(question));
                    save(p);
                    return true;
                }

                if (key.equals(normalizeQuestion(queued)))
                    return false;
            }
            return false;
        }

        p.setProperty("question", question.trim());
        saveContext(p, question, context);
        if (reason != null)
            p.setProperty("reason." + normalizeQuestion(question), protectReason(question, reason));
        else
            p.remove("reason." + normalizeQuestion(question));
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

        long nextInitiative = Long.parseLong(
            p.getProperty("next_initiative", "0"));

        if (question == null
                || now < after
                || now < nextInitiative)
            return null;

        p.setProperty("next_initiative",
            Long.toString(now + 86400000L));

        p.setProperty("after",
            Long.toString(now + 86400000L));

        save(p);

        return question;
    }


    // One semantic review per six hours, even after service/device restart.
    public synchronized boolean beginReview(long now) throws IOException {
        Properties p = load();
        if (now < Long.parseLong(p.getProperty("next_review", "0"))
                || now < Long.parseLong(p.getProperty("next_initiative", "0"))
                || now < Long.parseLong(p.getProperty("after", "0")))
            return false;
        p.setProperty("next_review", Long.toString(now + 21600000L));
        save(p);
        return true;
    }

    public synchronized boolean isCurrent(String expected) throws IOException {
        return java.util.Objects.equals(expected, load().getProperty("question"));
    }

    public synchronized boolean answerIfCurrent(String expected, String answer)
            throws IOException {
        return expected != null && isCurrent(expected) && answer(answer);
    }

    public synchronized boolean discardIfCurrent(String expected) throws IOException {
        if (expected == null || !isCurrent(expected)) return false;
        Properties p = load();
        p.setProperty("closed." + normalizeQuestion(expected), expected);
        String context = p.getProperty("context." + normalizeQuestion(expected));
        if (context != null) p.setProperty("closed_context." + normalizeQuestion(expected), context);
        p.setProperty("last_closed", expected);
        advance(p);
        save(p);
        return true;
    }

    public synchronized boolean deferIfCurrent(String expected, long until) throws IOException {
        if (expected == null || !isCurrent(expected)) return false;
        defer(until);
        return true;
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

        String context = p.getProperty("context." + normalized);
        if (context != null) p.setProperty("closed_context." + normalized, context);
        p.setProperty("last_closed", question);
        p.setProperty(key, response.trim());

        p.setProperty("learned_question", question);
        p.setProperty("learned_answer", response.trim());

        advance(p);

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

        String closed = p.getProperty("last_closed", "");
        String summary = "Ultimo asunto cerrado: " + closed;
        if (question == null) return summary;
        return summary + "\nPregunta: " + question
            + "\nRespuesta: " + p.getProperty("learned_answer", "");
    }

    private void saveContext(Properties p,
            String question, String context) {
        if (context != null && !context.isEmpty())
            p.setProperty("context." + normalizeQuestion(question),
                context);
    }

    public synchronized String peekReason() throws IOException {
        Properties p = load();
        String question = p.getProperty("question");
        if (question == null) return null;
        String encrypted = p.getProperty("reason." + normalizeQuestion(question));
        if (encrypted == null) return null;
        try {
            return decrypt.apply(encrypted,
                "initiative:" + normalizeQuestion(question));
        } catch (Exception e) {
            throw new IOException("Motivacion no recuperable", e);
        }
    }

    public synchronized String peekContext()
            throws IOException {
        Properties p = load();
        String question = p.getProperty("question");
        if (question == null) return null;
        return p.getProperty(
            "context." + normalizeQuestion(question));
    }

    private void advance(Properties p) {
        String previous = p.getProperty("question");
        if (previous != null)
            p.remove("context." + normalizeQuestion(previous));

        String next = p.getProperty("queue.0");

        if (next == null)
            p.remove("question");
        else
            p.setProperty("question", next);

        p.remove("after");

        for (int i = 0; i < 14; i++) {
            String value = p.getProperty("queue." + (i + 1));
            if (value == null)
                p.remove("queue." + i);
            else
                p.setProperty("queue." + i, value);
        }
        p.remove("queue.14");
    }

    public synchronized void resolve()
            throws IOException {

        Properties p = load();

        advance(p);

        save(p);
    }
}
