package com.example.demo.service.ai.rag;

import com.example.demo.service.ai.RankingSettings;
import lombok.Getter;
import lombok.Setter;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

import java.nio.file.Path;

@Getter @Setter
@Component
@ConfigurationProperties("app.rag")
public class RagProperties {
    private RankingSettings ranking = RankingSettings.DEFAULT;
    private boolean enabled;
    private boolean indexing;
    private boolean multilingual;
    private Path directory = Path.of("models/e5");
    private String model = "intfloat/multilingual-e5-small";
    private int dimensions = 384;
    private String queryPrefix = "query: ";
    private String passagePrefix = "passage: ";
    private double threshold = 0.81;
}
