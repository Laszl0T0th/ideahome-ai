package com.example.demo.service;

import com.example.demo.service.ai.ProviderSelection;
import jakarta.annotation.PostConstruct;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;
import tools.jackson.databind.json.JsonMapper;

import java.io.IOException;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.DigestInputStream;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.*;

import static java.nio.file.StandardCopyOption.*;

@Service
@Slf4j
public class ModelLibrary {
    public record Entry(int version, String name, String created, long bytes, String digest,
                        Long datasetVersion, TrainingConfig config, Double loss, Integer correct, Integer checks) {}
    public record Catalog(int active, List<Entry> versions) {}

    private final JsonMapper json = JsonMapper.builder().build();
    private final Path home;
    private final Path root;
    private final Path active;
    private final ProviderSelection providers;

    public ModelLibrary(@Value("${app.research.home:../ai-research}") String home, ProviderSelection providers) {
        this.home = Path.of(home).toAbsolutePath().normalize();
        this.root = this.home.resolve("model-versions");
        this.active = this.home.resolve("intent.pt");
        this.providers = providers;
    }

    private String digest(Path path) throws IOException {
        try {
            var hash = MessageDigest.getInstance("SHA-256");
            try (var stream = new DigestInputStream(Files.newInputStream(path), hash)) {
                stream.transferTo(OutputStream.nullOutputStream());
            }
            return HexFormat.of().formatHex(hash.digest());
        } catch (NoSuchAlgorithmException impossible) {
            throw new IllegalStateException(impossible);
        }
    }

    @PostConstruct
    void initialize() {
        try {
            preserve(home.resolve("intent.previous.pt"), "Previous checkpoint");
            preserve(active, "Original checkpoint");
        } catch (IOException | RuntimeException failure) {
            log.warn("Could not archive existing Nanochat checkpoints", failure);
        }
    }

    private void preserve(Path file, String name) throws IOException {
        if (!Files.isRegularFile(file)) return;
        String hash = digest(file);
        for (var entry : entries()) {
            if (!entry.digest().equals(hash)) continue;
            Path archived = root.resolve("v" + entry.version()).resolve("intent.pt");
            if (Files.isRegularFile(archived) && digest(archived).equals(hash)) return;
        }
        archive(file, name, null);
    }

    private List<Entry> entries() throws IOException {
        if (Files.notExists(root)) return List.of();
        var found = new ArrayList<Entry>();
        try (var dirs = Files.list(root)) {
            for (Path dir : dirs.filter(p -> p.getFileName().toString().matches("v[1-9][0-9]*")).toList()) {
                var entry = json.readValue(Files.readString(dir.resolve("metadata.json")), Entry.class);
                if (!dir.equals(root.resolve("v" + entry.version()))) throw new IOException("Invalid version");
                found.add(entry);
            }
        }
        found.sort(Comparator.comparingInt(Entry::version).reversed());
        return found;
    }

    public synchronized Catalog catalog() throws IOException {
        var versions = entries();
        String hash = Files.isRegularFile(active) ? digest(active) : "";
        int selected = versions.stream().filter(v -> v.digest().equals(hash))
                .mapToInt(Entry::version).findFirst().orElse(0);
        return new Catalog(selected, versions);
    }

    public synchronized Entry save(Path staging, String name, Path reports) throws IOException {
        Path report = staging.resolve("training.json");
        var data = json.readValue(Files.readString(report), TrainingReport.class);
        if (data.config() == null || data.losses().size() != data.config().steps())
            throw new IOException("Incomplete training report");
        Path pending = Files.createTempFile(reports, ".report-", ".json");
        try {
            Files.copy(report, pending, REPLACE_EXISTING);
            Entry entry = archive(staging.resolve("intent.pt"), name, data);
            try {
                Files.move(pending, reports.resolve("training.json"), ATOMIC_MOVE, REPLACE_EXISTING);
            } catch (IOException failure) {
                removeIncomplete(root.resolve("v" + entry.version()));
                throw failure;
            }
            return entry;
        } finally {
            Files.deleteIfExists(pending);
        }
    }

    private Entry archive(Path source, String name, TrainingReport report) throws IOException {
        Files.createDirectories(root);
        var existing = entries();
        int version = existing.isEmpty() ? 1 : existing.getFirst().version() + 1;
        Path pending = Files.createTempDirectory(root, ".pending-");
        try {
            Path model = Files.copy(source, pending.resolve("intent.pt"));
            var entry = new Entry(version, name, Files.getLastModifiedTime(source).toInstant().toString(),
                    Files.size(model), digest(model), report == null ? null : report.datasetVersion(),
                    report == null ? null : report.config(), report == null ? null : report.losses().getLast(),
                    report == null ? null : report.correct(), report == null ? null : report.checks());
            if (report != null) Files.copy(source.resolveSibling("training.json"), pending.resolve("training.json"));
            Files.writeString(pending.resolve("metadata.json"), json.writeValueAsString(entry));
            Files.move(pending, root.resolve("v" + version), ATOMIC_MOVE);
            return entry;
        } finally {
            if (Files.exists(pending)) removeIncomplete(pending);
        }
    }

    private void removeIncomplete(Path dir) throws IOException {
        for (String file : List.of("intent.pt", "metadata.json", "training.json"))
            Files.deleteIfExists(dir.resolve(file));
        Files.deleteIfExists(dir);
    }

    public synchronized Catalog activate(int version, int expected) throws IOException {
        var before = catalog();
        if (before.active() != expected) throw new ResponseStatusException(HttpStatus.CONFLICT);
        Path source = verifiedCheckpoint(before.versions(), version);
        preserve(active, "Imported checkpoint");
        providers.installNanochat(source, active);
        return catalog();
    }

    synchronized void verifyVersions(List<Integer> versions) throws IOException {
        var available = entries();
        for (int version : versions) verifiedCheckpoint(available, version);
    }

    private Path verifiedCheckpoint(List<Entry> available, int version) throws IOException {
        var entry = available.stream().filter(v -> v.version() == version).findFirst()
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
        Path source = root.resolve("v" + version).resolve("intent.pt");
        if (!Files.isRegularFile(source) || !digest(source).equals(entry.digest()))
            throw new ResponseStatusException(HttpStatus.UNPROCESSABLE_CONTENT);
        return source;
    }
}
