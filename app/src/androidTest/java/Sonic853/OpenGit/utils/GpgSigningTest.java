package com.Sonic853.OpenGit.utils;

import androidx.test.platform.app.InstrumentationRegistry;
import com.Sonic853.OpenGit.data.LocalCredential;
import com.Sonic853.OpenGit.data.Project;
import java.io.ByteArrayInputStream;
import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import org.bouncycastle.bcpg.HashAlgorithmTags;
import org.bouncycastle.openpgp.PGPPublicKeyRing;
import org.bouncycastle.openpgp.PGPSignature;
import org.bouncycastle.openpgp.PGPSignatureList;
import org.bouncycastle.openpgp.PGPUtil;
import org.bouncycastle.openpgp.bc.BcPGPObjectFactory;
import org.bouncycastle.openpgp.operator.bc.BcPGPContentVerifierBuilderProvider;
import org.eclipse.jgit.api.Git;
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
    public void verificationProofSignsOnlyTheLiteralToken() throws Exception {
        String token = "3141592653589793238462643383279502884197169399375105820974944592";
        GpgKey key = GpgKey.generate(GpgKey.Algorithm.ED25519, "verification.asc", UID, "test passphrase");
        assertNull(key.signVerificationToken(token, null));
        assertNull(key.signVerificationToken(token, "wrong"));
        byte[] proof = key.signVerificationToken(token, "test passphrase");
        String armor = new String(proof, StandardCharsets.US_ASCII).trim();
        assertTrue(armor.startsWith("-----BEGIN PGP SIGNATURE-----"));
        assertTrue(armor.endsWith("-----END PGP SIGNATURE-----"));
        PGPSignature signature = ((PGPSignatureList) packet(proof)).get(0);
        assertEquals(PGPSignature.BINARY_DOCUMENT, signature.getSignatureType());
        PGPPublicKeyRing certificate = (PGPPublicKeyRing) packet(key.publicBytes());
        for (String message : new String[]{token, token + "\n", token.substring(1)}) {
            signature.init(new BcPGPContentVerifierBuilderProvider(), certificate.getPublicKey(signature.getKeyID()));
            signature.update(message.getBytes(StandardCharsets.UTF_8));
            assertEquals(token.equals(message), signature.verify());
        }
    }

    @Test
    public void actualCommitHasVerifiableDetachedOpenPgpSignature() throws Exception {
        LocalCredential profile = new LocalCredential();
        profile.author = "手机";
        profile.email = "phone@example.invalid";
        profile.signingMode = LocalCredential.SigningMode.GPG;
        profile.gpgSigningKey = GpgKey.generate(GpgKey.Algorithm.ED25519, "git.asc", UID, "");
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
            PGPSignature sig = ((PGPSignatureList) packet(commit.getRawGpgSignature())).get(0);
            assertEquals(HashAlgorithmTags.SHA512, sig.getHashAlgorithm());
            PGPPublicKeyRing certificate = (PGPPublicKeyRing) packet(profile.gpgSigningKey.publicBytes());
            sig.init(new BcPGPContentVerifierBuilderProvider(), certificate.getPublicKey(sig.getKeyID()));
            sig.update(payload);
            assertTrue(sig.verify());
            profile.gpgSigningKey = null;
            try {
                GitUtils.commit(project, "missing GPG key");
                fail("An explicit GPG selection must not fall back to unsigned commits");
            } catch (IOException expected) {
                assertEquals(commit.getId(), git.getRepository().resolve("HEAD"));
            }
        }
    }

    private static Object packet(byte[] armored) throws IOException {
        return new BcPGPObjectFactory(PGPUtil.getDecoderStream(new ByteArrayInputStream(armored))).nextObject();
    }
}
