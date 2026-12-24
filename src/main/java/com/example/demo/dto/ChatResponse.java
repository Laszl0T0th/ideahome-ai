package com.example.demo.dto;

import java.util.List;

public record ChatResponse(String message, String model, List<ProductDto> products,
                           Integer inputTokens, Integer outputTokens) {}
