package com.example.demo.controllers;

import com.example.demo.dto.ChatRequest;
import com.example.demo.dto.ChatResponse;
import com.example.demo.service.ai.*;
import jakarta.servlet.http.HttpSession;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;
import java.util.List;
import java.util.concurrent.CompletableFuture;

@RestController
@RequestMapping("/api/ai")
@RequiredArgsConstructor
public class AIChatController {
    private final AIChatService chat;
    private final ConversationService conversations;
    private final ProviderSelection selection;

    public record Status(boolean configured, String model, String scope) {}

    @GetMapping("/status")
    public Status status() {
        var current = selection.current();
        return new Status(current.provider().configured(), current.provider().model(), current.scope());
    }

    @PostMapping("/chat")
    public CompletableFuture<ChatResponse> chat(@Valid @RequestBody ChatRequest request, HttpSession session,
            @RequestHeader(value = "X-Provider-Scope", required = false) String scope) {
        return selection.submit(current -> {
            if ((scope != null && !current.scope().equals(scope))
                    || (scope == null && current.option().id().equals("cloud") && !current.scope().equals("cloud"))) {
                throw new ResponseStatusException(HttpStatus.PRECONDITION_FAILED);
            }
            return chat.ask(request.message().strip(), conversations.current(session),
                    current.provider().forRequest(), current.scope());
        });
    }

    @GetMapping("/chat/history")
    public List<AIProvider.Message> history(HttpSession session) {
        return conversations.current(session).history(selection.current().scope());
    }

    @DeleteMapping("/chat/history")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void clear(HttpSession session) {
        conversations.current(session).clear();
    }
}
