package com.Sonic853.OpenGit.data;

import com.Sonic853.OpenGit.utils.LocalKey;

/** A saved local credential, or just the fields overridden by a project. */
public final class LocalCredential {
    public long id;
    public String name = "";
    public String author = "";
    public String email = "";
    public int authentication = Project.INHERIT;
    public String username = "";
    public String sealedPassword;
    public LocalKey privateKey;
    public LocalKey signingKey;

    @Override
    public String toString() {
        return name;
    }
}
