package com.example.demo.service.ai;

import com.example.demo.config.AIProperties;
import com.example.demo.service.ModelLibrary;
import com.example.demo.service.ModelPlayground;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.web.server.ResponseStatusException;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.CompletableFuture;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

class ModelLibraryTest {
    @TempDir Path home;
    private final LocalModelServers servers = mock(LocalModelServers.class);

    private ProviderSelection selection(AIProvider provider) {
        return new ProviderSelection(provider, new AIProperties(), new QwenConfiguration(), servers, "qwen", 11434);
    }

    @Test
    void archiveSurvivesRestartAndRejectsStaleAndCorruptRestores() throws Exception {
        var provider = selection(new LocalAIProvider());
        var checkpoint = Files.writeString(home.resolve("intent.pt"), "original");
        var staging = Files.createDirectory(home.resolve("staging"));
        Files.writeString(staging.resolve("intent.pt"), "new");
        Files.writeString(staging.resolve("training.json"), """
                {"parameters":100,"examples":10,"peakMiB":7,"checks":6,"correct":5,"datasetVersion":3,"config":{"steps":10},"losses":[1,1,1,1,1,1,1,1,1,0.2]}
                """);
        var library = new ModelLibrary(home.toString(), provider);
        var entity = library.save(staging, "Test", home);
        assertThat(entity.loss()).isEqualTo(0.2);
        assertThat(checkpoint).hasContent("original");
        assertThat(library.activate(1, 0).active()).isOne();
        assertThat(checkpoint).hasContent("new");
        var restored = new ModelLibrary(home.toString(), provider);
        assertThat(restored.catalog().versions()).hasSize(2);
        assertThatThrownBy(() -> restored.activate(2, 0)).isInstanceOf(ResponseStatusException.class);
        assertThat(restored.activate(2, 1).active()).isEqualTo(2);
        assertThat(checkpoint).hasContent("original");
        Files.writeString(home.resolve("model-versions/v1/intent.pt"), "corrupted");
        var playground = new ModelPlayground(home.toString(), restored);
        assertThatThrownBy(() -> playground.compare(new ModelPlayground.Query("Mi az ára?", List.of(1))))
                .isInstanceOfSatisfying(ResponseStatusException.class,
                        error -> assertThat(error.getStatusCode().value()).isEqualTo(422));
        assertThatThrownBy(() -> restored.activate(1, 2)).isInstanceOf(ResponseStatusException.class);
        assertThat(checkpoint).hasContent("original");
        verify(servers, never()).start(anyString());
    }

    @Test
    void activeNanochatRejectsBusyOrExternalSwitchAndRollsBackFailedRestart() throws Exception {
        var nanochat = mock(NanochatAIProvider.class);
        when(nanochat.configured()).thenReturn(true);
        var provider = selection(nanochat);
        var checkpoint = Files.writeString(home.resolve("intent.pt"), "original");
        var source = Files.writeString(home.resolve("new.pt"), "replacement");
        var pending = provider.submit(active -> new CompletableFuture<>());
        assertThatThrownBy(() -> provider.installNanochat(source, checkpoint)).isInstanceOf(ResponseStatusException.class);
        pending.complete(null);
        when(servers.externalNanochat()).thenReturn(true, false);
        assertThatThrownBy(() -> provider.installNanochat(source, checkpoint)).isInstanceOf(ResponseStatusException.class);
        when(servers.start("nanochat")).thenThrow(new IllegalStateException("unavailable")).thenReturn(true);
        assertThatThrownBy(() -> provider.installNanochat(source, checkpoint)).isInstanceOf(ResponseStatusException.class);
        assertThat(checkpoint).hasContent("original");
        var previous = provider.current().scope();
        provider.installNanochat(source, checkpoint);
        assertThat(checkpoint).hasContent("replacement");
        assertThat(provider.current().scope()).isNotEqualTo(previous);
    }
}
