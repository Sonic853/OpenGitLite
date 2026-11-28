package com.Sonic853.OpenGit;

import android.app.Instrumentation;
import android.content.Context;
import android.content.Intent;
import android.widget.Spinner;
import androidx.appcompat.widget.Toolbar;
import androidx.test.platform.app.InstrumentationRegistry;
import com.Sonic853.OpenGit.activities.ProjectActivity;
import com.Sonic853.OpenGit.data.LocalCredential.SigningMode;
import com.Sonic853.OpenGit.data.Project;
import com.Sonic853.OpenGit.database.ProjectsDataSource;
import java.io.File;
import java.util.UUID;
import java.util.concurrent.FutureTask;
import org.junit.Test;
import static org.junit.Assert.*;

public class ProjectSigningFormTest {
    private final Instrumentation instrumentation = InstrumentationRegistry.getInstrumentation();
    private final Context app = instrumentation.getTargetContext();

    @Test
    public void addAndEditProjectChooseSigningModeDirectly() throws Exception {
        String name = "signing-form-" + UUID.randomUUID();
        String url = "https://example.invalid/" + name;
        try (ProjectsDataSource db = new ProjectsDataSource(app).open()) {
            try {
                saveSigningChoice(new Intent(app, ProjectActivity.class).putExtra("name", name).putExtra("url", url)
                        .putExtra("local_path", new File(app.getCacheDir(), name).getPath()), SigningMode.NONE, SigningMode.GPG);
                Project added = db.getProjectFromURL(url);
                assertNotNull(added);
                assertEquals(Project.INDIVIDUAL, added.credentialId);
                assertEquals(SigningMode.GPG, added.getSigningMode());

                Intent edit = new Intent(app, ProjectActivity.class).putExtra("id", Integer.toString(added.getId()));
                saveSigningChoice(edit, SigningMode.GPG, SigningMode.INHERIT);
                saveSigningChoice(edit, SigningMode.INHERIT, SigningMode.SSH);
                saveSigningChoice(edit, SigningMode.SSH, SigningMode.NONE);
                assertEquals(SigningMode.NONE, db.getProjectFromURL(url).getSigningMode());
            } finally {
                Project added = db.getProjectFromURL(url);
                if (added != null) db.deleteProject(added.getId());
            }
        }
    }

    private void saveSigningChoice(Intent intent, SigningMode before, SigningMode after) throws Exception {
        ProjectActivity form = (ProjectActivity) instrumentation.startActivitySync(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        try {
            if (!intent.hasExtra("id")) {
                instrumentation.runOnMainSync(() -> ((Spinner) form.findViewById(R.id.project_credential)).setSelection(1));
            }
            instrumentation.waitForIdleSync();
            FutureTask<Void> edit = new FutureTask<>(() -> {
                Spinner mode = form.findViewById(R.id.signing_mode);
                assertTrue(mode.isShown());
                String[] labels = {"继承默认凭证", "无", "SSH 提交签名", "GPG 提交签名"};
                assertEquals(labels.length, mode.getCount());
                assertEquals(labels[before.ordinal()], mode.getSelectedItem());
                assertEquals(before == SigningMode.SSH, form.findViewById(R.id.signing_key).isShown());
                assertEquals(before == SigningMode.GPG, form.findViewById(R.id.gpg_signing_key).isShown());
                mode.setSelection(after.ordinal());
                Toolbar toolbar = form.findViewById(R.id.action_bar);
                assertTrue(toolbar.getMenu().performIdentifierAction(R.id.action_save, 0));
                assertTrue(form.isFinishing());
                return null;
            });
            instrumentation.runOnMainSync(edit);
            edit.get();
        } finally {
            instrumentation.runOnMainSync(form::finish);
        }
    }
}
