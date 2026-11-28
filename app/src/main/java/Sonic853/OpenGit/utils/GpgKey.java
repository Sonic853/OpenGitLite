package com.Sonic853.OpenGit.utils;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Date;
import java.util.List;
import java.util.concurrent.TimeUnit;
import org.bouncycastle.bcpg.ArmoredOutputStream;
import org.bouncycastle.bcpg.HashAlgorithmTags;
import org.bouncycastle.bcpg.PublicKeyPacket;
import org.bouncycastle.bcpg.sig.KeyFlags;
import org.bouncycastle.openpgp.PGPException;
import org.bouncycastle.openpgp.PGPKeyPair;
import org.bouncycastle.openpgp.PGPSignature;
import org.bouncycastle.openpgp.api.KeyPairGeneratorCallback;
import org.bouncycastle.openpgp.api.OpenPGPCertificate;
import org.bouncycastle.openpgp.api.OpenPGPCertificate.OpenPGPComponentKey;
import org.bouncycastle.openpgp.api.OpenPGPKey;
import org.bouncycastle.openpgp.api.OpenPGPKey.OpenPGPSecretKey;
import org.bouncycastle.openpgp.api.OpenPGPKeyGenerator;
import org.bouncycastle.openpgp.api.SignatureParameters;
import org.bouncycastle.openpgp.api.bc.BcOpenPGPApi;
import org.bouncycastle.openpgp.api.exception.KeyPassphraseException;
import org.bouncycastle.openpgp.operator.PGPKeyPairGenerator;

/** An OpenPGP secret keyring, including its user IDs, certifications and subkeys. */
public final class GpgKey extends LocalKey {
    private static final BcOpenPGPApi PGP = new BcOpenPGPApi();
    private static final String PURPOSE = "OpenPGP secret key";
    private static final long VALIDITY_SECONDS = TimeUnit.DAYS.toSeconds(5 * 365);
    /** Null follows the first usable signing subkey, then the primary key. */
    public final String signingFingerprint;

    public enum Algorithm implements KeyPairGeneratorCallback {
        ED25519("Ed25519", 0), RSA_3072("RSA 3072", 3072), RSA_4096("RSA 4096", 4096);

        private final String label;
        private final int bits;

        Algorithm(String label, int bits) { this.label = label; this.bits = bits; }
        @Override public String toString() { return label; }
        @Override public PGPKeyPair generateFrom(PGPKeyPairGenerator generator) throws PGPException {
            return this == ED25519 ? generator.generateLegacyEd25519KeyPair() : generator.generateRsaKeyPair(bits);
        }
    }

    public record SigningChoice(String fingerprint, boolean primary) {}

    public GpgKey(String name, String ciphertext) { this(name, ciphertext, null); }

    public GpgKey(String name, String ciphertext, String signingFingerprint) {
        super(name, ciphertext);
        this.signingFingerprint = signingFingerprint;
    }

    public GpgKey withSigningFingerprint(String fingerprint) { return new GpgKey(name, ciphertext, fingerprint); }

    @Override String cacheKey() {
        // Imported subkeys can have different passphrases.
        return signingFingerprint == null ? super.cacheKey() : super.cacheKey() + ":" + signingFingerprint;
    }

    public static GpgKey generate(Algorithm algorithm, String name, String userId, String passphrase)
            throws PGPException, IOException {
        return generate(algorithm, null, name, userId, passphrase);
    }

    public static GpgKey generate(Algorithm primary, Algorithm signingSubkey, String name, String userId, String passphrase)
            throws PGPException, IOException {
        if (userId.trim().isEmpty()) throw new IOException("请填写 GPG 用户标识");
        SignatureParameters.Callback primaryFlags = SignatureParameters.Callback.Util.modifyHashedSubpackets(packets -> {
            packets.setKeyFlags(false, signingSubkey == null ? KeyFlags.CERTIFY_OTHER | KeyFlags.SIGN_DATA : KeyFlags.CERTIFY_OTHER);
            packets.setPreferredHashAlgorithms(false, new int[]{HashAlgorithmTags.SHA512, HashAlgorithmTags.SHA384, HashAlgorithmTags.SHA256});
            // Carry the generator's five-year validity on the v4 user ID certification as well.
            packets.setKeyExpirationTime(false, VALIDITY_SECONDS);
            return packets;
        });
        char[] secret = passphrase == null || passphrase.isEmpty() ? null : passphrase.toCharArray();
        try {
            // V4 certificates and iterated CFB secret-key protection interoperate with GnuPG 2.x.
            OpenPGPKeyGenerator.WithPrimaryKey builder = PGP.generateKey(PublicKeyPacket.VERSION_4, new Date(), false)
                    .withPrimaryKey(primary, primaryFlags).addUserId(userId, primaryFlags);
            if (signingSubkey != null) {
                // addSigningSubkey binds the SIGN_DATA key and embeds its cross-signature over the primary.
                builder.addSigningSubkey(signingSubkey, params -> params.setSignatureHashAlgorithm(HashAlgorithmTags.SHA512)
                        .setHashedSubpacketsFunction(packets -> {
                            packets.setKeyExpirationTime(false, VALIDITY_SECONDS);
                            return packets;
                        }), params -> params.setSignatureHashAlgorithm(HashAlgorithmTags.SHA512));
            }
            return store(name, builder.build(secret));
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
        signingKey(ring, null);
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

    private static List<OpenPGPSecretKey> usableSigners(OpenPGPKey ring) {
        List<OpenPGPSecretKey> signers = new ArrayList<>();
        OpenPGPSecretKey primary = null;
        for (OpenPGPComponentKey candidate : ring.getSigningKeys()) {
            OpenPGPSecretKey secret = ring.getSecretKey(candidate);
            if (secret == null || secret.getPGPSecretKey().isPrivateKeyEmpty() || secret.getPGPSecretKey().isExternalKey()
                    || !PGP.getImplementation().policy().isAcceptablePublicKey(candidate.getPGPPublicKey())) continue;
            if (secret.isPrimaryKey()) primary = secret;
            else signers.add(secret);
        }
        if (primary != null) signers.add(primary);
        return signers;
    }

    public List<SigningChoice> signingChoices() throws IOException {
        List<SigningChoice> choices = new ArrayList<>();
        for (OpenPGPSecretKey key : usableSigners(ring())) {
            choices.add(new SigningChoice(key.getKeyIdentifier().toString(), key.isPrimaryKey()));
        }
        return choices;
    }

    private static OpenPGPSecretKey signingKey(OpenPGPKey ring, String fingerprint) throws IOException {
        for (OpenPGPSecretKey key : usableSigners(ring)) {
            if (fingerprint == null || fingerprint.equals(key.getKeyIdentifier().toString())) return key;
        }
        if (fingerprint != null) throw new IOException("指定的 GPG 签名密钥已不可用，请重新选择");
        throw new IOException("GPG 密钥中没有有效且可用的签名私钥");
    }

    boolean canUnlock(String passphrase) throws IOException {
        OpenPGPSecretKey key = signingKey(ring(), signingFingerprint);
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
        return signIfUnlocked(token.getBytes(StandardCharsets.UTF_8), passphrase);
    }

    byte[] sign(byte[] data, String passphrase) throws IOException {
        byte[] signature = signIfUnlocked(data, passphrase);
        if (signature == null) throw new IOException("请先解锁 GPG 签名私钥");
        return signature;
    }

    private byte[] signIfUnlocked(byte[] data, String passphrase) throws IOException {
        OpenPGPSecretKey key = signingKey(ring(), signingFingerprint);
        if (key.isLocked() && passphrase == null) return null;
        char[] secret = passphrase == null ? null : passphrase.toCharArray();
        try {
            // Git/GnuPG 2.x cannot verify OpenPGP SHA3 hashes advertised by some certificates.
            PGPSignature signature = PGP.createDetachedSignature()
                    .addSigningKey(key, secret, params -> params.setSignatureHashAlgorithm(HashAlgorithmTags.SHA512))
                    .sign(new ByteArrayInputStream(data)).get(0).getSignature();
            return armor(signature::encode);
        } catch (PGPException e) {
            if (key.isLocked() && e instanceof KeyPassphraseException) return null;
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
