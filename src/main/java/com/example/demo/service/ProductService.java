package com.example.demo.service;

import com.example.demo.dto.ProductDto;
import java.util.List;
import java.util.Optional;

public interface ProductService {
    List<ProductDto> getProducts();
    Optional<ProductDto> getProduct(long id);
}
