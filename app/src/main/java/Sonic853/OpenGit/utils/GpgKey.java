package com.Sonic853.OpenGit.utils;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Date;
import java.util.List;
import java.util.concurrent.TimeUnit;
import org.bouncycastle.bcpg.ArmoredOutputStream;
import org.bouncycastle.bcpg.HashAlgorithmTags;
import org.bouncycastle.bcpg.PublicKeyPacket;
import org.bouncycastle.bcpg.sig.KeyFlags;
import org.bouncycastle.openpgp.PGPException;
import org.bouncycastle.openpgp.PGPSignature;
import org.bouncycastle.openpgp.api.OpenPGPCertificate;
import org.bouncycastle.openpgp.api.OpenPGPCertificate.OpenPGPComponentKey;
import org.bouncycastle.openpgp.api.OpenPGPKey;
import org.bouncycastle.openpgp.api.OpenPGPKey.OpenPGPSecretKey;
import org.bouncycastle.openpgp.api.SignatureParameters;
import org.bouncycastle.openpgp.api.bc.BcOpenPGPApi;

/** An OpenPGP secret keyring, including its user IDs, certifications and subkeys. */
public final class GpgKey extends LocalKey {
    private static final BcOpenPGPApi PGP = new BcOpenPGPApi();
    private static final String PURPOSE = "OpenPGP secret key";

    public enum Algorithm {
        ED25519("Ed25519", 0), RSA_3072("RSA 3072", 3072), RSA_4096("RSA 4096", 4096);

        private final String label;
        private final int bits;

        Algorithm(String label, int bits) { this.label = label; this.bits = bits; }
        @Override public String toString() { return label; }
    }

    public GpgKey(String name, String ciphertext) { super(name, ciphertext); }

    public static GpgKey generate(Algorithm algorithm, String name, String userId, String passphrase)
            throws PGPException, IOException {
        if (userId.trim().isEmpty()) throw new IOException("请填写 GPG 用户标识");
        SignatureParameters.Callback signingFlags = SignatureParameters.Callback.Util.modifyHashedSubpackets(packets -> {
            packets.setKeyFlags(false, KeyFlags.CERTIFY_OTHER | KeyFlags.SIGN_DATA);
            packets.setPreferredHashAlgorithms(false, new int[]{HashAlgorithmTags.SHA512, HashAlgorithmTags.SHA384, HashAlgorithmTags.SHA256});
            // Carry the generator's five-year validity on the v4 user ID certification as well.
            packets.setKeyExpirationTime(false, TimeUnit.DAYS.toSeconds(5 * 365));
            return packets;
        });
        char[] secret = passphrase == null || passphrase.isEmpty() ? null : passphrase.toCharArray();
        try {
            // V4 certificates and iterated CFB secret-key protection interoperate with GnuPG 2.x.
            OpenPGPKey ring = PGP.generateKey(PublicKeyPacket.VERSION_4, new Date(), false)
                    .withPrimaryKey(generator -> algorithm == Algorithm.ED25519
                            ? generator.generateLegacyEd25519KeyPair() : generator.generateRsaKeyPair(algorithm.bits), signingFlags)
                    .addUserId(userId, signingFlags).build(secret);
            return store(name, ring);
        } finally {
            if (secret != null) Arrays.fill(secret, '\0');
        }
    }

    public static GpgKey read(String name, InputStream input) throws IOException {
        byte[] bytes = readBytes(input);
        try {
            List<OpenPGPCertificate> rings = PGP.readKeyOrCertificate().parseKeysOrCertificates(bytes);
            if (rings.size() != 1) throw new IOException("请选择单个 GPG 私钥文件");
            if (!(rings.get(0) instanceof OpenPGPKey key)) throw new IOException("所选文件只有 GPG 公钥，签名需要私钥");
            return store(name, key);
        } finally {
            Arrays.fill(bytes, (byte) 0);
        }
    }

    private static GpgKey store(String name, OpenPGPKey ring) throws IOException {
        signingKey(ring);
        byte[] bytes = armor(ring.getPGPSecretKeyRing()::encode);
        try {
            if (bytes.length > MAX_KEY_BYTES) throw new IOException("GPG 私钥备份超过 64 KiB");
            return new GpgKey(name, CredentialCipher.seal(bytes, PURPOSE));
        } finally {
            Arrays.fill(bytes, (byte) 0);
        }
    }

    @Override public String exportName(boolean publicKey) {
        String filename = super.exportName(false).replaceFirst("(?i)\\.(asc|pgp|gpg)$", "");
        return filename + (publicKey ? ".pub.asc" : ".asc");
    }

    @Override public byte[] privateBytes() { return CredentialCipher.open(ciphertext, PURPOSE); }

    private OpenPGPKey ring() throws IOException {
        byte[] bytes = privateBytes();
        try {
            return PGP.readKeyOrCertificate().parseKey(bytes);
        } finally {
            Arrays.fill(bytes, (byte) 0);
        }
    }

    private static OpenPGPSecretKey signingKey(OpenPGPKey ring) throws IOException {
        OpenPGPSecretKey primary = null;
        for (OpenPGPComponentKey candidate : ring.getSigningKeys()) {
            OpenPGPSecretKey secret = ring.getSecretKey(candidate);
            if (secret == null || secret.getPGPSecretKey().isPrivateKeyEmpty() || secret.getPGPSecretKey().isExternalKey()
                    || !PGP.getImplementation().policy().isAcceptablePublicKey(candidate.getPGPPublicKey())) continue;
            if (!secret.isPrimaryKey()) return secret;
            primary = secret;
        }
        if (primary == null) throw new IOException("GPG 密钥中没有有效且可用的签名私钥");
        return primary;
    }

    boolean canUnlock(String passphrase) throws IOException {
        OpenPGPSecretKey key = signingKey(ring());
        if (!key.isLocked()) return true;
        if (passphrase == null) return false;
        char[] secret = passphrase.toCharArray();
        try {
            return key.isPassphraseCorrect(secret);
        } finally {
            Arrays.fill(secret, '\0');
        }
    }

    public byte[] publicBytes() throws IOException {
        return armor(ring().toCertificate().getPGPPublicKeyRing()::encode);
    }

    /** Signs the literal verification token without a trailing newline and returns an ASCII-armored detached signature. */
    byte[] signVerificationToken(String token, String passphrase) throws IOException {
        if (!canUnlock(passphrase)) return null;
        return sign(token.getBytes(StandardCharsets.UTF_8), passphrase);
    }

    byte[] sign(byte[] data, String passphrase) throws IOException {
        OpenPGPSecretKey key = signingKey(ring());
        if (key.isLocked() && passphrase == null) throw new IOException("请先解锁 GPG 签名私钥");
        char[] secret = passphrase == null ? null : passphrase.toCharArray();
        try {
            // Git/GnuPG 2.x cannot verify OpenPGP SHA3 hashes advertised by some certificates.
            PGPSignature signature = PGP.createDetachedSignature()
                    .addSigningKey(key, secret, params -> params.setSignatureHashAlgorithm(HashAlgorithmTags.SHA512))
                    .sign(new ByteArrayInputStream(data)).get(0).getSignature();
            return armor(signature::encode);
        } catch (PGPException e) {
            throw new IOException("无法完成 GPG 签名", e);
        } finally {
            if (secret != null) Arrays.fill(secret, '\0');
        }
    }

    private interface PacketWriter { void write(OutputStream out) throws IOException; }

    private static byte[] armor(PacketWriter packets) throws IOException {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (ArmoredOutputStream out = ArmoredOutputStream.builder().clearHeaders().build(bytes)) {
            packets.write(out);
        }
        return bytes.toByteArray();
    }
}
