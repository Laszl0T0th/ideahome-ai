package com.example.demo.controllers;

import com.example.demo.dto.ChatRequest;
import com.example.demo.dto.ChatResponse;
import com.example.demo.service.ai.*;
import jakarta.servlet.http.HttpSession;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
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
    private final AIProvider provider;

    public record Status(boolean configured, String model) {}

    @GetMapping("/status")
    public Status status() {
        return new Status(provider.configured(), provider.model());
    }

    @PostMapping("/chat")
    public CompletableFuture<ChatResponse> chat(@Valid @RequestBody ChatRequest request, HttpSession session) {
        return chat.ask(request.message().strip(), conversations.current(session));
    }

    @GetMapping("/chat/history")
    public List<AIProvider.Message> history(HttpSession session) {
        return conversations.current(session).history();
    }

    @DeleteMapping("/chat/history")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void clear(HttpSession session) {
        conversations.current(session).clear();
    }
}
