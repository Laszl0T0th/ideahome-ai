package com.example.demo.service.ai;

import com.example.demo.service.ai.rag.EvaluationCase;
import com.example.demo.service.ai.rag.EvaluationCase.Candidate;

import java.util.*;
import java.util.function.Predicate;

/** Read-only replay of saved two-result evaluations. No model calls or live configuration changes. */
public final class RetrievalCalibration {
    private RetrievalCalibration() {}

    public record Policy(double cutoff, double margin) {
        public Policy {
            if (!Double.isFinite(cutoff) || cutoff < -1 || cutoff > 1 ||
                    !Double.isFinite(margin) || margin < 0 || margin > 2)
                throw new IllegalArgumentException("Invalid similarity rule");
        }

        boolean accepts(Candidate item, List<Candidate> eligible) {
            if (item.cosine() >= cutoff) return true;
            // Rescue only a clear leader within three hundredths of the cutoff.
            return margin > 0 && item.eligibleRank() == 1 && eligible.size() >= 2
                    && item.cosine() >= cutoff - .03
                    && item.cosine() - eligible.get(1).cosine() >= margin;
        }
    }

    public record Metrics(int en, int de, int hu, int rejected, int negatives) {
        public int total() { return en + de + hu; }

        boolean preserves(Metrics baseline) {
            return en >= baseline.en && de >= baseline.de && rejected >= baseline.rejected;
        }
    }

    public record Trial(Policy policy, Metrics metrics) {}
    public record Change(String question, List<String> before, List<String> after, boolean passed) {}
    public record Report(Trial baseline, Trial bestFixed, Trial bestAdaptive, Trial preview, List<Change> changes) {}

    public static Metrics measure(List<EvaluationCase> cases) {
        return measure(cases, EvaluationCase::hybridHit);
    }

    private static Metrics measure(List<EvaluationCase> cases, Predicate<EvaluationCase> hit) {
        int en = 0, de = 0, hu = 0, rejected = 0, negatives = 0;
        for (var row : cases) {
            if (row.scenario().equals("negative")) {
                negatives++;
                if (hit.test(row)) rejected++;
            } else if (row.scenario().equals("semantic") && hit.test(row)) {
                switch (row.language()) {
                    case "en" -> en++;
                    case "de" -> de++;
                    case "hu" -> hu++;
                }
            }
        }
        return new Metrics(en, de, hu, rejected, negatives);
    }

    static List<String> replay(EvaluationCase row, Policy policy) {
        if (!row.route().equals("Hybrid")) return row.selected();
        var eligible = row.candidates().stream().filter(p -> p.eligibleRank() > 0)
                .sorted(Comparator.comparingInt(Candidate::eligibleRank)).toList();
        var lexical = eligible.stream().filter(p -> p.lexicalRank() > 0)
                .sorted(Comparator.comparingInt(Candidate::lexicalRank)).toList();
        // Raw ranks are stable within the snapshot and break equal cosine scores in catalog order.
        var semantic = new HashMap<Long, Double>();
        for (var item : eligible) {
            if (policy.accepts(item, eligible)) semantic.put((long)item.rawRank(), item.cosine());
        }
        if (semantic.isEmpty()) return lexical.stream().limit(2).map(Candidate::name).toList();
        var ids = lexical.stream().map(p -> (long)p.rawRank()).toList();
        return eligible.stream().filter(p -> p.lexicalRank() > 0 || semantic.containsKey((long)p.rawRank()))
                .sorted(HybridRanker.order(ids, semantic, Candidate::rawRank, row.savedRanking()))
                .limit(2).map(Candidate::name).toList();
    }

    public static Metrics evaluate(List<EvaluationCase> cases, Policy policy) {
        return measure(cases, row -> passes(row, replay(row, policy)));
    }

    private static boolean passes(EvaluationCase row, List<String> selected) {
        return EvaluationCase.passes(row.scenario(), row.expected(), selected);
    }

    public static Optional<Report> development(List<EvaluationCase> cases, double threshold, Policy requested) {
        var sample = cases.stream().filter(c -> Set.of("semantic", "negative").contains(c.scenario())).toList();
        var baseline = new Trial(new Policy(threshold, 0), measure(sample));
        if (baseline.metrics.negatives == 0 || sample.stream().noneMatch(c -> c.language().equals("hu") &&
                c.scenario().equals("semantic"))) return Optional.empty();
        // Legacy snapshots lack category balancing metadata. Refuse a non-reproducible baseline.
        for (var row : sample) {
            if (!replay(row, baseline.policy).equals(row.selected()) || passes(row, row.selected()) != row.hybridHit())
                return Optional.empty();
        }
        var fixed = baseline;
        var adaptive = baseline;
        for (int step = 70; step <= 90; step++) {
            for (double margin : new double[]{0, .005, .010, .015, .020}) {
                var policy = new Policy(step / 100.0, margin);
                var trial = new Trial(policy, evaluate(sample, policy));
                if (!trial.metrics.preserves(baseline.metrics)) continue;
                if (margin == 0 && better(trial, fixed, threshold)) fixed = trial;
                if (margin > 0 && better(trial, adaptive, threshold)) adaptive = trial;
            }
        }
        var preview = requested == null ? (better(adaptive, fixed, threshold) ? adaptive : fixed)
                : new Trial(requested, evaluate(sample, requested));
        var changes = new ArrayList<Change>();
        for (var row : sample) {
            var selected = replay(row, preview.policy);
            if (!selected.equals(row.selected()))
                changes.add(new Change(row.question(), row.selected(), selected, passes(row, selected)));
        }
        return Optional.of(new Report(baseline, fixed, adaptive, preview, changes));
    }

    private static boolean better(Trial candidate, Trial current, double threshold) {
        if (candidate.metrics.hu != current.metrics.hu) return candidate.metrics.hu > current.metrics.hu;
        if (candidate.metrics.total() != current.metrics.total()) return candidate.metrics.total() > current.metrics.total();
        return Math.abs(candidate.policy.cutoff - threshold) < Math.abs(current.policy.cutoff - threshold);
    }
}
