package com.example.demo.service.ai.rag;

import com.example.demo.config.AIProperties;
import com.example.demo.dto.ProductDto;
import com.example.demo.service.ProductService;
import com.example.demo.service.ai.AIProductGuardService;
import com.example.demo.service.ai.ProductSearchService;
import com.example.demo.service.ai.RankingExperiment;
import com.example.demo.service.ai.RankingSettings;
import java.util.function.BiFunction;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import tools.jackson.databind.json.JsonMapper;

import java.util.*;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.*;

@EnabledIfSystemProperty(named = "rag.evaluate", matches = "true")
class CatalogEvaluationTest {
    private final JsonMapper json = new JsonMapper();

    @Test
    void evaluateMysqlCatalog() throws Exception {
        var db = new JdbcTemplate(new DriverManagerDataSource(System.getenv("SPRING_DATASOURCE_URL"),
                System.getenv("SPRING_DATASOURCE_USERNAME"), System.getenv("SPRING_DATASOURCE_PASSWORD")));
        var products = db.query("SELECT id,name,description,price,category,stock,image_url FROM demo_products ORDER BY id",
                (rs,i) -> new ProductDto(rs.getLong(1), rs.getString(2), rs.getString(3),
                        rs.getBigDecimal(4), rs.getString(5), rs.getInt(6), rs.getString(7)));
        var labels = new HashMap<String, String>();
        db.query("SELECT image_url, label FROM rag_evaluation_products", rs -> {
            labels.put(rs.getString(1), rs.getString(2));
        });
        assertThat(products).extracting(ProductDto::imageUrl).containsExactlyInAnyOrderElementsOf(labels.keySet());
        var byName = products.stream().collect(Collectors.toMap(p -> labels.get(p.imageUrl()), ProductDto::id));
        var catalog = mock(ProductService.class);
        when(catalog.getProducts()).thenReturn(products);
        var settings = new AIProperties();
        settings.setMaxProducts(2);
        var baseline = new RankingSettings(Double.parseDouble(System.getProperty("rag.keywordWeight", "0.60")),
                Double.parseDouble(System.getProperty("rag.semanticWeight", "0.40")),
                Integer.parseInt(System.getProperty("rag.rrfK", "10")));
        var search = new ProductSearchService(settings, baseline);
        var guard = new AIProductGuardService();
        var config = new RagProperties();
        config.setDirectory(java.nio.file.Path.of(System.getProperty("rag.directory", "models/e5")));
        config.setModel(System.getProperty("rag.model", config.getModel()));
        config.setDimensions(Integer.getInteger("rag.dimensions", config.getDimensions()));
        config.setMultilingual(Boolean.getBoolean("rag.multilingual"));
        config.setIndexing(Boolean.getBoolean("rag.index"));
        double threshold = Double.parseDouble(System.getProperty("rag.threshold", Double.toString(config.getThreshold())));
        config.setThreshold(-1);
        var dataset = System.getProperty("rag.dataset", "demo-v1");
        var split = System.getProperty("rag.split", dataset.equals("demo-v2") ? "test" : "development");
        if (dataset.equals("demo-v2")) assertThat(split).as("demo-v2 is held out").isEqualTo("test");
        var alternatives = new LinkedHashMap<RankingSettings, ProductSearchService>();
        if ("development".equals(split)) {
            for (int percent : List.of(60, 50, 40, 30)) {
                var weights = new RankingSettings(percent / 100.0, (100 - percent) / 100.0, baseline.rrfK());
                if (!weights.equals(baseline)) alternatives.put(weights, new ProductSearchService(settings, weights));
            }
        }
        var report = new ArrayList<EvaluationCase>();
        String revision;
        var latencies = new ArrayList<Long>();
        var ranks = new TreeMap<String, List<Double>>();
        var metrics = new TreeMap<String, List<Integer>>();
        try (var index = new ProductVectorIndex(config, catalog, db, org.mockito.Mockito.mock(com.example.demo.service.TokenUsage.class))) {
            index.reload();
            assertThat(index.scores("lamp", products)).hasSize(products.size()).isNotEmpty();
            assertThat(index.translationCount()).as("Localized vector coverage")
                    .isEqualTo(config.isMultilingual() ? products.size() * 3 : 0);
            revision = index.revision();
            var first = products.getFirst();
            var changed = new ProductDto(first.id(), first.name(), first.description() + " changed", first.price(),
                    first.category(), first.stock(), first.imageUrl());
            assertThat(index.scores("lamp", List.of(changed))).isEmpty();
            var repriced = new ProductDto(first.id(), first.name(), first.description(), java.math.BigDecimal.ONE,
                    first.category(), 0, first.imageUrl());
            assertThat(index.scores("lamp", List.of(repriced))).containsKey(first.id());
            db.query("""
                    SELECT * FROM rag_evaluation_cases WHERE dataset_version=?
                    AND partition_name=? ORDER BY case_id
                    """, rs -> {
                var query = rs.getString("question");
                var prior = Arrays.stream(json.readValue(rs.getString("previous_products"), String[].class))
                        .map(byName::get).toList();
                var expected = List.of(json.readValue(rs.getString("expected_products"), String[].class));
                assertThat(byName.keySet()).containsAll(expected);
                var scenario = rs.getString("scenario");
                long start = System.nanoTime();
                var scores = index.scores(query, products);
                latencies.add(System.nanoTime() - start);
                assertThat(scores).as("Vector coverage").hasSize(products.size());
                var all = products.stream().sorted(Comparator.<ProductDto>comparingDouble(
                        p -> scores.get(p.id())).reversed()).toList();
                var nearest = all.stream().limit(2).toList();
                double best = scores.get(nearest.getFirst().id());
                if (Boolean.getBoolean("rag.detail")) System.out.printf(Locale.ROOT, "%s %.4f %.4f%n",
                        rs.getString("case_id"), best, best - scores.get(nearest.getLast().id()));
                var stages = new ArrayList<ProductSearchService.Stages>();
                var hits = new HashMap<String, Boolean>();
                var keyword = search.find(query, products, prior);
                BiFunction<String, List<ProductDto>, Map<Long, Double>> semantic = (text,items) -> {
                    var allowed = new HashMap<Long, Double>();
                    for (var item : items) {
                        if (scores.get(item.id()) >= threshold) allowed.put(item.id(), scores.get(item.id()));
                    }
                    return allowed;
                };
                var hybrid = search.find(query, products, prior, semantic, stages::add);
                var group = scenario.equals("semantic") ? rs.getString("language_code") : scenario;
                for (var result : Map.of("keyword", keyword, "semantic", nearest, "hybrid", hybrid).entrySet()) {
                    var names = result.getValue().stream().map(p -> labels.get(p.imageUrl())).toList();
                    if (!guard.allowed(query)) names = List.of();
                    if (scenario.equals("semantic")) {
                        int rank = EvaluationCase.relevantRank(expected, names);
                        ranks.computeIfAbsent(result.getKey(), k -> new ArrayList<>()).add(rank == 0 ? 0.0 : 1.0 / rank);
                    }
                    boolean hit = EvaluationCase.passes(scenario, expected, names);
                    hits.put(result.getKey(), hit);
                    metrics.computeIfAbsent(group + "-" + result.getKey(), k -> new ArrayList<>()).add(hit ? 1 : 0);
                }
                var stage = stages.isEmpty() ? new ProductSearchService.Stages("Invalid input",
                        List.of(), List.of(), List.of()) : stages.getFirst();
                boolean permitted = guard.allowed(query);
                var selected = permitted ? hybrid : List.<ProductDto>of();
                var candidates = new ArrayList<EvaluationCase.Candidate>();
                var eligible = all.stream().filter(p -> stage.eligible().contains(p.id())).toList();
                for (var product : all) {
                    long id = product.id();
                    int rank = eligible.indexOf(product) + 1;
                    var score = scores.get(id);
                    candidates.add(new EvaluationCase.Candidate(labels.get(product.imageUrl()), score,
                            candidates.size() + 1, rank, stage.lexical().indexOf(id) + 1,
                            score >= threshold ? rank : 0, stage.ranked().indexOf(id) + 1, selected.indexOf(product) + 1));
                }
                var rankings = new ArrayList<EvaluationCase.RankingResult>();
                var names = selected.stream().map(p -> labels.get(p.imageUrl())).toList();
                rankings.add(new EvaluationCase.RankingResult(baseline, names));
                alternatives.forEach((weights, engine) -> {
                    var ranked = permitted ? engine.find(query, products, prior, semantic) : List.<ProductDto>of();
                    rankings.add(new EvaluationCase.RankingResult(weights,
                            ranked.stream().map(p -> labels.get(p.imageUrl())).toList()));
                });
                report.add(new EvaluationCase(rs.getString("case_id"), rs.getString("language_code"), scenario,
                        query, expected, names,
                        permitted ? stage.route() : "Guard", hits.get("keyword"), hits.get("semantic"),
                        hits.get("hybrid"), latencies.getLast() / 1e6, candidates, rankings));
            }, dataset, split);
        }
        assertThat(metrics).isNotEmpty();
        if (dataset.equals("demo-v2")) {
            assertThat(report).hasSize(150);
            for (var lang : List.of("en", "de", "hu")) {
                var rows = report.stream().filter(c -> lang.equals(c.language())).toList();
                assertThat(rows).hasSize(50);
                var negative = rows.stream().filter(c -> c.scenario().equals("negative")).toList();
                assertThat(negative).hasSize(20);
                System.out.println(lang + " rejected " + negative.stream().filter(EvaluationCase::hybridHit).count() + "/20");
            }
        }
        var trials = RankingExperiment.summarize(report);
        assertThat(trials).hasSize(1 + alternatives.size());
        trials.forEach(trial -> System.out.println("Ranking " + trial));
        if ("development".equals(split))
            System.out.println("Selected " + RankingExperiment.chooseDevelopment(trials).settings());
        if (Boolean.getBoolean("rag.save")) {
            var digest = HexFormat.of().formatHex(Vectors.digest().digest(json.writeValueAsBytes(products)));
            db.update("""
                    INSERT INTO rag_evaluation_runs
                    (dataset_version, partition_name, model_name, dimensions, revision, catalog_digest,
                     code_revision, threshold, cases) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)
                    """, dataset, split, config.getModel() + (config.isMultilingual() ? " [EN+DE+HU]" : ""), config.getDimensions(), revision, digest,
                    System.getProperty("rag.commit", "local"), threshold, json.writeValueAsString(report));
        }
        if (dataset.equals("demo-v1")) for (String scenario : List.of("price", "comparison", "followup")) {
            assertThat(metrics.get(scenario + "-hybrid")).as(scenario).containsOnly(1);
        }
        latencies.sort(null);
        System.out.println("Embedding and scoring p95 ms " + latencies.get((int)Math.ceil(latencies.size() * .95) - 1) / 1e6);
        ranks.forEach((name, values) -> System.out.println("MRR@2 " + name + " " +
                values.stream().mapToDouble(Double::doubleValue).average().orElseThrow()));
        metrics.forEach((name, hits) -> System.out.println(name + " " + Collections.frequency(hits, 1) + "/" + hits.size()));
    }
}
