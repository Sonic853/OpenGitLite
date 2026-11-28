package com.Sonic853.OpenGit.dialogs;

import android.app.Activity;
import android.widget.Toast;
import com.Sonic853.OpenGit.R;
import com.Sonic853.OpenGit.database.ProjectsDataSource;

public final class DeleteCredentialDialog {
    private DeleteCredentialDialog() {}

    public static void show(Activity activity, long id, String name, Runnable onDeleted) {
        new AppDialog(activity).message(activity.getString(R.string.delete_credential_confirm, name))
                .negativeButton(R.string.button_cancel).positiveButton(R.string.button_delete, () -> {
                    try (ProjectsDataSource db = new ProjectsDataSource(activity).open()) {
                        if (db.deleteCredential(id)) onDeleted.run();
                        else Toast.makeText(activity, R.string.credential_in_use, Toast.LENGTH_LONG).show();
                    }
                }).show();
    }
}
