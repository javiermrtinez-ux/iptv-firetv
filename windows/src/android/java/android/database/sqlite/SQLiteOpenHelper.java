package android.database.sqlite;

import android.content.Context;
import android.database.Cursor;
import java.io.File;
import java.sql.DriverManager;
import java.sql.SQLException;

/** Dos conexiones con la base: una escribe la guía nueva y la otra sigue leyendo la anterior mientras tanto. */
public abstract class SQLiteOpenHelper {
    private final String address;
    private final int version;
    private SQLiteDatabase writer, reader;

    protected SQLiteOpenHelper(Context c, String file, Object factory, int version) {
        address = "jdbc:sqlite:" + new File(c.getFilesDir(), file).getPath();
        this.version = version;
    }

    public abstract void onCreate(SQLiteDatabase db);

    public abstract void onUpgrade(SQLiteDatabase db, int from, int to);

    public void onOpen(SQLiteDatabase db) {}

    /** Siempre activado. */
    public void setWriteAheadLoggingEnabled(boolean on) {}

    public synchronized SQLiteDatabase getWritableDatabase() {
        open();
        return writer;
    }

    public synchronized SQLiteDatabase getReadableDatabase() {
        open();
        return reader;
    }

    private void open() {
        if (reader != null) return;
        try {
            SQLiteDatabase db = new SQLiteDatabase(DriverManager.getConnection(address), false);
            db.rawQuery("PRAGMA journal_mode = WAL", null).close();
            db.execSQL("PRAGMA busy_timeout = 10000");
            long now;
            try (Cursor c = db.rawQuery("PRAGMA user_version", null)) {
                now = c.moveToNext() ? c.getLong(0) : 0;
            }
            if (now != version) {
                if (now == 0) onCreate(db);
                else onUpgrade(db, (int) now, version);
                db.execSQL("PRAGMA user_version = " + version);
            }
            onOpen(db);
            writer = db;
            reader = new SQLiteDatabase(DriverManager.getConnection(address), true);
        } catch (SQLException e) {
            throw new IllegalStateException(e);
        }
    }
}
