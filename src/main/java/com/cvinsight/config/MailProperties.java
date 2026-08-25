package com.cvinsight.config;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

@Component
public class MailProperties {

    @Value("${spring.mail.username:}")
    private String username;

    @Value("${spring.mail.password:}")
    private String password;

    public boolean isConfigured() {
        return isRealCredential(username) && isRealCredential(password);
    }

    private boolean isRealCredential(String value) {
        if (value == null || value.isBlank()) {
            return false;
        }
        String trimmed = value.trim();
        if (trimmed.startsWith("${")) {
            return false;
        }
        return !trimmed.equalsIgnoreCase("unused")
                && !trimmed.equalsIgnoreCase("unused@localhost")
                && !trimmed.contains("YOUR_")
                && !trimmed.contains("placeholder")
                && !trimmed.endsWith("@localhost");
    }
}
