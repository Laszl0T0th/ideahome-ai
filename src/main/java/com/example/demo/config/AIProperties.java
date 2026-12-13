package com.example.demo.config;

import jakarta.validation.constraints.*;
import lombok.Getter;
import lombok.Setter;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;
import org.springframework.validation.annotation.Validated;
import java.time.Duration;

@Component
@ConfigurationProperties("app.ai")
@Validated
@Getter @Setter
public class AIProperties {
    private boolean enabled;
    private String baseUrl;
    private String apiKey;
    @NotBlank private String model;
    @NotNull private Duration timeout;
    @Min(1) @Max(10) private int maxProducts;
    @Min(100) @Max(20000) private int historyLimit;
    @Min(1) private int requestsPerMinute;
}
