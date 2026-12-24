package com.example.demo.service;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.web.server.ResponseStatusException;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.*;

class ExperimentHistoryTest {
    @Test
    void legacyReportsAreImportedOnceAndMissingMetricsStayUnknown(@TempDir Path home) throws Exception {
        var db = new DriverManagerDataSource("jdbc:h2:mem:" + UUID.randomUUID() + ";DB_CLOSE_DELAY=-1");
        var history = new ExperimentHistory(new JdbcTemplate(db), home.toString(), home.toString());
        history.initialize();
        assertThat(history.list()).isEmpty();
        Files.writeString(home.resolve("training.json"), """
                {"recorded":"2026-01-01T00:00:00Z","losses":[1,0.2],"parameters":42,"examples":10,
                 "checks":6,"correct":4,"peakMiB":19.5}
                """);
        history.initialize();
        history.initialize();
        assertThat(history.list()).hasSize(1);
        var imported = history.list().getFirst();
        assertThat(imported.name()).isEqualTo("Imported report");
        assertThat(imported.modelVersion()).isNull();
        assertThat(imported.elapsedMs()).isNull();
        assertThat(imported.config()).isNull();
        assertThat(imported.finalLoss()).isEqualTo(0.2);
        assertThat(history.losses(UUID.fromString(imported.id()))).containsExactly(1, 0.2);
        assertThatThrownBy(() -> history.losses(UUID.randomUUID())).isInstanceOf(ResponseStatusException.class);
    }

    @Test
    void failedWorkerWithoutStepsHasNoLossOrAccuracy(@TempDir Path home) {
        var db = new DriverManagerDataSource("jdbc:h2:mem:" + UUID.randomUUID() + ";DB_CLOSE_DELAY=-1");
        var history = new ExperimentHistory(new JdbcTemplate(db), home.toString(), home.toString());
        history.initialize();
        var id = UUID.randomUUID();
        var config = new TrainingConfig(100, 0.002, 0, 42, 2, 2, 128, 16, "cpu", "float32");
        history.incomplete(id.toString(), "Failed", "Trial", 3, 105, config, List.of(), 542);
        var failed = history.list().getFirst();
        assertThat(failed.config()).isEqualTo(config);
        assertThat(failed.stepsDone()).isZero();
        assertThat(failed.finalLoss()).isNull();
        assertThat(failed.correct()).isNull();
        assertThat(failed.elapsedMs()).isEqualTo(542);
        assertThat(history.losses(id)).isEmpty();
    }
}
