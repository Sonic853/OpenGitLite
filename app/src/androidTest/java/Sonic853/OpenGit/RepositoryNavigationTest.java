package com.Sonic853.OpenGit;

import android.app.Instrumentation;
import android.content.Context;
import android.content.Intent;
import android.os.SystemClock;
import android.view.KeyEvent;
import android.view.View;
import android.widget.ListView;
import android.widget.TextView;
import androidx.core.view.GravityCompat;
import androidx.drawerlayout.widget.DrawerLayout;
import androidx.test.platform.app.InstrumentationRegistry;
import com.Sonic853.OpenGit.activities.FilesActivity;
import com.Sonic853.OpenGit.activities.MainActivity;
import com.Sonic853.OpenGit.data.GitFile;
import com.Sonic853.OpenGit.data.LocalCredential;
import com.Sonic853.OpenGit.data.Project;
import com.Sonic853.OpenGit.database.ProjectsDataSource;
import java.io.File;
import java.util.concurrent.Callable;
import java.util.concurrent.FutureTask;
import org.eclipse.jgit.api.Git;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import static org.junit.Assert.*;

public class RepositoryNavigationTest {
    private final Instrumentation instrumentation = InstrumentationRegistry.getInstrumentation();
    private final Context app = instrumentation.getTargetContext();
    @Rule public final TemporaryFolder temp = new TemporaryFolder(app.getCacheDir());

    @Test public void backGoesUpOneFolderAndDrawerCanReturnDirectlyToRepositoryList() throws Exception {
        File root = temp.newFolder("work");
        File src = new File(root, "src");
        File nested = new File(src, "nested");
        assertTrue(nested.mkdirs());
        File leaf = new File(nested, "leaf.txt");
        assertTrue(leaf.createNewFile());
        try (Git git = Git.init().setDirectory(root).setInitialBranch("main").call()) {
            git.add().addFilepattern(".").call();
            git.commit().setAuthor("Tester", "tester@example.invalid")
                    .setCommitter("Tester", "tester@example.invalid").setMessage("Initial tree").call();
        }

        try (ProjectsDataSource db = new ProjectsDataSource(app).open()) {
            int id = (int) db.saveProject(null, temp.getRoot().getName(), "", root.getPath(), Project.DEFAULT, new LocalCredential());
            MainActivity repositories = (MainActivity) instrumentation.startActivitySync(
                    new Intent(app, MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            try {
                FilesActivity files = openRepository(repositories, id);
                try {
                    ListView entries = files.findViewById(R.id.list_files);
                    openFolder(entries, src);
                    openFolder(entries, nested);
                    await("Nested file visible", () -> filePosition(entries, leaf) >= 0);

                    DrawerLayout drawer = openDrawer(files);
                    pressBack();
                    await("Back closes the branch drawer", () -> !drawer.isDrawerVisible(GravityCompat.START));
                    assertTrue(main(() -> filePosition(entries, leaf) >= 0));
                    pressBack();
                    await("Back returns to src", () -> filePosition(entries, nested) >= 0);
                    pressBack();
                    await("Back returns to the repository root", () -> filePosition(entries, src) >= 0);
                    assertFalse(main(() -> files.findViewById(R.id.parent_folder).isShown()));
                    pressBack();
                    await("Back at the root returns to the repository list", repositories::hasWindowFocus);
                } finally {
                    instrumentation.runOnMainSync(files::finish);
                }

                FilesActivity reopened = openRepository(repositories, id);
                try {
                    openFolder(reopened.findViewById(R.id.list_files), src);
                    openDrawer(reopened);
                    main(() -> {
                        View panel = reopened.findViewById(R.id.left_drawer);
                        TextView button = panel.findViewById(R.id.return_to_repository_list);
                        assertTrue(button.isShown());
                        assertEquals("返回仓库列表", button.getText().toString());
                        assertEquals(panel.getHeight() - panel.getPaddingBottom(), button.getBottom());
                        assertTrue(button.performClick());
                        return null;
                    });
                    await("Drawer button returns directly to the repository list", repositories::hasWindowFocus);
                } finally {
                    instrumentation.runOnMainSync(reopened::finish);
                }
            } finally {
                instrumentation.runOnMainSync(repositories::finish);
                db.deleteProject(id);
            }
        }
    }

    private FilesActivity openRepository(MainActivity repositories, int id) throws Exception {
        Instrumentation.ActivityMonitor monitor = instrumentation.addMonitor(FilesActivity.class.getName(), null, false);
        try {
            main(() -> {
                ListView list = repositories.findViewById(R.id.list_projects);
                for (int i = 0; i < list.getCount(); i++) {
                    if (((Project) list.getItemAtPosition(i)).getId() == id) {
                        assertTrue(list.performItemClick(null, i, list.getItemIdAtPosition(i)));
                        return null;
                    }
                }
                throw new AssertionError("Repository missing from the list");
            });
            FilesActivity files = (FilesActivity) instrumentation.waitForMonitorWithTimeout(monitor, 10_000);
            assertNotNull("Repository opens from the list", files);
            await("Repository window focused", files::hasWindowFocus);
            return files;
        } finally {
            instrumentation.removeMonitor(monitor);
        }
    }

    private void openFolder(ListView entries, File folder) throws Exception {
        await("Folder available: " + folder.getName(), () -> filePosition(entries, folder) >= 0);
        main(() -> {
            int index = filePosition(entries, folder);
            assertTrue(entries.performItemClick(null, index, entries.getItemIdAtPosition(index)));
            return null;
        });
    }

    private int filePosition(ListView entries, File file) {
        for (int i = 0; i < entries.getCount(); i++) {
            if (file.equals(((GitFile) entries.getItemAtPosition(i)).getFile())) return i;
        }
        return -1;
    }

    private DrawerLayout openDrawer(FilesActivity files) throws Exception {
        DrawerLayout drawer = files.findViewById(R.id.drawer_layout);
        instrumentation.runOnMainSync(() -> drawer.openDrawer(GravityCompat.START, false));
        await("Branch drawer open", () -> drawer.isDrawerOpen(GravityCompat.START));
        return drawer;
    }

    private void pressBack() {
        instrumentation.sendKeyDownUpSync(KeyEvent.KEYCODE_BACK);
    }

    private void await(String message, Callable<Boolean> condition) throws Exception {
        long deadline = SystemClock.uptimeMillis() + 10_000;
        do {
            if (main(condition)) return;
            SystemClock.sleep(25);
        } while (SystemClock.uptimeMillis() < deadline);
        fail(message);
    }

    private <T> T main(Callable<T> action) throws Exception {
        FutureTask<T> task = new FutureTask<>(action);
        instrumentation.runOnMainSync(task);
        return task.get();
    }
}
