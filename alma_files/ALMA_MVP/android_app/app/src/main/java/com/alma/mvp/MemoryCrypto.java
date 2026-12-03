package com.alma.mvp;

import android.security.keystore.KeyGenParameterSpec;
import android.security.keystore.KeyProperties;
import java.security.KeyStore;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.Arrays;
import javax.crypto.Cipher;
import javax.crypto.KeyGenerator;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;

public final class MemoryCrypto {

    private static final String ALIAS = "alma_memory_aes_v1";
    private static final String PREFIX = "ALMAENC1:";

    private MemoryCrypto() {}

    private static synchronized SecretKey key(
            boolean create) throws Exception {

        KeyStore ks = KeyStore.getInstance("AndroidKeyStore");
        ks.load(null);

        if (ks.containsAlias(ALIAS)) {
            return (SecretKey) ks.getKey(ALIAS, null);
        }

        if (!create) {
            throw new IllegalStateException(
                "Clave de memoria no disponible");
        }

        KeyGenerator generator = KeyGenerator.getInstance(
            KeyProperties.KEY_ALGORITHM_AES,
            "AndroidKeyStore");

        generator.init(new KeyGenParameterSpec.Builder(
            ALIAS,
            KeyProperties.PURPOSE_ENCRYPT |
            KeyProperties.PURPOSE_DECRYPT)
            .setKeySize(256)
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(
                KeyProperties.ENCRYPTION_PADDING_NONE)
            .setRandomizedEncryptionRequired(true)
            .build());

        return generator.generateKey();
    }

    public static String encrypt(
            String text, String purpose) throws Exception {
        return encryptWithKey(text, purpose, key(true));
    }

    static String encryptWithKey(
            String text, String purpose,
            SecretKey secret) throws Exception {

        Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
        cipher.init(Cipher.ENCRYPT_MODE, secret);
        cipher.updateAAD(purpose.getBytes(StandardCharsets.UTF_8));

        byte[] iv = cipher.getIV();

        if (iv.length != 12) {
            throw new IllegalStateException("IV invalido");
        }

        byte[] encrypted = cipher.doFinal(
            text.getBytes(StandardCharsets.UTF_8));

        byte[] result = ByteBuffer.allocate(
            iv.length + encrypted.length)
            .put(iv).put(encrypted).array();

        return PREFIX + Base64.getEncoder()
            .encodeToString(result);
    }

    public static String decrypt(
            String text, String purpose) throws Exception {
        return decryptWithKey(text, purpose, key(false));
    }

    static String decryptWithKey(
            String text, String purpose,
            SecretKey secret) throws Exception {

        if (!text.startsWith(PREFIX)) {
            throw new IllegalArgumentException(
                "Formato cifrado invalido");
        }

        byte[] data = Base64.getDecoder().decode(
            text.substring(PREFIX.length()));

        if (data.length < 28) {
            throw new IllegalArgumentException(
                "Datos cifrados incompletos");
        }

        byte[] iv = Arrays.copyOfRange(data, 0, 12);
        byte[] encrypted = Arrays.copyOfRange(
            data, 12, data.length);

        Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");

        cipher.init(Cipher.DECRYPT_MODE, secret,
            new GCMParameterSpec(128, iv));

        cipher.updateAAD(
            purpose.getBytes(StandardCharsets.UTF_8));

        return new String(cipher.doFinal(encrypted),
            StandardCharsets.UTF_8);
    }
}
