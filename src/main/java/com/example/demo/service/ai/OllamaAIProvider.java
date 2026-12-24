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
public final class OllamaAIProvider implements AIProvider {
    private record Request(String model, List<Message> messages, boolean stream, Options options) {}
    private record Options(int num_predict, int num_ctx) {}
    private record Reply(Message message, Integer prompt_eval_count, Integer eval_count) {}

    private record Tags(List<Tag> models) {}
    private record Tag(String name, List<String> capabilities, String remote_model, String remote_host) {
        boolean localChat() {
            return name != null && !name.isBlank() && !name.toLowerCase(java.util.Locale.ROOT).contains("cloud")
                    && (remote_model == null || remote_model.isBlank())
                    && (remote_host == null || remote_host.isBlank())
                    && capabilities != null && capabilities.contains("completion");
        }
    }

    private volatile Selected selected;
    private final RestClient registry;
    private final RestClient client;

    OllamaAIProvider(@Value("${app.ollama.model:qwen2.5:3b}") String model,
                     @Value("${app.ollama.port:11434}") int port) {
        if (port < 1 || port > 65535 || model.isBlank() || model.toLowerCase(java.util.Locale.ROOT).contains("cloud")) {
            throw new IllegalArgumentException("Invalid local Ollama model or port");
        }
        client = LocalModelClient.create(port, Duration.ofSeconds(90));
        registry = LocalModelClient.create(port, Duration.ofSeconds(3));
        selected = new Selected(model, client);
    }

    @Override public boolean configured() { return true; }
    @Override public String model() { return selected.model(); }
    @Override public AIProvider forRequest() { return selected; }

    public List<String> installedModels() {
        var tags = registry.get().uri("/api/tags").retrieve().body(Tags.class);
        if (tags == null || tags.models() == null) {
            throw new org.springframework.web.client.RestClientException("Missing Ollama model list");
        }
        return tags.models().stream().filter(Tag::localChat).map(Tag::name).distinct().sorted().toList();
    }

    public boolean select(String name) {
        if (!installedModels().contains(name)) return false;
        selected = new Selected(name, client);
        return true;
    }

    @Override
    public String dataNotice() {
        return "Messages and matching product details go to the local Ollama server. Avoid personal information.";
    }

    @Override
    public Completion complete(String question, List<ProductDto> products, List<Message> history) {
        return selected.complete(question, products, history);
    }

    private record Selected(String model, RestClient client) implements AIProvider {
        @Override public boolean configured() { return true; }

        @Override
        public Completion complete(String question, List<ProductDto> products, List<Message> history) {
            var messages = CatalogPrompt.messages(question, products, history).stream()
                    .map(m -> new Message(m.getMessageType().getValue(), m.getText())).toList();
            var reply = client.post().uri("/api/chat")
                    .body(new Request(model, messages, false, new Options(500, 4096)))
                    .retrieve().body(Reply.class);
            if (reply == null || reply.message() == null || !"assistant".equals(reply.message().role())
                    || reply.message().content() == null || reply.message().content().isBlank()) {
                throw new IllegalStateException("Missing Ollama answer");
            }
            return new Completion(reply.message().content(), "Ollama · " + model,
                    reply.prompt_eval_count(), reply.eval_count());
        }
    }
}
