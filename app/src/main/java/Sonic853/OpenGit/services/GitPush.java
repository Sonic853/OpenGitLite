package com.Sonic853.OpenGit.services;

import android.content.Intent;
import android.util.Log;
import com.Sonic853.OpenGit.R;
import com.Sonic853.OpenGit.utils.GitUtils;
import org.eclipse.jgit.api.errors.TransportException;
import org.eclipse.jgit.transport.PushResult;
import org.eclipse.jgit.transport.RemoteRefUpdate;

public class GitPush extends GitService {
    public GitPush() {
        super("Git Push Service");
    }

    @Override
    protected void onHandleIntent(Intent intent) {
        super.onHandleIntent(intent);
        startNotification(getString(R.string.progress_push), CHANNEL_START_ID);
        String remote = intent.getStringExtra("remote");
        boolean pushTags = intent.getBooleanExtra("push_tags", false);
        if (this.mProject == null) {
            finishNotificationBigMessage(getString(R.string.push_failed), getString(R.string.project_not_found), "PUSH_COMPLETED", null, CHANNEL_ERROR_ID);
            return;
        }
        try {
            reportPush(GitUtils.pushRepository(mProject, this, remote, pushTags));
        } catch (TransportException e) {
            Log.e("Pocket Git", "", e);
            finishNotificationBigMessage(getString(R.string.push_project_failed, mProject.getName()), e.getMessage(), "PUSH_COMPLETED", createProjectPendingIntent(this, mProject.getId()), CHANNEL_ERROR_ID);
            clearPasswordIfUnauthorized(e);
        } catch (Exception e2) {
            String message = e2.getMessage();
            if (e2.getCause() != null) {
                message = e2.getCause().getMessage();
            }
            Log.e("Pocket Git", "", e2);
            finishNotificationBigMessage(getString(R.string.push_project_failed, mProject.getName()), message, "PUSH_COMPLETED", createProjectPendingIntent(this, mProject.getId()), CHANNEL_ERROR_ID);
        }
    }

    private void reportPush(Iterable<PushResult> results) {
        boolean failed = false;
        StringBuilder details = new StringBuilder();
        for (PushResult result : results) {
            for (RemoteRefUpdate update : result.getRemoteUpdates()) {
                int reason = switch (update.getStatus()) {
                    case REJECTED_NODELETE -> R.string.push_no_delete;
                    case REJECTED_NONFASTFORWARD -> R.string.push_non_fast_forward;
                    case REJECTED_REMOTE_CHANGED -> R.string.push_remote_changed;
                    case REJECTED_OTHER_REASON -> R.string.push_ref_rejected;
                    case NOT_ATTEMPTED, AWAITING_REPORT -> R.string.push_update_incomplete;
                    case OK, UP_TO_DATE, NON_EXISTING -> 0;
                };
                if (reason != 0) {
                    failed = true;
                    details.append(update.getRemoteName()).append("：").append(getString(reason)).append('\n');
                    if (update.getMessage() != null) {
                        details.append(update.getMessage()).append('\n');
                    }
                }
            }
            details.append(result.getMessages()).append('\n');
        }
        String message = getString(failed ? R.string.push_project_failed : R.string.push_finished, mProject.getName());
        String text = details.toString().trim();
        if (text.isEmpty()) {
            finishNotificationSmallMessage(message, "PUSH_COMPLETED", createProjectPendingIntent(this, mProject.getId()), CHANNEL_FINISHED_ID);
        } else {
            finishNotificationBigMessage(message, text, "PUSH_COMPLETED", createProjectPendingIntent(this, mProject.getId()),
                    failed ? CHANNEL_ERROR_ID : CHANNEL_FINISHED_ID);
        }
    }
}
