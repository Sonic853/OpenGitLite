package com.Sonic853.OpenGit.compat;

import android.os.Build;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;

/** Java 9/11 InputStream reads, which Android's core-library desugaring does not supply. */
public final class StreamReads {
    private StreamReads() {}

    public static byte[] readAllBytes(InputStream in) throws IOException {
        if (Build.VERSION.SDK_INT >= 33) {
            return in.readAllBytes();
        }
        return readNBytes(in, Integer.MAX_VALUE);
    }

    public static byte[] readNBytes(InputStream in, int limit) throws IOException {
        if (Build.VERSION.SDK_INT >= 33) {
            return in.readNBytes(limit);
        }
        if (limit < 0) {
            throw new IllegalArgumentException("Negative read limit");
        }
        byte[] buffer = new byte[Math.min(8192, limit)];
        ByteArrayOutputStream result = new ByteArrayOutputStream(buffer.length);
        while (result.size() < limit) {
            int n = in.read(buffer, 0, Math.min(buffer.length, limit - result.size()));
            if (n == -1) {
                break;
            }
            result.write(buffer, 0, n);
        }
        return result.toByteArray();
    }

    public static int readNBytes(InputStream in, byte[] buffer, int offset, int length) throws IOException {
        if (Build.VERSION.SDK_INT >= 33) {
            return in.readNBytes(buffer, offset, length);
        }
        if (offset < 0 || length < 0 || offset > buffer.length - length) {
            throw new IndexOutOfBoundsException();
        }
        int count = 0;
        while (count < length) {
            int n = in.read(buffer, offset + count, length - count);
            if (n == -1) {
                break;
            }
            count += n;
        }
        return count;
    }
}
