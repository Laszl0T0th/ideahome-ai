package com.example.demo.service.ai.rag;

import org.junit.jupiter.api.Test;
import java.util.List;
import static org.assertj.core.api.Assertions.assertThat;

class MultilingualTest {
    @Test
    void semanticTargetsAreAlternativesButComparisonsRequireBoth() {
        var alternatives = List.of("Nest", "Ecobee");
        assertThat(EvaluationCase.relevantRank(alternatives, List.of("Lamp","Ecobee"))).isEqualTo(2);
        assertThat(EvaluationCase.relevantRank(alternatives, List.of("Lamp","Hub","Nest"))).isZero();
        assertThat(EvaluationCase.passes("semantic", alternatives, List.of("Ecobee"))).isTrue();
        assertThat(EvaluationCase.passes("comparison", alternatives, List.of("Ecobee"))).isFalse();
        assertThat(EvaluationCase.passes("followup", alternatives, List.of("Ecobee","Nest"))).isTrue();
        assertThat(EvaluationCase.passes("negative", List.of(), List.of("Lamp"))).isFalse();
        assertThat(EvaluationCase.passes("negative", List.of(), List.of())).isTrue();
        assertThat(EvaluationCase.passes("price", List.of("Nest"), List.of("Lamp","Nest"))).isFalse();
    }

    @Test
    void bestMatchUsesOneScorePerProductAndWorksWithMissingTranslations() {
        var query = new float[] {1, 0};
        var original = new float[] {0, 1};
        var unrelated = new float[] {-1, 0};
        assertThat(ProductVectorIndex.bestScore(query, original, List.of())).isZero();
        assertThat(ProductVectorIndex.bestScore(query, original, List.of(unrelated))).isZero();
        assertThat(ProductVectorIndex.bestScore(query, original, List.of(unrelated, query, query))).isOne();
        assertThat(ProductVectorIndex.bestScore(query, query, List.of(original))).isOne();
    }

    @Test
    void separatesLanguagesAndEncoderRevisions() {
        var revision = "a".repeat(64);
        var keys = LocalizedDocuments.LANGUAGES.stream().map(lang -> LocalizedDocuments.revision(revision, lang)).toList();
        assertThat(keys).hasSize(3).doesNotHaveDuplicates().doesNotContain(revision,
                LocalizedDocuments.revision(revision, "max"), LocalizedDocuments.revision("b".repeat(64), "hu"));
        assertThat(keys).allMatch(key -> key.matches("[a-f0-9]{64}"));
        assertThat(new RagProperties().isMultilingual()).isFalse();
    }
}
