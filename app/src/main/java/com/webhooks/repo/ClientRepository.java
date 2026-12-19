package com.webhooks.repo;

import com.webhooks.util.Db;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.util.Optional;

@Repository
public class ClientRepository {
    private final JdbcTemplate jdbc;

    public ClientRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public Optional<Long> findIdByKeyHash(String hash) {
        return jdbc.queryForList("SELECT id FROM api_client WHERE api_key_hash = ?", Long.class, hash)
                .stream().findFirst();
    }

    public long create(String name, String keyHash) {
        return Db.insertReturningId(jdbc, "INSERT INTO api_client(name, api_key_hash) VALUES (?, ?)", name, keyHash);
    }
}
