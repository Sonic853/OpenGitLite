package com.Sonic853.OpenGit;

import android.app.Instrumentation;
import android.content.Context;
import android.content.Intent;
import android.view.View;
import android.widget.Spinner;
import android.widget.TextView;
import androidx.appcompat.widget.Toolbar;
import androidx.test.platform.app.InstrumentationRegistry;
import androidx.test.platform.view.inspector.WindowInspectorCompat;
import com.Sonic853.OpenGit.activities.ProjectActivity;
import com.Sonic853.OpenGit.data.LocalCredential;
import com.Sonic853.OpenGit.data.LocalCredential.SigningMode;
import com.Sonic853.OpenGit.data.Project;
import com.Sonic853.OpenGit.database.ProjectsDataSource;
import com.Sonic853.OpenGit.utils.GpgKey;
import com.Sonic853.OpenGit.utils.LocalKey;
import java.io.File;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.FutureTask;
import org.junit.Test;
import static org.junit.Assert.*;

public class ProjectSigningFormTest {
    private final Instrumentation instrumentation = InstrumentationRegistry.getInstrumentation();
    private final Context app = instrumentation.getTargetContext();

    @Test
    public void removalNamesTheKeyAndOnlyTakesEffectAfterConfirmAndSave() throws Exception {
        String name = "key-removal-" + UUID.randomUUID();
        LocalCredential keys = new LocalCredential();
        keys.authentication = Project.PRIVATE_KEY;
        keys.privateKey = new LocalKey("login", "a");
        keys.signingKey = new LocalKey("ssh-signing", "b");
        keys.gpgSigningKey = new GpgKey("gpg-signing", "c");
        keys.signingMode = SigningMode.SSH;
        try (ProjectsDataSource db = new ProjectsDataSource(app).open()) {
            long id = db.saveProject(null, name, "https://example.invalid/" + name, new File(app.getCacheDir(), name).getPath(),
                    Project.INDIVIDUAL, keys);
            ProjectActivity form = (ProjectActivity) instrumentation.startActivitySync(new Intent(app, ProjectActivity.class)
                    .putExtra("id", Long.toString(id)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            try {
                removeKey(form, R.id.auth_key, keys.privateKey.name, false);
                removeKey(form, R.id.signing_key, keys.signingKey.name, false);
                instrumentation.runOnMainSync(() -> ((Spinner) form.findViewById(R.id.signing_mode)).setSelection(SigningMode.GPG.ordinal()));
                instrumentation.waitForIdleSync();
                removeKey(form, R.id.gpg_signing_key, keys.gpgSigningKey.name, false);
                removeKey(form, R.id.gpg_signing_key, keys.gpgSigningKey.name, true);
                assertNotNull(db.getProject(Long.toString(id)).overrides.gpgSigningKey);
                onMain(() -> {
                    assertFalse(form.findViewById(R.id.key_verify).isEnabled());
                    Toolbar toolbar = form.findViewById(R.id.action_bar);
                    assertTrue(toolbar.getMenu().performIdentifierAction(R.id.action_save, 0));
                    return null;
                });
                LocalCredential saved = db.getProject(Long.toString(id)).overrides;
                assertNull(saved.gpgSigningKey);
                assertEquals(keys.privateKey.ciphertext, saved.privateKey.ciphertext);
                assertEquals(keys.signingKey.ciphertext, saved.signingKey.ciphertext);
            } finally {
                instrumentation.runOnMainSync(form::finish);
                db.deleteProject((int) id);
            }
        }
    }

    private void removeKey(ProjectActivity form, int field, String name, boolean confirm) throws Exception {
        onMain(() -> {
            View remove = form.findViewById(field).findViewById(R.id.key_remove);
            assertTrue(remove.isShown() && remove.isEnabled());
            assertTrue(remove.performClick());
            return null;
        });
        onMain(() -> {
            for (View root : WindowInspectorCompat.getGlobalWindowViews()) {
                TextView message = root.findViewById(com.afollestad.materialdialogs.R.id.md_text_message);
                if (message == null || !message.isShown()) continue;
                assertEquals(app.getString(R.string.confirm_remove_key, name), message.getText().toString());
                int button = confirm ? com.afollestad.materialdialogs.R.id.md_button_positive
                        : com.afollestad.materialdialogs.R.id.md_button_negative;
                assertTrue(root.findViewById(button).performClick());
                return null;
            }
            throw new AssertionError("Missing private key removal confirmation");
        });
    }

    private void onMain(Callable<Void> action) throws Exception {
        FutureTask<Void> task = new FutureTask<>(action);
        instrumentation.runOnMainSync(task);
        task.get();
        instrumentation.waitForIdleSync();
    }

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
            onMain(() -> {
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
        } finally {
            instrumentation.runOnMainSync(form::finish);
        }
    }
}
