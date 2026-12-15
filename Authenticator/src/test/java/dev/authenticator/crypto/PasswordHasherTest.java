package dev.authenticator.crypto;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PasswordHasherTest {

    private final PasswordHasher hasher = new PasswordHasher(16384, 2, 1, 32, 16, 2);

    @AfterEach
    void tearDown() {
        hasher.shutdown();
    }

    @Test
    void hashesWithArgon2idAndRandomSalts() {
        String h1 = hasher.hash("SuperSecret#2026");
        String h2 = hasher.hash("SuperSecret#2026");

        assertTrue(h1.startsWith("$argon2id$"), "Expected Argon2id PHC string, got: " + h1);
        assertTrue(h2.startsWith("$argon2id$"));
        assertNotEquals(h1, h2, "Salts must be random per hash");
    }

    @Test
    void verifiesValidAndInvalidPasswords() {
        String hash = hasher.hash("MiClaveSegura!99");

        assertTrue(hasher.verify("MiClaveSegura!99", hash));
        assertFalse(hasher.verify("MiClaveSegura!98", hash));
        assertFalse(hasher.verify("", hash));
        assertFalse(hasher.verify(null, hash));
    }

    @Test
    void malformedHashReturnsFalseSafely() {
        assertFalse(hasher.verify("anything", "not-a-valid-phc-hash"));
        assertFalse(hasher.verify("anything", null));
        assertFalse(hasher.verify("anything", ""));
    }

    @Test
    void asyncVerifyWorks() {
        String hash = hasher.hash("AsyncPass#1234");
        assertTrue(hasher.verifyAsync("AsyncPass#1234", hash).join());
        assertFalse(hasher.verifyAsync("WrongPass#1234", hash).join());
    }
}
