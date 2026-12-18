package com.webhooks.repo;

import com.webhooks.domain.EventRecord;
import com.webhooks.util.Db;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.util.Optional;

@Repository
public class EventRepository {
    private final JdbcTemplate jdbc;

    public EventRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public Optional<EventRecord> findByClientAndKey(long clientId, String key) {
        return jdbc.query("SELECT id, type FROM event WHERE client_id = ? AND idempotency_key = ?",
                (rs, i) -> new EventRecord(rs.getLong("id"), rs.getString("type")),
                clientId, key).stream().findFirst();
    }

    /** payloadJson goes into a MySQL JSON column as plain text. */
    public long insert(long clientId, String type, String payloadJson, String key) {
        return Db.insertReturningId(jdbc,
                "INSERT INTO event(client_id, type, payload, idempotency_key) VALUES (?, ?, ?, ?)",
                clientId, type, payloadJson, key);
    }
}
