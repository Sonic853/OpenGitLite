package com.Sonic853.OpenGit.utils;

import android.os.Looper;
import com.Sonic853.OpenGit.compat.AndroidFileAccess;
import com.Sonic853.OpenGit.compat.StreamReads;
import com.Sonic853.OpenGit.data.GitFile;
import com.Sonic853.OpenGit.data.GitFile.LfsState;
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
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.attribute.BasicFileAttributes;
import java.nio.file.attribute.FileTime;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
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
import org.eclipse.jgit.treewalk.FileTreeIterator;
import org.eclipse.jgit.treewalk.TreeWalk;
import org.eclipse.jgit.treewalk.WorkingTreeIterator;
import org.eclipse.jgit.treewalk.WorkingTreeIterator.MetadataDiff;
import org.eclipse.jgit.treewalk.WorkingTreeOptions;
import org.eclipse.jgit.treewalk.filter.PathFilterGroup;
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
        REPOSITORIES.put(repository, new Context(project, NetworkProxy.current()));
        return repository;
    }

    static NetworkProxy proxy(Repository repository) {
        return REPOSITORIES.get(repository).proxy;
    }

    static String cloneRepository(CloneCommand clone, Project project, NetworkProxy proxy) throws GitAPIException {
        Context context = new Context(project, proxy);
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

    static List<String> downloadRemotes(Repository repository) throws IOException {
        String preferred = downloadRemote(repository);
        List<String> remotes = new ArrayList<>(new TreeSet<>(repository.getRemoteNames()));
        if (remotes.isEmpty() || remotes.remove(preferred)) remotes.add(0, preferred);
        return List.copyOf(remotes);
    }

    @Override public boolean isAvailable() { return true; }

    @Override public boolean isEnabled(Repository repository) {
        return repository != null && repository.getConfig()
                .getBoolean("filter", "lfs", ConfigConstants.CONFIG_KEY_USEJGITBUILTIN, false);
    }

    /** Called from JGit's isModified: the index may still record the size of the other LFS representation. */
    public static MetadataDiff compareWorkTreeMetadata(WorkingTreeIterator tree, DirCacheEntry entry) throws IOException {
        MetadataDiff diff = tree.compareMetadata(entry);
        if (diff == MetadataDiff.DIFFER_BY_METADATA && isTrackedFile(entry) && !entry.isUpdateNeeded()
                && !tree.isModeDifferent(entry.getRawMode()) && CLEAN.equals(tree.getCleanFilterCommand())) {
            // Only the length differs. Let JGit compare the clean-filtered blob to the index.
            return MetadataDiff.SMUDGED;
        }
        return diff;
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
        return context != null && isEnabled(repository) ? new UploadHook(repository, output, error, context) : null;
    }

    private static final class Context {
        final Project project;
        final NetworkProxy proxy;
        String remote;
        String warning;

        Context(Project project, NetworkProxy proxy) {
            this.project = project;
            this.proxy = proxy;
        }

        LfsTransfer transfer(Repository repository) throws IOException {
            String name = remote != null ? remote : downloadRemote(repository);
            return new LfsTransfer(repository, project, name, LfsTransfer.fetchUrl(repository, name), proxy);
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
            if (file == null && context != null && !context.project.isLfsOnDemand()) {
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

    public static final class PendingFile {
        private final IndexedPointer file;
        private final String branch;
        private final boolean cached;
        private final List<String> remotes;

        private PendingFile(IndexedPointer file, String branch, boolean cached, List<String> remotes) {
            this.file = file;
            this.branch = branch;
            this.cached = cached;
            this.remotes = remotes;
        }

        public long size() { return file.pointer().getSize(); }
        public boolean cached() { return cached; }
        public List<String> remotes() { return remotes; }
    }

    private record IndexedPointer(DirCacheEntry entry, File target, byte[] bytes, LfsPointer pointer) {}

    /** Inspect the listed work-tree files using local metadata and bounded pointer reads. */
    public static void markFileStates(Repository repository, List<GitFile> files) throws IOException {
        if (!LfsFactory.getInstance().isEnabled(repository)) return;
        Path workTree = repository.getWorkTree().toPath().toAbsolutePath().normalize();
        Map<String, GitFile> rows = new HashMap<>();
        for (GitFile file : files) {
            if (file.isDirectory() || file.hasState(GitFile.MISSING)) continue;
            Path path = file.getFile().toPath().toAbsolutePath().normalize();
            if (path.startsWith(workTree)) rows.put(workTree.relativize(path).toString(), file);
        }
        if (rows.isEmpty()) return;

        File root = repository.getWorkTree().getCanonicalFile();
        DirCache index = null;
        try (TreeWalk walk = new TreeWalk(repository)) {
            walk.addTree(new FileTreeIterator(repository));
            walk.setRecursive(true);
            walk.setFilter(PathFilterGroup.createFromStrings(rows.keySet()));
            while (walk.next()) {
                String path = walk.getPathString();
                GitFile file = rows.get(path);
                if (file == null || (walk.getRawMode(0) & FileMode.TYPE_MASK) != FileMode.TYPE_FILE
                        || !hasLfsFilter(walk.getAttributes().get(Constants.ATTR_FILTER))) continue;
                byte[] bytes = readWorkTreePointer(root, new File(root, path));
                LfsPointer pointer = pointer(bytes);
                if (pointer == null) {
                    file.setLfsState(LfsState.LOCAL_CONTENT);
                    continue;
                }
                if (index == null) index = repository.readDirCache();
                DirCacheEntry entry = index.getEntry(path);
                if (!isTrackedFile(entry) || !Arrays.equals(bytes, indexedPointerBytes(entry, walk.getObjectReader()))) {
                    // Opening only restores a pointer that matches a stage-zero index entry.
                    file.setLfsState(LfsState.UNMATCHED_POINTER);
                    continue;
                }
                file.setLfsState(LfsTransfer.cachedFile(repository, pointer) != null
                        ? LfsState.CACHED_POINTER : LfsState.REMOTE_POINTER);
            }
        }
    }

    static boolean mightBePointer(File file) {
        long size = file.length();
        return size > 0 && size <= MAX_POINTER;
    }

    static List<PendingFile> pendingFiles(Repository repository, Set<String> paths) throws IOException {
        if (!LfsFactory.getInstance().isEnabled(repository)) return List.of();
        File root = repository.getWorkTree().getCanonicalFile();
        String branch = repository.getFullBranch();
        DirCache index = repository.readDirCache();
        List<PendingFile> pending = new ArrayList<>();
        List<String> remotes = List.of();
        try (ObjectReader reader = repository.newObjectReader()) {
            for (String path : paths) {
                IndexedPointer file = workTreePointer(repository, root, index.getEntry(path), reader);
                if (file == null) continue;
                boolean cached = LfsTransfer.cachedFile(repository, file.pointer()) != null;
                if (!cached && remotes.isEmpty()) remotes = downloadRemotes(repository);
                pending.add(new PendingFile(file, branch, cached, cached ? List.of() : remotes));
            }
        }
        return pending;
    }

    static void downloadFile(Repository repository, PendingFile pending, String remote) throws IOException {
        IndexedPointer file = pending.file;
        File root = repository.getWorkTree().getCanonicalFile();
        String path = file.entry().getPathString();
        WorkTreeCheck unchanged = () -> Objects.equals(pending.branch, repository.getFullBranch())
                && Arrays.equals(file.bytes(), readWorkTreePointer(root, file.target()))
                && isLfsPath(repository, path);
        if (!LfsFactory.getInstance().isEnabled(repository) || !new File(root, path).equals(file.target())
                || !sameEntry(file.entry(), repository.readDirCache().getEntry(path)) || !unchanged.matches()) {
            throw new IOException("文件已更改，请重新打开");
        }
        File content = LfsTransfer.cachedFile(repository, file.pointer());
        if (content == null) {
            // A cache hit did not request permission for a network download.
            if (remote == null) throw new IOException("本地 LFS 缓存已清除，请重新打开下载");
            useRemote(repository, remote);
            content = REPOSITORIES.get(repository).transfer(repository).download(file.pointer());
        }
        if (!replaceWorkTreeFile(repository, file, new FileInputStream(content), unchanged)) {
            throw new IOException("文件已更改，请重新打开");
        }
    }

    static int downloadMissingFiles(Repository repository) throws IOException {
        if (!LfsFactory.getInstance().isEnabled(repository)) return 0;
        Context context = REPOSITORIES.get(repository);
        File root = repository.getWorkTree().getCanonicalFile();
        DirCache index = repository.readDirCache();
        int count = 0;
        try (ObjectReader reader = repository.newObjectReader()) {
            for (int i = 0; i < index.getEntryCount(); i++) {
                IndexedPointer file = workTreePointer(repository, root, index.getEntry(i), reader);
                if (file == null) continue;
                File object = context.transfer(repository).download(file.pointer());
                if (replaceWorkTreeFile(repository, file, new FileInputStream(object),
                        () -> Arrays.equals(file.bytes(), readWorkTreePointer(root, file.target())))) count++;
            }
        }
        return count;
    }

    public record ReleaseResult(int files, int cleanedObjects, int keptObjects) {}

    static ReleaseResult releaseFiles(Repository repository, Set<String> paths, String cleanupRemote,
            boolean skipRemoteCheck) throws IOException {
        if (!LfsFactory.getInstance().isEnabled(repository)) return new ReleaseResult(0, 0, 0);
        ObjectId head = repository.resolve(Constants.HEAD);
        if (head == null) return new ReleaseResult(0, 0, 0);
        ObjectId headTree = repository.resolve(head.name() + "^{tree}");
        File root = repository.getWorkTree().getCanonicalFile();
        DirCache index = repository.readDirCache();
        Set<LfsPointer> cleanup = new TreeSet<>();
        int count = 0;
        try (ObjectReader reader = repository.newObjectReader()) {
            for (int i = 0; i < index.getEntryCount(); i++) {
                DirCacheEntry entry = index.getEntry(i);
                String path = entry.getPathString();
                if (!isTrackedFile(entry) || paths != null && !paths.contains(path)) continue;
                File target = new File(root, path);
                FileSnapshot original = releaseSnapshot(repository, root, target, entry);
                if (original == null) continue;
                IndexedPointer file = indexedPointer(repository, entry, target, reader, null);
                if (file == null) continue;
                try (TreeWalk committed = TreeWalk.forPath(reader, path, headTree)) {
                    if (committed == null || committed.getFileMode(0) != entry.getFileMode()
                            || !committed.getObjectId(0).equals(entry.getObjectId())) continue;
                }
                if (!Arrays.equals(file.bytes(), readWorkTreePointer(root, target))) {
                    if (original.size() != file.pointer().getSize()
                            || !LfsTransfer.preserveLocalObject(repository, file.pointer(), target)) continue;
                    // Keep a verified copy until the work tree replacement succeeds.
                    if (!replaceWorkTreeFile(repository, file, new ByteArrayInputStream(file.bytes()),
                            () -> head.equals(repository.resolve(Constants.HEAD))
                                    && original.equals(releaseSnapshot(repository, root, target, entry))
                                    && LfsTransfer.cachedFile(repository, file.pointer()) != null
                                    && isLfsPath(repository, path))) continue;
                    count++;
                }
                if ((cleanupRemote != null || skipRemoteCheck) && LfsTransfer.cachedFile(repository, file.pointer()) != null) {
                    cleanup.add(file.pointer());
                }
            }
        }
        int cleaned = 0;
        if (skipRemoteCheck) {
            for (LfsPointer pointer : cleanup) {
                if (LfsTransfer.deleteCachedObject(repository, pointer)) cleaned++;
            }
        } else if (!cleanup.isEmpty()) {
            useRemote(repository, cleanupRemote);
            try {
                cleaned = REPOSITORIES.get(repository).transfer(repository).cleanCachedObjects(cleanup);
            } catch (IOException unavailable) {
                // The work tree has already been released, and the local objects are still available.
            }
        }
        return new ReleaseResult(count, cleaned, cleanup.size() - cleaned);
    }

    private static IndexedPointer workTreePointer(Repository repository, File root, DirCacheEntry entry,
            ObjectReader reader) throws IOException {
        if (!isTrackedFile(entry)) return null;
        File target = new File(root, entry.getPathString());
        byte[] bytes = readWorkTreePointer(root, target);
        if (bytes.length == 0) return null;
        return indexedPointer(repository, entry, target, reader, bytes);
    }

    private static IndexedPointer indexedPointer(Repository repository, DirCacheEntry entry, File target,
            ObjectReader reader, byte[] expected) throws IOException {
        byte[] bytes = indexedPointerBytes(entry, reader);
        if (bytes == null || expected != null && !Arrays.equals(expected, bytes)) return null;
        LfsPointer pointer = pointer(bytes);
        return pointer == null || !isLfsPath(repository, entry.getPathString()) ? null
                : new IndexedPointer(entry, target, bytes, pointer);
    }

    private static byte[] indexedPointerBytes(DirCacheEntry entry, ObjectReader reader) throws IOException {
        ObjectLoader blob = reader.open(entry.getObjectId(), Constants.OBJ_BLOB);
        return blob.getSize() > MAX_POINTER ? null : blob.getCachedBytes(MAX_POINTER);
    }

    private static boolean isLfsPath(Repository repository, String path) throws IOException {
        return hasLfsFilter(getAttributesForPath(repository, path).get(Constants.ATTR_FILTER));
    }

    private static boolean hasLfsFilter(Attribute filter) {
        return filter != null && "lfs".equals(filter.getValue());
    }

    private static boolean isTrackedFile(DirCacheEntry entry) {
        return entry != null && entry.getStage() == 0 && !entry.isSkipWorkTree()
                && (entry.getFileMode() == FileMode.REGULAR_FILE || entry.getFileMode() == FileMode.EXECUTABLE_FILE);
    }

    private static boolean sameEntry(DirCacheEntry expected, DirCacheEntry live) {
        return isTrackedFile(live) && live.getFileMode() == expected.getFileMode()
                && live.getObjectId().equals(expected.getObjectId());
    }

    @FunctionalInterface
    private interface WorkTreeCheck {
        boolean matches() throws IOException;
    }

    private static boolean replaceWorkTreeFile(Repository repository, IndexedPointer file, InputStream replacement,
            WorkTreeCheck unchanged) throws IOException {
        File target = file.target();
        File temporary = null;
        try {
            try (InputStream source = replacement) {
                if (!unchanged.matches()) return false;
                temporary = File.createTempFile(".lfs-", ".tmp", target.getParentFile());
                try (OutputStream destination = new FileOutputStream(temporary)) {
                    copy(source, destination);
                }
            }
            // Re-check the index and work tree after preparing the whole replacement.
            DirCache locked = repository.lockDirCache();
            try {
                if (!sameEntry(file.entry(), locked.getEntry(file.entry().getPathString())) || !unchanged.matches()) return false;
                FS fs = repository.getFS();
                if (fs.supportsExecute() && fs.canExecute(target)) fs.setExecute(temporary, true);
                AndroidFileAccess.move(temporary.toPath(), target.toPath(), StandardCopyOption.ATOMIC_MOVE,
                        StandardCopyOption.REPLACE_EXISTING);
                return true;
            } finally {
                locked.unlock();
            }
        } finally {
            if (temporary != null) AndroidFileAccess.deleteIfExists(temporary.toPath());
        }
    }

    private record FileSnapshot(long size, FileTime modified, Object key) {}

    private static FileSnapshot releaseSnapshot(Repository repository, File root, File target, DirCacheEntry entry)
            throws IOException {
        if (!isInWorkTree(root, target)) return null;
        try {
            BasicFileAttributes attributes = AndroidFileAccess.readAttributes(target.toPath(), BasicFileAttributes.class,
                    LinkOption.NOFOLLOW_LINKS);
            if (!attributes.isRegularFile()) return null;
            if (repository.getConfig().get(WorkingTreeOptions.KEY).isFileMode()
                    && repository.getFS().canExecute(target) != (entry.getFileMode() == FileMode.EXECUTABLE_FILE)) return null;
            return new FileSnapshot(attributes.size(), attributes.lastModifiedTime(), attributes.fileKey());
        } catch (IOException error) {
            if (!AndroidFileAccess.exists(target.toPath(), LinkOption.NOFOLLOW_LINKS)) return null;
            throw error;
        }
    }

    private static boolean isInWorkTree(File root, File target) throws IOException {
        return target.toPath().startsWith(root.toPath()) && target.getCanonicalFile().equals(target);
    }

    private static byte[] readWorkTreePointer(File root, File target) throws IOException {
        if (!mightBePointer(target) || !isInWorkTree(root, target)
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
        private final Context context;
        private Collection<RemoteRefUpdate> refs;

        UploadHook(Repository repository, PrintStream output, PrintStream error, Context context) {
            super(repository, output, error);
            this.context = context;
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
            LfsTransfer transfer = new LfsTransfer(repository, context.project, getRemoteName(), url, context.proxy);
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
