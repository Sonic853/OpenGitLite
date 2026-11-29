package com.Sonic853.OpenGit.services;

import android.content.Intent;
import android.util.Log;
import com.Sonic853.OpenGit.R;
import com.Sonic853.OpenGit.utils.GitUtils;
import org.eclipse.jgit.api.errors.TransportException;

public class GitPull extends GitService {
    public GitPull() {
        super("Git Pull Service");
    }

    @Override
    protected void onHandleIntent(Intent intent) {
        super.onHandleIntent(intent);
        startNotification(getString(R.string.progress_pull), CHANNEL_START_ID);
        String remote = intent.getStringExtra("remote");
        if (this.mProject == null) {
            finishNotificationBigMessage(getString(R.string.pull_failed), getString(R.string.project_not_found), "PULL_COMPLETED", null, CHANNEL_ERROR_ID);
            return;
        }
        try {
            String lfsWarning = GitUtils.pullRepository(this.mProject, this, remote);
            finishWithLfsStatus(R.string.pull_finished, "PULL_COMPLETED", lfsWarning);
        } catch (TransportException e) {
            Log.e("Pocket Git", "", e);
            finishNotificationBigMessage(getString(R.string.pull_project_failed, mProject.getName()), e.getMessage(), "PULL_COMPLETED", createProjectPendingIntent(this, mProject.getId()), CHANNEL_ERROR_ID);
            clearPasswordIfUnauthorized(e);
        } catch (Exception e2) {
            String message = e2.getMessage();
            if (e2.getCause() != null) {
                message = e2.getCause().getMessage();
            }
            Log.e("Pocket Git", "", e2);
            finishNotificationBigMessage(getString(R.string.pull_project_failed, mProject.getName()), message, "PULL_COMPLETED", createProjectPendingIntent(this, mProject.getId()), CHANNEL_ERROR_ID);
        }
    }
}
