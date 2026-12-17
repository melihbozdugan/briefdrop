package com.example.briefdrop;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.test.context.ActiveProfiles;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Exercises the real embedded Tomcat so response commitment and session cookie
 * timing are covered, not just MockMvc's in-memory request/response pair.
 */
@SpringBootTest(
    webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
    properties = "spring.datasource.url=jdbc:h2:mem:briefdrop-public-forms;MODE=PostgreSQL;DB_CLOSE_DELAY=-1"
)
@ActiveProfiles("test")
class PublicFormSessionIntegrationTest {

    @LocalServerPort
    private int port;

    private final HttpClient client = HttpClient.newHttpClient();

    private HttpResponse<String> get(String path) throws Exception {
        HttpRequest request = HttpRequest.newBuilder(URI.create("http://localhost:" + port + path))
            .header("Accept-Encoding", "identity")
            .GET()
            .build();
        return client.send(request, HttpResponse.BodyHandlers.ofString());
    }

    @Test
    void loginPageCompletesAndSetsSessionCookieBeforeRendering() throws Exception {
        HttpResponse<String> response = get("/login");

        assertEquals(200, response.statusCode());
        assertTrue(response.body().contains("_csrf"), "CSRF token must be rendered");
        assertTrue(response.body().contains("</html>"), "HTML must not be truncated");
        assertTrue(response.headers().allValues("Set-Cookie").stream()
                .anyMatch(cookie -> cookie.startsWith("JSESSIONID=")),
            "Session cookie must be set before the response is committed");
    }

    @Test
    void registerPageCompletesAndSetsSessionCookieBeforeRendering() throws Exception {
        HttpResponse<String> response = get("/register");

        assertEquals(200, response.statusCode());
        assertTrue(response.body().contains("_csrf"));
        assertTrue(response.body().contains("</html>"));
        assertTrue(response.headers().allValues("Set-Cookie").stream()
                .anyMatch(cookie -> cookie.startsWith("JSESSIONID=")));
    }

    @Test
    void invalidPortalReturns404WithoutCreatingSession() throws Exception {
        HttpResponse<String> response = get("/p/does-not-exist");

        assertEquals(404, response.statusCode());
        assertTrue(response.body().contains("</html>"));
        assertFalse(response.headers().allValues("Set-Cookie").stream()
                .anyMatch(cookie -> cookie.startsWith("JSESSIONID=")),
            "Invalid portal links must not create a session");
    }
}
