package com.example.demo.service.ai;

import com.example.demo.config.AIProperties;
import com.example.demo.dto.ChatResponse;
import com.example.demo.service.ProductService;
import com.example.demo.service.TokenUsage;
import com.example.demo.service.ai.rag.ProductVectorIndex;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpStatus;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;
import java.util.List;
import java.util.concurrent.CompletableFuture;

@Service
@RequiredArgsConstructor
@Slf4j
public class AIChatService {
    private final AIProperties settings;
    private final ProductService products;
    private final AIProductGuardService guard;
    private final ProductSearchService search;
    private final ProductVectorIndex index;
    private final ConversationService conversations;
    private final TokenUsage usage;

    @Async
    public CompletableFuture<ChatResponse> ask(String question, ConversationService.Conversation conversation,
                                               AIProvider selected, String scope) {
        if (!selected.configured()) throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE);
        conversation.begin(settings.getRequestsPerMinute(), scope);
        try {
            if (!guard.allowed(question)) {
                return reply(selected, "Please ask about products in this catalog.");
            }
            var relevant = search.find(question, products.getProducts(), conversation.ids(), index::scores);
            if (relevant.isEmpty()) return reply(selected, "No matching products. Try a product name or category.");
            AIProvider.Completion result;
            try {
                result = selected.complete(question, relevant, conversation.history());
            } catch (AIProviderFailure failure) {
                log.warn("{}", failure.getMessage());
                throw new ResponseStatusException(HttpStatus.BAD_GATEWAY);
            } catch (RuntimeException ex) {
                log.warn("AI provider failed ({})", ex.getClass().getSimpleName());
                throw new ResponseStatusException(HttpStatus.BAD_GATEWAY);
            }
            if (result.usageModel() != null) {
                usage.record(result.usageModel(), "Chat", result.input(), result.output());
            }
            conversations.remember(conversation, question, result.text(), relevant);
            return CompletableFuture.completedFuture(new ChatResponse(result.text(), selected.model(), relevant,
                    result.input(), result.output()));
        } finally {
            conversation.finish();
        }
    }

    private CompletableFuture<ChatResponse> reply(AIProvider provider, String text) {
        return CompletableFuture.completedFuture(new ChatResponse(text, provider.model(), List.of(), null, null));
    }
}
