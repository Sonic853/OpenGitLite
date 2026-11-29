package com.Sonic853.OpenGit.services;

import android.app.IntentService;
import android.app.Notification;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import androidx.core.app.NotificationCompat;
import com.Sonic853.OpenGit.R;
import com.Sonic853.OpenGit.activities.FilesActivity;
import com.Sonic853.OpenGit.activities.MainActivity;
import com.Sonic853.OpenGit.activities.UpdatableActivity;
import com.Sonic853.OpenGit.data.Project;
import com.Sonic853.OpenGit.database.ProjectsDataSource;
import com.Sonic853.OpenGit.utils.CredentialStorage;
import org.eclipse.jgit.api.errors.TransportException;
import org.eclipse.jgit.internal.JGitText;
import org.eclipse.jgit.lib.ProgressMonitor;

public abstract class GitService extends IntentService implements ProgressMonitor {
    public static final String CHANNEL_ERROR_ID = "ERROR";
    public static final String CHANNEL_FINISHED_ID = "FINISHED";
    public static final String CHANNEL_START_ID = "START";
    private long lastTime;
    private int completedWork;
    private int totalWork;
    private NotificationCompat.Builder mBuilder;
    protected int mId;
    private NotificationManager mNotifyManager;
    protected Project mProject;

    public GitService(String name) {
        super(name);
        this.lastTime = 0L;
    }

    @Override
    protected void onHandleIntent(Intent intent) {
        this.mId = Integer.valueOf(intent.getStringExtra("id")).intValue();
        ProjectsDataSource datasource = new ProjectsDataSource(this);
        datasource.open();
        this.mProject = datasource.getProject(Integer.toString(this.mId));
        datasource.close();
        this.mNotifyManager = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
        this.mBuilder = new NotificationCompat.Builder(this, CHANNEL_START_ID);
    }

    protected void broadcastMessage(String message, String type) {
        Intent broadcast = new Intent(UpdatableActivity.updateBroadcastAction(this)).setPackage(getPackageName());
        broadcast.putExtra("type", type);
        broadcast.putExtra("message", message);
        sendBroadcast(broadcast);
    }

    protected void clearPasswordIfUnauthorized(TransportException error) {
        String message = error.getMessage();
        if (message != null && (message.contains(JGitText.get().notAuthorized) || message.contains("not authorized"))) {
            CredentialStorage.removePassword(mProject);
        }
    }

    protected void finishWithLfsStatus(int success, String event, String warning) {
        PendingIntent open = createProjectPendingIntent(this, mProject.getId());
        if (warning == null) {
            finishNotificationSmallMessage(getString(success, mProject.getName()), event, open, CHANNEL_FINISHED_ID);
        } else {
            finishNotificationBigMessage(getString(R.string.lfs_download_pending, mProject.getName()),
                    getString(R.string.lfs_download_retry_detail, warning), event, open, CHANNEL_FINISHED_ID);
        }
    }

    public void finishNotificationSmallMessage(String message, String type, PendingIntent pendingIntent, String channelId) {
        this.mBuilder.setChannelId(channelId);
        finishNotification(message, pendingIntent, channelId);
        broadcastMessage(message, type);
    }

    public void finishNotificationBigMessage(String message, String bigMessage, String broadcastType, PendingIntent pendingIntent, String channelId) {
        NotificationCompat.BigTextStyle style = new NotificationCompat.BigTextStyle();
        style.bigText(bigMessage);
        style.setSummaryText(message);
        this.mBuilder.setStyle(style);
        finishNotificationSmallMessage(message, broadcastType, pendingIntent, channelId);
    }

    public void finishNotificationRetry(String message, String bigMessage, String broadcastType, String action, PendingIntent actionIntent, PendingIntent pendingIntent, String channelId) {
        NotificationCompat.BigTextStyle style = new NotificationCompat.BigTextStyle();
        style.bigText(bigMessage);
        style.setSummaryText(message);
        this.mBuilder.setStyle(style);
        this.mBuilder.addAction(new NotificationCompat.Action(R.drawable.ic_action_refresh, action, actionIntent));
        finishNotificationSmallMessage(message, broadcastType, pendingIntent, channelId);
    }

    private void finishNotification(String message, PendingIntent pendingIntent, String channelId) {
        this.mBuilder.setOngoing(false);
        this.mBuilder.setChannelId(channelId);
        if (pendingIntent != null) {
            this.mBuilder.setAutoCancel(true);
            this.mBuilder.setContentIntent(pendingIntent);
        }
        this.mBuilder.setProgress(0, 0, false);
        this.mBuilder.setContentText(message);
        this.mNotifyManager.notify(0, this.mBuilder.build());
    }

    protected void startNotification(String title, String channelId) {
        this.mBuilder.setOngoing(true);
        this.mBuilder.setChannelId(channelId);
        this.mBuilder.setContentTitle(title).setContentText(getString(R.string.progress_starting)).setSmallIcon(R.drawable.ic_notification);
        Notification notification = this.mBuilder.build();
        startForeground(this.mId, notification);
        this.mNotifyManager.notify(this.mId, notification);
    }

    @Override
    public void beginTask(String title, int totalWork) {
        this.totalWork = totalWork;
        completedWork = 0;
        JGitText git = JGitText.get();
        String remotePrefix = git.prefixRemote + " ";
        if (title.startsWith(remotePrefix)) {
            // Standard Git servers send these progress labels over the wire in English.
            String phase = title.substring(remotePrefix.length());
            String translated = switch (phase) {
                case "Enumerating objects" -> getString(R.string.progress_enumerating);
                case "Counting objects" -> git.countingObjects;
                case "Compressing objects" -> git.compressingObjects;
                case "Writing objects" -> git.writingObjects;
                case "Resolving deltas" -> git.resolvingDeltas;
                default -> phase;
            };
            title = remotePrefix + translated;
        } else if (title.startsWith("Get ") && title.endsWith("..idx")) {
            title = getString(R.string.progress_get_pack_index, title.substring(4));
        }
        mBuilder.setContentText(title);
        update(0);
    }

    @Override
    public void update(int completed) {
        completedWork += completed;
        long currentTime = System.currentTimeMillis();
        if (currentTime > this.lastTime + 1000) {
            this.mBuilder.setProgress(totalWork, completedWork, totalWork == UNKNOWN);
            this.mBuilder.setChannelId(CHANNEL_START_ID);
            this.mNotifyManager.notify(this.mId, this.mBuilder.build());
            this.lastTime = currentTime;
        }
    }

    @Override public void start(int totalTasks) {}
    @Override public void endTask() {}
    @Override public boolean isCancelled() { return false; }
    @Override public void showDuration(boolean enabled) {}

    protected PendingIntent createProjectPendingIntent(Context context, int projectId) {
        Intent notificationIntent = new Intent(context, FilesActivity.class);
        notificationIntent.setFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        notificationIntent.putExtra("id", String.valueOf(projectId));
        return PendingIntent.getActivity(context, projectId, notificationIntent,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
    }

    protected PendingIntent createMainPendingIntent(Context context) {
        Intent notificationIntent = new Intent(context, MainActivity.class);
        notificationIntent.setFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        return PendingIntent.getActivity(context, 0, notificationIntent,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
    }
}
