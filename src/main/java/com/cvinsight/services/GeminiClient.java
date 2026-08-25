package com.cvinsight.services;

import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClient;

import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

@Service
@RequiredArgsConstructor
public class GeminiClient {

    private final RestClient.Builder restClientBuilder;

    @Value("${gemini.api.key:}")
    private String apiKey;

    @Value("${gemini.model:gemini-3.6-flash}")
    private String model;

    private static final Pattern TEXT_PATTERN = Pattern.compile(
            "\"text\"\\s*:\\s*\"((?:\\\\.|[^\"\\\\])*)\"",
            Pattern.DOTALL
    );

    public boolean isConfigured() {
        if (apiKey == null || apiKey.isBlank()) return false;
        if (apiKey.startsWith("${")) return false;
        if (apiKey.contains("YOUR_GEMINI") || apiKey.contains("placeholder")) return false;
        return true;
    }

    public String generateText(String prompt) {
        if (!isConfigured()) {
            throw new IllegalStateException("Gemini API key is not configured.");
        }

        String url = "https://generativelanguage.googleapis.com/v1beta/models/"
                + model
                + ":generateContent?key="
                + apiKey;

        Map<String, Object> body = Map.of(
                "contents", List.of(
                        Map.of("parts", List.of(Map.of("text", prompt)))
                ),
                "generationConfig", Map.of(
                        "temperature", 0.2,
                        "responseMimeType", "application/json"
                )
        );

        Exception lastError = null;
        for (int attempt = 1; attempt <= 3; attempt++) {
            try {
                String response = restClientBuilder
                        .requestFactory(requestFactory())
                        .build()
                        .post()
                        .uri(url)
                        .contentType(MediaType.APPLICATION_JSON)
                        .body(body)
                        .retrieve()
                        .onStatus(status -> status.value() >= 400, (req, res) -> {
                            String errBody = new String(res.getBody().readAllBytes(), java.nio.charset.StandardCharsets.UTF_8);
                            throw new IllegalStateException(
                                    "Gemini HTTP " + res.getStatusCode().value() + ": " + errBody
                            );
                        })
                        .body(String.class);

                if (response == null || response.isBlank()) {
                    throw new IllegalStateException("Empty Gemini response.");
                }

                Matcher matcher = TEXT_PATTERN.matcher(response);
                if (!matcher.find()) {
                    throw new IllegalStateException("Gemini response missing text content: " + response);
                }
                return unescapeJson(matcher.group(1));
            } catch (Exception ex) {
                lastError = ex;
                String msg = ex.getMessage() == null ? "" : ex.getMessage();
                boolean retryable = msg.contains("503") || msg.contains("UNAVAILABLE") || msg.contains("high demand");
                if (!retryable || attempt == 3) {
                    break;
                }
                try {
                    Thread.sleep(1500L * attempt);
                } catch (InterruptedException ie) {
                    Thread.currentThread().interrupt();
                    break;
                }
            }
        }
        throw new IllegalStateException(
                lastError == null ? "Gemini request failed." : lastError.getMessage(),
                lastError
        );
    }

    /** Keeps a stalled Gemini call from holding the request thread indefinitely. */
    private org.springframework.http.client.ClientHttpRequestFactory requestFactory() {
        var factory = new org.springframework.http.client.SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(java.time.Duration.ofSeconds(10));
        factory.setReadTimeout(java.time.Duration.ofSeconds(45));
        return factory;
    }

    private String unescapeJson(String value) {
        return value
                .replace("\\n", "\n")
                .replace("\\r", "\r")
                .replace("\\t", "\t")
                .replace("\\\"", "\"")
                .replace("\\\\", "\\");
    }
}
