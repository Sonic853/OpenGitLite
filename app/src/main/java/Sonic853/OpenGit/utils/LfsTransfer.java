package com.Sonic853.OpenGit.utils;

import com.Sonic853.OpenGit.compat.AndroidFileAccess;
import com.Sonic853.OpenGit.compat.StreamReads;
import com.Sonic853.OpenGit.data.Project;
import com.jcraft.jsch.JSchHostKeyException;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.URISyntaxException;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.MessageDigest;
import java.util.Collection;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import okhttp3.Credentials;
import okhttp3.HttpUrl;
import okhttp3.MediaType;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.RequestBody;
import okhttp3.Response;
import org.eclipse.jgit.lfs.Lfs;
import org.eclipse.jgit.lfs.LfsPointer;
import org.eclipse.jgit.lfs.Protocol;
import org.eclipse.jgit.lfs.internal.LfsConfig;
import org.eclipse.jgit.lfs.lib.LongObjectId;
import org.eclipse.jgit.lib.Repository;
import org.eclipse.jgit.transport.RemoteConfig;
import org.eclipse.jgit.transport.RemoteSession;
import org.eclipse.jgit.transport.URIish;
import org.eclipse.jgit.transport.UsernamePasswordCredentialsProvider;
import org.eclipse.jgit.util.QuotedString;
import org.eclipse.jgit.util.StringUtils;
import org.eclipse.jgit.util.io.NullOutputStream;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;
import static java.nio.charset.StandardCharsets.UTF_8;

/** Git LFS Batch API with the basic HTTP transfer adapter. */
final class LfsTransfer {
    private static final int BATCH_SIZE = 100;
    private static final int JSON_LIMIT = 1024 * 1024;
    private static final int SSH_TIMEOUT = 30;
    private static final int SSH_ERROR_LIMIT = 4096;
    private static final String GITHUB = "github.com";
    private static final Pattern GITHUB_PATH = Pattern.compile("/?([A-Za-z0-9-]+/[A-Za-z0-9._-]+)");
    private static final Pattern SIMPLE_SSH_PATH = Pattern.compile("[A-Za-z0-9_./][A-Za-z0-9_./-]*");
    private static final String LFS_MEDIA_TYPE = "application/vnd.git-lfs+json";
    private static final MediaType LFS_JSON = MediaType.get(LFS_MEDIA_TYPE);
    private static final MediaType BINARY = MediaType.get("application/octet-stream");
    private static final OkHttpClient HTTP = new OkHttpClient.Builder()
            .followRedirects(false).readTimeout(60, TimeUnit.SECONDS).writeTimeout(60, TimeUnit.SECONDS).build();

    private final Repository repository;
    private final Project project;
    private final String remote;
    private final URIish gitUrl;
    private final NetworkProxy proxy;
    private final OkHttpClient http;

    LfsTransfer(Repository repository, Project project, String remote, URIish gitUrl, NetworkProxy proxy) {
        this.repository = repository;
        this.project = project;
        this.remote = remote;
        this.gitUrl = gitUrl;
        this.proxy = proxy;
        http = proxy.configure(HTTP);
    }

    static URIish fetchUrl(Repository repository, String remote) throws IOException {
        try {
            List<URIish> urls = new RemoteConfig(repository.getConfig(), remote).getURIs();
            return urls.isEmpty() ? null : urls.get(0);
        } catch (URISyntaxException invalid) {
            throw new IOException("Git LFS 远程地址无效", invalid);
        }
    }

    static File cachedFile(Repository repository, LfsPointer pointer) {
        File file = new Lfs(repository).getMediaFile(pointer.getOid()).toFile();
        return AndroidFileAccess.isRegularFile(file.toPath(), LinkOption.NOFOLLOW_LINKS)
                && file.length() == pointer.getSize() ? file : null;
    }

    File download(LfsPointer pointer) throws IOException {
        File cached = cachedFile(repository, pointer);
        if (cached != null) return cached;
        Endpoint endpoint = endpoint(false);
        JSONObject item = batch(endpoint, Protocol.OPERATION_DOWNLOAD, List.of(pointer), null).get(pointer.getOid().name());
        JSONObject action = action(item, Protocol.OPERATION_DOWNLOAD);
        if (action == null) throw new IOException("Git LFS 服务器未提供下载地址");

        try (Response response = execute(actionRequest(endpoint, item, action).get().build(), endpoint);
             InputStream content = response.body().byteStream()) {
            File saved = cacheObject(repository, pointer, content);
            if (saved == null) throw invalidObject();
            return saved;
        }
    }

    static boolean preserveLocalObject(Repository repository, LfsPointer pointer, File workTreeFile) throws IOException {
        File cached = cachedFile(repository, pointer);
        try (InputStream content = new FileInputStream(workTreeFile)) {
            if (cached != null && matchesObject(cached, pointer)) {
                return copyMatchingObject(pointer, content, NullOutputStream.INSTANCE);
            }
            return cacheObject(repository, pointer, content) != null;
        }
    }

    int cleanCachedObjects(Collection<LfsPointer> candidates) {
        if (candidates.isEmpty()) return 0;
        int cleaned = 0;
        try {
            Endpoint endpoint = endpoint(false);
            List<LfsPointer> objects = List.copyOf(candidates);
            for (int start = 0; start < objects.size(); start += BATCH_SIZE) {
                List<LfsPointer> group = objects.subList(start, Math.min(start + BATCH_SIZE, objects.size()));
                Map<String, JSONObject> entries = batch(endpoint, Protocol.OPERATION_DOWNLOAD, group, null, true);
                for (LfsPointer pointer : group) {
                    JSONObject item = entries.get(pointer.getOid().name());
                    if (!item.isNull("error")) continue;
                    JSONObject download = action(item, Protocol.OPERATION_DOWNLOAD);
                    File local = cachedFile(repository, pointer);
                    if (download != null && local != null && canReadObject(endpoint, item, download, pointer, local)
                            && deleteCachedObject(repository, pointer)) {
                        cleaned++;
                    }
                }
            }
        } catch (IOException unavailable) {
            // Keep every object whose remote copy could not be confirmed.
        }
        return cleaned;
    }

    private boolean canReadObject(Endpoint endpoint, JSONObject item, JSONObject action, LfsPointer pointer, File local)
            throws IOException {
        Request.Builder request = actionRequest(endpoint, item, action).get().header("Accept-Encoding", "identity");
        if (pointer.getSize() > 0) request.header("Range", "bytes=0-0");
        try (Response response = execute(request.build(), endpoint)) {
            boolean sameSize = response.code() == 206
                    ? pointer.getSize() > 0 && ("bytes 0-0/" + pointer.getSize()).equalsIgnoreCase(response.header("Content-Range"))
                    : response.code() == 200 && response.body().contentLength() == pointer.getSize();
            if (!sameSize) return false;
            if (pointer.getSize() == 0) return true;
            try (InputStream cached = new FileInputStream(local)) {
                int firstByte = cached.read();
                return firstByte >= 0 && response.body().byteStream().read() == firstByte;
            }
        } catch (HttpFailure rejected) {
            if (rejected.status == 403 || rejected.status == 404 || rejected.status == 416) return false;
            throw rejected;
        }
    }

    static boolean deleteCachedObject(Repository repository, LfsPointer pointer) {
        File object = cachedFile(repository, pointer);
        if (object == null) return false;
        Path gitDir = repository.getDirectory().toPath().toAbsolutePath();
        Path location = object.toPath().toAbsolutePath();
        if (!location.getParent().startsWith(gitDir)) return false;
        // A linked cache may be shared. Check the directories themselves; older Android versions cache canonical paths.
        for (Path dir = location.getParent(); !dir.equals(gitDir); dir = dir.getParent()) {
            if (dir.endsWith("..") || !AndroidFileAccess.isDirectory(dir, LinkOption.NOFOLLOW_LINKS)) return false;
        }
        try {
            return AndroidFileAccess.deleteIfExists(location);
        } catch (IOException unavailable) {
            return false;
        }
    }

    private static File cacheObject(Repository repository, LfsPointer pointer, InputStream content) throws IOException {
        File object = new Lfs(repository).getMediaFile(pointer.getOid()).toFile();
        File directory = object.getParentFile();
        if (!directory.isDirectory() && !directory.mkdirs() && !directory.isDirectory()) {
            throw new IOException("无法创建 Git LFS 对象目录");
        }
        File temporary = File.createTempFile("object-", ".lfs", directory);
        try {
            try (OutputStream output = new FileOutputStream(temporary)) {
                if (!copyMatchingObject(pointer, content, output)) return null;
            }
            AndroidFileAccess.move(temporary.toPath(), object.toPath(), StandardCopyOption.ATOMIC_MOVE,
                    StandardCopyOption.REPLACE_EXISTING);
            return object;
        } finally {
            AndroidFileAccess.deleteIfExists(temporary.toPath());
        }
    }

    void upload(Collection<LfsPointer> pointers, String ref) throws IOException {
        if (pointers.isEmpty()) return;
        Endpoint endpoint = endpoint(true);
        List<LfsPointer> all = List.copyOf(pointers);
        for (int start = 0; start < all.size(); start += BATCH_SIZE) {
            List<LfsPointer> group = all.subList(start, Math.min(start + BATCH_SIZE, all.size()));
            Map<String, JSONObject> actions = batch(endpoint, Protocol.OPERATION_UPLOAD, group, ref);
            for (LfsPointer pointer : group) {
                JSONObject item = actions.get(pointer.getOid().name());
                JSONObject upload = action(item, Protocol.OPERATION_UPLOAD);
                JSONObject verify = action(item, "verify");
                if (upload != null) uploadFile(endpoint, item, upload, pointer);
                if (verify != null) {
                    try (Response ignored = execute(actionRequest(endpoint, item, verify)
                            .header("Accept", LFS_MEDIA_TYPE)
                            .post(RequestBody.create(objectSpec(pointer).toString(), LFS_JSON)).build(), endpoint)) {
                        // A successful response completes the server's optional verification step.
                    }
                }
            }
        }
    }

    private void uploadFile(Endpoint endpoint, JSONObject item, JSONObject action, LfsPointer pointer) throws IOException {
        File file = cachedFile(repository, pointer);
        if (file == null) throw new IOException("本地缺少 Git LFS 对象：" + pointer.getOid().name());
        if (!matchesObject(file, pointer)) throw invalidObject();
        Request.Builder builder = actionRequest(endpoint, item, action);
        String type = builder.build().header("Content-Type");
        MediaType mediaType = type == null ? BINARY : MediaType.parse(type);
        try (Response ignored = execute(builder.put(RequestBody.create(file, mediaType)).build(), endpoint)) {
            // The file-backed body supplies Content-Length and does not buffer the file in memory.
        }
    }

    private static boolean matchesObject(File file, LfsPointer pointer) throws IOException {
        try (InputStream content = new FileInputStream(file)) {
            return copyMatchingObject(pointer, content, NullOutputStream.INSTANCE);
        }
    }

    private static boolean copyMatchingObject(LfsPointer pointer, InputStream input, OutputStream output) throws IOException {
        MessageDigest digest = org.eclipse.jgit.lfs.lib.Constants.newMessageDigest();
        long remaining = pointer.getSize();
        byte[] buffer = new byte[32 * 1024];
        int length;
        while ((length = input.read(buffer)) != -1) {
            if (length > remaining) return false;
            remaining -= length;
            digest.update(buffer, 0, length);
            output.write(buffer, 0, length);
        }
        return remaining == 0 && pointer.getOid().equals(LongObjectId.fromRaw(digest.digest()));
    }

    private static IOException invalidObject() {
        return new IOException("Git LFS 对象大小或 SHA-256 校验失败");
    }

    private Map<String, JSONObject> batch(Endpoint endpoint, String operation, List<LfsPointer> pointers, String ref)
            throws IOException {
        return batch(endpoint, operation, pointers, ref, false);
    }

    private Map<String, JSONObject> batch(Endpoint endpoint, String operation, List<LfsPointer> pointers, String ref,
            boolean allowUnavailable) throws IOException {
        try {
            JSONArray requested = new JSONArray();
            Map<String, Long> sizes = new HashMap<>();
            for (LfsPointer pointer : pointers) {
                requested.put(objectSpec(pointer));
                if (sizes.put(pointer.getOid().name(), pointer.getSize()) != null) {
                    throw new IOException("同一个 Git LFS 对象的指针大小不一致");
                }
            }
            JSONObject body = new JSONObject().put("operation", operation).put("objects", requested)
                    .put("transfers", new JSONArray().put("basic")).put("hash_algo", "sha256");
            if (ref != null) body.put("ref", new JSONObject().put("name", ref));
            Request request = withHeaders(endpoint.url(), endpoint.headers())
                    .header("Accept", LFS_MEDIA_TYPE)
                    .post(RequestBody.create(body.toString(), LFS_JSON)).build();
            JSONObject result;
            try (Response response = execute(request, endpoint)) {
                result = parseJson(response.body().byteStream());
            }
            if (!"basic".equals(result.optString("transfer", "basic"))
                    || !"sha256".equals(result.optString("hash_algo", "sha256"))) {
                throw new IOException("Git LFS 服务器要求不支持的传输方式或哈希算法");
            }
            JSONArray objects = result.getJSONArray("objects");
            Map<String, JSONObject> entries = new HashMap<>();
            for (int i = 0; i < objects.length(); i++) {
                JSONObject item = objects.getJSONObject(i);
                String oid = item.getString("oid");
                Long size = sizes.get(oid);
                if (size == null) continue;
                if (item.has("error") && !item.isNull("error")) {
                    int code = item.getJSONObject("error").getInt("code");
                    if (!allowUnavailable) throw new IOException("Git LFS 对象请求失败（" + code + "）：" + oid);
                } else if (size != item.getLong("size")) {
                    throw new IOException("Git LFS 对象响应与请求不符");
                }
                if (entries.put(oid, item) != null) {
                    throw new IOException("Git LFS 对象响应与请求不符");
                }
            }
            if (entries.size() != sizes.size()) throw new IOException("Git LFS 服务器未返回所有请求的对象");
            return entries;
        } catch (JSONException invalid) {
            throw new IOException("Git LFS 服务器响应无效", invalid);
        } catch (IOException failure) {
            if (endpoint.sshFailure() == null) throw failure;
            failure.addSuppressed(endpoint.sshFailure());
            throw new IOException(endpoint.sshFailure().getMessage()
                    + "；GitHub HTTPS 下载失败：" + failure.getMessage(), failure);
        }
    }

    private static JSONObject objectSpec(LfsPointer pointer) throws IOException {
        try {
            return new JSONObject().put("oid", pointer.getOid().name()).put("size", pointer.getSize());
        } catch (JSONException invalid) {
            throw new IOException("Git LFS 对象信息无效", invalid);
        }
    }

    private record Endpoint(HttpUrl url, Map<String, String> headers, String basicAuthorization,
                            IOException sshFailure) {}

    private Endpoint endpoint(boolean upload) throws IOException {
        LfsConfig lfs = new LfsConfig(repository);
        String url = upload ? nonEmpty(lfs.getString("lfs", null, "pushurl")) : null;
        if (url == null) url = nonEmpty(lfs.getString("lfs", null, "url"));
        if (url == null && upload) url = nonEmpty(repository.getConfig().getString("remote", remote, "lfspushurl"));
        if (url == null) {
            url = nonEmpty(lfs.getString("remote", remote, "lfsurl"));
        }
        Map<String, String> headers = new LinkedHashMap<>();
        HttpUrl gitHttp = gitUrl == null ? null : HttpUrl.parse(gitUrl.setUser(null).setPass(null).toASCIIString());
        IOException sshFailure = null;
        HttpUrl base;
        if (url != null) {
            base = checkedUrl(url);
        } else if (gitHttp != null) {
            base = gitHttp.newBuilder().encodedPath(StringUtils.nameWithDotGit(trimSlash(gitHttp.encodedPath()))
                    + Protocol.INFO_LFS_ENDPOINT).build();
        } else if (gitUrl != null && gitUrl.getHost() != null && (gitUrl.getScheme() == null
                || "ssh".equalsIgnoreCase(gitUrl.getScheme()) || "git+ssh".equalsIgnoreCase(gitUrl.getScheme())
                || "ssh+git".equalsIgnoreCase(gitUrl.getScheme()))) {
            String githubPath = githubPath(gitUrl);
            JSONObject ssh = null;
            try {
                ssh = sshEndpoint(upload);
            } catch (SshAuthorizationFailure unavailable) {
                if (upload || githubPath == null) throw unavailable;
                // Public GitHub objects can be downloaded anonymously over HTTPS through the same proxy.
                sshFailure = unavailable;
            }
            if (ssh == null) {
                String host = githubPath == null ? gitUrl.getHost() : GITHUB;
                String path = githubPath == null ? trimSlash(gitUrl.getRawPath()).replaceFirst("^/", "") : githubPath;
                base = new HttpUrl.Builder().scheme("https").host(host)
                        .encodedPath('/' + StringUtils.nameWithDotGit(path) + Protocol.INFO_LFS_ENDPOINT).build();
            } else {
                base = checkedUrl(ssh.optString("href"));
                headers.putAll(headers(ssh));
            }
        } else {
            throw new IOException("仓库没有可用的 Git LFS 服务器地址");
        }
        String authorization = null;
        if (gitHttp != null && sameOrigin(gitHttp, base) && project.getAuthentication() == Project.PASSWORD
                && GitUtils.usesProjectAuthentication(project, gitUrl)) {
            String user = CredentialStorage.getUsername(project);
            String password = CredentialStorage.getPassword(project);
            if (user != null && password != null) {
                authorization = Credentials.basic(user, password, UTF_8);
                headers.put("Authorization", authorization);
            }
        }
        HttpUrl batchUrl = base.newBuilder().encodedPath(trimSlash(base.encodedPath()) + Protocol.OBJECTS_LFS_ENDPOINT).build();
        return new Endpoint(batchUrl, headers, authorization, sshFailure);
    }

    private static String githubPath(URIish uri) {
        int port = uri.getPort();
        String host = uri.getHost();
        boolean github = (GITHUB.equalsIgnoreCase(host) && (port <= 0 || port == 22))
                || ("ssh.github.com".equalsIgnoreCase(host) && port == 443);
        if (!github || uri.getPath() == null) return null;
        Matcher path = GITHUB_PATH.matcher(trimSlash(uri.getPath()));
        return path.matches() ? path.group(1) : null;
    }

    static String sshAuthenticateCommand(URIish uri, boolean upload) throws IOException {
        String path = githubPath(uri);
        if (path == null) path = uri.getPath();
        if (path == null || path.isEmpty()) throw new IOException("Git LFS SSH 仓库路径为空");
        // Keep ordinary paths unquoted for Git hosts that parse the command without a shell.
        String argument = SIMPLE_SSH_PATH.matcher(path).matches() ? path : QuotedString.BOURNE.quote(path);
        return "git-lfs-authenticate " + argument + " "
                + (upload ? Protocol.OPERATION_UPLOAD : Protocol.OPERATION_DOWNLOAD);
    }

    private JSONObject sshEndpoint(boolean upload) throws IOException {
        String command = sshAuthenticateCommand(gitUrl, upload);
        boolean authorized = GitUtils.usesProjectAuthentication(project, gitUrl);
        ProjectSshSessionFactory factory = new ProjectSshSessionFactory(authorized ? project : null, proxy);
        UsernamePasswordCredentialsProvider credentials = null;
        if (authorized && project.getAuthentication() == Project.PASSWORD) {
            String password = CredentialStorage.getPassword(project);
            credentials = new UsernamePasswordCredentialsProvider(CredentialStorage.getUsername(project), password == null ? "" : password);
        }
        RemoteSession session;
        try {
            session = factory.getSession(gitUrl.setPath("").setPass(null), credentials, repository.getFS(), SSH_TIMEOUT * 1000);
        } catch (IOException failure) {
            for (Throwable cause = failure; cause != null; cause = cause.getCause()) {
                if (cause instanceof JSchHostKeyException) {
                    throw new IOException("Git LFS SSH 主机密钥校验失败", failure);
                }
            }
            throw new SshAuthorizationFailure("Git LFS 无法建立 SSH 会话（" + gitUrl.getHost() + "）", failure);
        }
        try {
            Process process;
            try {
                process = session.exec(command, SSH_TIMEOUT);
            } catch (IOException failure) {
                throw new SshAuthorizationFailure("Git LFS 无法启动 SSH 授权命令", failure);
            }
            var diagnostic = new FutureTask<>(() -> readSshDiagnostic(process));
            Thread stderr = new Thread(diagnostic, "Git LFS SSH stderr");
            stderr.setDaemon(true);
            stderr.start();
            FutureTask<JSONObject> result = new FutureTask<>(() -> {
                try (InputStream input = process.getInputStream()) {
                    byte[] bytes = readJsonBytes(input);
                    int status = process.waitFor();
                    if (status == 127) return null;
                    if (status != 0) {
                        throw new SshAuthorizationFailure(sshExitMessage(status, bytes, diagnostic.get()), null);
                    }
                    try {
                        return new JSONObject(new String(bytes, UTF_8));
                    } catch (JSONException invalid) {
                        throw new IOException("Git LFS SSH 服务器返回了无效的授权");
                    }
                }
            });
            Thread output = new Thread(result, "Git LFS SSH authorization");
            output.setDaemon(true);
            output.start();
            try {
                return result.get(SSH_TIMEOUT, TimeUnit.SECONDS);
            } catch (InterruptedException interrupted) {
                Thread.currentThread().interrupt();
                throw new IOException("Git LFS SSH 授权已中断", interrupted);
            } catch (ExecutionException | TimeoutException failure) {
                if (failure.getCause() instanceof IOException io) throw io;
                throw new IOException("无法读取 Git LFS SSH 授权", failure);
            } finally {
                process.destroy();
                result.cancel(true);
                diagnostic.cancel(true);
            }
        } finally {
            factory.releaseSession(session);
        }
    }

    private static String readSshDiagnostic(Process process) {
        try (InputStream error = process.getErrorStream()) {
            byte[] prefix = StreamReads.readNBytes(error, SSH_ERROR_LIMIT);
            byte[] buffer = new byte[SSH_ERROR_LIMIT];
            while (error.read(buffer) != -1) {
                // Drain additional output so the SSH command can complete.
            }
            return new String(prefix, UTF_8);
        } catch (IOException unavailable) {
            return "";
        }
    }

    private static String sshExitMessage(int status, byte[] output, String diagnostic) {
        String reason = (diagnostic + "\n" + new String(output, 0, Math.min(output.length, SSH_ERROR_LIMIT), UTF_8))
                .toLowerCase(Locale.ROOT);
        String message = "Git LFS SSH 授权失败（" + status + "）";
        if (reason.contains("repository not found")) return message + "：仓库不存在或当前凭证无权访问";
        if (reason.contains("saml") || reason.contains("single sign-on")) return message + "：组织要求单点登录授权";
        if (reason.contains("permission denied") || reason.contains("access denied")) return message + "：服务器拒绝访问";
        return message;
    }

    private static final class SshAuthorizationFailure extends IOException {
        SshAuthorizationFailure(String message, Throwable cause) {
            super(message, cause);
        }
    }

    private static Request.Builder actionRequest(Endpoint endpoint, JSONObject item, JSONObject action) throws IOException {
        HttpUrl url = checkedUrl(action.optString("href"));
        if (endpoint.url().isHttps() && !url.isHttps()) throw new IOException("Git LFS 对象地址不支持 HTTPS");
        Request.Builder request = withHeaders(url, headers(action));
        if (!item.optBoolean("authenticated") && sameOrigin(endpoint.url(), url)
                && endpoint.basicAuthorization() != null && request.build().header("Authorization") == null) {
            request.header("Authorization", endpoint.basicAuthorization());
        }
        return request;
    }

    private static JSONObject action(JSONObject item, String key) throws IOException {
        try {
            if (item.isNull("actions")) return null;
            JSONObject actions = item.getJSONObject("actions");
            return actions.isNull(key) ? null : actions.getJSONObject(key);
        } catch (JSONException invalid) {
            throw new IOException("Git LFS 服务器返回了无效的对象操作", invalid);
        }
    }

    private static Map<String, String> headers(JSONObject action) throws IOException {
        JSONObject headers = action.optJSONObject("header");
        Map<String, String> result = new LinkedHashMap<>();
        if (headers != null) {
            try {
                var keys = headers.keys();
                while (keys.hasNext()) {
                    String name = keys.next();
                    result.put(name, headers.getString(name));
                }
            } catch (JSONException invalid) {
                throw new IOException("Git LFS 服务器返回了无效的请求头", invalid);
            }
        }
        return result;
    }

    private static Request.Builder withHeaders(HttpUrl url, Map<String, String> headers) throws IOException {
        Request.Builder request = new Request.Builder().url(url);
        try {
            headers.forEach(request::header);
        } catch (IllegalArgumentException invalid) {
            throw new IOException("Git LFS 服务器返回了无效的请求头");
        }
        return request;
    }

    private static final class HttpFailure extends IOException {
        final int status;
        HttpFailure(int status) {
            super("Git LFS 请求失败（HTTP " + status + "）");
            this.status = status;
        }
    }

    private Response execute(Request request, Endpoint endpoint) throws IOException {
        for (int redirects = 0; redirects <= 5; redirects++) {
            Response response = http.newCall(request).execute();
            if (response.isSuccessful()) return response;
            int status = response.code();
            String location = response.header("Location");
            response.close();
            if (status == 401) {
                if (sameOrigin(request.url(), endpoint.url()) && endpoint.basicAuthorization() != null
                        && endpoint.basicAuthorization().equals(request.header("Authorization"))) {
                    CredentialStorage.removePassword(project);
                }
                throw new IOException("Git LFS 未通过身份验证（HTTP 401）");
            }
            if (status < 300 || status >= 400 || location == null) throw new HttpFailure(status);

            HttpUrl next = request.url().resolve(location);
            if (next == null || !next.username().isEmpty() || !next.password().isEmpty()
                    || request.url().isHttps() && !next.isHttps()) throw new IOException("Git LFS 重定向地址无效");
            boolean same = sameOrigin(request.url(), next);
            if (!"GET".equals(request.method()) && (!same || status != 307 && status != 308)) {
                throw new IOException("Git LFS 服务器重定向了写入请求");
            }
            request = same ? request.newBuilder().url(next).build() : new Request.Builder().url(next).build();
        }
        throw new IOException("Git LFS 重定向次数过多");
    }

    private static JSONObject parseJson(InputStream input) throws IOException, JSONException {
        return new JSONObject(new String(readJsonBytes(input), UTF_8));
    }

    private static byte[] readJsonBytes(InputStream input) throws IOException {
        byte[] bytes = StreamReads.readNBytes(input, JSON_LIMIT + 1);
        if (bytes.length > JSON_LIMIT) throw new IOException("Git LFS 响应过大");
        return bytes;
    }

    private static HttpUrl checkedUrl(String value) throws IOException {
        HttpUrl url = HttpUrl.parse(value);
        if (url == null || !url.username().isEmpty() || !url.password().isEmpty()) {
            throw new IOException("Git LFS 服务器地址无效");
        }
        return url;
    }

    private static boolean sameOrigin(HttpUrl first, HttpUrl second) {
        return first.scheme().equals(second.scheme()) && first.host().equals(second.host()) && first.port() == second.port();
    }

    private static String nonEmpty(String value) {
        return value == null || value.trim().isEmpty() ? null : value;
    }

    private static String trimSlash(String value) {
        int end = value.length();
        while (end > 0 && value.charAt(end - 1) == '/') end--;
        return value.substring(0, end);
    }
}
