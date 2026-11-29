package com.Sonic853.OpenGit.utils;

import android.os.Looper;
import com.Sonic853.OpenGit.compat.AndroidFileAccess;
import com.Sonic853.OpenGit.compat.StreamReads;
import com.Sonic853.OpenGit.data.Project;
import java.io.BufferedInputStream;
import java.io.ByteArrayInputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileNotFoundException;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.PrintStream;
import java.net.URISyntaxException;
import java.nio.file.LinkOption;
import java.nio.file.StandardCopyOption;
import java.util.Arrays;
import java.util.Collection;
import java.util.Collections;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.WeakHashMap;
import org.eclipse.jgit.api.CloneCommand;
import org.eclipse.jgit.api.Git;
import org.eclipse.jgit.api.errors.GitAPIException;
import org.eclipse.jgit.attributes.Attribute;
import org.eclipse.jgit.attributes.FilterCommand;
import org.eclipse.jgit.attributes.FilterCommandRegistry;
import org.eclipse.jgit.dircache.DirCache;
import org.eclipse.jgit.dircache.DirCacheEntry;
import org.eclipse.jgit.errors.ConfigInvalidException;
import org.eclipse.jgit.hooks.PrePushHook;
import org.eclipse.jgit.lfs.CleanFilter;
import org.eclipse.jgit.lfs.LfsBlobLoader;
import org.eclipse.jgit.lfs.LfsPointer;
import org.eclipse.jgit.lib.ConfigConstants;
import org.eclipse.jgit.lib.Constants;
import org.eclipse.jgit.lib.FileMode;
import org.eclipse.jgit.lib.ObjectId;
import org.eclipse.jgit.lib.ObjectLoader;
import org.eclipse.jgit.lib.ObjectReader;
import org.eclipse.jgit.lib.Repository;
import org.eclipse.jgit.lib.StoredConfig;
import org.eclipse.jgit.revwalk.ObjectWalk;
import org.eclipse.jgit.revwalk.RevObject;
import org.eclipse.jgit.transport.RemoteRefUpdate;
import org.eclipse.jgit.transport.URIish;
import org.eclipse.jgit.util.FS;
import org.eclipse.jgit.util.LfsFactory;
import org.eclipse.jgit.util.SystemReader;
import org.eclipse.jgit.util.TemporaryBuffer;
import static java.nio.charset.StandardCharsets.US_ASCII;

/** Registers the LFS filters and pre-push hook used by JGit inside the app. */
public final class GitLfs extends LfsFactory {
    private static final int MAX_POINTER = 1024;
    private static final String CLEAN = Constants.BUILTIN_FILTER_PREFIX + "lfs/clean";
    private static final String SMUDGE = Constants.BUILTIN_FILTER_PREFIX + "lfs/smudge";
    private static final Map<Repository, Context> REPOSITORIES = Collections.synchronizedMap(new WeakHashMap<>());
    private static final ThreadLocal<Context> CLONING = new ThreadLocal<>();

    private GitLfs() {}

    public static void register() {
        FilterCommandRegistry.register(CLEAN, GitLfs::clean);
        FilterCommandRegistry.register(SMUDGE, GitLfs::smudge);
        LfsFactory.setInstance(new GitLfs());
        // JGit opens the repository internally during clone. Inherit the default without writing shared .git/config files.
        SystemReader.setInstance(new SystemReader.Delegate(SystemReader.getInstance()) {
            @Override public StoredConfig getUserConfig() throws ConfigInvalidException, IOException {
                StoredConfig config = super.getUserConfig();
                if (config.getString("filter", "lfs", ConfigConstants.CONFIG_KEY_USEJGITBUILTIN) == null) {
                    config.setBoolean("filter", "lfs", ConfigConstants.CONFIG_KEY_USEJGITBUILTIN, true);
                }
                return config;
            }
        });
    }

    static Repository attach(Repository repository, Project project) {
        REPOSITORIES.put(repository, new Context(project));
        return repository;
    }

    static String cloneRepository(CloneCommand clone, Project project) throws GitAPIException {
        Context context = new Context(project);
        context.remote = Constants.DEFAULT_REMOTE_NAME;
        CLONING.set(context);
        try (Git ignored = clone.call()) {
            return context.warning;
        } finally {
            CLONING.remove();
        }
    }

    static void useRemote(Repository repository, String remote) {
        REPOSITORIES.get(repository).remote = remote;
    }

    static void useCheckoutRemote(Repository repository, String ref) {
        String remote = null;
        if (ref.startsWith(Constants.R_REMOTES)) {
            for (String name : repository.getRemoteNames()) {
                if (ref.startsWith(Constants.R_REMOTES + name + '/') && (remote == null || name.length() > remote.length())) {
                    remote = name;
                }
            }
        } else if (ref.startsWith(Constants.R_HEADS)) {
            remote = repository.getConfig().getString("branch", Repository.shortenRefName(ref), "remote");
        }
        if (remote != null && !remote.isEmpty() && !".".equals(remote)) useRemote(repository, remote);
    }

    static String downloadWarning(Repository repository) {
        Context context = REPOSITORIES.get(repository);
        return context == null ? null : context.warning;
    }

    static String downloadRemote(Repository repository) throws IOException {
        StoredConfig config = repository.getConfig();
        String branch = repository.getFullBranch();
        if (branch != null && branch.startsWith(Constants.R_HEADS)) {
            String upstream = config.getString("branch", Repository.shortenRefName(branch), "remote");
            if (upstream != null && !upstream.isEmpty() && !".".equals(upstream)) return upstream;
        }
        String remote = config.getString("remote", null, "lfsdefault");
        if (remote != null && !remote.isEmpty() && !".".equals(remote)) return remote;
        Set<String> names = repository.getRemoteNames();
        return names.size() == 1 ? names.iterator().next() : Constants.DEFAULT_REMOTE_NAME;
    }

    @Override public boolean isAvailable() { return true; }

    @Override public boolean isEnabled(Repository repository) {
        return repository != null && repository.getConfig()
                .getBoolean("filter", "lfs", ConfigConstants.CONFIG_KEY_USEJGITBUILTIN, false);
    }

    @Override public LfsInputStream applyCleanFilter(Repository repository, InputStream input, long length, Attribute attribute)
            throws IOException {
        if (!isEnabled(repository) || attribute == null || !"lfs".equals(attribute.getValue())) {
            return super.applyCleanFilter(repository, input, length, attribute);
        }
        TemporaryBuffer buffer = new TemporaryBuffer.LocalFile(null);
        try {
            FilterCommand filter = clean(repository, input, buffer);
            while (filter.run() != -1) {
                // JGit's clean filter consumes the input in chunks.
            }
            return new LfsInputStream(buffer);
        } catch (IOException error) {
            buffer.destroy();
            throw error;
        }
    }

    @Override public ObjectLoader applySmudgeFilter(Repository repository, ObjectLoader loader, Attribute attribute)
            throws IOException {
        if (!isEnabled(repository) || loader.getSize() > MAX_POINTER
                || attribute != null && !"lfs".equals(attribute.getValue())) return loader;
        LfsPointer pointer = pointer(loader.getCachedBytes(MAX_POINTER));
        File file = pointer == null ? null : LfsTransfer.cachedFile(repository, pointer);
        // Diff and blame may run on the UI thread. Only checkout and the download action fetch objects.
        return file == null ? loader : new LfsBlobLoader(file.toPath());
    }

    @Override public PrePushHook getPrePushHook(Repository repository, PrintStream output) {
        return getPrePushHook(repository, output, null);
    }

    @Override public PrePushHook getPrePushHook(Repository repository, PrintStream output, PrintStream error) {
        Context context = REPOSITORIES.get(repository);
        return context != null && isEnabled(repository) ? new UploadHook(repository, output, error, context.project) : null;
    }

    private static final class Context {
        final Project project;
        String remote;
        String warning;

        Context(Project project) { this.project = project; }

        LfsTransfer transfer(Repository repository) throws IOException {
            String name = remote != null ? remote : downloadRemote(repository);
            return new LfsTransfer(repository, project, name, LfsTransfer.fetchUrl(repository, name));
        }
    }

    private static FilterCommand clean(Repository repository, InputStream input, OutputStream output) throws IOException {
        BufferedInputStream buffered = new BufferedInputStream(input);
        byte[] prefix = peek(buffered);
        // Incomplete downloads from older installations are already pointers. Never create a pointer to one.
        if (prefix.length == 0 || pointer(prefix) != null) return copyFilter(buffered, output);
        try {
            return new CleanFilter(repository, buffered, output);
        } catch (IOException error) {
            buffered.close();
            throw error;
        }
    }

    private static FilterCommand smudge(Repository repository, InputStream input, OutputStream output) throws IOException {
        BufferedInputStream buffered = new BufferedInputStream(input);
        LfsPointer pointer = pointer(peek(buffered));
        if (pointer == null) {
            return copyFilter(buffered, output);
        }
        Context context = REPOSITORIES.get(repository);
        if (context == null) context = CLONING.get();
        try {
            File file = LfsTransfer.cachedFile(repository, pointer);
            if (file == null && context != null) {
                if (Looper.myLooper() == Looper.getMainLooper()) throw new IOException("Git LFS 文件待下载");
                file = context.transfer(repository).download(pointer);
            }
            if (file != null) {
                FileInputStream content = new FileInputStream(file);
                buffered.close();
                return copyFilter(content, output);
            }
        } catch (IOException error) {
            // Keep the original pointer in the working tree when the LFS server is unavailable.
            // The ordinary Git checkout can complete and Download LFS Files can retry it safely.
            if (context != null && context.warning == null) context.warning = error.getMessage();
        }
        return copyFilter(buffered, output);
    }

    private static byte[] peek(BufferedInputStream input) throws IOException {
        input.mark(MAX_POINTER + 1);
        byte[] bytes = StreamReads.readNBytes(input, MAX_POINTER + 1);
        input.reset();
        return bytes;
    }

    private static LfsPointer pointer(byte[] bytes) throws IOException {
        if (bytes.length < 8 || bytes.length > MAX_POINTER
                || !"version ".equals(new String(bytes, 0, 8, US_ASCII))) {
            return null;
        }
        try {
            return LfsPointer.parseLfsPointer(new ByteArrayInputStream(bytes));
        } catch (IllegalArgumentException invalid) {
            return null;
        }
    }

    private static FilterCommand copyFilter(InputStream input, OutputStream output) throws IOException {
        return new FilterCommand(input, output) {
            @Override public int run() throws IOException {
                try (InputStream source = in; OutputStream destination = out) {
                    copy(source, destination);
                }
                return -1;
            }
        };
    }

    private static void copy(InputStream source, OutputStream destination) throws IOException {
        byte[] buffer = new byte[32 * 1024];
        int length;
        while ((length = source.read(buffer)) != -1) destination.write(buffer, 0, length);
    }

    static int downloadMissingFiles(Repository repository) throws IOException {
        if (!LfsFactory.getInstance().isEnabled(repository)) return 0;
        Context context = REPOSITORIES.get(repository);
        File root = repository.getWorkTree().getCanonicalFile();
        DirCache index = repository.readDirCache();
        int count = 0;
        try (ObjectReader reader = repository.newObjectReader()) {
            for (int i = 0; i < index.getEntryCount(); i++) {
                DirCacheEntry entry = index.getEntry(i);
                FileMode mode = entry.getFileMode();
                if (entry.getStage() != 0 || entry.isSkipWorkTree()
                        || (mode != FileMode.REGULAR_FILE && mode != FileMode.EXECUTABLE_FILE)) continue;
                File target = new File(root, entry.getPathString());
                byte[] bytes = readWorkTreePointer(root, target);
                LfsPointer pointer = pointer(bytes);
                if (pointer == null) continue;
                ObjectLoader blob = reader.open(entry.getObjectId(), Constants.OBJ_BLOB);
                if (blob.getSize() != bytes.length || !Arrays.equals(bytes, blob.getCachedBytes(MAX_POINTER))) continue;
                Attribute filter = getAttributesForPath(repository, entry.getPathString()).get(Constants.ATTR_FILTER);
                if (filter == null || !"lfs".equals(filter.getValue())) continue;

                File object = context.transfer(repository).download(pointer);
                if (replaceWorkTreePointer(repository, root, target, entry, bytes, object)) count++;
            }
        }
        return count;
    }

    private static boolean replaceWorkTreePointer(Repository repository, File root, File target, DirCacheEntry entry,
            byte[] pointer, File object) throws IOException {
        if (!Arrays.equals(pointer, readWorkTreePointer(root, target))) return false;
        File temporary = File.createTempFile(".lfs-", ".tmp", target.getParentFile());
        try {
            try (InputStream source = new FileInputStream(object);
                 OutputStream destination = new FileOutputStream(temporary)) {
                copy(source, destination);
            }
            // Re-check the index and work tree after preparing the whole replacement.
            DirCache locked = repository.lockDirCache();
            try {
                DirCacheEntry live = locked.getEntry(entry.getPathString());
                if (live == null || live.getStage() != 0 || live.isSkipWorkTree()
                        || live.getFileMode() != entry.getFileMode() || !live.getObjectId().equals(entry.getObjectId())
                        || !Arrays.equals(pointer, readWorkTreePointer(root, target))) return false;
                FS fs = repository.getFS();
                if (fs.supportsExecute() && fs.canExecute(target)) fs.setExecute(temporary, true);
                AndroidFileAccess.move(temporary.toPath(), target.toPath(), StandardCopyOption.ATOMIC_MOVE,
                        StandardCopyOption.REPLACE_EXISTING);
                return true;
            } finally {
                locked.unlock();
            }
        } finally {
            AndroidFileAccess.deleteIfExists(temporary.toPath());
        }
    }

    private static byte[] readWorkTreePointer(File root, File target) throws IOException {
        long length = target.length();
        if (length == 0 || length > MAX_POINTER || !target.getCanonicalFile().equals(target)
                || !target.toPath().startsWith(root.toPath())
                || !AndroidFileAccess.isRegularFile(target.toPath(), LinkOption.NOFOLLOW_LINKS)) {
            return new byte[0];
        }
        try (InputStream input = new FileInputStream(target)) {
            return StreamReads.readNBytes(input, MAX_POINTER + 1);
        } catch (FileNotFoundException missing) {
            if (!target.exists()) return new byte[0];
            throw missing;
        }
    }

    private static final class UploadHook extends PrePushHook {
        private final Project project;
        private Collection<RemoteRefUpdate> refs;

        UploadHook(Repository repository, PrintStream output, PrintStream error, Project project) {
            super(repository, output, error);
            this.project = project;
        }

        @Override public void setRefs(Collection<RemoteRefUpdate> refs) { this.refs = refs; }

        @Override public String call() throws IOException {
            if (isDryRun()) return "";
            Repository repository = getRepository();
            URIish url;
            try {
                url = new URIish(getParameters()[1]);
            } catch (URISyntaxException invalid) {
                throw new IOException("Git LFS 远程地址无效", invalid);
            }
            LfsTransfer transfer = new LfsTransfer(repository, project, getRemoteName(), url);
            for (RemoteRefUpdate ref : refs) {
                if (!ref.isDelete()) transfer.upload(newPointers(repository, ref), ref.getRemoteName());
            }
            return "";
        }

        private Set<LfsPointer> newPointers(Repository repository, RemoteRefUpdate ref) throws IOException {
            Set<LfsPointer> pointers = new TreeSet<>();
            try (ObjectWalk walk = new ObjectWalk(repository)) {
                ObjectReader reader = walk.getObjectReader();
                ObjectId oldId = ref.getExpectedOldObjectId();
                if (oldId != null && !ObjectId.zeroId().equals(oldId) && reader.has(oldId)) {
                    walk.markUninteresting(walk.parseAny(oldId));
                }
                walk.markStart(walk.parseAny(ref.getNewObjectId()));
                while (walk.next() != null) {
                    // Mark the new commits' objects for the following traversal.
                }
                RevObject object;
                while ((object = walk.nextObject()) != null) {
                    if (object.getType() != Constants.OBJ_BLOB || reader.getObjectSize(object, Constants.OBJ_BLOB) > MAX_POINTER) continue;
                    LfsPointer pointer = pointer(reader.open(object, Constants.OBJ_BLOB).getCachedBytes(MAX_POINTER));
                    if (pointer != null) pointers.add(pointer);
                }
            }
            return pointers;
        }
    }
}
