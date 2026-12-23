package com.example.demo.service.ai;

import com.example.demo.service.ai.RetrievalCalibration.Policy;
import com.example.demo.service.ai.rag.EvaluationCase;
import com.example.demo.service.ai.rag.EvaluationCase.Candidate;
import org.junit.jupiter.api.Test;
import java.util.*;

import static org.assertj.core.api.Assertions.*;

class RetrievalCalibrationTest {
    private EvaluationCase sample(String scenario, double first, double second) {
        boolean negative = scenario.equals("negative");
        return new EvaluationCase(scenario, "hu", scenario, "question",
                negative ? List.of() : List.of("A"), List.of(), "Hybrid", negative, false, negative, 1,
                List.of(new Candidate("A", first, 1, 1, 0, 0, 0, 0),
                        new Candidate("B", second, 2, 2, 0, 0, 0, 0)), List.of());
    }

    @Test
    void adaptiveDecisionRequiresALeaderAndFloor() {
        var adaptive = new Policy(.81, .01);
        assertThat(RetrievalCalibration.replay(sample("semantic", .79, .75), adaptive)).containsExactly("A");
        assertThat(RetrievalCalibration.replay(sample("semantic", .79, .789), adaptive)).isEmpty();
        assertThat(RetrievalCalibration.replay(sample("semantic", .77, .70), adaptive)).isEmpty();
        assertThat(RetrievalCalibration.replay(sample("semantic", .81, .80), new Policy(.81, 0))).containsExactly("A");
        assertThatThrownBy(() -> new Policy(Double.NaN, 0)).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void excludesSettingsThatLoseNegativeRejections() {
        var cases = List.of(sample("semantic", .793, .76), sample("negative", .798, .797));
        var report = RetrievalCalibration.development(cases, .81, null).orElseThrow();
        assertThat(report.bestFixed()).isEqualTo(report.baseline());
        assertThat(report.bestAdaptive().metrics().hu()).isOne();
        assertThat(report.bestAdaptive().metrics().rejected()).isOne();
        assertThat(report.changes()).hasSize(1);
        assertThat(RetrievalCalibration.development(cases, .75, null)).isEmpty();
    }
}
