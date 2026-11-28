package com.Sonic853.OpenGit.utils;

import android.annotation.SuppressLint;
import android.content.Context;
import android.util.Log;
import android.view.LayoutInflater;
import android.view.View;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.Toast;
import com.Sonic853.OpenGit.R;
import com.Sonic853.OpenGit.data.Project;
import com.Sonic853.OpenGit.database.ProjectsDataSource;
import com.Sonic853.OpenGit.dialogs.AppDialog;
import com.jcraft.jsch.JSch;
import com.jcraft.jsch.JSchException;
import com.jcraft.jsch.KeyPair;
import java.io.File;
import java.util.HashMap;
import java.util.Map;

public class CredentialStorage {
    private static Map<String, String> mPasswords = new HashMap<>();
    private static Map<String, String> mPassphrases = new HashMap<>();

    public interface CredentialListener {
        void credentialsSet();

        void invalidPrivateKey();
    }

    private static String generateServerKey(Project project) {
        return project.getUrl() + "|" + project.getUsername();
    }

    public static String getPassword(Project project) {
        if (project.getPassword() != null && !project.getPassword().trim().equals("")) {
            return project.getPassword();
        }
        String serverKey = generateServerKey(project);
        if (mPasswords.containsKey(serverKey)) {
            return mPasswords.get(serverKey);
        }
        return null;
    }

    public static void setPassword(Project project, String password) {
        if (password != null && !password.trim().equals("")) {
            String serverKey = generateServerKey(project);
            mPasswords.put(serverKey, password);
        }
    }

    @SuppressLint({"InflateParams"})
    public static void checkCredentials(final Context context, final Project project, final CredentialListener listener) {
        if (project.getAuthentication() == 0) {
            listener.credentialsSet();
        }
        if (project.getAuthentication() == 1) {
            String password = getPassword(project);
            if (password == null || password.trim().equals("")) {
                LayoutInflater inflater = LayoutInflater.from(context);
                final View dialogPassword = inflater.inflate(R.layout.dialog_password, null);
                new AppDialog(context)
                        .title(R.string.title_enter_password)
                        .icon(R.drawable.ic_key)
                        .customView(dialogPassword, false)
                        .negativeButton(R.string.button_cancel)
                        .positiveButton(R.string.button_ok, () -> {
                            EditText input = dialogPassword.findViewById(R.id.text_password);
                            CheckBox checkSavePassword = dialogPassword.findViewById(R.id.check_save_password);
                            if (checkSavePassword.isChecked()) {
                                ProjectsDataSource datasource = new ProjectsDataSource(context);
                                datasource.open();
                                datasource.updatePassword(Integer.toString(project.getId()), input.getText().toString());
                                datasource.close();
                            }
                            setPassword(project, input.getText().toString());
                            listener.credentialsSet();
                        })
                        .show();
            } else {
                listener.credentialsSet();
            }
        }
        if (project.getAuthentication() == 2) {
            final File privateKey = new File(project.getPrivateKey());
            if (!privateKey.exists()) {
                Toast.makeText(context, R.string.error_key_not_found, Toast.LENGTH_SHORT).show();
                return;
            }
            try {
                JSch jsch = new JSch();
                final KeyPair keyPair = KeyPair.load(jsch, privateKey.getAbsolutePath());
                if (keyPair.isEncrypted()) {
                    String passphrase = getPassphrase(privateKey.getAbsolutePath());
                    if (passphrase == null || passphrase.trim().equals("")) {
                        LayoutInflater inflater2 = LayoutInflater.from(context);
                        final View dialogPassword2 = inflater2.inflate(R.layout.dialog_passphrase, null);
                        new AppDialog(context)
                                .title(R.string.title_enter_passphrase)
                                .icon(R.drawable.ic_key)
                                .customView(dialogPassword2, false)
                                .negativeButton(R.string.button_cancel)
                                .positiveButton(R.string.button_unlock, () -> {
                                    String enteredPassphrase = ((EditText) dialogPassword2.findViewById(R.id.text_passphrase)).getText().toString();
                                    keyPair.decrypt(enteredPassphrase);
                                    if (keyPair.isEncrypted()) {
                                        checkCredentials(context, project, listener);
                                    } else {
                                        setPassphrase(privateKey.getAbsolutePath(), enteredPassphrase);
                                        listener.credentialsSet();
                                    }
                                })
                                .show();
                    } else {
                        keyPair.decrypt(passphrase);
                        if (keyPair.isEncrypted()) {
                            removePassphrase(privateKey.getAbsolutePath());
                            checkCredentials(context, project, listener);
                        } else {
                            setPassphrase(privateKey.getAbsolutePath(), passphrase);
                            listener.credentialsSet();
                        }
                    }
                } else {
                    listener.credentialsSet();
                }
            } catch (JSchException e) {
                if (e.getMessage().contains("invalid privatekey")) {
                    listener.invalidPrivateKey();
                }
            } catch (Exception e2) {
                Log.e("Pocket Git", "", e2);
            }
        }
    }

    static String getPassphrase(String path) {
        return mPassphrases.get(path);
    }

    private static void setPassphrase(String path, String passphrase) {
        mPassphrases.put(path, passphrase);
    }

    private static void removePassphrase(String path) {
        mPassphrases.remove(path);
    }

    public static void removePassword(Project project) {
        String serverKey = generateServerKey(project);
        mPasswords.remove(serverKey);
    }
}
