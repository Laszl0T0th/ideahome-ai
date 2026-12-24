package com.example.demo.service.ai.rag;

import com.example.demo.dto.ProductDto;
import com.example.demo.service.ProductService;
import com.example.demo.service.TokenUsage;
import jakarta.annotation.PreDestroy;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import java.util.*;
import java.util.concurrent.*;

import static java.nio.charset.StandardCharsets.UTF_8;

@Slf4j
@Service
@RequiredArgsConstructor
public class ProductVectorIndex implements AutoCloseable {
    private final RagProperties config;
    private final ProductService catalog;
    private final JdbcTemplate jdbc;
    private final TokenUsage usage;
    private final ScheduledExecutorService refresh = Executors.newSingleThreadScheduledExecutor();
    private final ExecutorService inference = new ThreadPoolExecutor(1, 1, 0, TimeUnit.SECONDS,
            new ArrayBlockingQueue<>(2), Thread.ofPlatform().name("rag-query").factory());
    private LocalModel model;
    private volatile long retryAfter;
    private volatile boolean coolingDown;
    private record Entry(byte[] hash, float[] vector) {}
    private record Snapshot(Map<Long, Entry> originals, Map<Long, List<float[]>> translations) {}
    private volatile Snapshot snapshot = new Snapshot(Map.of(), Map.of());

    @EventListener(ApplicationReadyEvent.class)
    void start() {
        if (!config.isEnabled()) return;
        if (!Double.isFinite(config.getThreshold()) || Math.abs(config.getThreshold()) > 1) {
            log.warn("Invalid similarity threshold, using keyword retrieval");
            return;
        }
        // ONNX has its own JVM shutdown hook. Finish the initial native session
        // creation before a short-lived Spring context can begin shutting down.
        boolean ready = initializeModel();
        refresh.scheduleWithFixedDelay(this::reload, ready ? 0 : 60, 60, TimeUnit.SECONDS);
    }

    private String document(ProductDto p) {
        return config.getPassagePrefix() + p.name() + ". Category: " +
                Objects.toString(p.category(), "") + ". " + Objects.toString(p.description(), "");
    }

    private byte[] hash(ProductDto p) {
        return Vectors.digest().digest(document(p).getBytes(UTF_8));
    }

    private boolean initializeModel() {
        try {
            if (model == null) {
                // Avoid starting a native session while the vector schema is unavailable.
                jdbc.execute("SELECT product_id, content_hash, embedding FROM product_embeddings WHERE 1=0");
                model = new LocalModel(config, count ->
                        usage.record("E5 · " + config.getModel(), "Embedding", count, 0));
            }
            return true;
        } catch (Exception | LinkageError failure) {
            log.warn("Vector model unavailable ({})", failure.getClass().getSimpleName());
            return false;
        }
    }

    void reload() {
        if (!initializeModel()) return;
        try {
            var originals = read(model.revision);
            if (config.isIndexing()) {
                for (var product : catalog.getProducts()) {
                    if (Thread.currentThread().isInterrupted()) return;
                    originals.put(product.id(), resolve(originals, product.id(), model.revision, document(product)));
                }
            }
            var translations = new HashMap<Long, List<float[]>>();
            if (config.isMultilingual()) {
                try {
                    var documents = LocalizedDocuments.load(jdbc, config.getPassagePrefix());
                    for (var language : LocalizedDocuments.LANGUAGES) {
                        var revision = LocalizedDocuments.revision(model.revision, language);
                        var saved = read(revision);
                        for (var item : documents.getOrDefault(language, Map.of()).entrySet()) {
                            if (Thread.currentThread().isInterrupted()) return;
                            var localized = resolve(saved, item.getKey(), revision, item.getValue());
                            if (localized != null) translations.computeIfAbsent(item.getKey(),
                                    key -> new ArrayList<>()).add(localized.vector());
                        }
                    }
                } catch (RuntimeException | LinkageError failure) {
                    translations.clear();
                    log.warn("Using original catalog only ({})", failure.getClass().getSimpleName());
                }
            }
            snapshot = new Snapshot(Map.copyOf(originals), Map.copyOf(translations));
        } catch (Exception | LinkageError failure) {
            log.warn("Vector refresh unavailable ({})", failure.getClass().getSimpleName());
        }
    }

    private Map<Long, Entry> read(String revision) {
        var entries = new HashMap<Long, Entry>();
        jdbc.query("""
                SELECT product_id, content_hash, embedding FROM product_embeddings
                WHERE model_name=? AND revision=? AND dimensions=?
                """, rs -> {
            try {
                entries.put(rs.getLong(1), new Entry(rs.getBytes(2),
                        Vectors.decode(rs.getBytes(3), model.dimensions())));
            } catch (IllegalArgumentException invalid) {
                log.warn("Skipping invalid product vector {}", rs.getLong(1));
            }
        }, config.getModel(), revision, model.dimensions());
        return entries;
    }

    private Entry resolve(Map<Long, Entry> saved, long id, String revision, String text) {
        var existing = saved.get(id);
        byte[] hash = Vectors.digest().digest(text.getBytes(UTF_8));
        if (existing != null && Arrays.equals(existing.hash(), hash)) return existing;
        if (!config.isIndexing()) return null;
        var vector = model.embed(text);
        jdbc.update("""
                INSERT INTO product_embeddings
                 (product_id, model_name, revision, dimensions, content_hash, embedding)
                VALUES (?, ?, ?, ?, ?, ?) AS incoming
                ON DUPLICATE KEY UPDATE content_hash=incoming.content_hash, embedding=incoming.embedding
                """, id, config.getModel(), revision, model.dimensions(), hash, Vectors.encode(vector));
        return new Entry(hash, vector);
    }

    int translationCount() {
        return snapshot.translations().values().stream().mapToInt(List::size).sum();
    }

    String revision() {
        return config.isMultilingual() ? LocalizedDocuments.revision(model.revision, "max") : model.revision;
    }

    public Map<Long, Double> scores(String query, List<ProductDto> products) {
        var current = snapshot;
        if (current.originals().isEmpty() || products.isEmpty()) return Map.of();
        if (coolingDown && System.nanoTime() - retryAfter < 0) return Map.of();
        Future<float[]> task;
        try {
            task = inference.submit(() -> model.embed(config.getQueryPrefix() + query));
        } catch (RejectedExecutionException busy) {
            return Map.of();
        }
        try {
            var vector = task.get(3, TimeUnit.SECONDS);
            coolingDown = false;
            var results = new HashMap<Long, Double>();
            for (var product : products) {
                var entry = current.originals().get(product.id());
                if (entry == null || !Arrays.equals(entry.hash(), hash(product))) continue;
                double score = bestScore(vector, entry.vector(), current.translations().getOrDefault(product.id(), List.of()));
                if (score >= config.getThreshold()) results.put(product.id(), score);
            }
            return results;
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
        } catch (ExecutionException | TimeoutException failure) {
            retryAfter = System.nanoTime() + TimeUnit.SECONDS.toNanos(30);
            coolingDown = true;
            log.warn("Using keyword retrieval ({})", failure.getClass().getSimpleName());
        }
        task.cancel(true);
        return Map.of();
    }

    static double bestScore(float[] query, float[] original, List<float[]> translations) {
        double score = Vectors.dot(query, original);
        for (var translation : translations) score = Math.max(score, Vectors.dot(query, translation));
        return score;
    }

    @PreDestroy
    public void close() throws Exception {
        refresh.shutdownNow();
        inference.shutdownNow();
        if (refresh.awaitTermination(5, TimeUnit.SECONDS)
                && inference.awaitTermination(5, TimeUnit.SECONDS) && model != null) model.close();
    }
}
