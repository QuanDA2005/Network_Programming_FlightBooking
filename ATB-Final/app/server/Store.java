import java.io.IOException;
import java.sql.*;
import java.util.Properties;
import com.fasterxml.jackson.databind.node.ObjectNode;

final class Store implements AutoCloseable {
    private final Connection db;

    Store(String jdbcUrl, String user, String password) throws SQLException {
        if (!jdbcUrl.startsWith("jdbc:postgresql://") || user == null || user.isBlank() || password == null)
            throw new IllegalArgumentException("Set ATB_DB_URL, ATB_DB_USER and ATB_DB_PASSWORD for PostgreSQL.");
        Properties settings = new Properties();
        settings.setProperty("user", user);
        settings.setProperty("password", password);
        settings.setProperty("connectTimeout", "5");
        db = DriverManager.getConnection(jdbcUrl, settings);
        try (Statement sql = db.createStatement()) {
            // One Java owner per database. The lock is tied to this JDBC session.
            try (ResultSet lock = sql.executeQuery("SELECT pg_try_advisory_lock(21809, 5051)")) {
                if (!lock.next() || !lock.getBoolean(1))
                    throw new SQLException("An ATB server already owns this database.");
            }
            sql.execute("SET lock_timeout = '1500ms'");
            sql.execute("CREATE TABLE IF NOT EXISTS snapshot (id INTEGER PRIMARY KEY CHECK(id=1), body TEXT NOT NULL)");
        } catch (SQLException ex) {
            try { db.close(); } catch (SQLException close) { ex.addSuppressed(close); }
            throw ex;
        }
    }

    ObjectNode load() throws SQLException, IOException {
        try (Statement sql = db.createStatement(); ResultSet rows = sql.executeQuery("SELECT body FROM snapshot WHERE id=1")) {
            return rows.next() ? (ObjectNode) Wire.JSON.readTree(rows.getString(1)) : null;
        }
    }

    void save(ObjectNode state) throws SQLException {
        // One atomic transaction: a booking change and its replay result are saved together.
        try (PreparedStatement sql = db.prepareStatement(
                "INSERT INTO snapshot(id,body) VALUES (1,?) ON CONFLICT (id) DO UPDATE SET body=EXCLUDED.body")) {
            sql.setString(1, state.toString());
            sql.executeUpdate();
        }
    }

    static boolean busy(SQLException ex) {
        String state = ex.getSQLState();
        return "55P03".equals(state) || "40001".equals(state) || "40P01".equals(state);
    }

    public void close() throws SQLException { db.close(); }
}
