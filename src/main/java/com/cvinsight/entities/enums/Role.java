package com.cvinsight.entities.enums;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonValue;

public enum Role {
    CANDIDATE("Candidate"),
    RECRUITER("Recruiter"),
    ADMIN("Admin");

    private final String label;

    Role(String label) {
        this.label = label;
    }

    @JsonValue
    public String getLabel() {
        return label;
    }

    @JsonCreator
    public static Role from(String value) {
        if (value == null || value.isBlank()) {
            return CANDIDATE;
        }
        String normalized = value.trim().toLowerCase();
        return switch (normalized) {
            case "admin", "administrator", "role_admin" -> ADMIN;
            case "recruiter", "hr", "hr manager", "role_recruiter" -> RECRUITER;
            case "user", "candidate", "role_user", "role_candidate" -> CANDIDATE;
            default -> CANDIDATE;
        };
    }

    public String authority() {
        return "ROLE_" + name();
    }
}
