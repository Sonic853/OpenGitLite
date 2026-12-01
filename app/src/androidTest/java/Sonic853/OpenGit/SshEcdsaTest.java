package com.Sonic853.OpenGit;

import com.Sonic853.OpenGit.compat.SshExecChannel;
import com.jcraft.jsch.ChannelExec;
import com.jcraft.jsch.JSch;
import com.jcraft.jsch.KeyPair;
import com.jcraft.jsch.Signature;
import java.nio.charset.StandardCharsets;
import org.junit.Test;
import static org.junit.Assert.*;

public class SshEcdsaTest {
    @Test public void acceptsAClosedExecChannelOnlyIfItReportedAnExitStatus() {
        assertFalse(SshExecChannel.hasStarted(new ChannelExec()));
        assertTrue(SshExecChannel.hasStarted(new ChannelExec() {
            @Override public int getExitStatus() { return 0; }
        }));
        assertTrue(SshExecChannel.hasStarted(new ChannelExec() {
            @Override public int getExitStatus() { return 1; }
        }));
    }

    @Test
    public void jschSignsAndVerifiesOnAllThreeSshCurves() throws Exception {
        byte[] message = "OpenGit SSH".getBytes(StandardCharsets.UTF_8);
        byte[] different = "OpenGit SSH!".getBytes(StandardCharsets.UTF_8);
        for (int bits : new int[] {256, 384, 521}) {
            String curve = "nistp" + bits;
            KeyPair key = KeyPair.genKeyPair(new JSch(), KeyPair.ECDSA, bits);
            try {
                byte[] signature = key.getSignature(message);
                assertNotNull(curve, signature);
                Signature verifier = key.getVerifier();
                assertNotNull(curve, verifier);
                verifier.update(message);
                assertTrue(curve, verifier.verify(signature));
                verifier.update(different);
                assertFalse(curve, verifier.verify(signature));
            } finally {
                key.dispose();
            }
        }
    }
}
