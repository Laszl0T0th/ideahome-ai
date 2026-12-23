package com.example.demo.service.ai.rag;

import com.example.demo.service.ai.RankingSettings;
import java.util.List;

/** Offline evaluation only. No chat or session data belongs in a report. */
public record EvaluationCase(String id, String language, String scenario, String question,
                             List<String> expected, List<String> selected, String route,
                             boolean keywordHit, boolean rawHit, boolean hybridHit,
                             double scoringMs, List<Candidate> candidates, List<RankingResult> rankings) {
    public record RankingResult(RankingSettings settings, List<String> selected) {}

    public EvaluationCase {
        // Reports saved before the ranking experiment contain only the original shortlist.
        rankings = rankings == null ? List.of() : List.copyOf(rankings);
    }

    public RankingSettings savedRanking() {
        return rankings.isEmpty() ? RankingSettings.DEFAULT : rankings.getFirst().settings();
    }

    public record Candidate(String name, double cosine, int rawRank, int eligibleRank, int lexicalRank,
                            int thresholdRank, int fusedRank, int finalRank) {
        public String reason() {
            if (finalRank > 0) return "Selected";
            if (eligibleRank == 0) return "Category filter";
            if (thresholdRank == 0 && lexicalRank == 0) return "Below threshold";
            if (fusedRank > 2) return "Outside top two";
            return "Final selection";
        }
    }

    /** Semantic labels are alternatives. Comparison and follow-up labels are all required. */
    public static int relevantRank(List<String> expected, List<String> selected) {
        for (int i = 0; i < Math.min(2, selected.size()); i++)
            if (expected.contains(selected.get(i))) return i + 1;
        return 0;
    }

    public static boolean passes(String scenario, List<String> expected, List<String> selected) {
        if (expected.isEmpty()) return selected.isEmpty();
        return switch (scenario) {
            case "semantic" -> relevantRank(expected, selected) > 0;
            case "price" -> !selected.isEmpty() && expected.getFirst().equals(selected.getFirst());
            default -> selected.containsAll(expected);
        };
    }

    public String outcome() {
        if (hybridHit) return "Passed";
        if (expected.isEmpty()) return "False positive";
        if (!route.equals("Hybrid")) return route;
        return candidates.stream().filter(c -> expected.contains(c.name()) && c.finalRank() == 0)
                .map(Candidate::reason).findFirst().orElse("Order");
    }
}
