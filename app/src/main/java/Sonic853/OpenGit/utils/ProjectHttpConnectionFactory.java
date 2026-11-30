package com.Sonic853.OpenGit.utils;

import java.io.IOException;
import java.net.Proxy;
import java.net.URL;
import java.security.GeneralSecurityException;
import org.eclipse.jgit.transport.http.HttpConnection;
import org.eclipse.jgit.transport.http.JDKHttpConnectionFactory;

/** JGit can reuse Basic auth across a port change on redirect. Check before opening every connection. */
final class ProjectHttpConnectionFactory extends JDKHttpConnectionFactory {
    private final URL origin;
    private final boolean restrictOrigin;
    private final boolean trustOnce;
    private final Proxy proxy;

    ProjectHttpConnectionFactory(URL origin, boolean restrictOrigin, boolean trustOnce, Proxy proxy) {
        this.origin = origin;
        this.restrictOrigin = restrictOrigin;
        this.trustOnce = trustOnce;
        this.proxy = proxy;
    }

    private boolean sameOrigin(URL url) {
        if (origin == null) return false;
        int port = url.getPort() < 0 ? url.getDefaultPort() : url.getPort();
        int originPort = origin.getPort() < 0 ? origin.getDefaultPort() : origin.getPort();
        return url.getProtocol().equalsIgnoreCase(origin.getProtocol())
                && url.getHost().equalsIgnoreCase(origin.getHost()) && port == originPort;
    }

    private void checkOrigin(URL url) throws IOException {
        if (restrictOrigin && !sameOrigin(url)) throw new IOException("凭证不能用于重定向后的服务器");
    }

    @Override
    public HttpConnection create(URL url) throws IOException {
        checkOrigin(url);
        return proxy == null ? super.create(url) : super.create(url, proxy);
    }

    @Override
    public HttpConnection create(URL url, Proxy systemProxy) throws IOException {
        checkOrigin(url);
        return super.create(url, proxy == null ? systemProxy : proxy);
    }

    @Override
    public GitSession newSession() {
        GitSession session = super.newSession();
        return new GitSession() {
            @Override
            public HttpConnection configure(HttpConnection connection, boolean sslVerify)
                    throws IOException, GeneralSecurityException {
                URL url = connection.getURL();
                boolean approved = trustOnce && "https".equalsIgnoreCase(url.getProtocol()) && sameOrigin(url);
                return session.configure(connection, sslVerify && !approved);
            }

            @Override
            public void close() {
                session.close();
            }
        };
    }
}
