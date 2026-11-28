package com.Sonic853.OpenGit.activities;

import android.annotation.SuppressLint;
import android.content.Intent;
import android.content.SharedPreferences;
import android.os.Bundle;
import android.os.Environment;
import android.preference.PreferenceManager;
import androidx.appcompat.widget.Toolbar;
import androidx.core.app.ActivityCompat;
import androidx.core.content.ContextCompat;
import android.view.ActionMode;
import android.view.LayoutInflater;
import android.view.Menu;
import android.view.MenuInflater;
import android.view.MenuItem;
import android.view.View;
import android.widget.AbsListView;
import android.widget.AdapterView;
import android.widget.CheckBox;
import android.widget.ListAdapter;
import android.widget.ListView;
import android.widget.Toast;
import com.Sonic853.OpenGit.R;
import com.Sonic853.OpenGit.adapters.ProjectAdapter;
import com.Sonic853.OpenGit.data.Project;
import com.Sonic853.OpenGit.database.ProjectsDataSource;
import com.Sonic853.OpenGit.dialogs.AppDialog;
import com.Sonic853.OpenGit.services.GitClone;
import com.Sonic853.OpenGit.utils.CredentialStorage;
import com.Sonic853.OpenGit.utils.FileUtils;
import com.Sonic853.OpenGit.utils.GitUtils;
import com.Sonic853.OpenGit.widgets.FloatingActionButton;
import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

public class MainActivity extends UpdatableActivity implements ActivityCompat.OnRequestPermissionsResultCallback {
    private static final int PERMISSION_REQUEST_CODE = 1;
    private static final String STATE_SHARE_HANDLED = "share_handled";
    private ListView mProjectList;
    private boolean shareHandled;

    enum TYPE {
        UNKNOWN,
        GITHUB,
        BITBUCKET
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);
        Toolbar toolbar = (Toolbar) findViewById(R.id.action_bar);
        setSupportActionBar(toolbar);
        setupFAB();
        this.mProjectList = (ListView) findViewById(R.id.list_projects);
        this.mProjectList.setChoiceMode(3);
        this.mProjectList.setMultiChoiceModeListener(new AbsListView.MultiChoiceModeListener() {
            @Override
            public void onItemCheckedStateChanged(ActionMode mode, int position, long id, boolean checked) {
                refreshMode(mode);
            }

            public void refreshMode(ActionMode mode) {
                if (MainActivity.this.mProjectList.getCheckedItemCount() == 0) {
                    mode.finish();
                } else {
                    mode.invalidate();
                }
            }

            @Override
            public boolean onActionItemClicked(ActionMode mode, MenuItem item) {
                long[] ids = MainActivity.this.mProjectList.getCheckedItemIds();
                switch (item.getItemId()) {
                    case R.id.action_delete_project:
                        List<Integer> toDelete = new ArrayList<>();
                        ProjectAdapter adapter = (ProjectAdapter) MainActivity.this.mProjectList.getAdapter();
                        for (long id : ids) {
                            toDelete.add(Integer.valueOf(adapter.getItem((int) id).getId()));
                        }
                        MainActivity.this.deleteProjects(toDelete);
                        mode.finish();
                        return true;
                    default:
                        return false;
                    case R.id.action_edit_project:
                        if (ids.length != 1) {
                            return true;
                        }
                        Project project = (Project) MainActivity.this.mProjectList.getItemAtPosition((int) ids[0]);
                        Intent intent = new Intent(MainActivity.this, ProjectActivity.class);
                        intent.putExtra("id", Integer.toString(project.getId()));
                        intent.putExtra("name", project.getName());
                        intent.putExtra("url", project.getUrl());
                        intent.putExtra("local_path", project.getLocalPath());
                        intent.putExtra("authentication", project.getAuthentication());
                        intent.putExtra("username", project.getUsername());
                        intent.putExtra("password", project.getPassword());
                        intent.putExtra("privatekey", project.getPrivateKey());
                        MainActivity.this.startActivityForResult(intent, 2);
                        mode.finish();
                        return true;
                }
            }

            @Override
            public boolean onCreateActionMode(ActionMode mode, Menu menu) {
                MenuInflater inflater = mode.getMenuInflater();
                inflater.inflate(R.menu.cab_project, menu);
                return true;
            }

            @Override
            public void onDestroyActionMode(ActionMode mode) {
            }

            @Override
            public boolean onPrepareActionMode(ActionMode mode, Menu menu) {
                Menu menu2 = menu;
                if (MainActivity.this.mProjectList.getCheckedItemCount() > 1) {
                    menu2.findItem(R.id.action_edit_project).setVisible(false);
                } else {
                    menu2.findItem(R.id.action_edit_project).setVisible(true);
                }
                return true;
            }
        });
        this.mProjectList.setOnItemClickListener(new AdapterView.OnItemClickListener() {
            @Override
            public void onItemClick(AdapterView<?> parent, View view, int position, long id) {
                MainActivity.this.openProject((Project) MainActivity.this.mProjectList.getItemAtPosition(position));
            }
        });
        shareHandled = savedInstanceState != null && savedInstanceState.getBoolean(STATE_SHARE_HANDLED);
        Intent intent = getIntent();
        if (!shareHandled && intent != null && Intent.ACTION_SEND.equals(intent.getAction())) {
            openFromIntent(intent);
        }
        checkPermissions();
    }

    @Override
    protected void onSaveInstanceState(Bundle outState) {
        super.onSaveInstanceState(outState);
        outState.putBoolean(STATE_SHARE_HANDLED, shareHandled);
    }

    private void setupFAB() {
        FloatingActionButton fab = new FloatingActionButton.Builder(this).withDrawable(getDrawable(R.drawable.ic_action_add)).withMargins(0, 0, 16, 16).create();
        fab.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                Intent intent = new Intent(MainActivity.this, ProjectActivity.class);
                MainActivity.this.startActivityForResult(intent, 1);
            }
        });
    }

    private void openProject(Project project) {
        if (project.getState().equals("CLONING")) {
            if (GitClone.isCloning(project.getId())) {
                Toast.makeText(this, R.string.message_already_cloning, Toast.LENGTH_SHORT).show();
                return;
            } else {
                prepareCloneRepository(project);
                return;
            }
        }
        if (!GitUtils.repositoryCloned(project) || project.getState().equals("FAILED")) {
            if (project.getUrl().trim().equals("")) {
                Toast.makeText(this, R.string.error_project_without_url, Toast.LENGTH_SHORT).show();
                return;
            } else {
                prepareCloneRepository(project);
                return;
            }
        }
        Intent intent = new Intent(this, FilesActivity.class);
        intent.putExtra("id", Integer.toString(project.getId()));
        startActivity(intent);
    }

    private void prepareCloneRepository(final Project project) {
        new AppDialog(this)
                .title(R.string.message_clone_repository)
                .icon(R.drawable.ic_action_clone)
                .message(R.string.message_clone_now)
                .negativeButton(R.string.button_cancel)
                .positiveButton(R.string.button_clone, () -> {
                    File path = new File(project.getLocalPath());
                    if (path.exists() && !path.isDirectory()) {
                        Toast.makeText(this, R.string.error_path_not_directory, Toast.LENGTH_SHORT).show();
                        return;
                    }
                    if (!path.exists() || !path.isDirectory() || path.list() == null || path.list().length == 0) {
                        cloneRepository(project);
                    } else {
                        new AppDialog(this)
                                .title(R.string.title_directory_not_empty)
                                .message(R.string.confirm_empty_directory)
                                .negativeButton(R.string.button_cancel)
                                .positiveButton(R.string.button_delete, () -> {
                                    if (deleteAllFilesIn(path)) {
                                        cloneRepository(project);
                                    }
                                })
                                .show();
                    }
                })
                .show();
    }

    private boolean deleteAllFilesIn(File path) {
        try {
            FileUtils.deleteTree(path);
            return true;
        } catch (IOException e) {
            Toast.makeText(this, getString(R.string.error_delete_detail, e.getMessage()), Toast.LENGTH_LONG).show();
            return false;
        }
    }

    private void cloneRepository(final Project project) {
        CredentialStorage.checkCredentials(this, project, new CredentialStorage.CredentialListener() {
            @Override
            public void credentialsSet() {
                Intent intent = new Intent(MainActivity.this, GitClone.class);
                intent.putExtra("id", Integer.toString(project.getId()));
                MainActivity.this.startService(intent);
            }

            @Override
            public void invalidPrivateKey() {
                Toast.makeText(MainActivity.this, R.string.error_key_invalid, Toast.LENGTH_LONG).show();
            }
        });
    }

    private void openFromIntent(Intent intent) {
        String dataString = null;
        if ("android.intent.action.SEND".equals(intent.getAction())) {
            dataString = intent.getStringExtra("android.intent.extra.TEXT");
        }
        if (dataString != null) {
            TYPE type = TYPE.UNKNOWN;
            if (dataString.startsWith("https://github.com/")) {
                dataString = dataString.substring("https://github.com/".length());
                type = TYPE.GITHUB;
            }
            if (dataString.startsWith("https://bitbucket.org/")) {
                dataString = dataString.substring("https://bitbucket.org/".length());
                type = TYPE.BITBUCKET;
            }
            if (type != TYPE.UNKNOWN && dataString.indexOf(47) != -1) {
                String username = dataString.substring(0, dataString.indexOf(47)).trim();
                String project = dataString.substring(dataString.indexOf(47) + 1).trim();
                if (!username.equals("") && !username.contains("/") && !project.equals("")) {
                    if (project.contains("/")) {
                        project = project.substring(0, project.indexOf(47));
                    }
                    final String urlHTTP = type == TYPE.GITHUB ? "https://github.com/" + username + "/" + project + ".git" : "https://bitbucket.org/" + username + "/" + project + ".git";
                    final String urlSSH = type == TYPE.GITHUB ? "git@github.com:" + username + "/" + project + ".git" : "git@bitbucket.org:" + username + "/" + project + ".git";
                    ProjectsDataSource datasource = new ProjectsDataSource(this);
                    datasource.open();
                    Project existing = datasource.getProjectFromURL(urlHTTP);
                    if (existing == null) {
                        existing = datasource.getProjectFromURL(urlSSH);
                    }
                    datasource.close();
                    if (existing == null) {
                        String sdcard = Environment.getExternalStorageDirectory().getAbsolutePath();
                        SharedPreferences prefs = PreferenceManager.getDefaultSharedPreferences(this);
                        String defaultDirectory = prefs.getString("pref_default_directory", sdcard + "/Git");
                        File directory = new File(defaultDirectory, project);
                        final Intent createIntent = new Intent(this, ProjectActivity.class);
                        createIntent.putExtra("name", project);
                        createIntent.putExtra("local_path", directory.getAbsolutePath());
                        new AppDialog(this)
                                .title(R.string.title_select_protocol)
                                .showItems(Arrays.asList("HTTPS", "SSH"), position -> {
                                    shareHandled = true;
                                    if (position == 0) {
                                        createIntent.putExtra("url", urlHTTP);
                                    } else {
                                        createIntent.putExtra("url", urlSSH);
                                        createIntent.putExtra("authentication", 2);
                                    }
                                    startActivityForResult(createIntent, 1);
                                }).setOnCancelListener(dialog -> shareHandled = true);
                        return;
                    }
                    shareHandled = true;
                    openProject(existing);
                }
            }
        }
    }

    @Override
    public boolean onCreateOptionsMenu(Menu menu) {
        MenuInflater inflater = getMenuInflater();
        inflater.inflate(R.menu.git_activity_actions, menu);
        return super.onCreateOptionsMenu(menu);
    }

    @Override
    public boolean onOptionsItemSelected(MenuItem item) {
        if (item.getItemId() == R.id.action_preferences) {
            Intent intent = new Intent(this, PreferencesActivity.class);
            startActivity(intent);
        }
        if (item.getItemId() == R.id.action_help) {
            Intent intent2 = new Intent(this, HelpActivity.class);
            startActivity(intent2);
        }
        return super.onOptionsItemSelected(item);
    }

    @Override
    protected void onStart() {
        super.onStart();
        refreshProjects();
        checkPermissions();
    }

    private void checkPermissions() {
        int canRead = ContextCompat.checkSelfPermission(this, "android.permission.READ_EXTERNAL_STORAGE");
        int canWrite = ContextCompat.checkSelfPermission(this, "android.permission.WRITE_EXTERNAL_STORAGE");
        if (canRead == -1 || canWrite == -1) {
            ActivityCompat.requestPermissions(this, new String[]{"android.permission.READ_EXTERNAL_STORAGE", "android.permission.WRITE_EXTERNAL_STORAGE"}, 1);
        }
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode == 1) {
            if (grantResults.length > 0 && grantResults[0] == 0) {
                showSnackBar(findViewById(R.id.list_projects), getString(R.string.permission_storage_granted), -1);
            } else {
                showSnackBar(findViewById(R.id.list_projects), getString(R.string.permission_storage_denied), -2, getString(R.string.button_retry), new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        MainActivity.this.checkPermissions();
                    }
                });
            }
        }
    }

    private void refreshProjects() {
        ProjectsDataSource datasource = new ProjectsDataSource(this);
        datasource.open();
        ProjectAdapter adapter = new ProjectAdapter(this, datasource.getAllProjects());
        this.mProjectList.setAdapter((ListAdapter) adapter);
        datasource.close();
    }

    @SuppressLint({"InflateParams"})
    private void deleteProjects(final List<Integer> ids) {
        LayoutInflater inflater = getLayoutInflater();
        final View viewDeleteFiles = inflater.inflate(R.layout.dialog_delete_files, null);
        viewDeleteFiles.findViewById(R.id.text_delete_files).setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                ((CheckBox) viewDeleteFiles.findViewById(R.id.check_delete_files)).toggle();
            }
        });
        new AppDialog(this)
                .title(R.string.message_delete_project)
                .icon(R.drawable.ic_delete)
                .customView(viewDeleteFiles, false)
                .negativeButton(R.string.button_cancel)
                .positiveButton(R.string.button_delete, () -> {
                    CheckBox checkDeleteProject = viewDeleteFiles.findViewById(R.id.check_delete_project);
                    CheckBox checkDeleteFiles = viewDeleteFiles.findViewById(R.id.check_delete_files);
                    deleteProjects(ids, checkDeleteFiles.isChecked(), checkDeleteProject.isChecked());
                })
                .show();
    }

    private void deleteProjects(List<Integer> ids, boolean deleteFiles, boolean deleteProject) {
        ProjectsDataSource dataSource = new ProjectsDataSource(this);
        dataSource.open();
        for (Integer id : ids) {
            Project project = dataSource.getProject(Integer.toString(id.intValue()));
            if (deleteFiles && !deleteAllFilesIn(new File(project.getLocalPath()))) {
                continue;
            }
            if (deleteProject) {
                dataSource.deleteProject(id);
            }
        }
        dataSource.close();
        refreshProjects();
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == 1 && resultCode == 1) {
            ProjectsDataSource dataSource = new ProjectsDataSource(this);
            dataSource.open();
            dataSource.createProject(data.getStringExtra("name"), data.getStringExtra("url"), data.getStringExtra("local_path"), data.getIntExtra("authentication", 0), data.getStringExtra("username"), data.getStringExtra("password"), data.getStringExtra("privatekey"));
            dataSource.close();
            refreshProjects();
        }
        if (requestCode == 2 && resultCode == 1) {
            ProjectsDataSource dataSource2 = new ProjectsDataSource(this);
            dataSource2.open();
            dataSource2.updateProject(data.getStringExtra("id"), data.getStringExtra("name"), data.getStringExtra("url"), data.getStringExtra("local_path"), data.getIntExtra("authentication", 0), data.getStringExtra("username"), data.getStringExtra("password"), data.getStringExtra("privatekey"));
            dataSource2.close();
            refreshProjects();
        }
    }

    @Override
    protected void onUpdateData(Intent intent) {
        super.onUpdateData(intent);
        if (intent.getStringExtra("type").equals("CLONE_COMPLETED")) {
            refreshProjects();
        }
    }
}
