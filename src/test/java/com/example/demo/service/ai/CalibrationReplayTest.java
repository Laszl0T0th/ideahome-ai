package com.example.demo.service.ai;

import com.example.demo.service.ai.rag.EvaluationCase;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import tools.jackson.databind.json.JsonMapper;

import java.util.*;

import static org.assertj.core.api.Assertions.assertThat;

class CalibrationReplayTest {
    private record Run(long id, String split, String model, String revision, String catalog,
                       double threshold, List<EvaluationCase> cases) {}

    @Test
    @EnabledIfSystemProperty(named = "rag.calibrate", matches = "true")
    void validateDevelopmentChoiceOnSavedTestSplit() {
        var db = new JdbcTemplate(new DriverManagerDataSource(System.getenv("SPRING_DATASOURCE_URL"),
                System.getenv("SPRING_DATASOURCE_USERNAME"), System.getenv("SPRING_DATASOURCE_PASSWORD")));
        var mapper = new JsonMapper();
        var runs = db.query("""
                SELECT id,partition_name,model_name,revision,catalog_digest,threshold,cases
                FROM rag_evaluation_runs WHERE dataset_version=? ORDER BY id DESC LIMIT 50
                """, (rs,i) -> new Run(rs.getLong(1),rs.getString(2),rs.getString(3),rs.getString(4),
                rs.getString(5),rs.getDouble(6),List.of(mapper.readValue(rs.getString(7), EvaluationCase[].class))),
                System.getProperty("rag.calibrationDataset","demo-v1"));
        var profiles = new HashSet<String>();
        for (var dev : runs) {
            if (!dev.split.equals("development") || !profiles.add(dev.revision)) continue;
            var report = RetrievalCalibration.development(dev.cases, dev.threshold, null).orElseThrow();
            System.out.printf("%s development #%d baseline %s fixed %s adaptive %s%n",
                    dev.model, dev.id, report.baseline(), report.bestFixed(), report.bestAdaptive());
            var test = runs.stream().filter(r -> r.split.equals("test") && r.revision.equals(dev.revision)
                    && r.cases.getFirst().savedRanking().equals(dev.cases.getFirst().savedRanking())
                    && r.catalog.equals(dev.catalog) && r.threshold == dev.threshold).findFirst().orElseThrow();
            var before = RetrievalCalibration.measure(test.cases);
            assertThat(RetrievalCalibration.evaluate(test.cases, report.baseline().policy())).isEqualTo(before);
            var chosen = report.preview().policy();
            System.out.printf("%s test #%d baseline %s selected %s result %s%n", test.model,
                    test.id, before, chosen, RetrievalCalibration.evaluate(test.cases, chosen));
        }
        assertThat(profiles).isNotEmpty();
    }
}
