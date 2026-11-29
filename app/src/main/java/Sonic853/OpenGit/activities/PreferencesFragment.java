package com.Sonic853.OpenGit.activities;

import android.content.Intent;
import android.content.SharedPreferences;
import android.os.Bundle;
import android.os.Environment;
import android.preference.EditTextPreference;
import android.preference.ListPreference;
import android.preference.Preference;
import android.preference.PreferenceFragment;
import android.preference.PreferenceGroup;
import android.preference.PreferenceManager;
import android.widget.Toast;
import com.Sonic853.OpenGit.R;
import com.Sonic853.OpenGit.data.LocalCredential;
import com.Sonic853.OpenGit.database.ProjectsDataSource;
import com.Sonic853.OpenGit.utils.Appearance;
import com.Sonic853.OpenGit.utils.LfsDownloadSettings;
import java.util.List;

public class PreferencesFragment extends PreferenceFragment implements SharedPreferences.OnSharedPreferenceChangeListener {
    @Override
    public void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        addPreferencesFromResource(R.xml.preferences);
        initSummary(getPreferenceScreen());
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
        if (p instanceof EditTextPreference field) {
            if (LfsDownloadSettings.THRESHOLD_MB.equals(p.getKey())) {
                p.setSummary(getString(R.string.pref_lfs_download_threshold_summary,
                        LfsDownloadSettings.getThresholdMb(getActivity())));
            } else {
                p.setSummary(field.getText());
            }
        } else if (p instanceof ListPreference listPreference) {
            p.setSummary(listPreference.getEntry());
        }
        if (p != null && p.getKey().equals("pref_default_directory")) {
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
