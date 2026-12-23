package com.example.demo.service.ai;

import java.util.*;
import java.util.function.ToLongFunction;

final class HybridRanker {
    private HybridRanker() {}

    static <T> Comparator<T> order(List<Long> lexical, Map<Long, Double> semantic, ToLongFunction<T> id,
                                   RankingSettings settings) {
        var ranks = new HashMap<Long, Double>();
        add(ranks, lexical, settings.keywordWeight(), settings.rrfK());
        var nearest = semantic.keySet().stream()
                .sorted(Comparator.<Long>comparingDouble(semantic::get).reversed().thenComparingLong(Long::longValue))
                .limit(20).toList();
        add(ranks, nearest, settings.semanticWeight(), settings.rrfK());
        return Comparator.<T>comparingDouble(item -> ranks.getOrDefault(id.applyAsLong(item), 0.0))
                .reversed().thenComparingLong(id);
    }

    private static void add(Map<Long, Double> scores, List<Long> ids, double weight, int k) {
        for (int i = 0; i < ids.size(); i++) scores.merge(ids.get(i), weight / (k + 1.0 + i), Double::sum);
    }
}
