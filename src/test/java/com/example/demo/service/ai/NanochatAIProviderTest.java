package com.example.demo.service.ai;

import com.example.demo.dto.ProductDto;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;

import java.math.BigDecimal;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class NanochatAIProviderTest {
    @Test
    void researchProfileSelectsOneProvider() {
        try (var context = new AnnotationConfigApplicationContext()) {
            context.getEnvironment().setActiveProfiles("nanochat");
            context.register(QwenConfiguration.class, LocalAIProvider.class, OllamaAIProvider.class, NanochatAIProvider.class);
            context.refresh();
            assertThat(context.getBean(AIProvider.class)).isInstanceOf(NanochatAIProvider.class);
        }
    }

    @Test
    @EnabledIfSystemProperty(named = "nanochat.smoke", matches = "true")
    void localClassifierSelectsFactsFromJava() {
        var servers = new LocalModelServers(System.getProperty("app.research.home", "../ai-research"), 11434);
        try {
            servers.start("nanochat");
            var provider = new NanochatAIProvider();
            var products = List.of(new ProductDto(1, "Monitor", "", BigDecimal.TEN, "Display", 3, ""));
            var result = provider.complete("Mi a monitor ára?", products, List.of());
            assertThat(result.text()).isEqualTo("Monitor — 10 USD");
            assertThat(result.input()).isEqualTo(5);
            assertThat(result.output()).isZero();
            assertThat(provider.getCompletion("Van még monitor készleten?", products, List.of())).isEqualTo("Monitor — 3 db");
        } finally {
            servers.close();
        }
    }
}
