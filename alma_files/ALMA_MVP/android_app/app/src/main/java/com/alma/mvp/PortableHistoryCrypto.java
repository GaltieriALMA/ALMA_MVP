package com.alma.mvp;

import java.security.SecureRandom;
import java.util.Base64;
import javax.crypto.SecretKey;
import javax.crypto.SecretKeyFactory;
import javax.crypto.spec.PBEKeySpec;
import javax.crypto.spec.SecretKeySpec;

public final class PortableHistoryCrypto {

    private static final String FORMAT = "ALMABACKUP1";
    private static final String PURPOSE = "alma-history-backup-v1";

    private PortableHistoryCrypto() {}

    private static SecretKey derive(
            char[] password, byte[] salt) throws Exception {

        if (password == null || password.length < 12) {
            throw new IllegalArgumentException(
                "La clave requiere al menos 12 caracteres");
        }

        if (salt.length != 16) {
            throw new IllegalArgumentException("Salt invalida");
        }

        PBEKeySpec spec =
            new PBEKeySpec(password, salt, 600000, 256);

        try {
            byte[] key = SecretKeyFactory
                .getInstance("PBKDF2WithHmacSHA256")
                .generateSecret(spec).getEncoded();

            try {
                return new SecretKeySpec(key, "AES");
            } finally {
                java.util.Arrays.fill(key, (byte) 0);
            }
        } finally {
            spec.clearPassword();
        }
    }

    public static String encrypt(
            String content, char[] password) throws Exception {

        byte[] salt = new byte[16];
        new SecureRandom().nextBytes(salt);

        return FORMAT + ":" +
            Base64.getEncoder().encodeToString(salt) + ":" +
            MemoryCrypto.encryptWithKey(
                content, PURPOSE, derive(password, salt));
    }

    public static String decrypt(
            String backup, char[] password) throws Exception {

        String[] parts = backup.split(":", 3);

        if (parts.length != 3 || !FORMAT.equals(parts[0])) {
            throw new IllegalArgumentException(
                "Formato de respaldo invalido");
        }

        byte[] salt = Base64.getDecoder().decode(parts[1]);

        return MemoryCrypto.decryptWithKey(
            parts[2], PURPOSE, derive(password, salt));
    }
}
