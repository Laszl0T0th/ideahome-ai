package com.example.demo.service;

import jakarta.annotation.PostConstruct;
import org.springframework.core.io.ClassPathResource;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.init.ResourceDatabasePopulator;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.regex.Pattern;

@Service
public class TrainingDataset {
    public record Example(String question, String label) {}
    public record Snapshot(long version, List<Example> examples) {}

    private static final Set<String> LABELS = Set.of("price", "stock", "other");
    private static final Pattern WORD = Pattern.compile("[\\p{L}\\p{N}_]+");
    private final JdbcTemplate jdbc;

    public TrainingDataset(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @PostConstruct
    public void initialize() {
        execute("dataset.sql");
        if (latest() == 0) execute("seed.sql");
    }

    private void execute(String name) {
        var script = new ResourceDatabasePopulator(new ClassPathResource("research/" + name));
        script.setSqlScriptEncoding(StandardCharsets.UTF_8.name());
        script.execute(Objects.requireNonNull(jdbc.getDataSource()));
    }

    private long latest() {
        return jdbc.queryForObject("SELECT COALESCE(MAX(dataset_version), 0) FROM training_examples", Long.class);
    }

    public Snapshot load(Long version) {
        long selected = version == null ? latest() : version;
        var rows = jdbc.query("""
                SELECT question, label FROM training_examples
                WHERE dataset_version = ? ORDER BY example_no
                """, (rs, n) -> new Example(rs.getString(1), rs.getString(2)), selected);
        if (rows.isEmpty()) throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        return new Snapshot(selected, rows);
    }

    @Transactional
    public Snapshot save(Snapshot draft) {
        if (draft.version() != latest()) throw new ResponseStatusException(HttpStatus.CONFLICT);
        var rows = draft.examples();
        if (rows == null || rows.size() < 3 || rows.size() > 512) throw invalid();
        var questions = new HashSet<String>();
        var labels = new HashSet<String>();
        var values = new ArrayList<Object[]>();
        long next = draft.version() + 1;
        for (var row : rows) {
            if (row == null || row.question() == null || row.label() == null || !LABELS.contains(row.label()))
                throw invalid();
            String question = row.question().strip();
            long words = WORD.matcher(question).results().count();
            if (question.length() > 512 || words < 1 || words > 15 || question.lines().count() != 1
                    || !questions.add(question.toLowerCase(Locale.ROOT))) throw invalid();
            labels.add(row.label());
            values.add(new Object[]{next, values.size() + 1, question, row.label()});
        }
        if (!labels.equals(LABELS)) throw invalid();
        try {
            jdbc.batchUpdate("INSERT INTO training_examples (dataset_version, example_no, question, label) VALUES (?,?,?,?)", values);
        } catch (DuplicateKeyException concurrentSave) {
            throw new ResponseStatusException(HttpStatus.CONFLICT);
        }
        return load(next);
    }

    private static ResponseStatusException invalid() {
        return new ResponseStatusException(HttpStatus.BAD_REQUEST);
    }
}
