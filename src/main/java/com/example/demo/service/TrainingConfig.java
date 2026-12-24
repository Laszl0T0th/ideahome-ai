package com.example.demo.service;

import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

import java.util.Set;

public record TrainingConfig(Integer steps, Double learningRate, Integer batchSize, Integer seed,
                             Integer layers, Integer heads, Integer embedding, Integer context,
                             String device, String precision) {
    public TrainingConfig {
        if (steps == null) steps = 100;
        if (learningRate == null) learningRate = 0.002;
        if (batchSize == null) batchSize = 0;
        if (seed == null) seed = 42;
        if (layers == null) layers = 2;
        if (heads == null) heads = 2;
        if (embedding == null) embedding = 128;
        if (context == null) context = 16;
        if (device == null) device = "cuda";
        if (precision == null) precision = "float32";
    }

    public void validate() {
        if (steps < 10 || steps > 2000 || !Double.isFinite(learningRate)
                || learningRate < 0.00001 || learningRate > 0.01
                || batchSize < 0 || batchSize > 512 || seed < 0
                || layers < 1 || layers > 4 || !Set.of(1, 2, 4, 8).contains(heads)
                || !Set.of(64, 128, 256).contains(embedding) || !Set.of(8, 12, 16).contains(context)
                || !Set.of("cuda", "cpu").contains(device) || !Set.of("float32", "bfloat16").contains(precision)
                || (device.equals("cpu") && !precision.equals("float32"))) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        }
    }
}
