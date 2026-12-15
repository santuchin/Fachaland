package dev.social;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.reflect.TypeToken;

import java.io.IOException;
import java.lang.reflect.Type;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ThreadLocalRandom;
import java.util.logging.Level;
import java.util.logging.Logger;
import java.util.regex.Pattern;

public final class SocialStorage {

    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    private static final Type STORAGE_TYPE = new TypeToken<Map<String, SocialProfile>>() {}.getType();
    private static final Pattern HEX_PATTERN = Pattern.compile("^#?[0-9a-fA-F]{6}$");
    private static final Pattern DISCORD_ID_PATTERN = Pattern.compile("^\\d{17,22}$");
    private static final Pattern DISCORD_USERNAME_PATTERN = Pattern.compile("^[a-zA-Z0-9_.]{2,32}$");

    private static final List<String> RANDOM_PALETTE = List.of(
            "#FF5555", "#FFAA00", "#FFFF55", "#55FF55",
            "#55FFFF", "#55AAFF", "#AA77FF", "#FF77CC",
            "#FF8844", "#44DDAA", "#66CCFF", "#CC88FF",
            "#FF6688", "#88EE44", "#FFCC44", "#66EEDD"
    );

    public record SocialProfile(String colorHex, String nickname, String discord) {
    }

    private final Logger logger;
    private final Path profilesPath;
    private final ConcurrentHashMap<UUID, SocialProfile> profiles = new ConcurrentHashMap<>();

    public SocialStorage(Logger logger, Path dataFolder) {
        this.logger = logger;
        this.profilesPath = dataFolder.resolve("profiles.json");
        load();
    }

    public SocialProfile getOrCreate(UUID uuid) {
        SocialProfile existing = profiles.get(uuid);
        if (existing != null && existing.colorHex() != null) {
            return existing;
        }
        SocialProfile created = new SocialProfile(pickRandomColorHex(), null, null);
        SocialProfile raced = profiles.putIfAbsent(uuid, created);
        if (raced != null) {
            return raced;
        }
        save();
        return created;
    }

    public void setColor(UUID uuid, String colorHex) {
        SocialProfile current = getOrCreate(uuid);
        profiles.put(uuid, new SocialProfile(colorHex, current.nickname(), current.discord()));
        save();
    }

    public void setNickname(UUID uuid, String nickname) {
        SocialProfile current = getOrCreate(uuid);
        profiles.put(uuid, new SocialProfile(current.colorHex(), nickname, current.discord()));
        save();
    }

    public void setDiscord(UUID uuid, String discord) {
        SocialProfile current = getOrCreate(uuid);
        profiles.put(uuid, new SocialProfile(current.colorHex(), current.nickname(), discord));
        save();
    }

    public static String pickRandomColorHex() {
        int idx = ThreadLocalRandom.current().nextInt(RANDOM_PALETTE.size());
        return RANDOM_PALETTE.get(idx);
    }

    public static Optional<String> parseColorHex(String raw) {
        if (raw == null || raw.isBlank()) {
            return Optional.empty();
        }
        String trimmed = raw.trim();
        if (HEX_PATTERN.matcher(trimmed).matches()) {
            String hex = trimmed.startsWith("#") ? trimmed : "#" + trimmed;
            return Optional.of(hex.toUpperCase(Locale.ROOT));
        }
        return Optional.empty();
    }

    public static boolean isValidNickname(String raw) {
        if (raw == null) {
            return false;
        }
        String trimmed = raw.trim();
        if (trimmed.length() < 2 || trimmed.length() > 24) {
            return false;
        }
        for (int i = 0; i < trimmed.length(); i++) {
            char c = trimmed.charAt(i);
            if (Character.isISOControl(c) || c == '\u00A7') {
                return false;
            }
        }
        return true;
    }

    public static boolean isDiscordId(String value) {
        return value != null && DISCORD_ID_PATTERN.matcher(value.trim()).matches();
    }

    public static Optional<String> normalizeDiscordInput(String raw) {
        if (raw == null || raw.isBlank()) {
            return Optional.empty();
        }
        String trimmed = raw.trim();
        if (trimmed.startsWith("@")) {
            trimmed = trimmed.substring(1);
        }
        if (DISCORD_ID_PATTERN.matcher(trimmed).matches() || DISCORD_USERNAME_PATTERN.matcher(trimmed).matches()) {
            return Optional.of(trimmed);
        }
        return Optional.empty();
    }

    private synchronized void load() {
        if (!Files.exists(profilesPath)) {
            return;
        }
        try {
            String raw = Files.readString(profilesPath, StandardCharsets.UTF_8);
            Map<String, SocialProfile> loaded = GSON.fromJson(raw, STORAGE_TYPE);
            if (loaded != null) {
                for (var entry : loaded.entrySet()) {
                    try {
                        UUID uuid = UUID.fromString(entry.getKey());
                        if (entry.getValue() != null) {
                            String color = entry.getValue().colorHex() != null
                                    ? entry.getValue().colorHex()
                                    : pickRandomColorHex();
                            profiles.put(uuid, new SocialProfile(
                                    color,
                                    entry.getValue().nickname(),
                                    entry.getValue().discord()
                            ));
                        }
                    } catch (IllegalArgumentException ignored) {
                    }
                }
            }
        } catch (IOException ex) {
            logger.log(Level.WARNING, "Failed to load profiles.json", ex);
        }
    }

    private synchronized void save() {
        try {
            if (profilesPath.getParent() != null) {
                Files.createDirectories(profilesPath.getParent());
            }
            Map<String, SocialProfile> out = new HashMap<>();
            for (var entry : profiles.entrySet()) {
                out.put(entry.getKey().toString(), entry.getValue());
            }
            Files.writeString(profilesPath, GSON.toJson(out), StandardCharsets.UTF_8);
        } catch (IOException ex) {
            logger.log(Level.WARNING, "Failed to save profiles.json", ex);
        }
    }
}
