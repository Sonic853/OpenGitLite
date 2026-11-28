package com.Sonic853.OpenGit.activities;

import android.content.ActivityNotFoundException;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Intent;
import android.database.Cursor;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.provider.OpenableColumns;
import android.text.TextUtils;
import android.view.Menu;
import android.view.MenuItem;
import android.view.View;
import android.widget.AdapterView;
import android.widget.ArrayAdapter;
import android.widget.EditText;
import android.widget.Spinner;
import android.widget.TextView;
import android.widget.Toast;
import androidx.appcompat.widget.Toolbar;
import com.Sonic853.OpenGit.R;
import com.Sonic853.OpenGit.data.LocalCredential;
import com.Sonic853.OpenGit.data.Project;
import com.Sonic853.OpenGit.dialogs.AppDialog;
import com.Sonic853.OpenGit.utils.CredentialCipher;
import com.Sonic853.OpenGit.utils.CredentialStorage;
import com.Sonic853.OpenGit.utils.KeyShareProvider;
import com.Sonic853.OpenGit.utils.LocalKey;
import com.afollestad.materialdialogs.MaterialDialog;
import com.afollestad.materialdialogs.WhichButton;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.function.Consumer;
import static com.afollestad.materialdialogs.actions.DialogActionExtKt.getActionButton;

/** The same author, authentication and signing fields edit a profile or a project's overrides. */
abstract class CredentialFormActivity extends UpdatableActivity {
    private static final int IMPORT = 10, EXPORT_PUBLIC = 12, EXPORT_PRIVATE = 14;
    private final LocalKey[] keys = new LocalKey[2]; // authentication, signing
    private boolean individual;
    private boolean working;
    private Spinner auth;
    private String originalCipher, originalPassword;

    protected final void bindForm(LocalCredential c, boolean individual, Bundle state) {
        this.individual = individual;
        setSupportActionBar((Toolbar) findViewById(R.id.action_bar));
        getSupportActionBar().setDisplayHomeAsUpEnabled(true);
        ((TextView) findViewById(R.id.credential_hint)).setText(individual
                ? R.string.individual_hint : R.string.credential_identity_only);
        setText(R.id.edit_author, c.author);
        setText(R.id.edit_email, c.email);
        setText(R.id.edit_username, c.username);
        if (individual) {
            ((EditText) findViewById(R.id.edit_username)).setHint(R.string.inherit_default);
            ((EditText) findViewById(R.id.edit_password)).setHint(R.string.inherit_default);
        }
        originalCipher = state == null ? c.sealedPassword : state.getString("password_cipher");
        try {
            originalPassword = CredentialCipher.openPassword(originalCipher);
            setText(R.id.edit_password, originalPassword);
        } catch (IllegalStateException e) {
            originalPassword = "";
            ((EditText) findViewById(R.id.edit_password)).setError(e.getMessage());
        }
        keys[0] = c.privateKey;
        keys[1] = c.signingKey;
        for (int slot = 0; slot < keys.length; slot++) {
            if (state != null) {
                String name = state.getString("key_name" + slot);
                keys[slot] = name == null ? null : new LocalKey(name, state.getString("key_data" + slot));
            }
            bindKeyRow(slot);
        }
        auth = findViewById(R.id.spinner_authentication);
        int choices = individual ? R.array.project_authentication : R.array.credential_authentication;
        auth.setAdapter(ArrayAdapter.createFromResource(this, choices, android.R.layout.simple_spinner_dropdown_item));
        auth.setSelection(Math.max(0, c.authentication - firstAuth()));
        onSelection(auth, this::showAuth);
        showAuth();
    }

    protected static void onSelection(Spinner spinner, Runnable action) {
        spinner.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
            @Override public void onItemSelected(AdapterView<?> parent, View view, int position, long id) { action.run(); }
            @Override public void onNothingSelected(AdapterView<?> parent) {}
        });
    }

    private int firstAuth() { return individual ? Project.INHERIT : Project.PASSWORD; }
    private int authentication() { return firstAuth() + auth.getSelectedItemPosition(); }

    private void showAuth() {
        findViewById(R.id.password_fields).setVisibility(authentication() == Project.PASSWORD ? View.VISIBLE : View.GONE);
        keyRow(0).setVisibility(authentication() == Project.PRIVATE_KEY ? View.VISIBLE : View.GONE);
    }

    protected final String text(int id) { return ((EditText) findViewById(id)).getText().toString(); }
    protected final void setText(int id, String value) { ((EditText) findViewById(id)).setText(value); }

    private String passwordCipher() {
        String value = text(R.id.edit_password);
        return value.equals(originalPassword) ? originalCipher : CredentialCipher.sealPassword(value);
    }

    protected final LocalCredential formValues() {
        LocalCredential c = new LocalCredential();
        c.author = text(R.id.edit_author).trim();
        c.email = text(R.id.edit_email).trim();
        c.authentication = authentication();
        if (c.authentication == Project.PASSWORD) {
            c.username = text(R.id.edit_username).trim();
            c.sealedPassword = passwordCipher();
        } else if (c.authentication == Project.PRIVATE_KEY) {
            c.privateKey = keys[0];
        }
        c.signingKey = keys[1];
        return c;
    }

    protected final boolean validateForm() {
        if (!individual && !required(R.id.edit_author, R.string.error_author_required)) return false;
        if (!individual && !required(R.id.edit_email, R.string.error_email_required)) return false;
        if (!individual && authentication() == Project.PRIVATE_KEY && keys[0] == null) {
            toast(R.string.error_key_required);
            return false;
        }
        return true;
    }

    protected final boolean required(int field, int message) {
        if (!text(field).trim().isEmpty()) return true;
        EditText edit = findViewById(field);
        edit.setError(getString(message));
        edit.requestFocus();
        return false;
    }

    private View keyRow(int slot) { return findViewById(slot == 0 ? R.id.auth_key : R.id.signing_key); }

    private void bindKeyRow(int slot) {
        View row = keyRow(slot);
        ((TextView) row.findViewById(R.id.key_label)).setText(slot == 0 ? R.string.label_private_key : R.string.signing_file);
        row.findViewById(R.id.key_import).setOnClickListener(v -> pickDocument(IMPORT, slot));
        row.findViewById(R.id.key_generate).setOnClickListener(v -> showKeyGeneration(slot));
        row.findViewById(R.id.key_export).setOnClickListener(v -> new AppDialog(this).title(R.string.export_key)
                .showItems(Arrays.asList(getText(R.string.export_public_key), getText(R.string.export_private_key)),
                        choice -> chooseExportDestination(slot, choice == 0)));
        row.findViewById(R.id.key_remove).setOnClickListener(v -> setKey(slot, null));
        setKey(slot, keys[slot]);
    }

    private void showKeyGeneration(int slot) {
        boolean signing = slot == 1;
        boolean replacing = keys[slot] != null;
        View form = getLayoutInflater().inflate(R.layout.dialog_generate_key, findViewById(android.R.id.content), false);
        Spinner algorithm = form.findViewById(R.id.key_algorithm);
        EditText filename = form.findViewById(R.id.key_filename);
        EditText comment = form.findViewById(R.id.key_comment);
        EditText passphrase = form.findViewById(R.id.key_passphrase);
        EditText confirmation = form.findViewById(R.id.key_passphrase_confirm);
        algorithm.setAdapter(new ArrayAdapter<>(this, android.R.layout.simple_spinner_dropdown_item, LocalKey.Algorithm.values()));
        filename.setHint(LocalKey.Algorithm.ECDSA_P256.suggestedName(signing));
        onSelection(algorithm, () -> filename.setHint(((LocalKey.Algorithm) algorithm.getSelectedItem()).suggestedName(signing)));
        comment.setText(text(R.id.edit_email).trim());
        form.findViewById(R.id.key_replace_notice).setVisibility(replacing ? View.VISIBLE : View.GONE);

        MaterialDialog dialog = new AppDialog(this).title(signing ? R.string.generate_signing_key : R.string.generate_auth_key)
                .customView(form, true).negativeButton(R.string.button_cancel)
                .positiveButton(replacing ? R.string.generate_and_replace : R.string.generate_key).show();
        getActionButton(dialog, WhichButton.POSITIVE).setOnClickListener(v -> {
            LocalKey.Algorithm selected = (LocalKey.Algorithm) algorithm.getSelectedItem();
            String input = filename.getText().toString().trim();
            if (input.equals(".") || input.equals("..") || !input.matches("[^/\\\\\\p{Cntrl}]*")) {
                filename.setError(getString(R.string.invalid_key_filename));
                filename.requestFocus();
                return;
            }
            if (!TextUtils.equals(passphrase.getText(), confirmation.getText())) {
                confirmation.setError(getString(R.string.key_passphrase_mismatch));
                confirmation.requestFocus();
                return;
            }
            String name = input.isEmpty() ? selected.suggestedName(signing) : input;
            String label = comment.getText().toString().trim();
            String secret = passphrase.getText().toString();
            passphrase.getText().clear();
            confirmation.getText().clear();
            dialog.dismiss();
            keyWork(() -> LocalKey.generate(selected, name, label, secret), key -> setKey(slot, key));
        });
    }

    private void setKey(int slot, LocalKey key) {
        keys[slot] = key;
        View row = keyRow(slot);
        TextView name = row.findViewById(R.id.key_name);
        if (key != null) name.setText(key.name);
        else name.setText(individual ? R.string.inherit_default : R.string.key_not_set);
        row.findViewById(R.id.key_import).setEnabled(!working);
        row.findViewById(R.id.key_generate).setEnabled(!working);
        row.findViewById(R.id.key_export).setEnabled(key != null && !working);
        row.findViewById(R.id.key_remove).setEnabled(key != null && !working);
    }

    private void chooseExportDestination(int slot, boolean publicKey) {
        LocalKey key = keys[slot];
        if (key == null) return;
        CharSequence save = getText(R.string.save_key_to_file);
        CharSequence share = getText(R.string.system_share);
        List<CharSequence> choices = publicKey ? Arrays.asList(save, share, getText(R.string.copy_public_key))
                : Arrays.asList(save, share);
        new AppDialog(this).title(publicKey ? R.string.export_public_key : R.string.export_private_key)
                .showItems(choices, choice -> {
                    if (choice == 2) {
                        readPublicKey(key, bytes -> copyPublicKey(key, bytes));
                        return;
                    }
                    boolean sharing = choice == 1;
                    Runnable export = () -> {
                        if (sharing) exportTo(key, publicKey, null);
                        else pickDocument(publicKey ? EXPORT_PUBLIC : EXPORT_PRIVATE, slot);
                    };
                    if (publicKey) export.run();
                    else new AppDialog(this).message(sharing ? R.string.private_key_share_notice : R.string.private_key_export_notice)
                            .negativeButton(R.string.button_cancel)
                            .positiveButton(sharing ? R.string.share_private_key : R.string.export_private_key, export).show();
                });
    }

    private void readPublicKey(LocalKey key, Consumer<byte[]> ready) {
        if (key == null || working) return;
        setWorking(true);
        CredentialStorage.readPublicKey(this, key, bytes -> {
            setWorking(false);
            ready.accept(bytes);
        }, () -> {
            setWorking(false);
            toast(R.string.error_key_invalid);
        }, () -> setWorking(false));
    }

    private void copyPublicKey(LocalKey key, byte[] bytes) {
        try {
            ClipboardManager clipboard = getSystemService(ClipboardManager.class);
            clipboard.setPrimaryClip(ClipData.newPlainText(key.exportName(true), KeyShareProvider.publicText(bytes)));
            if (Build.VERSION.SDK_INT < 33) toast(R.string.public_key_copied);
        } catch (SecurityException denied) {
            toast(R.string.error_copy_public_key);
        }
    }

    private void pickDocument(int operation, int slot) {
        Intent picker = new Intent(operation == IMPORT ? Intent.ACTION_OPEN_DOCUMENT : Intent.ACTION_CREATE_DOCUMENT);
        picker.addCategory(Intent.CATEGORY_OPENABLE).setType(operation == IMPORT ? "*/*" : "application/octet-stream");
        if (operation != IMPORT) {
            picker.putExtra(Intent.EXTRA_TITLE, keys[slot].exportName(operation == EXPORT_PUBLIC));
        }
        try {
            startActivityForResult(picker, operation + slot);
        } catch (ActivityNotFoundException e) {
            toast(R.string.error_open_file);
        }
    }

    private String documentName(Uri uri) {
        try (Cursor row = getContentResolver().query(uri, new String[]{OpenableColumns.DISPLAY_NAME}, null, null, null)) {
            if (row != null && row.moveToFirst() && !row.isNull(0)) return row.getString(0);
        }
        return "ssh_key";
    }

    @Override
    protected void onActivityResult(int request, int result, Intent data) {
        super.onActivityResult(request, result, data);
        if (result != RESULT_OK || request < IMPORT || request > EXPORT_PRIVATE + 1 || data == null) return;
        Uri uri = data.getData();
        if (uri == null) return;
        int slot = request % 2;
        int operation = request - slot;
        if (operation == IMPORT) {
            keyWork(() -> {
                try (InputStream in = getContentResolver().openInputStream(uri)) {
                    return LocalKey.read(documentName(uri), in, slot == 1);
                }
            }, key -> setKey(slot, key));
            return;
        }
        exportTo(keys[slot], operation == EXPORT_PUBLIC, uri);
    }

    /** A document URI saves the export; a null destination opens the system share chooser. */
    private void exportTo(LocalKey key, boolean publicKey, Uri document) {
        if (key == null || working) return;
        if (publicKey) readPublicKey(key, bytes -> writeExport(key, true, () -> bytes, document));
        else writeExport(key, false, key::privateBytes, document);
    }

    private void writeExport(LocalKey key, boolean publicKey, Callable<byte[]> load, Uri document) {
        keyWork(() -> {
            byte[] bytes = load.call();
            try {
                if (document == null) return KeyShareProvider.prepare(this, key.exportName(publicKey), bytes, publicKey);
                try (OutputStream out = getContentResolver().openOutputStream(document, "wt")) {
                    if (out == null) throw new IOException(getString(R.string.error_open_file));
                    out.write(bytes);
                }
                return null;
            } finally {
                Arrays.fill(bytes, (byte) 0);
            }
        }, send -> {
            if (send == null) {
                toast(R.string.key_exported);
                return;
            }
            try {
                startActivity(Intent.createChooser(send, getText(R.string.system_share)));
            } catch (ActivityNotFoundException unavailable) {
                toast(R.string.error_share_key);
            }
        });
    }

    private <T> void keyWork(Callable<T> operation, Consumer<T> success) {
        if (working) return;
        setWorking(true);
        new Thread(() -> {
            try {
                T result = operation.call();
                runOnUiThread(() -> {
                    if (isFinishing() || isDestroyed()) return;
                    setWorking(false);
                    success.accept(result);
                });
            } catch (Exception e) {
                runOnUiThread(() -> {
                    if (isFinishing() || isDestroyed()) return;
                    setWorking(false);
                    Toast.makeText(this, getString(R.string.error_key_operation, e.getMessage()), Toast.LENGTH_LONG).show();
                });
            }
        }, "Credential key file").start();
    }

    private void setWorking(boolean busy) {
        working = busy;
        findViewById(R.id.key_progress).setVisibility(busy ? View.VISIBLE : View.GONE);
        for (int i = 0; i < keys.length; i++) setKey(i, keys[i]);
        invalidateOptionsMenu();
    }

    @Override
    protected void onSaveInstanceState(Bundle out) {
        super.onSaveInstanceState(out);
        if (auth == null) return;
        for (int i = 0; i < keys.length; i++) {
            if (keys[i] == null) continue;
            out.putString("key_name" + i, keys[i].name);
            out.putString("key_data" + i, keys[i].ciphertext);
        }
        try {
            out.putString("password_cipher", passwordCipher());
        } catch (IllegalStateException unavailable) {
            // If Keystore is unavailable the unsaved edit cannot be included in Activity state.
            out.putString("password_cipher", originalCipher);
            toast(R.string.error_save_credential);
        }
    }

    protected final void toast(int message) { Toast.makeText(this, message, Toast.LENGTH_LONG).show(); }
    protected abstract boolean saveForm();

    @Override
    public boolean onCreateOptionsMenu(Menu menu) {
        getMenuInflater().inflate(R.menu.save_cancel_actions, menu);
        return true;
    }

    @Override
    public boolean onPrepareOptionsMenu(Menu menu) {
        menu.findItem(R.id.action_save).setEnabled(!working);
        return super.onPrepareOptionsMenu(menu);
    }

    @Override
    public boolean onOptionsItemSelected(MenuItem item) {
        if (item.getItemId() == R.id.action_save) {
            try {
                if (!working && saveForm()) finish();
            } catch (RuntimeException e) {
                Toast.makeText(this, getString(R.string.error_save_credential) + "：" + e.getMessage(), Toast.LENGTH_LONG).show();
            }
            return true;
        }
        if (item.getItemId() == android.R.id.home || item.getItemId() == R.id.action_cancel) {
            new AppDialog(this).message(R.string.confirm_close_without_saving).negativeButton(R.string.button_cancel)
                    .positiveButton(R.string.button_close, this::finish).show();
            return true;
        }
        return super.onOptionsItemSelected(item);
    }
}
