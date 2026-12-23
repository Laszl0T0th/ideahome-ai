package com.example.demo.service.ai;

import com.example.demo.dto.ProductDto;
import java.util.List;

public interface AIProvider {
    record Message(String role, String content) implements java.io.Serializable {}
    default AIProvider forRequest() { return this; }
    boolean configured();
    String model();
    default String dataNotice() { return "Avoid personal information."; }
    String getCompletion(String question, List<ProductDto> products, List<Message> history);
}
