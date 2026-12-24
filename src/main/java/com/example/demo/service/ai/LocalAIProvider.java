package com.example.demo.service.ai;

import com.example.demo.dto.ProductDto;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.stream.Collectors;

@Component
@Profile("local-ai")
class LocalAIProvider implements AIProvider {
    @Override
    public boolean configured() {
        return true;
    }

    @Override
    public String model() {
        return "local-mock";
    }

    @Override
    public String dataNotice() {
        return "Offline test response from the catalog.";
    }

    @Override
    public Completion complete(String question, List<ProductDto> products, List<Message> history) {
        String text = products.stream()
                .map(p -> "%s (%s) — USD %s, stock: %d".formatted(p.name(), p.category(), p.price(), p.stock()))
                .collect(Collectors.joining("\n", "[Local test]\n", ""));
        return new Completion(text, null, null, null);
    }
}
