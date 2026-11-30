package com.Sonic853.OpenGit.utils;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.Build;
import android.preference.PreferenceManager;
import com.Sonic853.OpenGit.R;
import com.jcraft.jsch.ProxyHTTP;
import com.jcraft.jsch.ProxySOCKS5;
import java.net.InetSocketAddress;
import java.net.Proxy;
import okhttp3.HttpUrl;
import okhttp3.OkHttpClient;

/** The app's proxy selection, captured separately for each network operation. */
public record NetworkProxy(Mode mode, String host, int port) {
    public static final String KEY = "pref_network_proxy";
    private static final NetworkProxy SYSTEM = new NetworkProxy(Mode.SYSTEM, "", 0);
    private static volatile SharedPreferences preferences;

    public enum Mode {
        SYSTEM(R.string.proxy_system),
        DIRECT(R.string.proxy_direct),
        HTTP(R.string.proxy_http),
        SOCKS5(R.string.proxy_socks5);

        private final int label;

        Mode(int label) { this.label = label; }

        public int label() { return label; }
        public boolean isManual() { return this == HTTP || this == SOCKS5; }

        public boolean isAvailable() {
            // The Java socket implementation only supports SOCKS4 on Android 6.
            return this != SOCKS5 || Build.VERSION.SDK_INT >= Build.VERSION_CODES.N;
        }
    }

    public NetworkProxy {
        if (!mode.isAvailable()) throw new IllegalArgumentException("Proxy type is unavailable");
        if (mode.isManual()) {
            // Canonicalize DNS names and IPv6 literals without issuing a DNS query.
            host = new HttpUrl.Builder().scheme("http").host(host.trim()).build().host();
            if (port < 1 || port > 65535) throw new IllegalArgumentException("Invalid proxy port");
        } else {
            host = "";
            port = 0;
        }
    }

    public static void initialize(Context context) {
        preferences = PreferenceManager.getDefaultSharedPreferences(context.getApplicationContext());
    }

    public static NetworkProxy current() {
        SharedPreferences prefs = preferences;
        if (prefs == null) return SYSTEM;
        String[] fields = prefs.getString(KEY, "").split("\n", -1);
        if (fields.length != 3) return SYSTEM;
        try {
            return new NetworkProxy(Mode.valueOf(fields[0]), fields[1], Integer.parseInt(fields[2]));
        } catch (IllegalArgumentException invalid) {
            return SYSTEM;
        }
    }

    public void save(Context context) {
        PreferenceManager.getDefaultSharedPreferences(context).edit()
                .putString(KEY, mode.name() + "\n" + host + "\n" + port).apply();
    }

    public String authority() {
        return (host.indexOf(':') >= 0 ? "[" + host + "]" : host) + ":" + port;
    }

    Proxy httpProxy() {
        return switch (mode) {
            case SYSTEM -> null;
            case DIRECT -> Proxy.NO_PROXY;
            case HTTP, SOCKS5 -> new Proxy(mode == Mode.HTTP ? Proxy.Type.HTTP : Proxy.Type.SOCKS,
                    InetSocketAddress.createUnresolved(host, port));
        };
    }

    com.jcraft.jsch.Proxy newSshProxy() {
        return switch (mode) {
            case SYSTEM, DIRECT -> null;
            case HTTP -> new ProxyHTTP(host, port);
            case SOCKS5 -> new ProxySOCKS5(host, port);
        };
    }

    public OkHttpClient configure(OkHttpClient client) {
        Proxy proxy = httpProxy();
        return proxy == null ? client : client.newBuilder().proxy(proxy).build();
    }
}
