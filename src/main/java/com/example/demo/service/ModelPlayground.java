package com.example.demo.service;

import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.json.JsonMapper;

import java.io.IOException;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;

@Service
@Slf4j
public class ModelPlayground {
    public record Query(String question, List<Integer> versions) {}
    public record Result(int version, String prediction, Map<String, Double> scores,
                         int used, int unknown, int truncated) {}

    private final Path home;
    private final ModelLibrary models;
    private final Semaphore worker = new Semaphore(1);
    private final JsonMapper json = JsonMapper.builder().build();

    public ModelPlayground(@Value("${app.research.home:../ai-research}") String home, ModelLibrary models) {
        this.home = Path.of(home).toAbsolutePath().normalize();
        this.models = models;
    }

    public Result[] compare(Query query) {
        var versions = query.versions();
        String text = query.question();
        if (text == null || text.length() > 512 || text.codePoints().noneMatch(Character::isLetterOrDigit)
                || versions == null || versions.isEmpty() || versions.size() > 2
                || versions.stream().anyMatch(v -> v == null || v < 1)
                || new HashSet<>(versions).size() != versions.size()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        }
        if (!worker.tryAcquire()) throw new ResponseStatusException(HttpStatus.TOO_MANY_REQUESTS);
        try {
            models.verifyVersions(versions);
            return run(query);
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE);
        } catch (IOException | JacksonException failure) {
            log.warn("Could not run local classifier comparison", failure);
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE);
        } finally {
            worker.release();
        }
    }

    private Result[] run(Query query) throws IOException, InterruptedException {
        var builder = new ProcessBuilder(home.resolve(".venv/bin/python").toString(), "intent.py", "playground")
                .directory(home.toFile()).redirectError(ProcessBuilder.Redirect.DISCARD);
        var env = builder.environment();
        env.keySet().removeIf(k -> k.startsWith("DASHSCOPE_") || k.startsWith("SPRING_DATASOURCE_"));
        env.put("CUDA_VISIBLE_DEVICES", "");
        Process child = builder.start();
        try (var output = child.getInputStream()) {
            try (var input = child.getOutputStream()) {
                input.write(json.writeValueAsBytes(query));
            }
            // The worker only emits one small JSON array of up to two results.
            if (!child.waitFor(30, TimeUnit.SECONDS))
                throw new ResponseStatusException(HttpStatus.GATEWAY_TIMEOUT);
            if (child.exitValue() != 0) throw new IOException("Playground worker exited with " + child.exitValue());
            Result[] results = json.readValue(output.readNBytes(4096), Result[].class);
            if (results.length != query.versions().size()) throw new IOException("Incomplete comparison");
            for (int i = 0; i < results.length; i++) {
                if (results[i].version() != query.versions().get(i)) throw new IOException("Unexpected model version");
            }
            return results;
        } finally {
            if (child.isAlive()) child.destroyForcibly();
        }
    }
}
