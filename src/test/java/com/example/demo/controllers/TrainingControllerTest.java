package com.example.demo.controllers;

import com.example.demo.service.TrainingConfig;
import com.example.demo.service.ModelLibrary;
import com.example.demo.service.ExperimentHistory;
import com.example.demo.service.ModelPlayground;
import java.util.List;

import com.example.demo.service.TrainingDataset;
import com.example.demo.service.TokenUsage;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.web.server.ResponseStatusException;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;

import static org.assertj.core.api.Assertions.*;
import static org.awaitility.Awaitility.await;

class TrainingControllerTest {
    @TempDir Path home;

    private TrainingConfig defaults(int steps) {
        return new TrainingConfig(steps, null, null, null, null, null, null, null, null, null);
    }

    private ExperimentHistory history;
    private TokenUsage usage;

    private TrainingDataset dataset() {
        var db = new DriverManagerDataSource("jdbc:h2:mem:" + java.util.UUID.randomUUID() + ";DB_CLOSE_DELAY=-1");
        history = new ExperimentHistory(new JdbcTemplate(db), home.toString(), home.resolve("results").toString());
        history.initialize();
        usage = new TokenUsage(new JdbcTemplate(db));
        usage.initialize();
        var dataset = new TrainingDataset(new JdbcTemplate(db));
        dataset.initialize();
        var draft = dataset.load(null);
        for (int i = 0; i < 100; i++)
            draft.examples().add(new TrainingDataset.Example("extra" + i, "stock"));
        dataset.save(draft);
        return dataset;
    }

    @Test
    void missingWorkspaceDoesNotStartAJob() {
        var controller = new TrainingController(home.toString(), home.resolve("results").toString(), dataset(), new ModelLibrary(home.toString(), null), history, usage);
        assertThatThrownBy(() -> controller.start(defaults(100), 2L, "Default")).isInstanceOf(ResponseStatusException.class);
        assertThat(controller.status().state()).isEqualTo("Idle");
    }

    @Test
    @EnabledIfSystemProperty(named = "training.smoke", matches = "true")
    void realGpuTrainingReportsProgressAndPreservesLastCompletedRun() throws Exception {
        var source = Path.of("../ai-research").toAbsolutePath();
        for (String folder : new String[]{".venv", "nanochat"}) {
            Files.createSymbolicLink(home.resolve(folder), source.resolve(folder));
        }
        for (String script : new String[]{"intent.py", "report.py"}) {
            Files.copy(Path.of("research", script), home.resolve(script));
        }
        var reports = home.resolve("results");
        var checkpoint = home.resolve("intent.pt");
        Files.writeString(checkpoint, "original");
        var models = new ModelLibrary(home.toString(), null);
        var controller = new TrainingController(home.toString(), reports.toString(), dataset(), models, history, usage);
        try {
            var custom = new TrainingConfig(100, 0.001, 16, 7, 3, 4, 64, 8, "cuda", "bfloat16");
            var first = controller.start(custom, 2L, "Small GPU");
            assertThat(first.config()).isEqualTo(custom);
            assertThatThrownBy(() -> controller.start(defaults(20), null, "Second")).isInstanceOf(ResponseStatusException.class);
            await().atMost(Duration.ofSeconds(90)).pollInterval(Duration.ofMillis(20))
                    .until(() -> controller.status().state().equals("Training"));
            await().atMost(Duration.ofSeconds(60)).until(() -> controller.status().state().equals("Completed"));
            assertThat(controller.status().losses()).hasSize(100);
            var measured = usage.snapshot().totals().getFirst();
            assertThat(measured.model()).isEqualTo("Nanochat · v1");
            assertThat(measured.input()).isPositive();
            assertThat(measured.output()).isZero();
            assertThat(checkpoint).hasContent("original");
            var versions = models.catalog().versions();
            assertThat(versions).hasSize(1);
            assertThat(versions.getFirst().config()).isEqualTo(custom);
            assertThat(versions.getFirst().name()).isEqualTo("Small GPU");
            Files.copy(home.resolve("model-versions/v1/intent.pt"), checkpoint, java.nio.file.StandardCopyOption.REPLACE_EXISTING);
            byte[] saved = Files.readAllBytes(checkpoint);
            var report = Files.readString(reports.resolve("training.json"));
            assertThat(history.list().getFirst().examples()).isEqualTo(205);
            assertThat(history.list().getFirst().datasetVersion()).isEqualTo(2L);
            assertThat(history.list().getFirst().id()).isEqualTo(first.id());
            assertThat(history.list().getFirst().elapsedMs()).isPositive();
            assertThat(new ResearchController(null, reports.toString()).reports().training().data().config())
                    .isEqualTo(custom);
            var evaluate = new ProcessBuilder(home.resolve(".venv/bin/python").toString(), "intent.py", "evaluate")
                    .directory(home.toFile()).inheritIO();
            evaluate.environment().put("NANOCHAT_DTYPE", "float32");
            assertThat(evaluate.start().waitFor()).isZero();
            assertThat(saved.length).isGreaterThan(1000);
            var next = controller.start(defaults(500), null, "Cancelled");
            assertThatThrownBy(() -> controller.cancel(first.id())).isInstanceOf(ResponseStatusException.class);
            await().atMost(Duration.ofSeconds(90)).until(() -> controller.status().state().equals("Training"));
            controller.cancel(next.id());
            await().atMost(Duration.ofSeconds(10)).until(() -> controller.status().state().equals("Cancelled"));
            assertThat(Files.readAllBytes(checkpoint)).isEqualTo(saved);
            assertThat(Files.readString(reports.resolve("training.json"))).isEqualTo(report);
            var cpu = new TrainingConfig(10, 0.003, 0, 15, 1, 1, 64, 12, "cpu", "float32");
            controller.start(cpu, null, "CPU");
            await().atMost(Duration.ofSeconds(60)).until(() -> controller.status().state().equals("Completed"));
            var result = new ResearchController(null, reports.toString()).reports().training().data();
            assertThat(result.config()).isEqualTo(cpu);
            assertThat(result.peakMiB()).isZero();
            assertThat(result.losses()).hasSize(10);
            history.initialize();
            assertThat(history.list()).extracting(ExperimentHistory.Run::state)
                    .containsExactly("Completed", "Cancelled", "Completed");
            assertThat(history.list().getFirst().peakMiB()).isNull();
            assertThat(history.list().get(1).modelVersion()).isNull();
            assertThat(history.list().get(1).stepsDone()).isPositive();
            assertThat(history.losses(java.util.UUID.fromString(first.id()))).hasSize(100);
            assertThat(models.catalog().active()).isOne();
            assertThat(models.catalog().versions()).hasSize(2);
            var playground = new ModelPlayground(home.toString(), models);
            var scores = playground.compare(new ModelPlayground.Query(
                    "Ismeretlen mennyi a lámpa ára és van még kamera készleten?", List.of(2, 1)));
            assertThat(scores).extracting(ModelPlayground.Result::version).containsExactly(2, 1);
            assertThat(scores[0].truncated()).isZero();
            assertThat(scores[1].truncated()).isEqualTo(3);
            for (var score : scores) {
                assertThat(score.unknown()).isPositive();
                assertThat(score.scores()).containsOnlyKeys("price", "stock", "other");
                assertThat(score.scores().values().stream().mapToDouble(Double::doubleValue).sum())
                        .isCloseTo(1, within(0.00001));
                assertThat(score.scores().get(score.prediction())).isEqualTo(java.util.Collections.max(score.scores().values()));
            }
            assertThat(Files.readAllBytes(checkpoint)).isEqualTo(saved);
            assertThat(models.catalog().active()).isOne();
            Files.copy(home.resolve("model-versions/v2/intent.pt"), checkpoint, java.nio.file.StandardCopyOption.REPLACE_EXISTING);
            assertThat(evaluate.start().waitFor()).isZero();
        } finally {
            controller.stop();
        }
    }
}
