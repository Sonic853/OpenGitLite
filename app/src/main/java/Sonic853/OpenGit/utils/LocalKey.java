package com.Sonic853.OpenGit.utils;

import com.jcraft.jsch.JSch;
import com.jcraft.jsch.JSchException;
import com.jcraft.jsch.KeyPair;
import java.io.ByteArrayOutputStream;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.Arrays;

/** The credential editor imports key bytes; path-based SSH callers may still supply an external identity. */
public final class LocalKey {
    public final String name;
    public final String ciphertext;

    public LocalKey(String name, String ciphertext) {
        this.name = name;
        this.ciphertext = ciphertext;
    }

    public static LocalKey generate(String name, String comment) throws JSchException, IOException {
        KeyPair pair = KeyPair.genKeyPair(new JSch(), KeyPair.ECDSA, 256);
        try {
            pair.setPublicKeyComment(comment);
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            pair.writeOpenSSHv1PrivateKey(out, null);
            return fromBytes(name, out.toByteArray(), false);
        } finally {
            pair.dispose();
        }
    }

    public static LocalKey read(String name, InputStream input, boolean forSigning) throws IOException, JSchException {
        return fromBytes(name, readBytes(input), forSigning);
    }

    private static LocalKey fromBytes(String name, byte[] bytes, boolean forSigning) throws JSchException {
        try {
            KeyPair pair = KeyPair.load(new JSch(), bytes, null);
            try {
                if (forSigning && !pair.isEncrypted() && !GitSshSigner.supports(pair)) {
                    throw new JSchException("不支持此 SSH 签名密钥类型");
                }
                return new LocalKey(name, CredentialCipher.seal(bytes, "SSH key"));
            } finally {
                pair.dispose();
            }
        } finally {
            Arrays.fill(bytes, (byte) 0);
        }
    }

    private static byte[] readBytes(InputStream input) throws IOException {
        if (input == null) throw new IOException("无法打开密钥文件");
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] buffer = new byte[4096];
        try {
            int count;
            while ((count = input.read(buffer)) != -1) {
                if (out.size() + count > 65536) throw new IOException("密钥文件超过 64 KiB");
                out.write(buffer, 0, count);
            }
            return out.toByteArray();
        } finally {
            Arrays.fill(buffer, (byte) 0);
        }
    }

    public byte[] privateBytes() throws IOException {
        if (ciphertext != null) return CredentialCipher.open(ciphertext, "SSH key");
        try (InputStream in = new FileInputStream(name)) {
            return readBytes(in);
        }
    }

    public KeyPair load() throws IOException, JSchException {
        if (ciphertext == null) return KeyPair.load(new JSch(), name);
        byte[] bytes = privateBytes();
        try {
            return KeyPair.load(new JSch(), bytes, null);
        } finally {
            Arrays.fill(bytes, (byte) 0);
        }
    }

    String cacheKey() {
        return ciphertext == null ? name : ciphertext;
    }
}
