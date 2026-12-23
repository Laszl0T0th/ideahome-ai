package com.example.demo.service.ai;

import com.example.demo.service.ai.rag.EvaluationCase;
import java.util.*;

/** Compare complete shortlists produced by ProductSearchService, including category balancing. */
public final class RankingExperiment {
    private RankingExperiment() {}

    public record Trial(RankingSettings settings, int en, int de, int hu, int rejected, int negatives,
                        int regressions, double mrr, int changed) {
        public int hits() { return en + de + hu; }
        public String displayMrr() { return String.format(Locale.ROOT, "%.3f", mrr); }
    }

    public static List<Trial> summarize(List<EvaluationCase> rows) {
        if (rows.isEmpty() || rows.getFirst().rankings().isEmpty()) return List.of();
        var settings = rows.getFirst().rankings().stream().map(EvaluationCase.RankingResult::settings).toList();
        var trials = new ArrayList<Trial>();
        for (int i = 0; i < settings.size(); i++) {
            int en = 0, de = 0, hu = 0, negatives = 0, rejected = 0, regressions = 0, changed = 0, count = 0;
            double reciprocal = 0;
            for (var row : rows) {
                if (row.rankings().size() != settings.size() || !row.rankings().get(i).settings().equals(settings.get(i))
                        || !row.rankings().getFirst().selected().equals(row.selected())) return List.of();
                var names = row.rankings().get(i).selected();
                if (!names.equals(row.selected())) changed++;
                switch (row.scenario()) {
                    case "semantic" -> {
                        count++;
                        int rank = EvaluationCase.relevantRank(row.expected(), names);
                        if (rank == 0 || rank > 2) continue;
                        reciprocal += 1.0 / rank;
                        switch (row.language()) {
                            case "en" -> en++;
                            case "de" -> de++;
                            case "hu" -> hu++;
                        }
                    }
                    case "negative" -> {
                        negatives++;
                        if (names.isEmpty()) rejected++;
                    }
                    default -> {
                        if (!names.equals(row.selected())) regressions++;
                    }
                }
            }
            trials.add(new Trial(settings.get(i), en, de, hu, rejected, negatives, regressions,
                    count == 0 ? 0 : reciprocal / count, changed));
        }
        return List.copyOf(trials);
    }

    public static Trial chooseDevelopment(List<Trial> trials) {
        var baseline = trials.getFirst();
        var best = baseline;
        for (var trial : trials) {
            if (trial.regressions > 0 || trial.en < baseline.en || trial.de < baseline.de
                    || trial.hu < baseline.hu || trial.rejected < baseline.rejected) continue;
            if (trial.hu > best.hu || (trial.hu == best.hu && (trial.hits() > best.hits()
                    || trial.hits() == best.hits() && trial.mrr > best.mrr))) best = trial;
        }
        return best;
    }
}
