package com.example.demo.controllers;

import com.example.demo.service.TrainingDataset;
import com.example.demo.service.TrainingDataset.Snapshot;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/admin/research/dataset")
public class DatasetController {
    private final TrainingDataset dataset;

    public DatasetController(TrainingDataset dataset) {
        this.dataset = dataset;
    }

    @GetMapping
    public Snapshot load(@RequestParam(required = false) Long version) {
        return dataset.load(version);
    }

    @PostMapping
    public Snapshot save(@RequestBody Snapshot draft) {
        return dataset.save(draft);
    }
}
