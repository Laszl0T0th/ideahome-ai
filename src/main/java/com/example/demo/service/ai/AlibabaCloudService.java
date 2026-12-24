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
    public Completion complete(String question, List<ProductDto> products, List<Message> history) {
        if (client == null) throw new IllegalStateException("AI is not configured");
        var messages = CatalogPrompt.messages(question, products, history);
        try {
            var response = client.prompt().messages(messages).call().chatResponse();
            if (response == null || response.getResult() == null) throw new IllegalStateException("Missing model response");
            String answer = response.getResult().getOutput().getText();
            if (answer == null || answer.isBlank()) throw new IllegalStateException("Missing model response");
            var usage = response.getMetadata().getUsage();
            boolean reported = usage != null && usage.getTotalTokens() != null && usage.getTotalTokens() > 0;
            return new Completion(answer, "Cloud · " + model(), reported ? usage.getPromptTokens() : null,
                    reported ? usage.getCompletionTokens() : null);
        } catch (RestClientResponseException ex) {
            throw AIProviderFailure.fromAlibaba(ex, settings.getApiKey(), messages);
        }
    }
}
