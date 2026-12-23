package com.example.demo.service.ai;

import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.web.client.RestClient;

import java.net.http.HttpClient;
import java.time.Duration;

final class LocalModelClient {
    static RestClient create(int port, Duration timeout) {
        var http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(3))
                .proxy(HttpClient.Builder.NO_PROXY).build();
        var factory = new JdkClientHttpRequestFactory(http);
        factory.setReadTimeout(timeout);
        return RestClient.builder().baseUrl("http://127.0.0.1:" + port).requestFactory(factory).build();
    }
}
