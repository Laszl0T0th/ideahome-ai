package com.example.demo.service.ai;

import com.example.demo.config.AIProperties;
import com.example.demo.dto.ProductDto;
import org.jspecify.annotations.Nullable;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.web.client.RestClientResponseException;

import java.util.List;

class AlibabaCloudService implements AIProvider {
    private final AIProperties settings;
    private final @Nullable ChatClient client;

    AlibabaCloudService(AIProperties settings, @Nullable ChatClient client) {
        this.settings = settings;
        this.client = client;
    }

    @Override
    public boolean configured() {
        return client != null;
    }

    @Override
    public String model() {
        return settings.getModel();
    }

    @Override
    public String dataNotice() {
        return "Messages and matching product details go to Alibaba Cloud. Avoid personal information.";
    }

    @Override
    public String getCompletion(String question, List<ProductDto> products, List<Message> history) {
        if (client == null) throw new IllegalStateException("AI is not configured");
        var messages = CatalogPrompt.messages(question, products, history);
        try {
            String answer = client.prompt().messages(messages).call().content();
            if (answer == null || answer.isBlank()) throw new IllegalStateException("Missing model response");
            return answer;
        } catch (RestClientResponseException ex) {
            throw AIProviderFailure.fromAlibaba(ex, settings.getApiKey(), messages);
        }
    }
}
