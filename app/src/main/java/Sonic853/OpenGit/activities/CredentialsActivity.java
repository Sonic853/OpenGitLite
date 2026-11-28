package com.Sonic853.OpenGit.activities;

import android.annotation.SuppressLint;
import android.content.Intent;
import android.database.SQLException;
import android.os.Bundle;
import android.text.InputType;
import android.view.GestureDetector;
import android.view.Menu;
import android.view.MenuItem;
import android.view.MotionEvent;
import android.view.View;
import android.widget.EditText;
import android.widget.TextView;
import android.widget.Toast;
import androidx.activity.OnBackPressedCallback;
import androidx.appcompat.widget.Toolbar;
import androidx.recyclerview.widget.DividerItemDecoration;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;
import androidx.recyclerview.widget.SimpleItemAnimator;
import com.Sonic853.OpenGit.R;
import com.Sonic853.OpenGit.adapters.CredentialListAdapter;
import com.Sonic853.OpenGit.data.LocalCredential;
import com.Sonic853.OpenGit.database.ProjectsDataSource;
import com.Sonic853.OpenGit.dialogs.AppDialog;
import com.Sonic853.OpenGit.dialogs.DeleteCredentialDialog;
import com.afollestad.materialdialogs.MaterialDialog;
import com.afollestad.materialdialogs.WhichButton;
import static com.afollestad.materialdialogs.actions.DialogActionExtKt.getActionButton;

public class CredentialsActivity extends UpdatableActivity implements CredentialListAdapter.Listener {
    private CredentialListAdapter adapter;
    private final OnBackPressedCallback exitEditing = new OnBackPressedCallback(false) {
        @Override public void handleOnBackPressed() {
            if (!adapter.closeDelete()) setEditing(false);
        }
    };

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        setContentView(R.layout.activity_credentials);
        Toolbar toolbar = findViewById(R.id.action_bar);
        setSupportActionBar(toolbar);
        getSupportActionBar().setDisplayHomeAsUpEnabled(true);
        RecyclerView list = findViewById(android.R.id.list);
        list.setLayoutManager(new LinearLayoutManager(this));
        list.addItemDecoration(new DividerItemDecoration(this, DividerItemDecoration.VERTICAL));
        ((SimpleItemAnimator) list.getItemAnimator()).setSupportsChangeAnimations(false);
        adapter = new CredentialListAdapter(list, this);
        list.setAdapter(adapter);
        dismissDeleteOnBackgroundTap(list, toolbar);
        getOnBackPressedDispatcher().addCallback(this, exitEditing);
        setEditing(state != null && state.getBoolean("editing"));
    }

    @SuppressLint("ClickableViewAccessibility") // Back provides the same dismissal for keyboard and TalkBack users.
    private void dismissDeleteOnBackgroundTap(RecyclerView list, Toolbar toolbar) {
        GestureDetector taps = new GestureDetector(this, new GestureDetector.SimpleOnGestureListener() {
            @Override public boolean onSingleTapUp(MotionEvent event) { return adapter.closeDelete(); }
        });
        taps.setOnDoubleTapListener(null);
        // Only unclaimed touches reach the containers. Keep scrolling and toolbar controls in charge of their gestures.
        View.OnTouchListener background = (view, event) -> {
            taps.onTouchEvent(event);
            return false;
        };
        list.setOnTouchListener(background);
        toolbar.setOnTouchListener(background);
    }

    @Override
    protected void onResume() {
        super.onResume();
        refreshCredentials();
    }

    private void refreshCredentials() {
        try (ProjectsDataSource db = new ProjectsDataSource(this).open()) {
            LocalCredential def = db.getCredential(0);
            adapter.replace(db.getCredentials(), def == null ? 0 : def.id);
        }
        boolean empty = adapter.getItemCount() == 0;
        findViewById(android.R.id.empty).setVisibility(empty ? View.VISIBLE : View.GONE);
        findViewById(android.R.id.list).setVisibility(empty ? View.GONE : View.VISIBLE);
        setEditing(exitEditing.isEnabled() && !empty);
    }

    private void setEditing(boolean editing) {
        exitEditing.setEnabled(editing);
        adapter.setEditing(editing);
        invalidateOptionsMenu();
    }

    @Override protected void onSaveInstanceState(Bundle out) {
        super.onSaveInstanceState(out);
        out.putBoolean("editing", exitEditing.isEnabled());
    }

    @Override public boolean onCreateOptionsMenu(Menu menu) {
        getMenuInflater().inflate(R.menu.credential_list_actions, menu);
        return true;
    }

    @Override public boolean onPrepareOptionsMenu(Menu menu) {
        MenuItem edit = menu.findItem(R.id.edit_credentials);
        edit.setEnabled(adapter.getItemCount() != 0);
        if (exitEditing.isEnabled()) edit.setIcon(null).setTitle(R.string.abc_action_mode_done);
        else edit.setIcon(R.drawable.ic_action_edit).setTitle(R.string.title_edit);
        return super.onPrepareOptionsMenu(menu);
    }

    @Override public void selectCredential(LocalCredential credential) {
        if (exitEditing.isEnabled()) rename(credential);
        else startActivity(new Intent(this, CredentialActivity.class).putExtra("id", credential.id));
    }

    @Override public void confirmDelete(LocalCredential credential) {
        DeleteCredentialDialog.show(this, credential.id, credential.name, this::refreshCredentials);
    }

    @Override public void saveMove(long id, long previousId) {
        try (ProjectsDataSource db = new ProjectsDataSource(this).open()) {
            if (db.moveCredentialAfter(id, previousId)) return;
            Toast.makeText(this, R.string.credential_changed, Toast.LENGTH_LONG).show();
        } catch (SQLException e) {
            Toast.makeText(this, R.string.error_save_credential, Toast.LENGTH_LONG).show();
        }
        findViewById(android.R.id.list).post(this::refreshCredentials);
    }

    private void rename(LocalCredential credential) {
        View form = getLayoutInflater().inflate(R.layout.dialog_single_input, findViewById(android.R.id.content), false);
        EditText input = form.findViewById(R.id.text_input);
        TextView label = form.findViewById(R.id.text_content);
        label.setText(R.string.credential_name);
        label.setLabelFor(input.getId());
        input.setInputType(InputType.TYPE_CLASS_TEXT);
        input.setSingleLine();
        input.setText(credential.name);
        input.selectAll();
        MaterialDialog dialog = new AppDialog(this).title(R.string.rename_credential).customView(form, true)
                .negativeButton(R.string.button_cancel).positiveButton(R.string.button_save).show();
        getActionButton(dialog, WhichButton.POSITIVE).setOnClickListener(v -> {
            String name = input.getText().toString().trim();
            if (name.isEmpty()) {
                input.setError(getText(R.string.error_credential_name));
                input.requestFocus();
                return;
            }
            try (ProjectsDataSource db = new ProjectsDataSource(this).open()) {
                if (!db.renameCredential(credential.id, name)) Toast.makeText(this, R.string.credential_changed, Toast.LENGTH_LONG).show();
            }
            dialog.dismiss();
            refreshCredentials();
        });
    }

    @Override public boolean onOptionsItemSelected(MenuItem item) {
        int action = item.getItemId();
        if (action == R.id.edit_credentials) {
            setEditing(!exitEditing.isEnabled());
            return true;
        }
        if (action == R.id.add_credential) {
            startActivity(new Intent(this, CredentialActivity.class));
            return true;
        }
        if (action == android.R.id.home) {
            getOnBackPressedDispatcher().onBackPressed();
            return true;
        }
        return super.onOptionsItemSelected(item);
    }
}
