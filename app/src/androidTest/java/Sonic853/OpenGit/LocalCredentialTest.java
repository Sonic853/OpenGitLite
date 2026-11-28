package com.Sonic853.OpenGit;

import android.content.Context;
import android.content.ContextWrapper;
import android.content.Intent;
import android.database.Cursor;
import android.database.DatabaseErrorHandler;
import android.database.sqlite.SQLiteDatabase;
import android.net.Uri;
import android.provider.OpenableColumns;
import android.util.Base64;
import androidx.test.platform.app.InstrumentationRegistry;
import com.Sonic853.OpenGit.data.LocalCredential;
import com.Sonic853.OpenGit.data.Project;
import com.Sonic853.OpenGit.database.PocketDbHelper;
import com.Sonic853.OpenGit.database.ProjectsDataSource;
import com.Sonic853.OpenGit.utils.CredentialCipher;
import com.Sonic853.OpenGit.utils.CredentialStorage;
import com.Sonic853.OpenGit.utils.GitUtils;
import com.Sonic853.OpenGit.utils.KeyShareProvider;
import com.Sonic853.OpenGit.utils.LocalKey;
import com.jcraft.jsch.Buffer;
import com.jcraft.jsch.KeyPair;
import com.jcraft.jsch.Signature;
import java.io.ByteArrayInputStream;
import java.io.DataInputStream;
import java.io.File;
import java.io.FileNotFoundException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.security.MessageDigest;
import org.eclipse.jgit.api.Git;
import org.eclipse.jgit.lib.Repository;
import org.eclipse.jgit.lib.NullProgressMonitor;
import org.eclipse.jgit.revwalk.RevCommit;
import org.eclipse.jgit.transport.RefSpec;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import static org.junit.Assert.*;

public class LocalCredentialTest {
    private static final String URL = "https://example.invalid/repo.git";
    private final Context app = InstrumentationRegistry.getInstrumentation().getTargetContext();
    @Rule public TemporaryFolder temp = new TemporaryFolder(app.getCacheDir());
    private Context isolated;

    @Before
    public void isolateDatabase() {
        isolated = new ContextWrapper(app) {
            @Override public File getDatabasePath(String name) { return new File(temp.getRoot(), name); }
            @Override public SQLiteDatabase openOrCreateDatabase(String name, int mode,
                    SQLiteDatabase.CursorFactory factory, DatabaseErrorHandler handler) {
                return super.openOrCreateDatabase(getDatabasePath(name).getPath(), mode, factory, handler);
            }
        };
    }

    @Test
    public void upgradeDropsOnlyOldProjectSettings() {
        try (SQLiteDatabase old = SQLiteDatabase.openOrCreateDatabase(isolated.getDatabasePath(PocketDbHelper.DATABASE_NAME), null)) {
            old.execSQL("CREATE TABLE projects(id INTEGER PRIMARY KEY,name TEXT,url TEXT,local_path TEXT,"
                    + "authentication INTEGER,username TEXT,password TEXT,privatekey TEXT,state TEXT)");
            old.execSQL("INSERT INTO projects VALUES (42,'repo','https://user:old@example.invalid/repo',"
                    + "'/sdcard/repo',1,'user','old','/old/key','CLONED')");
            old.setVersion(2);
        }
        try (ProjectsDataSource db = new ProjectsDataSource(isolated).open()) {
            assertTrue(db.getCredentials().isEmpty());
            Project p = db.getProject("42");
            assertEquals("/sdcard/repo", p.getLocalPath());
            assertEquals(Project.STATE_CLONED, p.getState());
            assertEquals("https://user@example.invalid/repo", p.getUrl());
            assertEquals(Project.DEFAULT, p.credentialId);
            assertEquals(Project.NONE, p.getAuthentication());
            assertNull(p.getPrivateKey());
            assertNull(p.overrides.sealedPassword);
            assertEquals("", p.overrides.username);
        }
    }

    @Test
    public void selectionAndBlankOverridesTrackTheDefaultByField() throws Exception {
        try (ProjectsDataSource db = new ProjectsDataSource(isolated).open()) {
            LocalCredential first = passwordCredential("First", "first-user", "first-secret");
            first.signingKey = LocalKey.generate("sign", first.email);
            first.id = db.saveCredential(first);
            LocalCredential second = passwordCredential("Second", "second-user", "second-secret");
            second.id = db.saveCredential(second);
            assertNull(db.getCredential(0));
            db.setDefaultCredential(first.id);
            LocalCredential fields = new LocalCredential();
            String customId = Long.toString(db.saveProject(null, "custom", URL, "/custom", Project.INDIVIDUAL, fields));
            String pinned = Long.toString(db.saveProject(null, "pinned", URL, "/fixed", first.id, fields));
            String follows = Long.toString(db.saveProject(null, "default", URL, "/default", Project.DEFAULT, fields));
            for (String id : new String[]{customId, pinned, follows}) {
                Project p = db.getProject(id);
                assertEquals("First", p.author("repo author"));
                assertEquals("first-user", p.getUsername());
                assertEquals("first-secret", p.getPassword());
                assertEquals(first.signingKey.ciphertext, p.getSigningKey().ciphertext);
            }
            // Selecting a method without filling in any of its fields also inherits authentication.
            for (int method : new int[]{Project.PASSWORD, Project.PRIVATE_KEY}) {
                fields.authentication = method;
                db.saveProject(customId, "custom", URL, "/custom", Project.INDIVIDUAL, fields);
                assertEquals(Project.PASSWORD, db.getProject(customId).getAuthentication());
                assertEquals("first-secret", db.getProject(customId).getPassword());
            }
            fields.authentication = Project.PASSWORD;
            fields.username = "project-user";
            fields.author = "Project Author";
            db.saveProject(customId, "custom", URL, "/custom", Project.INDIVIDUAL, fields);
            db.setDefaultCredential(second.id);
            Project custom = db.getProject(customId);
            assertEquals(fields.author, custom.author(null));
            assertEquals(second.email, custom.email(null));
            assertEquals(fields.username, custom.getUsername());
            assertEquals("second-secret", custom.getPassword());
            assertNull(custom.getSigningKey());
            assertEquals(first.email, db.getProject(pinned).email(null));
            assertEquals(second.email, db.getProject(follows).email(null));
            fields.username = "";
            fields.sealedPassword = CredentialCipher.sealPassword("project-secret");
            fields.signingKey = first.signingKey;
            db.saveProject(customId, "custom", URL, "/custom", Project.INDIVIDUAL, fields);
            assertEquals("second-user", db.getProject(customId).getUsername());
            assertEquals("project-secret", db.getProject(customId).getPassword());
            assertEquals(first.signingKey.ciphertext, db.getProject(customId).getSigningKey().ciphertext);
            assertFalse(db.deleteCredential(first.id));
            assertFalse(db.deleteCredential(second.id));
            db.deleteProject(Integer.valueOf(pinned));
            assertTrue(db.deleteCredential(first.id));
            db.setDefaultCredential(0);
            assertTrue(db.deleteCredential(second.id));
        }
    }

    private static LocalCredential passwordCredential(String name, String login, String password) {
        LocalCredential c = new LocalCredential();
        c.name = c.author = name;
        c.email = name + "@example.invalid";
        c.authentication = Project.PASSWORD;
        c.username = login;
        c.sealedPassword = CredentialCipher.sealPassword(password);
        assertNotEquals(password, c.sealedPassword);
        return c;
    }

    @Test
    public void configuredKeysPreserveAlgorithmCommentAndPassphrase() throws Exception {
        String phrase = " 口令 with spaces ";
        String comment = "手机 work key";
        LocalKey rsa = LocalKey.generate(LocalKey.Algorithm.RSA_2048, "work_rsa", comment, phrase);
        assertEquals("work_rsa", rsa.name);
        LocalKey restored = LocalKey.read("restored", new ByteArrayInputStream(rsa.privateBytes()), true);
        KeyPair pair = restored.load();
        try {
            assertTrue(pair.isEncrypted());
            assertFalse(pair.decrypt(phrase.trim()));
            assertTrue(pair.decrypt(phrase));
            assertEquals(KeyPair.RSA, pair.getKeyType());
            assertEquals(2048, pair.getKeySize());
            assertEquals(comment, pair.getPublicKeyComment());
        } finally {
            pair.dispose();
        }
        for (String label : new String[]{comment, ""}) {
            LocalKey ec = LocalKey.generate(LocalKey.Algorithm.ECDSA_P384, "phone", label, "");
            String line = new String(CredentialStorage.publicKey(ec), StandardCharsets.UTF_8).trim();
            String[] fields = line.split(" ", 3);
            assertEquals("ecdsa-sha2-nistp384", fields[0]);
            assertEquals(label, fields.length == 3 ? fields[2] : "");
        }
    }

    @Test
    public void sharedKeysAreIndependentReadOnlyAttachmentsAndOnlyPublicKeysIncludeText() throws Exception {
        LocalKey key = LocalKey.generate("folder/phone", "手机 work");
        Uri previous = null;
        for (boolean publicKey : new boolean[]{true, false}) {
            byte[] expected = publicKey ? CredentialStorage.publicKey(key) : key.privateBytes();
            String name = key.exportName(publicKey);
            Intent send = KeyShareProvider.prepare(app, name, expected, publicKey);
            Uri uri = send.getParcelableExtra(Intent.EXTRA_STREAM);
            assertNotNull(uri);
            assertNotEquals(previous, uri);
            previous = uri;
            assertEquals("content", uri.getScheme());
            assertEquals(app.getPackageName() + ".keyshare", uri.getAuthority());
            assertEquals(Intent.ACTION_SEND, send.getAction());
            assertEquals(Intent.FLAG_GRANT_READ_URI_PERMISSION, send.getFlags());
            assertEquals(uri, send.getClipData().getItemAt(0).getUri());
            assertEquals(publicKey ? "text/plain" : "application/octet-stream", send.getType());
            assertEquals(send.getType(), app.getContentResolver().getType(uri));
            assertEquals(publicKey ? KeyShareProvider.publicText(expected) : null, send.getStringExtra(Intent.EXTRA_TEXT));
            try (Cursor row = app.getContentResolver().query(uri, null, null, null, null)) {
                assertTrue(row.moveToFirst());
                assertEquals(publicKey ? "phone.pub" : "phone", row.getString(row.getColumnIndexOrThrow(OpenableColumns.DISPLAY_NAME)));
                assertEquals(expected.length, row.getInt(row.getColumnIndexOrThrow(OpenableColumns.SIZE)));
            }
            try (DataInputStream in = new DataInputStream(app.getContentResolver().openInputStream(uri))) {
                byte[] received = new byte[expected.length];
                in.readFully(received);
                assertEquals(-1, in.read());
                assertArrayEquals(expected, received);
            }
            try {
                app.getContentResolver().openFileDescriptor(uri, "rw").close();
                fail("Shared attachments must be read-only");
            } catch (FileNotFoundException readOnly) {
                // Even the sender cannot use this provider to change a shared snapshot.
            }
        }
    }

    @Test
    public void generatedAndReimportedKeySignsActualCommitBytes() throws Exception {
        LocalKey key = LocalKey.generate("signing", "tester");
        byte[] exported = key.privateBytes();
        assertTrue(new String(exported, StandardCharsets.US_ASCII).startsWith("-----BEGIN OPENSSH PRIVATE KEY-----"));
        LocalKey imported = LocalKey.read("imported", new ByteArrayInputStream(exported), true);
        assertArrayEquals(exported, imported.privateBytes());
        assertArrayEquals(CredentialStorage.publicKey(key, "tester"), CredentialStorage.publicKey(imported, "tester"));
        LocalCredential profile = passwordCredential("Tester", "", "");
        profile.signingKey = imported;
        File work = temp.newFolder("signed");
        try (Git git = Git.init().setDirectory(work).call()) {
            Files.write(new File(work, "file").toPath(), new byte[]{1});
            git.add().addFilepattern(".").call();
            Project p = new Project(1, "signed", URL, work.getPath(), Project.STATE_CLONED,
                    Project.DEFAULT, new LocalCredential(), profile);
            RevCommit commit = GitUtils.commit(p, "signed\n\n第二行");
            assertEquals(profile.author, commit.getAuthorIdent().getName());
            assertEquals(profile.email, commit.getCommitterIdent().getEmailAddress());
            String raw = new String(git.getRepository().open(commit).getBytes(), StandardCharsets.UTF_8);
            String unsigned = raw.replaceFirst("(?m)^gpgsig [^\\n]*(?:\\n [^\\n]*)*\\n", "");
            String armor = new String(commit.getRawGpgSignature(), StandardCharsets.US_ASCII);
            String body = armor.substring(armor.indexOf('\n') + 1, armor.indexOf("-----END SSH SIGNATURE-----"));
            Buffer blob = new Buffer(Base64.decode(body, Base64.DEFAULT));
            byte[] magic = new byte[6];
            blob.getByte(magic);
            assertEquals("SSHSIG", new String(magic, StandardCharsets.US_ASCII));
            assertEquals(1, blob.getInt());
            KeyPair pair = key.load();
            try {
                assertArrayEquals(pair.getPublicKeyBlob(), blob.getString());
                Buffer payload = new Buffer();
                payload.putByte(magic);
                for (String expected : new String[]{"git", "", "sha512"}) {
                    byte[] field = blob.getString();
                    assertEquals(expected, new String(field, StandardCharsets.US_ASCII));
                    payload.putString(field);
                }
                payload.putString(MessageDigest.getInstance("SHA-512").digest(unsigned.getBytes(StandardCharsets.UTF_8)));
                byte[] signed = new byte[payload.getLength()];
                payload.getByte(signed);
                Signature verifier = pair.getVerifier();
                verifier.update(signed);
                assertTrue(verifier.verify(blob.getString()));
            } finally {
                pair.dispose();
            }
            try (Repository repo = GitUtils.getRepository(p)) {
                assertFalse(repo.getConfig().getBoolean("commit", null, "gpgSign", false));
            }
        }
    }

    @Test
    public void pullSignsTheMergeCommitWithTheProjectKey() throws Exception {
        File seedDir = temp.newFolder("seed"), work = temp.newFolder("work"), bare = temp.newFolder("remote");
        String url = bare.toURI().toString();
        LocalCredential profile = passwordCredential("Tester", "", "");
        profile.signingKey = LocalKey.generate("signing", profile.email);
        Project project = new Project(1, "work", url, work.getPath(), Project.STATE_CLONED,
                Project.DEFAULT, new LocalCredential(), profile);
        try (Git seed = Git.init().setInitialBranch("main").setDirectory(seedDir).call();
             Git origin = Git.init().setInitialBranch("main").setDirectory(bare).setBare(true).call()) {
            RefSpec main = new RefSpec("refs/heads/main:refs/heads/main");
            for (String file : new String[]{"base", "remote"}) {
                Files.write(new File(seedDir, file).toPath(), new byte[]{1});
                seed.add().addFilepattern(file).call();
                seed.commit().setAuthor("upstream", "a@example.invalid").setCommitter("upstream", "a@example.invalid")
                        .setMessage(file).call();
                seed.push().setRemote(url).setRefSpecs(main).call();
                if (file.equals("base")) GitUtils.cloneRepository(project, NullProgressMonitor.INSTANCE);
            }
            try (Repository repo = GitUtils.getRepository(project)) {
                Files.write(new File(work, "local").toPath(), new byte[]{2});
                Git.wrap(repo).add().addFilepattern("local").call();
            }
            GitUtils.commit(project, "local");
            GitUtils.pullRepository(project, NullProgressMonitor.INSTANCE, "origin");
            try (Repository repo = GitUtils.getRepository(project)) {
                RevCommit merge = repo.parseCommit(repo.resolve("HEAD"));
                assertEquals(2, merge.getParentCount());
                assertEquals(profile.email, merge.getCommitterIdent().getEmailAddress());
                assertNotNull(merge.getRawGpgSignature());
                assertFalse(repo.getConfig().getBoolean("commit", null, "gpgSign", false));
            }
        }
    }
}
