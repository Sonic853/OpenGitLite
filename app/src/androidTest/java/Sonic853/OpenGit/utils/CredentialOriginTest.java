package com.Sonic853.OpenGit.utils;

import com.Sonic853.OpenGit.data.Project;
import java.io.IOException;
import java.net.Proxy;
import java.net.URL;
import org.eclipse.jgit.transport.URIish;
import org.junit.Test;
import static org.junit.Assert.*;

public class CredentialOriginTest {
    @Test
    public void authenticationStaysWithTheProjectOriginIncludingRedirectPorts() throws Exception {
        Project project = new Project(1, "repo", "https://example.invalid/repo", "/repo",
                Project.PASSWORD, "work", "", "", Project.STATE_CLONED);
        assertTrue(GitUtils.usesProjectAuthentication(project, new URIish("https://work@example.invalid:443/mirror")));
        for (String other : new String[]{"https://example.invalid:444/repo", "http://example.invalid/repo",
                "https://other.invalid/repo", "https://personal@example.invalid/repo", "git@example.invalid:repo"}) {
            assertFalse(other, GitUtils.usesProjectAuthentication(project, new URIish(other)));
        }
        ProjectHttpConnectionFactory connections = new ProjectHttpConnectionFactory(new URL(project.getUrl()), true, false, null);
        URL redirect = new URL("https://example.invalid:444/repo/info/refs");
        assertThrows(IOException.class, () -> connections.create(redirect, Proxy.NO_PROXY));
        assertThrows(IOException.class, () -> connections.create(redirect));
    }
}
