package com.example.demo.service.ai;

import com.example.demo.config.AIProperties;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.net.InetAddress;
import java.net.ServerSocket;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.CompletableFuture;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

class ProviderSelectionTest {
    @Test
    void previousServerDrainsBeforeStopEvenIfRequestFails() {
        var servers = mock(LocalModelServers.class);
        var ollama = mock(OllamaAIProvider.class);
        when(ollama.configured()).thenReturn(true);
        var selection = new ProviderSelection(ollama, new AIProperties(), new QwenConfiguration(),
                servers, "qwen2.5:3b", 11434);
        var first = selection.submit(active -> new CompletableFuture<>());
        var last = selection.submit(active -> new CompletableFuture<>());
        assertThat(selection.select("local-ai")).isTrue();
        first.complete(null);
        verify(servers, never()).stop("ollama");
        last.completeExceptionally(new IllegalStateException());
        verify(servers).stop("ollama");
    }

    @Test
    void failedSwitchKeepsPreviousProviderAndStopsOnlyTheNewChild() {
        var servers = mock(LocalModelServers.class);
        var ollama = mock(OllamaAIProvider.class);
        when(ollama.configured()).thenReturn(true);
        when(ollama.model()).thenReturn("missing");
        when(ollama.installedModels()).thenReturn(List.of());
        var selection = new ProviderSelection(ollama, new AIProperties(), new QwenConfiguration(),
                servers, "qwen2.5:3b", 11434);
        selection.select("local-ai");
        var previous = selection.current();
        clearInvocations(servers);
        when(servers.start("ollama")).thenReturn(true);
        assertThat(selection.select("ollama")).isFalse();
        assertThat(selection.current()).isSameAs(previous);
        verify(servers).stop("ollama");
        verify(servers, never()).stop("local-ai");
    }

    @Test
    void externalListenerIsNeverOwnedOrStopped(@TempDir Path home) throws Exception {
        try (var external = new ServerSocket(0, 10, InetAddress.getByName("127.0.0.1"))) {
            var servers = new LocalModelServers(home.toString(), external.getLocalPort());
            assertThat(servers.start("ollama")).isFalse();
            servers.stop("ollama");
            servers.close();
            assertThat(servers.status("ollama")).startsWith("External server");
        }
    }
}
