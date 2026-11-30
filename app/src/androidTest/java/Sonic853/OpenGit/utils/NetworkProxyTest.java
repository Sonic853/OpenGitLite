package com.Sonic853.OpenGit.utils;

import android.app.Instrumentation;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.preference.Preference;
import android.preference.PreferenceManager;
import android.view.View;
import android.widget.EditText;
import android.widget.ListView;
import android.widget.Spinner;
import androidx.test.platform.app.InstrumentationRegistry;
import androidx.test.platform.view.inspector.WindowInspectorCompat;
import com.Sonic853.OpenGit.R;
import com.Sonic853.OpenGit.activities.PreferencesActivity;
import com.Sonic853.OpenGit.activities.PreferencesFragment;
import com.Sonic853.OpenGit.data.Project;
import com.Sonic853.OpenGit.utils.NetworkProxy.Mode;
import java.io.BufferedReader;
import java.io.DataInputStream;
import java.io.File;
import java.io.IOException;
import java.io.InputStreamReader;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.URI;
import java.nio.file.Files;
import java.util.concurrent.Callable;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import okhttp3.mockwebserver.Dispatcher;
import okhttp3.mockwebserver.MockResponse;
import okhttp3.mockwebserver.MockWebServer;
import okhttp3.mockwebserver.RecordedRequest;
import okio.Buffer;
import org.eclipse.jgit.api.Git;
import org.eclipse.jgit.api.errors.GitAPIException;
import org.eclipse.jgit.lib.NullProgressMonitor;
import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import static java.nio.charset.StandardCharsets.US_ASCII;
import static java.nio.charset.StandardCharsets.UTF_8;
import static org.junit.Assert.*;
import static org.junit.Assume.assumeTrue;

public class NetworkProxyTest {
    private static final String LOOPBACK = "127.0.0.1";
    private static final String REMOTE = "http://repo-proxy.invalid/repo.git";
    private static final NullProgressMonitor PROGRESS = NullProgressMonitor.INSTANCE;
    private final Instrumentation instrumentation = InstrumentationRegistry.getInstrumentation();
    private final Context app = instrumentation.getTargetContext();
    private final SharedPreferences prefs = PreferenceManager.getDefaultSharedPreferences(app);
    private String original;
    @Rule public final TemporaryFolder temp = new TemporaryFolder(app.getCacheDir());

    @Before public void saveOriginalPreference() {
        original = prefs.getString(NetworkProxy.KEY, null);
        prefs.edit().remove(NetworkProxy.KEY).apply();
    }

    @After public void restorePreference() {
        prefs.edit().putString(NetworkProxy.KEY, original).apply();
    }

    @Test public void settingsSavesOnlyValidProxyEndpoints() throws Exception {
        PreferencesActivity settings = (PreferencesActivity) instrumentation.startActivitySync(new Intent(app,
                PreferencesActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        try {
            onMain(() -> {
                var fragment = (PreferencesFragment) settings.getFragmentManager().findFragmentById(R.id.fragment_preferences);
                Preference row = fragment.findPreference(NetworkProxy.KEY);
                assertEquals(app.getString(R.string.proxy_system), row.getSummary().toString());
                ListView list = settings.findViewById(android.R.id.list);
                for (int i = 0; i < list.getCount(); i++) {
                    if (list.getItemAtPosition(i) == row) {
                        assertTrue(list.performItemClick(null, i, list.getItemIdAtPosition(i)));
                        return null;
                    }
                }
                throw new AssertionError("Missing proxy preference");
            });
            onMain(() -> {
                Spinner type = dialogView(R.id.proxy_type);
                assertEquals(Mode.SOCKS5.isAvailable() ? 4 : 3, type.getCount());
                type.setSelection(Mode.HTTP.ordinal());
                return null;
            });
            instrumentation.waitForIdleSync();
            onMain(() -> {
                EditText host = dialogView(R.id.proxy_host);
                EditText port = dialogView(R.id.proxy_port);
                View save = dialogView(com.afollestad.materialdialogs.R.id.md_button_positive);
                host.setText("Proxy.Example");
                port.setText("65536");
                assertFalse(save.isEnabled());
                port.setText("8080");
                assertTrue(save.isEnabled());
                assertTrue(save.performClick());
                return null;
            });
            assertEquals(new NetworkProxy(Mode.HTTP, "proxy.example", 8080), NetworkProxy.current());
        } finally {
            instrumentation.runOnMainSync(settings::finish);
        }
    }

    @Test public void gitUsesHttpProxyForCloneAndForHttpsAndSshTunnels() throws Exception {
        File origin = temp.newFolder("origin");
        ConcurrentLinkedQueue<String> tunnels = new ConcurrentLinkedQueue<>();
        try (Git seed = Git.init().setDirectory(origin).setInitialBranch("main").call();
             MockWebServer proxy = new MockWebServer()) {
            byte[] content = "Via the HTTP proxy\n".getBytes(UTF_8);
            Files.write(new File(origin, "notes.txt").toPath(), content);
            seed.add().addFilepattern(".").call();
            String head = seed.commit().setAuthor("Test", "test@example.invalid").setCommitter("Test", "test@example.invalid")
                    .setMessage("Initial commit").call().name();
            File gitDir = seed.getRepository().getDirectory();
            proxy.setDispatcher(new Dispatcher() {
                @Override public MockResponse dispatch(RecordedRequest request) {
                    if ("CONNECT".equals(request.getMethod())) {
                        tunnels.add(request.getRequestLine());
                        return new MockResponse().setResponseCode(403);
                    }
                    String target = request.getRequestLine().split(" ", 3)[1];
                    String path = URI.create(target).getPath();
                    if ("/repo.git/info/refs".equals(path)) {
                        return new MockResponse().setHeader("Content-Type", "text/plain")
                                .setBody(head + "\trefs/heads/main\n");
                    }
                    if ("/repo.git/HEAD".equals(path)) return new MockResponse().setBody("ref: refs/heads/main\n");
                    if (path.matches("/repo\\.git/objects/[0-9a-f]{2}/[0-9a-f]{38}")) {
                        try {
                            File object = new File(gitDir, path.substring("/repo.git/".length()));
                            return new MockResponse().setBody(new Buffer().write(Files.readAllBytes(object.toPath())));
                        } catch (IOException missing) {
                            return new MockResponse().setResponseCode(404);
                        }
                    }
                    return new MockResponse().setResponseCode(404);
                }
            });
            proxy.start(InetAddress.getByName(LOOPBACK), 0);
            new NetworkProxy(Mode.HTTP, LOOPBACK, proxy.getPort()).save(app);
            Project clone = project("clone", REMOTE);
            GitUtils.cloneRepository(clone, PROGRESS);
            assertArrayEquals(content, Files.readAllBytes(new File(clone.getLocalPath(), "notes.txt").toPath()));
            RecordedRequest first = proxy.takeRequest(5, TimeUnit.SECONDS);
            assertNotNull(first);
            assertTrue(first.getRequestLine().startsWith("GET " + REMOTE + "/info/refs?"));

            assertThrows(GitAPIException.class, () -> GitUtils.cloneRepository(
                    project("https", "https://repo-proxy.invalid/repo.git"), PROGRESS));
            assertThrows(GitAPIException.class, () -> GitUtils.cloneRepository(
                    project("ssh", "ssh://git@ssh-proxy.invalid/repo.git"), PROGRESS));
            assertTrue(tunnels.toString(), tunnels.stream().anyMatch(line -> line.startsWith("CONNECT repo-proxy.invalid:443 ")));
            assertTrue(tunnels.toString(), tunnels.stream().anyMatch(line -> line.startsWith("CONNECT ssh-proxy.invalid:22 ")));
        }
    }

    @Test public void gitOpensAnActualSocks5Tunnel() throws Exception {
        assumeTrue(Mode.SOCKS5.isAvailable());
        try (ServerSocket server = new ServerSocket(0, 1, InetAddress.getByName(LOOPBACK))) {
            server.setSoTimeout(10_000);
            FutureTask<String> received = new FutureTask<>(() -> receiveSocksRequest(server));
            Thread listener = new Thread(received, "test SOCKS5 server");
            listener.setDaemon(true);
            listener.start();
            new NetworkProxy(Mode.SOCKS5, LOOPBACK, server.getLocalPort()).save(app);
            // Older Android URLConnection resolves the Git host locally before dialing SOCKS.
            assertThrows(GitAPIException.class, () -> GitUtils.cloneRepository(
                    project("socks", "http://127.0.0.1:31927/repo.git"), PROGRESS));
            assertTrue(received.get(10, TimeUnit.SECONDS).startsWith("GET /repo.git/info/refs?"));
        }
    }

    private static String receiveSocksRequest(ServerSocket server) throws IOException {
        try (Socket client = server.accept()) {
            client.setSoTimeout(10_000);
            server.close();
            DataInputStream input = new DataInputStream(client.getInputStream());
            var output = client.getOutputStream();
            assertEquals(5, input.readUnsignedByte());
            int methods = input.readUnsignedByte();
            boolean anonymous = false;
            for (int i = 0; i < methods; i++) anonymous |= input.readUnsignedByte() == 0;
            assertTrue(anonymous);
            output.write(new byte[]{5, 0});
            output.flush();
            assertEquals(0x050100, (input.readUnsignedByte() << 16) | input.readUnsignedShort());
            int addressType = input.readUnsignedByte();
            if (addressType == 3) {
                byte[] name = new byte[input.readUnsignedByte()];
                input.readFully(name);
                assertEquals(LOOPBACK, new String(name, US_ASCII));
            } else {
                assertEquals(1, addressType);
                assertEquals(0x7f000001, input.readInt());
            }
            assertEquals(31927, input.readUnsignedShort());
            output.write(new byte[]{5, 0, 0, 1, 127, 0, 0, 1, 0, 0});
            output.flush();
            BufferedReader text = new BufferedReader(new InputStreamReader(input, US_ASCII));
            String request = text.readLine();
            for (String line; (line = text.readLine()) != null && !line.isEmpty(); ) {
                // Consume the request headers before responding.
            }
            output.write("HTTP/1.1 404 Not Found\r\nContent-Length: 0\r\nConnection: close\r\n\r\n".getBytes(US_ASCII));
            output.flush();
            return request;
        }
    }

    private Project project(String name, String url) throws IOException {
        return new Project(1, name, url, temp.newFolder(name).getPath(), Project.NONE, "", "", "", Project.STATE_UNKNOWN);
    }

    private static <T extends View> T dialogView(int id) throws Exception {
        for (View root : WindowInspectorCompat.getGlobalWindowViews()) {
            T view = root.findViewById(id);
            if (view != null && view.isShown()) return view;
        }
        throw new AssertionError("Missing dialog view: " + id);
    }

    private <T> T onMain(Callable<T> action) throws Exception {
        FutureTask<T> task = new FutureTask<>(action);
        instrumentation.runOnMainSync(task);
        return task.get();
    }
}
