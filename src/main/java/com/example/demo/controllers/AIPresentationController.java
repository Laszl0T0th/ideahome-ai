package com.example.demo.controllers;

import com.example.demo.repository.ProductRepository;
import com.example.demo.service.ai.ProviderSelection;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;

@Controller
@RequiredArgsConstructor
public class AIPresentationController {
    private final ProductRepository products;
    private final ProviderSelection selection;

    @GetMapping("/ai-products/presentation")
    public String presentation(Model model) {
        model.addAttribute("count", products.count());
        var current = selection.current();
        model.addAttribute("ai", current.provider());
        model.addAttribute("providerScope", current.scope());
        return "ai-products/presentation";
    }
}
