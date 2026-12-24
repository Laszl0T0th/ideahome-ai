package com.example.demo.service;

import jakarta.annotation.PostConstruct;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.io.ClassPathResource;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.init.ResourceDatabasePopulator;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;
import tools.jackson.databind.json.JsonMapper;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

@Service
@Slf4j
public class ExperimentHistory {
    public record Run(String id, long recorded, String state, String name, Integer modelVersion,
                      Long datasetVersion, int examples, TrainingConfig config, int stepsDone,
                      Double finalLoss, Long elapsedMs, Long parameters, Integer correct, Integer checks,
                      Double peakMiB) {}

    private final JdbcTemplate jdbc;
    private final Path archive;
    private final Path latest;
    private final JsonMapper json = JsonMapper.builder().build();

    public ExperimentHistory(JdbcTemplate jdbc, @Value("${app.research.home:../ai-research}") String home,
                             @Value("${app.research.directory:../ai-research/results}") String reports) {
        this.jdbc = jdbc;
        archive = Path.of(home).resolve("model-versions");
        latest = Path.of(reports).resolve("training.json");
    }

    @PostConstruct
    public void initialize() {
        new ResourceDatabasePopulator(new ClassPathResource("research/experiments.sql"))
                .execute(Objects.requireNonNull(jdbc.getDataSource()));
        // Prefer versioned reports. The latest report is normally a copy of one of them.
        if (Files.isDirectory(archive)) {
            try (var dirs = Files.list(archive)) {
                dirs.filter(p -> p.getFileName().toString().matches("v[1-9][0-9]*"))
                        .forEach(dir -> importReport(dir.resolve("training.json"), dir.resolve("metadata.json")));
            } catch (IOException failure) {
                log.warn("Cannot scan archived training reports", failure);
            }
        }
        importReport(latest, null);
    }

    private void importReport(Path path, Path metadata) {
        if (!Files.isRegularFile(path)) return;
        try {
            if (Files.size(path) > 131072) throw new IOException("Oversized training report");
            var report = json.readValue(Files.readString(path), TrainingReport.class);
            String name = "Imported report";
            Integer version = null;
            if (metadata != null) {
                var entry = json.readValue(Files.readString(metadata), ModelLibrary.Entry.class);
                name = entry.name();
                version = entry.version();
            }
            completed(name, version, report);
        } catch (IOException | RuntimeException failure) {
            log.warn("Cannot import training report {}", path, failure);
        }
    }

    public void completed(String name, Integer version, TrainingReport report) {
        var at = Instant.parse(report.recorded());
        var losses = report.losses();
        if (losses.isEmpty() || losses.size() > 2000 || losses.stream().anyMatch(v -> !Double.isFinite(v) || v < 0)
                || report.correct() < 0 || report.correct() > report.checks())
            throw new IllegalArgumentException("Invalid training metrics");
        String id = report.runId() == null
                ? UUID.nameUUIDFromBytes(at.toString().getBytes(StandardCharsets.UTF_8)).toString()
                : UUID.fromString(report.runId()).toString();
        Double peak = report.config() != null && "cpu".equals(report.config().device()) ? null : report.peakMiB();
        save(new Run(id, at.toEpochMilli(), "Completed", name, version, report.datasetVersion(),
                report.examples(), report.config(), losses.size(), losses.getLast(), report.elapsedMs(),
                report.parameters(), report.correct(), report.checks(), peak), losses);
    }

    public void incomplete(String id, String state, String name, long dataset, int examples,
                           TrainingConfig config, List<Double> losses, long elapsed) {
        save(new Run(id, System.currentTimeMillis(), state, name, null, dataset, examples, config,
                losses.size(), losses.isEmpty() ? null : losses.getLast(), elapsed, null, null, null, null), losses);
    }

    private void save(Run run, List<Double> losses) {
        try {
            jdbc.update("""
                    INSERT INTO training_runs
                    (run_id, recorded_ms, run_status, model_name, model_version, dataset_version, example_count,
                     config_json, steps_done, final_loss, loss_json, elapsed_ms, parameter_count,
                     checks_passed, checks_total, peak_gpu_mib)
                    VALUES (?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?)
                    """, run.id(), run.recorded(), run.state(), run.name(), run.modelVersion(), run.datasetVersion(),
                    run.examples(), run.config() == null ? null : json.writeValueAsString(run.config()),
                    run.stepsDone(), run.finalLoss(), json.writeValueAsString(losses), run.elapsedMs(),
                    run.parameters(), run.correct(), run.checks(), run.peakMiB());
        } catch (DuplicateKeyException alreadyImported) {
            // A dashboard restart or the latest report can refer to the same immutable run.
        }
    }

    public List<Run> list() {
        return jdbc.query("""
                SELECT run_id, recorded_ms, run_status, model_name, model_version, dataset_version, example_count,
                       config_json, steps_done, final_loss, elapsed_ms, parameter_count, checks_passed, checks_total, peak_gpu_mib
                FROM training_runs ORDER BY recorded_ms DESC, run_id DESC
                """, (rs, i) -> {
            String config = rs.getString("config_json");
            return new Run(rs.getString("run_id"), rs.getLong("recorded_ms"), rs.getString("run_status"),
                    rs.getString("model_name"), rs.getObject("model_version", Integer.class),
                    rs.getObject("dataset_version", Long.class), rs.getInt("example_count"),
                    config == null ? null : json.readValue(config, TrainingConfig.class),
                    rs.getInt("steps_done"), rs.getObject("final_loss", Double.class),
                    rs.getObject("elapsed_ms", Long.class), rs.getObject("parameter_count", Long.class),
                    rs.getObject("checks_passed", Integer.class), rs.getObject("checks_total", Integer.class),
                    rs.getObject("peak_gpu_mib", Double.class));
        });
    }

    public double[] losses(UUID id) {
        return jdbc.query("SELECT loss_json FROM training_runs WHERE run_id=?",
                        (rs, i) -> json.readValue(rs.getString(1), double[].class), id.toString())
                .stream().findFirst().orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
    }
}
