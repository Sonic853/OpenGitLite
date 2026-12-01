package com.Sonic853.OpenGit.utils;

import com.Sonic853.OpenGit.data.GitFile;
import com.Sonic853.OpenGit.data.Project;
import com.Sonic853.OpenGit.data.LocalCredential.SigningMode;
import com.Sonic853.OpenGit.utils.GitLfs.PendingFile;
import com.Sonic853.OpenGit.utils.GitLfs.ReleaseResult;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.net.MalformedURLException;
import java.net.Proxy;
import java.net.URISyntaxException;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import org.eclipse.jgit.api.AddCommand;
import org.eclipse.jgit.api.CheckoutCommand;
import org.eclipse.jgit.api.CloneCommand;
import org.eclipse.jgit.api.FetchCommand;
import org.eclipse.jgit.api.Git;
import org.eclipse.jgit.api.PullCommand;
import org.eclipse.jgit.api.PushCommand;
import org.eclipse.jgit.api.ResetCommand;
import org.eclipse.jgit.api.RmCommand;
import org.eclipse.jgit.api.TransportCommand;
import org.eclipse.jgit.api.errors.GitAPIException;
import org.eclipse.jgit.api.errors.JGitInternalException;
import org.eclipse.jgit.diff.DiffEntry;
import org.eclipse.jgit.diff.DiffFormatter;
import org.eclipse.jgit.lib.ObjectId;
import org.eclipse.jgit.lib.ObjectReader;
import org.eclipse.jgit.lib.ProgressMonitor;
import org.eclipse.jgit.lib.Ref;
import org.eclipse.jgit.lib.Repository;
import org.eclipse.jgit.lib.StoredConfig;
import org.eclipse.jgit.revwalk.RevCommit;
import org.eclipse.jgit.revwalk.RevObject;
import org.eclipse.jgit.revwalk.RevTag;
import org.eclipse.jgit.revwalk.RevWalk;
import org.eclipse.jgit.storage.file.FileRepositoryBuilder;
import org.eclipse.jgit.transport.PushResult;
import org.eclipse.jgit.transport.SshTransport;
import org.eclipse.jgit.transport.TransportHttp;
import org.eclipse.jgit.transport.URIish;
import org.eclipse.jgit.transport.UsernamePasswordCredentialsProvider;
import org.eclipse.jgit.treewalk.AbstractTreeIterator;
import org.eclipse.jgit.treewalk.CanonicalTreeParser;
import org.eclipse.jgit.treewalk.EmptyTreeIterator;
import org.eclipse.jgit.util.io.DisabledOutputStream;

public class GitUtils {
    public static boolean repositoryCloned(Project project) {
        return new File(project.getLocalPath(), ".git").exists();
    }

    public static Repository getRepository(Project project) throws IOException {
        try {
            Repository repository = new FileRepositoryBuilder()
                    .setGitDir(new File(project.getLocalPath(), ".git"))
                    .readEnvironment()
                    .build();
            return GitLfs.attach(repository, project);
        } catch (IllegalArgumentException invalidConfig) {
            // BaseRepositoryBuilder may report an invalid existing .git/config before opening it.
            throw new IOException(invalidConfig.getMessage(), invalidConfig);
        }
    }

    public static void cloneRepository(Project project, ProgressMonitor progress) throws GitAPIException {
        cloneRepository(project, progress, false);
    }

    public static void applyAuthor(Project project, Repository repo) {
        StoredConfig config = repo.getConfig();
        String author = project.author(config.getString("user", null, "name"));
        String email = project.email(config.getString("user", null, "email"));
        if (!author.isEmpty()) config.setString("user", null, "name", author);
        if (!email.isEmpty()) config.setString("user", null, "email", email);
    }

    public static RevCommit commit(Project project, String message) throws GitAPIException, IOException {
        try (Repository repo = getRepository(project)) {
            applyCommitIdentity(project, repo);
            return Git.wrap(repo).commit().setMessage(message).call();
        }
    }

    public static void applyCommitIdentity(Project project, Repository repo) throws IOException {
        applyAuthor(project, repo);
        SigningMode mode = project.getSigningMode();
        if (mode == SigningMode.INHERIT) return;
        if (mode == SigningMode.NONE) {
            // Override commit.gpgSign for this operation, including commits created by merge or pull.
            repo.getConfig().setBoolean("commit", null, "gpgSign", false);
            return;
        }
        LocalKey key = project.getSigningKey();
        if (key == null) throw new IOException("请在仓库或凭证中设置 " + mode + " 签名私钥");
        GitCommitSigner.configure(repo, key);
    }

    public static String cloneRepository(Project project, ProgressMonitor progress, boolean trustCertificateOnce)
            throws GitAPIException {
        CloneCommand clone = Git.cloneRepository()
                .setURI(project.getUrl())
                .setDirectory(new File(project.getLocalPath()))
                .setProgressMonitor(progress);
        NetworkProxy proxy = NetworkProxy.current();
        configureTransport(project, clone, trustCertificateOnce, proxy);
        return GitLfs.cloneRepository(clone, project, proxy);
    }

    public static String pullRepository(Project project, ProgressMonitor progress, String remote)
            throws GitAPIException, IOException {
        try (Repository repository = getRepository(project)) {
            applyCommitIdentity(project, repository);
            GitLfs.useRemote(repository, remote);
            PullCommand pull = Git.wrap(repository).pull().setRemote(remote).setProgressMonitor(progress);
            configureTransport(project, pull, false, GitLfs.proxy(repository));
            pull.call();
            return GitLfs.downloadWarning(repository);
        }
    }

    public static String lfsDownloadRemote(Project project) throws IOException {
        try (Repository repository = getRepository(project)) {
            return GitLfs.downloadRemote(repository);
        }
    }

    public static List<String> lfsDownloadRemotes(Project project) throws IOException {
        try (Repository repository = getRepository(project)) {
            return GitLfs.downloadRemotes(repository);
        }
    }

    public static PendingFile pendingLfsFile(Project project, File file) throws IOException {
        List<PendingFile> pending = pendingLfsFiles(project, List.of(file));
        return pending.isEmpty() ? null : pending.get(0);
    }

    public static List<PendingFile> pendingLfsFiles(Project project, List<File> files) throws IOException {
        Set<String> paths = new LinkedHashSet<>();
        for (File file : files) {
            if (GitLfs.mightBePointer(file)) paths.add(getFilePattern(project, file));
        }
        if (paths.isEmpty()) return List.of();
        try (Repository repository = getRepository(project)) {
            return GitLfs.pendingFiles(repository, paths);
        }
    }

    public static void downloadLfsFile(Project project, PendingFile file, String remote) throws IOException {
        downloadLfsFiles(project, List.of(file), remote);
    }

    public static void downloadLfsFiles(Project project, List<PendingFile> files, String remote) throws IOException {
        try (Repository repository = getRepository(project)) {
            for (PendingFile file : files) GitLfs.downloadFile(repository, file, remote);
        }
    }

    public static int downloadLfsFiles(Project project, String remote) throws IOException {
        try (Repository repository = getRepository(project)) {
            GitLfs.useRemote(repository, remote);
            return GitLfs.downloadMissingFiles(repository);
        }
    }

    public static ReleaseResult releaseLfsFiles(Project project, List<File> files, String cleanupRemote) throws IOException {
        return releaseLfsFiles(project, files, cleanupRemote, false);
    }

    public static ReleaseResult releaseLfsFiles(Project project, List<File> files, String cleanupRemote,
            boolean skipRemoteCheck) throws IOException {
        Set<String> paths = new HashSet<>();
        for (File file : files) paths.add(getFilePattern(project, file));
        try (Repository repository = getRepository(project)) {
            return GitLfs.releaseFiles(repository, paths, cleanupRemote, skipRemoteCheck);
        }
    }

    public static ReleaseResult releaseAllLfsFiles(Project project, String cleanupRemote) throws IOException {
        return releaseAllLfsFiles(project, cleanupRemote, false);
    }

    public static ReleaseResult releaseAllLfsFiles(Project project, String cleanupRemote, boolean skipRemoteCheck) throws IOException {
        try (Repository repository = getRepository(project)) {
            return GitLfs.releaseFiles(repository, null, cleanupRemote, skipRemoteCheck);
        }
    }

    public static String lfsDownloadWarning(Repository repository) {
        return GitLfs.downloadWarning(repository);
    }

    public static void useLfsCheckoutRemote(Repository repository, String ref) {
        GitLfs.useCheckoutRemote(repository, ref);
    }

    public static void fetchRepository(Project project, ProgressMonitor progress, String remote)
            throws GitAPIException, IOException {
        try (Repository repository = getRepository(project)) {
            FetchCommand fetch = Git.wrap(repository).fetch().setRemote(remote).setProgressMonitor(progress);
            configureTransport(project, fetch, false, GitLfs.proxy(repository));
            fetch.call();
        }
    }

    public static Iterable<PushResult> pushRepository(Project project, ProgressMonitor progress, String remote, boolean pushTags)
            throws GitAPIException, IOException {
        try (Repository repository = getRepository(project)) {
            PushCommand push = Git.wrap(repository).push().setRemote(remote).setProgressMonitor(progress);
            if (pushTags) {
                push.setPushTags();
            }
            configureTransport(project, push, false, GitLfs.proxy(repository));
            return push.call();
        }
    }

    private static void configureTransport(Project project, TransportCommand<?, ?> command, boolean trustCertificateOnce,
            NetworkProxy proxy) {
        command.setTransportConfigCallback(transport -> {
            boolean authenticated = usesProjectAuthentication(project, transport.getURI());
            if (authenticated && project.getAuthentication() == Project.PASSWORD) {
                String password = CredentialStorage.getPassword(project);
                transport.setCredentialsProvider(new UsernamePasswordCredentialsProvider(
                        CredentialStorage.getUsername(project), password == null ? "" : password));
            }
            if (transport instanceof SshTransport ssh) {
                ssh.setSshSessionFactory(new ProjectSshSessionFactory(authenticated ? project : null, proxy));
            } else if (transport instanceof TransportHttp http) {
                configureHttp(project, http, authenticated, trustCertificateOnce, proxy.httpProxy());
            } else if (proxy.mode().isManual() && transport.getURI().getHost() != null
                    && !"file".equalsIgnoreCase(transport.getURI().getScheme())) {
                throw new JGitInternalException("使用应用代理时，请选择 HTTP(S) 或 SSH 仓库地址");
            }
        });
    }

    private static void configureHttp(Project project, TransportHttp transport, boolean authenticated,
            boolean trustCertificateOnce, Proxy proxy) {
        URL origin = null;
        if (authenticated || trustCertificateOnce) {
            try {
                origin = new URL(project.getUrl());
            } catch (MalformedURLException ignored) {
                // A Git remote alias has no explicit HTTPS origin to approve.
            }
        }
        if (origin != null || proxy != null) {
            transport.setHttpConnectionFactory(new ProjectHttpConnectionFactory(origin, authenticated,
                    trustCertificateOnce, proxy));
        }
    }

    static boolean usesProjectAuthentication(Project project, URIish target) {
        if (target.getHost() == null || project.getAuthentication() == Project.NONE) return false;
        try {
            URIish origin = new URIish(project.getUrl());
            String scheme = transportScheme(target);
            if (!scheme.equals(transportScheme(origin)) || !target.getHost().equalsIgnoreCase(origin.getHost())
                    || port(target, scheme) != port(origin, scheme)) return false;
            String username = CredentialStorage.getUsername(project);
            if (target.getUser() != null && username != null && !target.getUser().equals(username)) return false;
            return "ssh".equals(scheme) || (project.getAuthentication() == Project.PASSWORD
                    && ("http".equals(scheme) || "https".equals(scheme)));
        } catch (URISyntaxException e) {
            return false;
        }
    }

    private static String transportScheme(URIish uri) {
        String scheme = uri.getScheme();
        return scheme == null || "git+ssh".equals(scheme) || "ssh+git".equals(scheme)
                ? "ssh" : scheme.toLowerCase(Locale.ROOT);
    }

    private static int port(URIish uri, String scheme) {
        if (uri.getPort() > 0) return uri.getPort();
        return switch (scheme) {
            case "ssh" -> 22;
            case "https" -> 443;
            case "http" -> 80;
            default -> -1;
        };
    }

    public static String getFilePattern(Project project, File file) throws IOException {
        // Git paths name the link itself, even if it points outside the working tree.
        Path root = new File(project.getLocalPath()).toPath().toAbsolutePath().normalize();
        Path selection = file.toPath().toAbsolutePath().normalize();
        if (!selection.startsWith(root)) {
            throw new IOException("路径不在工作区内：" + file);
        }
        return root.relativize(selection).toString();
    }

    public static void stageFiles(Project project, List<GitFile> files) throws GitAPIException, IOException {
        try (Repository repository = getRepository(project)) {
            AddCommand add = Git.wrap(repository).add();
            for (GitFile file : files) {
                add.addFilepattern(getFilePattern(project, file.getFile()));
            }
            add.call();
        }
    }

    public static void unstageFiles(Project project, List<GitFile> files) throws GitAPIException, IOException {
        try (Repository repository = getRepository(project)) {
            ResetCommand reset = Git.wrap(repository).reset().setRef("HEAD");
            for (GitFile file : files) {
                reset.addPath(getFilePattern(project, file.getFile()));
            }
            reset.call();
        }
    }

    public static void removeFiles(Project project, List<GitFile> files) throws GitAPIException, IOException {
        try (Repository repository = getRepository(project)) {
            RmCommand remove = Git.wrap(repository).rm().setCached(true);
            for (GitFile file : files) {
                remove.addFilepattern(getFilePattern(project, file.getFile()));
            }
            remove.call();
        }
    }

    public static String revertFiles(Project project, List<GitFile> files) throws GitAPIException, IOException {
        try (Repository repository = getRepository(project)) {
            CheckoutCommand checkout = Git.wrap(repository).checkout();
            for (GitFile file : files) {
                checkout.addPath(getFilePattern(project, file.getFile()));
            }
            checkout.call();
            return GitLfs.downloadWarning(repository);
        }
    }

    public static String revert(Project project) throws GitAPIException, IOException {
        try (Repository repository = getRepository(project)) {
            Git.wrap(repository).reset().setRef("HEAD").setMode(ResetCommand.ResetType.HARD).call();
            return GitLfs.downloadWarning(repository);
        }
    }

    public static String formatDate(int time) {
        return new SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(new Date(time * 1000L));
    }

    public static String formatDateShort(int time) {
        return new SimpleDateFormat("yyyy-MM-dd", Locale.US).format(new Date(time * 1000L));
    }

    public static List<DiffEntry> getDiffList(Repository repository, RevCommit commit, RevWalk walk)
            throws IOException {
        try (DiffFormatter formatter = new DiffFormatter(DisabledOutputStream.INSTANCE)) {
            formatter.setRepository(repository);
            if (commit.getParentCount() == 0) {
                return formatter.scan(null, commit.getTree());
            }
            List<DiffEntry> entries = new ArrayList<>();
            for (RevCommit parent : commit.getParents()) {
                entries.addAll(formatter.scan(walk.parseCommit(parent).getTree(), commit.getTree()));
            }
            return entries;
        }
    }

    public static String getDiffText(Repository repository, DiffEntry entry) throws IOException {
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        try (DiffFormatter formatter = new DiffFormatter(output)) {
            formatter.setRepository(repository);
            formatter.format(entry);
        }
        return output.toString(StandardCharsets.UTF_8.name());
    }

    public static AbstractTreeIterator prepareTreeParser(Repository repository, String revision) throws IOException {
        ObjectId tree = repository.resolve(revision + "^{tree}");
        if (tree == null) {
            return new EmptyTreeIterator();
        }
        try (ObjectReader reader = repository.newObjectReader()) {
            return new CanonicalTreeParser(null, reader, tree);
        }
    }

    public List<Tag> getTags(Repository repository) throws GitAPIException, IOException {
        List<Tag> tags = new ArrayList<>();
        try (RevWalk walk = new RevWalk(repository)) {
            for (Ref ref : Git.wrap(repository).tagList().call()) {
                RevObject object = walk.parseAny(ref.getObjectId());
                if (object instanceof RevTag tag) {
                    tags.add(new Tag(tag.getTagName(), tag.getFullMessage()));
                } else if (object instanceof RevCommit) {
                    tags.add(new Tag(Repository.shortenRefName(ref.getName()), ""));
                }
            }
        }
        return tags;
    }

    public static class Tag {
        private final String name;
        private final String message;

        public Tag(String name, String message) {
            this.name = name;
            this.message = message;
        }

        public String getName() {
            return name;
        }

        public String getMessage() {
            return message;
        }
    }
}
