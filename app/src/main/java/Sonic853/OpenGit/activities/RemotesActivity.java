package com.Sonic853.OpenGit.activities;

import android.annotation.SuppressLint;
import android.content.Intent;
import android.os.Bundle;
import androidx.appcompat.widget.Toolbar;
import android.util.Log;
import android.view.ActionMode;
import android.view.LayoutInflater;
import android.view.Menu;
import android.view.MenuInflater;
import android.view.MenuItem;
import android.view.View;
import android.widget.AbsListView;
import android.widget.AdapterView;
import android.widget.EditText;
import android.widget.ListAdapter;
import android.widget.ListView;
import android.widget.Toast;
import com.Sonic853.OpenGit.R;
import com.Sonic853.OpenGit.adapters.RemoteAdapter;
import com.Sonic853.OpenGit.data.Project;
import com.Sonic853.OpenGit.database.ProjectsDataSource;
import com.Sonic853.OpenGit.dialogs.AppDialog;
import com.Sonic853.OpenGit.utils.GitUtils;
import com.Sonic853.OpenGit.widgets.FloatingActionButton;
import java.util.ArrayList;
import java.util.List;
import org.eclipse.jgit.lib.Repository;
import org.eclipse.jgit.lib.StoredConfig;
import org.eclipse.jgit.transport.RefSpec;
import org.eclipse.jgit.transport.RemoteConfig;
import org.eclipse.jgit.transport.URIish;

public class RemotesActivity extends UpdatableActivity implements AdapterView.OnItemClickListener, AbsListView.MultiChoiceModeListener {
    private ListView mListRemotes;
    private Project mProject;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_remotes);
        setupFAB();
        Toolbar toolbar = (Toolbar) findViewById(R.id.action_bar);
        setSupportActionBar(toolbar);
        String id = getIntent().getStringExtra("id");
        ProjectsDataSource datasource = new ProjectsDataSource(this);
        datasource.open();
        this.mProject = datasource.getProject(id);
        datasource.close();
        this.mListRemotes = (ListView) findViewById(R.id.list_remotes);
        this.mListRemotes.setChoiceMode(3);
        this.mListRemotes.setMultiChoiceModeListener(this);
        getSupportActionBar().setDisplayHomeAsUpEnabled(true);
    }

    @Override
    protected void onStart() {
        refreshRemotes();
        super.onStart();
    }

    @SuppressLint({"InflateParams"})
    private void setupFAB() {
        FloatingActionButton fab = new FloatingActionButton.Builder(this).withDrawable(getDrawable(R.drawable.ic_action_add)).withMargins(0, 0, 16, 16).create();
        fab.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                LayoutInflater inflater = RemotesActivity.this.getLayoutInflater();
                final View viewCreateRemote = inflater.inflate(R.layout.dialog_create_remote, null);
                new AppDialog(RemotesActivity.this)
                        .title(R.string.title_add_remote)
                        .icon(R.drawable.ic_add)
                        .customView(viewCreateRemote, false)
                        .negativeButton(R.string.button_cancel)
                        .positiveButton(R.string.button_create, () -> {
                            try {
                                Repository repository = GitUtils.getRepository(mProject);
                                StoredConfig config = repository.getConfig();
                                String name = ((EditText) viewCreateRemote.findViewById(R.id.edit_name)).getText().toString().trim().toLowerCase();
                                String url = ((EditText) viewCreateRemote.findViewById(R.id.edit_url)).getText().toString().trim();
                                RemoteConfig remote = new RemoteConfig(config, name);
                                remote.addURI(new URIish(url));
                                remote.addFetchRefSpec(new RefSpec("+refs/heads/*:refs/remotes/" + name + "/*"));
                                remote.update(config);
                                config.save();
                                refreshRemotes();
                            } catch (Exception e) {
                                Toast.makeText(RemotesActivity.this, R.string.error_create_remote, Toast.LENGTH_SHORT).show();
                                Log.e("Pocket Git", "", e);
                            }
                        })
                        .show();
            }
        });
    }

    private void refreshRemotes() {
        try {
            Repository repository = GitUtils.getRepository(this.mProject);
            StoredConfig config = repository.getConfig();
            List<RemoteConfig> remotes = RemoteConfig.getAllRemoteConfigs(config);
            this.mListRemotes.setAdapter((ListAdapter) new RemoteAdapter(this, remotes));
            this.mListRemotes.setOnItemClickListener(this);
        } catch (Exception e) {
            Log.e("Pocket Git", "", e);
            Toast.makeText(this, R.string.error_read_config, Toast.LENGTH_SHORT).show();
            finish();
        }
    }

    @Override
    public boolean onOptionsItemSelected(MenuItem item) {
        if (item.getItemId() == android.R.id.home) {
            finish();
        }
        return super.onOptionsItemSelected(item);
    }

    @Override
    public void onItemClick(AdapterView<?> parent, View view, int position, long id) {
        RemoteConfig remote = (RemoteConfig) this.mListRemotes.getItemAtPosition(position);
        Intent intent = new Intent(this, RemoteActivity.class);
        intent.putExtra("id", Integer.toString(this.mProject.getId()));
        intent.putExtra("remote", remote.getName());
        startActivity(intent);
    }

    @Override
    public boolean onCreateActionMode(ActionMode mode, Menu menu) {
        MenuInflater inflater = mode.getMenuInflater();
        inflater.inflate(R.menu.cab_delete, menu);
        return true;
    }

    @Override
    public boolean onPrepareActionMode(ActionMode mode, Menu menu) {
        return true;
    }

    @Override
    public boolean onActionItemClicked(ActionMode mode, MenuItem item) {
        switch (item.getItemId()) {
            case R.id.action_delete:
                try {
                    Repository repository = GitUtils.getRepository(this.mProject);
                    StoredConfig config = repository.getConfig();
                    List<RemoteConfig> toDelete = new ArrayList<>();
                    for (int i = 0; i < this.mListRemotes.getCheckedItemCount(); i++) {
                        RemoteConfig remote = (RemoteConfig) this.mListRemotes.getItemAtPosition((int) this.mListRemotes.getCheckedItemIds()[i]);
                        toDelete.add(remote);
                    }
                    for (RemoteConfig remote2 : toDelete) {
                        config.unsetSection("remote", remote2.getName());
                    }
                    config.save();
                    mode.finish();
                    refreshRemotes();
                } catch (Exception e) {
                    Toast.makeText(this, R.string.error_delete_remote, Toast.LENGTH_SHORT).show();
                }
                return true;
            default:
                return false;
        }
    }

    @Override
    public void onDestroyActionMode(ActionMode mode) {
    }

    @Override
    public void onItemCheckedStateChanged(ActionMode mode, int position, long id, boolean checked) {
        if (this.mListRemotes.getCheckedItemCount() == 0) {
            mode.finish();
        } else {
            mode.invalidate();
        }
    }
}
