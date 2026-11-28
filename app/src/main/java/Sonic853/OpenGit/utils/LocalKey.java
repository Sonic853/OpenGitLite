package com.Sonic853.OpenGit.utils;

import com.jcraft.jsch.JSch;
import com.jcraft.jsch.JSchException;
import com.jcraft.jsch.KeyPair;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;

/** The credential editor imports key bytes; path-based SSH callers may still supply an external identity. */
public final class LocalKey {
    private static final int MAX_KEY_BYTES = 64 * 1024;

    public enum Algorithm {
        ECDSA_P256(KeyPair.ECDSA, 256),
        ECDSA_P384(KeyPair.ECDSA, 384),
        ECDSA_P521(KeyPair.ECDSA, 521),
        RSA_2048(KeyPair.RSA, 2048),
        RSA_3072(KeyPair.RSA, 3072),
        RSA_4096(KeyPair.RSA, 4096);

        private final int type;
        private final int bits;

        Algorithm(int type, int bits) {
            this.type = type;
            this.bits = bits;
        }

        public String suggestedName(boolean signing) {
            return (signing ? "git_signing_" : "id_") + (type == KeyPair.ECDSA ? "ecdsa" : "rsa");
        }

        @Override
        public String toString() {
            return (type == KeyPair.ECDSA ? "ECDSA P-" : "RSA ") + bits;
        }
    }

    public final String name;
    public final String ciphertext;

    public LocalKey(String name, String ciphertext) {
        this.name = name;
        this.ciphertext = ciphertext;
    }

    public String exportName(boolean publicKey) {
        String filename = new File(name.replace('\\', '/')).getName().replaceAll("\\p{Cntrl}", "_");
        if (filename.isEmpty() || filename.equals(".") || filename.equals("..")) filename = "ssh_key";
        return publicKey ? filename + ".pub" : filename;
    }

    public static LocalKey generate(String name, String comment) throws JSchException, IOException {
        return generate(Algorithm.ECDSA_P256, name, comment, "");
    }

    public static LocalKey generate(Algorithm algorithm, String name, String comment, String passphrase)
            throws JSchException, IOException {
        KeyPair pair = KeyPair.genKeyPair(new JSch(), algorithm.type, algorithm.bits);
        byte[] secret = passphrase == null || passphrase.isEmpty() ? null : passphrase.getBytes(StandardCharsets.UTF_8);
        try {
            pair.setPublicKeyComment(comment);
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            pair.writeOpenSSHv1PrivateKey(out, secret);
            if (out.size() > MAX_KEY_BYTES) throw new IOException("密钥文件超过 64 KiB，请缩短公钥注释");
            return fromBytes(name, out.toByteArray(), false);
        } finally {
            if (secret != null) Arrays.fill(secret, (byte) 0);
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
                if (out.size() + count > MAX_KEY_BYTES) throw new IOException("密钥文件超过 64 KiB");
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
