package com.Sonic853.OpenGit.data;

import com.Sonic853.OpenGit.utils.CredentialCipher;
import com.Sonic853.OpenGit.utils.LocalKey;
import com.Sonic853.OpenGit.data.LocalCredential.SigningMode;
import java.net.URISyntaxException;
import org.eclipse.jgit.transport.URIish;

public class Project {
    public static final int INHERIT = -1, NONE = 0, PASSWORD = 1, PRIVATE_KEY = 2;
    public static final long DEFAULT = 0, INDIVIDUAL = -1;
    public static final String STATE_CLONED = "CLONED";
    public static final String STATE_CLONING = "CLONING";
    public static final String STATE_FAILED = "FAILED";
    public static final String STATE_UNKNOWN = "UNKNOWN";

    private final int id;
    private final String name, url, localPath, state;
    public final long credentialId;
    public final LocalCredential overrides;
    private final LocalCredential base;
    private final LfsSettings lfsSettings;

    public record LfsSettings(boolean onDemand, int confirmMiB) {
        public static final LfsSettings DEFAULT = new LfsSettings(false, 50);

        public boolean needsConfirmation(long size) {
            return size > confirmMiB * 1024L * 1024L;
        }
    }

    public Project(int id, String name, String url, String localPath, String state,
            long credentialId, LocalCredential overrides, LocalCredential base) {
        this(id, name, url, localPath, state, credentialId, overrides, base, LfsSettings.DEFAULT);
    }

    public Project(int id, String name, String url, String localPath, String state,
            long credentialId, LocalCredential overrides, LocalCredential base, LfsSettings lfsSettings) {
        this.id = id;
        this.name = name;
        this.url = url;
        this.localPath = localPath;
        this.state = state;
        this.credentialId = credentialId;
        this.overrides = overrides;
        this.base = base == null ? new LocalCredential() : base;
        this.lfsSettings = lfsSettings;
        // Without a saved credential there is no profile preference to override .git/config.
        if (base == null) this.base.signingMode = SigningMode.INHERIT;
    }

    public Project(int id, String name, String url, String localPath, int authentication, String username,
            String password, String privateKey, String state) {
        this(id, name, url, localPath, state, INDIVIDUAL, new LocalCredential(), null);
        overrides.authentication = authentication;
        overrides.username = username;
        overrides.sealedPassword = CredentialCipher.sealPassword(password);
        if (present(privateKey)) overrides.privateKey = new LocalKey(privateKey, null);
    }

    public int getId() { return id; }
    public String getName() { return name; }
    public String getUrl() { return url; }
    public String getLocalPath() { return localPath; }
    public String getState() { return state; }
    public LfsSettings getLfsSettings() { return lfsSettings; }

    public LocalCredential authenticationSource() {
        if (credentialId != INDIVIDUAL) return base;
        return switch (overrides.authentication) {
            case NONE -> overrides;
            case PASSWORD -> present(overrides.username) || overrides.sealedPassword != null ? overrides : base;
            case PRIVATE_KEY -> overrides.privateKey != null ? overrides : base;
            default -> base;
        };
    }

    public LocalCredential passwordSource() {
        LocalCredential auth = authenticationSource();
        if (auth == overrides && auth.authentication == PASSWORD && auth.sealedPassword == null
                && base.authentication == PASSWORD && base.sealedPassword != null) return base;
        return auth;
    }

    public int getAuthentication() {
        LocalCredential auth = authenticationSource();
        // A password credential with no login details can be used solely for authorship/signing.
        if (auth.authentication == INHERIT || (auth.authentication == PASSWORD
                && !present(getUsername()) && passwordSource().sealedPassword == null)) return NONE;
        return auth.authentication;
    }

    public String getUsername() {
        LocalCredential auth = authenticationSource();
        String username = auth.username;
        if (!present(username) && auth.authentication == PASSWORD && base.authentication == PASSWORD) username = base.username;
        if (!present(username) && present(url)) {
            try {
                return new URIish(url).getUser();
            } catch (URISyntaxException ignored) {
                // Local paths and incomplete project addresses need no inferred username.
            }
        }
        return username;
    }

    public String getPassword() { return CredentialCipher.openPassword(passwordSource().sealedPassword); }
    public LocalKey getPrivateKey() { return authenticationSource().privateKey; }
    public SigningMode getSigningMode() {
        if (credentialId == INDIVIDUAL && overrides.signingMode != SigningMode.INHERIT) return overrides.signingMode;
        return base.signingMode;
    }

    public LocalKey getSigningKey() {
        if (credentialId == INDIVIDUAL) {
            LocalKey key = overrides.keyFor(overrides.signingMode);
            if (key != null) return key;
        }
        return base.keyFor(getSigningMode());
    }

    private String identityField(String override, String inherited, String repoValue) {
        if (credentialId < 0 && present(override)) return override;
        if (present(inherited)) return inherited;
        return present(repoValue) ? repoValue : "";
    }

    public String author(String repoValue) { return identityField(overrides.author, base.author, repoValue); }
    public String email(String repoValue) { return identityField(overrides.email, base.email, repoValue); }

    private static boolean present(String value) { return value != null && !value.trim().isEmpty(); }
}
