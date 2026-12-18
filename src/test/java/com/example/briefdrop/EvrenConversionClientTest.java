package com.example.briefdrop;

import com.example.briefdrop.conversion.AiConversionRequest;
import com.example.briefdrop.conversion.AiConversionResponse;
import com.example.briefdrop.conversion.EvrenConversionClient;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatusCode;
import org.springframework.web.client.HttpClientErrorException;

import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class EvrenConversionClientTest {

    private static String openAiResponse(String envelope) throws Exception {
        return new ObjectMapper().writeValueAsString(Map.of(
            "choices", List.of(Map.of("message", Map.of("content", envelope)))));
    }

    private EvrenConversionClient clientFor(String baseUrl) {
        return new EvrenConversionClient(
            baseUrl, "test-key", "test-model", "test-vision", "dots-ocr", "/ocr",
            "fallback-model", 5, 3, 5, 5, new ObjectMapper());
    }

    private AiConversionRequest textRequest() {
        return new AiConversionRequest("notes.txt", "json", new byte[0],
            "Some source text that is long enough to skip OCR.", false, null, false);
    }

    @Test
    void parsesValidJsonWhenServerReturnsApplicationOctetStream() throws Exception {
        String envelope = "{\"content\":\"Hello from octet-stream\",\"warnings\":[],\"verifiedCellCount\":0}";
        byte[] body = openAiResponse(envelope).getBytes(StandardCharsets.UTF_8);
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/chat/completions", exchange -> {
            exchange.getResponseHeaders().set("Content-Type", "application/octet-stream");
            exchange.sendResponseHeaders(200, body.length);
            try (OutputStream out = exchange.getResponseBody()) {
                out.write(body);
            }
        });
        server.start();
        try {
            String baseUrl = "http://127.0.0.1:" + server.getAddress().getPort();
            AiConversionResponse response = clientFor(baseUrl).convert(textRequest());
            assertEquals("Hello from octet-stream", response.content());
        } finally {
            server.stop(0);
        }
    }

    @Test
    void parsesValidJsonWhenServerReturnsTextPlainWithoutCharset() throws Exception {
        String envelope = "{\"content\":\"Hello from text-plain\",\"warnings\":[],\"verifiedCellCount\":0}";
        byte[] body = openAiResponse(envelope).getBytes(StandardCharsets.UTF_8);
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/chat/completions", exchange -> {
            exchange.getResponseHeaders().set("Content-Type", "text/plain");
            exchange.sendResponseHeaders(200, body.length);
            try (OutputStream out = exchange.getResponseBody()) {
                out.write(body);
            }
        });
        server.start();
        try {
            String baseUrl = "http://127.0.0.1:" + server.getAddress().getPort();
            AiConversionResponse response = clientFor(baseUrl).convert(textRequest());
            assertEquals("Hello from text-plain", response.content());
        } finally {
            server.stop(0);
        }
    }

    @Test
    void maps429ToTooManyRequestsExceptionForRetryLogic() throws Exception {
        byte[] body = "{\"error\":\"rate limited\"}".getBytes(StandardCharsets.UTF_8);
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/chat/completions", exchange -> {
            exchange.getResponseHeaders().set("Content-Type", "application/octet-stream");
            exchange.sendResponseHeaders(429, body.length);
            try (OutputStream out = exchange.getResponseBody()) {
                out.write(body);
            }
        });
        server.start();
        try {
            String baseUrl = "http://127.0.0.1:" + server.getAddress().getPort();
            assertThrows(HttpClientErrorException.TooManyRequests.class,
                () -> clientFor(baseUrl).convert(textRequest()));
            assertEquals(429, HttpStatusCode.valueOf(429).value());
        } finally {
            server.stop(0);
        }
    }
}
