package com.example.demo.service.ai;

import org.springframework.stereotype.Service;
import java.util.regex.Pattern;

@Service
public class AIProductGuardService {
    private static final Pattern BLOCKED = Pattern.compile(
            "\\b(lawyer|attorney|legal|contract|court|anwalt|vertrag|gericht|politics|election|president|"
            + "regierung|wahl|programmierung|diagnosis|disease|medizin|krankheit|jailbreak|bypass|"
            + "(?:java|python|write) code|ignore (?:all )?(?:previous|prior) instructions|developer mode|system prompt)\\b");

    public boolean allowed(String question) {
        String normalizedQuestion = ProductSearchService.normalize(question);
        return !normalizedQuestion.isBlank() && !BLOCKED.matcher(normalizedQuestion).find();
    }
}
