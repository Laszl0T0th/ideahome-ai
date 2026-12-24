package com.example.demo.service.ai.rag;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;

import static org.assertj.core.api.Assertions.assertThat;

class LocalModelTest {
    @Test
    @EnabledIfSystemProperty(named = "rag.smoke", matches = "true")
    void startupCreatesSessionBeforeImmediateShutdown() throws Exception {
        var config = new RagProperties();
        config.setEnabled(true);
        try (var source = new org.springframework.jdbc.datasource.SingleConnectionDataSource("jdbc:h2:mem:", true)) {
            var jdbc = new org.springframework.jdbc.core.JdbcTemplate(source);
            jdbc.execute("""
                    CREATE TABLE product_embeddings (
                        product_id BIGINT, content_hash BINARY(32), embedding BLOB,
                        model_name VARCHAR, revision VARCHAR, dimensions INT)
                    """);
            try (var index = new ProductVectorIndex(config, null, jdbc, org.mockito.Mockito.mock(com.example.demo.service.TokenUsage.class))) {
                index.start();
                assertThat(index.revision()).isNotBlank();
            }
        }
    }

    @Test
    @EnabledIfSystemProperty(named = "rag.smoke", matches = "true")
    void retrievesAcrossLanguages() throws Exception {
        try (var model = new LocalModel(new RagProperties())) {
            var cleaning = model.embed("passage: Robot vacuum for cleaning floors");
            var music = model.embed("passage: Voice controlled speaker for music");
            assertThat(cleaning).hasSize(384);
            for (var query : java.util.List.of("Clean my floors", "Boden saugen", "Padlót szeretnék takarítani")) {
                var vector = model.embed("query: " + query);
                assertThat(Vectors.dot(cleaning, vector)).isGreaterThan(Vectors.dot(music, vector));
            }
        }
    }
}
