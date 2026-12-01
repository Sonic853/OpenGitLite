package com.Sonic853.OpenGit.application;

import android.app.Application;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.content.Context;
import android.os.Build;
import android.os.StrictMode;
import android.util.Log;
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
import java.io.IOException;
import java.io.InputStream;
import java.security.GeneralSecurityException;
import java.security.KeyStore;
import java.security.cert.CertificateFactory;
import java.security.cert.X509Certificate;
import java.util.Locale;
import javax.net.ssl.SSLContext;
import javax.net.ssl.TrustManager;
import javax.net.ssl.TrustManagerFactory;
import javax.net.ssl.X509TrustManager;
import kotlin.jvm.JvmClassMappingKt;
import okhttp3.Call;
import okhttp3.HttpUrl;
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
        OkHttpClient avatarClient = legacyAvatarClient(context, client);
        Call.Factory calls = request -> {
            HttpUrl url = request.url();
            boolean githubAvatar = url.isHttps() && url.port() == 443 && "avatars.githubusercontent.com".equals(url.host());
            return NetworkProxy.current().configure(githubAvatar ? avatarClient : client).newCall(request);
        };
        return new ImageLoader.Builder(context)
                .components(new ComponentRegistry.Builder()
                        .add(OkHttpNetworkFetcher.factory(calls), JvmClassMappingKt.getKotlinClass(Uri.class))
                        .build())
                .build();
    }

    private static OkHttpClient legacyAvatarClient(Context context, OkHttpClient client) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N_MR1) return client;
        // Android 6/7.0 lack the root used by the avatar CDN. Use the official
        // https://letsencrypt.org/certs/isrgrootx1.pem only for that HTTPS host.
        try (InputStream pem = context.getResources().openRawResource(R.raw.isrg_root_x1)) {
            KeyStore roots = KeyStore.getInstance(KeyStore.getDefaultType());
            roots.load(null);
            int index = 0;
            for (X509Certificate root : client.x509TrustManager().getAcceptedIssuers()) {
                roots.setCertificateEntry("system-" + index++, root);
            }
            roots.setCertificateEntry("isrg-root-x1", CertificateFactory.getInstance("X.509").generateCertificate(pem));
            TrustManagerFactory factory = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm());
            factory.init(roots);
            X509TrustManager trust = (X509TrustManager) factory.getTrustManagers()[0];
            SSLContext tls = SSLContext.getInstance("TLS");
            tls.init(null, new TrustManager[]{trust}, null);
            return client.newBuilder().sslSocketFactory(tls.getSocketFactory(), trust).followRedirects(false).build();
        } catch (GeneralSecurityException | IOException e) {
            Log.w("OpenGitLite", "Could not load the GitHub avatar CA", e);
            return client;
        }
    }
}
