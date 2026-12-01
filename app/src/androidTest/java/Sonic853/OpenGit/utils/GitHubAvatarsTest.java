package com.Sonic853.OpenGit.utils;

import android.app.Instrumentation;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.preference.Preference;
import android.preference.PreferenceManager;
import android.text.method.PasswordTransformationMethod;
import android.view.View;
import android.widget.EditText;
import android.widget.ListView;
import androidx.test.platform.app.InstrumentationRegistry;
import androidx.test.platform.view.inspector.WindowInspectorCompat;
import com.Sonic853.OpenGit.R;
import com.Sonic853.OpenGit.activities.PreferencesActivity;
import com.Sonic853.OpenGit.activities.PreferencesFragment;
import java.util.concurrent.Callable;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import okhttp3.HttpUrl;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.mockwebserver.MockResponse;
import okhttp3.mockwebserver.MockWebServer;
import okhttp3.mockwebserver.RecordedRequest;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import static org.junit.Assert.*;

public class GitHubAvatarsTest {
    private static final String FIRST = "1111111111111111111111111111111111111111";
    private static final String SECOND = "2222222222222222222222222222222222222222";
    private static final String THIRD = "3333333333333333333333333333333333333333";
    private static final String IMAGE = "https://avatars.githubusercontent.com/u/123?v=4";
    private static final String TOKEN = "fixture_only_not_a_real_token";
    private static final String API_PATH = "/repos/example/project/commits";
    private static final HttpUrl REPO = HttpUrl.get("https://api.github.com" + API_PATH);
    private final Instrumentation instrumentation = InstrumentationRegistry.getInstrumentation();
    private final Context app = instrumentation.getTargetContext();
    private final SharedPreferences prefs = PreferenceManager.getDefaultSharedPreferences(app);
    private String savedToken;
    private String savedProxy;

    @Before public void isolateSettings() {
        savedToken = prefs.getString(GitHubToken.KEY, null);
        savedProxy = prefs.getString(NetworkProxy.KEY, null);
        prefs.edit().remove(GitHubToken.KEY).apply();
        new NetworkProxy(NetworkProxy.Mode.DIRECT, "", 0).save(app);
    }

    @After public void restoreSettings() {
        prefs.edit().putString(GitHubToken.KEY, savedToken).putString(NetworkProxy.KEY, savedProxy).apply();
    }

    @Test public void recognizesGitHubCloneAddressesAndNumericNoReplyEmails() {
        for (String url : new String[]{"https://github.com/Example/Project", "https://github.com/Example/Project.git/",
                "git@GitHub.com:Example/Project.git", "ssh://git@github.com:22/Example/Project",
                "ssh://git@ssh.github.com:443/Example/Project.git"}) {
            assertEquals(url, REPO, GitHubAvatars.repository(url));
        }
        for (String url : new String[]{null, "", "https://github.com", "https://github.com/Example/Project/issues",
                "https://github.com.example.invalid/Example/Project", "https://github.com@elsewhere.invalid/Example/Project",
                "https://github.com:1234/Example/Project", "ssh://git@github.com/Example/..",
                "/storage/git/github.com/Example/Project"}) {
            assertNull(url, GitHubAvatars.repository(url));
        }
        assertEquals("https://avatars.githubusercontent.com/u/123?s=204",
                GitHubAvatars.noReplyAvatar("123+robot[bot]@users.noreply.github.com"));
        assertNull(GitHubAvatars.noReplyAvatar("123+robot@users.noreply.github.com.example.invalid"));
        assertNull(GitHubAvatars.noReplyAvatar("robot@example.invalid"));
    }

    @Test public void aHistoryPageUsesCommitAuthorsAndSharesItsCacheWithDetails() throws Exception {
        try (MockWebServer server = new MockWebServer()) {
            GitHubAvatars api = api(server);
            server.enqueue(json("[" + commit(FIRST, IMAGE) + "," + commit(SECOND, null) + ","
                    + commit(THIRD, "https://unrelated.invalid/avatar") + "]"));
            assertEquals(IMAGE + "&s=204", api.find(REPO, FIRST, null, 40));
            assertNull(api.find(REPO, SECOND, null, 1));
            assertNull(api.find(REPO, THIRD, null, 1));
            assertEquals(1, server.getRequestCount());
            assertRequest(server, API_PATH, FIRST, "40", null);

            GitHubToken.save(app, " " + TOKEN + "\n");
            String sealed = prefs.getString(GitHubToken.KEY, null);
            assertNotNull(sealed);
            assertFalse(sealed.contains(TOKEN));
            server.enqueue(json("[" + commit(FIRST, IMAGE) + "]"));
            assertEquals(IMAGE + "&s=204", api.find(REPO, FIRST, sealed, 1));
            assertRequest(server, API_PATH, FIRST, "1", "Bearer " + TOKEN);

            GitHubToken.save(app, " ");
            assertNull(GitHubToken.sealed(app));
            server.enqueue(json("[" + commit(FIRST, null) + "]"));
            assertNull(api.find(REPO, FIRST, null, 1));
            assertRequest(server, API_PATH, FIRST, "1", null);
        }
    }

    @Test public void unpushedCommitsCanUseAnExistingPageAndInaccessibleReposAreNotQueriedPerRow() throws Exception {
        try (MockWebServer server = new MockWebServer()) {
            GitHubAvatars api = api(server);
            server.enqueue(new MockResponse().setResponseCode(404));
            server.enqueue(json("[" + commit(SECOND, IMAGE) + "]"));
            assertNull(api.find(REPO, FIRST, null, 40));
            assertRequest(server, API_PATH, FIRST, "40", null);
            assertRequest(server, API_PATH, null, "40", null);
            assertEquals(IMAGE + "&s=204", api.find(REPO, SECOND, null, 1));

            HttpUrl privateRepo = GitHubAvatars.repository("https://github.com/example/private.git");
            server.enqueue(new MockResponse().setResponseCode(404));
            server.enqueue(new MockResponse().setResponseCode(404));
            assertNull(api.find(privateRepo, FIRST, null, 40));
            assertNull(api.find(privateRepo, SECOND, null, 40));
            assertEquals(4, server.getRequestCount());
        }
    }

    @Test public void redirectsStayWithinGitHubAndRateLimitsPauseFurtherLookups() throws Exception {
        try (MockWebServer server = new MockWebServer()) {
            GitHubAvatars api = api(server);
            GitHubToken.save(app, TOKEN);
            String sealed = GitHubToken.sealed(app);
            String redirected = "/repositories/123/commits";
            server.enqueue(new MockResponse().setResponseCode(301)
                    .setHeader("Location", "https://api.github.com" + redirected + "?sha=" + FIRST + "&per_page=1"));
            server.enqueue(json("[" + commit(FIRST, IMAGE) + "]"));
            assertEquals(IMAGE + "&s=204", api.find(REPO, FIRST, sealed, 1));
            assertRequest(server, API_PATH, FIRST, "1", "Bearer " + TOKEN);
            assertRequest(server, redirected, FIRST, "1", "Bearer " + TOKEN);

            server.enqueue(new MockResponse().setResponseCode(302).setHeader("Location", server.url("/other-origin")));
            assertNull(api.find(REPO, SECOND, sealed, 1));
            assertRequest(server, API_PATH, SECOND, "1", "Bearer " + TOKEN);
            assertEquals(3, server.getRequestCount());

            api = api(server);
            server.enqueue(new MockResponse().setResponseCode(429).setHeader("Retry-After", "60"));
            assertNull(api.find(REPO, FIRST, null, 40));
            assertNull(api.find(REPO, SECOND, null, 40));
            assertEquals(4, server.getRequestCount());
        }
    }

    @Test public void settingsMaskSaveAndClearTheToken() throws Exception {
        PreferencesActivity settings = (PreferencesActivity) instrumentation.startActivitySync(new Intent(app,
                PreferencesActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        try {
            Preference row = onMain(() -> {
                PreferencesFragment fragment = (PreferencesFragment) settings.getFragmentManager().findFragmentById(R.id.fragment_preferences);
                return fragment.findPreference(GitHubToken.KEY);
            });
            assertEquals(app.getText(R.string.github_token_anonymous), onMain(row::getSummary));
            openPreference(settings, row);
            saveInput(TOKEN);
            assertEquals(TOKEN, GitHubToken.read(app));
            assertEquals(app.getText(R.string.github_token_saved), onMain(row::getSummary));
            openPreference(settings, row);
            saveInput("");
            assertFalse(prefs.contains(GitHubToken.KEY));
            assertEquals(app.getText(R.string.github_token_anonymous), onMain(row::getSummary));
        } finally {
            instrumentation.runOnMainSync(settings::finish);
        }
    }

    private static GitHubAvatars api(MockWebServer server) {
        return new GitHubAvatars(new OkHttpClient.Builder().addInterceptor(chain -> {
            Request request = chain.request();
            assertEquals("https", request.url().scheme());
            assertEquals("api.github.com", request.url().host());
            HttpUrl fixture = server.url(request.url().encodedPath()).newBuilder()
                    .encodedQuery(request.url().encodedQuery()).build();
            return chain.proceed(request.newBuilder().url(fixture).build());
        }).build());
    }

    private static String commit(String sha, String avatar) {
        String author = avatar == null ? "null" : "{\"avatar_url\":\"" + avatar + "\"}";
        return "{\"sha\":\"" + sha + "\",\"author\":" + author
                + ",\"committer\":{\"avatar_url\":\"https://avatars.githubusercontent.com/u/999\"}}";
    }

    private static MockResponse json(String value) {
        return new MockResponse().setHeader("Content-Type", "application/json").setBody(value);
    }

    private static void assertRequest(MockWebServer server, String path, String sha, String count, String bearer) throws Exception {
        RecordedRequest request = server.takeRequest(5, TimeUnit.SECONDS);
        assertNotNull(request);
        HttpUrl url = request.getRequestUrl();
        assertNotNull(url);
        assertEquals(path, url.encodedPath());
        assertEquals(sha, url.queryParameter("sha"));
        assertEquals(count, url.queryParameter("per_page"));
        assertEquals(bearer, request.getHeader("Authorization"));
    }

    private void openPreference(PreferencesActivity settings, Preference row) throws Exception {
        onMain(() -> {
            ListView list = settings.findViewById(android.R.id.list);
            for (int i = 0; i < list.getCount(); i++) {
                if (list.getItemAtPosition(i) == row) {
                    assertTrue(list.performItemClick(null, i, list.getItemIdAtPosition(i)));
                    return null;
                }
            }
            throw new AssertionError("Missing GitHub token preference");
        });
    }

    private void saveInput(String token) throws Exception {
        onMain(() -> {
            for (View window : WindowInspectorCompat.getGlobalWindowViews()) {
                EditText input = window.findViewById(R.id.text_input);
                if (input == null || !input.isShown()) continue;
                assertTrue(input.getTransformationMethod() instanceof PasswordTransformationMethod);
                assertFalse(input.isSaveEnabled());
                input.setText(token);
                assertTrue(window.findViewById(com.afollestad.materialdialogs.R.id.md_button_positive).performClick());
                return null;
            }
            throw new AssertionError("Missing GitHub token dialog");
        });
    }

    private <T> T onMain(Callable<T> action) throws Exception {
        FutureTask<T> task = new FutureTask<>(action);
        instrumentation.runOnMainSync(task);
        instrumentation.waitForIdleSync();
        return task.get();
    }
}
