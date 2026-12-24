package com.example.demo.service;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.UUID;
import java.util.stream.IntStream;

import static org.assertj.core.api.Assertions.assertThat;

class TokenUsageTest {
    private final JdbcTemplate jdbc = new JdbcTemplate(new DriverManagerDataSource(
            "jdbc:h2:mem:" + UUID.randomUUID() + ";DB_CLOSE_DELAY=-1"));
    private final TokenUsage usage = new TokenUsage(jdbc);

    @BeforeEach
    void setup() {
        usage.initialize();
    }

    @Test
    void separatesActivitiesAndMissingCountsAcrossRestart() {
        var model = "Ollama · qwen";
        usage.insert("old", Instant.now().minusSeconds(120).getEpochSecond(), model, "Chat", 50, 8, null);
        assertThat(usage.snapshot().recent()).isEmpty();
        usage.record(model, "Chat", 12, 3);
        usage.record(model, "Chat", null, 1);
        usage.record(model, "Benchmark", 2, 1);
        usage.record("Cloud · qwen", "Chat", 10, 4);
        var snapshot = usage.snapshot();
        assertThat(snapshot.totals()).containsExactlyInAnyOrder(
                new TokenUsage.Total(model, "Chat", 62, 12, 1),
                new TokenUsage.Total(model, "Benchmark", 2, 1, 0),
                new TokenUsage.Total("Cloud · qwen", "Chat", 10, 4, 0));
        assertThat(snapshot.recent().stream().mapToLong(r -> r.input() + r.output()).sum()).isEqualTo(33);
        assertThat(new TokenUsage(jdbc).snapshot().totals()).isEqualTo(snapshot.totals());
    }

    @Test
    void concurrentCallsAndTrainingBatchesRemainDistinct() {
        IntStream.range(0, 32).parallel().forEach(i -> usage.record("Nanochat · v1", "Playground", 6, 0));
        usage.record("Test", "Training", 421, 0, "run-a");
        usage.record("Test", "Training", 170, 0, "run-b");
        usage.linkCheckpoint("run-a", 2);
        assertThat(usage.snapshot().totals()).containsExactlyInAnyOrder(
                new TokenUsage.Total("Nanochat · v1", "Playground", 192, 0, 0),
                new TokenUsage.Total("Nanochat · v2", "Training", 421, 0, 0),
                new TokenUsage.Total("Test", "Training", 170, 0, 0));
    }

    @Test
    void benchmarkEventsCanBeRetriedWithoutDoubleCounting(@TempDir Path dir) throws Exception {
        var importer = new BenchmarkUsage(dir.toString(), usage);
        var file = dir.resolve("usage-" + UUID.randomUUID() + ".json");
        for (int i = 0; i < 2; i++) {
            Files.writeString(file, """
                    {"recorded":"2026-01-01T12:00:00+00:00","model":"qwen","input":50,"output":12}
                    """);
            importer.collect();
            assertThat(file).doesNotExist();
        }
        assertThat(usage.snapshot().totals()).containsExactly(new TokenUsage.Total("Ollama · qwen", "Benchmark", 50, 12, 0));
    }
}
