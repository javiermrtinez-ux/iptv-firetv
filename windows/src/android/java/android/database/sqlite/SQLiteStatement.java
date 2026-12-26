package android.database.sqlite;

import java.sql.PreparedStatement;
import java.sql.SQLException;

public final class SQLiteStatement {
    private final PreparedStatement statement;

    SQLiteStatement(PreparedStatement statement) { this.statement = statement; }

    public void bindString(int i, String v) {
        try {
            statement.setString(i, v);
        } catch (SQLException e) {
            throw new IllegalStateException(e);
        }
    }

    public void bindLong(int i, long v) {
        try {
            statement.setLong(i, v);
        } catch (SQLException e) {
            throw new IllegalStateException(e);
        }
    }

    public void executeInsert() {
        try {
            statement.executeUpdate();
        } catch (SQLException e) {
            throw new IllegalStateException(e);
        }
    }

    void close() throws SQLException { statement.close(); }
}
