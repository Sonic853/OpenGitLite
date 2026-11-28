package com.Sonic853.OpenGit.compat;

import java.security.AlgorithmParameters;
import java.security.GeneralSecurityException;
import java.security.KeyPairGenerator;
import java.security.NoSuchAlgorithmException;
import java.security.interfaces.ECPublicKey;
import java.security.spec.AlgorithmParameterSpec;
import java.security.spec.ECGenParameterSpec;
import java.security.spec.ECParameterSpec;
import java.security.spec.InvalidParameterSpecException;
import java.util.HashMap;
import java.util.Map;

/** The AlgorithmParameters calls used by JSch's ECDSA signer and verifier. */
public final class SshEcParameters {
    private static final Map<String, ECParameterSpec> LEGACY_CURVES = new HashMap<>();
    private final AlgorithmParameters platform;
    private ECParameterSpec legacyCurve;

    private SshEcParameters(AlgorithmParameters platform) {
        this.platform = platform;
    }

    public static SshEcParameters getInstance(String algorithm) throws NoSuchAlgorithmException {
        try {
            return new SshEcParameters(AlgorithmParameters.getInstance(algorithm));
        } catch (NoSuchAlgorithmException unavailable) {
            if (!"EC".equals(algorithm)) {
                throw unavailable;
            }
            return new SshEcParameters(null);
        }
    }

    public void init(AlgorithmParameterSpec spec) throws GeneralSecurityException {
        if (platform != null) {
            platform.init(spec);
        } else if (spec instanceof ECGenParameterSpec namedCurve) {
            legacyCurve = legacyParameters(namedCurve);
        } else {
            throw new InvalidParameterSpecException("Expected a named EC curve");
        }
    }

    public <T extends AlgorithmParameterSpec> T getParameterSpec(Class<T> type)
            throws InvalidParameterSpecException {
        if (platform != null) {
            return platform.getParameterSpec(type);
        }
        if (!type.isInstance(legacyCurve)) {
            throw new InvalidParameterSpecException("No EC parameters for " + type.getName());
        }
        return type.cast(legacyCurve);
    }

    private static synchronized ECParameterSpec legacyParameters(ECGenParameterSpec namedCurve)
            throws GeneralSecurityException {
        String name = namedCurve.getName();
        ECParameterSpec curve = LEGACY_CURVES.get(name);
        if (curve == null) {
            // Older Android supports named EC keys even without an EC AlgorithmParameters provider.
            // Only the public curve parameters are reused; the generated key never signs anything.
            KeyPairGenerator generator = KeyPairGenerator.getInstance("EC");
            generator.initialize(namedCurve);
            ECPublicKey publicKey = (ECPublicKey) generator.generateKeyPair().getPublic();
            curve = publicKey.getParams();
            LEGACY_CURVES.put(name, curve);
        }
        return curve;
    }
}
