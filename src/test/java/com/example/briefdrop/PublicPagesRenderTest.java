package com.example.briefdrop;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Renders every public page through the real Thymeleaf engine so that
 * fragment/expression errors are caught at build time instead of in production.
 * Also asserts the intended robots/canonical/OpenGraph output.
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class PublicPagesRenderTest {

    @Autowired
    private MockMvc mockMvc;

    @Test
    void landingPageRenders() throws Exception {
        mockMvc.perform(get("/"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("https://briefdrop.io/")))
                .andExpect(content().string(containsString("\"@type\": \"SoftwareApplication\"")))
                .andExpect(content().string(containsString("twitter:card")));
    }

    @Test
    void loginPageRenders() throws Exception {
        mockMvc.perform(get("/login"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("content=\"noindex, nofollow\"")))
                .andExpect(content().string(not(containsString("rel=\"canonical\""))));
    }

    @Test
    void registerPageRenders() throws Exception {
        mockMvc.perform(get("/register"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("content=\"noindex, nofollow\"")));
    }

    @Test
    void privacyPageRenders() throws Exception {
        mockMvc.perform(get("/privacy"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("href=\"https://briefdrop.io/privacy\"")))
                .andExpect(content().string(containsString("content=\"index, follow\"")))
                .andExpect(content().string(containsString("og:type")));
    }

    @Test
    void termsPageRenders() throws Exception {
        mockMvc.perform(get("/terms"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("href=\"https://briefdrop.io/terms\"")));
    }

    @Test
    void contactPageRenders() throws Exception {
        mockMvc.perform(get("/contact"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("href=\"https://briefdrop.io/contact\"")));
    }
}
