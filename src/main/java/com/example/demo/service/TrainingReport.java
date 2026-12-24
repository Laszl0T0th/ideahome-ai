package com.example.demo.service;

import java.util.List;

public record TrainingReport(String recorded, List<Double> losses, long parameters, int examples,
                             int checks, int correct, double peakMiB, Long datasetVersion, TrainingConfig config,
                             String runId, Long elapsedMs) {}
