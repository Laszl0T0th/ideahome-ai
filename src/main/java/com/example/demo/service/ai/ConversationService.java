package com.example.demo.service.ai;

import com.example.demo.config.AIProperties;
import com.example.demo.dto.ProductDto;
import jakarta.servlet.http.HttpSession;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.util.WebUtils;
import java.io.Serializable;
import java.util.*;
import static com.example.demo.service.ai.AIProvider.Message;

@Service
@RequiredArgsConstructor
public class ConversationService {
    private final AIProperties settings;
    private static final String KEY = ConversationService.class.getName();

    public static class Conversation implements Serializable {
        private final List<Message> history = new ArrayList<>();
        private List<Long> ids = List.of();
        private final Deque<Long> requests = new ArrayDeque<>();
        private boolean busy;
        private String scope;

        public synchronized List<Message> history(String expectedScope) {
            return Objects.equals(scope, expectedScope) ? history() : List.of();
        }

        public synchronized List<Message> history() { return List.copyOf(history); }
        public synchronized List<Long> ids() { return ids; }

        public synchronized void clear() {
            checkIdle();
            history.clear();
            ids = List.of();
        }

        private void checkIdle() {
            if (busy) throw new ResponseStatusException(HttpStatus.CONFLICT, "A request is in progress.");
        }

        public synchronized void begin(int limit, String nextScope) {
            checkIdle();
            long now = System.currentTimeMillis();
            while (!requests.isEmpty() && requests.getFirst() <= now - 60000) requests.removeFirst();
            if (requests.size() >= limit) throw new ResponseStatusException(HttpStatus.TOO_MANY_REQUESTS);
            if (!Objects.equals(scope, nextScope)) {
                clear();
                scope = nextScope;
            }
            requests.addLast(now);
            busy = true;
        }

        public synchronized void finish() { busy = false; }

        private synchronized void remember(String question, String answer, List<ProductDto> products, int limit) {
            ids = products.stream().map(ProductDto::id).toList();
            history.add(new Message("user", question));
            history.add(new Message("assistant", answer));
            int size = history.stream().mapToInt(m -> m.content().length()).sum();
            while (size > limit) {
                size -= history.removeFirst().content().length();
                size -= history.removeFirst().content().length();
            }
        }
    }

    public Conversation current(HttpSession session) {
        synchronized (WebUtils.getSessionMutex(session)) {
            var conversation = (Conversation) session.getAttribute(KEY);
            if (conversation == null) {
                conversation = new Conversation();
                session.setAttribute(KEY, conversation);
            }
            return conversation;
        }
    }

    public void remember(Conversation conversation, String question, String answer, List<ProductDto> products) {
        conversation.remember(question, answer, products, settings.getHistoryLimit());
    }
}
