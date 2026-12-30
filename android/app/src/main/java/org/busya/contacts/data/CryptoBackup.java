package org.busya.contacts.data;

import android.util.Base64;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.security.spec.KeySpec;

import javax.crypto.Cipher;
import javax.crypto.Mac;
import javax.crypto.SecretKey;
import javax.crypto.SecretKeyFactory;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.PBEKeySpec;
import javax.crypto.spec.SecretKeySpec;

public class CryptoBackup {
    private static final String HEADER = "BUSYA_ENC_V1:";
    private static final int ITERATIONS = 80000;

    public static String encrypt(String plainJson, String password) throws Exception {
        SecureRandom rnd = new SecureRandom();
        byte[] salt = new byte[16];
        byte[] iv = new byte[12];
        rnd.nextBytes(salt);
        rnd.nextBytes(iv);

        SecretKey key = deriveKey(password, salt);
        Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
        cipher.init(Cipher.ENCRYPT_MODE, key, new GCMParameterSpec(128, iv));
        byte[] ct = cipher.doFinal(plainJson.getBytes(StandardCharsets.UTF_8));

        byte[] packed = new byte[salt.length + iv.length + ct.length];
        System.arraycopy(salt, 0, packed, 0, salt.length);
        System.arraycopy(iv, 0, packed, salt.length, iv.length);
        System.arraycopy(ct, 0, packed, salt.length + iv.length, ct.length);

        return HEADER + Base64.encodeToString(packed, Base64.NO_WRAP);
    }

    public static String decrypt(String payload, String password) throws Exception {
        String trimmed = payload != null ? payload.trim() : "";
        if (!trimmed.startsWith(HEADER)) {
            throw new IllegalArgumentException("Invalid file header");
        }
        byte[] packed = Base64.decode(trimmed.substring(HEADER.length()), Base64.DEFAULT);
        if (packed.length < 44) {
            throw new IllegalArgumentException("Corrupted encrypted data");
        }
        byte[] salt = new byte[16];
        byte[] iv = new byte[12];
        byte[] ct = new byte[packed.length - 28];
        System.arraycopy(packed, 0, salt, 0, 16);
        System.arraycopy(packed, 16, iv, 0, 12);
        System.arraycopy(packed, 28, ct, 0, ct.length);

        SecretKey key = deriveKey(password, salt);
        Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
        cipher.init(Cipher.DECRYPT_MODE, key, new GCMParameterSpec(128, iv));
        byte[] pt = cipher.doFinal(ct);
        return new String(pt, StandardCharsets.UTF_8);
    }

    private static SecretKey deriveKey(String password, byte[] salt) throws Exception {
        try {
            SecretKeyFactory factory = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256");
            KeySpec spec = new PBEKeySpec(password.toCharArray(), salt, ITERATIONS, 256);
            byte[] raw = factory.generateSecret(spec).getEncoded();
            return new SecretKeySpec(raw, "AES");
        } catch (NoSuchAlgorithmException e) {
            // Fallback for Android 7.0 / 7.1 (API 24-25): RFC 2898 PBKDF2-HMAC-SHA256 via HmacSHA256
            byte[] raw = pbkdf2HmacSha256(password.getBytes(StandardCharsets.UTF_8), salt, ITERATIONS, 32);
            return new SecretKeySpec(raw, "AES");
        }
    }

    private static byte[] pbkdf2HmacSha256(byte[] passwordBytes, byte[] salt, int iterations, int dkLen) throws Exception {
        Mac mac = Mac.getInstance("HmacSHA256");
        mac.init(new SecretKeySpec(passwordBytes.length == 0 ? new byte[]{0} : passwordBytes, "HmacSHA256"));
        int hLen = 32;
        int blocks = (dkLen + hLen - 1) / hLen;
        byte[] out = new byte[dkLen];
        byte[] saltBlock = new byte[salt.length + 4];
        System.arraycopy(salt, 0, saltBlock, 0, salt.length);

        for (int b = 1; b <= blocks; b++) {
            saltBlock[salt.length] = (byte) (b >>> 24);
            saltBlock[salt.length + 1] = (byte) (b >>> 16);
            saltBlock[salt.length + 2] = (byte) (b >>> 8);
            saltBlock[salt.length + 3] = (byte) b;

            byte[] u = mac.doFinal(saltBlock);
            byte[] t = u.clone();
            for (int i = 1; i < iterations; i++) {
                u = mac.doFinal(u);
                for (int k = 0; k < hLen; k++) {
                    t[k] ^= u[k];
                }
            }
            int offset = (b - 1) * hLen;
            int copyLen = Math.min(hLen, dkLen - offset);
            System.arraycopy(t, 0, out, offset, copyLen);
        }
        return out;
    }

    public static String sha256(String input) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            byte[] hash = md.digest(input.getBytes(StandardCharsets.UTF_8));
            StringBuilder sb = new StringBuilder();
            for (byte b : hash) sb.append(String.format("%02x", b));
            return sb.toString();
        } catch (Exception e) {
            return input;
        }
    }
}
