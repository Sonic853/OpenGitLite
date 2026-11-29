package com.Sonic853.OpenGit.database;

import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.database.SQLException;
import android.database.sqlite.SQLiteDatabase;
import com.Sonic853.OpenGit.data.LocalCredential;
import com.Sonic853.OpenGit.data.LocalCredential.SigningMode;
import com.Sonic853.OpenGit.data.Project;
import com.Sonic853.OpenGit.data.Project.LfsSettings;
import com.Sonic853.OpenGit.utils.CredentialCipher;
import com.Sonic853.OpenGit.utils.CredentialStorage;
import com.Sonic853.OpenGit.utils.GpgKey;
import com.Sonic853.OpenGit.utils.LocalKey;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

public class ProjectsDataSource implements AutoCloseable {
    // Until moved, a newly inserted row's AUTOINCREMENT id places it after all existing positions.
    private static final String CREDENTIAL_POSITION = "COALESCE(sort_order, id)";
    private final PocketDbHelper helper;
    private SQLiteDatabase db;

    public ProjectsDataSource(Context context) { helper = new PocketDbHelper(context); }

    public ProjectsDataSource open() {
        db = helper.getWritableDatabase();
        return this;
    }

    @Override
    public void close() { helper.close(); }

    private static String text(Cursor row, String column) {
        String value = row.getString(row.getColumnIndexOrThrow(column));
        return value == null ? "" : value;
    }

    private static LocalKey key(Cursor row, String nameColumn, String dataColumn) {
        String name = text(row, nameColumn);
        return name.isEmpty() ? null : new LocalKey(name, row.getString(row.getColumnIndexOrThrow(dataColumn)));
    }

    private static LocalCredential fields(Cursor row) {
        LocalCredential c = new LocalCredential();
        c.author = text(row, "author");
        c.email = text(row, "email");
        c.authentication = row.getInt(row.getColumnIndexOrThrow("authentication"));
        c.username = text(row, "username");
        c.sealedPassword = row.getString(row.getColumnIndexOrThrow("password_cipher"));
        c.privateKey = key(row, "privatekey", "private_key_data");
        c.signingKey = key(row, "signing_key", "signing_key_data");
        String gpg = text(row, "gpg_key");
        if (!gpg.isEmpty()) c.gpgSigningKey = new GpgKey(gpg, row.getString(row.getColumnIndexOrThrow("gpg_key_data")),
                row.getString(row.getColumnIndexOrThrow("gpg_signing_fingerprint")));
        String mode = text(row, "signing_mode");
        c.signingMode = mode.isEmpty() ? SigningMode.NONE : SigningMode.valueOf(mode);
        return c;
    }

    private static LocalCredential credential(Cursor row) {
        LocalCredential c = fields(row);
        c.id = row.getLong(row.getColumnIndexOrThrow("id"));
        c.name = text(row, "name");
        return c;
    }

    private static ContentValues values(LocalCredential c) {
        ContentValues v = new ContentValues();
        v.put("author", c.author);
        v.put("email", c.email);
        v.put("authentication", c.authentication);
        v.put("username", c.authentication == Project.PASSWORD ? c.username : null);
        v.put("password_cipher", c.authentication == Project.PASSWORD ? c.sealedPassword : null);
        LocalKey ssh = c.authentication == Project.PRIVATE_KEY ? c.privateKey : null;
        v.put("privatekey", ssh == null ? null : ssh.name);
        v.put("private_key_data", ssh == null ? null : ssh.ciphertext);
        v.put("signing_key", c.signingKey == null ? null : c.signingKey.name);
        v.put("signing_key_data", c.signingKey == null ? null : c.signingKey.ciphertext);
        v.put("gpg_key", c.gpgSigningKey == null ? null : c.gpgSigningKey.name);
        v.put("gpg_key_data", c.gpgSigningKey == null ? null : c.gpgSigningKey.ciphertext);
        v.put("gpg_signing_fingerprint", c.gpgSigningKey == null ? null : c.gpgSigningKey.signingFingerprint);
        v.put("signing_mode", c.signingMode == SigningMode.NONE ? "" : c.signingMode.name());
        return v;
    }

    public List<LocalCredential> getCredentials() {
        List<LocalCredential> credentials = new ArrayList<>();
        try (Cursor row = db.query("credentials", null, null, null, null, null, CREDENTIAL_POSITION)) {
            while (row.moveToNext()) credentials.add(credential(row));
        }
        return credentials;
    }

    /** Zero resolves the current default, never an implicit first credential. */
    public LocalCredential getCredential(long id) {
        String where = id > 0 ? "id=?" : "is_default=1";
        try (Cursor row = db.query("credentials", null, where, id > 0 ? args(id) : null, null, null, null)) {
            return row.moveToFirst() ? credential(row) : null;
        }
    }

    public long saveCredential(LocalCredential c) {
        ContentValues v = values(c);
        v.put("name", c.name);
        long id = c.id;
        if (id == 0) id = db.insertOrThrow("credentials", null, v);
        else if (db.update("credentials", v, "id=?", args(id)) == 0) throw new SQLException("凭证已删除");
        CredentialStorage.clearSessions();
        return id;
    }

    public boolean renameCredential(long id, String name) {
        String trimmed = name.trim();
        if (trimmed.isEmpty()) throw new IllegalArgumentException("请输入凭证名称");
        ContentValues values = new ContentValues();
        values.put("name", trimmed);
        return db.update("credentials", values, "id=?", args(id)) == 1;
    }

    /** Place the dragged row after the named neighbour (zero means first) in the current database order. */
    public boolean moveCredentialAfter(long id, long previousId) {
        db.beginTransaction();
        try {
            List<Long> ids = new ArrayList<>(), ranks = new ArrayList<>();
            try (Cursor rows = db.rawQuery("SELECT id, " + CREDENTIAL_POSITION
                    + " FROM credentials ORDER BY " + CREDENTIAL_POSITION, null)) {
                while (rows.moveToNext()) {
                    ids.add(rows.getLong(0));
                    ranks.add(rows.getLong(1));
                }
            }
            int from = ids.indexOf(id);
            if (from < 0) return false;
            ids.remove(from);
            int to = 0;
            if (previousId != 0) {
                int previous = ids.indexOf(previousId);
                if (previous < 0) return false;
                to = previous + 1;
            }
            ids.add(to, id);
            for (int i = Math.min(from, to); i <= Math.max(from, to); i++) {
                db.execSQL("UPDATE credentials SET sort_order=? WHERE id=?", new Object[]{ranks.get(i), ids.get(i)});
            }
            db.setTransactionSuccessful();
            return true;
        } finally {
            db.endTransaction();
        }
    }

    public void setDefaultCredential(long id) {
        db.beginTransaction();
        try {
            db.execSQL("UPDATE credentials SET is_default=0 WHERE is_default=1");
            if (id != 0) {
                ContentValues v = new ContentValues();
                v.put("is_default", 1);
                if (db.update("credentials", v, "id=?", args(id)) == 0) throw new SQLException("凭证已删除");
            }
            db.setTransactionSuccessful();
        } finally {
            db.endTransaction();
        }
        CredentialStorage.clearSessions();
    }

    public boolean deleteCredential(long id) {
        int deleted = db.delete("credentials", "id=? AND is_default=0 AND NOT EXISTS"
                + "(SELECT 1 FROM projects WHERE credential_id=credentials.id)", args(id));
        if (deleted != 0) CredentialStorage.clearSessions();
        return deleted != 0;
    }

    private Project project(Cursor row, Map<Long, LocalCredential> profiles) {
        long selection = row.getLong(row.getColumnIndexOrThrow("credential_id"));
        long baseId = Math.max(Project.DEFAULT, selection);
        if (!profiles.containsKey(baseId)) profiles.put(baseId, getCredential(baseId));
        LocalCredential overrides = fields(row);
        LfsSettings lfs = new LfsSettings(row.getInt(row.getColumnIndexOrThrow("lfs_on_demand")) != 0,
                row.getInt(row.getColumnIndexOrThrow("lfs_confirm_mib")));
        return new Project(row.getInt(row.getColumnIndexOrThrow("id")), text(row, "name"), text(row, "url"),
                text(row, "local_path"), text(row, "state"), selection, overrides, profiles.get(baseId), lfs);
    }

    public List<Project> getAllProjects() {
        List<Project> projects = new ArrayList<>();
        Map<Long, LocalCredential> profiles = new HashMap<>();
        try (Cursor row = db.query("projects", null, null, null, null, null, "name COLLATE NOCASE")) {
            while (row.moveToNext()) projects.add(project(row, profiles));
        }
        return projects;
    }

    private Project findProject(String where, String value) {
        try (Cursor row = db.query("projects", null, where, new String[]{value}, null, null, null)) {
            return row.moveToFirst() ? project(row, new HashMap<>()) : null;
        }
    }

    public Project getProject(String id) { return findProject("id=?", id); }
    public Project getProjectFromURL(String url) { return findProject("url=?", url); }

    public long saveProject(String id, String name, String url, String path, long selection, LocalCredential overrides) {
        return saveProject(id, name, url, path, selection, overrides, null);
    }

    public long saveProject(String id, String name, String url, String path, long selection, LocalCredential overrides,
            LfsSettings lfs) {
        LocalCredential fields = selection == Project.INDIVIDUAL ? overrides : new LocalCredential();
        ContentValues v = values(fields);
        // Older releases still read this flag; the current model uses signing_mode alone.
        v.put("commit_signing_disabled", fields.signingMode == SigningMode.NONE);
        v.put("name", name);
        v.put("url", url);
        v.put("local_path", path);
        v.put("credential_id", selection);
        if (lfs != null) {
            v.put("lfs_on_demand", lfs.onDemand());
            v.put("lfs_confirm_mib", lfs.confirmMiB());
        }
        db.beginTransaction();
        try {
            if (selection > 0 && getCredential(selection) == null) throw new SQLException("凭证已删除，请重新选择");
            long result;
            if (id == null) {
                v.put("state", Project.STATE_UNKNOWN);
                result = db.insertOrThrow("projects", null, v);
            } else {
                if (db.update("projects", v, "id=?", new String[]{id}) == 0) throw new SQLException("找不到仓库");
                result = Long.parseLong(id);
            }
            db.setTransactionSuccessful();
            CredentialStorage.clearSessions();
            return result;
        } finally {
            db.endTransaction();
        }
    }

    public void createProject(String name, String url, String path, int auth, String user, String password, String key) {
        Project project = new Project(0, name, url, path, auth, user, password, key, Project.STATE_UNKNOWN);
        saveProject(null, name, url, path, Project.INDIVIDUAL, project.overrides);
    }

    /** A prompt belongs to the credential that requested it, even if settings changed while it was open. */
    public boolean savePromptLogin(Project prompted, String username, String password) {
        String projectId = Integer.toString(prompted.getId());
        db.beginTransaction();
        try {
            Project current = getProject(projectId);
            if (current == null || current.getAuthentication() != Project.PASSWORD
                    || current.authenticationSource().id != prompted.authenticationSource().id
                    || !Objects.equals(current.getUsername(), prompted.getUsername())
                    || !Objects.equals(current.getUrl(), prompted.getUrl())
                    || !Objects.equals(current.passwordSource().sealedPassword, prompted.passwordSource().sealedPassword)) {
                return false;
            }
            ContentValues v = new ContentValues();
            if (password != null) v.put("password_cipher", CredentialCipher.sealPassword(password));
            if (username != null) v.put("username", username);
            long source = current.authenticationSource().id;
            if (source > 0) db.update("credentials", v, "id=?", args(source));
            else db.update("projects", v, "id=?", args(current.getId()));
            db.setTransactionSuccessful();
            return true;
        } finally {
            db.endTransaction();
        }
    }

    public void deleteProject(Integer id) {
        db.delete("projects", "id=?", args(id));
        CredentialStorage.clearSessions();
    }

    public void updateState(String id, String state) {
        ContentValues v = new ContentValues();
        v.put("state", state);
        db.update("projects", v, "id=?", new String[]{id});
    }

    private static String[] args(long id) { return new String[]{Long.toString(id)}; }
}
