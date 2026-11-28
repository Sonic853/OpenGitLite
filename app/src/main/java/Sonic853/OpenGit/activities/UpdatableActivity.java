package com.Sonic853.OpenGit.activities;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.os.Bundle;
import android.view.View;
import android.widget.Toast;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.app.ActivityCompat;
import com.Sonic853.OpenGit.R;
import com.Sonic853.OpenGit.utils.Appearance;
import com.Sonic853.OpenGit.utils.FontUtils;
import com.google.android.material.color.MaterialColors;
import com.google.android.material.snackbar.Snackbar;

public abstract class UpdatableActivity extends AppCompatActivity {
    public static final String CLONE_UPDATE_BROADCAST = "CLONE_COMPLETED";
    public static final String FETCH_COMPLETED = "FECTH_COMPLETED";
    public static final String PULL_COMPLETED = "PULL_COMPLETED";
    public static final String PUSH_COMPLETED = "PUSH_COMPLETED";
    private int appliedTheme;

    public static String updateBroadcastAction(Context context) {
        return context.getPackageName() + ".UPDATE_BROADCAST";
    }

    private BroadcastReceiver mUpdateReceiver = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            UpdatableActivity.this.onUpdateData(intent);
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        appliedTheme = Appearance.theme(this);
        setTheme(appliedTheme);
        super.onCreate(savedInstanceState);
    }

    final void refreshPalette() {
        if (appliedTheme != Appearance.theme(this) && !isFinishing()) {
            ActivityCompat.recreate(this);
        }
    }

    protected void onUpdateData(Intent intent) {
        Toast.makeText(this, intent.getStringExtra("message"), Toast.LENGTH_SHORT).show();
    }

    @Override
    protected void onResume() {
        registerReceiver(this.mUpdateReceiver, new IntentFilter(updateBroadcastAction(this)));
        super.onResume();
        // An activity paused behind Settings also needs to pick up the new palette.
        refreshPalette();
    }

    @Override
    protected void onPause() {
        unregisterReceiver(this.mUpdateReceiver);
        super.onPause();
    }

    @Override
    protected void onPostCreate(Bundle savedInstanceState) {
        super.onPostCreate(savedInstanceState);
        FontUtils.setRobotoFont(this, getWindow().getDecorView());
    }

    protected void showErrorSnackBar(View view, String message) {
        final Snackbar snackbar = themedSnackBar(view, message, Snackbar.LENGTH_INDEFINITE);
        snackbar.setAction(R.string.button_ok, new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                snackbar.dismiss();
            }
        });
        snackbar.show();
    }

    protected void showSnackBar(View view, String message, int length) {
        themedSnackBar(view, message, length).show();
    }

    protected void showSnackBar(View view, String message, int length, String actionMessage, View.OnClickListener action) {
        themedSnackBar(view, message, length).setAction(actionMessage, action).show();
    }

    private Snackbar themedSnackBar(View view, String message, int length) {
        int foreground = getColor(R.color.appearance_on_primary);
        return Snackbar.make(view, message, length)
                .setBackgroundTint(MaterialColors.getColor(view, androidx.appcompat.R.attr.colorPrimaryDark))
                .setTextColor(foreground)
                .setActionTextColor(foreground);
    }
}
