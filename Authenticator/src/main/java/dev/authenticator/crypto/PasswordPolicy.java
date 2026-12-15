package dev.authenticator.crypto;

import java.util.Locale;
import java.util.Set;

public final class PasswordPolicy {

    private static final Set<String> COMMON_PASSWORDS = Set.of(
            "12345678",
            "123456789",
            "1234567890",
            "password",
            "password1",
            "password123",
            "qwertyui",
            "qwerty123",
            "minecraft",
            "admin123",
            "abcdefgh",
            "00000000",
            "11111111",
            "contraseña",
            "contrasena"
    );

    private final int minLength;
    private final int maxLength;

    public PasswordPolicy(int minLength, int maxLength) {
        this.minLength = minLength;
        this.maxLength = maxLength;
    }

    public ValidationResult validate(String password, String username) {
        if (password == null || password.isBlank()) {
            return new ValidationResult(false, "policy-blank");
        }
        if (password.length() < minLength) {
            return new ValidationResult(false, "policy-too-short");
        }
        if (password.length() > maxLength) {
            return new ValidationResult(false, "policy-too-long");
        }
        for (int i = 0; i < password.length(); i++) {
            char ch = password.charAt(i);
            if (ch < 0x20 || ch == 0x7F || ch == '\u00A7') {
                return new ValidationResult(false, "policy-control-chars");
            }
        }
        String lowerPass = password.toLowerCase(Locale.ROOT);
        if (username != null && !username.isBlank()) {
            String lowerUser = username.toLowerCase(Locale.ROOT);
            if (lowerPass.equals(lowerUser) || (password.length() < 12 && lowerPass.contains(lowerUser))) {
                return new ValidationResult(false, "policy-matches-username");
            }
        }
        if (COMMON_PASSWORDS.contains(lowerPass)) {
            return new ValidationResult(false, "policy-common-password");
        }
        return new ValidationResult(true, null);
    }

    public record ValidationResult(boolean valid, String reasonKey) {
    }
}
