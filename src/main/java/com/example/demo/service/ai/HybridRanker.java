package com.example.demo.service.ai;

import java.util.*;
import java.util.function.ToLongFunction;

final class HybridRanker {
    private HybridRanker() {}

    static <T> Comparator<T> order(List<Long> lexical, Map<Long, Double> semantic, ToLongFunction<T> id) {
        var ranks = new HashMap<Long, Double>();
        add(ranks, lexical, 0.60);
        var nearest = semantic.keySet().stream()
                .sorted(Comparator.<Long>comparingDouble(semantic::get).reversed().thenComparingLong(Long::longValue))
                .limit(20).toList();
        add(ranks, nearest, 0.40);
        return Comparator.<T>comparingDouble(item -> ranks.getOrDefault(id.applyAsLong(item), 0.0))
                .reversed().thenComparingLong(id);
    }

    private static void add(Map<Long, Double> scores, List<Long> ids, double weight) {
        for (int i = 0; i < ids.size(); i++) scores.merge(ids.get(i), weight / (11 + i), Double::sum);
    }
}
