package com.example.demo.service;

import com.example.demo.service.ai.AIProvider;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

import static org.hamcrest.Matchers.containsString;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.*;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest(properties = {
    "spring.datasource.url=jdbc:h2:mem:localchat-${random.uuid};DB_CLOSE_DELAY=-1",
    "spring.datasource.username=sa", "spring.datasource.password=",
    "spring.datasource.driver-class-name=org.h2.Driver", "spring.jpa.hibernate.ddl-auto=create-drop",
    "ecommerce.app.jwtSecret=test-only", "app.products.seed=true", "app.rag.enabled=false",
    "app.ai.enabled=false", "app.ollama.model=qwen2.5:3b"
})
abstract class LocalCatalogChatTest {
    @Test
    void answersWithSeededCatalogPrice(@Autowired WebApplicationContext context,
                                       @Autowired AIProvider provider) throws Exception {
        var mvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
        mvc.perform(get("/ai-products").with(user("alex")))
                .andExpect(status().isOk()).andExpect(content().string(containsString(provider.dataNotice())));
        var request = mvc.perform(post("/api/ai/chat").with(user("alex")).with(csrf())
                .contentType("application/json").content("""
                    {"message":"Mi a Philips Hue Smart Lamp ára?"}
                    """)).andExpect(request().asyncStarted()).andReturn();
        request.getAsyncResult(100_000);
        mvc.perform(asyncDispatch(request)).andExpect(status().isOk())
                .andExpect(jsonPath("$.model").value(provider.model()))
                .andExpect(jsonPath("$.message").value(containsString("59.99")))
                .andExpect(jsonPath("$.products[0].name").value("Philips Hue Smart Lamp"));
    }
}

@ActiveProfiles("ollama")
@EnabledIfSystemProperty(named = "ollama.smoke", matches = "true")
class OllamaCatalogChatTest extends LocalCatalogChatTest {}

@ActiveProfiles("nanochat")
@EnabledIfSystemProperty(named = "nanochat.smoke", matches = "true")
class NanochatCatalogChatTest extends LocalCatalogChatTest {}
