package dev.skin;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.Optional;
import java.util.UUID;
import java.util.logging.Logger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SkinServiceTest {

    @TempDir
    Path tempDir;

    @Test
    void parsesUuidFromMojangProfileJson() {
        String json = "{\"id\":\"069a79f444e94726a5befca90e38aaf5\",\"name\":\"Notch\"}";
        assertEquals(Optional.of("069a79f444e94726a5befca90e38aaf5"),
                SkinService.parseUuidFromProfileJson(json));
        assertTrue(SkinService.parseUuidFromProfileJson("{}").isEmpty());
    }

    @Test
    void parsesTexturePropertyFromMojangSessionJson() {
        String json = """
                {
                  "properties": [
                    { "name": "textures", "value": "val123", "signature": "sig123" }
                  ]
                }
                """;
        Optional<SkinService.SkinData> skin = SkinService.parseTextureFromSessionJson(json);
        assertTrue(skin.isPresent());
        assertEquals("val123", skin.get().value());
        assertEquals("sig123", skin.get().signature());
    }

    @Test
    void parsesMineSkinImmediateAndQueuedResponses() {
        String immediate = """
                {
                  "skin": {
                    "texture": {
                      "data": { "value": "msVal", "signature": "msSig" }
                    }
                  }
                }
                """;
        SkinService.MineSkinPollResult imm = SkinService.parseMineSkinResponse(immediate);
        assertTrue(imm.completed());
        assertFalse(imm.failed());
        assertEquals("msVal", imm.skin().value());
        assertEquals("msSig", imm.skin().signature());

        String queued = """
                {
                  "job": { "id": "job-abc-123", "status": "waiting" }
                }
                """;
        SkinService.MineSkinPollResult q = SkinService.parseMineSkinResponse(queued);
        assertFalse(q.completed());
        assertFalse(q.failed());
        assertEquals("job-abc-123", q.jobId());
        assertNull(q.skin());
    }

    @Test
    void persistsStoredSkinsAcrossRestarts() {
        UUID uuid = UUID.randomUUID();
        SkinService first = new SkinService(Logger.getLogger("Test"), tempDir, 60, 10, 3000, "");
        first.saveStoredSkin(uuid, "https://example.com/skin.png", new SkinService.SkinData("v1", "s1"));
        first.shutdown();

        SkinService second = new SkinService(Logger.getLogger("Test"), tempDir, 60, 10, 3000, "");
        Optional<SkinService.StoredSkin> loaded = second.getStoredSkin(uuid);
        assertTrue(loaded.isPresent());
        assertEquals("https://example.com/skin.png", loaded.get().source());
        assertEquals("v1", loaded.get().value());
        assertEquals("s1", loaded.get().signature());
        second.shutdown();
    }
}
