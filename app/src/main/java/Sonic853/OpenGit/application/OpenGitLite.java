package com.Sonic853.OpenGit.application;

import android.app.Application;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.content.Context;
import android.os.Build;
import android.os.StrictMode;
import coil3.ComponentRegistry;
import coil3.ImageLoader;
import coil3.SingletonImageLoader;
import coil3.Uri;
import coil3.network.okhttp.OkHttpNetworkFetcher;
import com.Sonic853.OpenGit.R;
import com.Sonic853.OpenGit.services.GitService;
import com.Sonic853.OpenGit.utils.Appearance;
import com.Sonic853.OpenGit.utils.GitLfs;
import com.Sonic853.OpenGit.utils.NetworkProxy;
import java.util.Locale;
import kotlin.jvm.JvmClassMappingKt;
import okhttp3.Call;
import okhttp3.OkHttpClient;
import org.eclipse.jgit.nls.NLS;

public class OpenGitLite extends Application implements SingletonImageLoader.Factory {
    @Override
    public void onCreate() {
        super.onCreate();
        NetworkProxy.initialize(this);
        Appearance.applyNightMode(this);
        // JGit uses its own per-thread bundles; new Git workers inherit the UI language.
        NLS.setLocale(Locale.SIMPLIFIED_CHINESE);
        // Android has no writable desktop home for JGit's config or SSH host keys.
        System.setProperty("user.home", getFilesDir().getAbsolutePath());
        GitLfs.register();
        StrictMode.VmPolicy.Builder builder = new StrictMode.VmPolicy.Builder();
        StrictMode.setVmPolicy(builder.build());
        if (Build.VERSION.SDK_INT >= 26) {
            NotificationManager notificationManager = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
            NotificationChannel channelStart = new NotificationChannel(GitService.CHANNEL_START_ID, getString(R.string.channel_start), NotificationManager.IMPORTANCE_LOW);
            channelStart.setDescription(getString(R.string.channel_start_description));
            notificationManager.createNotificationChannel(channelStart);
            NotificationChannel channelFinished = new NotificationChannel(GitService.CHANNEL_FINISHED_ID, getString(R.string.channel_finished), NotificationManager.IMPORTANCE_LOW);
            channelFinished.setDescription(getString(R.string.channel_finished_description));
            notificationManager.createNotificationChannel(channelFinished);
            NotificationChannel channelError = new NotificationChannel(GitService.CHANNEL_ERROR_ID, getString(R.string.channel_error), NotificationManager.IMPORTANCE_HIGH);
            channelError.setDescription(getString(R.string.channel_error_description));
            notificationManager.createNotificationChannel(channelError);
        }
    }

    @Override
    public ImageLoader newImageLoader(Context context) {
        OkHttpClient client = new OkHttpClient();
        Call.Factory calls = request -> NetworkProxy.current().configure(client).newCall(request);
        return new ImageLoader.Builder(context)
                .components(new ComponentRegistry.Builder()
                        .add(OkHttpNetworkFetcher.factory(calls), JvmClassMappingKt.getKotlinClass(Uri.class))
                        .build())
                .build();
    }
}
