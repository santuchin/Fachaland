package dev.social;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.Optional;
import java.util.UUID;
import java.util.logging.Logger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SocialStorageTest {

    @TempDir
    Path tempDir;

    @Test
    void parsesOnlyRgbHexColors() {
        assertEquals(Optional.of("#FF55AA"), SocialStorage.parseColorHex("ff55aa"));
        assertEquals(Optional.of("#123456"), SocialStorage.parseColorHex("#123456"));
        assertTrue(SocialStorage.parseColorHex("aqua").isEmpty());
        assertTrue(SocialStorage.parseColorHex("random").isEmpty());
        assertTrue(SocialStorage.parseColorHex("#12345").isEmpty());
        assertTrue(SocialStorage.parseColorHex("not_a_color").isEmpty());
    }

    @Test
    void validatesNicknamesAndDiscordInputs() {
        assertTrue(SocialStorage.isValidNickname("Santuchin"));
        assertTrue(SocialStorage.isValidNickname("El Pro 99"));
        assertFalse(SocialStorage.isValidNickname("a"));
        assertFalse(SocialStorage.isValidNickname("a".repeat(25)));
        assertFalse(SocialStorage.isValidNickname("bad\u00A7nick"));

        assertTrue(SocialStorage.isDiscordId("123456789012345678"));
        assertFalse(SocialStorage.isDiscordId("santuchin"));
        assertEquals(Optional.of("santuchin"), SocialStorage.normalizeDiscordInput("@santuchin"));
        assertEquals(Optional.of("123456789012345678"), SocialStorage.normalizeDiscordInput("123456789012345678"));
        assertTrue(SocialStorage.normalizeDiscordInput("invalid space").isEmpty());
    }

    @Test
    void assignsRandomColorAndPersistsProfiles() {
        UUID uuid = UUID.randomUUID();
        SocialStorage first = new SocialStorage(Logger.getLogger("Test"), tempDir);
        SocialStorage.SocialProfile created = first.getOrCreate(uuid);
        assertNotNull(created.colorHex());
        assertTrue(created.colorHex().startsWith("#"));

        first.setColor(uuid, "#AA77FF");
        first.setNickname(uuid, "Santuchin");
        first.setDiscord(uuid, "123456789012345678");

        SocialStorage second = new SocialStorage(Logger.getLogger("Test"), tempDir);
        SocialStorage.SocialProfile loaded = second.getOrCreate(uuid);
        assertEquals("#AA77FF", loaded.colorHex());
        assertEquals("Santuchin", loaded.nickname());
        assertEquals("123456789012345678", loaded.discord());
    }
}
