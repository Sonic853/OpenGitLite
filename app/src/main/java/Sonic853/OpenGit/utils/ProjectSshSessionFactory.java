package com.Sonic853.OpenGit.utils;

import com.jcraft.jsch.HostKeyRepository;
import com.jcraft.jsch.JSch;
import com.jcraft.jsch.JSchException;
import com.jcraft.jsch.Session;
import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import org.eclipse.jgit.errors.TransportException;
import org.eclipse.jgit.transport.CredentialsProvider;
import org.eclipse.jgit.transport.RemoteSession;
import org.eclipse.jgit.transport.URIish;
import org.eclipse.jgit.transport.ssh.jsch.JschConfigSessionFactory;
import org.eclipse.jgit.transport.ssh.jsch.OpenSshConfig;
import org.eclipse.jgit.util.FS;
import com.Sonic853.OpenGit.data.Project;

/** A transport owns its credentials; only the app's known-hosts file is shared. */
final class ProjectSshSessionFactory extends JschConfigSessionFactory {
    private static HostKeyRepository hostKeys;
    private final Project project;
    private final NetworkProxy proxy;

    ProjectSshSessionFactory(Project project, NetworkProxy proxy) {
        this.project = project;
        this.proxy = proxy;
    }

    @Override
    public RemoteSession getSession(URIish uri, CredentialsProvider credentials, FS fs, int timeout)
            throws TransportException {
        String username = project == null ? null : CredentialStorage.getUsername(project);
        if (uri.getUser() == null && authentication() == Project.PASSWORD
                && username != null && !username.isEmpty()) {
            uri = uri.setUser(username);
        }
        return super.getSession(uri, credentials, fs, timeout);
    }

    @Override
    protected JSch createDefaultJSch(FS fs) throws JSchException {
        JSch jsch = super.createDefaultJSch(fs);
        jsch.setHostKeyRepository(knownHosts(fs.userHome()));
        if (authentication() == Project.PRIVATE_KEY) {
            LocalKey key = project.getPrivateKey();
            if (key == null) throw new JSchException("未设置私钥文件");
            jsch.removeAllIdentity();
            String phrase = CredentialStorage.getPassphrase(key);
            try {
                byte[] bytes = key.privateBytes();
                try {
                    jsch.addIdentity(key.name, bytes, null, phrase == null ? null : phrase.getBytes(StandardCharsets.UTF_8));
                } finally {
                    Arrays.fill(bytes, (byte) 0);
                }
            } catch (IOException | IllegalStateException e) {
                throw new JSchException("无法读取私钥文件", e);
            }
        }
        return jsch;
    }

    private int authentication() { return project == null ? Project.NONE : project.getAuthentication(); }

    private static synchronized HostKeyRepository knownHosts(File home) throws JSchException {
        if (hostKeys == null) {
            File file = new File(home, "known_hosts");
            try {
                file.createNewFile();
            } catch (IOException e) {
                throw new JSchException("无法打开 SSH 已知主机文件：" + file, e);
            }
            JSch jsch = new JSch();
            jsch.setKnownHosts(file.getAbsolutePath());
            hostKeys = jsch.getHostKeyRepository();
        }
        return hostKeys;
    }

    @Override
    protected void configure(OpenSshConfig.Host host, Session session) {
        session.setProxy(proxy.newSshProxy());
        String address = session.getHostKeyAlias();
        if (address == null) {
            address = session.getPort() == 22 ? session.getHost()
                    : "[" + session.getHost() + "]:" + session.getPort();
        }
        boolean firstConnection = session.getHostKeyRepository().getHostKey(address, null).length == 0;
        session.setConfig("StrictHostKeyChecking", firstConnection ? "no" : "yes");
        if (authentication() == Project.PASSWORD) {
            session.setConfig("PreferredAuthentications", "password,publickey");
            session.setPassword(CredentialStorage.getPassword(project));
        } else if (authentication() == Project.PRIVATE_KEY) {
            session.setConfig("PreferredAuthentications", "publickey");
        }
    }
}
