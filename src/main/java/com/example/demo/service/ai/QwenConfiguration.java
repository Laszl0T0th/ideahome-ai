package com.example.demo.service.ai;

import com.example.demo.config.AIProperties;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.openai.OpenAiChatModel;
import org.springframework.ai.openai.OpenAiChatOptions;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;

import java.net.URI;
import java.time.Duration;

@Configuration(proxyBeanMethods = false)
class QwenConfiguration {
    @Bean
    @Profile("!local-ai & !ollama & !nanochat")
    AlibabaCloudService alibabaCloudService(AIProperties settings) {
        String key = settings.getApiKey();
        boolean configured = settings.isEnabled() && key != null && key.matches("[!-~]+")
                && validEndpoint(settings.getBaseUrl()) && validTimeout(settings.getTimeout());
        return new AlibabaCloudService(settings, configured ? chatClient(settings) : null);
    }

    private static boolean validEndpoint(String value) {
        if (value == null) return false;
        try {
            var uri = URI.create(value);
            return "https".equalsIgnoreCase(uri.getScheme()) && uri.getHost() != null
                    && uri.getUserInfo() == null && uri.getQuery() == null && uri.getFragment() == null
                    && uri.getPort() != 0 && uri.getPort() <= 65535
                    && !uri.getRawPath().isEmpty();
        } catch (IllegalArgumentException ignored) {
            return false;
        }
    }

    // OkHttp stores timeouts as integer milliseconds. Zero would disable the timeout.
    private static boolean validTimeout(Duration timeout) {
        return timeout != null && timeout.compareTo(Duration.ofMillis(1)) >= 0
                && timeout.compareTo(Duration.ofMillis(Integer.MAX_VALUE)) <= 0;
    }

    static ChatClient chatClient(AIProperties settings) {
        var options = OpenAiChatOptions.builder()
                .baseUrl(settings.getBaseUrl().replaceFirst("/+$", ""))
                .apiKey(settings.getApiKey())
                .model(settings.getModel())
                .timeout(settings.getTimeout())
                .maxRetries(0)
                .maxTokens(500)
                .build();
        return ChatClient.create(OpenAiChatModel.builder()
                .options(options)
                .httpClientBuilderCustomizer(builder -> builder.interceptor(AIProviderFailure::checkResponse))
                .build());
    }
}
