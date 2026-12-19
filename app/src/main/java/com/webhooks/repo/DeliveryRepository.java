package com.webhooks.repo;

import com.webhooks.domain.AttemptRecord;
import com.webhooks.domain.DeliveryJob;
import com.webhooks.domain.DeliverySummary;
import com.webhooks.util.Db;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

@Repository
public class DeliveryRepository {
    private final JdbcTemplate jdbc;
    private final NamedParameterJdbcTemplate named;

    private static final RowMapper<DeliverySummary> SUMMARY = (rs, i) -> new DeliverySummary(
            rs.getLong("id"), rs.getLong("event_id"), rs.getLong("endpoint_id"), rs.getString("status"),
            rs.getInt("attempt_count"), Db.instant(rs, "next_attempt_at"));

    public DeliveryRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
        this.named = new NamedParameterJdbcTemplate(jdbc);
    }

    public void insertPending(long eventId, long endpointId, Instant now) {
        jdbc.update("INSERT INTO delivery(event_id, endpoint_id, status, attempt_count, next_attempt_at) " +
                "VALUES (?, ?, 'PENDING', 0, ?)", eventId, endpointId, Db.ts(now));
    }

    /**
     * Must run inside a transaction. FOR UPDATE SKIP LOCKED: rows another worker already locked are skipped,
     * so two workers never claim the same delivery. "OF d" locks only delivery rows, not endpoint rows.
     * Deliveries of PAUSED endpoints are not selected.
     */
    public List<Long> lockDueIds(Instant now, int n) {
        return jdbc.queryForList(
                "SELECT d.id FROM delivery d JOIN endpoint e ON e.id = d.endpoint_id " +
                        "WHERE e.status = 'ACTIVE' AND d.status IN ('PENDING','RETRYING') AND d.next_attempt_at <= ? " +
                        "ORDER BY d.next_attempt_at LIMIT ? FOR UPDATE OF d SKIP LOCKED",
                Long.class, Db.ts(now), n);
    }

    public void markInProgress(List<Long> ids, Instant lockedUntil) {
        named.update("UPDATE delivery SET status = 'IN_PROGRESS', locked_until = :until WHERE id IN (:ids)",
                new MapSqlParameterSource().addValue("until", Db.ts(lockedUntil)).addValue("ids", ids));
    }

    public Optional<DeliveryJob> loadJob(long id) {
        return jdbc.query(
                "SELECT d.id, d.event_id, d.endpoint_id, d.attempt_count, d.status, e.url, e.secret, " +
                        "ev.type AS event_type, ev.payload " +
                        "FROM delivery d JOIN endpoint e ON e.id = d.endpoint_id JOIN event ev ON ev.id = d.event_id " +
                        "WHERE d.id = ?",
                (rs, i) -> new DeliveryJob(rs.getLong("id"), rs.getLong("event_id"), rs.getLong("endpoint_id"),
                        rs.getInt("attempt_count"), rs.getString("status"), rs.getString("url"),
                        rs.getString("secret"), rs.getString("event_type"), rs.getString("payload")),
                id).stream().findFirst();
    }

    public void insertAttempt(long deliveryId, int attemptNo, Integer responseCode, int latencyMs, String error) {
        String err = error == null ? null : (error.length() > 500 ? error.substring(0, 500) : error);
        jdbc.update("INSERT INTO delivery_attempt(delivery_id, attempt_no, response_code, latency_ms, error) " +
                "VALUES (?, ?, ?, ?, ?)", deliveryId, attemptNo, responseCode, latencyMs, err);
    }

    // The three "final state" updates only touch rows that are still IN_PROGRESS, so a slow worker
    // can never overwrite a row the reaper has already handed back.
    public int markSucceeded(long id, int attemptCount) {
        return jdbc.update("UPDATE delivery SET status = 'SUCCEEDED', attempt_count = ?, locked_until = NULL " +
                "WHERE id = ? AND status = 'IN_PROGRESS'", attemptCount, id);
    }

    public int markRetrying(long id, int attemptCount, Instant nextAttemptAt) {
        return jdbc.update("UPDATE delivery SET status = 'RETRYING', attempt_count = ?, next_attempt_at = ?, " +
                "locked_until = NULL WHERE id = ? AND status = 'IN_PROGRESS'", attemptCount, Db.ts(nextAttemptAt), id);
    }

    public int markDead(long id, int attemptCount) {
        return jdbc.update("UPDATE delivery SET status = 'DEAD', attempt_count = ?, locked_until = NULL " +
                "WHERE id = ? AND status = 'IN_PROGRESS'", attemptCount, id);
    }

    /** Crash recovery: deliveries whose lock expired go back to the queue. */
    public int reapStale(Instant now) {
        return jdbc.update("UPDATE delivery SET status = 'RETRYING', next_attempt_at = ?, locked_until = NULL " +
                "WHERE status = 'IN_PROGRESS' AND locked_until < ?", Db.ts(now), Db.ts(now));
    }

    // ---------- admin reads ----------
    public List<DeliverySummary> list(String status, int page, int size) {
        String base = "SELECT id, event_id, endpoint_id, status, attempt_count, next_attempt_at FROM delivery ";
        if (status == null) {
            return jdbc.query(base + "ORDER BY id DESC LIMIT ? OFFSET ?", SUMMARY, size, page * size);
        }
        return jdbc.query(base + "WHERE status = ? ORDER BY id DESC LIMIT ? OFFSET ?", SUMMARY, status, size, page * size);
    }

    public long count(String status) {
        Long n = status == null
                ? jdbc.queryForObject("SELECT COUNT(*) FROM delivery", Long.class)
                : jdbc.queryForObject("SELECT COUNT(*) FROM delivery WHERE status = ?", Long.class, status);
        return n == null ? 0 : n;
    }

    public Optional<DeliverySummary> findSummary(long id) {
        return jdbc.query("SELECT id, event_id, endpoint_id, status, attempt_count, next_attempt_at " +
                "FROM delivery WHERE id = ?", SUMMARY, id).stream().findFirst();
    }

    public List<AttemptRecord> attempts(long deliveryId) {
        return jdbc.query("SELECT attempt_no, response_code, latency_ms, error, at FROM delivery_attempt " +
                        "WHERE delivery_id = ? ORDER BY attempt_no, id",
                (rs, i) -> new AttemptRecord(rs.getInt("attempt_no"), (Integer) rs.getObject("response_code"),
                        rs.getInt("latency_ms"), rs.getString("error"), Db.instant(rs, "at")),
                deliveryId);
    }

    public int replay(long id, Instant now) {
        return jdbc.update("UPDATE delivery SET status = 'PENDING', attempt_count = 0, next_attempt_at = ?, " +
                "locked_until = NULL WHERE id = ? AND status = 'DEAD'", Db.ts(now), id);
    }
}
