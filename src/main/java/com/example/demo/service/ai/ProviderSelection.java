package com.example.demo.service.ai;

import com.example.demo.config.AIProperties;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import jakarta.annotation.PostConstruct;
import lombok.extern.slf4j.Slf4j;
import org.springframework.web.client.RestClientException;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import static java.nio.file.StandardCopyOption.*;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.function.Function;
import java.util.List;
import java.util.UUID;

/** The Spring profile selects the initial adapter. Each change starts a new conversation scope. */
@Service
@Slf4j
public final class ProviderSelection {
    public record Option(String id, String label, AIProvider provider) {}
    public record Active(Option option, String scope) {
        public AIProvider provider() { return option.provider(); }
    }

    private final List<Option> options;
    private volatile Active active;
    private final LocalModelServers servers;
    private final Map<String, Integer> inFlight = new HashMap<>();

    public ProviderSelection(AIProvider initial, AIProperties settings, QwenConfiguration qwen,
                             LocalModelServers servers,
                             @Value("${app.ollama.model:qwen2.5:3b}") String model,
                             @Value("${app.ollama.port:11434}") int port) {
        this.servers = servers;
        var ollama = initial instanceof OllamaAIProvider o ? o : new OllamaAIProvider(model, port);
        var nanochat = initial instanceof NanochatAIProvider n ? n : new NanochatAIProvider();
        var local = initial instanceof LocalAIProvider l ? l : new LocalAIProvider();
        var cloud = initial instanceof AlibabaCloudService a ? a : qwen.alibabaCloudService(settings);
        options = List.of(new Option("ollama", "Ollama", ollama),
                new Option("nanochat", "Nanochat · Hungarian intent", nanochat),
                new Option("local-ai", "Offline test", local),
                new Option("cloud", "Alibaba Cloud", cloud));
        var start = options.stream().filter(o -> o.provider() == initial).findFirst()
                .orElse(new Option("custom", "Custom", initial));
        active = new Active(start, start.id());
    }

    public Active current() { return active; }
    public List<Option> options() { return options; }

    @PostConstruct
    void startInitialProvider() {
        try {
            if (active.provider().configured() && !active.option().id().equals("custom") && !select(active.option().id())) {
                log.warn("Initial provider unavailable. Retry from AI Research.");
            }
        } catch (RestClientException | IllegalStateException failure) {
            log.warn("Initial provider unavailable. Retry from AI Research.", failure);
        }
    }

    public String serverStatus(Active selected) {
        return servers.status(selected.option().id());
    }

    public synchronized boolean select(String id) {
        var next = options.stream().filter(o -> o.id().equals(id)).findFirst().orElse(null);
        if (next == null || !next.provider().configured()) return false;
        boolean started = servers.start(id);
        boolean ready = false;
        try {
            if (next.provider() instanceof OllamaAIProvider ollama
                    && !ollama.installedModels().contains(ollama.model())) return false;
            if (next.provider() instanceof NanochatAIProvider nanochat)
                nanochat.getCompletion("Mi a lámpa ára?", List.of(), List.of());
            ready = true;
        } finally {
            if (!ready && started) servers.stop(id);
        }
        if (next != active.option()) {
            String previous = active.option().id();
            active = new Active(next, UUID.randomUUID().toString());
            if (!inFlight.containsKey(previous)) servers.stop(previous);
        }
        return true;
    }

    // Hold the same lock used for chat dispatch until the new classifier passes its probe.
    public synchronized void installNanochat(Path source, Path checkpoint) throws IOException {
        String id = "nanochat";
        if (inFlight.containsKey(id) || servers.externalNanochat())
            throw new ResponseStatusException(HttpStatus.CONFLICT);
        boolean restart = active.option().id().equals(id);
        Path pending = Files.createTempFile(checkpoint.getParent(), ".activate-", ".pt");
        Path backup = pending.resolveSibling(pending.getFileName() + ".backup");
        try {
            Files.copy(source, pending, REPLACE_EXISTING);
            if (Files.exists(checkpoint)) Files.copy(checkpoint, backup);
            Files.move(pending, checkpoint, ATOMIC_MOVE, REPLACE_EXISTING);
            if (!restart) return;
            servers.stop(id);
            try {
                if (!select(id)) throw new IllegalStateException("Nanochat unavailable");
                active = new Active(active.option(), UUID.randomUUID().toString());
            } catch (RuntimeException failure) {
                if (Files.exists(backup)) {
                    Files.move(backup, checkpoint, ATOMIC_MOVE, REPLACE_EXISTING);
                    try {
                        select(id);
                    } catch (RuntimeException recovery) {
                        failure.addSuppressed(recovery);
                    }
                } else {
                    Files.deleteIfExists(checkpoint);
                }
                log.error("Nanochat activation failed", failure);
                throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE);
            }
        } finally {
            Files.deleteIfExists(pending);
            Files.deleteIfExists(backup);
        }
    }

    // Register the request before dispatch to the async chat executor.
    public synchronized <T> CompletableFuture<T> submit(Function<Active, CompletableFuture<T>> request) {
        String id = active.option().id();
        inFlight.merge(id, 1, Integer::sum);
        try {
            var future = request.apply(active);
            future.whenComplete((value, failure) -> release(id));
            return future;
        } catch (RuntimeException failure) {
            release(id);
            throw failure;
        }
    }

    private synchronized void release(String id) {
        if (inFlight.merge(id, -1, Integer::sum) == 0) {
            inFlight.remove(id);
            if (!active.option().id().equals(id)) servers.stop(id);
        }
    }
}
