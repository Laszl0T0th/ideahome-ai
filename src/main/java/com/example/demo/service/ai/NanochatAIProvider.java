package com.example.demo.service.ai;

import com.example.demo.dto.ProductDto;
import com.example.demo.service.TokenUsage;
import org.springframework.context.annotation.Profile;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.stream.Collectors;

/** Experimental Hungarian intent classifier. Catalog facts always come from Java. */
@Component
@Profile("nanochat & !local-ai")
final class NanochatAIProvider implements AIProvider {
    private record Prediction(String intent, Integer tokens, Integer version) {}
    private final RestClient client = LocalModelClient.create(11435, Duration.ofSeconds(5));

    @Override public boolean configured() { return true; }
    @Override public String model() { return "nanochat-hu-intent"; }

    @Override
    public String dataNotice() {
        return "Experimental Hungarian price and stock classifier. Only the current question goes to the local model.";
    }

    @Override
    public Completion complete(String question, List<ProductDto> products, List<Message> history) {
        var prediction = client.post().uri("/intent").contentType(MediaType.TEXT_PLAIN)
                .body(question.getBytes(StandardCharsets.UTF_8)).retrieve().body(Prediction.class);
        if (prediction == null) throw new IllegalStateException("Missing intent");
        String answer = switch (prediction.intent()) {
            case "price" -> products.stream().map(p -> p.name() + " — " + p.price() + " USD")
                    .collect(Collectors.joining("\n"));
            case "stock" -> products.stream().map(p -> p.name() + " — " + p.stock() + " db")
                    .collect(Collectors.joining("\n"));
            case "other" -> "Egy termék áráról vagy készletéről kérdezz.";
            default -> throw new IllegalStateException("Invalid intent");
        };
        return new Completion(answer, TokenUsage.nanochat(prediction.version()), prediction.tokens(), 0);
    }
}
