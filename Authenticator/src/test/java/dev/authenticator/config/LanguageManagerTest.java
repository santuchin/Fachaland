package dev.authenticator.config;

import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Locale;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;

class LanguageManagerTest {

    @TempDir
    Path tempDir;

    @Test
    void resolvesExactLocaleThenBaseLanguageThenDefault() throws IOException {
        Files.writeString(tempDir.resolve("en.yml"), "hello: \"Hello {name}\"\nonly_en: \"English\"\n");
        Files.writeString(tempDir.resolve("es.yml"), "hello: \"Hola {name}\"\n");
        Files.writeString(tempDir.resolve("es_ar.yml"), "hello: \"Che {name}\"\n");

        LanguageManager manager = new LanguageManager(tempDir, "en", true);
        manager.load();

        assertEquals("es_ar", manager.resolveLanguage(Locale.forLanguageTag("es-AR")));
        assertEquals("es", manager.resolveLanguage(Locale.forLanguageTag("es-MX")));
        assertEquals("en", manager.resolveLanguage(Locale.forLanguageTag("ja-JP")));

        String arText = PlainTextComponentSerializer.plainText()
                .serialize(manager.message(Locale.forLanguageTag("es-AR"), "hello", Map.of("name", "Ana")));
        assertEquals("Che Ana", arText);

        String fallbackKey = PlainTextComponentSerializer.plainText()
                .serialize(manager.message(Locale.forLanguageTag("es-AR"), "only_en", Map.of()));
        assertEquals("English", fallbackKey);
    }

    @Test
    void ignoresPlayerLocaleWhenPerPlayerIsDisabled() throws IOException {
        Files.writeString(tempDir.resolve("en.yml"), "hello: \"Hello\"\n");
        Files.writeString(tempDir.resolve("es.yml"), "hello: \"Hola\"\n");

        LanguageManager manager = new LanguageManager(tempDir, "es", false);
        manager.load();

        assertEquals("es", manager.resolveLanguage(Locale.US));
    }
}
