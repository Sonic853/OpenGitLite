package com.Sonic853.OpenGit.compat;

import android.annotation.SuppressLint;
import android.os.Build;
import android.system.ErrnoException;
import android.system.Os;
import android.system.StructStat;
import java.io.File;
import java.io.IOException;
import java.nio.file.AccessDeniedException;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.CopyOption;
import java.nio.file.DirectoryNotEmptyException;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.FileSystemException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardCopyOption;
import java.nio.file.attribute.BasicFileAttributes;
import java.nio.file.attribute.FileAttribute;
import java.nio.file.attribute.FileTime;
import java.nio.file.attribute.GroupPrincipal;
import java.nio.file.attribute.PosixFileAttributes;
import java.nio.file.attribute.PosixFilePermission;
import java.nio.file.attribute.UserPrincipal;
import java.util.Arrays;
import java.util.EnumSet;
import java.util.Set;
import java.util.concurrent.TimeUnit;
import static android.system.OsConstants.*;

/**
 * The pre-O desugared provider lacks POSIX views, follows links for NOFOLLOW_LINKS,
 * and can report a failed rename as successful. Keep JGit's normal NIO path on O+.
 */
public final class AndroidFileAccess {
    private AndroidFileAccess() {}

    private static boolean nativeNio() {
        return Build.VERSION.SDK_INT >= 26;
    }

    private static IOException failure(ErrnoException cause, Path path, Path other) {
        String from = path.toString();
        String to = other == null ? null : other.toString();
        String reason = cause.getMessage();
        IOException error;
        if (cause.errno == ENOENT) {
            error = new NoSuchFileException(from, to, reason);
        } else if (cause.errno == EEXIST) {
            error = new FileAlreadyExistsException(from, to, reason);
        } else if (cause.errno == EACCES || cause.errno == EPERM) {
            error = new AccessDeniedException(from, to, reason);
        } else if (cause.errno == ENOTEMPTY) {
            error = new DirectoryNotEmptyException(to == null ? from : to);
        } else {
            error = new FileSystemException(from, to, reason);
        }
        error.initCause(cause);
        return error;
    }

    private static StructStat stat(Path path, LinkOption... options) throws IOException {
        try {
            return Arrays.asList(options).contains(LinkOption.NOFOLLOW_LINKS)
                    ? Os.lstat(path.toString()) : Os.stat(path.toString());
        } catch (ErrnoException e) {
            throw failure(e, path, null);
        }
    }

    public static Path move(Path from, Path to, CopyOption... options) throws IOException {
        if (nativeNio()) {
            return Files.move(from, to, options);
        }
        boolean atomic = Arrays.asList(options).contains(StandardCopyOption.ATOMIC_MOVE);
        boolean replace = Arrays.asList(options).contains(StandardCopyOption.REPLACE_EXISTING);
        if (!atomic && !replace && exists(to, LinkOption.NOFOLLOW_LINKS)) {
            StructStat source = stat(from, LinkOption.NOFOLLOW_LINKS);
            StructStat target = stat(to, LinkOption.NOFOLLOW_LINKS);
            if (source.st_dev == target.st_dev && source.st_ino == target.st_ino) {
                return to;
            }
            throw new FileAlreadyExistsException(to.toString());
        }
        try {
            Os.rename(from.toString(), to.toString());
            return to;
        } catch (ErrnoException e) {
            if (atomic && e.errno == EXDEV) {
                throw new AtomicMoveNotSupportedException(from.toString(), to.toString(), e.getMessage());
            }
            throw failure(e, from, to);
        }
    }

    public static void commitLock(File lock, File destination, CopyOption... options) throws IOException {
        // FileUtils.rename retries by deleting the destination. On Android, rename(2)
        // already replaces the destination atomically; a failed commit must leave it intact.
        move(lock.toPath(), destination.toPath(), options);
    }

    public static Path createFile(Path path, FileAttribute<?>... attrs) throws IOException {
        if (nativeNio() || attrs.length != 0) {
            return Files.createFile(path, attrs);
        }
        // O_EXCL is essential when two JGit instances contend for the same index/ref lock.
        try {
            Os.close(Os.open(path.toString(), O_WRONLY | O_CREAT | O_EXCL, 0666));
            return path;
        } catch (ErrnoException e) {
            throw failure(e, path, null);
        }
    }

    public static void delete(Path path) throws IOException {
        if (nativeNio()) {
            Files.delete(path);
            return;
        }
        try {
            Os.remove(path.toString());
        } catch (ErrnoException e) {
            throw failure(e, path, null);
        }
    }

    @SuppressLint("NioDesugaring") // delete() maps pre-O ENOENT to NoSuchFileException itself.
    public static boolean deleteIfExists(Path path) throws IOException {
        try {
            delete(path);
            return true;
        } catch (NoSuchFileException e) {
            return false;
        }
    }

    public static Path createLink(Path link, Path existing) throws IOException {
        if (nativeNio()) {
            return Files.createLink(link, existing);
        }
        try {
            Os.link(existing.toString(), link.toString());
            return link;
        } catch (ErrnoException e) {
            throw failure(e, link, existing);
        }
    }

    public static Path createSymbolicLink(Path link, Path target, FileAttribute<?>... attrs) throws IOException {
        if (nativeNio() || attrs.length != 0) {
            return Files.createSymbolicLink(link, target, attrs);
        }
        try {
            Os.symlink(target.toString(), link.toString());
            return link;
        } catch (ErrnoException e) {
            throw failure(e, link, target);
        }
    }

    public static Path readSymbolicLink(Path path) throws IOException {
        if (nativeNio()) {
            return Files.readSymbolicLink(path);
        }
        try {
            return Paths.get(Os.readlink(path.toString()));
        } catch (ErrnoException e) {
            throw failure(e, path, null);
        }
    }

    private static int modeOrMissing(Path path, LinkOption... options) {
        try {
            return stat(path, options).st_mode;
        } catch (IOException e) {
            return 0;
        }
    }

    public static boolean exists(Path path, LinkOption... options) {
        return nativeNio() ? Files.exists(path, options) : modeOrMissing(path, options) != 0;
    }

    public static boolean isDirectory(Path path, LinkOption... options) {
        return nativeNio() ? Files.isDirectory(path, options) : S_ISDIR(modeOrMissing(path, options));
    }

    public static boolean isRegularFile(Path path, LinkOption... options) {
        return nativeNio() ? Files.isRegularFile(path, options) : S_ISREG(modeOrMissing(path, options));
    }

    public static boolean isSymbolicLink(Path path) {
        return nativeNio() ? Files.isSymbolicLink(path) : S_ISLNK(modeOrMissing(path, LinkOption.NOFOLLOW_LINKS));
    }

    // PosixFilePermission is ordered owner/group/others, then read/write/execute.
    private static int permissionBit(PosixFilePermission permission) {
        return 0400 >> permission.ordinal();
    }

    public static Set<PosixFilePermission> getPosixFilePermissions(Path path, LinkOption... options)
            throws IOException {
        if (nativeNio()) {
            return Files.getPosixFilePermissions(path, options);
        }
        return permissions(stat(path, options).st_mode);
    }

    private static Set<PosixFilePermission> permissions(int mode) {
        Set<PosixFilePermission> permissions = EnumSet.noneOf(PosixFilePermission.class);
        for (PosixFilePermission permission : PosixFilePermission.values()) {
            if ((mode & permissionBit(permission)) != 0) {
                permissions.add(permission);
            }
        }
        return permissions;
    }

    public static Path setPosixFilePermissions(Path path, Set<PosixFilePermission> permissions) throws IOException {
        if (nativeNio()) {
            return Files.setPosixFilePermissions(path, permissions);
        }
        int mode = 0;
        for (PosixFilePermission permission : permissions) {
            mode |= permissionBit(permission);
        }
        try {
            Os.chmod(path.toString(), mode);
            return path;
        } catch (ErrnoException e) {
            throw failure(e, path, null);
        }
    }

    public static <A extends BasicFileAttributes> A readAttributes(Path path, Class<A> type, LinkOption... options)
            throws IOException {
        if (nativeNio() || type != BasicFileAttributes.class) {
            return Files.readAttributes(path, type, options);
        }
        return type.cast(new Attributes(path.toFile(), stat(path, options)));
    }

    public static FileTime getLastModifiedTime(Path path, LinkOption... options) throws IOException {
        if (nativeNio()) {
            return Files.getLastModifiedTime(path, options);
        }
        return readAttributes(path, BasicFileAttributes.class, options).lastModifiedTime();
    }

    public static PosixFileAttributes readGitPosixAttributes(Path path) throws IOException {
        if (nativeNio()) {
            return Files.readAttributes(path, PosixFileAttributes.class, LinkOption.NOFOLLOW_LINKS);
        }
        return new Attributes(path.toFile(), stat(path, LinkOption.NOFOLLOW_LINKS));
    }

    private static final class Attributes implements PosixFileAttributes {
        private final StructStat stat;
        private final FileTime modified;

        Attributes(File file, StructStat stat) {
            this.stat = stat;
            // Pre-27 StructStat exposes seconds. File.lastModified preserves milliseconds
            // on regular files, but follows links; never read the target's time for lstat.
            modified = isSymbolicLink() ? FileTime.from(stat.st_mtime, TimeUnit.SECONDS)
                    : FileTime.fromMillis(file.lastModified());
        }

        @Override public FileTime lastModifiedTime() { return modified; }
        @Override public Set<PosixFilePermission> permissions() { return AndroidFileAccess.permissions(stat.st_mode); }
        @Override public UserPrincipal owner() { return () -> Integer.toString(stat.st_uid); }
        @Override public GroupPrincipal group() { return () -> Integer.toString(stat.st_gid); }
        @Override public FileTime creationTime() { return modified; } // No birth time on these filesystems.
        @Override public FileTime lastAccessTime() { return FileTime.from(stat.st_atime, TimeUnit.SECONDS); }
        @Override public boolean isRegularFile() { return S_ISREG(stat.st_mode); }
        @Override public boolean isDirectory() { return S_ISDIR(stat.st_mode); }
        @Override public boolean isSymbolicLink() { return S_ISLNK(stat.st_mode); }
        @Override public boolean isOther() { return !isRegularFile() && !isDirectory() && !isSymbolicLink(); }
        @Override public long size() { return stat.st_size; }
        @Override public Object fileKey() { return stat.st_dev + ":" + stat.st_ino; }
    }
}
