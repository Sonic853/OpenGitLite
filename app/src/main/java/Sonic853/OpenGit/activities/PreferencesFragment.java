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
import com.Sonic853.OpenGit.R;
import com.Sonic853.OpenGit.utils.Appearance;

public class PreferencesFragment extends PreferenceFragment implements SharedPreferences.OnSharedPreferenceChangeListener {
    @Override
    public void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        addPreferencesFromResource(R.xml.preferences);
        initSummary(getPreferenceScreen());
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
        if (p instanceof EditTextPreference) {
            EditTextPreference editTextPref = (EditTextPreference) p;
            p.setSummary(editTextPref.getText());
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
