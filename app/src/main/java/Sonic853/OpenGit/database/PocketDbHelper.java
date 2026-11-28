package com.Sonic853.OpenGit.database;

import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.database.sqlite.SQLiteOpenHelper;
import java.net.URISyntaxException;
import org.eclipse.jgit.transport.URIish;

public class PocketDbHelper extends SQLiteOpenHelper {
    public static final String DATABASE_NAME = "PocketGit.db";
    public static final int DATABASE_VERSION = 3;
    private static final String FIELDS = "author TEXT, email TEXT, authentication INTEGER NOT NULL DEFAULT -1,"
            + "username TEXT, password_cipher TEXT, privatekey TEXT, private_key_data TEXT, signing_key TEXT, signing_key_data TEXT";

    public PocketDbHelper(Context context) {
        super(context, DATABASE_NAME, null, DATABASE_VERSION);
    }

    @Override
    public void onCreate(SQLiteDatabase db) {
        db.execSQL("CREATE TABLE projects (id INTEGER PRIMARY KEY, name TEXT, url TEXT, local_path TEXT, state TEXT,"
                + "credential_id INTEGER NOT NULL DEFAULT 0, password TEXT, " + FIELDS + ")");
        db.execSQL("CREATE TABLE IF NOT EXISTS credentials (id INTEGER PRIMARY KEY AUTOINCREMENT, name TEXT NOT NULL,"
                + "is_default INTEGER NOT NULL DEFAULT 0, " + FIELDS + ")");
    }

    @Override
    public void onUpgrade(SQLiteDatabase db, int oldVersion, int newVersion) {
        if (oldVersion >= 3) return;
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
