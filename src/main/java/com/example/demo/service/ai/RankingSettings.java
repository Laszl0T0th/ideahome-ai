package com.example.demo.service.ai;

import java.util.Locale;

/** Relative contributions to weighted reciprocal rank fusion. */
public record RankingSettings(double keywordWeight, double semanticWeight, int rrfK) {
    public static final RankingSettings DEFAULT = new RankingSettings(.60, .40, 10);

    public RankingSettings {
        if (!(keywordWeight > 0 && semanticWeight > 0)
                || Math.abs(keywordWeight + semanticWeight - 1) > 1e-9 || rrfK < 1)
            throw new IllegalArgumentException("Ranking requires two positive weights summing to one and positive RRF k");
    }

    public String label() {
        return String.format(Locale.ROOT, "%s / %s", keywordWeight, semanticWeight);
    }
}
