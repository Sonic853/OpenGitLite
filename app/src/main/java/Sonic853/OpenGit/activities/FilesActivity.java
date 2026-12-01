package com.Sonic853.OpenGit.activities;

import android.annotation.SuppressLint;
import android.app.SearchManager;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.res.Configuration;
import android.net.Uri;
import android.os.AsyncTask;
import android.os.Bundle;
import android.preference.PreferenceManager;
import android.text.Editable;
import android.text.TextWatcher;
import android.text.format.Formatter;
import android.util.Log;
import android.view.ActionMode;
import android.view.LayoutInflater;
import android.view.Menu;
import android.view.MenuInflater;
import android.view.MenuItem;
import android.view.View;
import android.view.animation.AnimationUtils;
import android.view.animation.RotateAnimation;
import android.webkit.MimeTypeMap;
import android.widget.AbsListView;
import android.widget.AdapterView;
import android.widget.ArrayAdapter;
import android.widget.CheckBox;
import android.widget.CompoundButton;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.ListAdapter;
import android.widget.ListView;
import android.widget.Spinner;
import android.widget.SpinnerAdapter;
import android.widget.TextView;
import android.widget.Toast;
import androidx.activity.OnBackPressedCallback;
import androidx.annotation.NonNull;
import androidx.appcompat.app.ActionBarDrawerToggle;
import androidx.appcompat.widget.SearchView;
import androidx.appcompat.widget.SwitchCompat;
import androidx.appcompat.widget.Toolbar;
import androidx.core.view.GravityCompat;
import androidx.drawerlayout.widget.DrawerLayout;
import androidx.lifecycle.Lifecycle;
import com.Sonic853.OpenGit.R;
import com.Sonic853.OpenGit.adapters.BranchAdapter;
import com.Sonic853.OpenGit.adapters.BranchArrayAdapter;
import com.Sonic853.OpenGit.adapters.GitFileAdapter;
import com.Sonic853.OpenGit.adapters.RemoteAdapter;
import com.Sonic853.OpenGit.adapters.StashAdapter;
import com.Sonic853.OpenGit.data.GitFile;
import com.Sonic853.OpenGit.data.GitFile.LfsState;
import com.Sonic853.OpenGit.data.Project;
import com.Sonic853.OpenGit.database.ProjectsDataSource;
import com.Sonic853.OpenGit.dialogs.AppDialog;
import com.Sonic853.OpenGit.dialogs.CheckoutRemoteDialog;
import com.Sonic853.OpenGit.dialogs.MergeDialog;
import com.Sonic853.OpenGit.dialogs.SortFilesDialog;
import com.Sonic853.OpenGit.dialogs.TagListDialog;
import com.Sonic853.OpenGit.services.GitFetch;
import com.Sonic853.OpenGit.services.GitPull;
import com.Sonic853.OpenGit.services.GitPush;
import com.Sonic853.OpenGit.tasks.CheckoutLocalTask;
import com.Sonic853.OpenGit.tasks.CheckoutRemoteTask;
import com.Sonic853.OpenGit.utils.CredentialStorage;
import com.Sonic853.OpenGit.utils.FileComparator;
import com.Sonic853.OpenGit.utils.FileUtils;
import com.Sonic853.OpenGit.utils.FontUtils;
import com.Sonic853.OpenGit.utils.GitLfs;
import com.Sonic853.OpenGit.utils.GitLfs.PendingFile;
import com.Sonic853.OpenGit.utils.GitLfs.ReleaseResult;
import com.Sonic853.OpenGit.utils.GitUtils;
import com.Sonic853.OpenGit.utils.LfsDownloadSettings;
import com.Sonic853.OpenGit.widgets.FloatingActionButton;
import com.afollestad.materialdialogs.MaterialDialog;
import com.afollestad.materialdialogs.WhichButton;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.net.URISyntaxException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.Callable;
import java.util.function.Consumer;
import java.util.regex.PatternSyntaxException;
import org.eclipse.jgit.api.CreateBranchCommand;
import org.eclipse.jgit.api.DeleteBranchCommand;
import org.eclipse.jgit.api.Git;
import org.eclipse.jgit.api.ListBranchCommand;
import org.eclipse.jgit.api.MergeResult;
import org.eclipse.jgit.api.StashApplyCommand;
import org.eclipse.jgit.api.StashCreateCommand;
import org.eclipse.jgit.api.Status;
import org.eclipse.jgit.api.TagCommand;
import org.eclipse.jgit.api.errors.GitAPIException;
import org.eclipse.jgit.api.errors.JGitInternalException;
import org.eclipse.jgit.api.errors.RefAlreadyExistsException;
import org.eclipse.jgit.diff.DiffEntry;
import org.eclipse.jgit.diff.DiffFormatter;
import org.eclipse.jgit.lib.BranchTrackingStatus;
import org.eclipse.jgit.lib.Ref;
import org.eclipse.jgit.lib.Repository;
import org.eclipse.jgit.lib.StoredConfig;
import org.eclipse.jgit.revwalk.RevCommit;
import org.eclipse.jgit.transport.RemoteConfig;
import org.eclipse.jgit.treewalk.AbstractTreeIterator;
import org.eclipse.jgit.treewalk.FileTreeIterator;
import org.eclipse.jgit.treewalk.filter.PathFilter;
import org.eclipse.jgit.util.FS;
import static com.afollestad.materialdialogs.actions.DialogActionExtKt.setActionButtonEnabled;
import static com.Sonic853.OpenGit.utils.GitUtils.getRepository;

public class FilesActivity extends UpdatableActivity {
    private static final String STATE_CURRENT_FOLDER = "current_folder";
    private static final String PREF_LFS_RELEASE_CLEAN_CACHE = "pref_lfs_release_clean_cache";
    private FloatingActionButton mCommitFAB;
    private int mCountAhead = 0;
    private int mCountBehind = 0;
    private File mCurrentFolder;
    private ActionBarDrawerToggle mDrawerToggle;
    private ListView mListFiles;
    private Project mProject;
    private Status mStatus;
    private FilesTask mFilesTask;
    private String mFileQuery = "";
    private boolean committing;
    private boolean updatingWorkTree;

    public static String getMimeType(String url) {
        String type = null;
        String extension = MimeTypeMap.getFileExtensionFromUrl(url);
        if (extension != null) {
            MimeTypeMap mime = MimeTypeMap.getSingleton();
            type = mime.getMimeTypeFromExtension(extension);
        }
        return type == null ? "text/plain" : type;
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_files);
        Toolbar toolbar = (Toolbar) findViewById(R.id.action_bar);
        setSupportActionBar(toolbar);
        setUpFAB();
        String folder = savedInstanceState == null ? null : savedInstanceState.getString(STATE_CURRENT_FOLDER);
        openProject(getIntent(), folder);
        this.mListFiles = (ListView) findViewById(R.id.list_files);
        this.mListFiles.setOnItemClickListener(new AdapterView.OnItemClickListener() {
            @Override
            public void onItemClick(AdapterView<?> parent, View view, int position, long id) {
                GitFile file = (GitFile) FilesActivity.this.mListFiles.getItemAtPosition(position);
                if (file.isDirectory()) {
                    FilesActivity.this.mCurrentFolder = file.getFile();
                    FilesActivity.this.refreshFiles(true);
                } else if (!file.hasState("missing")) {
                    openWorkTreeFile(file.getFile());
                }
            }
        });
        findViewById(R.id.parent_folder).setOnClickListener(v -> openParentFolder());
        findViewById(R.id.return_to_repository_list).setOnClickListener(v -> finish());
        DrawerLayout drawerLayout = (DrawerLayout) findViewById(R.id.drawer_layout);
        getOnBackPressedDispatcher().addCallback(this, new OnBackPressedCallback(true) {
            @Override
            public void handleOnBackPressed() {
                if (drawerLayout.isDrawerVisible(GravityCompat.START)) {
                    drawerLayout.closeDrawer(GravityCompat.START);
                } else if (toolbar.hasExpandedActionView()) {
                    toolbar.collapseActionView();
                } else if (!openParentFolder()) {
                    finish();
                }
            }
        });
        this.mDrawerToggle = new ActionBarDrawerToggle(this, drawerLayout, toolbar, R.string.action_open_branches, R.string.action_close_branches) {
            @Override
            public void onDrawerClosed(View view) {
                super.onDrawerClosed(view);
                try {
                    Repository repository = getRepository(FilesActivity.this.mProject);
                    String currentBranch = repository.getFullBranch();
                    if (currentBranch.startsWith("refs/heads/")) {
                        FilesActivity.this.getSupportActionBar().setTitle(FilesActivity.this.mProject.getName() + " (" + currentBranch.substring(11) + ")");
                    } else {
                        FilesActivity.this.getSupportActionBar().setTitle(FilesActivity.this.mProject.getName() + " (" + currentBranch.substring(0, 8) + ")");
                    }
                } catch (Exception e) {
                }
                FilesActivity.this.getSupportActionBar().setTitle(FilesActivity.this.mProject.getName());
            }

            @Override
            public void onDrawerOpened(View drawerView) {
                super.onDrawerOpened(drawerView);
                FilesActivity.this.getSupportActionBar().setTitle(R.string.label_branches);
            }
        };
        drawerLayout.setDrawerListener(this.mDrawerToggle);
        getSupportActionBar().setDisplayHomeAsUpEnabled(true);
        this.mListFiles.setChoiceMode(3);
        this.mListFiles.setMultiChoiceModeListener(new AbsListView.MultiChoiceModeListener() {
            @Override
            public void onItemCheckedStateChanged(ActionMode mode, int position, long id, boolean checked) {
                refreshMode(mode);
            }

            public void refreshMode(ActionMode mode) {
                if (FilesActivity.this.mListFiles.getCheckedItemCount() == 0) {
                    mode.finish();
                } else {
                    mode.invalidate();
                }
            }

            @Override
            public boolean onActionItemClicked(ActionMode mode, MenuItem item) {
                switch (item.getItemId()) {
                    case R.id.action_blame_file:
                        FilesActivity.this.actionBlame();
                        mode.finish();
                        break;
                    case R.id.action_delete_file:
                        FilesActivity.this.actionDeleteFiles();
                        mode.finish();
                        break;
                    case R.id.action_diff_file:
                        FilesActivity.this.actionDiff();
                        mode.finish();
                        break;
                    case R.id.action_remove_file:
                        FilesActivity.this.actionRemoveFiles();
                        mode.finish();
                        break;
                    case R.id.action_revert_file:
                        FilesActivity.this.actionRevertFiles();
                        mode.finish();
                        break;
                    case R.id.action_download_selected_lfs:
                        downloadSelectedLfs(selectedFiles());
                        mode.finish();
                        break;
                    case R.id.action_release_lfs:
                        optionReleaseLfs(selectedFiles());
                        mode.finish();
                        break;
                    case R.id.action_select_all:
                        FilesActivity.this.actionSelectAll();
                        break;
                    case R.id.action_stage_file:
                        FilesActivity.this.actionStage();
                        mode.finish();
                        break;
                    case R.id.action_unstage_file:
                        FilesActivity.this.actionUnstage();
                        mode.finish();
                        break;
                }
                return true;
            }

            @Override
            public boolean onCreateActionMode(ActionMode mode, Menu menu) {
                MenuInflater inflater = mode.getMenuInflater();
                inflater.inflate(R.menu.cab_files, menu);
                return true;
            }

            @Override
            public void onDestroyActionMode(ActionMode mode) {
            }

            @Override
            public boolean onPrepareActionMode(ActionMode mode, Menu menu) {
                Menu menu2 = menu;
                Set<String> states = new HashSet<>();
                boolean canDownload = false;
                boolean canRelease = false;
                for (long position : mListFiles.getCheckedItemIds()) {
                    GitFile selected = (GitFile) mListFiles.getItemAtPosition((int) position);
                    states.addAll(selected.getStates());
                    LfsState lfs = selected.getLfsState();
                    if (lfs == LfsState.REMOTE_POINTER || lfs == LfsState.CACHED_POINTER) canDownload = true;
                    if (selected.hasState(GitFile.COMMITED)
                            && (lfs == LfsState.LOCAL_CONTENT || lfs == LfsState.CACHED_POINTER)) canRelease = true;
                }
                menu2.findItem(R.id.action_download_selected_lfs).setVisible(canDownload);
                menu2.findItem(R.id.action_release_lfs).setVisible(canRelease);
                if (GitFile.isStageable(states)) {
                    menu2.findItem(R.id.action_stage_file).setVisible(true);
                } else {
                    menu2.findItem(R.id.action_stage_file).setVisible(false);
                }
                if (GitFile.isUnstageable(states)) {
                    menu2.findItem(R.id.action_unstage_file).setVisible(true);
                } else {
                    menu2.findItem(R.id.action_unstage_file).setVisible(false);
                }
                if (GitFile.isRemovable(states)) {
                    menu2.findItem(R.id.action_remove_file).setVisible(true);
                } else {
                    menu2.findItem(R.id.action_remove_file).setVisible(false);
                }
                if (GitFile.isDeletable(states)) {
                    menu2.findItem(R.id.action_delete_file).setVisible(true);
                } else {
                    menu2.findItem(R.id.action_delete_file).setVisible(false);
                }
                if (GitFile.isRevertable(states)) {
                    menu2.findItem(R.id.action_revert_file).setVisible(true);
                } else {
                    menu2.findItem(R.id.action_revert_file).setVisible(false);
                }
                if (FilesActivity.this.mListFiles.getCheckedItemCount() == 1) {
                    GitFile file = (GitFile) FilesActivity.this.mListFiles.getItemAtPosition((int) FilesActivity.this.mListFiles.getCheckedItemIds()[0]);
                    if (!file.isDirectory() && GitFile.isDiffable(states)) {
                        menu2.findItem(R.id.action_diff_file).setVisible(true);
                    } else {
                        menu2.findItem(R.id.action_diff_file).setVisible(false);
                    }
                    if (!file.isDirectory() && GitFile.isBlameable(states)) {
                        menu2.findItem(R.id.action_blame_file).setVisible(true);
                    } else {
                        menu2.findItem(R.id.action_blame_file).setVisible(false);
                    }
                } else {
                    menu2.findItem(R.id.action_blame_file).setVisible(false);
                    menu2.findItem(R.id.action_diff_file).setVisible(false);
                }
                return true;
            }
        });
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        openProject(intent, null);
    }

    @Override
    protected void onSaveInstanceState(Bundle outState) {
        super.onSaveInstanceState(outState);
        if (mCurrentFolder != null) {
            outState.putString(STATE_CURRENT_FOLDER, mCurrentFolder.getAbsolutePath());
        }
    }

    private void openProject(Intent intent, String previousFolder) {
        String id = intent.getStringExtra("id");
        if (id != null) {
            setIntent(intent);
            ProjectsDataSource datasource = new ProjectsDataSource(this);
            datasource.open();
            this.mProject = datasource.getProject(id);
            datasource.close();
            this.mStatus = null;
            if (mListFiles != null && mListFiles.getAdapter() != null) mListFiles.setAdapter(null);
            getSupportActionBar().setTitle(this.mProject.getName());
            this.mCurrentFolder = new File(this.mProject.getLocalPath());
            if (previousFolder != null) {
                File folder = new File(previousFolder);
                if (folder.isDirectory() && folder.toPath().normalize().startsWith(
                        mCurrentFolder.toPath().toAbsolutePath().normalize())) {
                    this.mCurrentFolder = folder;
                }
            }
            initializeBranches();
            refreshFiles(false);
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (mProject != null) {
            try (ProjectsDataSource db = new ProjectsDataSource(this).open()) {
                Project updated = db.getProject(Integer.toString(mProject.getId()));
                if (updated == null) {
                    finish();
                    return;
                }
                if (!updated.getLocalPath().equals(mProject.getLocalPath())) mCurrentFolder = new File(updated.getLocalPath());
                mProject = updated;
                getSupportActionBar().setTitle(updated.getName());
            }
        }
        initializeBranches();
        refreshFiles(false);
    }

    private void actionSelectAll() {
        for (int i = 0; i < this.mListFiles.getAdapter().getCount(); i++) {
            this.mListFiles.setItemChecked(i, true);
        }
    }

    private void actionDiff() {
        if (this.mListFiles.getCheckedItemCount() == 1) {
            GitFile diffFile = (GitFile) this.mListFiles.getItemAtPosition((int) this.mListFiles.getCheckedItemIds()[0]);
            if (diffFile.isDiffable()) {
                actionDiffFile(diffFile);
            }
        }
    }

    private void actionBlame() {
        if (this.mListFiles.getCheckedItemCount() == 1) {
            GitFile blameFile = (GitFile) this.mListFiles.getItemAtPosition((int) this.mListFiles.getCheckedItemIds()[0]);
            if (blameFile.isBlameable()) {
                actionBlameFile(blameFile);
            }
        }
    }

    private void actionDiffFile(GitFile file) {
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        try (Repository repository = GitUtils.getRepository(mProject);
             DiffFormatter formatter = new DiffFormatter(output)) {
            AbstractTreeIterator tree = GitUtils.prepareTreeParser(repository, "HEAD");
            formatter.setRepository(repository);
            formatter.setPathFilter(PathFilter.create(GitUtils.getFilePattern(mProject, file.getFile())));
            for (DiffEntry entry : formatter.scan(tree, new FileTreeIterator(repository))) {
                formatter.format(entry);
            }
            Intent intent = new Intent(this, DiffActivity.class);
            intent.putExtra("diff", output.toString("UTF-8"));
            startActivity(intent);
        } catch (Exception e) {
            Log.e("Pocket Git", "", e);
        }
    }

    private void actionBlameFile(GitFile file) {
        try {
            Intent intent = new Intent(this, BlameActivity.class);
            intent.putExtra("id", Integer.toString(mProject.getId()));
            intent.putExtra("path", GitUtils.getFilePattern(mProject, file.getFile()));
            startActivity(intent);
        } catch (Exception e) {
            Log.e("Pocket Git", "", e);
        }
    }

    private void setUpFAB() {
        this.mCommitFAB = new FloatingActionButton.Builder(this).withDrawable(getDrawable(R.drawable.ic_action_commit)).withMargins(0, 0, 16, 16).create();
        this.mCommitFAB.setVisibility(View.GONE);
        this.mCommitFAB.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                FilesActivity.this.commit();
            }
        });
    }

    private void initializeBranches() {
        try (Repository repository = getRepository(this.mProject)) {
            final String currentBranch = repository.getFullBranch();
            final ListView listBranch = (ListView) findViewById(R.id.list_branches);
            if (currentBranch == null) {
                Toast.makeText(this, R.string.error_read_repository, Toast.LENGTH_LONG).show();
                finish();
                return;
            }
            getSupportActionBar().setTitle(this.mProject.getName());
            if (currentBranch.startsWith("refs/heads/")) {
                getSupportActionBar().setSubtitle(currentBranch.substring(11));
            } else {
                getSupportActionBar().setSubtitle(currentBranch.substring(0, 8));
            }
            try {
                ListBranchCommand branchList = new Git(repository).branchList();
                if (((SwitchCompat) findViewById(R.id.toggle_remote)).isChecked()) {
                    ((TextView) findViewById(R.id.text_local_remote)).setText(R.string.remote_branches);
                    branchList.setListMode(ListBranchCommand.ListMode.REMOTE);
                } else {
                    ((TextView) findViewById(R.id.text_local_remote)).setText(R.string.local_branches);
                }
                List<Ref> branches = branchList.call();
                if (listBranch.getAdapter() == null) {
                    listBranch.setAdapter((ListAdapter) new BranchAdapter(this, branches, currentBranch));
                } else {
                    ((BranchAdapter) listBranch.getAdapter()).refill(branches, currentBranch);
                }
            } catch (GitAPIException e) {
                Log.e("Pocket Git", "", e);
            }
            SwitchCompat toggleRemote = (SwitchCompat) findViewById(R.id.toggle_remote);
            toggleRemote.setOnCheckedChangeListener(new CompoundButton.OnCheckedChangeListener() {
                @Override
                public void onCheckedChanged(CompoundButton buttonView, boolean isChecked) {
                    FilesActivity.this.initializeBranches();
                }
            });
            listBranch.setOnItemClickListener(new AdapterView.OnItemClickListener() {
                @Override
                public void onItemClick(AdapterView<?> parent, View view, int position, long id) {
                    Ref ref = (Ref) listBranch.getItemAtPosition(position);
                    if (!ref.getName().equals(currentBranch) && !ref.getName().equals("HEAD")) {
                        FilesActivity.this.actionCheckoutLocal(ref.getName());
                    }
                }
            });
        } catch (IOException e2) {
            Log.e("Pocket Git", "", e2);
        }
    }

    @SuppressLint({"InflateParams"})
    protected void optionCreateBranch() {
        LayoutInflater inflater = LayoutInflater.from(this);
        View dialogBranchName = inflater.inflate(R.layout.dialog_single_input, null);
        final EditText input = (EditText) dialogBranchName.findViewById(R.id.text_input);
        TextView content = (TextView) dialogBranchName.findViewById(R.id.text_content);
        content.setText(R.string.hint_new_branch);
        MaterialDialog dialog = new AppDialog(this)
                .title(R.string.title_create_branch)
                .icon(R.drawable.ic_action_create_branch)
                .customView(dialogBranchName, true)
                .negativeButton(R.string.button_cancel)
                .positiveButton(R.string.button_create, () -> {
                    String name = input.getText().toString().trim();
                    try {
                        Repository repo = getRepository(mProject);
                        CreateBranchCommand createBranch = new Git(repo).branchCreate();
                        createBranch.setName(name);
                        Ref ref = createBranch.call();
                        if (ref != null) {
                            actionCheckoutLocal(ref.getName());
                        }
                        initializeBranches();
                        repo.close();
                        Toast.makeText(this, R.string.message_branch_created, Toast.LENGTH_SHORT).show();
                    } catch (RefAlreadyExistsException e) {
                        Toast.makeText(this, R.string.error_branch_exists, Toast.LENGTH_SHORT).show();
                    } catch (GitAPIException | IOException e) {
                        Toast.makeText(this, R.string.error_create_branch, Toast.LENGTH_SHORT).show();
                        Log.e("Pocket Git", "", e);
                    }
                })
                .show();
        input.addTextChangedListener(new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int start, int count, int after) {
            }

            @Override
            public void onTextChanged(CharSequence s, int start, int before, int count) {
            }

            @Override
            public void afterTextChanged(Editable s) {
                setActionButtonEnabled(dialog, WhichButton.POSITIVE, !s.toString().trim().isEmpty());
            }
        });
        setActionButtonEnabled(dialog, WhichButton.POSITIVE, false);
    }

    @SuppressLint({"InflateParams"})
    protected void actionCheckoutRemote(Repository repository, String remote) {
        DrawerLayout drawerLayout = (DrawerLayout) findViewById(R.id.drawer_layout);
        drawerLayout.closeDrawers();
        ((SwitchCompat) findViewById(R.id.toggle_remote)).setChecked(false);
        new CheckoutRemoteDialog(this).showDialog(repository, remote).setCheckoutListener(new CheckoutRemoteTask.CheckoutRemoteListener() {
            public MaterialDialog mDialog;

            @Override
            public void checkoutStarted() {
                this.mDialog = FilesActivity.this.showCheckoutInProgressDialog();
            }

            @Override
            public void remoteCheckedOut(String name) {
                this.mDialog.dismiss();
                Toast.makeText(FilesActivity.this, getString(R.string.message_checked_out, name), Toast.LENGTH_SHORT).show();
                FilesActivity.this.refreshFiles(false);
                FilesActivity.this.initializeBranches();
                showLfsCheckoutWarning(repository);
            }

            @Override
            public void refAlreadyExists() {
                this.mDialog.dismiss();
                Toast.makeText(FilesActivity.this, R.string.error_ref_exists, Toast.LENGTH_SHORT).show();
            }

            @Override
            public void conflictDetected() {
                this.mDialog.dismiss();
                Toast.makeText(FilesActivity.this, R.string.error_checkout_conflict, Toast.LENGTH_SHORT).show();
            }

            @Override
            public void checkoutFailed(Exception e) {
                this.mDialog.dismiss();
                Toast.makeText(FilesActivity.this, R.string.error_checkout, Toast.LENGTH_SHORT).show();
                Log.e("PocketGit", "", e);
            }
        });
    }

    protected void actionCheckoutLocal(String name) {
        if (!name.equals("HEAD")) {
            try {
                Repository repository = getRepository(this.mProject);
                if (name.startsWith("refs/remotes")) {
                    actionCheckoutRemote(repository, name);
                } else {
                    DrawerLayout drawerLayout = (DrawerLayout) findViewById(R.id.drawer_layout);
                    drawerLayout.closeDrawers();
                    final MaterialDialog dialog = showCheckoutInProgressDialog();
                    new CheckoutLocalTask().setListener(new CheckoutLocalTask.CheckoutTaskListener() {
                        @Override
                        public void checkedOut(String name2) {
                            Toast.makeText(FilesActivity.this, getString(R.string.message_checked_out, name2), Toast.LENGTH_SHORT).show();
                            FilesActivity.this.refreshFiles(false);
                            FilesActivity.this.initializeBranches();
                            dialog.dismiss();
                            showLfsCheckoutWarning(repository);
                        }

                        @Override
                        public void conflict(String name2) {
                            Toast.makeText(FilesActivity.this, R.string.error_checkout_conflict, Toast.LENGTH_SHORT).show();
                            dialog.dismiss();
                        }

                        @Override
                        public void error(String name2) {
                            Toast.makeText(FilesActivity.this, R.string.error_checkout, Toast.LENGTH_SHORT).show();
                            dialog.dismiss();
                        }
                    }).execute(repository, name);
                }
            } catch (Exception e) {
                Toast.makeText(this, R.string.error_checkout, Toast.LENGTH_SHORT).show();
            }
        }
    }

    private void showLfsCheckoutWarning(Repository repository) {
        String warning = GitUtils.lfsDownloadWarning(repository);
        if (warning != null) showMessage(getString(R.string.lfs_download_retry_detail, warning), true);
    }

    private MaterialDialog showCheckoutInProgressDialog() {
        View progress = getLayoutInflater().inflate(R.layout.dialog_checkout, null);
        MaterialDialog dialog = new AppDialog(this).customView(progress, false).cancelable(false).show();
        ImageView icon = progress.findViewById(R.id.icon_checkout);
        RotateAnimation rotateAnimation = new RotateAnimation(0.0f, 360.0f, 1, 0.5f, 1, 0.5f);
        rotateAnimation.setRepeatCount(-1);
        rotateAnimation.setDuration(3000L);
        icon.startAnimation(rotateAnimation);
        return dialog;
    }

    private boolean openParentFolder() {
        File parent = getParentFolder();
        if (parent == null) return false;
        mCurrentFolder = parent;
        refreshFiles(true);
        return true;
    }

    private File getParentFolder() {
        if (mCurrentFolder == null || mProject == null) return null;
        Path root = new File(mProject.getLocalPath()).toPath().toAbsolutePath().normalize();
        Path parent = mCurrentFolder.toPath().toAbsolutePath().normalize().getParent();
        return parent != null && parent.startsWith(root) ? mCurrentFolder.getParentFile() : null;
    }

    private void refreshFiles(boolean useCache) {
        if (mProject == null || mListFiles == null || isFinishing()) return;
        // Do not lose a requested status refresh if a new search or folder replaces its task.
        Status cached = useCache && (mFilesTask == null || mFilesTask.cachedStatus != null) ? mStatus : null;
        if (mFilesTask != null) mFilesTask.cancel(false);
        mFilesTask = new FilesTask(mProject, mCurrentFolder, mFileQuery, cached);
        mFilesTask.execute();
    }

    private void displayFiles(List<GitFile> files) {
        mListFiles.setChoiceMode(AbsListView.CHOICE_MODE_NONE);
        mListFiles.setChoiceMode(AbsListView.CHOICE_MODE_MULTIPLE_MODAL);
        if (mListFiles.getAdapter() == null) {
            mListFiles.setAdapter(new GitFileAdapter(this, files));
        } else {
            ((GitFileAdapter) mListFiles.getAdapter()).refill(files);
        }
        File parentFolder = getParentFolder();
        if (parentFolder == null) {
            findViewById(R.id.parent_folder).setVisibility(View.GONE);
        } else {
            findViewById(R.id.parent_folder).setVisibility(View.VISIBLE);
            ((TextView) findViewById(R.id.parent_name)).setText(parentFolder.getName().equals("") ? "/" : parentFolder.getName());
        }
        Toolbar toolbar = findViewById(R.id.action_bar);
        if (toolbar.hasExpandedActionView()) {
            updateFileMenu(toolbar.getMenu());
        } else {
            invalidateOptionsMenu();
        }
    }

    @Override
    protected void onDestroy() {
        if (mFilesTask != null) mFilesTask.cancel(false);
        super.onDestroy();
    }

    private record LoadedFiles(Status status, List<GitFile> files, BranchTrackingStatus tracking) {}

    private final class FilesTask extends AsyncTask<Void, Void, LoadedFiles> {
        private final Project project;
        private final File folder;
        private final String query;
        private final org.eclipse.jgit.api.Status cachedStatus;
        private boolean patternError;

        FilesTask(Project project, File folder, String query, org.eclipse.jgit.api.Status cachedStatus) {
            this.project = project;
            this.folder = folder;
            this.query = query;
            this.cachedStatus = cachedStatus;
        }

        @Override
        protected void onPreExecute() {
            findViewById(R.id.progress).setVisibility(View.VISIBLE);
        }

        @Override
        protected LoadedFiles doInBackground(Void... params) {
            try (Repository repository = getRepository(project)) {
                org.eclipse.jgit.api.Status status = cachedStatus != null ? cachedStatus : Git.wrap(repository).status().call();
                if (isCancelled()) return null;
                List<GitFile> files = getFiles(status);
                if (isCancelled()) return null;
                try {
                    GitLfs.markFileStates(repository, files);
                } catch (IOException | JGitInternalException e) {
                    Log.e("PocketGit", "Could not read LFS file states", e);
                }
                if (isCancelled()) return null;
                BranchTrackingStatus tracking = null;
                try {
                    tracking = BranchTrackingStatus.of(repository, repository.getBranch());
                } catch (IOException e) {
                    Log.e("PocketGit", "", e);
                }
                return new LoadedFiles(status, files, tracking);
            } catch (PatternSyntaxException e) {
                patternError = true;
            } catch (Exception e) {
                Log.e("PocketGit", "", e);
            }
            return null;
        }

        private List<GitFile> getFiles(org.eclipse.jgit.api.Status status) {
            List<GitFile> result = new ArrayList<>();
            File root = new File(project.getLocalPath());
            Path workTree = root.toPath().toAbsolutePath().normalize();
            File gitDir = new File(root, ".git");
            File[] files = query.trim().isEmpty() ? folder.listFiles() : FileUtils.searchFiles(folder, query, gitDir);
            if (files != null) {
                for (File file : files) {
                    if (isCancelled()) return result;
                    if (file.equals(gitDir)) continue;
                    String path = workTree.relativize(file.toPath().toAbsolutePath().normalize()).toString();
                    Set<String> states = calculateFileStates(file, path, status);
                    if (states.isEmpty()) states.add(GitFile.COMMITED);
                    result.add(new GitFile(file, states));
                }
            }
            for (String missing : status.getMissing()) {
                if (isCancelled()) return result;
                File file = new File(root, missing);
                if (folder.equals(file.getParentFile())) {
                    result.add(new GitFile(file, GitFile.MISSING));
                }
            }
            result.sort(FileComparator.getPreferedComparator(FilesActivity.this));
            return result;
        }

        @Override
        protected void onPostExecute(LoadedFiles result) {
            if (mFilesTask != this || !isCurrentProject(project)) return;
            mFilesTask = null;
            if (!updatingWorkTree) findViewById(R.id.progress).setVisibility(View.GONE);
            if (result == null) {
                int message = patternError ? R.string.error_parse_gitignore : R.string.error_status;
                showSnackBar(mListFiles, getString(message), -1, getString(R.string.button_retry),
                        v -> refreshFiles(false));
                return;
            }
            mStatus = result.status();
            BranchTrackingStatus tracking = result.tracking();
            mCountAhead = tracking == null ? 0 : tracking.getAheadCount();
            mCountBehind = tracking == null ? 0 : tracking.getBehindCount();
            displayFiles(result.files());
        }
    }

    @NonNull
    private static Set<String> calculateFileStates(File file, String path, Status status) {
        Set<String> states = new HashSet<>();
        if (containsParent(status.getIgnoredNotInIndex(), path)) states.add(GitFile.IGNORED);
        if (!FS.DETECTED.isDirectory(file)) {
            if (status.getAdded().contains(path)) states.add(GitFile.ADDED);
            if (status.getModified().contains(path)) states.add(GitFile.MODIFIED);
            if (status.getChanged().contains(path)) states.add(GitFile.CHANGED);
            if (status.getRemoved().contains(path)) states.add(GitFile.REMOVED);
            if (status.getConflicting().contains(path)) states.add(GitFile.CONFLICTING);
            if (status.getUntracked().contains(path)) {
                states.add(GitFile.UNTRACKED);
                if (!status.getRemoved().contains(path)) states.add(GitFile.UNTRACKED_NOT_REMOVED);
            }
            if (status.getUncommittedChanges().contains(path)) states.add(GitFile.UNCOMMITED);
        } else {
            if (containsChild(status.getAdded(), path) || containsChild(status.getChanged(), path)
                    || containsChild(status.getRemoved(), path)) states.add(GitFile.CHANGED);
            if (containsChild(status.getModified(), path)) states.add(GitFile.MODIFIED);
            if (containsChild(status.getConflicting(), path)) states.add(GitFile.CONFLICTING);
            if (containsChild(status.getUntracked(), path)) states.add(GitFile.UNTRACKED);
            if (containsChild(status.getUncommittedChanges(), path)) states.add(GitFile.UNCOMMITED);
        }
        return states;
    }

    private static boolean containsChild(Set<String> files, String path) {
        String prefix = path + "/";
        for (String name : files) {
            if (name.startsWith(prefix)) return true;
        }
        return false;
    }

    private static boolean containsParent(Set<String> files, String path) {
        for (String name : files) {
            if (path.equals(name) || path.startsWith(name + "/")) return true;
        }
        return false;
    }

    @Override
    protected void onPostCreate(Bundle savedInstanceState) {
        super.onPostCreate(savedInstanceState);
        this.mDrawerToggle.syncState();
    }

    @Override
    public void onConfigurationChanged(Configuration newConfig) {
        super.onConfigurationChanged(newConfig);
        this.mDrawerToggle.onConfigurationChanged(newConfig);
    }

    @Override
    public boolean onOptionsItemSelected(MenuItem item) {
        if (this.mDrawerToggle.onOptionsItemSelected(item)) {
            return true;
        }
        if (item.getItemId() == android.R.id.home) {
            getOnBackPressedDispatcher().onBackPressed();
            return true;
        }
        switch (item.getItemId()) {
            case R.id.action_author:
                startActivity(new Intent(this, ProjectActivity.class).putExtra("id", Integer.toString(mProject.getId())));
                break;
            case R.id.action_create_branch:
                optionCreateBranch();
                break;
            case R.id.action_delete_branch:
                optionDeleteBranch();
                break;
            case R.id.action_download_lfs:
                optionDownloadLfs();
                return true;
            case R.id.action_release_all_lfs:
                optionReleaseLfs(null);
                return true;
            case R.id.action_fetch:
                optionFetch();
                break;
            case R.id.action_help:
                optionHelp();
                break;
            case R.id.action_log:
                optionLog();
                break;
            case R.id.action_manage_remotes:
                Intent intent = new Intent(this, RemotesActivity.class);
                intent.putExtra("id", Integer.toString(this.mProject.getId()));
                startActivity(intent);
                break;
            case R.id.action_merge:
                optionMerge();
                break;
            case R.id.action_new_file:
                optionNewFile();
                break;
            case R.id.action_new_folder:
                optionNewFolder();
                break;
            case R.id.action_pull:
                optionPull();
                break;
            case R.id.action_push:
                optionPush();
                break;
            case R.id.action_revert:
                optionRevert();
                break;
            case R.id.action_sort_files:
                new SortFilesDialog(this).showDialog().setSortListener(new SortFilesDialog.SortListener() {
                    @Override
                    public void sortChanged() {
                        FilesActivity.this.refreshFiles(true);
                    }
                });
                break;
            case R.id.action_stash_apply:
                optionStashApply(0);
                break;
            case R.id.action_stash_create:
                optionStashCreate();
                break;
            case R.id.action_stash_list:
                optionStashList();
                break;
            case R.id.action_tag_create:
                optionTagCreate();
                break;
            case R.id.action_tag_list:
                optionTagList();
                break;
            case R.id.action_tag_push:
                optionTagPush();
                break;
        }
        return super.onOptionsItemSelected(item);
    }

    private void optionLog() {
        Intent intentLog = new Intent(this, LogActivity.class);
        intentLog.putExtra("id", Integer.toString(this.mProject.getId()));
        startActivityForResult(intentLog, 0);
    }

    private void optionHelp() {
        Intent intentHelp = new Intent(this, HelpActivity.class);
        startActivity(intentHelp);
    }

    private void optionTagList() {
        try {
            Repository repository = getRepository(this.mProject);
            new TagListDialog(this).showDialog(repository).setTagListListener(new TagListDialog.TagListListener() {
                @Override
                public void checkout(String tag) {
                    FilesActivity.this.actionCheckoutLocal(tag);
                }

                @Override
                public void deleteBranch(Set<String> tags) {
                    FilesActivity.this.actionDeleteBranch(tags, R.string.title_dialog_tag);
                }
            });
        } catch (Exception e) {
            Log.e("PocketGit", "", e);
        }
    }

    private void optionTagCreate() {
        LayoutInflater inflater = LayoutInflater.from(this);
        final View dialogTag = inflater.inflate(R.layout.dialog_tag, null);
        new AppDialog(this)
                .title(R.string.title_dialog_tag)
                .icon(R.drawable.ic_action_tag_list)
                .customView(dialogTag, false)
                .negativeButton(R.string.button_cancel)
                .positiveButton(R.string.button_create, () -> {
                    try (Repository repository = getRepository(mProject)) {
                        GitUtils.applyAuthor(mProject, repository);
                        String name = ((EditText) dialogTag.findViewById(R.id.text_name)).getText().toString().trim();
                        String message = ((EditText) dialogTag.findViewById(R.id.text_message)).getText().toString().trim();
                        TagCommand tag = new Git(repository).tag().setName(name);
                        if (!message.isEmpty()) {
                            tag.setMessage(message);
                        }
                        tag.call();
                    } catch (IOException | GitAPIException e) {
                        Toast.makeText(this, getString(R.string.error_create_tag_detail, e.getMessage()), Toast.LENGTH_SHORT).show();
                        Log.e("Pocket Git", "", e);
                    }
                })
                .show();
    }

    @SuppressLint({"InflateParams"})
    private void optionStashList() {
        LayoutInflater inflater = LayoutInflater.from(this);
        View dialogListStash = inflater.inflate(R.layout.dialog_stash_list, null);
        try {
            Repository repository = getRepository(this.mProject);
            Collection<? extends RevCommit> collection = new Git(repository).stashList().call();
            repository.close();
            if (collection.size() == 0) {
                Toast.makeText(this, R.string.message_no_stashes, Toast.LENGTH_SHORT).show();
            } else {
                List<RevCommit> revCommits = new ArrayList<>();
                revCommits.addAll(collection);
                StashAdapter adapter = new StashAdapter(this, revCommits);
                ListView listStashed = dialogListStash.findViewById(R.id.list_stashed);
                listStashed.setAdapter(adapter);
                listStashed.setChoiceMode(ListView.CHOICE_MODE_SINGLE);
                MaterialDialog dialog = new AppDialog(this)
                        .title(R.string.title_stash_list)
                        .icon(R.drawable.ic_action_stash_list)
                        .customView(dialogListStash, false)
                        .positiveButton(R.string.button_close)
                        .negativeButton(R.string.button_apply, () -> optionStashApply(listStashed.getCheckedItemPosition()))
                        .neutralButton(R.string.button_drop, () -> actionStashDelete(listStashed.getCheckedItemPosition()))
                        .show();
                setActionButtonEnabled(dialog, WhichButton.NEGATIVE, false);
                setActionButtonEnabled(dialog, WhichButton.NEUTRAL, false);
                listStashed.setOnItemClickListener((parent, view, position, id) -> {
                    setActionButtonEnabled(dialog, WhichButton.NEUTRAL, true);
                    setActionButtonEnabled(dialog, WhichButton.NEGATIVE, true);
                });
            }
        } catch (Exception e) {
            Toast.makeText(this, R.string.error_stash_list, Toast.LENGTH_SHORT).show();
        }
    }

    @SuppressLint({"InflateParams"})
    public void optionStashApply(final int stashRef) {
        final List<RevCommit> list = new ArrayList<>();
        try {
            Repository repository = getRepository(this.mProject);
            Collection<RevCommit> collection = new Git(repository).stashList().call();
            repository.close();
            list.addAll(collection);
            if (list.size() <= stashRef) {
                Toast.makeText(this, R.string.message_no_stashes, Toast.LENGTH_SHORT).show();
                return;
            }
        } catch (Exception e) {
            Toast.makeText(this, R.string.error_stash_list, Toast.LENGTH_SHORT).show();
        }
        LayoutInflater inflater = LayoutInflater.from(this);
        final View dialogDeleteStash = inflater.inflate(R.layout.dialog_delete_stash, null);
        ((TextView) dialogDeleteStash.findViewById(R.id.text_message)).setText(list.get(stashRef).getShortMessage());
        new AppDialog(this)
                .title(R.string.title_stash_apply)
                .icon(R.drawable.ic_action_stash_apply)
                .customView(dialogDeleteStash, false)
                .negativeButton(R.string.button_cancel)
                .positiveButton(R.string.button_apply, () -> {
                    try {
                        Repository repository = getRepository(mProject);
                        StashApplyCommand stashCommand = new Git(repository).stashApply().setStashRef(list.get(stashRef).getName());
                        stashCommand.setRestoreIndex(true);
                        stashCommand.call();
                        if (((CheckBox) dialogDeleteStash.findViewById(R.id.check_delete_stash)).isChecked()) {
                            new Git(repository).stashDrop().setStashRef(stashRef).call();
                        }
                        repository.close();
                        refreshFiles(false);
                    } catch (Exception e) {
                        Log.e("Pocket Git", "", e);
                        Toast.makeText(this, R.string.error_stash_apply, Toast.LENGTH_SHORT).show();
                    }
                })
                .show();
    }

    @SuppressLint({"InflateParams"})
    public void actionStashDelete(int stashRef) {
        List<RevCommit> list = new ArrayList<>();
        try {
            Repository repository = getRepository(this.mProject);
            Collection<RevCommit> collection = new Git(repository).stashList().call();
            repository.close();
            list.addAll(collection);
            if (list.size() < stashRef) {
                Toast.makeText(this, R.string.message_no_stashes, Toast.LENGTH_SHORT).show();
                return;
            }
        } catch (Exception e) {
            Toast.makeText(this, R.string.error_stash_list, Toast.LENGTH_SHORT).show();
        }
        try {
            Repository repository2 = getRepository(this.mProject);
            new Git(repository2).stashDrop().setStashRef(stashRef).call();
            repository2.close();
            refreshFiles(false);
        } catch (Exception e2) {
            Log.e("Pocket Git", "", e2);
            Toast.makeText(this, R.string.error_stash_drop, Toast.LENGTH_SHORT).show();
        }
    }

    @SuppressLint({"InflateParams"})
    private void optionStashCreate() {
        LayoutInflater inflater = LayoutInflater.from(this);
        final View dialogCreateStash = inflater.inflate(R.layout.dialog_create_stash, null);
        new AppDialog(this)
                .title(R.string.title_stash_save)
                .icon(R.drawable.ic_action_stash)
                .customView(dialogCreateStash, false)
                .negativeButton(R.string.button_cancel)
                .positiveButton(R.string.button_create, () -> {
                    try (Repository repository = getRepository(mProject)) {
                        GitUtils.applyAuthor(mProject, repository);
                        StashCreateCommand stashCommand = new Git(repository).stashCreate()
                                .setIncludeUntracked(((CheckBox) dialogCreateStash.findViewById(R.id.check_include_untracked)).isChecked());
                        String message = ((EditText) dialogCreateStash.findViewById(R.id.text_message)).getText().toString().trim();
                        if (!message.isEmpty()) {
                            stashCommand.setWorkingDirectoryMessage(message);
                        }
                        RevCommit revCommit = stashCommand.call();
                        if (revCommit == null) {
                            Toast.makeText(this, R.string.message_nothing_to_stash, Toast.LENGTH_SHORT).show();
                        }
                        refreshFiles(false);
                    } catch (Exception e) {
                        Toast.makeText(this, R.string.error_stash_save, Toast.LENGTH_SHORT).show();
                    }
                })
                .show();
    }

    @SuppressLint({"InflateParams"})
    private void optionPull() {
        try {
            Repository repository = GitUtils.getRepository(this.mProject);
            StoredConfig config = repository.getConfig();
            List<RemoteConfig> remotes = RemoteConfig.getAllRemoteConfigs(config);
            LayoutInflater inflater = LayoutInflater.from(this);
            View viewRemotes = inflater.inflate(R.layout.dialog_select_remote, null);
            final Spinner spinnerRemotes = (Spinner) viewRemotes.findViewById(R.id.spinner_remotes);
            spinnerRemotes.setAdapter((SpinnerAdapter) new RemoteAdapter(this, remotes));
            if (spinnerRemotes.getCount() == 0) {
                Toast.makeText(this, R.string.message_no_remotes, Toast.LENGTH_SHORT).show();
                return;
            }
            if (spinnerRemotes.getCount() == 1) {
                executePull(remotes.get(0).getName());
                return;
            }
            String currentBranch = repository.getBranch();
            String remote = config.getString("branch", currentBranch, "remote");
            if (remote == null) {
                remote = "origin";
            }
            for (int i = 0; i < remotes.size(); i++) {
                if (remotes.get(i).getName().equals(remote)) {
                    spinnerRemotes.setSelection(i);
                }
            }
            new AppDialog(this)
                    .title(R.string.title_dialog_pull)
                    .icon(R.drawable.ic_action_pull)
                    .customView(viewRemotes, false)
                    .negativeButton(R.string.button_cancel)
                    .positiveButton(R.string.button_pull,
                            () -> executePull(((RemoteConfig) spinnerRemotes.getSelectedItem()).getName()))
                    .show();
        } catch (IOException e) {
            Toast.makeText(this, R.string.error_read_repository_info, Toast.LENGTH_SHORT).show();
            Log.e("Pocket Git", "", e);
        } catch (URISyntaxException e2) {
            Toast.makeText(this, R.string.error_read_config, Toast.LENGTH_SHORT).show();
            Log.e("Pocket Git", "", e2);
        }
    }

    private void executePull(final String remote) {
        CredentialStorage.checkRemoteCredentials(this, this.mProject, remote, false, new CredentialStorage.CredentialListener() {
            @Override
            public void credentialsSet() {
                Project project = mProject;
                withSigningKey(project, () -> {
                    Toast.makeText(FilesActivity.this, getString(R.string.pull_from, remote), Toast.LENGTH_LONG).show();
                    Intent intent = new Intent(FilesActivity.this, GitPull.class);
                    intent.putExtra("id", Integer.toString(project.getId()));
                    intent.putExtra("remote", remote);
                    startService(intent);
                });
            }

            @Override
            public void invalidPrivateKey() {
                Toast.makeText(FilesActivity.this, R.string.error_key_invalid, Toast.LENGTH_LONG).show();
            }
        });
    }

    @SuppressLint({"InflateParams"})
    private void optionFetch() {
        try {
            Repository repository = GitUtils.getRepository(this.mProject);
            StoredConfig config = repository.getConfig();
            List<RemoteConfig> remotes = RemoteConfig.getAllRemoteConfigs(config);
            LayoutInflater inflater = LayoutInflater.from(this);
            View viewRemotes = inflater.inflate(R.layout.dialog_select_remote, null);
            final Spinner spinnerRemotes = (Spinner) viewRemotes.findViewById(R.id.spinner_remotes);
            spinnerRemotes.setAdapter((SpinnerAdapter) new RemoteAdapter(this, remotes));
            if (spinnerRemotes.getCount() == 0) {
                Toast.makeText(this, R.string.message_no_remotes, Toast.LENGTH_SHORT).show();
                return;
            }
            if (spinnerRemotes.getCount() == 1) {
                executeFetch(remotes.get(0).getName());
                return;
            }
            String currentBranch = repository.getBranch();
            String remote = config.getString("branch", currentBranch, "remote");
            if (remote == null) {
                remote = "origin";
            }
            for (int i = 0; i < remotes.size(); i++) {
                if (remotes.get(i).getName().equals(remote)) {
                    spinnerRemotes.setSelection(i);
                }
            }
            new AppDialog(this)
                    .title(R.string.title_dialog_fetch)
                    .icon(R.drawable.ic_action_fetch)
                    .customView(viewRemotes, false)
                    .negativeButton(R.string.button_cancel)
                    .positiveButton(R.string.button_fetch,
                            () -> executeFetch(((RemoteConfig) spinnerRemotes.getSelectedItem()).getName()))
                    .show();
        } catch (IOException e) {
            Toast.makeText(this, R.string.error_read_repository_info, Toast.LENGTH_SHORT).show();
            Log.e("Pocket Git", "", e);
        } catch (URISyntaxException e2) {
            Toast.makeText(this, R.string.error_read_config, Toast.LENGTH_SHORT).show();
            Log.e("Pocket Git", "", e2);
        }
    }

    private void executeFetch(final String remote) {
        CredentialStorage.checkRemoteCredentials(this, this.mProject, remote, false, new CredentialStorage.CredentialListener() {
            @Override
            public void credentialsSet() {
                Toast.makeText(FilesActivity.this, getString(R.string.fetch_from, remote), Toast.LENGTH_LONG).show();
                Intent intentFetch = new Intent(FilesActivity.this, GitFetch.class);
                intentFetch.putExtra("id", Integer.toString(FilesActivity.this.mProject.getId()));
                intentFetch.putExtra("remote", remote);
                FilesActivity.this.startService(intentFetch);
            }

            @Override
            public void invalidPrivateKey() {
                Toast.makeText(FilesActivity.this, R.string.error_key_invalid, Toast.LENGTH_LONG).show();
            }
        });
    }

    @SuppressLint({"InflateParams"})
    private void optionPush() {
        try {
            PreferenceManager.getDefaultSharedPreferences(this);
            Repository repository = GitUtils.getRepository(this.mProject);
            StoredConfig config = repository.getConfig();
            List<RemoteConfig> remotes = RemoteConfig.getAllRemoteConfigs(config);
            LayoutInflater inflater = LayoutInflater.from(this);
            View viewRemotes = inflater.inflate(R.layout.dialog_select_remote, null);
            final Spinner spinnerRemotes = (Spinner) viewRemotes.findViewById(R.id.spinner_remotes);
            spinnerRemotes.setAdapter((SpinnerAdapter) new RemoteAdapter(this, remotes));
            if (spinnerRemotes.getCount() == 0) {
                Toast.makeText(this, R.string.message_no_remotes, Toast.LENGTH_SHORT).show();
                return;
            }
            if (spinnerRemotes.getCount() == 1) {
                executePush(remotes.get(0).getName());
                return;
            }
            String currentBranch = repository.getBranch();
            String remote = config.getString("branch", currentBranch, "remote");
            if (remote == null) {
                remote = "origin";
            }
            for (int i = 0; i < remotes.size(); i++) {
                if (remotes.get(i).getName().equals(remote)) {
                    spinnerRemotes.setSelection(i);
                }
            }
            new AppDialog(this)
                    .title(R.string.title_dialog_push)
                    .icon(R.drawable.ic_action_push)
                    .customView(viewRemotes, false)
                    .negativeButton(R.string.button_cancel)
                    .positiveButton(R.string.button_push,
                            () -> executePush(((RemoteConfig) spinnerRemotes.getSelectedItem()).getName()))
                    .show();
        } catch (IOException e) {
            Toast.makeText(this, R.string.error_read_repository_info, Toast.LENGTH_SHORT).show();
            Log.e("Pocket Git", "", e);
        } catch (URISyntaxException e2) {
            Toast.makeText(this, R.string.error_read_config, Toast.LENGTH_SHORT).show();
            Log.e("Pocket Git", "", e2);
        }
    }

    private void executePush(final String remote) {
        CredentialStorage.checkRemoteCredentials(this, this.mProject, remote, true, new CredentialStorage.CredentialListener() {
            @Override
            public void credentialsSet() {
                Toast.makeText(FilesActivity.this, getString(R.string.push_to, remote), Toast.LENGTH_LONG).show();
                Intent intentPush = new Intent(FilesActivity.this, GitPush.class);
                intentPush.putExtra("id", Integer.toString(FilesActivity.this.mProject.getId()));
                intentPush.putExtra("remote", remote);
                intentPush.putExtra("push_tags", false);
                FilesActivity.this.startService(intentPush);
            }

            @Override
            public void invalidPrivateKey() {
                Toast.makeText(FilesActivity.this, R.string.error_key_invalid, Toast.LENGTH_LONG).show();
            }
        });
    }

    @SuppressLint({"InflateParams"})
    private void optionTagPush() {
        try {
            PreferenceManager.getDefaultSharedPreferences(this);
            Repository repository = GitUtils.getRepository(this.mProject);
            StoredConfig config = repository.getConfig();
            List<RemoteConfig> remotes = RemoteConfig.getAllRemoteConfigs(config);
            LayoutInflater inflater = LayoutInflater.from(this);
            View viewRemotes = inflater.inflate(R.layout.dialog_select_remote, null);
            final Spinner spinnerRemotes = (Spinner) viewRemotes.findViewById(R.id.spinner_remotes);
            spinnerRemotes.setAdapter((SpinnerAdapter) new RemoteAdapter(this, remotes));
            if (spinnerRemotes.getCount() == 0) {
                Toast.makeText(this, R.string.message_no_remotes, Toast.LENGTH_SHORT).show();
                return;
            }
            if (spinnerRemotes.getCount() == 1) {
                executePushTags(remotes.get(0).getName());
                return;
            }
            String currentBranch = repository.getBranch();
            String remote = config.getString("branch", currentBranch, "remote");
            if (remote == null) {
                remote = "origin";
            }
            for (int i = 0; i < remotes.size(); i++) {
                if (remotes.get(i).getName().equals(remote)) {
                    spinnerRemotes.setSelection(i);
                }
            }
            new AppDialog(this)
                    .title(R.string.title_dialog_push)
                    .icon(R.drawable.ic_action_push)
                    .customView(viewRemotes, false)
                    .negativeButton(R.string.button_cancel)
                    .positiveButton(R.string.button_push_tags,
                            () -> executePushTags(((RemoteConfig) spinnerRemotes.getSelectedItem()).getName()))
                    .show();
        } catch (IOException e) {
            Toast.makeText(this, R.string.error_read_repository_info, Toast.LENGTH_SHORT).show();
            Log.e("Pocket Git", "", e);
        } catch (URISyntaxException e2) {
            Toast.makeText(this, R.string.error_read_config, Toast.LENGTH_SHORT).show();
            Log.e("Pocket Git", "", e2);
        }
    }

    private void executePushTags(final String remote) {
        CredentialStorage.checkRemoteCredentials(this, this.mProject, remote, true, new CredentialStorage.CredentialListener() {
            @Override
            public void credentialsSet() {
                Toast.makeText(FilesActivity.this, getString(R.string.push_tags_to, remote), Toast.LENGTH_LONG).show();
                Intent intentPush = new Intent(FilesActivity.this, GitPush.class);
                intentPush.putExtra("id", Integer.toString(FilesActivity.this.mProject.getId()));
                intentPush.putExtra("remote", remote);
                intentPush.putExtra("push_tags", true);
                FilesActivity.this.startService(intentPush);
            }

            @Override
            public void invalidPrivateKey() {
                Toast.makeText(FilesActivity.this, R.string.error_key_invalid, Toast.LENGTH_LONG).show();
            }
        });
    }

    private void optionRevert() {
        Project project = mProject;
        new AppDialog(this)
                .title(R.string.action_revert)
                .icon(R.drawable.ic_action_reset)
                .message(R.string.confirm_revert_all)
                .negativeButton(R.string.button_cancel)
                .positiveButton(R.string.button_revert, () -> updateWorkTree(project, R.string.error_update_worktree,
                        () -> lfsRetryMessage(GitUtils.revert(project))))
                .show();
    }

    private void openWorkTreeFile(File path) {
        Project project = mProject;
        runWorkTreeOperation(project, R.string.lfs_download_failed, () -> GitUtils.pendingLfsFile(project, path), pending -> {
            if (!getLifecycle().getCurrentState().isAtLeast(Lifecycle.State.RESUMED)) return;
            if (pending == null) {
                openLocalFile(path);
            } else if (pending.cached()) {
                downloadAndOpen(project, path, pending, null);
            } else {
                boolean confirm = LfsDownloadSettings.needsConfirmation(this, pending.size());
                String message = confirm ? getString(R.string.lfs_download_open_confirm, path.getName(),
                        Formatter.formatFileSize(this, pending.size())) : null;
                chooseLfsRemote(pending.remotes(), R.string.lfs_download_open_title, R.string.button_download_open,
                        message, remote -> downloadAndOpen(project, path, pending, remote));
            }
        }, false);
    }

    private void openLocalFile(File file) {
        try {
            Intent intent = new Intent(Intent.ACTION_VIEW);
            Uri uri = Uri.fromFile(file);
            intent.setDataAndType(uri, getMimeType(uri.toString()));
            startActivity(intent);
        } catch (Exception e) {
            Toast.makeText(this, R.string.error_open_file, Toast.LENGTH_SHORT).show();
            Log.e("PocketGit", "Failed to open file", e);
        }
    }

    private void downloadAndOpen(Project project, File path, PendingFile pending, String remote) {
        Runnable download = () -> runWorkTreeOperation(project, R.string.lfs_download_failed, () -> {
            GitUtils.downloadLfsFile(project, pending, remote);
            return path;
        }, file -> {
            if (getLifecycle().getCurrentState().isAtLeast(Lifecycle.State.RESUMED)) openLocalFile(file);
        }, true);
        if (remote == null) download.run();
        else withLfsCredentials(project, remote, download);
    }

    private void optionDownloadLfs() {
        Project project = mProject;
        runWorkTreeOperation(project, R.string.lfs_download_failed, () -> GitUtils.lfsDownloadRemotes(project),
                remotes -> chooseDownloadRemote(project, remotes, remote ->
                        updateWorkTree(project, R.string.lfs_download_failed, () -> {
                            int count = GitUtils.downloadLfsFiles(project, remote);
                            return count == 0 ? getString(R.string.lfs_download_nothing)
                                    : getString(R.string.lfs_download_finished, count);
                        })), false);
    }

    private void downloadSelectedLfs(List<File> files) {
        Project project = mProject;
        runWorkTreeOperation(project, R.string.lfs_download_failed, () -> GitUtils.pendingLfsFiles(project, files), pending -> {
            if (pending.isEmpty()) {
                showMessage(getString(R.string.lfs_download_selection_nothing), false);
                refreshFiles(false);
                return;
            }
            Consumer<String> download = remote -> updateWorkTree(project, R.string.lfs_download_failed, () -> {
                GitUtils.downloadLfsFiles(project, pending, remote);
                return getString(R.string.lfs_download_finished, pending.size());
            });
            for (PendingFile file : pending) {
                if (!file.cached()) {
                    chooseDownloadRemote(project, file.remotes(), download);
                    return;
                }
            }
            download.accept(null);
        }, false);
    }

    private void chooseDownloadRemote(Project project, List<String> remotes, Consumer<String> download) {
        chooseLfsRemote(remotes, R.string.action_download_lfs, R.string.button_download, null,
                remote -> withLfsCredentials(project, remote, () -> download.accept(remote)));
    }

    private void chooseLfsRemote(List<String> remotes, int title, int button, String message, Consumer<String> ready) {
        if (remotes.size() == 1 && message == null) {
            ready.accept(remotes.get(0));
            return;
        }
        AppDialog dialog = new AppDialog(this).title(title).negativeButton(R.string.button_cancel);
        if (remotes.size() == 1) {
            dialog.message(message).positiveButton(button, () -> ready.accept(remotes.get(0))).show();
            return;
        }
        View form = getLayoutInflater().inflate(R.layout.dialog_select_remote, findViewById(android.R.id.content), false);
        TextView details = form.findViewById(R.id.remote_confirmation);
        if (message != null) {
            details.setText(message);
            details.setVisibility(View.VISIBLE);
        }
        Spinner selector = form.findViewById(R.id.spinner_remotes);
        selector.setAdapter(new ArrayAdapter<>(this, android.R.layout.simple_spinner_dropdown_item, remotes));
        dialog.customView(form, false)
                .positiveButton(button, () -> ready.accept((String) selector.getSelectedItem())).show();
    }

    private void withLfsCredentials(Project project, String remote, Runnable ready) {
        if (!isCurrentProject(project)) return;
        CredentialStorage.checkRemoteCredentials(this, project, remote, false, new CredentialStorage.CredentialListener() {
            @Override public void credentialsSet() {
                if (isCurrentProject(project)) ready.run();
            }

            @Override public void invalidPrivateKey() {
                Toast.makeText(FilesActivity.this, R.string.error_key_invalid, Toast.LENGTH_LONG).show();
            }
        });
    }

    private List<File> selectedFiles() {
        List<File> files = new ArrayList<>();
        for (long position : mListFiles.getCheckedItemIds()) {
            GitFile file = (GitFile) mListFiles.getItemAtPosition((int) position);
            if (!file.isDirectory()) files.add(file.getFile());
        }
        return files;
    }

    private void optionReleaseLfs(List<File> files) {
        if (updatingWorkTree || committing) return;
        Project project = mProject;
        boolean all = files == null;
        int title = all ? R.string.action_release_all_lfs : R.string.action_release_lfs;
        View form = getLayoutInflater().inflate(R.layout.dialog_release_lfs, findViewById(android.R.id.content), false);
        TextView details = form.findViewById(R.id.lfs_release_message);
        details.setText(all ? R.string.lfs_release_all_confirm : R.string.lfs_release_selected_confirm);
        CheckBox cleanCache = form.findViewById(R.id.check_lfs_clean_cache);
        CheckBox skipRemoteCheck = form.findViewById(R.id.check_lfs_skip_remote_check);
        SharedPreferences preferences = PreferenceManager.getDefaultSharedPreferences(this);
        cleanCache.setChecked(preferences.getBoolean(PREF_LFS_RELEASE_CLEAN_CACHE, false));
        skipRemoteCheck.setEnabled(cleanCache.isChecked());
        cleanCache.setOnCheckedChangeListener((button, checked) -> {
            skipRemoteCheck.setEnabled(checked);
            if (!checked) skipRemoteCheck.setChecked(false);
        });
        new AppDialog(this).title(title).customView(form, true)
                .negativeButton(R.string.button_cancel)
                .positiveButton(R.string.button_release, () -> {
                    boolean cleanup = cleanCache.isChecked();
                    boolean skipCheck = cleanup && skipRemoteCheck.isChecked();
                    preferences.edit().putBoolean(PREF_LFS_RELEASE_CLEAN_CACHE, cleanup).apply();
                    if (!cleanup || skipCheck) {
                        releaseLfs(project, files, null, skipCheck);
                        return;
                    }
                    runWorkTreeOperation(project, R.string.lfs_release_failed, () -> GitUtils.lfsDownloadRemotes(project),
                            remotes -> chooseLfsRemote(remotes, title, R.string.button_release, null,
                                    remote -> withLfsCredentials(project, remote, () -> releaseLfs(project, files, remote, false))),
                            false);
                }).show();
    }

    private void releaseLfs(Project project, List<File> files, String cleanupRemote, boolean skipRemoteCheck) {
        updateWorkTree(project, R.string.lfs_release_failed, () -> {
            ReleaseResult result = files == null ? GitUtils.releaseAllLfsFiles(project, cleanupRemote, skipRemoteCheck)
                    : GitUtils.releaseLfsFiles(project, files, cleanupRemote, skipRemoteCheck);
            if (result.files() == 0 && result.cleanedObjects() == 0 && result.keptObjects() == 0) {
                return getString(R.string.lfs_release_nothing);
            }
            if (cleanupRemote == null && !skipRemoteCheck) return getString(R.string.lfs_release_finished, result.files());
            return getString(R.string.lfs_release_cache_finished, result.files(), result.cleanedObjects(), result.keptObjects());
        });
    }

    private String lfsRetryMessage(String warning) {
        return warning == null ? null : getString(R.string.lfs_download_retry_detail, warning);
    }

    private void updateWorkTree(Project project, int errorMessage, Callable<String> operation) {
        runWorkTreeOperation(project, errorMessage, operation, message -> {
            if (message != null) showMessage(message, false);
        }, true);
    }

    private <T> void runWorkTreeOperation(Project project, int errorMessage, Callable<T> operation,
            Consumer<T> completed, boolean refresh) {
        if (updatingWorkTree || committing || !isCurrentProject(project)) return;
        updatingWorkTree = true;
        findViewById(R.id.progress).setVisibility(View.VISIBLE);
        new Thread(() -> {
            Runnable finish;
            try {
                T result = operation.call();
                finish = () -> completed.accept(result);
            } catch (Exception e) {
                Log.e("Pocket Git", "", e);
                String message = getString(errorMessage, e.getMessage());
                finish = () -> showMessage(message, true);
            }
            Runnable deliver = finish;
            runOnUiThread(() -> {
                updatingWorkTree = false;
                if (mFilesTask == null && !isFinishing() && !isDestroyed()) {
                    findViewById(R.id.progress).setVisibility(View.GONE);
                }
                if (!isCurrentProject(project)) return;
                deliver.run();
                if (refresh) refreshFiles(false);
            });
        }, "Git work tree").start();
    }

    private boolean isCurrentProject(Project project) {
        return !isFinishing() && !isDestroyed() && mProject != null && project != null
                && mProject.getId() == project.getId() && mProject.getLocalPath().equals(project.getLocalPath());
    }

    @SuppressLint({"InflateParams"})
    private void optionNewFile() {
        LayoutInflater inflater = LayoutInflater.from(this);
        final View dialogFileName = inflater.inflate(R.layout.dialog_single_input, null);
        TextView content = (TextView) dialogFileName.findViewById(R.id.text_content);
        content.setText(R.string.hint_new_file);
        new AppDialog(this)
                .title(R.string.title_new_file)
                .icon(R.drawable.ic_action_add_file)
                .customView(dialogFileName, false)
                .negativeButton(R.string.button_cancel)
                .positiveButton(R.string.button_create, () -> {
                    EditText input = dialogFileName.findViewById(R.id.text_input);
                    try {
                        if (new File(mCurrentFolder, input.getText().toString().trim()).createNewFile()) {
                            Toast.makeText(this, R.string.message_file_created, Toast.LENGTH_SHORT).show();
                        } else {
                            Toast.makeText(this, R.string.error_create_file, Toast.LENGTH_SHORT).show();
                        }
                    } catch (IOException e) {
                        Toast.makeText(this, R.string.error_create_file, Toast.LENGTH_SHORT).show();
                    }
                    refreshFiles(false);
                })
                .show();
    }

    @SuppressLint({"InflateParams"})
    private void optionNewFolder() {
        LayoutInflater inflater = LayoutInflater.from(this);
        final View dialogFolderName = inflater.inflate(R.layout.dialog_single_input, null);
        TextView content = (TextView) dialogFolderName.findViewById(R.id.text_content);
        content.setText(R.string.hint_new_folder);
        new AppDialog(this)
                .title(R.string.title_new_folder)
                .icon(R.drawable.ic_action_add_folder)
                .customView(dialogFolderName, false)
                .negativeButton(R.string.button_cancel)
                .positiveButton(R.string.button_create, () -> {
                    EditText input = dialogFolderName.findViewById(R.id.text_input);
                    if (new File(mCurrentFolder, input.getText().toString().trim()).mkdir()) {
                        Toast.makeText(this, R.string.message_folder_created, Toast.LENGTH_SHORT).show();
                        mCurrentFolder = new File(mCurrentFolder, input.getText().toString());
                    } else {
                        Toast.makeText(this, R.string.error_create_folder, Toast.LENGTH_SHORT).show();
                    }
                    refreshFiles(false);
                })
                .show();
    }

    private void optionDeleteBranch() {
        try {
            Repository repository = getRepository(this.mProject);
            String currentBranch = repository.getFullBranch();
            ListBranchCommand branchList = new Git(repository).branchList();
            if (((SwitchCompat) findViewById(R.id.toggle_remote)).isChecked()) {
                branchList.setListMode(ListBranchCommand.ListMode.REMOTE);
            }
            List<Ref> branches = branchList.call();
            List<Ref> selectableBranches = new ArrayList<>();
            for (Ref ref : branches) {
                if (!ref.getName().equals("HEAD") && !ref.getName().equals(currentBranch)) {
                    selectableBranches.add(ref);
                }
            }
            repository.close();
            if (selectableBranches.size() == 0) {
                Toast.makeText(this, R.string.message_no_other_branches, Toast.LENGTH_SHORT).show();
                return;
            }
            BranchArrayAdapter adapter = new BranchArrayAdapter(this, selectableBranches);
            new AppDialog(this)
                    .title(R.string.title_select_delete_branch)
                    .icon(R.drawable.ic_action_delete_branch)
                    .list(adapter, position -> actionDeleteBranch(
                            Collections.singleton(adapter.getItem(position).getName()), R.string.label_branches))
                    .negativeButton(R.string.button_cancel)
                    .show();
        } catch (Exception e) {
            Log.e("Pocket Git", "", e);
        }
    }

    private void actionDeleteBranch(final Set<String> names, int typeLabel) {
        String type = getString(typeLabel);
        String confirmation = names.size() == 1
                ? getString(R.string.confirm_delete_ref, type, names.iterator().next())
                : getString(R.string.confirm_delete_refs, names.size(), type);
        new AppDialog(this)
                .title(getString(R.string.delete_ref_title, type))
                .icon(R.drawable.ic_action_delete_branch)
                .message(confirmation)
                .negativeButton(R.string.button_cancel)
                .positiveButton(R.string.button_delete, () -> {
                    try {
                        Repository repository = getRepository(mProject);
                        DeleteBranchCommand delete = new Git(repository).branchDelete();
                        delete.setBranchNames(names.toArray(new String[0]));
                        delete.setForce(true);
                        delete.call();
                        repository.close();
                        Toast.makeText(this, getString(R.string.message_refs_deleted, type), Toast.LENGTH_SHORT).show();
                        initializeBranches();
                    } catch (Exception e) {
                        Toast.makeText(this, getString(R.string.error_delete_detail, e.getMessage()), Toast.LENGTH_SHORT).show();
                        Log.e("Pocket Git", "", e);
                    }
                })
                .show();
    }

    private void optionMerge() {
        Project project = mProject;
        withSigningKey(project, () -> showMerge(project));
    }

    private void showMerge(Project project) {
        new MergeDialog(this).showDialog(project, new MergeDialog.MergeListener() {
            @Override
            public void mergeResult(MergeResult result) {
                MergeResult.MergeStatus status = result.getMergeStatus();
                int message = switch (status) {
                    case FAST_FORWARD -> R.string.merge_fast_forward;
                    case FAST_FORWARD_SQUASHED -> R.string.merge_fast_forward_squashed;
                    case ALREADY_UP_TO_DATE -> R.string.merge_up_to_date;
                    case FAILED -> R.string.merge_failed;
                    case MERGED -> R.string.merge_finished;
                    case MERGED_SQUASHED -> R.string.merge_squashed;
                    case MERGED_SQUASHED_NOT_COMMITTED -> R.string.merge_squashed_uncommitted;
                    case CONFLICTING -> R.string.merge_conflicting;
                    case ABORTED -> R.string.merge_aborted;
                    case MERGED_NOT_COMMITTED -> R.string.merge_uncommitted;
                    case NOT_SUPPORTED -> R.string.merge_unsupported;
                    case CHECKOUT_CONFLICT -> R.string.merge_checkout_conflict;
                };
                showMessage(getString(message), !status.isSuccessful());
                refreshFiles(false);
            }

            @Override
            public void mergeFailed(Exception e) {
                Toast.makeText(FilesActivity.this, getString(R.string.error_merge_detail, e.getMessage()), Toast.LENGTH_SHORT).show();
            }
        });
    }

    @SuppressLint({"InflateParams"})
    private void commit() {
        if (committing || updatingWorkTree) return;
        String author, email;
        try (Repository repository = GitUtils.getRepository(mProject)) {
            StoredConfig config = repository.getConfig();
            author = mProject.author(config.getString("user", null, "name"));
            email = mProject.email(config.getString("user", null, "email"));
        } catch (IOException e) {
            Toast.makeText(this, R.string.error_read_repository, Toast.LENGTH_LONG).show();
            return;
        }
        if (author.trim().equals("") || email.trim().equals("")) {
            LayoutInflater inflater = LayoutInflater.from(this);
            View dialogAuthor = inflater.inflate(R.layout.dialog_author, null);
            final EditText editAuthor = (EditText) dialogAuthor.findViewById(R.id.text_author);
            editAuthor.setText(author);
            editAuthor.setEnabled(author.isEmpty());
            final EditText editEmail = (EditText) dialogAuthor.findViewById(R.id.text_email);
            editEmail.setText(email);
            editEmail.setEnabled(email.isEmpty());
            new AppDialog(this)
                    .title(R.string.title_author_data)
                    .icon(R.drawable.ic_author)
                    .customView(dialogAuthor, false)
                    .negativeButton(R.string.button_cancel)
                    .positiveButton(R.string.button_save, () -> {
                        String name = editAuthor.getText().toString().trim();
                        String address = editEmail.getText().toString().trim();
                        if (name.isEmpty() || address.isEmpty()) {
                            Toast.makeText(this, name.isEmpty() ? R.string.error_author_required : R.string.error_email_required,
                                    Toast.LENGTH_LONG).show();
                            return;
                        }
                        try (Repository repo = GitUtils.getRepository(mProject)) {
                            StoredConfig config = repo.getConfig();
                            if (author.isEmpty()) config.setString("user", null, "name", name);
                            if (email.isEmpty()) config.setString("user", null, "email", address);
                            config.save();
                        } catch (IOException e) {
                            Toast.makeText(this, R.string.error_save_config, Toast.LENGTH_LONG).show();
                            return;
                        }
                        commit();
                    })
                    .show();
            return;
        }
        LayoutInflater inflater2 = LayoutInflater.from(this);
        final View dialogCommit = inflater2.inflate(R.layout.dialog_commit, null);
        final ListView listStaged = (ListView) dialogCommit.findViewById(R.id.list_staged);
        listStaged.setAdapter((ListAdapter) new GitFileAdapter(this, getStagedChanges()));
        new AppDialog(this)
                .title(R.string.title_commit)
                .customView(dialogCommit, false)
                .negativeButton(R.string.button_cancel)
                .positiveButton(R.string.button_ok, () -> {
                    String message = ((TextView) dialogCommit.findViewById(R.id.text_message)).getText().toString();
                    Project project = mProject;
                    withSigningKey(project, () -> saveCommit(project, message));
                })
                .show();
        listStaged.setOnItemClickListener(new AdapterView.OnItemClickListener() {
            @Override
            public void onItemClick(AdapterView<?> parent, View view, int position, long id) {
                GitFile file = (GitFile) listStaged.getItemAtPosition(position);
                if (file.isDiffable()) {
                    FilesActivity.this.actionDiffFile(file);
                }
            }
        });
    }

    private void withSigningKey(Project project, Runnable ready) {
        if (project.getSigningKey() == null) ready.run();
        else CredentialStorage.unlockKey(this, project.getSigningKey(), ready,
                () -> Toast.makeText(this, R.string.error_key_invalid, Toast.LENGTH_LONG).show());
    }

    private void saveCommit(Project project, String message) {
        if (committing || updatingWorkTree) return;
        committing = true;
        new Thread(() -> {
            String error = null;
            try {
                GitUtils.commit(project, message);
            } catch (Exception e) {
                error = getString(R.string.error_commit_detail, e.getMessage());
            }
            String result = error;
            runOnUiThread(() -> {
                committing = false;
                if (isFinishing() || isDestroyed()) return;
                if (result != null) Toast.makeText(this, result, Toast.LENGTH_LONG).show();
                refreshFiles(false);
            });
        }, "Git commit").start();
    }

    private List<GitFile> getStagedChanges() {
        ArrayList<GitFile> result = new ArrayList<>();
        if (this.mStatus != null) {
            for (String file : this.mStatus.getAdded()) {
                result.add(new GitFile(new File(this.mProject.getLocalPath(), file), "added"));
            }
            for (String file2 : this.mStatus.getRemoved()) {
                result.add(new GitFile(new File(this.mProject.getLocalPath(), file2), "removed"));
            }
            for (String file3 : this.mStatus.getChanged()) {
                result.add(new GitFile(new File(this.mProject.getLocalPath(), file3), "changed"));
            }
        }
        return result;
    }

    @Override
    public boolean onCreateOptionsMenu(Menu menu) {
        MenuInflater inflater = getMenuInflater();
        inflater.inflate(R.menu.file_activity_actions, menu);
        SearchManager manager = (SearchManager) getSystemService(SEARCH_SERVICE);
        SearchView search = (SearchView) menu.findItem(R.id.search_view).getActionView();
        search.setInputType(145);
        FontUtils.setRobotoFont(this, search);
        search.setSearchableInfo(manager.getSearchableInfo(getComponentName()));
        search.setOnQueryTextListener(new SearchView.OnQueryTextListener() {
            @Override
            public boolean onQueryTextSubmit(String query) {
                mFileQuery = query;
                refreshFiles(true);
                return true;
            }

            @Override
            public boolean onQueryTextChange(String query) {
                if (!mFileQuery.equals(query)) {
                    mFileQuery = query;
                    refreshFiles(true);
                }
                return true;
            }
        });
        return super.onCreateOptionsMenu(menu);
    }

    private void actionUnstage() {
        List<GitFile> filesToUnstage = new ArrayList<>();
        for (int i = 0; i < this.mListFiles.getCheckedItemCount(); i++) {
            GitFile file = (GitFile) this.mListFiles.getItemAtPosition((int) this.mListFiles.getCheckedItemIds()[i]);
            if (file.isUnstageable()) {
                filesToUnstage.add(file);
            }
        }
        try {
            GitUtils.unstageFiles(this.mProject, filesToUnstage);
        } catch (Exception e) {
            Log.e("Pocket Git", "", e);
        }
        refreshFiles(false);
    }

    private void actionStage() {
        List<GitFile> filesToStage = new ArrayList<>();
        for (int i = 0; i < this.mListFiles.getCheckedItemCount(); i++) {
            GitFile file = (GitFile) this.mListFiles.getItemAtPosition((int) this.mListFiles.getCheckedItemIds()[i]);
            if (file.isStageable()) {
                filesToStage.add(file);
            }
        }
        Project project = mProject;
        updateWorkTree(project, R.string.error_update_worktree, () -> {
            GitUtils.stageFiles(project, filesToStage);
            return null;
        });
    }

    protected void actionRevertFiles() {
        List<GitFile> toRevert = new ArrayList<>();
        for (int i = 0; i < this.mListFiles.getCheckedItemCount(); i++) {
            GitFile file = (GitFile) this.mListFiles.getItemAtPosition((int) this.mListFiles.getCheckedItemIds()[i]);
            if (file.isRevertable()) {
                toRevert.add(file);
            }
        }
        Project project = mProject;
        updateWorkTree(project, R.string.error_update_worktree, () -> lfsRetryMessage(GitUtils.revertFiles(project, toRevert)));
    }

    protected void actionDeleteFiles() {
        final List<File> toDelete = new ArrayList<>();
        for (int i = 0; i < this.mListFiles.getCheckedItemCount(); i++) {
            GitFile file = (GitFile) this.mListFiles.getItemAtPosition((int) this.mListFiles.getCheckedItemIds()[i]);
            toDelete.add(file.getFile());
        }
        new AppDialog(this)
                .title(R.string.title_delete_files)
                .message(R.string.confirm_delete_files)
                .negativeButton(R.string.button_cancel)
                .positiveButton(R.string.button_delete, () -> {
                    for (File file : toDelete) {
                        try {
                            FileUtils.deleteTree(file);
                        } catch (Exception e) {
                            Log.e("Pocket Git", "", e);
                        }
                    }
                    refreshFiles(false);
                })
                .show();
    }

    protected void actionRemoveFiles() {
        List<GitFile> filesToDelete = new ArrayList<>();
        for (int i = 0; i < this.mListFiles.getCheckedItemCount(); i++) {
            GitFile file = (GitFile) this.mListFiles.getItemAtPosition((int) this.mListFiles.getCheckedItemIds()[i]);
            filesToDelete.add(file);
        }
        try {
            GitUtils.removeFiles(this.mProject, filesToDelete);
        } catch (Exception e) {
            Log.e("Pocket Git", "", e);
        }
        refreshFiles(false);
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        if (resultCode == 1) {
            String commit = data.getStringExtra("commit");
            actionCheckoutLocal(commit);
        }
        super.onActivityResult(requestCode, resultCode, data);
    }

    private void showMessage(String message, boolean error) {
        if (error) {
            showSnackBar(findViewById(R.id.list_files), message, -1);
        } else {
            showErrorSnackBar(findViewById(R.id.list_files), message);
        }
    }

    @Override
    public boolean onPrepareOptionsMenu(Menu menu) {
        updateFileMenu(menu);
        return super.onPrepareOptionsMenu(menu);
    }

    private void updateFileMenu(Menu menu) {
        if (this.mStatus != null) {
            if (!this.mStatus.getAdded().isEmpty() || !this.mStatus.getChanged().isEmpty() || !this.mStatus.getRemoved().isEmpty()) {
                if (this.mCommitFAB.getVisibility() == View.GONE) {
                    this.mCommitFAB.setAnimation(AnimationUtils.loadAnimation(this, androidx.appcompat.R.anim.abc_slide_in_bottom));
                }
                this.mCommitFAB.setVisibility(View.VISIBLE);
            } else {
                if (this.mCommitFAB.getVisibility() == View.VISIBLE) {
                    this.mCommitFAB.setAnimation(AnimationUtils.loadAnimation(this, androidx.appcompat.R.anim.abc_slide_out_bottom));
                }
                this.mCommitFAB.setVisibility(View.GONE);
            }
            if (!this.mStatus.getModified().isEmpty() || !this.mStatus.getAdded().isEmpty() || !this.mStatus.getChanged().isEmpty() || !this.mStatus.getRemoved().isEmpty()) {
                menu.findItem(R.id.action_revert).setVisible(true);
            } else {
                menu.findItem(R.id.action_revert).setVisible(false);
            }
        }
        menu.findItem(R.id.action_push).setTitle(getString(R.string.action_push) + (this.mCountAhead > 0 ? " (" + this.mCountAhead + ")" : ""));
        menu.findItem(R.id.action_pull).setTitle(getString(R.string.action_pull) + (this.mCountBehind > 0 ? " (" + this.mCountBehind + ")" : ""));
    }

    @Override
    protected void onUpdateData(Intent intent) {
        super.onUpdateData(intent);
        if (intent.getStringExtra("type").equals("PULL_COMPLETED")) {
            initializeBranches();
            refreshFiles(false);
        }
        if (intent.getStringExtra("type").equals("PUSH_COMPLETED")) {
            refreshFiles(true);
        }
        if (intent.getStringExtra("type").equals("FECTH_COMPLETED")) {
            refreshFiles(true);
        }
    }
}
