package com.Sonic853.OpenGit.activities;

import android.content.Intent;
import android.os.Bundle;
import android.os.Environment;
import android.preference.PreferenceManager;
import androidx.appcompat.widget.Toolbar;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.Menu;
import android.view.MenuInflater;
import android.view.MenuItem;
import android.view.View;
import android.widget.AdapterView;
import android.widget.ArrayAdapter;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.Spinner;
import android.widget.SpinnerAdapter;
import android.widget.Toast;
import com.Sonic853.OpenGit.R;
import com.Sonic853.OpenGit.data.Project;
import com.Sonic853.OpenGit.dialogs.AppDialog;
import com.jcraft.jsch.JSch;
import com.jcraft.jsch.JSchException;
import com.jcraft.jsch.KeyPair;
import java.io.File;

public class ProjectActivity extends UpdatableActivity {
    public static final int ACTION_CREATE = 1;
    public static final int ACTION_EDIT = 2;
    public static final int RESULT_CANCEL = 2;
    public static final int RESULT_SAVE = 1;
    private String mOriginalId;
    private TextWatcher mTextWatcher;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_project);
        Toolbar toolbar = (Toolbar) findViewById(R.id.action_bar);
        setSupportActionBar(toolbar);
        String sdcard = Environment.getExternalStorageDirectory().getAbsolutePath();
        final String defaultPath = PreferenceManager.getDefaultSharedPreferences(this).getString("pref_default_directory", sdcard + "/Git");
        final EditText localPath = (EditText) findViewById(R.id.edit_local_path);
        localPath.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View arg0) {
                Intent intent = new Intent(ProjectActivity.this, PickerActivity.class);
                String initialPath = localPath.getText().toString();
                if (initialPath.trim().equals("")) {
                    initialPath = defaultPath;
                }
                intent.putExtra("local_path", initialPath);
                intent.putExtra("request_code", 1);
                ProjectActivity.this.startActivityForResult(intent, 1);
            }
        });
        EditText privateKey = (EditText) findViewById(R.id.edit_private_key);
        privateKey.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View arg0) {
                Intent intent = new Intent(ProjectActivity.this, PickerActivity.class);
                intent.putExtra("request_code", 2);
                ProjectActivity.this.startActivityForResult(intent, 2);
            }
        });
        Spinner spinnerAuthentication = (Spinner) findViewById(R.id.spinner_authentication);
        spinnerAuthentication.setAdapter((SpinnerAdapter) ArrayAdapter.createFromResource(this, R.array.values_authentication, android.R.layout.simple_spinner_dropdown_item));
        spinnerAuthentication.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
            @Override
            public void onItemSelected(AdapterView<?> arg0, View arg1, int arg2, long arg3) {
                ProjectActivity.this.updateAuthentication();
            }

            @Override
            public void onNothingSelected(AdapterView<?> arg0) {
            }
        });
        ((EditText) findViewById(R.id.edit_url)).addTextChangedListener(new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int start, int count, int after) {
            }

            @Override
            public void onTextChanged(CharSequence s, int start, int before, int count) {
            }

            @Override
            public void afterTextChanged(Editable s) {
                ProjectActivity.this.updateAuthentication();
            }
        });
        updateAuthentication();
        this.mOriginalId = getIntent().getStringExtra("id");
        if (this.mOriginalId != null) {
            getSupportActionBar().setSubtitle(R.string.title_edit);
        } else {
            getSupportActionBar().setSubtitle(R.string.button_create);
        }
        if (getIntent().getStringExtra("name") != null) {
            ((EditText) findViewById(R.id.edit_name)).setText(getIntent().getStringExtra("name"));
        }
        if (getIntent().getStringExtra("url") != null) {
            ((EditText) findViewById(R.id.edit_url)).setText(getIntent().getStringExtra("url"));
        }
        if (getIntent().getStringExtra("local_path") != null) {
            ((EditText) findViewById(R.id.edit_local_path)).setText(getIntent().getStringExtra("local_path"));
        }
        ((Spinner) findViewById(R.id.spinner_authentication)).setSelection(getIntent().getIntExtra("authentication", 0));
        if (getIntent().getStringExtra("username") != null) {
            ((EditText) findViewById(R.id.edit_username)).setText(getIntent().getStringExtra("username"));
        }
        if (getIntent().getStringExtra("password") != null) {
            ((EditText) findViewById(R.id.edit_password)).setText(getIntent().getStringExtra("password"));
        }
        if (getIntent().getStringExtra("privatekey") != null) {
            ((EditText) findViewById(R.id.edit_private_key)).setText(getIntent().getStringExtra("privatekey"));
        }
        ((EditText) findViewById(R.id.edit_name)).addTextChangedListener(new TextWatcher() {
            boolean matches = false;

            @Override
            public void onTextChanged(CharSequence s, int start, int before, int count) {
            }

            @Override
            public void beforeTextChanged(CharSequence s, int start, int count, int after) {
                this.matches = localPath.getText().toString().trim().equals("") || localPath.getText().toString().trim().equals(new File(new StringBuilder().append(defaultPath.trim()).append("/").append((Object) s).toString()).getAbsolutePath());
            }

            @Override
            public void afterTextChanged(Editable s) {
                if (this.matches) {
                    localPath.setText(new File(defaultPath + "/" + s.toString().trim()).getAbsolutePath());
                }
            }
        });
        getSupportActionBar().setDisplayHomeAsUpEnabled(true);
    }

    @Override
    protected void onResume() {
        EditText editName = (EditText) findViewById(R.id.edit_name);
        EditText editUsername = (EditText) findViewById(R.id.edit_username);
        this.mTextWatcher = new TextWatcher() {
            @Override
            public void onTextChanged(CharSequence s, int start, int before, int count) {
                ProjectActivity.this.calculateErrors();
            }

            @Override
            public void beforeTextChanged(CharSequence s, int start, int count, int after) {
            }

            @Override
            public void afterTextChanged(Editable s) {
            }
        };
        editName.addTextChangedListener(this.mTextWatcher);
        editUsername.addTextChangedListener(this.mTextWatcher);
        super.onResume();
    }

    @Override
    protected void onPause() {
        EditText editName = (EditText) findViewById(R.id.edit_name);
        EditText editUsername = (EditText) findViewById(R.id.edit_username);
        editName.removeTextChangedListener(this.mTextWatcher);
        editUsername.removeTextChangedListener(this.mTextWatcher);
        super.onPause();
    }

    private void calculateErrors() {
        EditText editName = (EditText) findViewById(R.id.edit_name);
        EditText editUsername = (EditText) findViewById(R.id.edit_username);
        EditText editUrl = (EditText) findViewById(R.id.edit_url);
        EditText localPath = (EditText) findViewById(R.id.edit_local_path);
        EditText privateKey = (EditText) findViewById(R.id.edit_private_key);
        if (editName.getText().toString().trim().equals("")) {
            editName.setError(getString(R.string.error_name_required));
        } else {
            editName.setError(null);
        }
        if (editUrl.getText().toString().trim().equals("")) {
            editUrl.setError(getString(R.string.error_url_required));
        } else {
            editUrl.setError(null);
        }
        editUsername.setError(null);
        if (editUsername.getText().toString().trim().equals("")) {
            editUsername.setError(getString(R.string.error_username_required));
        } else {
            editUsername.setError(null);
        }
        localPath.setError(getLocalPathError(localPath.getText().toString().trim()));
        privateKey.setError(getPrivateKeyError(privateKey.getText().toString().trim()));
    }

    private String getLocalPathError(String localPath) {
        if (localPath.equals("")) {
            return getString(R.string.error_path_required);
        }
        File localPathFile = new File(localPath);
        if (localPathFile.exists() && !localPathFile.isDirectory()) {
            return getString(R.string.error_path_not_directory);
        }
        return null;
    }

    private String getPrivateKeyError(String privateKey) {
        if (privateKey.equals("")) {
            return getString(R.string.error_key_required);
        }
        File localPrivateKeyFile = new File(privateKey);
        if (!localPrivateKeyFile.exists()) {
            return getString(R.string.error_key_not_found);
        }
        if (localPrivateKeyFile.isDirectory()) {
            return getString(R.string.error_key_not_file);
        }
        try {
            JSch jsch = new JSch();
            KeyPair.load(jsch, localPrivateKeyFile.getAbsolutePath());
            return null;
        } catch (JSchException e) {
            return getString(R.string.error_key_invalid);
        }
    }

    protected void updateAuthentication() {
        Spinner spinnerAuthentication = (Spinner) findViewById(R.id.spinner_authentication);
        EditText editUrl = (EditText) findViewById(R.id.edit_url);
        int selected = (int) spinnerAuthentication.getSelectedItemId();
        int passwordVisibility = selected == Project.PASSWORD ? View.VISIBLE : View.GONE;
        int usernameVisibility = editUrl.getText().toString().contains("@") ? View.GONE : passwordVisibility;
        int keyVisibility = selected == Project.PRIVATE_KEY ? View.VISIBLE : View.GONE;
        findViewById(R.id.label_username).setVisibility(usernameVisibility);
        findViewById(R.id.edit_username).setVisibility(usernameVisibility);
        findViewById(R.id.label_password).setVisibility(passwordVisibility);
        findViewById(R.id.edit_password).setVisibility(passwordVisibility);
        findViewById(R.id.label_private_key).setVisibility(keyVisibility);
        findViewById(R.id.edit_private_key).setVisibility(keyVisibility);
    }

    private void createResult() {
        EditText editName = (EditText) findViewById(R.id.edit_name);
        EditText editLocalPath = (EditText) findViewById(R.id.edit_local_path);
        Spinner spinnerAuthentication = (Spinner) findViewById(R.id.spinner_authentication);
        EditText editUsername = (EditText) findViewById(R.id.edit_username);
        EditText editPrivateKey = (EditText) findViewById(R.id.edit_private_key);
        EditText editPassword = (EditText) findViewById(R.id.edit_password);
        Intent intent = new Intent();
        intent.putExtra("id", this.mOriginalId);
        intent.putExtra("name", editName.getText().toString().trim());
        intent.putExtra("url", ((EditText) findViewById(R.id.edit_url)).getText().toString());
        intent.putExtra("local_path", editLocalPath.getText().toString().trim());
        intent.putExtra("authentication", spinnerAuthentication.getSelectedItemPosition());
        intent.putExtra("username", editUsername.getText().toString());
        intent.putExtra("password", editPassword.getText().toString());
        intent.putExtra("privatekey", editPrivateKey.getText().toString());
        setResult(1, intent);
    }

    private String getErrorMessage() {
        LinearLayout layout = (LinearLayout) findViewById(R.id.layout_project);
        for (int index = 0; index < layout.getChildCount(); index++) {
            if (layout.getChildAt(index) instanceof EditText) {
                EditText edit = (EditText) layout.getChildAt(index);
                if (edit.getError() != null && edit.getVisibility() == View.VISIBLE) {
                    return edit.getError().toString();
                }
            }
        }
        return null;
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == 1 && resultCode == 1) {
            EditText localPath = (EditText) findViewById(R.id.edit_local_path);
            localPath.setText(data.getStringExtra("selected_folder"));
            calculateErrors();
        }
        if (requestCode == 2 && resultCode == 1) {
            EditText privateKey = (EditText) findViewById(R.id.edit_private_key);
            privateKey.setText(data.getStringExtra("selected_file"));
            calculateErrors();
        }
    }

    @Override
    public boolean onCreateOptionsMenu(Menu menu) {
        MenuInflater inflater = getMenuInflater();
        inflater.inflate(R.menu.save_cancel_actions, menu);
        return super.onCreateOptionsMenu(menu);
    }

    @Override
    public boolean onOptionsItemSelected(MenuItem item) {
        switch (item.getItemId()) {
            case android.R.id.home:
            case R.id.action_cancel:
                cancel();
                break;
            case R.id.action_save:
                calculateErrors();
                String error = getErrorMessage();
                if (error == null) {
                    createResult();
                    finish();
                    break;
                } else {
                    Toast.makeText(this, error, Toast.LENGTH_SHORT).show();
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
                .positiveButton(R.string.button_close, () -> {
                    setResult(2);
                    finish();
                })
                .show();
    }
}
