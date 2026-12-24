package com.example.demo.service.ai;

import com.example.demo.dto.ProductDto;
import java.util.List;

public interface AIProvider {
    record Message(String role, String content) implements java.io.Serializable {}
    default AIProvider forRequest() { return this; }
    boolean configured();
    String model();
    default String dataNotice() { return "Avoid personal information."; }
    record Completion(String text, String usageModel, Integer input, Integer output) {}

    Completion complete(String question, List<ProductDto> products, List<Message> history);

    default String getCompletion(String question, List<ProductDto> products, List<Message> history) {
        return complete(question, products, history).text();
    }
}
