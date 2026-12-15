package dev.authenticator.config;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.minimessage.MiniMessage;
import org.bukkit.command.CommandSender;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.plugin.Plugin;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.logging.Level;
import java.util.stream.Stream;

public final class LanguageManager {

    private static final MiniMessage MINI_MESSAGE = MiniMessage.miniMessage();
    private static final List<String> BUNDLED_LANGUAGES = List.of("en", "es");

    private final Plugin plugin;
    private final Path langDirectory;
    private final String defaultLanguage;
    private final boolean perPlayerLanguage;
    private volatile Map<String, Map<String, String>> bundles = Map.of();

    public LanguageManager(Plugin plugin, String defaultLanguage, boolean perPlayerLanguage) {
        this.plugin = plugin;
        this.langDirectory = plugin.getDataFolder().toPath().resolve("lang");
        this.defaultLanguage = normalizeCode(defaultLanguage, "en");
        this.perPlayerLanguage = perPlayerLanguage;
    }

    public LanguageManager(Path langDirectory, String defaultLanguage, boolean perPlayerLanguage) {
        this.plugin = null;
        this.langDirectory = langDirectory;
        this.defaultLanguage = normalizeCode(defaultLanguage, "en");
        this.perPlayerLanguage = perPlayerLanguage;
    }

    public void load() {
        try {
            Files.createDirectories(langDirectory);
        } catch (IOException ex) {
            if (plugin != null) {
                plugin.getLogger().log(Level.WARNING, "Failed to create lang directory", ex);
            }
        }

        if (plugin != null) {
            for (String code : BUNDLED_LANGUAGES) {
                Path target = langDirectory.resolve(code + ".yml");
                if (!Files.exists(target)) {
                    plugin.saveResource("lang/" + code + ".yml", false);
                }
            }
        }

        Map<String, Map<String, String>> loaded = new HashMap<>();
        if (Files.isDirectory(langDirectory)) {
            try (Stream<Path> files = Files.list(langDirectory)) {
                files.filter(Files::isRegularFile)
                        .filter(p -> p.getFileName().toString().toLowerCase(Locale.ROOT).endsWith(".yml"))
                        .forEach(path -> {
                            String filename = path.getFileName().toString();
                            String code = normalizeCode(filename.substring(0, filename.length() - 4), null);
                            if (code == null) {
                                return;
                            }
                            YamlConfiguration yaml = YamlConfiguration.loadConfiguration(path.toFile());
                            Map<String, String> entries = new HashMap<>();
                            for (String key : yaml.getKeys(false)) {
                                String value = yaml.getString(key);
                                if (value != null) {
                                    entries.put(key, value);
                                }
                            }
                            loaded.put(code, Collections.unmodifiableMap(entries));
                        });
            } catch (IOException ex) {
                if (plugin != null) {
                    plugin.getLogger().log(Level.WARNING, "Failed to read lang files", ex);
                }
            }
        }
        this.bundles = Collections.unmodifiableMap(loaded);
    }

    public String resolveLanguage(Locale locale) {
        if (!perPlayerLanguage || locale == null) {
            return bundles.containsKey(defaultLanguage) ? defaultLanguage : "en";
        }
        String fullTag = normalizeCode(locale.toLanguageTag(), null);
        if (fullTag != null && bundles.containsKey(fullTag)) {
            return fullTag;
        }
        String baseLang = normalizeCode(locale.getLanguage(), null);
        if (baseLang != null && bundles.containsKey(baseLang)) {
            return baseLang;
        }
        if (bundles.containsKey(defaultLanguage)) {
            return defaultLanguage;
        }
        return "en";
    }

    public Component message(String key) {
        return message((Locale) null, key, Map.of());
    }

    public Component message(String key, Map<String, String> placeholders) {
        return message((Locale) null, key, placeholders);
    }

    public Component message(Player player, String key) {
        return message(player != null ? player.locale() : null, key, Map.of());
    }

    public Component message(Player player, String key, Map<String, String> placeholders) {
        return message(player != null ? player.locale() : null, key, placeholders);
    }

    public Component message(CommandSender sender, String key) {
        return message(senderLocale(sender), key, Map.of());
    }

    public Component message(CommandSender sender, String key, Map<String, String> placeholders) {
        return message(senderLocale(sender), key, placeholders);
    }

    public Component message(Locale locale, String key, Map<String, String> placeholders) {
        String lang = resolveLanguage(locale);
        String pattern = lookupRaw(lang, key, "<red>Missing message: " + key);
        return MINI_MESSAGE.deserialize(applyPlaceholders(pattern, placeholders));
    }

    public Component prefixed(CommandSender sender, String key) {
        return prefixed(sender, key, Map.of());
    }

    public Component prefixed(CommandSender sender, String key, Map<String, String> placeholders) {
        String lang = resolveLanguage(senderLocale(sender));
        String prefix = lookupRaw(lang, "prefix", "");
        String pattern = prefix + lookupRaw(lang, key, "<red>Missing message: " + key);
        return MINI_MESSAGE.deserialize(applyPlaceholders(pattern, placeholders));
    }

    private String lookupRaw(String lang, String key, String fallback) {
        Map<String, String> primary = bundles.get(lang);
        if (primary != null && primary.containsKey(key)) {
            return primary.get(key);
        }
        Map<String, String> def = bundles.get(defaultLanguage);
        if (def != null && def.containsKey(key)) {
            return def.get(key);
        }
        Map<String, String> en = bundles.get("en");
        if (en != null && en.containsKey(key)) {
            return en.get(key);
        }
        return fallback;
    }

    private static Locale senderLocale(CommandSender sender) {
        return sender instanceof Player player ? player.locale() : null;
    }

    private static String applyPlaceholders(String pattern, Map<String, String> placeholders) {
        String out = pattern;
        for (Map.Entry<String, String> entry : placeholders.entrySet()) {
            out = out.replace("{" + entry.getKey() + "}", entry.getValue());
        }
        return out;
    }

    private static String normalizeCode(String raw, String fallback) {
        if (raw == null || raw.isBlank()) {
            return fallback;
        }
        return raw.trim().replace('-', '_').toLowerCase(Locale.ROOT);
    }
}
