package com.example.demo.controllers;

import com.example.demo.repository.ProductRepository;
import com.example.demo.service.ai.AIProvider;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;

@Controller
@RequiredArgsConstructor
public class AIPresentationController {
    private final ProductRepository products;
    private final AIProvider provider;

    @GetMapping("/ai-products/presentation")
    public String presentation(Model model) {
        model.addAttribute("count", products.count());
        model.addAttribute("ai", provider);
        return "ai-products/presentation";
    }
}
