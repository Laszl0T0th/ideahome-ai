package com.example.demo.service;

import com.example.demo.dto.ProductDto;
import com.example.demo.repository.ProductRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.util.List;
import java.util.Optional;

@Service
@RequiredArgsConstructor
public class ProductServiceImpl implements ProductService {
    private final ProductRepository repository;

    @Override
    @Transactional(readOnly = true)
    public List<ProductDto> getProducts() {
        return repository.findAll(Sort.by("id")).stream().map(ProductDto::from).toList();
    }

    @Override
    @Transactional(readOnly = true)
    public Optional<ProductDto> getProduct(long id) {
        return repository.findById(id).map(ProductDto::from);
    }
}
