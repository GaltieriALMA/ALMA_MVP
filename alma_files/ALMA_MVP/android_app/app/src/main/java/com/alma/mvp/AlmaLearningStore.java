package com.alma.mvp;

import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.Properties;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.IOException;

public final class AlmaLearningStore {

    private final Path file;

    public AlmaLearningStore(Path file) {
        this.file = file.toAbsolutePath();
    }

    private Properties load() throws IOException {
        Properties p = new Properties();

        try (InputStream in = Files.newInputStream(file)) {
            p.load(in);
        } catch (java.nio.file.NoSuchFileException e) {
            return p;
        }

        return p;
    }

    public synchronized void register(
            String tool, boolean success) throws IOException {

        if (!tool.matches("[a-z_]{1,40}"))
            throw new IllegalArgumentException(
                "Herramienta invalida");

        Properties p = load();

        String key = tool + (success ? ".ok" : ".fail");

        int count = Integer.parseInt(
            p.getProperty(key, "0"));

        p.setProperty(key,
            String.valueOf(Math.addExact(count, 1)));

        Files.createDirectories(file.getParent());

        Path temp = Files.createTempFile(
            file.getParent(), "learning-", ".tmp");

        try {
            try (OutputStream out =
                    Files.newOutputStream(temp)) {
                p.store(out, "ALMA aprendizaje operativo");
            }

            Files.move(temp, file,
                StandardCopyOption.REPLACE_EXISTING,
                StandardCopyOption.ATOMIC_MOVE);

        } finally {
            Files.deleteIfExists(temp);
        }
    }

    public synchronized String describe(
            String tool) throws IOException {

        Properties p = load();

        return tool + ": "
            + p.getProperty(tool + ".ok", "0")
            + " exitos, "
            + p.getProperty(tool + ".fail", "0")
            + " fallos";
    }
}
