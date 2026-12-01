package com.Sonic853.OpenGit.utils;

import android.security.keystore.KeyGenParameterSpec;
import android.security.keystore.KeyProperties;
import android.util.Base64;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.KeyStore;
import java.util.Arrays;
import javax.crypto.Cipher;
import javax.crypto.KeyGenerator;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;

/** Encrypts stored credentials with a non-exportable Android Keystore key. */
public final class CredentialCipher {
    private static final String ALIAS = "OpenGitLite.local-credentials.v1";
    private static final int IV_BYTES = 12;

    private static synchronized SecretKey key(boolean create) throws Exception {
        KeyStore store = KeyStore.getInstance("AndroidKeyStore");
        store.load(null);
        SecretKey key = (SecretKey) store.getKey(ALIAS, null);
        if (key != null) return key;
        if (!create) throw new GeneralSecurityException("找不到设备凭证密钥");
        KeyGenerator generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore");
        generator.init(new KeyGenParameterSpec.Builder(ALIAS,
                KeyProperties.PURPOSE_ENCRYPT | KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256).build());
        return generator.generateKey();
    }

    static String seal(byte[] plain, String purpose) {
        try {
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.ENCRYPT_MODE, key(true));
            cipher.updateAAD(purpose.getBytes(StandardCharsets.UTF_8));
            byte[] iv = cipher.getIV();
            if (iv.length != IV_BYTES) throw new GeneralSecurityException("IV");
            byte[] encrypted = cipher.doFinal(plain);
            byte[] packet = Arrays.copyOf(iv, iv.length + encrypted.length);
            System.arraycopy(encrypted, 0, packet, iv.length, encrypted.length);
            return Base64.encodeToString(packet, Base64.NO_WRAP);
        } catch (Exception e) {
            throw new IllegalStateException("无法用设备密钥保存凭证", e);
        }
    }

    static byte[] open(String sealed, String purpose) {
        try {
            byte[] packet = Base64.decode(sealed, Base64.NO_WRAP);
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.DECRYPT_MODE, key(false), new GCMParameterSpec(128, packet, 0, IV_BYTES));
            cipher.updateAAD(purpose.getBytes(StandardCharsets.UTF_8));
            return cipher.doFinal(packet, IV_BYTES, packet.length - IV_BYTES);
        } catch (Exception e) {
            throw new IllegalStateException("无法解密凭证，请重新输入密码或导入密钥", e);
        }
    }

    public static String sealPassword(String password) {
        return sealText(password, "password");
    }

    public static String openPassword(String sealed) {
        return openText(sealed, "password");
    }

    static String sealText(String value, String purpose) {
        if (value == null || value.isEmpty()) return null;
        byte[] bytes = value.getBytes(StandardCharsets.UTF_8);
        try {
            return seal(bytes, purpose);
        } finally {
            Arrays.fill(bytes, (byte) 0);
        }
    }

    static String openText(String sealed, String purpose) {
        if (sealed == null) return "";
        byte[] bytes = open(sealed, purpose);
        try {
            return new String(bytes, StandardCharsets.UTF_8);
        } finally {
            Arrays.fill(bytes, (byte) 0);
        }
    }
}
