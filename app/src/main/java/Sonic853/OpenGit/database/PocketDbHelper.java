package com.Sonic853.OpenGit.database;

import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.database.sqlite.SQLiteOpenHelper;
import android.text.TextUtils;
import java.net.URISyntaxException;
import org.eclipse.jgit.transport.URIish;

public class PocketDbHelper extends SQLiteOpenHelper {
    public static final String DATABASE_NAME = "PocketGit.db";
    public static final int DATABASE_VERSION = 9;
    private static final String PROJECT_SIGNING_COLUMN = "commit_signing_disabled INTEGER NOT NULL DEFAULT 0";
    private static final String LFS_MODE_COLUMN = "lfs_on_demand INTEGER NOT NULL DEFAULT 0";
    // Older app versions still expect this column; the current threshold is an app preference.
    private static final String LEGACY_LFS_THRESHOLD_COLUMN = "lfs_confirm_mib INTEGER NOT NULL DEFAULT 50";
    private static final String[] GPG_COLUMNS = {"signing_mode TEXT", "gpg_key TEXT", "gpg_key_data TEXT"};
    private static final String GPG_SIGNER_COLUMN = "gpg_signing_fingerprint TEXT";
    private static final String FIELDS = "author TEXT, email TEXT, authentication INTEGER NOT NULL DEFAULT -1,"
            + "username TEXT, password_cipher TEXT, privatekey TEXT, private_key_data TEXT, signing_key TEXT, signing_key_data TEXT,"
            + TextUtils.join(", ", GPG_COLUMNS) + ", " + GPG_SIGNER_COLUMN;

    public PocketDbHelper(Context context) {
        super(context, DATABASE_NAME, null, DATABASE_VERSION);
    }

    @Override
    public void onCreate(SQLiteDatabase db) {
        db.execSQL("CREATE TABLE projects (id INTEGER PRIMARY KEY, name TEXT, url TEXT, local_path TEXT, state TEXT,"
                + "credential_id INTEGER NOT NULL DEFAULT 0, password TEXT, " + PROJECT_SIGNING_COLUMN + ", "
                + LFS_MODE_COLUMN + ", " + LEGACY_LFS_THRESHOLD_COLUMN + ", " + FIELDS + ")");
        db.execSQL("CREATE TABLE IF NOT EXISTS credentials (id INTEGER PRIMARY KEY AUTOINCREMENT, name TEXT NOT NULL,"
                + "is_default INTEGER NOT NULL DEFAULT 0, sort_order INTEGER, " + FIELDS + ")");
    }

    @Override
    public void onUpgrade(SQLiteDatabase db, int oldVersion, int newVersion) {
        if (oldVersion < 3) migrateLegacyProjects(db, oldVersion);
        else if (oldVersion < 4) addColumn(db, "projects", PROJECT_SIGNING_COLUMN);
        if (oldVersion < 5) {
            for (String column : GPG_COLUMNS) {
                addColumn(db, "projects", column);
                addColumn(db, "credentials", column);
            }
        }
        if (oldVersion < 6) {
            // v3/v4 inferred SSH from a key; v5 also had a separate project signing checkbox.
            // An empty format represents NONE and remains readable by v5. Leave all key data in place.
            db.execSQL("UPDATE projects SET signing_mode = CASE"
                    + " WHEN credential_id != -1 OR commit_signing_disabled != 0 THEN ''"
                    + " WHEN signing_mode IS NOT NULL THEN signing_mode"
                    + " WHEN COALESCE(signing_key,'') != '' THEN 'SSH' ELSE 'INHERIT' END");
            db.execSQL("UPDATE credentials SET signing_mode = CASE"
                    + " WHEN signing_mode IN ('GPG','') THEN signing_mode"
                    + " WHEN COALESCE(signing_key,'') != '' THEN 'SSH' ELSE '' END");
        }
        if (oldVersion < 7) {
            addColumn(db, "projects", GPG_SIGNER_COLUMN);
            addColumn(db, "credentials", GPG_SIGNER_COLUMN);
        }
        if (oldVersion < 8 && addColumn(db, "credentials", "sort_order INTEGER")) {
            // Keep the order users saw before upgrading. New AUTOINCREMENT IDs follow these ranks.
            try (Cursor rows = db.rawQuery("SELECT id FROM credentials ORDER BY name COLLATE NOCASE, id", null)) {
                while (rows.moveToNext()) {
                    db.execSQL("UPDATE credentials SET sort_order=? WHERE id=?",
                            new Object[]{rows.getPosition() + 1, rows.getLong(0)});
                }
            }
        }
        if (oldVersion < 9) {
            addColumn(db, "projects", LFS_MODE_COLUMN);
            addColumn(db, "projects", LEGACY_LFS_THRESHOLD_COLUMN);
        }
    }

    private static boolean addColumn(SQLiteDatabase db, String table, String definition) {
        // A downgrade leaves newer columns in place. Preserve them when upgrading again.
        try (Cursor columns = db.rawQuery("SELECT * FROM " + table + " LIMIT 0", null)) {
            if (columns.getColumnIndex(definition.substring(0, definition.indexOf(' '))) >= 0) return false;
        }
        db.execSQL("ALTER TABLE " + table + " ADD COLUMN " + definition);
        return true;
    }

    private void migrateLegacyProjects(SQLiteDatabase db, int oldVersion) {
        // Preserve project identity and checkout state only. Every old project starts on the default.
        db.execSQL("ALTER TABLE projects RENAME TO old_projects");
        onCreate(db);
        String state = oldVersion == 1 ? "'UNKNOWN'" : "COALESCE(state, 'UNKNOWN')";
        db.execSQL("INSERT INTO projects (id,name,url,local_path,state) SELECT id,name,url,local_path,"
                + state + " FROM old_projects");
        db.execSQL("DROP TABLE old_projects");
        try (Cursor rows = db.rawQuery("SELECT id,url FROM projects ORDER BY id", null)) {
            while (rows.moveToNext()) {
                String url = rows.getString(1);
                if (url == null || !url.contains("@")) continue;
                try {
                    URIish uri = new URIish(url);
                    if (uri.getPass() != null) {
                        ContentValues clean = new ContentValues();
                        clean.put("url", uri.setPass(null).toString());
                        db.update("projects", clean, "id=?", new String[]{rows.getString(0)});
                    }
                } catch (URISyntaxException ignored) {
                    // Keep nonstandard legacy addresses available for editing.
                }
            }
        }
    }

    @Override
    public void onDowngrade(SQLiteDatabase db, int oldVersion, int newVersion) {
        // Older releases can still read the project list and its (empty) legacy password column.
    }
}
