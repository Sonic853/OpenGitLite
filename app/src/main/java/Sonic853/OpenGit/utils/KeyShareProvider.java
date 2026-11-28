package com.Sonic853.OpenGit.utils;

import android.content.ClipData;
import android.content.ContentProvider;
import android.content.ContentValues;
import android.content.Context;
import android.content.Intent;
import android.database.Cursor;
import android.database.MatrixCursor;
import android.net.Uri;
import android.os.ParcelFileDescriptor;
import android.provider.OpenableColumns;
import java.io.BufferedReader;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileNotFoundException;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.TimeUnit;

/** Shares one read-only snapshot per URI. Only Keystore ciphertext is staged on disk. */
public final class KeyShareProvider extends ContentProvider {
    private static final String DIRECTORY = "shared-ssh-keys";
    private static final String PURPOSE = "SSH export";
    private static final long LIFETIME = TimeUnit.DAYS.toMillis(1);
    private static final String[] COLUMNS = {OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE};

    public static Intent prepare(Context context, String name, byte[] bytes, boolean publicKey) throws IOException {
        File directory = new File(context.getCacheDir(), DIRECTORY);
        if (!directory.isDirectory() && !directory.mkdir() && !directory.isDirectory()) {
            throw new IOException("无法创建分享缓存");
        }
        long cutoff = System.currentTimeMillis() - LIFETIME;
        File[] previous = directory.listFiles();
        if (previous != null) {
            for (File snapshot : previous) {
                if (snapshot.lastModified() < cutoff) snapshot.delete();
            }
        }
        String token = UUID.randomUUID().toString();
        File snapshot = new File(directory, token);
        try (DataOutputStream out = new DataOutputStream(new FileOutputStream(snapshot))) {
            out.writeInt(bytes.length);
            out.write(CredentialCipher.seal(bytes, PURPOSE).getBytes(StandardCharsets.US_ASCII));
        } catch (IOException | RuntimeException e) {
            snapshot.delete();
            throw e;
        }
        Uri uri = new Uri.Builder().scheme("content").authority(context.getPackageName() + ".keyshare")
                .appendPath(publicKey ? "public" : "private").appendPath(token).appendPath(name).build();
        String mime = publicKey ? "text/plain" : "application/octet-stream";
        Intent send = new Intent(Intent.ACTION_SEND).setType(mime).putExtra(Intent.EXTRA_STREAM, uri)
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        send.setClipData(new ClipData(name, new String[]{mime}, new ClipData.Item(uri)));
        if (publicKey) send.putExtra(Intent.EXTRA_TEXT, publicText(bytes));
        return send;
    }

    public static String publicText(byte[] bytes) {
        return new String(bytes, StandardCharsets.UTF_8).trim();
    }

    @Override public boolean onCreate() { return true; }

    private File snapshot(Uri uri) throws FileNotFoundException {
        List<String> path = uri.getPathSegments();
        if (path.size() != 3 || getType(uri) == null || !path.get(1).matches("[a-f0-9-]{36}")) {
            throw new FileNotFoundException("无效的分享链接");
        }
        File file = new File(new File(getContext().getCacheDir(), DIRECTORY), path.get(1));
        if (!file.isFile() || file.lastModified() < System.currentTimeMillis() - LIFETIME) {
            throw new FileNotFoundException("分享已过期");
        }
        return file;
    }

    @Override public String getType(Uri uri) {
        List<String> path = uri.getPathSegments();
        if (path.size() != 3) return null;
        return switch (path.get(0)) {
            case "public" -> "text/plain";
            case "private" -> "application/octet-stream";
            default -> null;
        };
    }

    @Override public Cursor query(Uri uri, String[] projection, String selection, String[] args, String order) {
        String[] columns = projection == null ? COLUMNS : projection;
        MatrixCursor result = new MatrixCursor(columns, 1);
        try (DataInputStream in = new DataInputStream(new FileInputStream(snapshot(uri)))) {
            int size = in.readInt();
            MatrixCursor.RowBuilder row = result.newRow();
            for (String column : columns) {
                if (OpenableColumns.DISPLAY_NAME.equals(column)) row.add(uri.getLastPathSegment());
                else if (OpenableColumns.SIZE.equals(column)) row.add(size);
                else row.add(null);
            }
        } catch (IOException unavailable) {
            // A cancelled or expired share has no document to describe.
        }
        return result;
    }

    @Override public ParcelFileDescriptor openFile(Uri uri, String mode) throws FileNotFoundException {
        if (!"r".equals(mode)) throw new FileNotFoundException("分享文件是只读的");
        File file = snapshot(uri);
        byte[] bytes;
        try (DataInputStream in = new DataInputStream(new FileInputStream(file))) {
            in.readInt(); // Original length, used for OpenableColumns.SIZE.
            String sealed = new BufferedReader(new InputStreamReader(in, StandardCharsets.US_ASCII)).readLine();
            if (sealed == null) throw new IOException("分享文件不完整");
            bytes = CredentialCipher.open(sealed, PURPOSE);
        } catch (IOException | IllegalStateException e) {
            FileNotFoundException failure = new FileNotFoundException("无法读取分享文件");
            failure.initCause(e);
            throw failure;
        }
        try {
            return openPipeHelper(uri, getType(uri), null, bytes, (pipe, ignoredUri, mime, options, data) -> {
                try (OutputStream out = new ParcelFileDescriptor.AutoCloseOutputStream(pipe)) {
                    out.write(data);
                } catch (IOException closed) {
                    // A share target may close its preview before reading the entire stream.
                } finally {
                    Arrays.fill(data, (byte) 0);
                }
            });
        } catch (FileNotFoundException e) {
            Arrays.fill(bytes, (byte) 0);
            throw e;
        }
    }

    @Override public Uri insert(Uri uri, ContentValues values) { throw new UnsupportedOperationException(); }
    @Override public int update(Uri uri, ContentValues values, String selection, String[] args) { throw new UnsupportedOperationException(); }
    @Override public int delete(Uri uri, String selection, String[] args) { throw new UnsupportedOperationException(); }
}
