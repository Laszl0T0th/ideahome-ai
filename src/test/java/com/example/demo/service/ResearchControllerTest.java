package com.example.demo.service;

import com.example.demo.controllers.ResearchController;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;

class ResearchControllerTest {
    @TempDir Path directory;

    @Test
    void examplesAreClearlyMarkedAndReplacedIndependently() throws Exception {
        var controller = new ResearchController(null, directory.toString());
        var examples = controller.reports();
        assertThat(examples.training().source()).isEqualTo("Example");
        assertThat(examples.training().data().losses()).hasSize(100);
        assertThat(examples.comparison().data().runs()).hasSize(2);
        var path = directory.resolve("training.json");
        Files.writeString(path, "{");
        assertThat(controller.reports().training().source()).isEqualTo("Unavailable");
        Files.writeString(path, " ".repeat(131073));
        assertThat(controller.reports().training().data()).isNull();
        Files.writeString(path, """
                {"recorded":"2026-12-23T11:00:00Z","losses":[1,0.1],"parameters":42,
                 "examples":10,"correct":2,"checks":3,"peakMiB":10}
                """);
        assertThat(controller.reports().training().source()).isEqualTo("Local run");
        assertThat(controller.reports().training().data().parameters()).isEqualTo(42);
        assertThat(controller.reports().comparison().source()).isEqualTo("Example");
    }

    @Test
    @EnabledIfSystemProperty(named = "research.gpu", matches = "true")
    void readsLocalNvidiaTelemetry() {
        var controller = new ResearchController(null, directory.toString());
        var hardware = controller.hardware();
        assertThat(hardware.gpu()).isNotNull();
        assertThat(hardware.gpu().total()).isPositive();
        assertThat(hardware.gpu().load()).isBetween(0, 100);
        assertThat(controller.hardware()).isSameAs(hardware);
        System.out.println(hardware);
    }
}
