package dev.social;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Locale;

import static org.junit.jupiter.api.Assertions.assertEquals;

class LanguageManagerTest {

    @TempDir
    Path tempDir;

    @Test
    void resolvesPlayerLocaleAndFallback() throws IOException {
        Files.writeString(tempDir.resolve("en.yml"), "prefix: \"\"\nnick-updated: \"EN\"\n");
        Files.writeString(tempDir.resolve("es.yml"), "prefix: \"\"\nnick-updated: \"ES\"\n");

        LanguageManager manager = new LanguageManager(tempDir, "en", true);
        manager.load();

        assertEquals("es", manager.resolveLanguage(Locale.forLanguageTag("es-AR")));
        assertEquals("en", manager.resolveLanguage(Locale.forLanguageTag("de-DE")));
    }
}
