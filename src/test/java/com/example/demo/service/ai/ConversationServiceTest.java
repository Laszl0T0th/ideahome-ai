package com.example.demo.service.ai;

import com.example.demo.config.AIProperties;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

import java.util.List;

import static org.assertj.core.api.Assertions.*;

class ConversationServiceTest {
    @Test
    void clearingHistoryRespectsInFlightRequestAndDoesNotResetRateLimit() {
        var conversation = new ConversationService.Conversation();
        conversation.begin(1, "local");
        assertThatThrownBy(conversation::clear).isInstanceOfSatisfying(ResponseStatusException.class,
                ex -> assertThat(ex.getStatusCode()).isEqualTo(HttpStatus.CONFLICT));
        assertThatThrownBy(() -> conversation.begin(1, "local")).isInstanceOfSatisfying(ResponseStatusException.class,
                ex -> assertThat(ex.getStatusCode()).isEqualTo(HttpStatus.CONFLICT));
        conversation.finish();
        conversation.clear();
        assertThatThrownBy(() -> conversation.begin(1, "local")).isInstanceOfSatisfying(ResponseStatusException.class,
                ex -> assertThat(ex.getStatusCode()).isEqualTo(HttpStatus.TOO_MANY_REQUESTS));
    }

    @Test
    void historyLimitEvictsOnlyCompleteTurns() {
        var config = new AIProperties();
        config.setHistoryLimit(100);
        var memory = new ConversationService(config);
        var conversation = new ConversationService.Conversation();
        memory.remember(conversation, "First?", "a".repeat(90), List.of());
        memory.remember(conversation, "Next?", "Reply", List.of());
        assertThat(conversation.history()).containsExactly(
                new AIProvider.Message("user", "Next?"), new AIProvider.Message("assistant", "Reply"));
    }
}
