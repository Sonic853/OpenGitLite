package com.Sonic853.OpenGit.utils;

import android.content.Context;
import android.preference.PreferenceManager;
import com.Sonic853.OpenGit.R;

public final class LfsDownloadSettings {
    public static final String THRESHOLD_MB = "pref_lfs_download_threshold_mb";
    // Keep the previous binary size comparison under the MB label.
    private static final long BYTES_PER_MB = 1024L * 1024L;

    private LfsDownloadSettings() {}

    public static int parseThresholdMb(String text) {
        int value = Integer.parseInt(text.trim());
        if (value < 0) throw new NumberFormatException("Negative LFS download threshold");
        return value;
    }

    public static int getThresholdMb(Context context) {
        String defaultValue = context.getString(R.string.default_lfs_download_threshold_mb);
        String saved = PreferenceManager.getDefaultSharedPreferences(context).getString(THRESHOLD_MB, defaultValue);
        try {
            return parseThresholdMb(saved);
        } catch (NumberFormatException invalid) {
            return Integer.parseInt(defaultValue);
        }
    }

    public static boolean needsConfirmation(Context context, long size) {
        return size > getThresholdMb(context) * BYTES_PER_MB;
    }
}
