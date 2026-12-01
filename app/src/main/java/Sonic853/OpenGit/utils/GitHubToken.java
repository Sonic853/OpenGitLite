package com.Sonic853.OpenGit.utils;

import android.content.Context;
import android.preference.PreferenceManager;

public final class GitHubToken {
    public static final String KEY = "pref_github_token";
    private static final String PURPOSE = "github-api-token";

    private GitHubToken() {}

    public static boolean isSaved(Context context) { return sealed(context) != null; }

    public static String read(Context context) { return open(sealed(context)); }

    public static void save(Context context, String input) {
        String token = input.trim();
        // Accept opaque tokens, but reject whitespace and characters unsuitable for an HTTP header.
        for (int i = 0; i < token.length(); i++) {
            char c = token.charAt(i);
            if (c <= 0x20 || c >= 0x7f) throw new IllegalArgumentException("Invalid GitHub token");
        }
        String sealed = CredentialCipher.sealText(token, PURPOSE);
        PreferenceManager.getDefaultSharedPreferences(context).edit().putString(KEY, sealed).apply();
    }

    static String sealed(Context context) {
        return PreferenceManager.getDefaultSharedPreferences(context).getString(KEY, null);
    }

    static String open(String sealed) {
        try {
            return CredentialCipher.openText(sealed, PURPOSE);
        } catch (IllegalStateException unreadable) {
            // A storage restore can leave ciphertext without its original device key.
            return "";
        }
    }
}
