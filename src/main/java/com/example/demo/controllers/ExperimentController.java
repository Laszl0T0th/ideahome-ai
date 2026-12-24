package com.example.demo.controllers;

import com.example.demo.service.ExperimentHistory;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/admin/research/experiments")
public class ExperimentController {
    private final ExperimentHistory history;

    public ExperimentController(ExperimentHistory history) {
        this.history = history;
    }

    @GetMapping
    public List<ExperimentHistory.Run> list() {
        return history.list();
    }

    @GetMapping("/{id}/losses")
    public double[] losses(@PathVariable UUID id) {
        return history.losses(id);
    }
}
