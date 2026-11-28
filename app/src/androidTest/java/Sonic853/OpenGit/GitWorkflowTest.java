package com.Sonic853.OpenGit;

import android.app.Notification;
import android.app.NotificationManager;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.os.SystemClock;
import android.service.notification.StatusBarNotification;
import android.system.Os;
import androidx.core.content.ContextCompat;
import androidx.test.platform.app.InstrumentationRegistry;
import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.TimeUnit;
import org.eclipse.jgit.api.Git;
import org.eclipse.jgit.diff.DiffEntry;
import org.eclipse.jgit.internal.storage.file.LockFile;
import org.eclipse.jgit.lib.FileMode;
import org.eclipse.jgit.lib.NullProgressMonitor;
import org.eclipse.jgit.lib.ObjectId;
import org.eclipse.jgit.lib.Repository;
import org.eclipse.jgit.revwalk.RevCommit;
import org.eclipse.jgit.revwalk.RevWalk;
import org.eclipse.jgit.transport.RefSpec;
import org.eclipse.jgit.treewalk.TreeWalk;
import org.eclipse.jgit.util.FS;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import com.Sonic853.OpenGit.data.GitFile;
import com.Sonic853.OpenGit.data.Project;
import com.Sonic853.OpenGit.activities.UpdatableActivity;
import com.Sonic853.OpenGit.database.ProjectsDataSource;
import com.Sonic853.OpenGit.services.GitPush;
import com.Sonic853.OpenGit.utils.GitUtils;
import com.Sonic853.OpenGit.utils.FileUtils;
import static org.junit.Assert.*;

/** Runs the same transport and working-tree operations as the UI on Android's filesystem. */
public class GitWorkflowTest {
    @Rule public TemporaryFolder temp = new TemporaryFolder(
            InstrumentationRegistry.getInstrumentation().getTargetContext().getCacheDir());

    @Test
    public void cloneFetchPullCommitAndPush() throws Exception {
        exerciseWorkTree(temp.newFolder("checkout"));
    }

    @Test
    public void repeatedlyScanWorkingTree() throws Exception {
        File work = temp.newFolder("many-files");
        try (Git git = Git.init().setDirectory(work).call()) {
            for (int i = 0; i < 512; i++) {
                assertTrue(new File(work, "tracked-" + i).createNewFile());
            }
            git.add().addFilepattern(".").call();
            assertEquals(512, git.status().call().getAdded().size());
            writeCommit(git, "initial");
            for (int i = 0; i < 4; i++) {
                assertTrue(git.status().call().isClean());
            }
        }
    }

    @Test
    public void sharedStorageWorkTree() throws Exception {
        File cache = InstrumentationRegistry.getInstrumentation().getTargetContext().getExternalCacheDir();
        assertNotNull("Emulated shared storage must be mounted", cache);
        TemporaryFolder shared = new TemporaryFolder(cache);
        shared.create();
        try {
            exerciseWorkTree(shared.newFolder("checkout"));
        } finally {
            shared.delete();
        }
    }

    private void exerciseWorkTree(File workDir) throws Exception {
        File seedDir = temp.newFolder("seed");
        File bareDir = temp.newFolder("origin.git");
        String uri = bareDir.toURI().toString();
        Project project = new Project(1, "Test", uri, workDir.getPath(), Project.NONE,
                "", "", "", Project.STATE_UNKNOWN);
        NullProgressMonitor progress = NullProgressMonitor.INSTANCE;

        try (Git seed = Git.init().setDirectory(seedDir).setInitialBranch("main").call();
             Git bare = Git.init().setDirectory(bareDir).setBare(true).setInitialBranch("main").call()) {
            File executable = new File(seedDir, "tool");
            Files.write(executable.toPath(), "test fixture\n".getBytes(StandardCharsets.UTF_8));
            Os.chmod(executable.getPath(), 0755);
            Os.symlink("notes.txt", new File(seedDir, "link").getPath());
            seed.add().addFilepattern("tool").addFilepattern("link").call();
            RevCommit first = writeCommit(seed, "first");
            RefSpec main = new RefSpec("refs/heads/main:refs/heads/main");
            seed.push().setRemote(uri).setRefSpecs(main).call();
            GitUtils.cloneRepository(project, progress);

            try (Repository work = GitUtils.getRepository(project); RevWalk walk = new RevWalk(work)) {
                assertEquals(first, work.resolve("HEAD"));
                assertEquals(FileMode.EXECUTABLE_FILE, work.readDirCache().getEntry("tool").getFileMode());
                if (work.getConfig().getBoolean("core", null, "filemode", true)) {
                    assertTrue(work.getFS().canExecute(new File(workDir, "tool")));
                }
                assertEquals(FileMode.SYMLINK, work.readDirCache().getEntry("link").getFileMode());
                File link = new File(workDir, "link");
                if (work.getConfig().getBoolean("core", null, "symlinks", true)) {
                    assertEquals("notes.txt", Os.readlink(link.getPath()));
                } else {
                    assertEquals("notes.txt", new String(Files.readAllBytes(link.toPath()), StandardCharsets.UTF_8));
                }
                assertTrue(Git.wrap(work).status().call().isClean());
                RevCommit second = writeCommit(seed, "second");
                seed.push().setRemote(uri).setRefSpecs(main).call();
                GitUtils.fetchRepository(project, progress, "origin");
                assertEquals(second, work.resolve("refs/remotes/origin/main"));
                assertEquals(first, work.resolve("HEAD"));
                GitUtils.pullRepository(project, progress, "origin");
                assertEquals(second, work.resolve("HEAD"));

                File file = new File(workDir, "notes.txt");
                assertEquals("second\n", new String(Files.readAllBytes(file.toPath()), StandardCharsets.UTF_8));
                Files.write(file.toPath(), "local\n".getBytes(StandardCharsets.UTF_8));
                Git git = Git.wrap(work);
                assertTrue(git.status().call().getModified().contains("notes.txt"));
                GitUtils.stageFiles(project, Collections.singletonList(new GitFile(file, GitFile.MODIFIED)));
                assertTrue(git.status().call().getChanged().contains("notes.txt"));
                RevCommit local = git.commit().setAuthor("Tester", "test@example.invalid")
                        .setCommitter("Tester", "test@example.invalid").setMessage("local").call();
                List<DiffEntry> changes = GitUtils.getDiffList(work, walk.parseCommit(local), walk);
                assertEquals(1, changes.size());
                assertTrue(GitUtils.getDiffText(work, changes.get(0)).contains("+local"));
                GitUtils.pushRepository(project, progress, "origin", false);
                ObjectId pushed = bare.getRepository().resolve("refs/heads/main");
                assertEquals(local, pushed);
                try (RevWalk remoteWalk = new RevWalk(bare.getRepository())) {
                    RevCommit received = remoteWalk.parseCommit(pushed);
                    assertEquals(second, received.getParent(0));
                    try (TreeWalk entry = TreeWalk.forPath(bare.getRepository(), "notes.txt", received.getTree())) {
                        assertNotNull(entry);
                        assertArrayEquals("local\n".getBytes(StandardCharsets.UTF_8),
                                bare.getRepository().open(entry.getObjectId(0)).getBytes());
                    }
                }
                assertTrue(git.status().call().isClean());
            }
        }
    }

    @Test
    public void contendedAndInterruptedLockPreserveDestination() throws Exception {
        File ref = temp.newFile("ref");
        byte[] before = "old\n".getBytes(StandardCharsets.UTF_8);
        byte[] after = "new\n".getBytes(StandardCharsets.UTF_8);
        Files.write(ref.toPath(), before);
        LockFile first = new LockFile(ref);
        LockFile second = new LockFile(ref);
        try {
            assertTrue(first.lock());
            first.write(after);
            assertFalse(second.lock());
            assertArrayEquals(before, Files.readAllBytes(ref.toPath()));
            assertTrue(new File(ref + ".lock").delete());
            assertFalse(first.commit());
            assertArrayEquals(before, Files.readAllBytes(ref.toPath()));
            assertTrue(second.lock());
            second.write(after);
            assertTrue(second.commit());
            assertArrayEquals(after, Files.readAllBytes(ref.toPath()));
        } finally {
            first.unlock();
            second.unlock();
        }
    }

    @Test
    public void rejectedPushReportsFailureInChinese() throws Exception {
        Context app = InstrumentationRegistry.getInstrumentation().getTargetContext();
        File workDir = temp.newFolder("work");
        File bareDir = temp.newFolder("remote.git");
        String uri = bareDir.toURI().toString();
        try (Git work = Git.init().setDirectory(workDir).setInitialBranch("main").call();
             Git remote = Git.init().setDirectory(bareDir).setBare(true).setInitialBranch("main").call()) {
            writeCommit(work, "first");
            work.branchCreate().setName("behind").call();
            RevCommit tip = writeCommit(work, "second");
            work.push().setRemote(uri).setRefSpecs(new RefSpec("refs/heads/main:refs/heads/main")).call();
            work.getRepository().getConfig().setString("remote", "origin", "url", uri);
            work.getRepository().getConfig().setString("remote", "origin", "push", "refs/heads/behind:refs/heads/main");
            work.getRepository().getConfig().save();

            String name = "测试%1$s-" + temp.getRoot().getName();
            ProjectsDataSource projects = new ProjectsDataSource(app);
            projects.open();
            projects.createProject(name, uri, workDir.getPath(), Project.NONE, "", "", "");
            Project project = projects.getProjectFromURL(uri);
            ArrayBlockingQueue<String> messages = new ArrayBlockingQueue<>(1);
            BroadcastReceiver receiver = new BroadcastReceiver() {
                @Override public void onReceive(Context context, Intent intent) {
                    if (UpdatableActivity.PUSH_COMPLETED.equals(intent.getStringExtra("type"))) {
                        messages.offer(intent.getStringExtra("message"));
                    }
                }
            };
            app.registerReceiver(receiver, new IntentFilter(UpdatableActivity.updateBroadcastAction(app)));
            try {
                Intent push = new Intent(app, GitPush.class).putExtra("id", Integer.toString(project.getId()))
                        .putExtra("remote", "origin");
                ContextCompat.startForegroundService(app, push);
                String failure = "推送“" + name + "”失败";
                assertEquals(failure, messages.poll(45, TimeUnit.SECONDS));
                NotificationManager manager = (NotificationManager) app.getSystemService(Context.NOTIFICATION_SERVICE);
                Notification notice = awaitPushNotification(manager, failure);
                CharSequence text = notice.extras.getCharSequence(Notification.EXTRA_BIG_TEXT);
                assertNotNull(text);
                assertTrue(text.toString().contains(app.getString(R.string.push_non_fast_forward)));
                assertEquals(tip, remote.getRepository().resolve("refs/heads/main"));
                manager.cancel(0);
            } finally {
                app.unregisterReceiver(receiver);
                projects.deleteProject(project.getId());
                projects.close();
            }
        }
    }

    private static Notification awaitPushNotification(NotificationManager manager, String expectedMessage) {
        // On Android 6 the broadcast can arrive before NotificationManager publishes the notification.
        long deadline = SystemClock.elapsedRealtime() + 10_000;
        do {
            for (StatusBarNotification active : manager.getActiveNotifications()) {
                Notification notice = active.getNotification();
                if (active.getId() == 0 && expectedMessage.contentEquals(
                        notice.extras.getString(Notification.EXTRA_TEXT, ""))) {
                    return notice;
                }
            }
            SystemClock.sleep(50);
        } while (SystemClock.elapsedRealtime() < deadline);
        throw new AssertionError("Missing push result notification: " + expectedMessage);
    }

    @Test
    public void stageLinkAndDeleteWorkTreeWithoutFollowingIt() throws Exception {
        File dir = temp.newFolder("repo");
        File outside = temp.newFolder("outside");
        File keep = new File(outside, "keep");
        assertTrue(keep.createNewFile());
        Project project = new Project(1, "Test", "", dir.getPath(), Project.NONE, "", "", "", Project.STATE_UNKNOWN);
        File link = new File(dir, "link");
        try (Git git = Git.init().setDirectory(dir).call()) {
            Os.symlink(outside.getPath(), link.getPath());
            GitFile entry = new GitFile(link, GitFile.UNTRACKED);
            assertFalse(entry.isDirectory());
            GitUtils.stageFiles(project, Collections.singletonList(entry));
            assertEquals(FileMode.SYMLINK, git.getRepository().readDirCache().getEntry("link").getFileMode());
            File dangling = new File(dir, "dangling");
            Os.symlink("missing", dangling.getPath());
            assertTrue(FS.DETECTED.exists(dangling));
            assertEquals("missing", FS.DETECTED.readSymLink(dangling));
        }
        FileUtils.deleteTree(dir);
        assertFalse(dir.exists());
        assertTrue(keep.isFile());
    }

    private RevCommit writeCommit(Git git, String message) throws Exception {
        File file = new File(git.getRepository().getWorkTree(), "notes.txt");
        Files.write(file.toPath(), (message + "\n").getBytes(StandardCharsets.UTF_8));
        git.add().addFilepattern("notes.txt").call();
        return git.commit().setAuthor("Tester", "test@example.invalid")
                .setCommitter("Tester", "test@example.invalid").setMessage(message).call();
    }
}
