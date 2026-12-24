package com.example.demo.service;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;

class ModelImportTest {
    @Test
    void importsBothLegacyFilesOnceAndPreservesTheActiveCopy(@TempDir Path home) throws Exception {
        var previous = Files.writeString(home.resolve("intent.previous.pt"), "first");
        var current = Files.writeString(home.resolve("intent.pt"), "second");
        var library = new ModelLibrary(home.toString(), null);
        library.initialize();
        library.initialize();
        assertThat(library.catalog().versions()).hasSize(2);
        assertThat(library.catalog().active()).isEqualTo(2);
        assertThat(home.resolve("model-versions/v1/intent.pt")).hasContent("first");
        assertThat(home.resolve("model-versions/v2/intent.pt")).hasContent("second");
        Files.writeString(home.resolve("model-versions/v2/intent.pt"), "damaged");
        library.initialize();
        assertThat(library.catalog().active()).isEqualTo(3);
        assertThat(previous).hasContent("first");
        assertThat(current).hasContent("second");
    }
}
