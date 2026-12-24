package com.example.demo.service.ai.rag;

import com.example.demo.config.AIProperties;
import com.example.demo.dto.ProductDto;
import com.example.demo.service.ai.ProductSearchService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.SingleConnectionDataSource;

import java.math.BigDecimal;
import java.nio.file.Path;
import java.util.*;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

class RetrievalTest {
    private final List<ProductDto> catalog = List.of(
            new ProductDto(1,"Ruby Lamp","", BigDecimal.TEN,"Lighting",1,null),
            new ProductDto(2,"Pine Lamp","",BigDecimal.ONE,"Lighting",1,null),
            new ProductDto(3,"Wyze Cam","",BigDecimal.ONE,"Security",1,null));
    private final ProductSearchService search;

    RetrievalTest() {
        var settings = new AIProperties();
        settings.setMaxProducts(2);
        search = new ProductSearchService(settings);
    }

    @ParameterizedTest
    @ValueSource(ints = {384, 768, 1024, 8192})
    void supportsLargerModels(int size) {
        var vector = new float[size];
        vector[size - 1] = 3;
        var bytes = Vectors.encode(vector);
        assertThat(bytes).hasSize(size * 4);
        var decoded = Vectors.decode(bytes, size);
        assertThat(Vectors.dot(decoded, decoded)).isEqualTo(1);
        assertThatThrownBy(() -> Vectors.decode(bytes, size - 1)).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void rejectsCorruptionAndChecksCosines() {
        assertThat(Vectors.dot(new float[]{1,0}, new float[]{0,1})).isZero();
        assertThat(Vectors.dot(new float[]{1}, new float[]{-1})).isEqualTo(-1);
        for (float value : new float[]{0, Float.NaN, Float.POSITIVE_INFINITY})
            assertThatThrownBy(() -> Vectors.normalize(new float[]{value})).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void combinesRanksAndRestrictsCategories() {
        var results = search.find("Lampen", catalog, List.of(), (q, items) -> {
            assertThat(items).hasSize(2);
            return Map.of(2L, 0.97);
        });
        assertThat(results).extracting(ProductDto::id).containsExactly(2L, 1L);
        assertThat(search.find("Lássam ki jön", catalog, List.of(), (q, items) -> Map.of(3L, 0.9)))
                .containsExactly(catalog.getLast());
    }

    @Test
    void preservesExplicitQueries() {
        for (var question : List.of("Wyze Cam", "Lampen unter 5", "lámpák 10 alatt",
                "Compare Wyze Cam and Ruby Lamp", "Which one is cheaper?", "cheapest product")) {
            var previous = List.of(1L, 2L);
            assertThat(search.find(question, catalog, previous, (q, items) -> fail("Unexpected inference")))
                    .isEqualTo(search.find(question, catalog, previous));
        }
    }

    @Test
    void unavailableVectorTableSkipsNativeModelAndRetriesAfterMigration() throws Exception {
        try (var source = new SingleConnectionDataSource("jdbc:h2:mem:", true);
             var models = mockConstruction(LocalModel.class)) {
            var jdbc = new JdbcTemplate(source);
            try (var index = new ProductVectorIndex(new RagProperties(), null, jdbc, org.mockito.Mockito.mock(com.example.demo.service.TokenUsage.class))) {
                index.reload();
                assertThat(models.constructed()).isEmpty();

                jdbc.execute("""
                        CREATE TABLE product_embeddings (
                            product_id BIGINT, content_hash BINARY(32), embedding BLOB,
                            model_name VARCHAR, revision VARCHAR, dimensions INT)
                        """);
                index.reload();
                assertThat(models.constructed()).hasSize(1);
            }
        }
    }

    @Test
    void missingModelFallsBackWithoutDatabase() throws Exception {
        var config = new RagProperties();
        config.setDirectory(Path.of("missing-model"));
        try (var index = new ProductVectorIndex(config, null, mock(JdbcTemplate.class), org.mockito.Mockito.mock(com.example.demo.service.TokenUsage.class))) {
            index.reload();
            assertThat(search.find("lámpák", catalog, List.of(), index::scores))
                    .isEqualTo(search.find("lámpák", catalog, List.of())).hasSize(2);
        }
    }
}
