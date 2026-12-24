package com.example.demo.service.ai;

import com.example.demo.dto.ProductDto;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.core.env.MapPropertySource;
import tools.jackson.databind.json.JsonMapper;

import java.math.BigDecimal;
import java.net.InetSocketAddress;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.*;

class OllamaAIProviderTest {
    private final List<ProductDto> products = List.of(
            new ProductDto(1, "Lamp", "LED", BigDecimal.TEN, "Lighting", 2, ""));

    @Test
    void profileSendsCatalogAndHistoryOnlyToLocalServer() throws Exception {
        var server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        var authorization = new AtomicReference<String>();
        var body = new AtomicReference<byte[]>();
        var response = new AtomicReference<>("""
                {"message":{"role":"assistant","content":"10 USD"},"done":true,"prompt_eval_count":65,"eval_count":4}
                """);
        server.createContext("/api/chat", exchange -> {
            try (exchange) {
                authorization.set(exchange.getRequestHeaders().getFirst("Authorization"));
                body.set(exchange.getRequestBody().readAllBytes());
                byte[] bytes = response.get().getBytes(java.nio.charset.StandardCharsets.UTF_8);
                exchange.getResponseHeaders().set("Content-Type", "application/json");
                exchange.sendResponseHeaders(200, bytes.length);
                exchange.getResponseBody().write(bytes);
            }
        });
        server.createContext("/api/tags", exchange -> {
            try (exchange) {
                var bytes = """
                        {"models":[{"name":"qwen2.5:1.5b","capabilities":["completion"]},
                                   {"name":"qwen2.5:3b","capabilities":["completion"]},
                                   {"name":"embed","capabilities":["embedding"]},
                                   {"name":"alias","remote_host":"remote","capabilities":["completion"]},
                                   {"name":"large:cloud","capabilities":["completion"]}]}
                        """.getBytes(java.nio.charset.StandardCharsets.UTF_8);
                exchange.getResponseHeaders().set("Content-Type", "application/json");
                exchange.sendResponseHeaders(200, bytes.length);
                exchange.getResponseBody().write(bytes);
            }
        });
        server.start();
        try (var context = new AnnotationConfigApplicationContext()) {
            context.getEnvironment().setActiveProfiles("ollama");
            context.getEnvironment().getPropertySources().addFirst(new MapPropertySource("test", Map.of(
                    "app.ollama.port", server.getAddress().getPort(), "app.ollama.model", "qwen2.5:1.5b")));
            context.register(QwenConfiguration.class, LocalAIProvider.class, OllamaAIProvider.class);
            context.refresh();
            var provider = context.getBean(AIProvider.class);
            assertThat(provider).isInstanceOf(OllamaAIProvider.class);
            assertThat(provider.getCompletion("Ár?", products, List.of(new AIProvider.Message("user", "LED?"),
                    new AIProvider.Message("assistant", "Lamp")))).isEqualTo("10 USD");
            assertThat(authorization.get()).isNull();
            var json = JsonMapper.builder().build().readTree(body.get());
            assertThat(json.path("model").asString()).isEqualTo("qwen2.5:1.5b");
            assertThat(json.path("stream").asBoolean()).isFalse();
            assertThat(json.at("/messages/0/content").asString()).contains("Lamp", "USD 10");
            assertThat(json.at("/messages/1/content").asString()).isEqualTo("LED?");
            assertThat(json.at("/messages/2/role").asString()).isEqualTo("assistant");
            assertThat(json.at("/messages/3/content").asString()).isEqualTo("Ár?");
            var ollama = (OllamaAIProvider) provider;
            var pending = provider.forRequest();
            assertThat(ollama.installedModels()).containsExactly("qwen2.5:1.5b", "qwen2.5:3b");
            assertThat(ollama.select("alias")).isFalse();
            assertThat(ollama.select("qwen2.5:3b")).isTrue();
            assertThat(pending.complete("Ár?", products, List.of()))
                    .isEqualTo(new AIProvider.Completion("10 USD", "Ollama · qwen2.5:1.5b", 65, 4));
            assertThat(JsonMapper.builder().build().readTree(body.get()).path("model").asString()).isEqualTo("qwen2.5:1.5b");
            provider.getCompletion("Ár?", products, List.of());
            assertThat(JsonMapper.builder().build().readTree(body.get()).path("model").asString()).isEqualTo("qwen2.5:3b");
            response.set("{}");
            assertThatIllegalStateException().isThrownBy(() -> provider.getCompletion("Ár?", products, List.of()));
        } finally {
            server.stop(0);
        }
    }

    @Test
    @EnabledIfSystemProperty(named = "ollama.smoke", matches = "true")
    void realLocalCatalogAnswer() {
        var servers = new LocalModelServers(System.getProperty("app.research.home", "../ai-research"), 11434);
        try {
            servers.start("ollama");
            var provider = new OllamaAIProvider(System.getProperty("ollama.model", "qwen2.5:3b"), 11434);
            var completion = provider.complete("Hány USD a Lamp ára? Csak számmal válaszolj.", products, List.of());
            String answer = completion.text();
            assertThat(completion.input()).isPositive();
            assertThat(completion.output()).isPositive();
            assertThat(answer).contains("10");
        } finally {
            servers.close();
        }
    }
}
