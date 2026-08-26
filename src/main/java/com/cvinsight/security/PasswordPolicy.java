package com.cvinsight.security;

import org.apache.coyote.BadRequestException;

public final class PasswordPolicy {

    public static final int MIN_LENGTH = 8;

    public static final String RULES_HINT =
            "At least " + MIN_LENGTH
                    + " characters, with uppercase, lowercase, a number, and a special character.";

    private PasswordPolicy() {
    }

    public static void validate(String password) throws BadRequestException {
        if (password == null || password.isBlank()) {
            throw new BadRequestException("Password is required.");
        }
        if (password.length() < MIN_LENGTH) {
            throw new BadRequestException("Password must be at least " + MIN_LENGTH + " characters.");
        }
        if (!password.chars().anyMatch(Character::isUpperCase)) {
            throw new BadRequestException("Password must include at least one uppercase letter.");
        }
        if (!password.chars().anyMatch(Character::isLowerCase)) {
            throw new BadRequestException("Password must include at least one lowercase letter.");
        }
        if (!password.chars().anyMatch(Character::isDigit)) {
            throw new BadRequestException("Password must include at least one number.");
        }
        if (!password.chars().anyMatch(ch -> !Character.isLetterOrDigit(ch))) {
            throw new BadRequestException(
                    "Password must include at least one special character (e.g. !@#$%)."
            );
        }
    }
}
