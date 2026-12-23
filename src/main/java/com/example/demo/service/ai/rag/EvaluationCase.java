package com.example.demo.service.ai.rag;

import java.util.List;

/** Offline evaluation only. No chat or session data belongs in a report. */
public record EvaluationCase(String id, String language, String scenario, String question,
                             List<String> expected, List<String> selected, String route,
                             boolean keywordHit, boolean rawHit, boolean hybridHit,
                             double scoringMs, List<Candidate> candidates) {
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

    public String outcome() {
        if (hybridHit) return "Passed";
        if (expected.isEmpty()) return "False positive";
        if (!route.equals("Hybrid")) return route;
        return candidates.stream().filter(c -> expected.contains(c.name()) && c.finalRank() == 0)
                .map(Candidate::reason).findFirst().orElse("Order");
    }
}
