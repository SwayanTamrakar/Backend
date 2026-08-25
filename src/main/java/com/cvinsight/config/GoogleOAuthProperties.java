package com.cvinsight.config;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

@Component
public class GoogleOAuthProperties {

    @Value("${spring.security.oauth2.client.registration.google.client-id:}")
    private String clientId;

    @Value("${spring.security.oauth2.client.registration.google.client-secret:}")
    private String clientSecret;

    public boolean isConfigured() {
        return isRealClientId(clientId) && isRealCredential(clientSecret);
    }

    private boolean isRealClientId(String value) {
        if (!isRealCredential(value)) {
            return false;
        }
        return value.trim().endsWith(".apps.googleusercontent.com");
    }

    private boolean isRealCredential(String value) {
        if (value == null || value.isBlank()) {
            return false;
        }
        String trimmed = value.trim();
        if (trimmed.startsWith("${")) {
            return false;
        }
        return !trimmed.equalsIgnoreCase("placeholder-client-id")
                && !trimmed.equalsIgnoreCase("placeholder-client-secret")
                && !trimmed.contains("YOUR_GOOGLE")
                && !trimmed.contains("placeholder");
    }
}
