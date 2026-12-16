package com.example.demo.service.ai;

import okhttp3.Interceptor;
import okhttp3.Response;
import org.springframework.ai.chat.messages.Message;
import org.springframework.http.HttpHeaders;
import org.springframework.web.client.RestClientResponseException;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.io.IOException;
import java.util.Comparator;
import java.util.List;
import java.util.regex.Pattern;

/** Only the filtered diagnostic is retained. The original HTTP exception includes the response body. */
final class AIProviderFailure extends RuntimeException {
    private static final JsonMapper JSON = JsonMapper.builder().build();
    private static final int MAX_ERROR_BYTES = 64 * 1024;
    private static final Pattern SECRETS = Pattern.compile(
            "(?i)\\b(?:bearer\\s+|(?:api[_-]?key|token|password)\\s*[:=]\\s*)\\S+|\\bsk-[\\w-]+");

    private AIProviderFailure(String diagnostic) {
        super(diagnostic);
    }

    // The SDK unwraps "error" and discards DashScope's top-level request_id.
    static Response checkResponse(Interceptor.Chain chain) throws IOException {
        var response = chain.proceed(chain.request());
        if (response.isSuccessful()) return response;
        try (response) {
            var headers = new HttpHeaders();
            String id = response.header("x-request-id", response.header("x-dashscope-request-id"));
            if (id != null) headers.set("x-request-id", id);
            byte[] body = response.peekBody(MAX_ERROR_BYTES + 1L).bytes();
            throw new RestClientResponseException("Qwen request failed", response.code(), response.message(),
                    headers, body.length <= MAX_ERROR_BYTES ? body : null, null);
        }
    }

    static AIProviderFailure fromAlibaba(RestClientResponseException ex, String key, List<Message> messages) {
        var headers = ex.getResponseHeaders();
        String requestId = headers == null ? null : headers.getFirst("x-request-id");
        String code = null;
        String message = null;
        byte[] body = ex.getResponseBodyAsByteArray();
        if (body.length > 0) {
            try {
                JsonNode root = JSON.readTree(body);
                JsonNode error = root.path("error");
                code = first(error.path("code"), root.path("code"), error.path("type"));
                message = first(error.path("message"), root.path("message"));
                String id = first(root.path("request_id"), root.path("requestId"), error.path("request_id"));
                if (id != null) requestId = id;
            } catch (JacksonException ignored) {
                // A proxy may return HTML or plain text. Never log an unparsed body.
            }
        }
        var sensitive = messages.stream().map(Message::getText)
                .map(text -> singleLine(text.replace(key, "[redacted]")))
                .filter(text -> !text.isBlank())
                .sorted(Comparator.comparingInt(String::length).reversed()).toList();
        return new AIProviderFailure("Alibaba Cloud HTTP %d | code=%s | requestId=%s | message=%s".formatted(
                ex.getStatusCode().value(), clean(code, key, sensitive, 100),
                clean(requestId, key, sensitive, 128), clean(message, key, sensitive, 400)));
    }

    private static String first(JsonNode... fields) {
        for (var field : fields) {
            if (field.isString() || field.isNumber()) {
                String value = field.asString();
                if (!value.isBlank()) return value;
            }
        }
        return null;
    }

    private static String clean(String value, String key, List<String> sensitive, int limit) {
        if (value == null) return "unavailable";
        String text = singleLine(value.replace(key, "[redacted]"));
        for (String content : sensitive) {
            text = text.replace(content, "[redacted]");
        }
        text = SECRETS.matcher(text).replaceAll("[redacted]");
        return text.length() <= limit ? text : text.substring(0, limit) + "…";
    }

    private static String singleLine(String text) {
        return text.replaceAll("[\\p{Cc}\\p{Cf}\\p{Z}]+", " ").trim();
    }
}
