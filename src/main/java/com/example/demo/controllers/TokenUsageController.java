package com.example.demo.controllers;

import com.example.demo.service.TokenUsage;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequiredArgsConstructor
public class TokenUsageController {
    private final TokenUsage usage;

    @GetMapping("/admin/research/tokens")
    public TokenUsage.Snapshot usage() {
        return usage.snapshot();
    }
}
