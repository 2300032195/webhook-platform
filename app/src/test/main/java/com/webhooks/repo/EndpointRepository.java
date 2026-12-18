package com.webhooks.repo;

import com.webhooks.domain.EndpointView;
import com.webhooks.util.Db;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

@Repository
public class EndpointRepository {
    private final JdbcTemplate jdbc;

    public EndpointRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public long insert(long clientId, String url, String secret) {
        return Db.insertReturningId(jdbc,
                "INSERT INTO endpoint(client_id, url, secret, status, consecutive_failures) VALUES (?, ?, ?, 'ACTIVE', 0)",
                clientId, url, secret);
    }

    public void addSubscription(long endpointId, String eventType) {
        jdbc.update("INSERT INTO subscription(endpoint_id, event_type) VALUES (?, ?)", endpointId, eventType);
    }

    public List<EndpointView> listByClient(long clientId) {
        return jdbc.query("SELECT id, url, status, consecutive_failures FROM endpoint WHERE client_id = ? ORDER BY id",
                (rs, i) -> new EndpointView(rs.getLong("id"), rs.getString("url"), rs.getString("status"),
                        rs.getInt("consecutive_failures"), eventTypes(rs.getLong("id"))),
                clientId);
    }

    public Optional<EndpointView> findByIdAndClient(long id, long clientId) {
        return jdbc.query("SELECT id, url, status, consecutive_failures FROM endpoint WHERE id = ? AND client_id = ?",
                (rs, i) -> new EndpointView(rs.getLong("id"), rs.getString("url"), rs.getString("status"),
                        rs.getInt("consecutive_failures"), eventTypes(rs.getLong("id"))),
                id, clientId).stream().findFirst();
    }

    private List<String> eventTypes(long endpointId) {
        return jdbc.queryForList("SELECT event_type FROM subscription WHERE endpoint_id = ? ORDER BY event_type",
                String.class, endpointId);
    }

    /**
     * Endpoints that should get a delivery for this event type. PAUSED endpoints are included on purpose:
     * their deliveries wait (the claim query skips them) and flow again after /resume, so nothing is lost.
     */
    public List<Long> findSubscribedEndpointIds(long clientId, String eventType) {
        return jdbc.queryForList(
                "SELECT e.id FROM endpoint e JOIN subscription s ON s.endpoint_id = e.id " +
                        "WHERE e.client_id = ? AND e.status IN ('ACTIVE','PAUSED') AND s.event_type = ? ORDER BY e.id",
                Long.class, clientId, eventType);
    }

    /** Count a failure; pause the endpoint once the threshold is reached. */
    public void recordFailure(long endpointId, int pauseThreshold) {
        jdbc.update("UPDATE endpoint SET consecutive_failures = consecutive_failures + 1 WHERE id = ?", endpointId);
        jdbc.update("UPDATE endpoint SET status = 'PAUSED' " +
                "WHERE id = ? AND status = 'ACTIVE' AND consecutive_failures >= ?", endpointId, pauseThreshold);
    }

    public void resetFailures(long endpointId) {
        jdbc.update("UPDATE endpoint SET consecutive_failures = 0 WHERE id = ? AND consecutive_failures <> 0", endpointId);
    }

    public boolean resume(long endpointId, long clientId) {
        return jdbc.update("UPDATE endpoint SET status = 'ACTIVE', consecutive_failures = 0 " +
                "WHERE id = ? AND client_id = ?", endpointId, clientId) > 0;
    }

    public boolean existsForClientWithUrl(long clientId, String url) {
        Integer n = jdbc.queryForObject("SELECT COUNT(*) FROM endpoint WHERE client_id = ? AND url = ?",
                Integer.class, clientId, url);
        return n != null && n > 0;
    }
}
