package com.Sonic853.OpenGit.services;

import android.app.PendingIntent;
import android.content.Intent;
import android.util.Log;
import com.Sonic853.OpenGit.R;
import com.Sonic853.OpenGit.database.ProjectsDataSource;
import com.Sonic853.OpenGit.utils.GitUtils;
import java.security.cert.CertPathValidatorException;
import org.eclipse.jgit.api.errors.TransportException;

public class GitClone extends GitService {
    protected static boolean sRunning = false;
    protected static int sCurrent = 0;

    public GitClone() {
        super("Git Clone Service");
    }

    @Override
    protected void onHandleIntent(Intent intent) {
        super.onHandleIntent(intent);
        startNotification(getString(R.string.progress_clone), CHANNEL_START_ID);
        if (this.mProject == null) {
            finishNotificationBigMessage(getString(R.string.clone_failed), getString(R.string.project_not_found), "CLONE_COMPLETED", null, CHANNEL_ERROR_ID);
            return;
        }
        sRunning = true;
        sCurrent = this.mProject.getId();
        updateProjectState("CLONING");
        broadcastMessage(getString(R.string.clone_started, mProject.getName()), "CLONE_COMPLETED");
        try {
            // Modern CloneCommand cleans up the repository after a failed fetch.
            String approvedUrl = intent.getStringExtra("approved_certificate_url");
            GitUtils.cloneRepository(mProject, this, approvedUrl != null && approvedUrl.equals(mProject.getUrl()));
            updateProjectState("CLONED");
            finishNotificationSmallMessage(getString(R.string.clone_finished, mProject.getName()), "CLONE_COMPLETED", createProjectPendingIntent(this, mProject.getId()), CHANNEL_FINISHED_ID);
        } catch (TransportException e) {
            Log.e("Pocket Git", "", e);
            updateProjectState("FAILED");
            if (containsException(e, CertPathValidatorException.class)) {
                try {
                    Intent intentClone = new Intent(getApplicationContext(), GitClone.class);
                    intentClone.putExtra("id", Integer.toString(this.mProject.getId()));
                    intentClone.putExtra("approved_certificate_url", mProject.getUrl());
                    PendingIntent pendingIntent = PendingIntent.getService(this, mProject.getId(), intentClone,
                            PendingIntent.FLAG_ONE_SHOT | PendingIntent.FLAG_CANCEL_CURRENT | PendingIntent.FLAG_IMMUTABLE);
                    finishNotificationRetry(getString(R.string.clone_project_failed, mProject.getName()), getString(R.string.invalid_certificate),
                            "CLONE_COMPLETED", getString(R.string.ignore_certificate_once), pendingIntent, null, CHANNEL_ERROR_ID);
                } catch (Exception e2) {
                    finishNotificationBigMessage(getString(R.string.clone_project_failed, mProject.getName()), e.getMessage(), "CLONE_COMPLETED", createMainPendingIntent(this), CHANNEL_ERROR_ID);
                }
            } else {
                finishNotificationBigMessage(getString(R.string.clone_project_failed, mProject.getName()), e.getMessage(), "CLONE_COMPLETED", createMainPendingIntent(this), CHANNEL_ERROR_ID);
            }
            clearPasswordIfUnauthorized(e);
        } catch (Exception e3) {
            String message = e3.getMessage();
            if (e3.getCause() != null) {
                message = e3.getCause().getMessage();
            }
            Log.e("Pocket Git", "", e3);
            updateProjectState("FAILED");
            finishNotificationBigMessage(getString(R.string.clone_project_failed, mProject.getName()), message, "CLONE_COMPLETED", createMainPendingIntent(this), CHANNEL_ERROR_ID);
        }
        sRunning = false;
    }

    private boolean containsException(Throwable e, Class<?> needle) {
        if (needle.isInstance(e)) {
            return true;
        }
        if (e.getCause() == null) {
            return false;
        }
        return containsException(e.getCause(), needle);
    }

    protected void updateProjectState(String state) {
        ProjectsDataSource datasource = new ProjectsDataSource(this);
        datasource.open();
        datasource.updateState(Integer.toString(this.mId), state);
        datasource.close();
    }

    public static boolean isCloning(int id) {
        return sRunning && sCurrent == id;
    }
}
