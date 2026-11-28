package com.Sonic853.OpenGit.activities;

import android.annotation.SuppressLint;
import android.content.Intent;
import android.os.Bundle;
import android.os.Environment;
import androidx.appcompat.widget.Toolbar;
import android.view.LayoutInflater;
import android.view.Menu;
import android.view.MenuInflater;
import android.view.MenuItem;
import android.view.View;
import android.widget.AdapterView;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ListAdapter;
import android.widget.ListView;
import android.widget.TextView;
import com.Sonic853.OpenGit.R;
import com.Sonic853.OpenGit.adapters.FolderAdapter;
import com.Sonic853.OpenGit.dialogs.AppDialog;
import java.io.File;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;

public class PickerActivity extends UpdatableActivity {
    private static final String STATE_CURRENT_FOLDER = "current_folder";
    protected static final int RESULT_CANCELED = 2;
    protected static final int RESULT_SELECTED = 1;
    public static final int SELECT_FILE = 2;
    public static final int SELECT_FOLDER = 1;
    private File mCurrentFolder;
    private int mRequestCode;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_folder);
        Toolbar toolbar = (Toolbar) findViewById(R.id.action_bar);
        setSupportActionBar(toolbar);
        this.mRequestCode = getIntent().getIntExtra("request_code", 1);
        if (this.mRequestCode == 2) {
            getSupportActionBar().setTitle(R.string.title_activity_file_picker);
        }
        String localPath = getIntent().getStringExtra("local_path");
        if (savedInstanceState != null) {
            localPath = savedInstanceState.getString(STATE_CURRENT_FOLDER, localPath);
        }
        if (localPath != null && new File(localPath).isDirectory()) {
            this.mCurrentFolder = new File(localPath);
        }
        if (this.mCurrentFolder == null) {
            this.mCurrentFolder = Environment.getExternalStorageDirectory();
        }
        final ListView listFolders = (ListView) findViewById(R.id.list_folders);
        refreshFiles(listFolders);
        listFolders.setOnItemClickListener(new AdapterView.OnItemClickListener() {
            @Override
            public void onItemClick(AdapterView<?> parent, View view, int position, long id) {
                File selected = (File) listFolders.getItemAtPosition(position);
                if (selected.isDirectory()) {
                    PickerActivity.this.mCurrentFolder = selected;
                    PickerActivity.this.refreshFiles(listFolders);
                } else if (PickerActivity.this.mRequestCode == 2) {
                    Intent intent = new Intent();
                    intent.putExtra("selected_file", selected.getAbsolutePath());
                    PickerActivity.this.setResult(1, intent);
                    PickerActivity.this.finish();
                }
            }
        });
        Button buttonCancel = (Button) findViewById(R.id.button_cancel);
        buttonCancel.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View arg0) {
                PickerActivity.this.setResult(2);
                PickerActivity.this.finish();
            }
        });
        Button buttonSelect = (Button) findViewById(R.id.button_select);
        if (this.mRequestCode == 1) {
            buttonSelect.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View arg0) {
                    Intent intent = new Intent();
                    intent.putExtra("selected_folder", PickerActivity.this.mCurrentFolder.getAbsolutePath());
                    PickerActivity.this.setResult(1, intent);
                    PickerActivity.this.finish();
                }
            });
        } else {
            buttonSelect.setVisibility(View.GONE);
        }
        LinearLayout parentFolder = (LinearLayout) findViewById(R.id.parent_folder);
        parentFolder.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                PickerActivity.this.mCurrentFolder = PickerActivity.this.mCurrentFolder.getParentFile();
                PickerActivity.this.refreshFiles(listFolders);
            }
        });
        getSupportActionBar().setDisplayHomeAsUpEnabled(true);
    }

    @Override
    protected void onSaveInstanceState(Bundle outState) {
        super.onSaveInstanceState(outState);
        outState.putString(STATE_CURRENT_FOLDER, mCurrentFolder.getAbsolutePath());
    }

    private void refreshFiles(ListView listFolders) {
        listFolders.setAdapter((ListAdapter) new FolderAdapter(this, getFolders(this.mCurrentFolder)));
        File parentFolder = this.mCurrentFolder.getParentFile();
        if (parentFolder != null) {
            findViewById(R.id.parent_folder).setVisibility(View.VISIBLE);
            ((TextView) findViewById(R.id.parent_name)).setText(parentFolder.getName().equals("") ? "/" : parentFolder.getName());
        } else {
            findViewById(R.id.parent_folder).setVisibility(View.GONE);
        }
    }

    private List<File> getFolders(File folder) {
        File[] files = folder.listFiles();
        List<File> folders = new ArrayList<>();
        if (files != null) {
            for (File file : files) {
                if (file.isDirectory() || this.mRequestCode == 2) {
                    folders.add(file);
                }
            }
        }
        Collections.sort(folders, new Comparator<File>() {
            @Override
            public int compare(File lhs, File rhs) {
                if (lhs.isDirectory() && !rhs.isDirectory()) {
                    return -1;
                }
                if (lhs.isDirectory() || !rhs.isDirectory()) {
                    return lhs.compareTo(rhs);
                }
                return 1;
            }
        });
        return folders;
    }

    @Override
    public boolean onCreateOptionsMenu(Menu menu) {
        MenuInflater inflater = getMenuInflater();
        inflater.inflate(R.menu.folder_activity_actions, menu);
        return super.onCreateOptionsMenu(menu);
    }

    @Override
    @SuppressLint({"InflateParams"})
    public boolean onOptionsItemSelected(MenuItem item) {
        if (item.getItemId() == android.R.id.home) {
            finish();
        }
        if (item.getItemId() == R.id.action_new_folder) {
            LayoutInflater inflater = LayoutInflater.from(this);
            final View dialogCreateFolder = inflater.inflate(R.layout.dialog_single_input, null);
            TextView content = (TextView) dialogCreateFolder.findViewById(R.id.text_content);
            content.setText(R.string.hint_new_folder);
            new AppDialog(this)
                    .title(R.string.title_new_folder)
                    .icon(R.drawable.ic_folder)
                    .customView(dialogCreateFolder, false)
                    .negativeButton(R.string.button_cancel)
                    .positiveButton(R.string.button_create, () -> {
                        ListView listFolders = findViewById(R.id.list_folders);
                        EditText input = dialogCreateFolder.findViewById(R.id.text_input);
                        File newFolder = new File(mCurrentFolder, input.getText().toString().trim());
                        newFolder.mkdir();
                        if (newFolder.exists()) {
                            mCurrentFolder = newFolder;
                            refreshFiles(listFolders);
                        }
                    })
                    .show();
        }
        return super.onOptionsItemSelected(item);
    }
}
