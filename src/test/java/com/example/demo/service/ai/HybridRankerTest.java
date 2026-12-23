package com.example.demo.service.ai;

import com.example.demo.config.AIProperties;
import com.example.demo.dto.ProductDto;
import com.example.demo.service.ai.rag.RagProperties;
import org.junit.jupiter.api.Test;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.boot.context.properties.source.MapConfigurationPropertySource;

import java.math.BigDecimal;
import java.util.*;

import static org.assertj.core.api.Assertions.*;

class HybridRankerTest {
    private List<Long> order(RankingSettings settings, Map<Long, Double> scores) {
        return List.of(2L, 1L).stream().sorted(HybridRanker.order(List.of(2L, 1L), scores,
                Long::longValue, settings)).toList();
    }

    @Test
    void weightsCanReverseTheOrderAndTiesUseProductId() {
        var semantic = Map.of(1L, .92, 2L, .85);
        assertThat(order(RankingSettings.DEFAULT, semantic)).containsExactly(2L, 1L);
        assertThat(order(new RankingSettings(.4,.6,10), semantic)).containsExactly(1L, 2L);
        assertThat(order(new RankingSettings(.5,.5,10), semantic)).containsExactly(1L, 2L);
    }

    @Test
    void rankConstantControlsDecay() {
        var semantic = Map.of(1L, .80, 3L, .93, 4L, .91, 5L, .85);
        assertThat(order(RankingSettings.DEFAULT, semantic)).containsExactly(1L, 2L);
        assertThat(order(new RankingSettings(.6, .4, 1), semantic)).containsExactly(2L, 1L);
        assertThatThrownBy(() -> new RankingSettings(.6,.4,0)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new RankingSettings(.6,.5,10)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new RankingSettings(Double.NaN,.4,10)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new RankingSettings(0,1,10)).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void springBindingReachesSearchAndKeepsFallback() {
        var config = new Binder(new MapConfigurationPropertySource(Map.of(
                "app.rag.ranking.keyword-weight", "0.4", "app.rag.ranking.semantic-weight", "0.6",
                "app.rag.ranking.rrf-k", "12"))).bind("app.rag", RagProperties.class).get();
        assertThat(config.getRanking()).isEqualTo(new RankingSettings(.4,.6,12));
        var ai = new AIProperties();
        ai.setMaxProducts(2);
        var service = new ProductSearchService(ai, config);
        var lamps = List.of(new ProductDto(1,"Blue Lamp","",BigDecimal.ONE,"Lighting",2,null),
                new ProductDto(2,"Pink Lamp","",BigDecimal.TEN,"Lighting",2,null));
        assertThat(service.find("Lampen", lamps, List.of(), (q,c) -> Map.of(2L,.94,1L,.86)))
                .extracting(ProductDto::id).containsExactly(2L,1L);
        assertThat(service.find("Lampen", lamps, List.of(), (q,c) -> Map.of())).isEqualTo(lamps);
        assertThat(service.find("Lampen unter 5", lamps, List.of(), (q,c) -> fail("Unexpected inference")))
                .containsExactly(lamps.getFirst());
    }

    @Test
    void preservesLanguageCoverageAndRejectsRuleRegressions() {
        var baseline = new RankingExperiment.Trial(RankingSettings.DEFAULT, 7,13,2,15,15,0,.44,0);
        var lowerGerman = new RankingExperiment.Trial(new RankingSettings(.3,.7,10),9,12,4,15,15,0,.6,4);
        var changedPrice = new RankingExperiment.Trial(new RankingSettings(.5,.5,10),9,13,5,15,15,1,.6,4);
        var winner = new RankingExperiment.Trial(new RankingSettings(.4,.6,10),8,13,2,15,15,0,.47,3);
        assertThat(RankingExperiment.chooseDevelopment(List.of(baseline,lowerGerman,changedPrice,winner))).isEqualTo(winner);
    }
}
