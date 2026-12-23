package com.example.demo.controllers;

import com.example.demo.service.ai.rag.EvaluationCase;
import com.example.demo.service.ai.RetrievalCalibration;
import com.example.demo.service.ai.RankingExperiment;
import com.example.demo.service.ai.RetrievalCalibration.Policy;
import lombok.RequiredArgsConstructor;
import org.springframework.dao.DataAccessException;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.json.JsonMapper;

import java.util.*;

@Controller
@RequiredArgsConstructor
public class RagDashboardController {
    private final JdbcTemplate jdbc;
    private static final JsonMapper JSON = JsonMapper.builder().build();

    public record Run(long id, String date, String dataset, String split, String model, int dimensions,
                      String revision, String catalog, String code, double threshold) {}

    public record Language(String name, int total, long keyword, long raw, long hybrid, int negatives, long rejected) {}

    public record Comparison(Run run, String weights, RetrievalCalibration.Metrics metrics, long wins, long losses) {}

    private List<EvaluationCase> loadCases(long id) {
        var data = jdbc.queryForObject("SELECT cases FROM rag_evaluation_runs WHERE id=?", String.class, id);
        return List.of(JSON.readValue(data, EvaluationCase[].class));
    }

    private boolean sameCases(List<EvaluationCase> first, List<EvaluationCase> second) {
        if (first.size() != second.size()) return false;
        for (int i = 0; i < first.size(); i++) {
            var a = first.get(i);
            var b = second.get(i);
            if (!a.id().equals(b.id()) || !a.question().equals(b.question()) || !a.language().equals(b.language())
                    || !a.scenario().equals(b.scenario()) || !a.expected().equals(b.expected())) return false;
        }
        return true;
    }

    private void compare(Model model, List<Run> runs, Run active, List<EvaluationCase> cases, Long against) {
        var peers = runs.stream().filter(r -> active.id() != r.id() && active.catalog().equals(r.catalog())
                && active.dataset().equals(r.dataset()) && active.split().equals(r.split())).toList();
        model.addAttribute("peers", peers);
        if (peers.isEmpty() && against == null) return;
        var peer = peers.stream().filter(r -> against == null || against == r.id()).findFirst()
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.BAD_REQUEST));
        var other = loadCases(peer.id());
        if (!sameCases(cases, other)) {
            model.addAttribute("incompatible", true);
            return;
        }
        int wins = 0, losses = 0;
        for (int i = 0; i < cases.size(); i++) {
            if (cases.get(i).hybridHit() != other.get(i).hybridHit()) {
                if (cases.get(i).hybridHit()) wins++;
                else losses++;
            }
        }
        model.addAttribute("comparisons", List.of(
                new Comparison(active, cases.getFirst().savedRanking().label(), RetrievalCalibration.measure(cases), wins, losses),
                new Comparison(peer, other.getFirst().savedRanking().label(), RetrievalCalibration.measure(other), losses, wins)));
        model.addAttribute("peer", peer);
    }

    @GetMapping("/admin/rag")
    public String dashboard(@RequestParam(required = false) Long run,
                            @RequestParam(required = false) Long against,
                            @RequestParam(required = false) Double cutoff,
                            @RequestParam(defaultValue = "0") double margin, Model model) {
        try {
            var runs = jdbc.query("""
                    SELECT id, recorded_at, dataset_version, partition_name, model_name, dimensions,
                           revision, catalog_digest, code_revision, threshold
                    FROM rag_evaluation_runs ORDER BY id DESC LIMIT 50
                    """, (rs, i) -> new Run(rs.getLong(1), rs.getString(2), rs.getString(3), rs.getString(4),
                    rs.getString(5), rs.getInt(6), rs.getString(7), rs.getString(8), rs.getString(9), rs.getDouble(10)));
            if (runs.isEmpty()) {
                model.addAttribute("notice", "No saved evaluations yet. Run the catalog evaluation with -Drag.save=true.");
            } else {
                var active = runs.stream().filter(r -> run == null || run == r.id()).findFirst()
                        .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
                var cases = loadCases(active.id());
                compare(model, runs, active, cases, against);
                model.addAttribute("savedWeights", cases.getFirst().savedRanking());
                if ("development".equals(active.split())) {
                    if (!Double.isFinite(margin) || margin < 0 || margin > 2 ||
                            (cutoff != null && (!Double.isFinite(cutoff) || Math.abs(cutoff) > 1)))
                        throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
                    var weights = RankingExperiment.summarize(cases);
                    if (weights.size() > 1) {
                        model.addAttribute("weights", weights);
                        model.addAttribute("winner", RankingExperiment.chooseDevelopment(weights));
                    }
                    var policy = cutoff == null ? null : new Policy(cutoff, margin);
                    RetrievalCalibration.development(cases, active.threshold(), policy).ifPresent(report -> {
                        model.addAttribute("report", report);
                        model.addAttribute("trials", List.of(report.baseline(), report.bestFixed(),
                                report.bestAdaptive(), report.preview()));
                    });
                } else if (cutoff != null || margin != 0) {
                    throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
                }
                summarize(model, cases);
                model.addAttribute("runs", runs);
                model.addAttribute("active", active);
            }
        } catch (DataAccessException | JacksonException unavailable) {
            model.addAttribute("notice", "Evaluation reports are unavailable. Check migration 004 and database read access.");
        }
        return "ai-products/rag";
    }

    private void summarize(Model model, List<EvaluationCase> cases) {
        var semantic = cases.stream().filter(c -> c.scenario().equals("semantic")).toList();
        var languages = new ArrayList<Language>();
        for (var code : List.of("en", "de", "hu")) {
            var rows = semantic.stream().filter(c -> c.language().equals(code)).toList();
            var negatives = cases.stream().filter(c -> c.language().equals(code) && c.scenario().equals("negative")).toList();
            if (!rows.isEmpty()) languages.add(new Language(Locale.forLanguageTag(code).getDisplayLanguage(Locale.ENGLISH),
                    rows.size(), rows.stream().filter(EvaluationCase::keywordHit).count(),
                    rows.stream().filter(EvaluationCase::rawHit).count(), rows.stream().filter(EvaluationCase::hybridHit).count(),
                    negatives.size(), negatives.stream().filter(EvaluationCase::hybridHit).count()));
        }
        var timing = cases.stream().mapToDouble(EvaluationCase::scoringMs).sorted().toArray();
        var negative = cases.stream().filter(c -> c.scenario().equals("negative")).toList();
        model.addAttribute("cases", cases);
        model.addAttribute("languages", languages);
        model.addAttribute("hits", semantic.stream().filter(EvaluationCase::hybridHit).count());
        model.addAttribute("semanticCount", semantic.size());
        model.addAttribute("rejected", negative.stream().filter(EvaluationCase::hybridHit).count());
        model.addAttribute("negatives", negative.size());
        model.addAttribute("p95", String.format(Locale.ROOT, "%.1f", timing[(int)Math.ceil(timing.length * .95) - 1]));
        model.addAttribute("failures", cases.stream().filter(c -> !c.hybridHit()).count());
        model.addAttribute("lost", semantic.stream().filter(c -> c.rawHit() && !c.hybridHit()).count());
        model.addAttribute("gained", semantic.stream().filter(c -> !c.rawHit() && c.hybridHit()).count());
        model.addAttribute("cut", semantic.stream().filter(c -> c.rawHit() && c.outcome().equals("Below threshold")).count());
    }
}
