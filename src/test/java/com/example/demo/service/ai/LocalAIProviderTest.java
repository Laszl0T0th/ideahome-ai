package com.example.demo.service.ai;

import com.example.demo.dto.ProductDto;
import org.junit.jupiter.api.Test;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;

import java.math.BigDecimal;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class LocalAIProviderTest {
    @Test
    void localProfileUsesOnlyCatalogDataWithoutCloudConfiguration() {
        try (var context = new AnnotationConfigApplicationContext()) {
            context.getEnvironment().setActiveProfiles("local-ai");
            context.register(QwenConfiguration.class, LocalAIProvider.class);
            context.refresh();

            assertThat(context.getBeansOfType(AlibabaCloudService.class)).isEmpty();
            var provider = context.getBean(AIProvider.class);
            assertThat(provider.configured()).isTrue();
            assertThat(provider.model()).isEqualTo("local-mock");
            var products = List.of(
                    new ProductDto(1, "Lamp", "", BigDecimal.TEN, "Lighting", 2, ""),
                    new ProductDto(2, "Bulb", "", BigDecimal.ONE, "Lighting", 0, ""));
            assertThat(provider.getCompletion("Compare", products, List.of()))
                    .isEqualTo("[Local test]\nLamp (Lighting) — USD 10, stock: 2\nBulb (Lighting) — USD 1, stock: 0");
        }
    }
}
