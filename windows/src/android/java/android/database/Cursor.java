package android.database;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;

/** Las filas de una consulta, de una en una. */
public final class Cursor implements AutoCloseable {
    private final Statement statement;
    private final ResultSet rows;

    public Cursor(Statement statement, ResultSet rows) {
        this.statement = statement;
        this.rows = rows;
    }

    public boolean moveToNext() {
        try {
            return rows.next();
        } catch (SQLException e) {
            throw new IllegalStateException(e);
        }
    }

    public String getString(int column) {
        try {
            return rows.getString(column + 1);
        } catch (SQLException e) {
            throw new IllegalStateException(e);
        }
    }

    public int getInt(int column) { return (int) getLong(column); }

    public long getLong(int column) {
        try {
            return rows.getLong(column + 1);
        } catch (SQLException e) {
            throw new IllegalStateException(e);
        }
    }

    @Override
    public void close() {
        try {
            statement.close();
        } catch (SQLException e) {
            throw new IllegalStateException(e);
        }
    }
}
