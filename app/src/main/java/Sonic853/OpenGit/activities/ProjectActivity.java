package com.Sonic853.OpenGit.activities;

import android.content.Intent;
import android.os.Bundle;
import android.os.Environment;
import android.preference.PreferenceManager;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.View;
import android.widget.ArrayAdapter;
import android.widget.EditText;
import android.widget.Spinner;
import androidx.appcompat.widget.SwitchCompat;
import com.Sonic853.OpenGit.R;
import com.Sonic853.OpenGit.data.LocalCredential;
import com.Sonic853.OpenGit.data.Project;
import com.Sonic853.OpenGit.data.Project.LfsSettings;
import com.Sonic853.OpenGit.database.ProjectsDataSource;
import java.io.File;
import java.io.IOException;
import java.net.URISyntaxException;
import java.util.ArrayList;
import java.util.List;
import org.eclipse.jgit.lib.Repository;
import org.eclipse.jgit.storage.file.FileRepositoryBuilder;
import org.eclipse.jgit.transport.URIish;

public class ProjectActivity extends CredentialFormActivity {
    public static final int RESULT_SAVE = 1;
    private String projectId;
    private final List<Long> choices = new ArrayList<>();
    private Spinner selector;

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        setContentView(R.layout.activity_project);
        projectId = getIntent().getStringExtra("id");
        Project project = null;
        LocalCredential overrides = new LocalCredential();
        try (ProjectsDataSource db = new ProjectsDataSource(this).open()) {
            if (projectId != null) {
                project = db.getProject(projectId);
                if (project == null) {
                    toast(R.string.project_not_found);
                    finish();
                    return;
                }
                overrides = project.overrides;
            }
            long selection = project == null ? Project.DEFAULT : project.credentialId;
            if (state != null) selection = state.getLong("selection", selection);
            bindForm(overrides, true, state);
            bindSelector(db, selection);
        }
        getSupportActionBar().setSubtitle(project == null ? R.string.button_create : R.string.title_edit);
        setText(R.id.edit_name, project == null ? getIntent().getStringExtra("name") : project.getName());
        setText(R.id.edit_url, project == null ? getIntent().getStringExtra("url") : project.getUrl());
        setText(R.id.edit_local_path, project == null ? getIntent().getStringExtra("local_path") : project.getLocalPath());
        LfsSettings lfs = project == null ? LfsSettings.DEFAULT : project.getLfsSettings();
        ((SwitchCompat) findViewById(R.id.lfs_on_demand)).setChecked(lfs.onDemand());
        setText(R.id.edit_lfs_confirm_mib, Integer.toString(lfs.confirmMiB()));
        bindDirectory();
    }

    private void bindSelector(ProjectsDataSource db, long selection) {
        List<String> names = new ArrayList<>();
        LocalCredential def = db.getCredential(Project.DEFAULT);
        names.add(def == null ? getString(R.string.use_default_credential) : getString(R.string.use_named_default, def.name));
        choices.add(Project.DEFAULT);
        names.add(getString(R.string.individual_credential));
        choices.add(Project.INDIVIDUAL);
        for (LocalCredential c : db.getCredentials()) {
            choices.add(c.id);
            names.add(c.name);
        }
        selector = findViewById(R.id.project_credential);
        selector.setAdapter(new ArrayAdapter<>(this, android.R.layout.simple_spinner_dropdown_item, names));
        selector.setSelection(Math.max(0, choices.indexOf(selection)));
        onSelection(selector, this::showOverrides);
        showOverrides();
    }

    private void showOverrides() {
        boolean custom = selection() == Project.INDIVIDUAL;
        findViewById(R.id.credential_fields).setVisibility(custom ? View.VISIBLE : View.GONE);
    }

    private long selection() { return choices.get(selector.getSelectedItemPosition()); }

    private void bindDirectory() {
        String root = PreferenceManager.getDefaultSharedPreferences(this).getString("pref_default_directory",
                new File(Environment.getExternalStorageDirectory(), "Git").getPath());
        findViewById(R.id.edit_local_path).setOnClickListener(v -> {
            String path = text(R.id.edit_local_path);
            startActivityForResult(new Intent(this, PickerActivity.class).putExtra("request_code", 1)
                    .putExtra("local_path", path.isEmpty() ? root : path), 1);
        });
        ((EditText) findViewById(R.id.edit_name)).addTextChangedListener(new TextWatcher() {
            private boolean automatic;
            @Override public void beforeTextChanged(CharSequence old, int start, int count, int after) {
                String path = text(R.id.edit_local_path);
                automatic = path.isEmpty() || path.equals(new File(root, old.toString().trim()).getAbsolutePath());
            }
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) {}
            @Override public void afterTextChanged(Editable name) {
                if (automatic) setText(R.id.edit_local_path, new File(root, name.toString().trim()).getAbsolutePath());
            }
        });
    }

    @Override
    protected void onActivityResult(int request, int result, Intent data) {
        super.onActivityResult(request, result, data);
        if (request != 1 || result != 1 || data == null) return;
        String path = data.getStringExtra("selected_folder");
        setText(R.id.edit_local_path, path);
        File gitDir = new File(path, ".git");
        if (text(R.id.edit_url).isEmpty() && gitDir.isDirectory()) {
            try (Repository repo = new FileRepositoryBuilder().setGitDir(gitDir).build()) {
                String origin = repo.getConfig().getString("remote", "origin", "url");
                if (origin != null) setText(R.id.edit_url, new URIish(origin).setPass(null).toString());
            } catch (IOException | URISyntaxException ignored) {
                // A local-only repository does not need a clone address.
            }
        }
    }

    @Override
    protected boolean saveForm() {
        if (!required(R.id.edit_name, R.string.error_name_required)
                || !required(R.id.edit_local_path, R.string.error_path_required)) return false;
        String path = text(R.id.edit_local_path).trim();
        if (new File(path).isFile()) {
            toast(R.string.error_path_not_directory);
            return false;
        }
        String url = text(R.id.edit_url).trim();
        if (url.isEmpty() && !new File(path, ".git").exists()) return required(R.id.edit_url, R.string.error_url_required);
        if (!url.isEmpty()) {
            try {
                if (new URIish(url).getPass() != null) {
                    ((EditText) findViewById(R.id.edit_url)).setError(getText(R.string.error_password_in_url));
                    return false;
                }
            } catch (URISyntaxException e) {
                ((EditText) findViewById(R.id.edit_url)).setError(e.getReason());
                return false;
            }
        }
        LocalCredential fields = new LocalCredential();
        if (selection() == Project.INDIVIDUAL) {
            if (!validateForm()) return false;
            fields = formValues();
        }
        EditText threshold = findViewById(R.id.edit_lfs_confirm_mib);
        int confirmMiB;
        try {
            confirmMiB = Integer.parseInt(threshold.getText().toString().trim());
            if (confirmMiB < 0) throw new NumberFormatException();
        } catch (NumberFormatException invalid) {
            threshold.setError(getText(R.string.error_lfs_confirm_mib));
            threshold.requestFocus();
            return false;
        }
        LfsSettings lfs = new LfsSettings(((SwitchCompat) findViewById(R.id.lfs_on_demand)).isChecked(), confirmMiB);
        try (ProjectsDataSource db = new ProjectsDataSource(this).open()) {
            db.saveProject(projectId, text(R.id.edit_name).trim(), url, path, selection(), fields, lfs);
        }
        setResult(RESULT_SAVE);
        return true;
    }

    @Override
    protected void onSaveInstanceState(Bundle out) {
        super.onSaveInstanceState(out);
        if (selector != null) out.putLong("selection", selection());
    }
}
