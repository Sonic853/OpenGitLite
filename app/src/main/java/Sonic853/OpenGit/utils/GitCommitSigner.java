package com.Sonic853.OpenGit.utils;

import android.util.Base64;
import com.jcraft.jsch.JSchException;
import com.jcraft.jsch.KeyPair;
import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Collections;
import java.util.Map;
import java.util.WeakHashMap;
import org.eclipse.jgit.lib.GpgConfig;
import org.eclipse.jgit.lib.GpgSignature;
import org.eclipse.jgit.lib.PersonIdent;
import org.eclipse.jgit.lib.Repository;
import org.eclipse.jgit.lib.Signer;
import org.eclipse.jgit.lib.Signers;
import org.eclipse.jgit.transport.CredentialsProvider;

/** Signs Git's exact commit bytes with the key selected for this repository. */
final class GitCommitSigner implements Signer {
    private static final byte[] MAGIC = "SSHSIG".getBytes(StandardCharsets.US_ASCII);
    private static final GitCommitSigner INSTANCE = new GitCommitSigner();
    private final Map<Repository, LocalKey> keys = Collections.synchronizedMap(new WeakHashMap<>());

    static {
        Signers.set(GpgConfig.GpgFormat.SSH, INSTANCE);
        Signers.set(GpgConfig.GpgFormat.OPENPGP, INSTANCE);
    }

    /** Merge and pull create their own CommitCommand. Scope the signer to this open repository
     * and enable it in memory; a path or signingKey from .git/config can never select a device key. */
    static void configure(Repository repo, LocalKey key) {
        INSTANCE.keys.put(repo, key);
        repo.getConfig().setString("gpg", null, "format", key instanceof GpgKey ? "openpgp" : "ssh");
        repo.getConfig().setBoolean("commit", null, "gpgSign", true);
    }

    static boolean supportsSshKey(KeyPair pair) {
        return switch (pair.getKeyType()) {
            case KeyPair.RSA, KeyPair.ECDSA, KeyPair.ED25519 -> true;
            default -> false;
        };
    }

    @Override
    public boolean canLocateSigningKey(Repository repo, GpgConfig config, PersonIdent signer,
            String signingKey, CredentialsProvider credentials) {
        return keys.containsKey(repo);
    }

    @Override
    public GpgSignature sign(Repository repo, GpgConfig config, byte[] data, PersonIdent signer,
            String signingKey, CredentialsProvider credentials) throws IOException {
        LocalKey key = keys.get(repo);
        if (key == null) throw new IOException("此仓库未选择签名私钥");
        if (key instanceof GpgKey gpg) return new GpgSignature(gpg.sign(data, CredentialStorage.getPassphrase(key)));
        try {
            KeyPair pair = key.load();
            try {
                if (pair.isEncrypted() && !pair.decrypt(CredentialStorage.getPassphrase(key))) {
                    throw new IOException("请先解锁 SSH 签名私钥");
                }
                if (!supportsSshKey(pair)) throw new IOException("不支持此 SSH 签名密钥类型");
                ByteArrayOutputStream payload = new ByteArrayOutputStream();
                DataOutputStream signed = new DataOutputStream(payload);
                signed.write(MAGIC);
                writeDomain(signed);
                writeString(signed, MessageDigest.getInstance("SHA-512").digest(data));
                byte[] signature = pair.getKeyType() == KeyPair.RSA
                        ? pair.getSignature(payload.toByteArray(), "rsa-sha2-512")
                        : pair.getSignature(payload.toByteArray());
                if (signature == null) throw new IOException("无法用此密钥签名");

                ByteArrayOutputStream blob = new ByteArrayOutputStream();
                DataOutputStream out = new DataOutputStream(blob);
                out.write(MAGIC);
                out.writeInt(1);
                writeString(out, pair.getPublicKeyBlob());
                writeDomain(out);
                writeString(out, signature);
                String armored = "-----BEGIN SSH SIGNATURE-----\n"
                        + Base64.encodeToString(blob.toByteArray(), Base64.DEFAULT)
                        + "-----END SSH SIGNATURE-----";
                return new GpgSignature(armored.getBytes(StandardCharsets.US_ASCII));
            } finally {
                pair.dispose();
            }
        } catch (JSchException | NoSuchAlgorithmException | IllegalStateException e) {
            throw new IOException("无法读取 SSH 签名私钥或完成签名", e);
        }
    }

    private static void writeDomain(DataOutputStream out) throws IOException {
        writeString(out, "git".getBytes(StandardCharsets.US_ASCII));
        out.writeInt(0); // reserved SSH string
        writeString(out, "sha512".getBytes(StandardCharsets.US_ASCII));
    }

    private static void writeString(DataOutputStream out, byte[] bytes) throws IOException {
        out.writeInt(bytes.length);
        out.write(bytes);
    }
}
