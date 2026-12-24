package com.example.demo.service;

import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import tools.jackson.databind.json.JsonMapper;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.UUID;

@Component
@Slf4j
public class BenchmarkUsage {
    private record Event(String recorded, String model, Integer input, Integer output) {}
    private final Path reports;
    private final TokenUsage usage;
    private final JsonMapper json = JsonMapper.builder().build();

    public BenchmarkUsage(@Value("${app.research.directory:../ai-research/results}") String reports, TokenUsage usage) {
        this.reports = Path.of(reports);
        this.usage = usage;
    }

    // compare.py runs outside Spring. Consume its atomic, metadata-only events once.
    @Scheduled(fixedDelay = 1000)
    public void collect() {
        if (!Files.isDirectory(reports)) return;
        try (var files = Files.newDirectoryStream(reports, "usage-*.json")) {
            for (var file : files) {
                String name = file.getFileName().toString();
                if (!name.matches("usage-[0-9a-f-]{36}\\.json") || Files.isSymbolicLink(file)) continue;
                try {
                    String id = UUID.fromString(name.substring(6, 42)).toString();
                    if (Files.size(file) > 4096) continue;
                    var event = json.readValue(Files.readString(file), Event.class);
                    if (event.model() == null || event.model().isBlank() || event.model().length() > 240) continue;
                    usage.insert(id, Instant.parse(event.recorded()).getEpochSecond(), "Ollama · " + event.model(),
                            "Benchmark", event.input(), event.output(), null);
                    Files.deleteIfExists(file);
                } catch (IOException | RuntimeException failure) {
                    log.warn("Unable to import benchmark event {}", name);
                }
            }
        } catch (IOException failure) {
            log.warn("Cannot read benchmark events from {}", reports);
        }
    }
}
