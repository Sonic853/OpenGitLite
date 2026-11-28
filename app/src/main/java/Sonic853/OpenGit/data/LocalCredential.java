package com.Sonic853.OpenGit.data;

import com.Sonic853.OpenGit.utils.GpgKey;
import com.Sonic853.OpenGit.utils.LocalKey;

/** A saved local credential, or just the fields overridden by a project. */
public final class LocalCredential {
    public enum SigningMode { INHERIT, NONE, SSH, GPG }

    public long id;
    public String name = "";
    public String author = "";
    public String email = "";
    public int authentication = Project.INHERIT;
    public String username = "";
    public String sealedPassword;
    public LocalKey privateKey;
    public LocalKey signingKey;
    public GpgKey gpgSigningKey;
    public SigningMode signingMode = SigningMode.NONE;

    LocalKey keyFor(SigningMode mode) {
        return switch (mode) {
            case SSH -> signingKey;
            case GPG -> gpgSigningKey;
            case NONE, INHERIT -> null;
        };
    }

    @Override
    public String toString() {
        return name;
    }
}
