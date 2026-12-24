package com.example.demo.controllers;

import com.example.demo.service.ModelLibrary;
import com.example.demo.service.ExperimentHistory;
import com.example.demo.service.TrainingReport;
import com.example.demo.service.TokenUsage;
import com.example.demo.service.TrainingConfig;
import com.example.demo.service.TrainingDataset;
import tools.jackson.databind.json.JsonMapper;
import jakarta.annotation.PreDestroy;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.TimeUnit;

@Slf4j
@RestController
@RequestMapping("/admin/research/training")
public class TrainingController {
    public record Status(String id, String state, int steps, long datasetVersion, List<Double> losses, long elapsedMs, String message, TrainingConfig config) {}

    private final TrainingDataset dataset;
    private final ModelLibrary models;
    private final ExperimentHistory history;
    private final TokenUsage usage;
    private int pendingTokens;
    private long lastFlush;
    private int exampleCount;
    private String modelName;
    private long datasetVersion;
    private final Path home;
    private final Path reports;
    private final List<Double> losses = new ArrayList<>();
    private String id = "";
    private String state = "Idle";
    private String message = "";
    private TrainingConfig config;
    private long started;
    private long elapsed;
    private Process worker;

    public TrainingController(@Value("${app.research.home:../ai-research}") String home,
                              @Value("${app.research.directory:../ai-research/results}") String reports,
                              TrainingDataset dataset, ModelLibrary models, ExperimentHistory history, TokenUsage usage) {
        this.usage = usage;
        this.history = history;
        this.models = models;
        this.dataset = dataset;
        this.home = Path.of(home).toAbsolutePath().normalize();
        this.reports = Path.of(reports).toAbsolutePath().normalize();
    }

    private long elapsedMillis() {
        return TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - started);
    }

    @GetMapping
    public synchronized Status status() {
        return new Status(id, state, config == null ? 0 : config.steps(), datasetVersion, List.copyOf(losses), worker == null ? elapsed : elapsedMillis(), message, config);
    }

    @PostMapping
    @ResponseStatus(HttpStatus.ACCEPTED)
    public synchronized Status start(@ModelAttribute TrainingConfig settings,
                                     @RequestParam(required = false) Long version,
                                     @RequestParam(defaultValue = "Hungarian intent") String name) {
        name = name.strip();
        if (name.isBlank() || name.length() > 64 || name.chars().anyMatch(Character::isISOControl))
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        settings.validate();
        if (worker != null) throw new ResponseStatusException(HttpStatus.CONFLICT);
        var snapshot = dataset.load(null);
        if (version != null && version != snapshot.version()) throw new ResponseStatusException(HttpStatus.CONFLICT);
        String runId = UUID.randomUUID().toString();
        Path staging = null;
        try {
            var python = home.resolve(".venv/bin/python");
            if (!Files.isExecutable(python) || !Files.isRegularFile(home.resolve("intent.py"))) {
                throw new IOException("Missing research workspace or interpreter");
            }
            Files.createDirectories(reports);
            staging = Files.createTempDirectory(home, ".training-");
            var data = staging.resolve("dataset.json");
            var json = JsonMapper.builder().build();
            Files.writeString(data, json.writeValueAsString(snapshot));
            var builder = new ProcessBuilder(python.toString(), "-u", "intent.py", "train",
                    "--run-id", runId, "--config", json.writeValueAsString(settings), "--staging", staging.toString(), "--dataset", data.toString());
            var env = builder.environment();
            env.keySet().removeIf(k -> k.startsWith("DASHSCOPE_") || k.startsWith("SPRING_DATASOURCE_"));
            env.put("NANOCHAT_DTYPE", settings.precision());
            if (settings.device().equals("cpu")) env.put("CUDA_VISIBLE_DEVICES", "");
            builder.directory(home.toFile()).redirectError(ProcessBuilder.Redirect.appendTo(home.resolve("training.log").toFile()));
            worker = builder.start();
        } catch (IOException failure) {
            if (staging != null) cleanup(staging);
            log.warn("Cannot start training", failure);
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE);
        }
        datasetVersion = snapshot.version();
        modelName = name;
        config = settings;
        losses.clear();
        id = runId;
        exampleCount = snapshot.examples().size();
        state = "Starting";
        message = "";
        started = System.nanoTime();
        lastFlush = 0;
        pendingTokens = 0;
        Path runDirectory = staging;
        Thread.startVirtualThread(() -> monitor(worker, runDirectory));
        return status();
    }

    private void monitor(Process child, Path staging) {
        int exit = -1;
        try (var lines = child.inputReader()) {
            String line;
            while ((line = lines.readLine()) != null) {
                if (line.startsWith("step ")) recordStep(line);
                else if (line.startsWith("checkTokens ")) pendingTokens += Integer.parseInt(line.substring(12));
            }
            exit = child.waitFor();
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
        } catch (IOException | IllegalArgumentException failure) {
            log.warn("Cannot read training progress", failure);
        } finally {
            if (child.isAlive()) child.destroyForcibly();
            finish(exit, staging);
        }
    }

    private synchronized void recordStep(String line) {
        String[] parts = line.split(" ");
        if (parts.length != 6 || !parts[4].equals("tokens") || Integer.parseInt(parts[1]) != losses.size() || losses.size() >= config.steps())
            throw new IllegalArgumentException("Invalid training step");
        double loss = Double.parseDouble(parts[3]);
        if (!Double.isFinite(loss) || loss < 0) throw new IllegalArgumentException("Invalid training loss");
        int tokens = Integer.parseInt(parts[5]);
        if (tokens < 1 || tokens > exampleCount * config.context()) throw new IllegalArgumentException("Invalid batch size");
        pendingTokens += tokens;
        if (elapsedMillis() - lastFlush >= 500) flushTokens();
        losses.add(loss);
        if (state.equals("Stopping")) return;
        state = losses.size() == config.steps() ? "Evaluating" : "Training";
    }

    private void flushTokens() {
        if (pendingTokens == 0) return;
        usage.record("Nanochat · " + modelName + " · " + id.substring(0, 8), "Training", pendingTokens, 0, id);
        pendingTokens = 0;
        lastFlush = elapsedMillis();
    }

    private synchronized void finish(int exit, Path staging) {
        elapsed = elapsedMillis();
        ModelLibrary.Entry saved = null;
        TrainingReport report = null;
        try {
            if (state.equals("Stopping")) {
                state = "Cancelled";
                message = "Previous model and report kept.";
            } else if (exit == 0 && losses.size() == config.steps()) {
                Path file = staging.resolve("training.json");
                var json = JsonMapper.builder().build();
                var data = json.readTree(Files.readString(file)).asObject();
                data.put("elapsedMs", elapsed);
                report = json.treeToValue(data, TrainingReport.class);
                if (!id.equals(report.runId()) || !config.equals(report.config())
                        || !Long.valueOf(datasetVersion).equals(report.datasetVersion()) || !losses.equals(report.losses()))
                    throw new IOException("Report does not match the running experiment");
                Files.writeString(file, json.writeValueAsString(report));
                saved = models.save(staging, modelName, reports);
                state = "Completed";
                message = "Saved " + saved.name() + " v" + saved.version() + ". Activate it in Model Manager.";
            } else {
                state = "Failed";
                message = "Check training.log, device support and the research scripts. Previous model kept.";
            }
        } catch (IOException | RuntimeException failure) {
            log.error("Cannot publish training results", failure);
            state = "Failed";
            message = "Could not save training results. Check the application log.";
        } finally {
            try {
                flushTokens();
                if (saved != null) usage.linkCheckpoint(id, saved.version());
                if (saved != null) history.completed(modelName, saved.version(), report);
                else history.incomplete(id, state, modelName, datasetVersion, exampleCount, config, losses, elapsed);
            } catch (RuntimeException failure) {
                log.error("Could not record experiment {}", id, failure);
                message += " Experiment history could not be updated.";
            }
            cleanup(staging);
            worker = null;
        }
    }

    private void cleanup(Path staging) {
        try (var files = Files.list(staging)) {
            for (var file : files.toList()) Files.deleteIfExists(file);
            Files.deleteIfExists(staging);
        } catch (IOException failure) {
            log.warn("Cannot remove training workspace {}", staging, failure);
        }
    }

    @PostMapping("/cancel")
    public synchronized Status cancel(@RequestParam String id) {
        if (worker == null || !this.id.equals(id)) throw new ResponseStatusException(HttpStatus.CONFLICT);
        stop();
        return status();
    }

    @PreDestroy
    synchronized void stop() {
        if (worker == null) return;
        state = "Stopping";
        var child = worker;
        child.destroy();
        child.onExit().orTimeout(3, TimeUnit.SECONDS).exceptionally(timeout -> child.destroyForcibly());
    }
}
