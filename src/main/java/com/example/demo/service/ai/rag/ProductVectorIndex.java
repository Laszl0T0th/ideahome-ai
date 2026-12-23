package com.example.demo.service.ai.rag;

import com.example.demo.dto.ProductDto;
import com.example.demo.service.ProductService;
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
    private final ScheduledExecutorService refresh = Executors.newSingleThreadScheduledExecutor();
    private final ExecutorService inference = new ThreadPoolExecutor(1, 1, 0, TimeUnit.SECONDS,
            new ArrayBlockingQueue<>(2), Thread.ofPlatform().name("rag-query").factory());
    private LocalModel model;
    private volatile long retryAfter;
    private volatile boolean coolingDown;
    private record Entry(byte[] hash, float[] vector) {}
    private volatile Map<Long, Entry> snapshot = Map.of();

    @EventListener(ApplicationReadyEvent.class)
    void start() {
        if (!config.isEnabled()) return;
        if (!Double.isFinite(config.getThreshold()) || Math.abs(config.getThreshold()) > 1) {
            log.warn("Invalid similarity threshold, using keyword retrieval");
            return;
        }
        refresh.scheduleWithFixedDelay(this::reload, 0, 60, TimeUnit.SECONDS);
    }

    private String document(ProductDto p) {
        return config.getPassagePrefix() + p.name() + ". Category: " +
                Objects.toString(p.category(), "") + ". " + Objects.toString(p.description(), "");
    }

    private byte[] hash(ProductDto p) {
        return Vectors.digest().digest(document(p).getBytes(UTF_8));
    }

    void reload() {
        try {
            if (model == null) {
                // Avoid starting a native session while the vector schema is unavailable.
                jdbc.execute("SELECT product_id, content_hash, embedding FROM product_embeddings WHERE 1=0");
                model = new LocalModel(config);
            }
            Map<Long, Entry> entries = new HashMap<>();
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
            }, config.getModel(), model.revision, model.dimensions());
            if (config.isIndexing()) {
                for (var product : catalog.getProducts()) {
                    if (Thread.currentThread().isInterrupted()) return;
                    var existing = entries.get(product.id());
                    byte[] hash = hash(product);
                    if (existing != null && Arrays.equals(existing.hash(), hash)) continue;
                    var vector = model.embed(document(product));
                    jdbc.update("""
                            INSERT INTO product_embeddings
                             (product_id, model_name, revision, dimensions, content_hash, embedding)
                            VALUES (?, ?, ?, ?, ?, ?) AS incoming
                            ON DUPLICATE KEY UPDATE content_hash=incoming.content_hash, embedding=incoming.embedding
                            """, product.id(), config.getModel(), model.revision, model.dimensions(),
                            hash, Vectors.encode(vector));
                    entries.put(product.id(), new Entry(hash, vector));
                }
            }
            snapshot = Map.copyOf(entries);
        } catch (Exception | LinkageError failure) {
            log.warn("Vector refresh unavailable ({})", failure.getClass().getSimpleName());
        }
    }

    String revision() { return model.revision; }

    public Map<Long, Double> scores(String query, List<ProductDto> products) {
        var current = snapshot;
        if (current.isEmpty() || products.isEmpty()) return Map.of();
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
                var entry = current.get(product.id());
                if (entry == null || !Arrays.equals(entry.hash(), hash(product))) continue;
                double score = Vectors.dot(vector, entry.vector());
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

    @PreDestroy
    public void close() throws Exception {
        refresh.shutdownNow();
        inference.shutdownNow();
        if (refresh.awaitTermination(5, TimeUnit.SECONDS)
                && inference.awaitTermination(5, TimeUnit.SECONDS) && model != null) model.close();
    }
}
