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

    @Value("${gemini.model:gemini-2.0-flash}")
    private String model;

    private static final Pattern TEXT_PATTERN = Pattern.compile(
            "\"text\"\\s*:\\s*\"((?:\\\\.|[^\"\\\\])*)\"",
            Pattern.DOTALL
    );
    private static final Pattern RETRY_DELAY_PATTERN = Pattern.compile(
            "\"retryDelay\"\\s*:\\s*\"(\\d+)s\"",
            Pattern.CASE_INSENSITIVE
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
                            int code = res.getStatusCode().value();
                            throw new IllegalStateException(friendlyHttpError(code, errBody));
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
                boolean quota = isQuotaMessage(msg);
                boolean retryable = quota
                        || msg.contains("503")
                        || msg.contains("UNAVAILABLE")
                        || msg.contains("high demand");
                if (!retryable || attempt == 3) {
                    break;
                }
                long sleepMs = quota ? Math.min(extractRetryMs(msg), 35_000L) : 1500L * attempt;
                try {
                    Thread.sleep(sleepMs);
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

    public static boolean isQuotaMessage(String message) {
        if (message == null) return false;
        String m = message.toLowerCase();
        return m.contains("429")
                || m.contains("quota")
                || m.contains("resource_exhausted")
                || m.contains("rate limit");
    }

    private String friendlyHttpError(int code, String errBody) {
        if (code == 429 || (errBody != null && isQuotaMessage(errBody))) {
            long seconds = Math.max(30L, extractRetryMs(errBody) / 1000L);
            return "Gemini free-tier quota exceeded for model " + model
                    + ". Wait about " + seconds + "s and try again, or set gemini.model=gemini-2.0-flash"
                    + " in application-local.properties (or upgrade billing at ai.google.dev).";
        }
        if (code == 404) {
            return "Gemini model not found: " + model
                    + ". Set gemini.model to a valid model (e.g. gemini-2.0-flash) in application-local.properties.";
        }
        String trimmed = errBody == null ? "" : errBody.replaceAll("\\s+", " ").trim();
        if (trimmed.length() > 280) {
            trimmed = trimmed.substring(0, 277) + "...";
        }
        return "Gemini HTTP " + code + (trimmed.isBlank() ? "" : ": " + trimmed);
    }

    private long extractRetryMs(String body) {
        if (body == null) return 30_000L;
        Matcher matcher = RETRY_DELAY_PATTERN.matcher(body);
        if (matcher.find()) {
            try {
                return Long.parseLong(matcher.group(1)) * 1000L;
            } catch (NumberFormatException ignored) {
                // fall through
            }
        }
        return 30_000L;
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
