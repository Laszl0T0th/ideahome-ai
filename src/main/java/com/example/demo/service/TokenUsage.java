package com.example.demo.service;

import jakarta.annotation.PostConstruct;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DataAccessException;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.init.ResourceDatabasePopulator;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicLong;

@Service
@Slf4j
public class TokenUsage {
    public record Total(String model, String activity, long input, long output, long missing) {}
    public record Bucket(long second, String model, String activity, long input, long output) {}
    public record Snapshot(long second, List<Total> totals, List<Bucket> recent, long missedWrites) {}

    private final JdbcTemplate jdbc;
    private final AtomicLong revision = new AtomicLong();
    private final AtomicLong missedWrites = new AtomicLong();
    private long cachedRevision = -1;
    private long cachedAt;
    private List<Total> totals;

    public TokenUsage(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @PostConstruct
    public void initialize() {
        new ResourceDatabasePopulator(new ClassPathResource("research/tokens.sql"))
                .execute(Objects.requireNonNull(jdbc.getDataSource()));
    }

    public void record(String model, String activity, Integer input, Integer output) {
        record(model, activity, input, output, null);
    }

    public void record(String model, String activity, Integer input, Integer output, String runId) {
        try {
            insert(UUID.randomUUID().toString(), Instant.now().getEpochSecond(), model, activity, input, output, runId);
        } catch (DataAccessException failure) {
            // A measurement outage must not discard a valid answer or training run.
            if (missedWrites.incrementAndGet() == 1) log.warn("Token usage could not be saved", failure);
        }
    }

    void insert(String id, long second, String model, String activity, Integer input, Integer output, String runId) {
        try {
            jdbc.update("""
                    INSERT INTO ai_token_usage
                    (event_id,recorded_sec,model_name,activity,input_tokens,output_tokens,run_id)
                    VALUES (?,?,?,?,?,?,?)
                    """, id, second, model, activity, input != null && input >= 0 ? input : null,
                    output != null && output >= 0 ? output : null, runId);
            revision.incrementAndGet();
        } catch (DuplicateKeyException alreadyStored) {
            // A local benchmark event may be delivered again after restart.
        }
    }

    public void linkCheckpoint(String runId, int version) {
        try {
            jdbc.update("UPDATE ai_token_usage SET model_name=? WHERE run_id=?", nanochat(version), runId);
            revision.incrementAndGet();
        } catch (DataAccessException failure) {
            log.warn("Training usage remains under its original run name", failure);
        }
    }

    public static String nanochat(Integer version) {
        return version == null ? "Nanochat" : "Nanochat · v" + version;
    }

    public synchronized Snapshot snapshot() {
        long now = Instant.now().getEpochSecond();
        long current = revision.get();
        // Only the rolling minute needs to be read every second while idle.
        if (current != cachedRevision || now - cachedAt >= 60) {
            totals = jdbc.query("""
                    SELECT model_name,activity,SUM(input_tokens),SUM(output_tokens),
                           SUM(CASE WHEN input_tokens IS NULL OR output_tokens IS NULL THEN 1 ELSE 0 END)
                    FROM ai_token_usage GROUP BY model_name,activity ORDER BY model_name,activity
                    """, (rs, i) -> new Total(rs.getString(1), rs.getString(2), rs.getLong(3), rs.getLong(4), rs.getLong(5)));
            cachedRevision = current;
            cachedAt = now;
        }
        var recent = jdbc.query("""
                SELECT recorded_sec,model_name,activity,SUM(input_tokens),SUM(output_tokens)
                FROM ai_token_usage WHERE recorded_sec BETWEEN ? AND ?
                GROUP BY recorded_sec,model_name,activity ORDER BY recorded_sec
                """, (rs, i) -> new Bucket(rs.getLong(1), rs.getString(2), rs.getString(3), rs.getLong(4), rs.getLong(5)),
                now - 59, now);
        return new Snapshot(now, totals, recent, missedWrites.get());
    }
}
