package com.example.demo.dto;

import com.example.demo.models.Product;
import java.math.BigDecimal;

public record ProductDto(long id, String name, String description, BigDecimal price,
                         String category, int stock, String imageUrl) {
    public static ProductDto from(Product p) {
        return new ProductDto(p.getId(), p.getName(), p.getDescription(), p.getPrice(),
                p.getCategory(), p.getStock(), p.getImageUrl());
    }
}
