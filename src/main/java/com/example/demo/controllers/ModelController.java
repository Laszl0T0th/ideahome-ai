package com.example.demo.controllers;

import com.example.demo.service.ModelLibrary;
import com.example.demo.service.ModelPlayground;
import com.example.demo.service.TokenUsage;
import org.springframework.web.bind.annotation.*;

import java.io.IOException;

@RestController
@RequestMapping("/admin/research/models")
public class ModelController {
    private final ModelLibrary models;
    private final ModelPlayground playground;
    private final TokenUsage usage;

    public ModelController(ModelLibrary models, ModelPlayground playground, TokenUsage usage) {
        this.usage = usage;
        this.playground = playground;
        this.models = models;
    }

    @GetMapping
    public ModelLibrary.Catalog catalog() throws IOException {
        return models.catalog();
    }

    @PostMapping("/playground")
    public ModelPlayground.Result[] compare(@RequestBody ModelPlayground.Query query) {
        var results = playground.compare(query);
        for (var result : results) {
            // One word token per retained word, plus the final classification position.
            usage.record(TokenUsage.nanochat(result.version()), "Playground", result.used() + 1, 0);
        }
        return results;
    }

    @PostMapping("/{version}/activate")
    public ModelLibrary.Catalog activate(@PathVariable int version, @RequestParam int expected) throws IOException {
        return models.activate(version, expected);
    }
}
