package com.Sonic853.OpenGit.services;

import android.content.Intent;
import android.util.Log;
import com.Sonic853.OpenGit.R;
import com.Sonic853.OpenGit.utils.GitUtils;
import org.eclipse.jgit.api.errors.TransportException;

public class GitFetch extends GitService {
    public GitFetch() {
        super("Git Pull Service");
    }

    @Override
    protected void onHandleIntent(Intent intent) {
        super.onHandleIntent(intent);
        startNotification(getString(R.string.progress_fetch), CHANNEL_START_ID);
        String remote = intent.getStringExtra("remote");
        if (this.mProject == null) {
            finishNotificationBigMessage(getString(R.string.fetch_failed), getString(R.string.project_not_found), "FECTH_COMPLETED", null, CHANNEL_ERROR_ID);
            return;
        }
        try {
            GitUtils.fetchRepository(this.mProject, this, remote);
            finishNotificationSmallMessage(getString(R.string.fetch_finished, mProject.getName()), "FECTH_COMPLETED", createProjectPendingIntent(this, mProject.getId()), CHANNEL_FINISHED_ID);
        } catch (TransportException e) {
            Log.e("Pocket Git", "", e);
            finishNotificationBigMessage(getString(R.string.fetch_project_failed, mProject.getName()), e.getMessage(), "FECTH_COMPLETED", createProjectPendingIntent(this, mProject.getId()), CHANNEL_ERROR_ID);
            clearPasswordIfUnauthorized(e);
        } catch (Exception e2) {
            String message = e2.getMessage();
            if (e2.getCause() != null) {
                message = e2.getCause().getMessage();
            }
            Log.e("Pocket Git", "", e2);
            finishNotificationBigMessage(getString(R.string.fetch_project_failed, mProject.getName()), message, "FECTH_COMPLETED", createProjectPendingIntent(this, mProject.getId()), CHANNEL_ERROR_ID);
        }
    }
}
