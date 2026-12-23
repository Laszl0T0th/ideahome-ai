package com.example.demo.service.ai;

import com.example.demo.dto.ProductDto;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

import java.time.Duration;
import java.util.List;

@Component
@Profile("ollama & !local-ai & !nanochat")
final class OllamaAIProvider implements AIProvider {
    private record Request(String model, List<Message> messages, boolean stream, Options options) {}
    private record Options(int num_predict, int num_ctx) {}
    private record Reply(Message message) {}

    private final String model;
    private final RestClient client;

    OllamaAIProvider(@Value("${app.ollama.model:qwen2.5:3b}") String model,
                     @Value("${app.ollama.port:11434}") int port) {
        if (port < 1 || port > 65535 || model.isBlank() || model.toLowerCase(java.util.Locale.ROOT).contains("cloud")) {
            throw new IllegalArgumentException("Invalid local Ollama model or port");
        }
        this.model = model;
        client = LocalModelClient.create(port, Duration.ofSeconds(90));
    }

    @Override public boolean configured() { return true; }
    @Override public String model() { return model; }

    @Override
    public String dataNotice() {
        return "Messages and matching product details go to the local Ollama server. Avoid personal information.";
    }

    @Override
    public String getCompletion(String question, List<ProductDto> products, List<Message> history) {
        var messages = CatalogPrompt.messages(question, products, history).stream()
                .map(m -> new Message(m.getMessageType().getValue(), m.getText())).toList();
        var reply = client.post().uri("/api/chat")
                .body(new Request(model, messages, false, new Options(500, 4096)))
                .retrieve().body(Reply.class);
        if (reply == null || reply.message() == null || !"assistant".equals(reply.message().role())
                || reply.message().content() == null || reply.message().content().isBlank()) {
            throw new IllegalStateException("Missing Ollama answer");
        }
        return reply.message().content();
    }
}
