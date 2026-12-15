package dev.authenticator.crypto;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PasswordPolicyTest {

    private final PasswordPolicy policy = new PasswordPolicy(8, 64);

    @Test
    void rejectsBlankAndTooShortAndTooLong() {
        assertEquals("policy-blank", policy.validate("   ", "Steve").reasonKey());
        assertEquals("policy-blank", policy.validate(null, "Steve").reasonKey());
        assertEquals("policy-too-short", policy.validate("abc123", "Steve").reasonKey());
        assertEquals("policy-too-long", policy.validate("a".repeat(65), "Steve").reasonKey());
    }

    @Test
    void rejectsControlAndSectionSignCharacters() {
        assertEquals("policy-control-chars", policy.validate("Pass\u00A7Word1", "Steve").reasonKey());
        assertEquals("policy-control-chars", policy.validate("Pass\nWord1", "Steve").reasonKey());
    }

    @Test
    void rejectsUsernameMatch() {
        assertEquals("policy-matches-username", policy.validate("Santuchin", "santuchin").reasonKey());
        assertEquals("policy-matches-username", policy.validate("Steve1234", "Steve").reasonKey());
    }

    @Test
    void rejectsCommonPasswords() {
        assertEquals("policy-common-password", policy.validate("12345678", "Alex").reasonKey());
        assertEquals("policy-common-password", policy.validate("minecraft", "Alex").reasonKey());
    }

    @Test
    void acceptsStrongPasswords() {
        assertTrue(policy.validate("K9#mP2!vL8zQ", "Steve").valid());
        assertFalse(policy.validate("short", "Steve").valid());
    }
}
