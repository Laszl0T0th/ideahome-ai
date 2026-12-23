package com.example.demo.service;

import com.example.demo.service.ai.AIProvider;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

import static org.hamcrest.Matchers.containsString;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.*;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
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

@TestPropertySource(properties = "spring.profiles.active=")
@EnabledIfSystemProperty(named = "ollama.smoke", matches = "true")
class OllamaCatalogChatTest extends LocalCatalogChatTest {
    @Test
    @EnabledIfSystemProperty(named = "nanochat.smoke", matches = "true")
    void switchesProvidersAndSeparatesHistory(@Autowired WebApplicationContext context) throws Exception {
        var mvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
        var admin = user("manager").roles("ADMIN");
        var session = new org.springframework.mock.web.MockHttpSession();
        var path = "/admin/research/provider";
        mvc.perform(post(path).with(user("guest")).with(csrf()).param("id", "local-ai"))
                .andExpect(status().isForbidden());
        mvc.perform(post(path).with(admin).param("id", "local-ai"))
                .andExpect(status().isForbidden());
        mvc.perform(post(path).with(admin).with(csrf()).param("id", "cloud"))
                .andExpect(status().isBadRequest());
        mvc.perform(post(path).with(admin).with(csrf()).param("id", "cloud").param("confirmCloud", "true"))
                .andExpect(redirectedUrl("/admin/research"));
        mvc.perform(get("/api/ai/status").with(user("alex"))).andExpect(jsonPath("$.model").value("qwen2.5:3b"));
        try {
            for (String id : new String[]{"local-ai", "nanochat"}) {
                mvc.perform(post(path).with(admin).with(csrf()).param("id", id))
                        .andExpect(redirectedUrl("/admin/research"));
                String model = id.equals("local-ai") ? "local-mock" : "nanochat-hu-intent";
                mvc.perform(get("/ai-products").with(user("alex")).session(session))
                        .andExpect(content().string(containsString(model)));
                mvc.perform(get("/api/ai/chat/history").with(user("alex")).session(session))
                        .andExpect(content().string("[]"));
                var body = """
                        {"message":"Mi a Philips Hue Smart Lamp ára?"}
                        """;
                mvc.perform(post("/api/ai/chat").with(user("alex")).session(session).with(csrf())
                        .header("X-Provider-Scope", "ollama").contentType("application/json").content(body))
                        .andExpect(status().isPreconditionFailed());
                var result = mvc.perform(post("/api/ai/chat").with(user("alex")).session(session).with(csrf())
                        .contentType("application/json").content(body)).andExpect(request().asyncStarted()).andReturn();
                mvc.perform(asyncDispatch(result)).andExpect(status().isOk())
                        .andExpect(jsonPath("$.model").value(model))
                        .andExpect(jsonPath("$.message").value(containsString("59.99")));
                mvc.perform(get("/api/ai/chat/history").with(user("alex")).session(session))
                        .andExpect(jsonPath("$.length()").value(2));
            }
        } finally {
            mvc.perform(post(path).with(admin).with(csrf()).param("id", "ollama"))
                    .andExpect(redirectedUrl("/admin/research"));
            mvc.perform(get("/api/ai/status").with(user("alex"))).andExpect(jsonPath("$.model").value("qwen2.5:3b"));
        }
    }

    @Test
    void switchesInstalledModelsForAllUsers(@Autowired WebApplicationContext context) throws Exception {
        var mvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
        var admin = user("manager").roles("ADMIN");
        var path = "/admin/research/model";
        mvc.perform(get("/admin/research").with(admin))
                .andExpect(status().isOk()).andExpect(content().string(containsString("qwen2.5:1.5b")))
                .andExpect(content().string(containsString("name=\"_csrf\"")));
        mvc.perform(post(path).with(user("guest")).with(csrf()).param("model", "qwen2.5:1.5b"))
                .andExpect(status().isForbidden());
        mvc.perform(post(path).with(admin).param("model", "qwen2.5:1.5b"))
                .andExpect(status().isForbidden());
        mvc.perform(post(path).with(admin).with(csrf()).param("model", "missing"))
                .andExpect(status().isBadRequest());
        try {
            mvc.perform(post(path).with(admin).with(csrf()).param("model", "qwen2.5:1.5b"))
                    .andExpect(redirectedUrl("/admin/research"));
            mvc.perform(get("/api/ai/status").with(user("alex")))
                    .andExpect(jsonPath("$.model").value("qwen2.5:1.5b"));
            var result = mvc.perform(post("/api/ai/chat").with(user("alex")).with(csrf())
                    .contentType("application/json").content("""
                        {"message":"Mi a Philips Hue Smart Lamp ára?"}
                        """)).andExpect(request().asyncStarted()).andReturn();
            result.getAsyncResult(100_000);
            mvc.perform(asyncDispatch(result)).andExpect(status().isOk())
                    .andExpect(jsonPath("$.model").value("qwen2.5:1.5b"));
        } finally {
            mvc.perform(post(path).with(admin).with(csrf()).param("model", "qwen2.5:3b"))
                    .andExpect(redirectedUrl("/admin/research"));
        }
    }
}

@ActiveProfiles("nanochat")
@EnabledIfSystemProperty(named = "nanochat.smoke", matches = "true")
class NanochatCatalogChatTest extends LocalCatalogChatTest {}
