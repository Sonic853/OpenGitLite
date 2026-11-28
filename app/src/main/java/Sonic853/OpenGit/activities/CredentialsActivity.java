package com.Sonic853.OpenGit.activities;

import android.content.Intent;
import android.os.Bundle;
import android.view.MenuItem;
import android.widget.ArrayAdapter;
import android.widget.ListView;
import androidx.appcompat.widget.Toolbar;
import com.Sonic853.OpenGit.R;
import com.Sonic853.OpenGit.data.LocalCredential;
import com.Sonic853.OpenGit.database.ProjectsDataSource;
import java.util.ArrayList;
import java.util.List;

public class CredentialsActivity extends UpdatableActivity {
    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        setContentView(R.layout.activity_credentials);
        setSupportActionBar((Toolbar) findViewById(R.id.action_bar));
        getSupportActionBar().setDisplayHomeAsUpEnabled(true);
        findViewById(R.id.add_credential).setOnClickListener(v -> startActivity(new Intent(this, CredentialActivity.class)));
    }

    @Override
    protected void onResume() {
        super.onResume();
        try (ProjectsDataSource db = new ProjectsDataSource(this).open()) {
            LocalCredential def = db.getCredential(0);
            List<LocalCredential> credentials = db.getCredentials();
            List<String> names = new ArrayList<>();
            for (LocalCredential c : credentials) {
                names.add(def != null && c.id == def.id ? getString(R.string.marked_default, c.name) : c.name);
            }
            ListView list = findViewById(android.R.id.list);
            list.setEmptyView(findViewById(android.R.id.empty));
            list.setAdapter(new ArrayAdapter<>(this, android.R.layout.simple_list_item_1, names));
            list.setOnItemClickListener((parent, view, position, id) -> startActivity(
                    new Intent(this, CredentialActivity.class).putExtra("id", credentials.get(position).id)));
        }
    }

    @Override
    public boolean onOptionsItemSelected(MenuItem item) {
        if (item.getItemId() != android.R.id.home) return super.onOptionsItemSelected(item);
        finish();
        return true;
    }
}
