package com.Sonic853.OpenGit.utils;

import android.app.Activity;
import android.text.TextUtils;
import android.view.View;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.Toast;
import com.Sonic853.OpenGit.R;
import com.Sonic853.OpenGit.data.Project;
import com.Sonic853.OpenGit.database.ProjectsDataSource;
import com.Sonic853.OpenGit.dialogs.AppDialog;
import com.jcraft.jsch.KeyPair;
import com.jcraft.jsch.JSchException;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.net.URISyntaxException;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;
import org.eclipse.jgit.lib.Repository;
import org.eclipse.jgit.transport.RemoteConfig;
import org.eclipse.jgit.transport.URIish;

public class CredentialStorage {
    private static final Map<String, String> passwords = new ConcurrentHashMap<>();
    private static final Map<String, String> usernames = new ConcurrentHashMap<>();
    private static final Map<String, String> passphrases = new ConcurrentHashMap<>();
    private static final byte[] UNLOCKED = new byte[0];

    public interface CredentialListener {
        void credentialsSet();
        void invalidPrivateKey();
    }

    private static String passwordKey(Project p) {
        return p.getId() + ":" + p.authenticationSource().id + ":" + p.getUrl() + "|" + p.getUsername();
    }

    public static String getPassword(Project p) {
        return p.passwordSource().sealedPassword == null ? passwords.get(passwordKey(p)) : p.getPassword();
    }

    static String getUsername(Project p) {
        String username = p.getUsername();
        return TextUtils.isEmpty(username) ? usernames.get(passwordKey(p)) : username;
    }

    public static void checkRemoteCredentials(Activity activity, Project project, String remote, boolean push,
            CredentialListener listener) {
        try (Repository repo = GitUtils.getRepository(project)) {
            RemoteConfig config = new RemoteConfig(repo.getConfig(), remote);
            List<URIish> urls = push && !config.getPushURIs().isEmpty() ? config.getPushURIs() : config.getURIs();
            for (URIish url : urls) {
                if (GitUtils.usesProjectAuthentication(project, url)) {
                    promptForAuthentication(activity, project, listener);
                    return;
                }
            }
            listener.credentialsSet();
        } catch (Exception e) {
            Toast.makeText(activity, R.string.error_read_config, Toast.LENGTH_LONG).show();
        }
    }

    public static void checkCredentials(Activity activity, Project project, CredentialListener listener) {
        try {
            if (!GitUtils.usesProjectAuthentication(project, new URIish(project.getUrl()))) {
                listener.credentialsSet();
                return;
            }
        } catch (URISyntaxException e) {
            Toast.makeText(activity, R.string.error_read_config, Toast.LENGTH_LONG).show();
            return;
        }
        promptForAuthentication(activity, project, listener);
    }

    private static void promptForAuthentication(Activity activity, Project project, CredentialListener listener) {
        if (project.getAuthentication() == Project.PRIVATE_KEY) {
            unlockKey(activity, project.getPrivateKey(), listener::credentialsSet, listener::invalidPrivateKey);
            return;
        }
        boolean needUser = TextUtils.isEmpty(getUsername(project));
        boolean needPassword = project.passwordSource().sealedPassword == null && !passwords.containsKey(passwordKey(project));
        if (project.getAuthentication() == Project.PASSWORD && (needUser || needPassword)) {
            View form = activity.getLayoutInflater().inflate(R.layout.dialog_password, null);
            EditText login = form.findViewById(R.id.text_login);
            EditText secret = form.findViewById(R.id.text_password);
            login.setVisibility(needUser ? View.VISIBLE : View.GONE);
            secret.setVisibility(needPassword ? View.VISIBLE : View.GONE);
            new AppDialog(activity).title(needUser ? R.string.enter_git_login : R.string.title_enter_password).icon(R.drawable.ic_key)
                    .customView(form, false).negativeButton(R.string.button_cancel)
                    .positiveButton(R.string.button_ok, () -> {
                        String username = needUser ? login.getText().toString().trim() : null;
                        String password = needPassword ? secret.getText().toString() : null;
                        if (needUser && username.isEmpty()) {
                            Toast.makeText(activity, R.string.error_username_required, Toast.LENGTH_LONG).show();
                            return;
                        }
                        if (((CheckBox) form.findViewById(R.id.check_save_password)).isChecked()) {
                            try (ProjectsDataSource db = new ProjectsDataSource(activity).open()) {
                                if (!db.savePromptLogin(project, username, password)) {
                                    Toast.makeText(activity, R.string.credential_changed, Toast.LENGTH_LONG).show();
                                    return;
                                }
                            } catch (RuntimeException e) {
                                Toast.makeText(activity, R.string.error_save_credential, Toast.LENGTH_LONG).show();
                                return;
                            }
                        }
                        if (username != null) usernames.put(passwordKey(project), username);
                        if (password != null) passwords.put(passwordKey(project), password);
                        listener.credentialsSet();
                    }).show();
            return;
        }
        listener.credentialsSet();
    }

    public static void unlockKey(Activity activity, LocalKey key, Runnable ready, Runnable invalid) {
        if (key == null) {
            invalid.run();
            return;
        }
        tryKey(activity, key, getPassphrase(key), phrase -> readKey(key, phrase, false), ignored -> ready.run(), invalid, null);
    }

    public static void readPublicKey(Activity activity, LocalKey key, Consumer<byte[]> ready,
            Runnable invalid, Runnable cancelled) {
        tryKey(activity, key, getPassphrase(key), phrase -> readKey(key, phrase, true), ready, invalid, cancelled);
    }

    public static void signVerificationToken(Activity activity, GpgKey key, String token,
            Consumer<byte[]> ready, Runnable invalid, Runnable cancelled) {
        tryKey(activity, key, getPassphrase(key), phrase -> key.signVerificationToken(token, phrase), ready, invalid, cancelled);
    }

    private static byte[] readKey(LocalKey key, String passphrase, boolean readPublic) throws IOException, JSchException {
        if (key instanceof GpgKey gpg) {
            if (readPublic) return gpg.publicBytes();
            return gpg.canUnlock(passphrase) ? UNLOCKED : null;
        }
        KeyPair pair = key.load();
        try {
            if (pair.isEncrypted() && (passphrase == null || !pair.decrypt(passphrase))) return null;
            return readPublic ? encodePublicKey(pair, null) : UNLOCKED;
        } finally {
            pair.dispose();
        }
    }

    private interface KeyOperation {
        /** A null result requests another passphrase; an operation failure is reported separately. */
        byte[] run(String passphrase) throws IOException, JSchException;
    }

    private static void tryKey(Activity activity, LocalKey key, String passphrase, KeyOperation operation,
            Consumer<byte[]> ready, Runnable invalid, Runnable cancelled) {
        new Thread(() -> {
            try {
                byte[] result = operation.run(passphrase);
                if (result != null && passphrase != null) passphrases.put(key.cacheKey(), passphrase);
                activity.runOnUiThread(() -> {
                    if (activity.isFinishing() || activity.isDestroyed()) return;
                    if (result != null) {
                        ready.accept(result);
                        return;
                    }
                    passphrases.remove(key.cacheKey());
                    View form = activity.getLayoutInflater().inflate(R.layout.dialog_passphrase, null);
                    EditText input = form.findViewById(R.id.text_passphrase);
                    if (passphrase != null) input.setError(activity.getString(R.string.incorrect_passphrase));
                    new AppDialog(activity).title(R.string.title_enter_passphrase).message(key.name)
                             .customView(form, false).negativeButton(R.string.button_cancel, cancelled)
                             .positiveButton(R.string.button_unlock,
                                     () -> tryKey(activity, key, input.getText().toString(), operation, ready, invalid, cancelled))
                            .show().setOnCancelListener(dialog -> { if (cancelled != null) cancelled.run(); });
                });
            } catch (Exception e) {
                activity.runOnUiThread(() -> {
                    if (!activity.isDestroyed() && !activity.isFinishing()) invalid.run();
                });
            }
        }, "Read credential key").start();
    }

    static String getPassphrase(LocalKey key) { return passphrases.get(key.cacheKey()); }

    public static byte[] publicKey(LocalKey key) throws IOException, JSchException {
        return publicKey(key, null);
    }

    public static byte[] publicKey(LocalKey key, String comment) throws IOException, JSchException {
        if (key instanceof GpgKey gpg) return gpg.publicBytes();
        KeyPair pair = key.load();
        try {
            if (pair.isEncrypted() && !pair.decrypt(getPassphrase(key))) throw new IOException("请先解锁私钥");
            return encodePublicKey(pair, comment);
        } finally {
            pair.dispose();
        }
    }

    private static byte[] encodePublicKey(KeyPair pair, String comment) throws IOException {
        if (pair.getPublicKeyBlob() == null) throw new IOException("无法读取公钥");
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        String label = comment == null ? pair.getPublicKeyComment() : comment;
        pair.writePublicKey(out, label == null ? "" : label.replace('\r', ' ').replace('\n', ' '));
        return out.toByteArray();
    }
    public static void removePassword(Project project) {
        passwords.remove(passwordKey(project));
        usernames.remove(passwordKey(project));
    }
    public static void clearSessions() {
        passwords.clear();
        usernames.clear();
        passphrases.clear();
    }
}
