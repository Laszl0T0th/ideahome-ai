package com.example.demo.service.ai;

import jakarta.annotation.PreDestroy;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.nio.file.Path;
import java.time.Duration;
import org.springframework.web.client.RestClientException;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;

@Component
@Slf4j
final class LocalModelServers {
    private final Path home;
    private final int ollamaPort;
    private final Map<String, Process> owned = new HashMap<>();

    LocalModelServers(@Value("${app.research.home:../ai-research}") String home,
                      @Value("${app.ollama.port:11434}") int ollamaPort) {
        this.home = Path.of(home).toAbsolutePath().normalize();
        this.ollamaPort = ollamaPort;
    }

    private int port(String id) {
        return switch (id) {
            case "ollama" -> ollamaPort;
            case "nanochat" -> 11435;
            default -> 0;
        };
    }

    private boolean listening(int port) {
        try (var socket = new Socket()) {
            socket.connect(new InetSocketAddress("127.0.0.1", port), 250);
            return true;
        } catch (IOException unavailable) {
            return false;
        }
    }

    synchronized boolean externalNanochat() {
        var process = owned.get("nanochat");
        return (process == null || !process.isAlive()) && listening(port("nanochat"));
    }

    synchronized String status(String id) {
        int port = port(id);
        if (port == 0) return "No local server required";
        Process child = owned.get(id);
        if (!listening(port)) return "Server offline · apply provider to retry";
        return child != null && child.isAlive() ? "Running · managed by Java"
                : "External server · Java will leave it running";
    }

    // Return true only for a new child, so a failed probe can roll back just this launch.
    synchronized boolean start(String id) {
        int port = port(id);
        if (port == 0 || listening(port)) return false;
        Process existing = owned.get(id);
        if (existing != null && existing.isAlive()) {
            throw new IllegalStateException("Server is still starting or stopping");
        }
        boolean ollama = id.equals("ollama");
        var builder = ollama
                ? new ProcessBuilder(home.resolve("ollama/bin/ollama").toString(), "serve")
                : new ProcessBuilder(home.resolve(".venv/bin/python").toString(), "-u", "intent.py", "serve");
        var env = builder.environment();
        env.keySet().removeIf(k -> k.startsWith("DASHSCOPE_") || k.startsWith("SPRING_DATASOURCE_"));
        if (ollama) {
            env.put("OLLAMA_HOST", "127.0.0.1:" + port);
            env.put("OLLAMA_NO_CLOUD", "1");
        } else {
            env.put("CUDA_VISIBLE_DEVICES", "");
        }
        var file = home.resolve(ollama ? "ollama.log" : "serve.log");
        builder.directory(home.toFile()).redirectErrorStream(true)
                .redirectOutput(ProcessBuilder.Redirect.appendTo(file.toFile()));
        var probe = ollama ? LocalModelClient.create(port, Duration.ofSeconds(2)) : null;
        try {
            var child = builder.start();
            owned.put(id, child);
            child.getOutputStream().close();
            long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(25);
            while (System.nanoTime() < deadline && !child.waitFor(150, TimeUnit.MILLISECONDS)) {
                if (listening(port)) {
                    // Ollama binds its socket before GPU discovery finishes.
                    if (ollama) {
                        try {
                            probe.get().uri("/api/version").retrieve().toBodilessEntity();
                        } catch (RestClientException warmingUp) {
                            continue;
                        }
                    }
                    log.info("Started {} on loopback port {}", id, port);
                    return true;
                }
            }
            stop(id);
            throw new IllegalStateException("Server failed to start. Check " + file);
        } catch (IOException | InterruptedException failure) {
            stop(id);
            if (failure instanceof InterruptedException) Thread.currentThread().interrupt();
            throw new IllegalStateException("Cannot start " + id + " from " + home, failure);
        }
    }

    synchronized void stop(String id) {
        Process child = owned.remove(id);
        if (child == null || !child.isAlive()) return;
        // Ollama also starts a separate GPU runner. Never kill a process by port or name.
        var descendants = child.descendants().toList();
        child.destroy();
        try {
            if (!child.waitFor(4, TimeUnit.SECONDS)) {
                child.destroyForcibly();
                child.waitFor(2, TimeUnit.SECONDS);
            }
        } catch (InterruptedException interrupted) {
            child.destroyForcibly();
            Thread.currentThread().interrupt();
        } finally {
            descendants.stream().filter(ProcessHandle::isAlive).forEach(ProcessHandle::destroyForcibly);
        }
        log.info("Stopped managed {} server", id);
    }

    @PreDestroy
    synchronized void close() {
        List.copyOf(owned.keySet()).forEach(this::stop);
    }
}
