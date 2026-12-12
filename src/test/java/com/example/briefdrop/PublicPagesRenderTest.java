package com.example.briefdrop;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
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
                .andExpect(content().string(containsString("twitter:card")))
                .andExpect(content().string(not(containsString("id=\"pricing\""))))
                .andExpect(content().string(not(containsString("/#pricing"))))
                .andExpect(content().string(not(containsString(">Pricing<"))))
                .andExpect(content().string(not(containsString("\"offers\""))));
    }

    @Test
    void landingMobileLanguageSwitchSitsOutsideMenuPanel() throws Exception {
        String html = mockMvc.perform(get("/"))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();

        int panelStart = html.indexOf("data-bd-mobile-panel");
        int headerEnd = html.lastIndexOf("</header>");
        assertTrue(panelStart > 0 && headerEnd > panelStart);

        String panel = html.substring(panelStart, headerEnd);
        assertFalse(panel.contains("aria-label=\"Language\""),
                "The language switch must not be duplicated inside the mobile menu panel");
        assertTrue(html.substring(0, panelStart).contains("data-bd-mobile-lang"),
                "The language switch must live in the mobile header bar");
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
