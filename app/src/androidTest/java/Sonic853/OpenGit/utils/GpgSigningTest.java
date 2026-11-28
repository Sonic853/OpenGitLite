package com.Sonic853.OpenGit.utils;

import androidx.test.platform.app.InstrumentationRegistry;
import com.Sonic853.OpenGit.data.LocalCredential;
import com.Sonic853.OpenGit.data.Project;
import java.io.ByteArrayInputStream;
import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.Date;
import java.util.Iterator;
import java.util.List;
import java.util.concurrent.TimeUnit;
import org.bouncycastle.bcpg.HashAlgorithmTags;
import org.bouncycastle.bcpg.PublicKeyPacket;
import org.bouncycastle.bcpg.sig.KeyFlags;
import org.bouncycastle.openpgp.PGPPublicKey;
import org.bouncycastle.openpgp.PGPPublicKeyRing;
import org.bouncycastle.openpgp.PGPSignature;
import org.bouncycastle.openpgp.PGPSignatureList;
import org.bouncycastle.openpgp.PGPUtil;
import org.bouncycastle.openpgp.api.SignatureParameters;
import org.bouncycastle.openpgp.api.bc.BcOpenPGPApi;
import org.bouncycastle.openpgp.bc.BcPGPObjectFactory;
import org.bouncycastle.openpgp.operator.bc.BcPGPContentVerifierBuilderProvider;
import org.eclipse.jgit.api.Git;
import org.eclipse.jgit.api.errors.JGitInternalException;
import org.eclipse.jgit.revwalk.RevCommit;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import static org.junit.Assert.*;

public class GpgSigningTest {
    @Rule public TemporaryFolder temp = new TemporaryFolder(InstrumentationRegistry.getInstrumentation().getTargetContext().getCacheDir());
    private static final String UID = "手机 <phone@example.invalid>";

    @Test
    public void protectedBackupAndPublicArmorRoundTrip() throws Exception {
        String phrase = " 密码 with spaces ";
        GpgKey key = GpgKey.generate(GpgKey.Algorithm.ED25519, "mobile.asc", UID, phrase);
        byte[] backup = key.privateBytes();
        assertTrue(new String(backup, StandardCharsets.US_ASCII).startsWith("-----BEGIN PGP PRIVATE KEY BLOCK-----"));
        GpgKey restored = GpgKey.read("restored.gpg", new ByteArrayInputStream(backup));
        assertFalse(restored.canUnlock(null));
        assertFalse(restored.canUnlock(phrase.trim()));
        assertTrue(restored.canUnlock(phrase));
        assertEquals("restored.pub.asc", restored.exportName(true));
        byte[] pub = CredentialStorage.publicKey(restored);
        assertTrue(KeyShareProvider.publicText(pub).startsWith("-----BEGIN PGP PUBLIC KEY BLOCK-----"));
        assertTrue(KeyShareProvider.publicText(pub).endsWith("-----END PGP PUBLIC KEY BLOCK-----"));
        PGPPublicKeyRing certificate = (PGPPublicKeyRing) packet(pub);
        assertEquals(1, certificate.size());
        assertTrue(restored.signingChoices().get(0).primary());
        assertEquals(UID, certificate.getPublicKey().getUserIDs().next());
        assertArrayEquals(key.publicBytes(), pub);
        try {
            GpgKey.read("only-public.asc", new ByteArrayInputStream(pub));
            fail("Public certificates cannot sign");
        } catch (IOException expected) {}
        try {
            restored.sign(new byte[]{1}, null);
            fail("Locked key signed without a passphrase");
        } catch (IOException expected) {}
        assertNotNull(packet(restored.sign(new byte[]{1}, phrase)));
    }

    @Test
    public void optionalSubkeyIsCrossCertifiedAndSurvivesProtectedBackup() throws Exception {
        String phrase = "subkey passphrase";
        GpgKey key = GpgKey.generate(GpgKey.Algorithm.ED25519, GpgKey.Algorithm.ED25519, "split.asc", UID, phrase);
        GpgKey restored = GpgKey.read("restored.asc", new ByteArrayInputStream(key.privateBytes()));
        PGPPublicKeyRing certificate = (PGPPublicKeyRing) packet(restored.publicBytes());
        assertEquals(2, certificate.size());
        Iterator<PGPPublicKey> keys = certificate.getPublicKeys();
        PGPPublicKey primary = keys.next(), subkey = keys.next();
        assertEquals(KeyFlags.CERTIFY_OTHER, primary.getSignaturesForID(UID).next().getHashedSubPackets().getKeyFlags());
        PGPSignature binding = subkey.getSignaturesOfType(PGPSignature.SUBKEY_BINDING).next();
        assertEquals(KeyFlags.SIGN_DATA, binding.getHashedSubPackets().getKeyFlags());
        assertEquals(TimeUnit.DAYS.toSeconds(5 * 365), binding.getHashedSubPackets().getKeyExpirationTime());
        BcPGPContentVerifierBuilderProvider verifier = new BcPGPContentVerifierBuilderProvider();
        binding.init(verifier, primary);
        assertTrue(binding.verifyCertification(primary, subkey));
        PGPSignature backSignature = binding.getHashedSubPackets().getEmbeddedSignatures().get(0);
        assertEquals(PGPSignature.PRIMARYKEY_BINDING, backSignature.getSignatureType());
        backSignature.init(verifier, subkey);
        assertTrue(backSignature.verifyCertification(primary, subkey));
        List<GpgKey.SigningChoice> choices = restored.signingChoices();
        assertEquals(1, choices.size());
        assertFalse(choices.get(0).primary());
        assertEquals(subkey.getKeyIdentifier().toString(), choices.get(0).fingerprint());
        assertNull(restored.signVerificationToken("challenge", "wrong"));
        PGPSignature proof = signature(restored.signVerificationToken("challenge", phrase));
        assertEquals(subkey.getKeyID(), proof.getKeyID());
        proof.init(verifier, subkey);
        proof.update("challenge".getBytes(StandardCharsets.UTF_8));
        assertTrue(proof.verify());
    }

    @Test
    public void verificationProofSignsOnlyTheLiteralToken() throws Exception {
        String token = "3141592653589793238462643383279502884197169399375105820974944592";
        GpgKey key = GpgKey.generate(GpgKey.Algorithm.ED25519, "verification.asc", UID, "test passphrase");
        assertNull(key.signVerificationToken(token, null));
        assertNull(key.signVerificationToken(token, "wrong"));
        byte[] proof = key.signVerificationToken(token, "test passphrase");
        String armor = new String(proof, StandardCharsets.US_ASCII).trim();
        assertTrue(armor.startsWith("-----BEGIN PGP SIGNATURE-----"));
        assertTrue(armor.endsWith("-----END PGP SIGNATURE-----"));
        PGPSignature signature = signature(proof);
        assertEquals(PGPSignature.BINARY_DOCUMENT, signature.getSignatureType());
        PGPPublicKeyRing certificate = (PGPPublicKeyRing) packet(key.publicBytes());
        for (String message : new String[]{token, token + "\n", token.substring(1)}) {
            signature.init(new BcPGPContentVerifierBuilderProvider(), certificate.getPublicKey(signature.getKeyID()));
            signature.update(message.getBytes(StandardCharsets.UTF_8));
            assertEquals(token.equals(message), signature.verify());
        }
    }

    @Test
    public void selectedImportedSubkeySignsBothCommitAndVerificationToken() throws Exception {
        LocalCredential profile = new LocalCredential();
        profile.author = "手机";
        profile.email = "phone@example.invalid";
        profile.signingMode = LocalCredential.SigningMode.GPG;
        SignatureParameters.Callback certifyAndSign = SignatureParameters.Callback.Util.modifyHashedSubpackets(packets -> {
            packets.setKeyFlags(false, KeyFlags.CERTIFY_OTHER | KeyFlags.SIGN_DATA);
            return packets;
        });
        byte[] secretRing = new BcOpenPGPApi().generateKey(PublicKeyPacket.VERSION_4, new Date(), false)
                .withPrimaryKey(GpgKey.Algorithm.ED25519, certifyAndSign).addUserId(UID, certifyAndSign)
                .addSigningSubkey(GpgKey.Algorithm.ED25519).addSigningSubkey(GpgKey.Algorithm.ED25519)
                .addEncryptionSubkey(generator -> generator.generateLegacyX25519KeyPair())
                .build().getPGPSecretKeyRing().getEncoded();
        GpgKey imported = GpgKey.read("multi.pgp", new ByteArrayInputStream(secretRing));
        List<GpgKey.SigningChoice> choices = imported.signingChoices();
        assertEquals(3, choices.size());
        PGPPublicKeyRing certificate = (PGPPublicKeyRing) packet(imported.publicBytes());
        String token = "token";
        PGPSignature auto = signature(imported.signVerificationToken(token, null));
        assertFalse(choices.get(0).primary());
        assertEquals(choices.get(0).fingerprint(), certificate.getPublicKey(auto.getKeyID()).getKeyIdentifier().toString());
        assertTrue(choices.get(2).primary());
        GpgKey pinnedPrimary = imported.withSigningFingerprint(choices.get(2).fingerprint());
        assertEquals(certificate.getPublicKey().getKeyID(), signature(pinnedPrimary.signVerificationToken(token, null)).getKeyID());
        String second = choices.get(1).fingerprint();
        profile.gpgSigningKey = imported.withSigningFingerprint(second);
        PGPSignature proof = signature(profile.gpgSigningKey.signVerificationToken(token, null));
        PGPPublicKey signer = certificate.getPublicKey(proof.getKeyID());
        assertEquals(second, signer.getKeyIdentifier().toString());
        proof.init(new BcPGPContentVerifierBuilderProvider(), signer);
        proof.update(token.getBytes(StandardCharsets.UTF_8));
        assertTrue(proof.verify());
        File work = temp.newFolder("signed");
        Project project = new Project(1, "repo", "", work.getPath(), Project.STATE_CLONED,
                Project.DEFAULT, new LocalCredential(), profile);
        try (Git git = Git.init().setDirectory(work).call()) {
            Files.write(new File(work, "file").toPath(), new byte[]{1});
            git.add().addFilepattern(".").call();
            RevCommit commit = GitUtils.commit(project, "签名\n\nsecond line");
            String raw = new String(git.getRepository().open(commit).getBytes(), StandardCharsets.UTF_8);
            assertTrue(raw.contains("\ngpgsig -----BEGIN PGP SIGNATURE-----\n"));
            byte[] payload = raw.replaceFirst("(?m)^gpgsig [^\\n]*(?:\\n [^\\n]*)*\\n", "").getBytes(StandardCharsets.UTF_8);
            PGPSignature sig = signature(commit.getRawGpgSignature());
            assertEquals(HashAlgorithmTags.SHA512, sig.getHashAlgorithm());
            assertEquals(signer.getKeyID(), sig.getKeyID());
            sig.init(new BcPGPContentVerifierBuilderProvider(), signer);
            sig.update(payload);
            assertTrue(sig.verify());
            // An encryption-only subkey is present in the certificate but cannot be used to sign.
            PGPPublicKey encryptionOnly = null;
            for (PGPPublicKey candidate : certificate) if (candidate.isEncryptionKey()) encryptionOnly = candidate;
            assertNotNull(encryptionOnly);
            GpgKey unavailable = imported.withSigningFingerprint(encryptionOnly.getKeyIdentifier().toString());
            assertThrows(IOException.class, () -> unavailable.signVerificationToken(token, null));
            Files.write(new File(work, "file").toPath(), new byte[]{2});
            git.add().addFilepattern(".").call();
            profile.gpgSigningKey = unavailable;
            JGitInternalException failed = assertThrows(JGitInternalException.class, () -> GitUtils.commit(project, "unavailable signer"));
            assertTrue(failed.getCause() instanceof IOException);
            profile.gpgSigningKey = null;
            assertThrows(IOException.class, () -> GitUtils.commit(project, "missing GPG key"));
            assertEquals(commit.getId(), git.getRepository().resolve("HEAD"));
        }
    }

    private static PGPSignature signature(byte[] armored) throws IOException {
        return ((PGPSignatureList) packet(armored)).get(0);
    }

    private static Object packet(byte[] armored) throws IOException {
        return new BcPGPObjectFactory(PGPUtil.getDecoderStream(new ByteArrayInputStream(armored))).nextObject();
    }
}
