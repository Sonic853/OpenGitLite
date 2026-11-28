package com.Sonic853.OpenGit.activities;

import android.annotation.SuppressLint;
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
import android.widget.EditText;
import android.widget.ListAdapter;
import android.widget.ListView;
import android.widget.RadioButton;
import android.widget.Toast;
import com.Sonic853.OpenGit.R;
import com.Sonic853.OpenGit.adapters.RefSpecAdapter;
import com.Sonic853.OpenGit.data.Project;
import com.Sonic853.OpenGit.data.TypedRefSpec;
import com.Sonic853.OpenGit.database.ProjectsDataSource;
import com.Sonic853.OpenGit.dialogs.AppDialog;
import com.Sonic853.OpenGit.utils.GitUtils;
import com.Sonic853.OpenGit.widgets.FloatingActionButton;
import java.io.IOException;
import java.net.URISyntaxException;
import java.util.ArrayList;
import java.util.List;
import org.eclipse.jgit.lib.Repository;
import org.eclipse.jgit.lib.StoredConfig;
import org.eclipse.jgit.transport.RefSpec;
import org.eclipse.jgit.transport.RemoteConfig;
import org.eclipse.jgit.transport.URIish;

public class RemoteActivity extends UpdatableActivity implements AbsListView.MultiChoiceModeListener {
    private StoredConfig mConfig;
    private ListView mListRefSpecs;
    private RemoteConfig mRemoteConfig;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_remote);
        Toolbar toolbar = (Toolbar) findViewById(R.id.action_bar);
        setSupportActionBar(toolbar);
        setupFAB();
        String id = getIntent().getStringExtra("id");
        String remote = getIntent().getStringExtra("remote");
        ProjectsDataSource datasource = new ProjectsDataSource(this);
        datasource.open();
        Project project = datasource.getProject(id);
        datasource.close();
        try {
            Repository repository = GitUtils.getRepository(project);
            this.mConfig = repository.getConfig();
            this.mRemoteConfig = new RemoteConfig(this.mConfig, remote);
            getSupportActionBar().setSubtitle(this.mRemoteConfig.getName());
        } catch (IOException | URISyntaxException e) {
            Log.e("Pocket Git", "", e);
            Toast.makeText(this, R.string.error_read_config, Toast.LENGTH_SHORT).show();
            finish();
        }
        this.mListRefSpecs = (ListView) findViewById(R.id.list_refspec);
        this.mListRefSpecs.setChoiceMode(3);
        this.mListRefSpecs.setMultiChoiceModeListener(this);
        refreshRemote();
        getSupportActionBar().setDisplayHomeAsUpEnabled(true);
    }

    private void refreshRemote() {
        ((EditText) findViewById(R.id.edit_url)).setText(this.mRemoteConfig.getURIs().get(0).toASCIIString());
        List<TypedRefSpec> refSpecs = new ArrayList<>();
        for (RefSpec refSpec : this.mRemoteConfig.getFetchRefSpecs()) {
            refSpecs.add(new TypedRefSpec(refSpec, TypedRefSpec.TYPE.FETCH));
        }
        for (RefSpec refSpec2 : this.mRemoteConfig.getPushRefSpecs()) {
            refSpecs.add(new TypedRefSpec(refSpec2, TypedRefSpec.TYPE.PUSH));
        }
        this.mListRefSpecs.setAdapter((ListAdapter) new RefSpecAdapter(this, refSpecs));
    }

    @Override
    public boolean onOptionsItemSelected(MenuItem item) {
        switch (item.getItemId()) {
            case android.R.id.home:
            case R.id.action_cancel:
                cancel();
                break;
            case R.id.action_save:
                try {
                    this.mRemoteConfig.removeURI(this.mRemoteConfig.getURIs().get(0));
                    this.mRemoteConfig.addURI(new URIish(((EditText) findViewById(R.id.edit_url)).getText().toString().trim()));
                    this.mRemoteConfig.update(this.mConfig);
                    this.mConfig.save();
                    finish();
                    break;
                } catch (Exception e) {
                    Toast.makeText(this, R.string.error_save_config, Toast.LENGTH_SHORT).show();
                    break;
                }
        }
        return super.onOptionsItemSelected(item);
    }

    private void cancel() {
        new AppDialog(this)
                .title(R.string.button_close)
                .icon(R.drawable.ic_close)
                .message(R.string.confirm_close_without_saving)
                .negativeButton(R.string.button_cancel)
                .positiveButton(R.string.button_close, this::finish)
                .show();
    }

    @Override
    public boolean onCreateOptionsMenu(Menu menu) {
        MenuInflater inflater = getMenuInflater();
        inflater.inflate(R.menu.save_cancel_actions, menu);
        return super.onCreateOptionsMenu(menu);
    }

    @SuppressLint({"InflateParams"})
    private void setupFAB() {
        FloatingActionButton fab = new FloatingActionButton.Builder(this).withDrawable(getDrawable(R.drawable.ic_action_add)).withMargins(0, 0, 16, 16).create();
        fab.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                LayoutInflater inflater = RemoteActivity.this.getLayoutInflater();
                final View viewCreateRefSpec = inflater.inflate(R.layout.dialog_create_refspec, null);
                new AppDialog(RemoteActivity.this)
                        .title(R.string.title_add_refspec)
                        .icon(R.drawable.ic_add)
                        .customView(viewCreateRefSpec, false)
                        .negativeButton(R.string.button_cancel)
                        .positiveButton(R.string.button_create, () -> {
                            String refspec = ((EditText) viewCreateRefSpec.findViewById(R.id.edit_refspec)).getText().toString().trim();
                            if (refspec.isEmpty()) {
                                return;
                            }
                            boolean fetch = ((RadioButton) viewCreateRefSpec.findViewById(R.id.radio_fetch)).isChecked();
                            if (fetch) {
                                mRemoteConfig.addFetchRefSpec(new RefSpec(refspec));
                            } else {
                                mRemoteConfig.addPushRefSpec(new RefSpec(refspec));
                            }
                            mRemoteConfig.update(mConfig);
                            refreshRemote();
                        })
                        .show();
            }
        });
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
                    List<TypedRefSpec> toDelete = new ArrayList<>();
                    for (int i = 0; i < this.mListRefSpecs.getCheckedItemCount(); i++) {
                        toDelete.add((TypedRefSpec) this.mListRefSpecs.getItemAtPosition((int) this.mListRefSpecs.getCheckedItemIds()[i]));
                    }
                    for (TypedRefSpec refspec : toDelete) {
                        if (refspec.getType() == TypedRefSpec.TYPE.FETCH) {
                            this.mRemoteConfig.removeFetchRefSpec(refspec.getRefSpec());
                        } else {
                            this.mRemoteConfig.removePushRefSpec(refspec.getRefSpec());
                        }
                    }
                    mode.finish();
                    refreshRemote();
                } catch (Exception e) {
                    Toast.makeText(this, R.string.error_delete_refspec, Toast.LENGTH_SHORT).show();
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
        if (this.mListRefSpecs.getCheckedItemCount() == 0) {
            mode.finish();
        } else {
            mode.invalidate();
        }
    }
}
