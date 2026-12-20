package com.cloudide.backend.common.security;

import org.springframework.stereotype.Component;

import javax.crypto.Cipher;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.SecureRandom;
import java.util.Arrays;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.Map;

@Component
public class SecretCipher {

    private static final String TRANSFORMATION = "AES/GCM/NoPadding";
    private static final int IV_BYTES = 12;
    private static final int TAG_BITS = 128;
    private static final SecureRandom RANDOM = new SecureRandom();

    private final short activeVersion;
    private final Map<Short, SecretKeySpec> keyRing;

    public SecretCipher(SecurityProperties props) {
        SecurityProperties.Encryption cfg = props.encryption();
        this.activeVersion = cfg.activeVersion();

        Map<Short, SecretKeySpec> ring = new LinkedHashMap<>();
        if (cfg.keys() != null) {
            for (Map.Entry<Short, String> entry : cfg.keys().entrySet()) {
                byte[] keyBytes = Base64.getDecoder().decode(entry.getValue());
                if (keyBytes.length != 32) {
                    throw new IllegalStateException(
                            "Encryption key version " + entry.getKey() + " must be exactly 32 decoded bytes (AES-256).");
                }
                ring.put(entry.getKey(), new SecretKeySpec(keyBytes, "AES"));
            }
        }
        if (!ring.containsKey(activeVersion)) {
            throw new IllegalStateException("Active encryption key version " + activeVersion + " is missing.");
        }
        this.keyRing = Map.copyOf(ring);
    }

    public EncryptedValue encrypt(String plaintext, String table, String column, String rowId) {
        byte[] iv = new byte[IV_BYTES];
        RANDOM.nextBytes(iv);
        byte[] aad = buildAad(table, column, rowId);

        try {
            Cipher cipher = Cipher.getInstance(TRANSFORMATION);
            cipher.init(Cipher.ENCRYPT_MODE, keyRing.get(activeVersion), new GCMParameterSpec(TAG_BITS, iv));
            cipher.updateAAD(aad);
            byte[] ciphertext = cipher.doFinal(plaintext.getBytes(StandardCharsets.UTF_8));

            byte[] packed = new byte[IV_BYTES + ciphertext.length];
            System.arraycopy(iv, 0, packed, 0, IV_BYTES);
            System.arraycopy(ciphertext, 0, packed, IV_BYTES, ciphertext.length);
            return new EncryptedValue(packed, activeVersion);
        } catch (GeneralSecurityException ex) {
            throw new IllegalStateException("Encryption failed", ex);
        }
    }

    public String decrypt(byte[] packed, short keyVersion, String table, String column, String rowId) {
        SecretKeySpec key = keyRing.get(keyVersion);
        if (key == null) {
            throw new IllegalStateException("Unknown encryption key version: " + keyVersion);
        }
        if (packed == null || packed.length <= IV_BYTES) {
            throw new IllegalArgumentException("Invalid ciphertext payload.");
        }
        byte[] iv = Arrays.copyOfRange(packed, 0, IV_BYTES);
        byte[] ciphertext = Arrays.copyOfRange(packed, IV_BYTES, packed.length);
        byte[] aad = buildAad(table, column, rowId);

        try {
            Cipher cipher = Cipher.getInstance(TRANSFORMATION);
            cipher.init(Cipher.DECRYPT_MODE, key, new GCMParameterSpec(TAG_BITS, iv));
            cipher.updateAAD(aad);
            byte[] plainBytes = cipher.doFinal(ciphertext);
            return new String(plainBytes, StandardCharsets.UTF_8);
        } catch (GeneralSecurityException ex) {
            throw new IllegalStateException("Decryption failed (integrity check or key mismatch).", ex);
        }
    }

    private static byte[] buildAad(String table, String column, String rowId) {
        return (table + ":" + column + ":" + rowId).getBytes(StandardCharsets.UTF_8);
    }

    public record EncryptedValue(byte[] ciphertext, short keyVersion) {}
}
