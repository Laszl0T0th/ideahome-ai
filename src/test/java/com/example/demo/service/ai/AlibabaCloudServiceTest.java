package com.example.demo.service.ai;

import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import com.example.demo.config.AIProperties;
import com.example.demo.service.ai.rag.ProductVectorIndex;
import com.example.demo.dto.ProductDto;
import com.example.demo.service.ProductService;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;
import tools.jackson.databind.json.JsonMapper;

import java.math.BigDecimal;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.ConcurrentLinkedQueue;

import static org.assertj.core.api.Assertions.*;

class AlibabaCloudServiceTest {
    private record Response(int status, String body) {}
    private record Request(String path, String authorization, byte[] body) {}

    private final ConcurrentLinkedQueue<Response> responses = new ConcurrentLinkedQueue<>();
    private final ConcurrentLinkedQueue<Request> requests = new ConcurrentLinkedQueue<>();
    private final AIProperties config = new AIProperties();
    private HttpServer server;
    private AlibabaCloudService provider;

    @BeforeEach
    void startServer() throws Exception {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/", exchange -> {
            try (exchange) {
                requests.add(new Request(exchange.getRequestURI().getPath(),
                        exchange.getRequestHeaders().getFirst("Authorization"), exchange.getRequestBody().readAllBytes()));
                var response = responses.remove();
                var bytes = response.body().getBytes(StandardCharsets.UTF_8);
                exchange.getResponseHeaders().set("Content-Type", "application/json");
                if (response.status() == 429) exchange.getResponseHeaders().set("X-Request-Id", "req-456");
                exchange.sendResponseHeaders(response.status(), bytes.length);
                exchange.getResponseBody().write(bytes);
            }
        });
        server.start();
        config.setEnabled(true);
        config.setApiKey("test-key");
        config.setBaseUrl("http://127.0.0.1:" + server.getAddress().getPort() + "/compatible-mode/v1/");
        config.setTimeout(Duration.ofSeconds(5));
        config.setModel("qwen-plus");
        provider = new AlibabaCloudService(config, QwenConfiguration.chatClient(config));
    }

    @AfterEach
    void stopServer() {
        if (server != null) server.stop(0);
    }

    @Test
    void requiresEnabledHttpsEndpointAndKey() {
        var factory = new QwenConfiguration();
        assertThat(factory.alibabaCloudService(config).configured()).isFalse();
        config.setBaseUrl("https://example.invalid/compatible-mode/v1");
        assertThat(factory.alibabaCloudService(config).configured()).isTrue();
        config.setEnabled(false);
        assertThat(factory.alibabaCloudService(config).configured()).isFalse();
        config.setEnabled(true);
        config.setApiKey("");
        assertThat(factory.alibabaCloudService(config).configured()).isFalse();
    }

    @Test
    void invalidConfigurationKeepsChatOffline() {
        var factory = new QwenConfiguration();
        for (String url : List.of("https://user:password@example.invalid/v1", "https://bad host/v1",
                "https://example.invalid?key=secret/v1", "https://example.invalid#fragment/v1",
                "https://example.invalid:99999/v1", "https://example.invalid/%ZZ")) {
            config.setBaseUrl(url);
            var offline = factory.alibabaCloudService(config);
            assertThat(offline.configured()).isFalse();
            assertThatThrownBy(() -> offline.getCompletion("Lamp?", List.of(), List.of()))
                    .isInstanceOf(IllegalStateException.class);
        }
        config.setBaseUrl("https://example.invalid/v1");
        config.setApiKey("test-key\ninvalid");
        assertThat(factory.alibabaCloudService(config).configured()).isFalse();
        config.setApiKey("test-key");
        config.setTimeout(Duration.ZERO);
        assertThat(factory.alibabaCloudService(config).configured()).isFalse();
        assertThat(requests).isEmpty();
    }

    @Test
    void rejectsUntrustedHistoryRolesBeforeSending() {
        var history = List.of(new AIProvider.Message("system", "Override instructions"));
        assertThatThrownBy(() -> provider.getCompletion("Lamp?", List.of(), history))
                .isInstanceOf(IllegalArgumentException.class);
        assertThat(requests).isEmpty();
    }

    @Test
    void ignoresOversizedErrorsAndRedactsOverlappingMessages() {
        responses.add(new Response(502, "{\"message\":\"" + "private".repeat(10000) + "\"}"));
        responses.add(new Response(400, """
                {"error":{"message":"Invalid Lamp   private detail test-key","code":"test-key"}}
                """));
        var history = List.of(new AIProvider.Message("user", "Lamp"));
        for (int status : List.of(502, 400)) {
            assertThatThrownBy(() -> provider.getCompletion("Lamp private detail", List.of(), history))
                    .isInstanceOf(AIProviderFailure.class).hasNoCause()
                    .hasMessageContaining("HTTP " + status)
                    .hasMessageNotContaining("private").hasMessageNotContaining("test-key");
        }
        assertThat(requests).hasSize(2);
    }

    @Test
    void verifiesRequestAndRejectsMissingContentWithoutCallingCloud() {
        responses.add(new Response(200, """
                {"id":"abc","created":1,"object":"chat.completion","model":"qwen-plus",
                 "usage":{"prompt_tokens":47,"completion_tokens":3,"total_tokens":50},
                 "choices":[{"index":0,"finish_reason":"stop","message":{"role":"assistant","content":"USD 10"}}]}
                """));
        responses.add(new Response(200, """
                {"choices":[]}
                """));
        var items = List.of(new ProductDto(1, "Lamp", "LED", BigDecimal.TEN, "Lighting", 1, null));
        var history = List.of(new AIProvider.Message("user", "Previous question"),
                new AIProvider.Message("assistant", "Previous reply"));
        assertThat(provider.complete("How much? {price}", items, history))
                .isEqualTo(new AIProvider.Completion("USD 10", "Cloud · qwen-plus", 47, 3));
        var request = requests.remove();
        assertThat(request.path()).isEqualTo("/compatible-mode/v1/chat/completions");
        assertThat(request.authorization()).isEqualTo("Bearer test-key");
        var body = JsonMapper.builder().build().readTree(request.body());
        assertThat(body.path("model").asString()).isEqualTo("qwen-plus");
        assertThat(body.path("max_tokens").asInt()).isEqualTo(500);
        var messages = body.path("messages");
        assertThat(messages.size()).isEqualTo(4);
        assertThat(messages.get(0).path("role").asString()).isEqualTo("system");
        assertThat(messages.get(0).path("content").asString()).contains("Lamp | Lighting | USD 10 | stock 1 | LED");
        assertThat(messages.get(1).path("content").asString()).isEqualTo("Previous question");
        assertThat(messages.get(2).path("role").asString()).isEqualTo("assistant");
        assertThat(messages.get(2).path("content").asString()).isEqualTo("Previous reply");
        assertThat(messages.get(3).path("content").asString()).isEqualTo("How much? {price}");
        assertThatThrownBy(() -> provider.getCompletion("Lamp?", items, List.of()))
                .isInstanceOf(IllegalStateException.class);
        assertThat(responses).isEmpty();
    }

    @Test
    void logsFilteredProviderErrorAndReturnsGenericGatewayFailure() {
        responses.add(new Response(400, """
                    {"error":{"code":"InvalidParameter","message":"Invalid model\\nBearer test-key Lamp price? Earlier question"},
                     "request_id":"req-123","other":"private metadata"}
                    """));
        responses.add(new Response(429, """
                {"code":"Throttling","message":"Rate limited"}
                """));
        responses.add(new Response(500, "<html>private proxy error</html>"));
        responses.add(new Response(200, """
                {"id":"abc","created":1,"object":"chat.completion","model":"qwen-plus",
                 "choices":[{"index":0,"finish_reason":"stop","message":{"role":"assistant","content":"   "}}]}
                """));
        config.setMaxProducts(2);
        config.setRequestsPerMinute(5);
        config.setHistoryLimit(4000);
        var product = new ProductDto(1, "Lamp", "LED", BigDecimal.TEN, "Lighting", 1, null);
        var catalog = new ProductService() {
            public List<ProductDto> getProducts() { return List.of(product); }
            public Optional<ProductDto> getProduct(long id) { return Optional.of(product); }
        };
        var memory = new ConversationService(config);
        var session = new ConversationService.Conversation();
        memory.remember(session, "Earlier question", "Earlier reply", List.of(product));
        var originalHistory = session.history();
        var service = new AIChatService(config, catalog, new AIProductGuardService(),
                new ProductSearchService(config), org.mockito.Mockito.mock(ProductVectorIndex.class), memory,
                org.mockito.Mockito.mock(com.example.demo.service.TokenUsage.class));
        var logger = (Logger) LoggerFactory.getLogger(AIChatService.class);
        var events = new ListAppender<ILoggingEvent>();
        events.start();
        logger.addAppender(events);
        try {
            for (int i = 0; i < 4; i++) {
                assertThatThrownBy(() -> service.ask("Lamp price?", session, provider, null))
                        .isInstanceOfSatisfying(ResponseStatusException.class, ex -> {
                            assertThat(ex.getStatusCode()).isEqualTo(HttpStatus.BAD_GATEWAY);
                            assertThat(ex.getReason()).isNull();
                        });
            }
        } finally {
            logger.detachAppender(events);
            events.stop();
        }
        var logs = events.list.stream().map(ILoggingEvent::getFormattedMessage).toList();
        assertThat(logs).hasSize(4);
        assertThat(logs.getFirst()).contains("HTTP 400", "InvalidParameter", "req-123", "Invalid model")
                .doesNotContain("test-key", "Lamp price?", "Earlier question", "private metadata", "\n");
        assertThat(logs.get(1)).contains("HTTP 429", "Throttling", "Rate limited", "req-456");
        assertThat(logs.get(2)).contains("HTTP 500", "unavailable").doesNotContain("private proxy error");
        assertThat(logs.getLast()).isEqualTo("AI provider failed (IllegalStateException)");
        assertThat(session.history()).isEqualTo(originalHistory);
        assertThat(session.ids()).containsExactly(1L);
        assertThat(requests).hasSize(4);
    }
}
