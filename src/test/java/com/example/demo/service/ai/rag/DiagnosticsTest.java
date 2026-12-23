package com.example.demo.service.ai.rag;

import com.example.demo.config.AIProperties;
import com.example.demo.dto.ProductDto;
import com.example.demo.service.ai.ProductSearchService;
import org.junit.jupiter.api.Test;
import java.math.BigDecimal;
import java.util.*;

import static org.assertj.core.api.Assertions.*;

class DiagnosticsTest {
    @Test
    void capturingStagesDoesNotChangeOrderOrIncludeExcludedCategories() {
        var config = new AIProperties();
        config.setMaxProducts(2);
        var search = new ProductSearchService(config);
        var items = List.of(new ProductDto(1,"Azure Lamp","",BigDecimal.TEN,"Lighting",1,null),
                new ProductDto(2,"Ruby Lamp","",BigDecimal.ONE,"Lighting",1,null),
                new ProductDto(3,"Doorbell","",BigDecimal.ONE,"Security",1,null));
        var stages = new ArrayList<ProductSearchService.Stages>();
        var observed = search.find("Lampen", items, List.of(), (text, candidates) -> Map.of(2L,.95), stages::add);
        assertThat(observed).isEqualTo(search.find("Lampen", items, List.of(), (q,c) -> Map.of(2L,.95)));
        assertThat(stages).hasSize(1);
        assertThat(stages.getFirst().eligible()).containsExactly(1L,2L);
        assertThat(stages.getFirst().lexical()).containsExactly(1L,2L);
        assertThat(stages.getFirst().ranked()).containsExactly(2L,1L);
        search.find("Lampen unter 5", items, List.of(), (q,c) -> fail("Unexpected inference"), stages::add);
        assertThat(stages.getLast().route()).isEqualTo("Price");
        assertThat(stages.getLast().ranked()).containsExactly(2L);
    }
}
