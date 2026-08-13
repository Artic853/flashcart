package com.flashcart.gateway.usage;

import jakarta.annotation.PreDestroy;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.ZoneOffset;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Real visitor / feature-use counter, ported from the shared spec's usage.py.
 *
 * <p>Counts are genuine: one row per (visitor, UTC day), nothing is seeded,
 * offset or estimated. Storage is an embedded H2 file database owned by the
 * gateway alone — the gateway has no datasource of its own today and giving it
 * one against the shared Postgres would couple it to a database it otherwise
 * never touches. H2 is version-managed by the Spring Boot BOM and needs no
 * extra container, so `docker-compose up` and a bare `mvn spring-boot:run` both
 * work unchanged.
 *
 * <p>On a host with an ephemeral filesystem the file is lost on redeploy and
 * the count restarts from zero. That is documented in DEPLOY.md rather than
 * papered over.
 */
@Component
public class UsageStore {

    private static final Logger log = LoggerFactory.getLogger(UsageStore.class);
    private static final DateTimeFormatter DAY = DateTimeFormatter.ofPattern("yyyy-MM-dd");
    private static final DateTimeFormatter TS = DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss'Z'");

    private final String jdbcUrl;
    private final Object lock = new Object();

    private Connection connection;

    public UsageStore(@Value("${flashcart.usage.db-path:./usage}") String dbPath) {
        this.jdbcUrl = "jdbc:h2:file:" + dbPath + ";DB_CLOSE_DELAY=-1";
    }

    public Map<String, Object> stats() throws SQLException {
        synchronized (lock) {
            return snapshot(connection());
        }
    }

    /** Records one visit. The unique index on (visitor_id, day) makes a repeat visit the same day a no-op. */
    public Map<String, Object> recordVisit(String visitorId) throws SQLException {
        synchronized (lock) {
            Connection conn = connection();
            ZonedDateTime now = ZonedDateTime.now(ZoneOffset.UTC);
            try (PreparedStatement ps = conn.prepareStatement(
                    "INSERT INTO usage_visits(visitor_id, visit_day, ts) VALUES (?, ?, ?)")) {
                ps.setString(1, visitorId);
                ps.setString(2, DAY.format(now));
                ps.setString(3, TS.format(now));
                ps.executeUpdate();
            } catch (SQLException e) {
                // 23xxx = integrity constraint violation: this visitor already
                // counted today. That is the dedupe working, not an error.
                if (e.getSQLState() == null || !e.getSQLState().startsWith("23")) {
                    throw e;
                }
            }
            return snapshot(conn);
        }
    }

    public Map<String, Object> recordEvent(String name, String visitorId) throws SQLException {
        synchronized (lock) {
            Connection conn = connection();
            try (PreparedStatement ps = conn.prepareStatement(
                    "INSERT INTO usage_events(event_name, visitor_id, ts) VALUES (?, ?, ?)")) {
                ps.setString(1, name);
                ps.setString(2, visitorId);
                ps.setString(3, TS.format(ZonedDateTime.now(ZoneOffset.UTC)));
                ps.executeUpdate();
            }
            return snapshot(conn);
        }
    }

    private Map<String, Object> snapshot(Connection conn) throws SQLException {
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("unique_visitors", scalar(conn, "SELECT COUNT(DISTINCT visitor_id) FROM usage_visits"));
        out.put("total_visits", scalar(conn, "SELECT COUNT(*) FROM usage_visits"));
        out.put("since", since(conn));
        Map<String, Object> events = new LinkedHashMap<>();
        try (Statement st = conn.createStatement();
             ResultSet rs = st.executeQuery(
                     "SELECT event_name, COUNT(*) FROM usage_events GROUP BY event_name ORDER BY 2 DESC")) {
            while (rs.next()) {
                events.put(rs.getString(1), rs.getLong(2));
            }
        }
        out.put("events", events);
        return out;
    }

    private long scalar(Connection conn, String sql) throws SQLException {
        try (Statement st = conn.createStatement();
             ResultSet rs = st.executeQuery(sql)) {
            return rs.next() ? rs.getLong(1) : 0L;
        }
    }

    private String since(Connection conn) throws SQLException {
        try (PreparedStatement ps = conn.prepareStatement("SELECT v FROM usage_meta WHERE k = 'since'");
             ResultSet rs = ps.executeQuery()) {
            return rs.next() ? rs.getString(1) : null;
        }
    }

    private Connection connection() throws SQLException {
        if (connection == null || connection.isClosed()) {
            log.info("Opening usage database at {}", jdbcUrl);
            connection = DriverManager.getConnection(jdbcUrl);
            try (Statement st = connection.createStatement()) {
                st.execute("CREATE TABLE IF NOT EXISTS usage_visits ("
                        + "visitor_id VARCHAR(64) NOT NULL, "
                        + "visit_day VARCHAR(10) NOT NULL, "
                        + "ts VARCHAR(32) NOT NULL)");
                st.execute("CREATE UNIQUE INDEX IF NOT EXISTS idx_usage_visits_visitor_day "
                        + "ON usage_visits(visitor_id, visit_day)");
                st.execute("CREATE TABLE IF NOT EXISTS usage_events ("
                        + "event_name VARCHAR(64) NOT NULL, "
                        + "visitor_id VARCHAR(64), "
                        + "ts VARCHAR(32) NOT NULL)");
                st.execute("CREATE INDEX IF NOT EXISTS idx_usage_events_name ON usage_events(event_name)");
                st.execute("CREATE TABLE IF NOT EXISTS usage_meta ("
                        + "k VARCHAR(32) PRIMARY KEY, v VARCHAR(64) NOT NULL)");
            }
            if (since(connection) == null) {
                try (PreparedStatement ps = connection.prepareStatement(
                        "INSERT INTO usage_meta(k, v) VALUES ('since', ?)")) {
                    ps.setString(1, TS.format(ZonedDateTime.now(ZoneOffset.UTC)));
                    ps.executeUpdate();
                }
            }
        }
        return connection;
    }

    @PreDestroy
    public void close() {
        synchronized (lock) {
            if (connection != null) {
                try {
                    connection.close();
                } catch (SQLException e) {
                    log.warn("Failed to close usage database", e);
                }
                connection = null;
            }
        }
    }
}
