package com.Sonic853.OpenGit.utils;

import android.app.AlertDialog;
import android.app.Instrumentation;
import android.content.Context;
import android.content.DialogInterface;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.graphics.drawable.BitmapDrawable;
import android.os.SystemClock;
import android.preference.EditTextPreference;
import android.preference.PreferenceManager;
import android.system.Os;
import android.text.format.Formatter;
import android.view.MenuItem;
import android.view.MotionEvent;
import android.view.View;
import android.widget.CheckBox;
import android.widget.ImageView;
import android.widget.ListView;
import android.widget.TextView;
import androidx.appcompat.widget.ActionBarContextView;
import androidx.appcompat.widget.SearchView;
import androidx.appcompat.widget.Toolbar;
import androidx.test.platform.app.InstrumentationRegistry;
import androidx.test.platform.view.inspector.WindowInspectorCompat;
import com.Sonic853.OpenGit.R;
import com.Sonic853.OpenGit.activities.FilesActivity;
import com.Sonic853.OpenGit.activities.PreferencesActivity;
import com.Sonic853.OpenGit.activities.PreferencesFragment;
import com.Sonic853.OpenGit.data.GitFile;
import com.Sonic853.OpenGit.data.LocalCredential;
import com.Sonic853.OpenGit.data.Project;
import com.Sonic853.OpenGit.database.ProjectsDataSource;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.net.URI;
import java.nio.file.Files;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.concurrent.Callable;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import okhttp3.Credentials;
import okhttp3.mockwebserver.Dispatcher;
import okhttp3.mockwebserver.MockResponse;
import okhttp3.mockwebserver.MockWebServer;
import okhttp3.mockwebserver.RecordedRequest;
import okio.Buffer;
import org.eclipse.jgit.api.Git;
import org.eclipse.jgit.api.errors.TransportException;
import org.eclipse.jgit.lfs.Lfs;
import org.eclipse.jgit.lfs.LfsPointer;
import org.eclipse.jgit.lfs.lib.LongObjectId;
import org.eclipse.jgit.lib.NullProgressMonitor;
import org.eclipse.jgit.lib.ObjectId;
import org.eclipse.jgit.lib.Repository;
import org.eclipse.jgit.transport.RefSpec;
import org.eclipse.jgit.transport.RemoteRefUpdate;
import org.eclipse.jgit.transport.URIish;
import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import static com.afollestad.materialdialogs.R.id.md_button_negative;
import static com.afollestad.materialdialogs.R.id.md_button_positive;
import static java.nio.charset.StandardCharsets.UTF_8;
import static org.junit.Assert.*;

public class GitLfsTest {
    private static final NullProgressMonitor PROGRESS = NullProgressMonitor.INSTANCE;
    private static final String ASSET = "asset.bin";
    private final Instrumentation instrumentation = InstrumentationRegistry.getInstrumentation();
    @Rule public final TemporaryFolder temp = new TemporaryFolder(
            InstrumentationRegistry.getInstrumentation().getTargetContext().getCacheDir());

    @Test public void lfsObjectsSurviveCloneStagePushPullAndCheckout() throws Exception {
        byte[] first = payload(1024 * 1024 + 13, 101);
        byte[] second = payload(2 * 1024 * 1024 + 47, 103);
        try (LfsServer lfs = new LfsServer(); Git origin = newOrigin(lfs, first)) {
            Project sender = checkout("sender", origin);
            Project receiver = checkout("receiver", origin);
            assertNull(GitUtils.cloneRepository(sender, PROGRESS, false));
            assertNull(GitUtils.cloneRepository(receiver, PROGRESS, false));
            assertArrayEquals(first, Files.readAllBytes(file(sender, ASSET).toPath()));
            assertArrayEquals(first, Files.readAllBytes(file(receiver, ASSET).toPath()));

            ObjectId initial;
            try (Repository repository = GitUtils.getRepository(sender)) {
                initial = repository.resolve("HEAD");
                assertTrue(Git.wrap(repository).status().call().isClean());
                assertNull(repository.getConfig().getString("filter", "lfs", "clean"));
            }
            Files.write(file(sender, ASSET).toPath(), second);
            GitUtils.stageFiles(sender, List.of(new GitFile(file(sender, ASSET), GitFile.MODIFIED)));
            try (Repository repository = GitUtils.getRepository(sender)) {
                assertArrayEquals(pointerBytes(pointer(second)), indexed(repository, ASSET));
                assertArrayEquals(second, Files.readAllBytes(new Lfs(repository).getMediaFile(pointer(second).getOid())));
            }
            ObjectId updated = GitUtils.commit(sender, "LFS change");
            lfs.rejectUploads = true;
            try {
                GitUtils.pushRepository(sender, PROGRESS, "origin", false);
                fail("Git references must not move when the LFS server rejects the object");
            } catch (TransportException expected) {
                assertTrue(expected.getMessage(), expected.getMessage().contains("403"));
            }
            assertEquals(initial, origin.getRepository().resolve("HEAD"));
            lfs.rejectUploads = false;
            var pushed = GitUtils.pushRepository(sender, PROGRESS, "origin", false).iterator().next();
            assertEquals("Push result", RemoteRefUpdate.Status.OK, pushed.getRemoteUpdate("refs/heads/main").getStatus());
            assertEquals(updated, origin.getRepository().resolve("HEAD"));
            assertArrayEquals(second, lfs.objects.get(pointer(second).getOid().name()));
            assertEquals(pointer(second).getOid().name(), lfs.lastVerified);

            try (Repository repository = GitUtils.getRepository(receiver)) {
                var config = repository.getConfig();
                config.setString("lfs", null, "url", "");
                config.setString("remote", "origin", "lfsurl", "http://127.0.0.1:1/unused");
                config.setString("remote", "upstream", "url", receiver.getUrl());
                config.setString("remote", "upstream", "fetch", "+refs/heads/*:refs/remotes/upstream/*");
                config.setString("remote", "upstream", "lfsurl", lfs.server.url("/test-lfs").toString());
                config.save();
            }
            assertNull(GitUtils.pullRepository(receiver, PROGRESS, "upstream"));
            assertArrayEquals(second, Files.readAllBytes(file(receiver, ASSET).toPath()));
            try (Repository repository = GitUtils.getRepository(receiver)) {
                Git git = Git.wrap(repository);
                git.checkout().setName(initial.name()).call();
                assertArrayEquals(first, Files.readAllBytes(file(receiver, ASSET).toPath()));
                git.checkout().setName("main").call();
                assertArrayEquals(second, Files.readAllBytes(file(receiver, ASSET).toPath()));
                assertTrue(git.status().call().isClean());
            }
            lfs.assertHealthy();
        }
    }

    @Test public void corruptDownloadKeepsPointersAndRetryPreservesLocalEdits() throws Exception {
        byte[] data = payload(32785, 109);
        LfsPointer pointer = pointer(data);
        try (LfsServer lfs = new LfsServer(); Git origin = newOrigin(lfs, data)) {
            lfs.corruptDownloads = true;
            Project work = checkout("retry", origin);
            String warning = GitUtils.cloneRepository(work, PROGRESS, false);
            assertNotNull("The clone must report the failed LFS download", warning);
            assertTrue(warning, warning.contains("SHA-256"));
            assertArrayEquals(pointerBytes(pointer), Files.readAllBytes(file(work, ASSET).toPath()));
            try (Repository repository = GitUtils.getRepository(work)) {
                assertFalse(Files.exists(new Lfs(repository).getMediaFile(pointer.getOid())));
            }
            GitUtils.stageFiles(work, List.of(new GitFile(file(work, ASSET), GitFile.MODIFIED)));
            try (Repository repository = GitUtils.getRepository(work)) {
                assertArrayEquals(pointerBytes(pointer), indexed(repository, ASSET));
            }
            byte[] edited = "keep the local edit\n".getBytes(UTF_8);
            Files.write(file(work, "editable.bin").toPath(), edited);

            lfs.corruptDownloads = false;
            assertEquals(1, GitUtils.downloadLfsFiles(work, GitUtils.lfsDownloadRemote(work)));
            assertArrayEquals(data, Files.readAllBytes(file(work, ASSET).toPath()));
            assertArrayEquals(edited, Files.readAllBytes(file(work, "editable.bin").toPath()));
            assertEquals(0, GitUtils.downloadLfsFiles(work, "origin"));
            lfs.assertHealthy();
        }
    }

    @Test public void onDemandDefersCloneAndPullAndDownloadsOnlyTheRequestedFile() throws Exception {
        byte[] first = payload(32785, 124);
        byte[] next = payload(16389, 125);
        try (LfsServer lfs = new LfsServer(); Git origin = newOrigin(lfs, first)) {
            Project work = checkout("on-demand", origin, true);
            File asset = file(work, ASSET);
            File other = file(work, "editable.bin");
            assertNull(GitUtils.cloneRepository(work, PROGRESS, false));
            assertArrayEquals(pointerBytes(pointer(first)), Files.readAllBytes(asset.toPath()));
            assertEquals(0, lfs.server.getRequestCount());

            var pending = GitUtils.pendingLfsFile(work, asset);
            assertNotNull(pending);
            assertFalse(pending.cached());
            assertEquals(first.length, pending.size());
            GitUtils.downloadLfsFile(work, pending, "origin");
            assertArrayEquals(first, Files.readAllBytes(asset.toPath()));
            assertArrayEquals(pointerBytes(pointer(first)), Files.readAllBytes(other.toPath()));
            assertEquals(2, lfs.server.getRequestCount());
            var cached = GitUtils.pendingLfsFile(work, other);
            assertTrue(cached.cached());
            GitUtils.downloadLfsFile(work, cached, null);
            assertEquals(2, lfs.server.getRequestCount());

            try (Git seed = Git.cloneRepository().setURI(work.getUrl()).setDirectory(temp.newFolder("next")).call()) {
                lfs.objects.put(pointer(next).getOid().name(), next);
                Files.write(new File(seed.getRepository().getWorkTree(), ASSET).toPath(), pointerBytes(pointer(next)));
                seed.add().addFilepattern(ASSET).call();
                seed.commit().setAuthor("Tester", "tester@example.invalid").setCommitter("Tester", "tester@example.invalid")
                        .setMessage("Next LFS object").call();
                seed.push().call();
            }
            assertNull(GitUtils.pullRepository(work, PROGRESS, "origin"));
            assertArrayEquals(pointerBytes(pointer(next)), Files.readAllBytes(asset.toPath()));
            assertEquals(2, lfs.server.getRequestCount());
            var outdated = GitUtils.pendingLfsFile(work, asset);
            byte[] edit = "edited while a download was pending".getBytes(UTF_8);
            Files.write(asset.toPath(), edit);
            try {
                GitUtils.downloadLfsFile(work, outdated, "origin");
                fail("The confirmation must not apply to a changed working file");
            } catch (IOException expected) {
                assertArrayEquals(edit, Files.readAllBytes(asset.toPath()));
            }
            assertEquals(2, lfs.server.getRequestCount());
            lfs.assertHealthy();
        }
    }

    @Test public void downloadedContentWithPointerStatIsCleanUntilEdited() throws Exception {
        byte[] data = payload(103, 132);
        byte[] pointer = pointerBytes(pointer(data));
        try (LfsServer lfs = new LfsServer(); Git origin = newOrigin(lfs, data)) {
            Project work = checkout("pointer-stat", origin, true);
            assertNull(GitUtils.cloneRepository(work, PROGRESS, false));
            File asset = file(work, ASSET);
            GitUtils.downloadLfsFile(work, GitUtils.pendingLfsFile(work, asset), "origin");
            assertArrayEquals(data, Files.readAllBytes(asset.toPath()));
            try (Repository repository = GitUtils.getRepository(work)) {
                // Reproduce an existing checkout whose index still describes the 128-byte pointer.
                var index = repository.lockDirCache();
                try {
                    var entry = index.getEntry(ASSET);
                    entry.setLength(pointer.length);
                    entry.setLastModified(Instant.EPOCH);
                    index.write();
                    assertTrue(index.commit());
                } finally {
                    index.unlock();
                }
                repository.getConfig().setBoolean("core", null, "filemode", true);
                repository.getConfig().save();
            }
            try (Repository repository = GitUtils.getRepository(work)) {
                Git git = Git.wrap(repository);
                assertEquals(128, repository.readDirCache().getEntry(ASSET).getLength());
                assertTrue("Downloaded content must match the indexed pointer after reopening", git.status().call().isClean());
                assertTrue(asset.setExecutable(true));
                assertEquals(Set.of(ASSET), git.status().call().getModified());
                assertEquals(0, GitUtils.releaseLfsFiles(work, List.of(asset), null).files());
                assertArrayEquals(data, Files.readAllBytes(asset.toPath()));
                assertTrue(asset.setExecutable(false));

                byte[] edited = data.clone();
                edited[0] ^= 1;
                Files.write(asset.toPath(), edited);
                assertEquals(Set.of(ASSET), git.status().call().getModified());
                assertEquals(0, GitUtils.releaseLfsFiles(work, List.of(asset), null).files());
                assertArrayEquals(edited, Files.readAllBytes(asset.toPath()));
                git.add().addFilepattern(ASSET).call();
                assertEquals(Set.of(ASSET), git.status().call().getChanged());
                assertEquals(0, GitUtils.releaseLfsFiles(work, List.of(asset), null).files());
                assertArrayEquals(pointerBytes(pointer(edited)), indexed(repository, ASSET));
            }
        }
    }

    @Test public void releasesSelectedAndAllFilesWithOptionalRemoteVerification() throws Exception {
        byte[] remoteData = payload(32785, 126);
        byte[] localData = payload(32671, 127);
        LfsPointer remotePointer = pointer(remoteData);
        LfsPointer localPointer = pointer(localData);
        try (LfsServer lfs = new LfsServer(); Git origin = newOrigin(lfs, remoteData)) {
            Project work = checkout("release", origin);
            assertNull(GitUtils.cloneRepository(work, PROGRESS, false));
            File asset = file(work, ASSET);
            File edited = file(work, "editable.bin");
            byte[] edit = remoteData.clone();
            edit[0] ^= 1;
            Files.write(edited.toPath(), edit);
            File local = file(work, "nested/local.bin");
            assertTrue(local.getParentFile().mkdir());
            Files.write(local.toPath(), localData);
            GitUtils.stageFiles(work, List.of(new GitFile(local, GitFile.UNTRACKED)));
            ObjectId committed = GitUtils.commit(work, "Local-only LFS object");
            File staged = file(work, "staged.bin");
            Files.write(staged.toPath(), localData);
            GitUtils.stageFiles(work, List.of(new GitFile(staged, GitFile.UNTRACKED)));

            try (Repository repository = GitUtils.getRepository(work)) {
                Lfs objects = new Lfs(repository);
                var localObject = objects.getMediaFile(localPointer.getOid());
                var remoteObject = objects.getMediaFile(remotePointer.getOid());
                // Imported work trees may have the real file and no local cache yet.
                Files.delete(localObject);
                int requests = lfs.server.getRequestCount();
                assertEquals(1, GitUtils.releaseLfsFiles(work, List.of(asset), null).files());
                assertArrayEquals(pointerBytes(remotePointer), Files.readAllBytes(asset.toPath()));
                assertArrayEquals(localData, Files.readAllBytes(local.toPath()));
                assertTrue(Files.exists(remoteObject));

                assertEquals(1, GitUtils.releaseAllLfsFiles(work, null).files());
                assertArrayEquals(pointerBytes(localPointer), Files.readAllBytes(local.toPath()));
                assertArrayEquals(localData, Files.readAllBytes(localObject));
                assertArrayEquals(edit, Files.readAllBytes(edited.toPath()));
                assertArrayEquals(localData, Files.readAllBytes(staged.toPath()));
                assertEquals(requests, lfs.server.getRequestCount());

                lfs.denyObjectDownload = true;
                var unavailable = GitUtils.releaseAllLfsFiles(work, "origin");
                assertEquals(0, unavailable.cleanedObjects());
                assertEquals(2, unavailable.keptObjects());
                assertTrue(Files.exists(remoteObject));
                lfs.denyObjectDownload = false;

                lfs.corruptDownloads = true;
                assertEquals(0, GitUtils.releaseAllLfsFiles(work, "origin").cleanedObjects());
                assertTrue(Files.exists(remoteObject));
                lfs.corruptDownloads = false;

                var cleaned = GitUtils.releaseAllLfsFiles(work, "origin");
                assertEquals(0, cleaned.files());
                assertEquals(1, cleaned.cleanedObjects());
                assertEquals(1, cleaned.keptObjects());
                assertFalse(Files.exists(remoteObject));
                assertTrue(Files.exists(localObject));
                assertEquals(committed, repository.resolve("HEAD"));
                assertArrayEquals(pointerBytes(remotePointer), indexed(repository, ASSET));

                var pending = GitUtils.pendingLfsFile(work, asset);
                assertFalse(pending.cached());
                GitUtils.downloadLfsFile(work, pending, "origin");
                assertArrayEquals(remoteData, Files.readAllBytes(asset.toPath()));

                int beforeOfflineCleanup = lfs.server.getRequestCount();
                var localBucket = localObject.getParent();
                File sharedBucket = new File(temp.getRoot(), "shared-lfs-cache");
                Os.rename(localBucket.toString(), sharedBucket.getPath());
                Os.symlink(sharedBucket.getPath(), localBucket.toString());
                try {
                    var shared = GitUtils.releaseLfsFiles(work, List.of(local), null, true);
                    assertEquals(new GitLfs.ReleaseResult(0, 0, 1), shared);
                    assertArrayEquals(localData, Files.readAllBytes(localObject));
                } finally {
                    Os.remove(localBucket.toString());
                    Os.rename(sharedBucket.getPath(), localBucket.toString());
                }
                var selected = GitUtils.releaseLfsFiles(work, List.of(local), null, true);
                assertEquals(new GitLfs.ReleaseResult(0, 1, 0), selected);
                assertFalse(Files.exists(localObject));
                assertTrue(Files.exists(remoteObject));
                var all = GitUtils.releaseAllLfsFiles(work, null, true);
                assertEquals(new GitLfs.ReleaseResult(1, 1, 0), all);
                assertFalse(Files.exists(remoteObject));
                assertArrayEquals(pointerBytes(remotePointer), Files.readAllBytes(asset.toPath()));
                assertArrayEquals(edit, Files.readAllBytes(edited.toPath()));
                assertArrayEquals(localData, Files.readAllBytes(staged.toPath()));
                assertEquals(beforeOfflineCleanup, lfs.server.getRequestCount());
            }
            lfs.assertHealthy();
        }
    }

    @Test public void fileListShowsLfsStatesThroughDownloadAndRelease() throws Exception {
        byte[] data = payload(32801, 131);
        LfsPointer pointer = pointer(data);
        Context app = instrumentation.getTargetContext();
        SharedPreferences prefs = PreferenceManager.getDefaultSharedPreferences(app);
        String previousThreshold = prefs.getString(LfsDownloadSettings.THRESHOLD_MB, null);
        String cleanupKey = "pref_lfs_release_clean_cache";
        Boolean previousCleanup = (Boolean) prefs.getAll().get(cleanupKey);
        try (LfsServer lfs = new LfsServer(); Git origin = newOrigin(lfs, data);
             ProjectsDataSource db = new ProjectsDataSource(app).open()) {
            prefs.edit().remove(LfsDownloadSettings.THRESHOLD_MB).remove(cleanupKey).apply();
            assertEquals(50, LfsDownloadSettings.getThresholdMb(app));
            editThresholdInSettings(app, "", 50);
            editThresholdInSettings(app, "0", 0);

            Project work = checkout("file-list", origin, true);
            assertNull(GitUtils.cloneRepository(work, PROGRESS, false));
            File asset = file(work, ASSET);
            File alias = file(work, "editable.bin");
            File plainPointer = file(work, "a-pointer.txt");
            File unmatched = file(work, "a-pointer.bin");
            Files.write(plainPointer.toPath(), pointerBytes(pointer));
            Files.write(unmatched.toPath(), pointerBytes(pointer));
            int id = (int) db.saveProject(null, work.getName(), work.getUrl(), work.getLocalPath(),
                    Project.INDIVIDUAL, work.overrides, true);
            IntentFilter viewer = new IntentFilter(Intent.ACTION_VIEW);
            viewer.addDataScheme("file");
            viewer.addDataType("*/*");
            Instrumentation.ActivityMonitor opened = instrumentation.addMonitor(viewer, null, true);
            FilesActivity files = null;
            try {
                assertTrue(db.getProject(Integer.toString(id)).isLfsOnDemand());
                Intent openProject = new Intent(app, FilesActivity.class)
                        .putExtra("id", Integer.toString(id)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                files = (FilesActivity) instrumentation.startActivitySync(openProject);
                awaitFileIcon(files, asset, R.string.lfs_state_download);
                awaitFileIcon(files, plainPointer, 0);
                awaitFileIcon(files, unmatched, R.string.lfs_state_unmatched);
                tapFile(files, asset);
                confirmOpenDialog(app.getString(R.string.lfs_download_open_confirm, ASSET,
                        Formatter.formatFileSize(app, data.length)), false);
                assertEquals(0, lfs.server.getRequestCount());
                assertArrayEquals(pointerBytes(pointer), Files.readAllBytes(asset.toPath()));

                tapFile(files, asset);
                confirmOpenDialog(app.getString(R.string.lfs_download_open_confirm, ASSET,
                        Formatter.formatFileSize(app, data.length)), true);
                await("File opened after the download", () -> opened.getHits() == 1);
                assertArrayEquals(data, Files.readAllBytes(asset.toPath()));
                awaitFileIcon(files, asset, R.string.lfs_state_local);
                awaitFileIcon(files, alias, R.string.lfs_state_cached);

                Toolbar toolbar = files.findViewById(R.id.action_bar);
                ListView list = files.findViewById(R.id.list_files);
                main(() -> {
                    MenuItem searchItem = toolbar.getMenu().findItem(R.id.search_view);
                    assertTrue(searchItem.expandActionView());
                    SearchView search = (SearchView) searchItem.getActionView();
                    search.setQuery(ASSET, false);
                    search.clearFocus();
                    return null;
                });
                await("Search shows only the requested filename", () -> main(() -> list.getCount() == 1));
                awaitFileIcon(files, asset, R.string.lfs_state_local);

                int requestCount = lfs.server.getRequestCount();
                assertTrue(main(() -> ((GitFile) list.getItemAtPosition(0)).hasState(GitFile.COMMITED)));
                openSelectedRelease(list);
                answerRelease(false, CacheChoice.KEEP, md_button_positive);
                awaitFileIcon(files, asset, R.string.lfs_state_cached);
                assertTrue(main(() -> ((GitFile) list.getItemAtPosition(0)).hasState(GitFile.COMMITED)));
                assertEquals(requestCount, lfs.server.getRequestCount());

                assertTrue(main(() -> toolbar.getMenu().performIdentifierAction(R.id.action_release_all_lfs, 0)));
                answerRelease(false, CacheChoice.VERIFY_REMOTE, md_button_positive);
                try (Repository repository = GitUtils.getRepository(work)) {
                    var cached = new Lfs(repository).getMediaFile(pointer.getOid());
                    await("File released and remote-backed cache removed",
                            () -> asset.length() == pointerBytes(pointer).length && !Files.exists(cached));
                }
                awaitFileIcon(files, asset, R.string.lfs_state_download);
                assertEquals(1, (int) main(list::getCount));
                assertArrayEquals(pointerBytes(pointer), Files.readAllBytes(asset.toPath()));

                editThresholdInSettings(app, "1", 1);
                assertFalse(LfsDownloadSettings.needsConfirmation(app, 1024L * 1024));
                assertTrue(LfsDownloadSettings.needsConfirmation(app, 1024L * 1024 + 1));
                tapFile(files, asset);
                await("File opens without confirmation after changing the app threshold", () -> opened.getHits() == 2);
                assertArrayEquals(data, Files.readAllBytes(asset.toPath()));
                awaitFileIcon(files, asset, R.string.lfs_state_local);
                openSelectedRelease(list);
                answerRelease(true, CacheChoice.KEEP, md_button_negative);

                instrumentation.runOnMainSync(files::finish);
                files = (FilesActivity) instrumentation.startActivitySync(openProject);
                awaitFileIcon(files, asset, R.string.lfs_state_local);
                Toolbar reopened = files.findViewById(R.id.action_bar);
                assertTrue(main(() -> reopened.getMenu().performIdentifierAction(R.id.action_release_all_lfs, 0)));
                answerRelease(true, CacheChoice.KEEP, md_button_positive);
                awaitFileIcon(files, asset, R.string.lfs_state_cached);
                assertFalse(prefs.getBoolean(cleanupKey, true));

                try (Repository repository = GitUtils.getRepository(work)) {
                    repository.getConfig().setString("remote", "other", "url", "https://offline.invalid/repo.git");
                    repository.getConfig().save();
                }
                lfs.denyObjectDownload = true;
                int beforeOfflineCleanup = lfs.server.getRequestCount();
                assertTrue(main(() -> reopened.getMenu().performIdentifierAction(R.id.action_release_all_lfs, 0)));
                answerRelease(false, CacheChoice.SKIP_REMOTE_CHECK, md_button_positive);
                awaitFileIcon(files, asset, R.string.lfs_state_download);
                assertEquals(beforeOfflineCleanup, lfs.server.getRequestCount());
                assertTrue(main(() -> reopened.getMenu().performIdentifierAction(R.id.action_release_all_lfs, 0)));
                answerRelease(true, CacheChoice.KEEP, md_button_negative);
                lfs.assertHealthy();
            } finally {
                if (files != null) instrumentation.runOnMainSync(files::finish);
                instrumentation.removeMonitor(opened);
                db.deleteProject(id);
            }
        } finally {
            var restore = prefs.edit().putString(LfsDownloadSettings.THRESHOLD_MB, previousThreshold);
            if (previousCleanup == null) restore.remove(cleanupKey);
            else restore.putBoolean(cleanupKey, previousCleanup);
            restore.apply();
        }
    }

    private void editThresholdInSettings(Context app, String input, int expected) throws Exception {
        PreferencesActivity settings = (PreferencesActivity) instrumentation.startActivitySync(
                new Intent(app, PreferencesActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        try {
            EditTextPreference threshold = main(() -> {
                PreferencesFragment fragment = (PreferencesFragment) settings.getFragmentManager()
                        .findFragmentById(R.id.fragment_preferences);
                EditTextPreference preference = (EditTextPreference) fragment.findPreference(LfsDownloadSettings.THRESHOLD_MB);
                assertEquals("LFS 文件自动下载阈值（MB）", preference.getTitle().toString());
                return preference;
            });
            await("Open the app-wide LFS threshold setting", () -> main(() -> {
                ListView list = settings.findViewById(android.R.id.list);
                for (int i = 0; i < list.getCount(); i++) {
                    if (list.getItemAtPosition(i) == threshold) return list.performItemClick(null, i, list.getItemIdAtPosition(i));
                }
                return false;
            }));
            main(() -> {
                AlertDialog dialog = (AlertDialog) threshold.getDialog();
                assertTrue(dialog.isShowing());
                threshold.getEditText().setText(input);
                assertTrue(dialog.getButton(DialogInterface.BUTTON_POSITIVE).performClick());
                return null;
            });
            instrumentation.waitForIdleSync();
            assertEquals(expected, LfsDownloadSettings.getThresholdMb(app));
            assertEquals(app.getString(R.string.pref_lfs_download_threshold_summary, expected),
                    main(() -> threshold.getSummary().toString()));
        } finally {
            instrumentation.runOnMainSync(settings::finish);
        }
    }

    private void awaitFileIcon(FilesActivity files, File target, int description) throws Exception {
        BitmapDrawable original = main(() -> (BitmapDrawable) files.getDrawable(R.drawable.ic_file));
        await("Original file icon and expected LFS badge for " + target.getName() + " (" + description + ")", () -> main(() -> {
            ListView list = files.findViewById(R.id.list_files);
            for (int i = 0; i < list.getChildCount(); i++) {
                GitFile file = (GitFile) list.getItemAtPosition(list.getFirstVisiblePosition() + i);
                if (file == null || !target.equals(file.getFile())) continue;
                View row = list.getChildAt(i);
                ImageView icon = row.findViewById(R.id.file_icon);
                ImageView badge = row.findViewById(R.id.file_lfs_state);
                return icon.getDrawable() instanceof BitmapDrawable base
                        && base.getBitmap().sameAs(original.getBitmap())
                        && (badge.getDrawable() != null) == (description != 0)
                        && (description == 0 ? icon.getContentDescription() == null
                        : files.getString(description).equals(icon.getContentDescription()));
            }
            return false;
        }));
    }

    private void longPressRow(ListView list) throws Exception {
        int[] point = main(() -> {
            View row = list.getChildAt(0);
            int[] xy = new int[2];
            row.getLocationOnScreen(xy);
            xy[0] += row.getWidth() / 2;
            xy[1] += row.getHeight() / 2;
            return xy;
        });
        long start = SystemClock.uptimeMillis();
        MotionEvent down = MotionEvent.obtain(start, start, MotionEvent.ACTION_DOWN, point[0], point[1], 0);
        instrumentation.sendPointerSync(down);
        down.recycle();
        try {
            await("Long press selects the file", () -> main(list::getCheckedItemCount) == 1);
        } finally {
            MotionEvent up = MotionEvent.obtain(start, SystemClock.uptimeMillis(), MotionEvent.ACTION_UP, point[0], point[1], 0);
            instrumentation.sendPointerSync(up);
            up.recycle();
        }
    }

    @Test public void selectionDownloadsOnlyMatchingPointersAndRestoresCachedFilesOffline() throws Exception {
        byte[] remoteData = payload(103, 133);
        byte[] cachedData = payload(107, 134);
        byte[] remotePointer = pointerBytes(pointer(remoteData));
        Context app = instrumentation.getTargetContext();
        try (LfsServer lfs = new LfsServer(); Git origin = newOrigin(lfs, remoteData);
             ProjectsDataSource db = new ProjectsDataSource(app).open()) {
            Project work = checkout("selected-download", origin, true);
            assertNull(GitUtils.cloneRepository(work, PROGRESS, false));
            File asset = file(work, ASSET);
            File unselected = file(work, "editable.bin");
            File cached = file(work, "cached.bin");
            File unmatched = file(work, "unmatched.bin");
            Files.write(cached.toPath(), cachedData);
            GitUtils.stageFiles(work, List.of(new GitFile(cached, GitFile.UNTRACKED)));
            GitUtils.commit(work, "Local cached LFS object");
            assertEquals(1, GitUtils.releaseLfsFiles(work, List.of(cached), null).files());
            Files.write(unmatched.toPath(), remotePointer);

            int id = (int) db.saveProject(null, work.getName(), work.getUrl(), work.getLocalPath(),
                    Project.INDIVIDUAL, work.overrides, true);
            IntentFilter viewer = new IntentFilter(Intent.ACTION_VIEW);
            viewer.addDataScheme("file");
            viewer.addDataType("*/*");
            Instrumentation.ActivityMonitor opened = instrumentation.addMonitor(viewer, null, true);
            FilesActivity files = null;
            try {
                files = (FilesActivity) instrumentation.startActivitySync(new Intent(app, FilesActivity.class)
                        .putExtra("id", Integer.toString(id)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
                ListView list = files.findViewById(R.id.list_files);
                awaitFileIcon(files, asset, R.string.lfs_state_download);
                awaitFileIcon(files, cached, R.string.lfs_state_cached);
                downloadSelection(list, Set.of(asset, cached, unmatched));
                awaitFileIcon(files, asset, R.string.lfs_state_local);
                awaitFileIcon(files, cached, R.string.lfs_state_local);
                assertArrayEquals(remoteData, Files.readAllBytes(asset.toPath()));
                assertArrayEquals(cachedData, Files.readAllBytes(cached.toPath()));
                assertArrayEquals(remotePointer, Files.readAllBytes(unselected.toPath()));
                assertArrayEquals(remotePointer, Files.readAllBytes(unmatched.toPath()));
                assertEquals(2, lfs.server.getRequestCount());

                // With multiple remotes a network download would require choosing one.
                try (Repository repository = GitUtils.getRepository(work)) {
                    repository.getConfig().setString("remote", "offline", "url", "https://offline.invalid/repo.git");
                    repository.getConfig().save();
                }
                awaitFileIcon(files, unselected, R.string.lfs_state_cached);
                downloadSelection(list, Set.of(unselected));
                awaitFileIcon(files, unselected, R.string.lfs_state_local);
                assertArrayEquals(remoteData, Files.readAllBytes(unselected.toPath()));
                assertEquals(2, lfs.server.getRequestCount());
                assertEquals(0, opened.getHits());
                lfs.assertHealthy();
            } finally {
                if (files != null) instrumentation.runOnMainSync(files::finish);
                instrumentation.removeMonitor(opened);
                db.deleteProject(id);
            }
        }
    }

    private void openSelectedRelease(ListView list) throws Exception {
        longPressRow(list);
        clickSelectionMenuItem(list, R.string.action_release_lfs);
    }

    private void downloadSelection(ListView list, Set<File> selected) throws Exception {
        main(() -> {
            for (int i = 0; i < list.getCount(); i++) {
                GitFile item = (GitFile) list.getItemAtPosition(i);
                if (selected.contains(item.getFile())) list.setItemChecked(i, true);
            }
            assertEquals(selected.size(), list.getCheckedItemCount());
            return null;
        });
        clickSelectionMenuItem(list, R.string.action_download_lfs);
    }

    private void clickSelectionMenuItem(ListView list, int title) throws Exception {
        await("Open the selection overflow menu", () -> main(() -> {
            ActionBarContextView bar = list.getRootView().findViewById(androidx.appcompat.R.id.action_mode_bar);
            return bar != null && bar.isShown() && bar.showOverflowMenu();
        }));
        String label = list.getContext().getString(title);
        await("Click " + label, () -> main(() -> {
            ArrayList<View> matches = new ArrayList<>();
            for (View window : WindowInspectorCompat.getGlobalWindowViews()) {
                if (window != list.getRootView()) window.findViewsWithText(matches, label, View.FIND_VIEWS_WITH_TEXT);
            }
            for (View row : matches) {
                while (row.isShown() && row.getParent() instanceof View parent) {
                    if (parent instanceof ListView popup) {
                        int position = popup.getPositionForView(row);
                        return popup.performItemClick(row, position, popup.getItemIdAtPosition(position));
                    }
                    row = parent;
                }
            }
            return false;
        }));
    }

    private enum CacheChoice { KEEP, VERIFY_REMOTE, SKIP_REMOTE_CHECK }

    private void answerRelease(boolean expectedCleanup, CacheChoice choice, int button) throws Exception {
        await("Release confirmation", () -> main(() -> dialogView(R.id.check_lfs_clean_cache) != null));
        main(() -> {
            CheckBox clean = (CheckBox) dialogView(R.id.check_lfs_clean_cache);
            CheckBox skip = (CheckBox) dialogView(R.id.check_lfs_skip_remote_check);
            assertEquals("同时清理本地对象缓存", clean.getText().toString());
            assertEquals("忽略远程仓库检测", skip.getText().toString());
            assertEquals(expectedCleanup, clean.isChecked());
            assertEquals(expectedCleanup, skip.isEnabled());
            assertFalse(skip.isChecked());
            clean.setChecked(choice != CacheChoice.KEEP);
            assertEquals(clean.isChecked(), skip.isEnabled());
            if (choice == CacheChoice.SKIP_REMOTE_CHECK) {
                skip.performClick();
                assertTrue(skip.isChecked());
            }
            assertTrue(dialogView(button).performClick());
            return null;
        });
    }

    private void tapFile(FilesActivity files, File target) throws Exception {
        await("File available in the focused file list", () -> main(() -> {
            ListView list = files.findViewById(R.id.list_files);
            if (!files.hasWindowFocus() || list.getAdapter() == null) return false;
            for (int i = 0; i < list.getCount(); i++) {
                GitFile file = (GitFile) list.getItemAtPosition(i);
                if (file.getFile().equals(target)) return list.performItemClick(null, i, list.getItemIdAtPosition(i));
            }
            return false;
        }));
    }

    private void confirmOpenDialog(String expectedMessage, boolean download) throws Exception {
        int messageId = com.afollestad.materialdialogs.R.id.md_text_message;
        await("Download confirmation", () -> main(() -> dialogView(messageId) != null));
        main(() -> {
            TextView message = (TextView) dialogView(messageId);
            assertEquals(expectedMessage, message.getText().toString());
            int button = download ? com.afollestad.materialdialogs.R.id.md_button_positive
                    : com.afollestad.materialdialogs.R.id.md_button_negative;
            assertTrue(dialogView(button).performClick());
            return null;
        });
    }

    private static View dialogView(int id) throws Exception {
        for (View root : WindowInspectorCompat.getGlobalWindowViews()) {
            View view = root.findViewById(id);
            if (view != null && view.isShown()) return view;
        }
        return null;
    }

    private static void await(String message, Callable<Boolean> ready) throws Exception {
        long deadline = SystemClock.uptimeMillis() + 10_000;
        do {
            if (ready.call()) return;
            SystemClock.sleep(25);
        } while (SystemClock.uptimeMillis() < deadline);
        fail(message);
    }

    private <T> T main(Callable<T> task) throws Exception {
        FutureTask<T> future = new FutureTask<>(task);
        instrumentation.runOnMainSync(future);
        return future.get();
    }

    @Test public void sendsRepositoryCredentialsToBatchButNotToAnObjectStore() throws Exception {
        byte[] data = payload(259, 113);
        LfsPointer pointer = pointer(data);
        try (MockWebServer storage = new MockWebServer(); LfsServer lfs = new LfsServer();
             Git git = Git.init().setDirectory(temp.newFolder("auth")).call()) {
            storage.start();
            storage.enqueue(new MockResponse().setBody(new Buffer().write(data)));
            lfs.objects.put(pointer.getOid().name(), data);
            lfs.objectStore = storage.url("/signed-object").toString();
            Repository repository = git.getRepository();
            String url = lfs.server.url("/repo.git").toString();
            Project project = new Project(9, "LFS", url, repository.getWorkTree().getPath(),
                    Project.PASSWORD, "tester", "test-token", "", Project.STATE_CLONED);
            var transfer = new LfsTransfer(repository, project, "origin", new URIish(url), NetworkProxy.current());
            assertArrayEquals(data, Files.readAllBytes(transfer.download(pointer).toPath()));

            RecordedRequest batch = lfs.server.takeRequest(5, TimeUnit.SECONDS);
            assertNotNull(batch);
            assertEquals("/repo.git/info/lfs/objects/batch", batch.getPath());
            assertEquals(Credentials.basic("tester", "test-token"), batch.getHeader("Authorization"));
            RecordedRequest object = storage.takeRequest(5, TimeUnit.SECONDS);
            assertNotNull(object);
            assertNull(object.getHeader("Authorization"));
            assertEquals("object-token", object.getHeader("X-Test-Object"));
            lfs.assertHealthy();
        }
    }

    @Test public void routesLfsBatchAndObjectsThroughTheConfiguredProxy() throws Exception {
        byte[] data = payload(5120, 117);
        LfsPointer pointer = pointer(data);
        Context app = instrumentation.getTargetContext();
        SharedPreferences prefs = PreferenceManager.getDefaultSharedPreferences(app);
        String previous = prefs.getString(NetworkProxy.KEY, null);
        try (LfsServer proxy = new LfsServer(); Git origin = newOrigin(proxy, data)) {
            Project work = checkout("lfs-proxy", origin, true);
            new NetworkProxy(NetworkProxy.Mode.HTTP, proxy.server.url("/").host(), proxy.server.getPort()).save(app);
            assertNull(GitUtils.cloneRepository(work, PROGRESS, false));
            try (Repository repository = GitUtils.getRepository(work)) {
                repository.getConfig().setString("lfs", null, "url", "http://lfs-proxy.invalid/test-lfs");
                repository.getConfig().save();
            }
            proxy.objectStore = "http://objects-proxy.invalid/raw/" + pointer.getOid().name();
            File asset = file(work, ASSET);
            try {
                GitUtils.downloadLfsFile(work, GitUtils.pendingLfsFile(work, asset), "origin");
            } finally {
                proxy.assertHealthy();
            }
            assertArrayEquals(data, Files.readAllBytes(asset.toPath()));
            assertTrue(proxy.server.takeRequest(5, TimeUnit.SECONDS).getRequestLine()
                    .startsWith("POST http://lfs-proxy.invalid/test-lfs/objects/batch "));
            assertTrue(proxy.server.takeRequest(5, TimeUnit.SECONDS).getRequestLine()
                    .startsWith("GET " + proxy.objectStore + " "));
        } finally {
            prefs.edit().putString(NetworkProxy.KEY, previous).apply();
        }
    }

    @Test public void formatsGitHubSshAuthorizationPathsAndQuotesOtherPathsAsNeeded() throws Exception {
        for (String url : List.of("git@github.com:owner/repo.git", "ssh://git@github.com/owner/repo.git",
                "ssh://git@ssh.github.com:443/owner/repo.git")) {
            assertEquals("git-lfs-authenticate owner/repo.git download",
                    LfsTransfer.sshAuthenticateCommand(new URIish(url), false));
        }
        assertEquals("git-lfs-authenticate /srv/git/repo.git upload",
                LfsTransfer.sshAuthenticateCommand(new URIish("git@server.invalid:/srv/git/repo.git"), true));
        assertEquals("git-lfs-authenticate '/srv/git/my repo.git' download",
                LfsTransfer.sshAuthenticateCommand(new URIish("ssh://git@server.invalid/srv/git/my%20repo.git"), false));
    }

    @Test public void githubDownloadFallbackUsesTheSameProxyAndNeverAppliesToUpload() throws Exception {
        LfsPointer pointer = pointer(payload(218, 119));
        try (MockWebServer proxy = new MockWebServer();
             Git git = Git.init().setDirectory(temp.newFolder("github-fallback")).call()) {
            proxy.start();
            for (int i = 0; i < 3; i++) {
                proxy.enqueue(new MockResponse().setResponseCode(403).setHeader("Connection", "close"));
            }
            Repository repository = git.getRepository();
            String url = "git@github.com:owner/repo.git";
            Project project = new Project(11, "GitHub LFS", url, repository.getWorkTree().getPath(),
                    Project.NONE, "", "", "", Project.STATE_CLONED);
            NetworkProxy settings = new NetworkProxy(NetworkProxy.Mode.HTTP, proxy.url("/").host(), proxy.getPort());
            var transfer = new LfsTransfer(repository, project, "origin", new URIish(url), settings);

            IOException downloadFailure = assertThrows(IOException.class, () -> transfer.download(pointer));
            assertTrue(downloadFailure.getMessage(), downloadFailure.getMessage().contains("GitHub HTTPS"));
            IOException uploadFailure = assertThrows(IOException.class,
                    () -> transfer.upload(List.of(pointer), "refs/heads/main"));
            assertFalse(uploadFailure.getMessage(), uploadFailure.getMessage().contains("GitHub HTTPS"));
            for (String target : List.of("github.com:22", "github.com:443", "github.com:22")) {
                RecordedRequest request = proxy.takeRequest(5, TimeUnit.SECONDS);
                assertNotNull(request);
                assertTrue(request.getRequestLine(), request.getRequestLine().startsWith("CONNECT " + target + " "));
            }
            assertEquals(3, proxy.getRequestCount());
        }
    }

    private Git newOrigin(LfsServer lfs, byte[] bytes) throws Exception {
        Git origin = Git.init().setBare(true).setInitialBranch("main").setDirectory(temp.newFolder("origin")).call();
        File seedDirectory = temp.newFolder("seed");
        LfsPointer pointer = pointer(bytes);
        lfs.objects.put(pointer.getOid().name(), bytes);
        try (Git seed = Git.init().setInitialBranch("main").setDirectory(seedDirectory).call()) {
            Files.write(new File(seedDirectory, ".gitattributes").toPath(), "*.bin filter=lfs diff=lfs merge=lfs -text\n".getBytes(UTF_8));
            Files.write(new File(seedDirectory, ".lfsconfig").toPath(),
                    ("[lfs]\n\turl = " + lfs.server.url("/test-lfs") + "\n").getBytes(UTF_8));
            Files.write(new File(seedDirectory, ASSET).toPath(), pointerBytes(pointer));
            Files.write(new File(seedDirectory, "editable.bin").toPath(), pointerBytes(pointer));
            seed.add().addFilepattern(".").call();
            seed.commit().setAuthor("Tester", "tester@example.invalid").setCommitter("Tester", "tester@example.invalid")
                    .setMessage("Initial LFS pointer").call();
            seed.push().setRemote(origin.getRepository().getDirectory().toURI().toString())
                    .setRefSpecs(new RefSpec("refs/heads/main:refs/heads/main")).call();
            return origin;
        } catch (Exception e) {
            origin.close();
            throw e;
        }
    }

    private Project checkout(String name, Git origin) throws Exception {
        return checkout(name, origin, false);
    }

    private Project checkout(String name, Git origin, boolean lfsOnDemand) throws Exception {
        LocalCredential fields = new LocalCredential();
        fields.authentication = Project.NONE;
        fields.author = "Tester";
        fields.email = "tester@example.invalid";
        return new Project(1, name, origin.getRepository().getDirectory().toURI().toString(),
                temp.newFolder(name).getPath(), Project.STATE_UNKNOWN, Project.INDIVIDUAL, fields, null, lfsOnDemand);
    }

    private static File file(Project project, String name) { return new File(project.getLocalPath(), name); }

    private static byte[] indexed(Repository repository, String name) throws Exception {
        return repository.open(repository.readDirCache().getEntry(name).getObjectId()).getCachedBytes(1024);
    }

    private static LfsPointer pointer(byte[] bytes) {
        byte[] hash = org.eclipse.jgit.lfs.lib.Constants.newMessageDigest().digest(bytes);
        return new LfsPointer(LongObjectId.fromRaw(hash), bytes.length);
    }

    private static byte[] pointerBytes(LfsPointer pointer) {
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        pointer.encode(output);
        return output.toByteArray();
    }

    private static byte[] payload(int size, int seed) {
        byte[] bytes = new byte[size];
        new Random(seed).nextBytes(bytes);
        return bytes;
    }

    private static final class LfsServer implements AutoCloseable {
        final MockWebServer server = new MockWebServer();
        final Map<String, byte[]> objects = new ConcurrentHashMap<>();
        volatile boolean corruptDownloads;
        volatile boolean denyObjectDownload;
        volatile boolean rejectUploads;
        volatile String lastVerified;
        volatile String objectStore;
        volatile Throwable failure;

        LfsServer() throws Exception {
            server.setDispatcher(new Dispatcher() {
                @Override public MockResponse dispatch(RecordedRequest request) {
                    try {
                        return respond(request);
                    } catch (Exception | AssertionError e) {
                        failure = e;
                        return new MockResponse().setResponseCode(500);
                    }
                }
            });
            server.start();
        }

        private MockResponse respond(RecordedRequest request) throws Exception {
            String target = request.getRequestLine().split(" ", 3)[1];
            String path = URI.create(target).getPath();
            if (path.endsWith("/objects/batch")) {
                assertEquals("POST", request.getMethod());
                JSONObject batch = new JSONObject(request.getBody().readUtf8());
                JSONArray requested = batch.getJSONArray("objects");
                JSONArray reply = new JSONArray();
                for (int i = 0; i < requested.length(); i++) {
                    JSONObject object = requested.getJSONObject(i);
                    String oid = object.getString("oid");
                    JSONObject actions = new JSONObject();
                    if ("download".equals(batch.getString("operation"))) {
                        if (objects.containsKey(oid)) {
                            JSONObject download = new JSONObject().put("href", objectStore != null ? objectStore
                                    : server.url("/raw/" + oid).toString());
                            if (objectStore != null) download.put("header", new JSONObject().put("X-Test-Object", "object-token"));
                            actions.put("download", download);
                            object.put("actions", actions);
                        } else {
                            object.put("error", new JSONObject().put("code", 404));
                        }
                    } else if (rejectUploads) {
                        object.put("error", new JSONObject().put("code", 403));
                    } else if (!objects.containsKey(oid)) {
                        assertEquals("refs/heads/main", batch.getJSONObject("ref").getString("name"));
                        actions.put("upload", new JSONObject().put("href", server.url("/raw/" + oid).toString()));
                        actions.put("verify", new JSONObject().put("href", server.url("/verify/" + oid).toString()));
                        object.put("actions", actions);
                    }
                    reply.put(object);
                }
                return new MockResponse().setHeader("Content-Type", "application/vnd.git-lfs+json")
                        .setBody(new JSONObject().put("objects", reply).toString());
            }
            String oid = path.substring(path.lastIndexOf('/') + 1);
            if ("GET".equals(request.getMethod())) {
                if (denyObjectDownload || !objects.containsKey(oid)) return new MockResponse().setResponseCode(404);
                byte[] bytes = objects.get(oid).clone();
                if (corruptDownloads) bytes[0] ^= 1;
                if ("bytes=0-0".equals(request.getHeader("Range"))) {
                    assertEquals("identity", request.getHeader("Accept-Encoding"));
                    return new MockResponse().setResponseCode(206).setHeader("Content-Range", "bytes 0-0/" + bytes.length)
                            .setBody(new Buffer().writeByte(bytes[0]));
                }
                return new MockResponse().setBody(new Buffer().write(bytes));
            }
            if ("PUT".equals(request.getMethod())) {
                byte[] uploaded = request.getBody().readByteArray();
                assertEquals(uploaded.length, Long.parseLong(request.getHeader("Content-Length")));
                assertEquals(oid, pointer(uploaded).getOid().name());
                objects.put(oid, uploaded);
                return new MockResponse().setResponseCode(200);
            }
            JSONObject verify = new JSONObject(request.getBody().readUtf8());
            assertEquals("application/vnd.git-lfs+json", request.getHeader("Accept"));
            assertEquals(oid, verify.getString("oid"));
            assertEquals(objects.get(oid).length, verify.getLong("size"));
            lastVerified = oid;
            return new MockResponse().setResponseCode(200);
        }

        void assertHealthy() { if (failure != null) throw new AssertionError("LFS fixture failed", failure); }
        @Override public void close() throws Exception { server.close(); }
    }
}
