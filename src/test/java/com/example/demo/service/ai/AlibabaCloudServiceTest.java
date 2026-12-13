package com.example.demo.service.ai;

import com.example.demo.config.AIProperties;
import com.example.demo.dto.ProductDto;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;
import java.math.BigDecimal;
import java.util.List;
import static org.assertj.core.api.Assertions.*;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.*;
import static org.springframework.test.web.client.response.MockRestResponseCreators.*;

class AlibabaCloudServiceTest {
    @Test
    void verifiesRequestAndRejectsMissingContentWithoutCallingCloud() {
        var builder = RestClient.builder();
        var mock = MockRestServiceServer.bindTo(builder).build();
        String url = "https://example.invalid/compatible-mode/v1/chat/completions";
        mock.expect(requestTo(url)).andExpect(header("Authorization", "Bearer test-key"))
                .andExpect(jsonPath("$.messages[0].role").value("system"))
                .andExpect(jsonPath("$.messages[1].content").value("Previous question"))
                .andExpect(jsonPath("$.messages[2].content").value("How much?"))
                .andRespond(withSuccess("""
                    {"choices":[{"message":{"role":"assistant","content":"USD 10"}}]}
                    """, MediaType.APPLICATION_JSON));
        mock.expect(requestTo(url)).andRespond(withSuccess("{\"choices\":[]}", MediaType.APPLICATION_JSON));
        var config = new AIProperties();
        var provider = new AlibabaCloudService(config, builder.build());
        assertThat(provider.configured()).isFalse();
        config.setEnabled(true);
        config.setApiKey("test-key");
        config.setBaseUrl("https://example.invalid/compatible-mode/v1/");
        config.setModel("qwen-plus");
        var items = List.of(new ProductDto(1, "Lamp", "LED", BigDecimal.TEN, "Lighting", 1, null));
        assertThat(provider.getCompletion("How much?", items, List.of(new AIProvider.Message("user","Previous question"))))
                .isEqualTo("USD 10");
        assertThatThrownBy(() -> provider.getCompletion("Lamp?", items, List.of()))
                .isInstanceOf(IllegalStateException.class);
        mock.verify();
    }
}
