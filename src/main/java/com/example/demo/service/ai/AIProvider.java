package com.example.demo.service.ai;

import com.example.demo.dto.ProductDto;
import java.util.List;

public interface AIProvider {
    record Message(String role, String content) implements java.io.Serializable {}
    boolean configured();
    String model();
    String getCompletion(String question, List<ProductDto> products, List<Message> history);
}
