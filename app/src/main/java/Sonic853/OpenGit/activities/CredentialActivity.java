package com.Sonic853.OpenGit.activities;

import android.os.Bundle;
import android.content.SharedPreferences;
import android.preference.PreferenceManager;
import android.view.Menu;
import android.view.MenuItem;
import com.Sonic853.OpenGit.R;
import com.Sonic853.OpenGit.data.LocalCredential;
import com.Sonic853.OpenGit.database.ProjectsDataSource;
import com.Sonic853.OpenGit.dialogs.AppDialog;

public class CredentialActivity extends CredentialFormActivity {
    private long id;

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        setContentView(R.layout.activity_credential);
        id = getIntent().getLongExtra("id", 0);
        LocalCredential credential = new LocalCredential();
        if (id != 0) {
            try (ProjectsDataSource db = new ProjectsDataSource(this).open()) { credential = db.getCredential(id); }
            if (credential == null) {
                toast(R.string.credential_changed);
                finish();
                return;
            }
        } else {
            // Offer the old global author as input; only the user can create or select a default credential.
            SharedPreferences prefs = PreferenceManager.getDefaultSharedPreferences(this);
            credential.author = prefs.getString("pref_default_author", "");
            credential.email = prefs.getString("pref_default_email", "");
        }
        setText(R.id.edit_name, credential.name);
        bindForm(credential, false, state);
        setTitle(id == 0 ? R.string.add_local_credential : R.string.edit_local_credential);
    }

    @Override
    protected boolean saveForm() {
        if (!required(R.id.edit_name, R.string.error_credential_name) || !validateForm()) return false;
        LocalCredential credential = formValues();
        credential.id = id;
        credential.name = text(R.id.edit_name).trim();
        try (ProjectsDataSource db = new ProjectsDataSource(this).open()) {
            db.saveCredential(credential);
        }
        if (id == 0) PreferenceManager.getDefaultSharedPreferences(this).edit()
                .remove("pref_default_author").remove("pref_default_email").apply();
        return true;
    }

    @Override
    public boolean onCreateOptionsMenu(Menu menu) {
        super.onCreateOptionsMenu(menu);
        if (id != 0) menu.add(0, R.id.action_delete, 0, R.string.button_delete);
        return true;
    }

    @Override
    public boolean onOptionsItemSelected(MenuItem item) {
        if (item.getItemId() != R.id.action_delete) return super.onOptionsItemSelected(item);
        new AppDialog(this).message(getString(R.string.delete_credential_confirm, text(R.id.edit_name)))
                .negativeButton(R.string.button_cancel).positiveButton(R.string.button_delete, () -> {
                    try (ProjectsDataSource db = new ProjectsDataSource(this).open()) {
                        if (db.deleteCredential(id)) finish();
                        else toast(R.string.credential_in_use);
                    }
                }).show();
        return true;
    }
}
