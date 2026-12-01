package com.Sonic853.OpenGit.utils;

import android.os.SystemClock;
import android.util.LruCache;
import java.io.IOException;
import java.net.URISyntaxException;
import java.util.Locale;
import java.util.Objects;
import java.util.concurrent.TimeUnit;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import okhttp3.HttpUrl;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.Response;
import okhttp3.ResponseBody;
import org.eclipse.jgit.transport.URIish;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

/** Resolves commit authors through GitHub's REST API. Lookups run off the UI thread. */
final class GitHubAvatars {
    private static final HttpUrl API = HttpUrl.get("https://api.github.com");
    private static final HttpUrl AVATARS = HttpUrl.get("https://avatars.githubusercontent.com");
    private static final Pattern REPOSITORY_PATH = Pattern.compile("/?([\\w-]+)/([\\w.-]+)/?");
    private static final Pattern SHA = Pattern.compile("[0-9a-f]{40}");
    private static final Pattern NO_REPLY = Pattern.compile(
            "([1-9][0-9]{0,18})\\+[a-z0-9-]+(?:\\[bot\\])?@users\\.noreply\\.github\\.com",
            Pattern.CASE_INSENSITIVE);
    private static final int MAX_PAGE_BYTES = 2 * 1024 * 1024;
    private static final long FOUND_TTL = TimeUnit.HOURS.toMillis(1);
    private static final long MISSING_TTL = TimeUnit.MINUTES.toMillis(2);

    private record CommitKey(HttpUrl repo, String sha) {}
    private record CachedAvatar(String url, long expires) {}
    private record RepositoryAccess(boolean readable, long expires) {}

    private final OkHttpClient client;
    private final LruCache<CommitKey, CachedAvatar> avatars = new LruCache<>(2048);
    private final LruCache<HttpUrl, RepositoryAccess> access = new LruCache<>(64);
    private String sealedToken;
    private NetworkProxy proxy;
    private long limitedUntil, unavailableUntil;

    GitHubAvatars(OkHttpClient client) {
        this.client = client.newBuilder().followRedirects(false)
                .retryOnConnectionFailure(false).callTimeout(8, TimeUnit.SECONDS).build();
    }

    static HttpUrl repository(String url) {
        if (url == null || url.trim().isEmpty()) return null;
        try {
            URIish remote = new URIish(url.trim());
            String host = remote.getHost(), scheme = remote.getScheme();
            int port = remote.getPort();
            boolean github = "github.com".equalsIgnoreCase(host);
            boolean https = "https".equalsIgnoreCase(scheme) && github && (port <= 0 || port == 443);
            boolean ssh = scheme == null || "ssh".equalsIgnoreCase(scheme)
                    || "git+ssh".equalsIgnoreCase(scheme) || "ssh+git".equalsIgnoreCase(scheme);
            boolean githubSsh = ssh && (github && (port <= 0 || port == 22)
                    || "ssh.github.com".equalsIgnoreCase(host) && port == 443);
            if ((!https && !githubSsh) || remote.getPath() == null) return null;
            Matcher path = REPOSITORY_PATH.matcher(remote.getPath());
            if (!path.matches()) return null;
            String owner = path.group(1).toLowerCase(Locale.ROOT);
            String repo = path.group(2).toLowerCase(Locale.ROOT);
            if (repo.endsWith(".git")) repo = repo.substring(0, repo.length() - 4);
            if (repo.isEmpty() || ".".equals(repo) || "..".equals(repo)) return null;
            return API.newBuilder().addPathSegment("repos").addPathSegment(owner)
                    .addPathSegment(repo).addPathSegment("commits").build();
        } catch (URISyntaxException invalid) {
            return null;
        }
    }

    static String noReplyAvatar(String email) {
        Matcher noReply = NO_REPLY.matcher(email);
        return noReply.matches() ? AVATARS.newBuilder().addPathSegment("u").addPathSegment(noReply.group(1))
                .addQueryParameter("s", "204").build().toString() : null;
    }

    // Serial lookups share the results of each page across history rows and the detail screen.
    synchronized String find(HttpUrl repo, String sha, String credential, int pageSize) {
        if (!sameOrigin(repo, API) || !SHA.matcher(sha).matches()) return null;
        if (!Objects.equals(sealedToken, credential)) {
            sealedToken = credential;
            avatars.evictAll();
            access.evictAll();
            limitedUntil = 0;
        }
        NetworkProxy selected = NetworkProxy.current();
        if (!selected.equals(proxy)) {
            proxy = selected;
            unavailableUntil = 0;
        }
        long now = SystemClock.elapsedRealtime();
        CommitKey key = new CommitKey(repo, sha);
        CachedAvatar cached = avatars.get(key);
        if (cached != null && now < cached.expires()) return cached.url();

        RepositoryAccess state = access.get(repo);
        if (state != null && now >= state.expires()) state = null;
        if (now < limitedUntil || now < unavailableUntil || state != null && !state.readable()) return null;

        String token = GitHubToken.open(credential);
        int status = fetch(repo, sha, token, pageSize);
        // GitHub returns the same 404 for an unpublished SHA and an inaccessible repository.
        if (status == 404 && state == null && SystemClock.elapsedRealtime() >= limitedUntil) {
            fetch(repo, null, token, pageSize);
        }
        cached = avatars.get(key);
        now = SystemClock.elapsedRealtime();
        if (cached != null && now < cached.expires()) return cached.url();
        if (status == 200 || status == 404 || status == 422) {
            avatars.put(key, new CachedAvatar(null, now + MISSING_TTL));
        }
        return null;
    }

    private int fetch(HttpUrl repo, String sha, String token, int pageSize) {
        HttpUrl.Builder query = repo.newBuilder().addQueryParameter("per_page", Integer.toString(pageSize));
        if (sha != null) query.addQueryParameter("sha", sha);
        HttpUrl url = query.build();
        OkHttpClient network = proxy.configure(client);
        try {
            for (int redirects = 0; ; redirects++) {
                Request.Builder request = new Request.Builder().url(url)
                        .header("Accept", "application/vnd.github+json")
                        .header("X-GitHub-Api-Version", "2026-03-10")
                        .header("User-Agent", "OpenGitLite");
                if (!token.isEmpty()) request.header("Authorization", "Bearer " + token);
                try (Response response = network.newCall(request.build()).execute()) {
                    if (!response.isRedirect()) return recordPage(repo, sha, response);
                    String location = response.header("Location");
                    HttpUrl next = location == null ? null : url.resolve(location);
                    // Repository renames can redirect within the API. Never forward the token outside it.
                    if (redirects != 0 || !sameOrigin(next, API)) break;
                    url = next;
                }
            }
        } catch (IOException | JSONException invalid) {
            // Avatar lookups are optional; the commit and its Gravatar remain available offline.
        }
        unavailableUntil = SystemClock.elapsedRealtime() + 15_000;
        return 0;
    }

    private int recordPage(HttpUrl repo, String sha, Response response) throws IOException, JSONException {
        long now = SystemClock.elapsedRealtime();
        int status = response.code();
        boolean exhausted = "0".equals(response.header("X-RateLimit-Remaining"));
        if (exhausted || status == 403 || status == 429) {
            long seconds = seconds(response.header("Retry-After"), 0);
            if (seconds == 0) seconds = exhausted
                    ? seconds(response.header("X-RateLimit-Reset"), 0) - System.currentTimeMillis() / 1000 : 60;
            limitedUntil = now + TimeUnit.SECONDS.toMillis(seconds > 0 ? Math.min(seconds, 86_400) : 60);
        } else if (status == 401) {
            limitedUntil = now + MISSING_TTL;
        } else if (status >= 500) {
            unavailableUntil = now + 15_000;
        }
        if (status == 409 || sha == null && status == 404) {
            access.put(repo, new RepositoryAccess(false, now + MISSING_TTL));
        }
        if (status != 200) return status;

        ResponseBody body = response.body();
        if (body == null || body.source().request(MAX_PAGE_BYTES + 1)) throw new IOException("Invalid GitHub page size");
        JSONArray commits = new JSONArray(body.string());
        access.put(repo, new RepositoryAccess(true, now + MISSING_TTL));
        for (int i = 0; i < commits.length(); i++) {
            JSONObject commit = commits.getJSONObject(i);
            String id = commit.optString("sha");
            if (!SHA.matcher(id).matches()) continue;
            JSONObject author = commit.optJSONObject("author");
            HttpUrl url = author == null ? null : HttpUrl.parse(author.optString("avatar_url"));
            String avatar = sameOrigin(url, AVATARS) ? url.newBuilder().setQueryParameter("s", "204").build().toString() : null;
            avatars.put(new CommitKey(repo, id), new CachedAvatar(avatar, now + (avatar == null ? MISSING_TTL : FOUND_TTL)));
        }
        return status;
    }

    private static boolean sameOrigin(HttpUrl url, HttpUrl origin) {
        return url != null && url.isHttps() && url.host().equals(origin.host())
                && url.port() == origin.port() && url.username().isEmpty() && url.password().isEmpty();
    }

    private static long seconds(String value, long fallback) {
        try {
            return Long.parseLong(value);
        } catch (NumberFormatException invalid) {
            return fallback;
        }
    }
}
