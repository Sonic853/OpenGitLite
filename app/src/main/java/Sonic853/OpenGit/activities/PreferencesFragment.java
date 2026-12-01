package com.Sonic853.OpenGit.activities;

import android.app.Activity;
import android.content.Intent;
import android.content.SharedPreferences;
import android.os.Build;
import android.os.Bundle;
import android.os.Environment;
import android.preference.EditTextPreference;
import android.preference.ListPreference;
import android.preference.Preference;
import android.preference.PreferenceFragment;
import android.preference.PreferenceGroup;
import android.preference.PreferenceManager;
import android.text.Editable;
import android.text.InputType;
import android.text.TextWatcher;
import android.view.View;
import android.view.WindowManager;
import android.widget.AdapterView;
import android.widget.ArrayAdapter;
import android.widget.EditText;
import android.widget.Spinner;
import android.widget.TextView;
import android.widget.Toast;
import com.Sonic853.OpenGit.R;
import com.Sonic853.OpenGit.data.LocalCredential;
import com.Sonic853.OpenGit.database.ProjectsDataSource;
import com.Sonic853.OpenGit.dialogs.AppDialog;
import com.Sonic853.OpenGit.utils.Appearance;
import com.Sonic853.OpenGit.utils.GitHubToken;
import com.Sonic853.OpenGit.utils.LfsDownloadSettings;
import com.Sonic853.OpenGit.utils.NetworkProxy;
import com.Sonic853.OpenGit.utils.NetworkProxy.Mode;
import com.afollestad.materialdialogs.MaterialDialog;
import com.afollestad.materialdialogs.WhichButton;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Supplier;
import static com.afollestad.materialdialogs.actions.DialogActionExtKt.getActionButton;
import static com.afollestad.materialdialogs.actions.DialogActionExtKt.setActionButtonEnabled;

public class PreferencesFragment extends PreferenceFragment implements SharedPreferences.OnSharedPreferenceChangeListener {
    @Override
    public void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        addPreferencesFromResource(R.xml.preferences);
        initSummary(getPreferenceScreen());
        findPreference(NetworkProxy.KEY).setOnPreferenceClickListener(pref -> {
            showProxySettings();
            return true;
        });
        findPreference(GitHubToken.KEY).setOnPreferenceClickListener(pref -> {
            showGitHubToken();
            return true;
        });
        findPreference(LfsDownloadSettings.THRESHOLD_MB).setOnPreferenceChangeListener((pref, value) -> {
            try {
                LfsDownloadSettings.parseThresholdMb((String) value);
                return true;
            } catch (NumberFormatException invalid) {
                Toast.makeText(getActivity(), R.string.error_lfs_download_threshold, Toast.LENGTH_SHORT).show();
                return false;
            }
        });
        findPreference("manage_credentials").setOnPreferenceClickListener(pref -> {
            startActivity(new Intent(getActivity(), CredentialsActivity.class));
            return true;
        });
        findPreference("default_credential").setOnPreferenceChangeListener((pref, selection) -> {
            try (ProjectsDataSource db = new ProjectsDataSource(getActivity()).open()) {
                db.setDefaultCredential(Long.parseLong((String) selection));
            } catch (android.database.SQLException e) {
                Toast.makeText(getActivity(), R.string.credential_changed, Toast.LENGTH_LONG).show();
            }
            refreshCredentials();
            return false; // The database, not SharedPreferences, owns the selection.
        });
        findPreference("pref_default_directory").setOnPreferenceClickListener(new Preference.OnPreferenceClickListener() {
            @Override
            public boolean onPreferenceClick(Preference preference) {
                String sdcard = Environment.getExternalStorageDirectory().getAbsolutePath();
                String localPath = PreferenceManager.getDefaultSharedPreferences(PreferencesFragment.this.getActivity()).getString("pref_default_directory", sdcard + "/Git");
                Intent intent = new Intent(PreferencesFragment.this.getActivity(), PickerActivity.class);
                intent.putExtra("local_path", localPath);
                intent.putExtra("request_code", 1);
                PreferencesFragment.this.startActivityForResult(intent, 1);
                return true;
            }
        });
    }

    @Override
    public void onResume() {
        super.onResume();
        refreshCredentials();
    }

    private void showGitHubToken() {
        Activity activity = getActivity();
        View form = activity.getLayoutInflater().inflate(R.layout.dialog_single_input, activity.findViewById(android.R.id.content), false);
        EditText input = form.findViewById(R.id.text_input);
        TextView label = form.findViewById(R.id.text_content);
        label.setText(R.string.github_token_description);
        label.setLabelFor(input.getId());
        input.setSingleLine();
        input.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        input.setHint(R.string.pref_github_token);
        input.setSaveEnabled(false);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) input.setImportantForAutofill(View.IMPORTANT_FOR_AUTOFILL_NO);
        input.setText(GitHubToken.read(activity));
        input.selectAll();

        MaterialDialog dialog = new AppDialog(activity).title(R.string.pref_github_token)
                .customView(form, true).negativeButton(R.string.button_cancel).positiveButton(R.string.button_save).show();
        dialog.getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
        getActionButton(dialog, WhichButton.POSITIVE).setOnClickListener(v -> {
            try {
                GitHubToken.save(activity, input.getText().toString());
                dialog.dismiss();
            } catch (IllegalArgumentException invalid) {
                input.requestFocus();
                input.setError(getText(R.string.error_github_token));
            } catch (IllegalStateException storage) {
                Toast.makeText(activity, R.string.error_save_github_token, Toast.LENGTH_SHORT).show();
            }
        });
    }

    private void showProxySettings() {
        Activity activity = getActivity();
        View form = activity.getLayoutInflater().inflate(R.layout.dialog_proxy, activity.findViewById(android.R.id.content), false);
        Spinner type = form.findViewById(R.id.proxy_type);
        View endpoint = form.findViewById(R.id.proxy_endpoint);
        EditText host = form.findViewById(R.id.proxy_host);
        EditText port = form.findViewById(R.id.proxy_port);
        List<Mode> modes = new ArrayList<>();
        List<CharSequence> labels = new ArrayList<>();
        for (Mode mode : Mode.values()) {
            if (mode.isAvailable()) {
                modes.add(mode);
                labels.add(getText(mode.label()));
            }
        }
        ArrayAdapter<CharSequence> adapter = new ArrayAdapter<>(activity, android.R.layout.simple_spinner_item, labels);
        adapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
        type.setAdapter(adapter);
        NetworkProxy current = NetworkProxy.current();
        type.setSelection(modes.indexOf(current.mode()));
        host.setText(current.host());
        if (current.mode().isManual()) port.setText(Integer.toString(current.port()));

        Supplier<NetworkProxy> input = () -> {
            int index = type.getSelectedItemPosition();
            if (index < 0) return null;
            Mode mode = modes.get(index);
            try {
                int number = mode.isManual() ? Integer.parseInt(port.getText().toString().trim()) : 0;
                return new NetworkProxy(mode, host.getText().toString(), number);
            } catch (IllegalArgumentException invalid) {
                return null;
            }
        };
        MaterialDialog dialog = new AppDialog(activity).title(R.string.pref_proxy)
                .customView(form, true)
                .negativeButton(R.string.button_cancel)
                .positiveButton(R.string.button_save, () -> {
                    NetworkProxy selected = input.get();
                    if (selected != null) selected.save(activity);
                }).show();
        Runnable refresh = () -> {
            int index = type.getSelectedItemPosition();
            endpoint.setVisibility(index >= 0 && modes.get(index).isManual() ? View.VISIBLE : View.GONE);
            setActionButtonEnabled(dialog, WhichButton.POSITIVE, input.get() != null);
        };
        type.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
            @Override public void onItemSelected(AdapterView<?> parent, View row, int position, long id) { refresh.run(); }
            @Override public void onNothingSelected(AdapterView<?> parent) { refresh.run(); }
        });
        TextWatcher watcher = new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) {}
            @Override public void afterTextChanged(Editable s) { refresh.run(); }
        };
        host.addTextChangedListener(watcher);
        port.addTextChangedListener(watcher);
        refresh.run();
    }

    private void refreshCredentials() {
        ListPreference pref = (ListPreference) findPreference("default_credential");
        try (ProjectsDataSource db = new ProjectsDataSource(getActivity()).open()) {
            List<LocalCredential> credentials = db.getCredentials();
            LocalCredential def = db.getCredential(0);
            String[] names = new String[credentials.size() + 1];
            String[] ids = new String[names.length];
            names[0] = getString(R.string.no_default_credential);
            ids[0] = "0";
            for (int i = 0; i < credentials.size(); i++) {
                names[i + 1] = credentials.get(i).name;
                ids[i + 1] = Long.toString(credentials.get(i).id);
            }
            pref.setEntries(names);
            pref.setEntryValues(ids);
            pref.setValue(def == null ? ids[0] : Long.toString(def.id));
            pref.setEnabled(!credentials.isEmpty());
            // ListPreference formats its summary: a user-supplied name may itself contain '%'.
            pref.setSummary(credentials.isEmpty() ? getText(R.string.create_credential_first) : "%s");
        }
    }

    @Override
    public void onSharedPreferenceChanged(SharedPreferences sharedPreferences, String key) {
        updatePrefSummary(findPreference(key));
        if (Appearance.NIGHT_MODE.equals(key)) {
            Appearance.applyNightMode(getActivity());
        } else if (Appearance.PALETTE.equals(key)) {
            ((PreferencesActivity) getActivity()).refreshPalette();
        }
    }

    private void initSummary(Preference p) {
        if (p instanceof PreferenceGroup) {
            PreferenceGroup pGrp = (PreferenceGroup) p;
            for (int i = 0; i < pGrp.getPreferenceCount(); i++) {
                initSummary(pGrp.getPreference(i));
            }
            return;
        }
        updatePrefSummary(p);
    }

    private void updatePrefSummary(Preference p) {
        if (p == null) return;
        if (NetworkProxy.KEY.equals(p.getKey())) {
            NetworkProxy proxy = NetworkProxy.current();
            CharSequence mode = getText(proxy.mode().label());
            p.setSummary(proxy.mode().isManual() ? getString(R.string.proxy_summary, mode, proxy.authority()) : mode);
        } else if (GitHubToken.KEY.equals(p.getKey())) {
            p.setSummary(GitHubToken.isSaved(getActivity()) ? R.string.github_token_saved : R.string.github_token_anonymous);
        } else if (p instanceof EditTextPreference field) {
            if (LfsDownloadSettings.THRESHOLD_MB.equals(p.getKey())) {
                p.setSummary(getString(R.string.pref_lfs_download_threshold_summary,
                        LfsDownloadSettings.getThresholdMb(getActivity())));
            } else {
                p.setSummary(field.getText());
            }
        } else if (p instanceof ListPreference listPreference) {
            p.setSummary(listPreference.getEntry());
        }
        if ("pref_default_directory".equals(p.getKey())) {
            String sdcard = Environment.getExternalStorageDirectory().getAbsolutePath();
            String localPath = PreferenceManager.getDefaultSharedPreferences(getActivity()).getString("pref_default_directory", sdcard + "/Git");
            p.setSummary(localPath);
        }
    }

    @Override
    public void onActivityResult(int requestCode, int resultCode, Intent data) {
        if (requestCode == 1 && resultCode == 1) {
            SharedPreferences.Editor edit = PreferenceManager.getDefaultSharedPreferences(getActivity()).edit();
            edit.putString("pref_default_directory", data.getStringExtra("selected_folder")).commit();
            updatePrefSummary(findPreference("pref_default_directory"));
        }
    }
}
