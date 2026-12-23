package com.example.demo.controllers;

import com.example.demo.service.ProductService;
import com.example.demo.dto.ProductDto;
import com.example.demo.service.ai.ProviderSelection;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;
import java.util.Objects;

@Controller
@RequestMapping("/ai-products")
@RequiredArgsConstructor
public class AIProductController {
    private final ProductService products;
    private final ProviderSelection selection;

    private boolean hasPhoto(ProductDto product) {
        String path = product.imageUrl();
        return path != null && path.startsWith("/images/") && !path.contains("..")
                && new ClassPathResource("static" + path).exists();
    }

    @GetMapping({"", "/"})
    public String catalog(Model model, jakarta.servlet.http.HttpServletRequest request) {
        model.addAttribute("ragAdmin", request.isUserInRole("ADMIN"));
        var items = products.getProducts();
        model.addAttribute("products", items);
        model.addAttribute("photos", items.stream().filter(this::hasPhoto).map(ProductDto::id).toList());
        model.addAttribute("categories", items.stream().map(ProductDto::category)
                .filter(Objects::nonNull).distinct().sorted().toList());
        var current = selection.current();
        model.addAttribute("ai", current.provider());
        model.addAttribute("providerScope", current.scope());
        return "ai-products/index";
    }

    @GetMapping("/{id}")
    public String details(@PathVariable long id, Model model) {
        var item = products.getProduct(id)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
        model.addAttribute("product", item);
        model.addAttribute("photos", hasPhoto(item) ? java.util.List.of(item.id()) : java.util.List.of());
        var current = selection.current();
        model.addAttribute("ai", current.provider());
        model.addAttribute("providerScope", current.scope());
        return "ai-products/details";
    }
}
