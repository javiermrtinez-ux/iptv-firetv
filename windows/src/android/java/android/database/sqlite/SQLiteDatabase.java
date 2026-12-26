package android.database.sqlite;

import android.database.Cursor;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.locks.ReentrantLock;

/** La parte de la base de datos de Android que usa la guía, sobre SQLite para Java. */
public final class SQLiteDatabase {
    private final Connection connection;
    private final boolean readOnly;
    private final List<SQLiteStatement> compiled = new ArrayList<>();
    /** Lo que otro hilo quiera cambiar espera a que acabe el cambio en marcha, que comparte la conexión. */
    private final ReentrantLock changing = new ReentrantLock();
    private boolean good;

    SQLiteDatabase(Connection connection, boolean readOnly) {
        this.connection = connection;
        this.readOnly = readOnly;
    }

    public boolean isReadOnly() { return readOnly; }

    public void execSQL(String sql) { execSQL(sql, new Object[0]); }

    public void execSQL(String sql, Object[] args) {
        changing.lock();
        try (PreparedStatement s = prepare(sql, args)) {
            s.execute();
        } catch (SQLException e) {
            throw new IllegalStateException(e);
        } finally {
            changing.unlock();
        }
    }

    public Cursor rawQuery(String sql, String[] args) {
        try {
            PreparedStatement s = prepare(sql, args == null ? new Object[0] : args);
            return new Cursor(s, s.executeQuery());
        } catch (SQLException e) {
            throw new IllegalStateException(e);
        }
    }

    public void delete(String table, String where, String[] args) {
        execSQL("DELETE FROM " + table + (where == null ? "" : " WHERE " + where), args == null ? new Object[0] : args);
    }

    public SQLiteStatement compileStatement(String sql) {
        try {
            SQLiteStatement s = new SQLiteStatement(connection.prepareStatement(sql));
            compiled.add(s);
            return s;
        } catch (SQLException e) {
            throw new IllegalStateException(e);
        }
    }

    public void beginTransactionNonExclusive() {
        changing.lock();
        try {
            good = false;
            connection.setAutoCommit(false);
        } catch (SQLException e) {
            throw new IllegalStateException(e);
        }
    }

    public void setTransactionSuccessful() { good = true; }

    public void endTransaction() {
        try {
            for (SQLiteStatement s : compiled) s.close();
            compiled.clear();
            if (good) connection.commit();
            else connection.rollback();
            connection.setAutoCommit(true);
        } catch (SQLException e) {
            throw new IllegalStateException(e);
        } finally {
            changing.unlock();
        }
    }

    private PreparedStatement prepare(String sql, Object[] args) throws SQLException {
        PreparedStatement s = connection.prepareStatement(sql);
        for (int i = 0; i < args.length; i++) s.setObject(i + 1, args[i]);
        return s;
    }
}
