package dev.authenticator.config;

import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.FileConfiguration;

import java.util.Collections;
import java.util.NavigableMap;
import java.util.TreeMap;

public final class PluginConfig {

    private final String defaultLanguage;
    private final boolean perPlayerLanguage;

    private final int minPasswordLength;
    private final int maxPasswordLength;
    private final int maxAttemptsPerSession;
    private final int loginTimeoutSeconds;
    private final int registerTimeoutSeconds;
    private final int maxAccountsPerIp;
    private final int maxConcurrentUnauthPerIp;
    private final boolean hideServerListPlayers;
    private final int lockoutDecayHours;
    private final NavigableMap<Integer, Integer> lockoutTiers;

    private final int argon2MemoryKib;
    private final int argon2Iterations;
    private final int argon2Parallelism;
    private final int argon2OutputLength;
    private final int argon2SaltLength;
    private final int maxConcurrentHashes;

    private final int autosaveIntervalSeconds;

    private final String limboWorldName;
    private final double limboSpawnX;
    private final double limboSpawnY;
    private final double limboSpawnZ;
    private final boolean limboBlindness;

    public PluginConfig(FileConfiguration config) {
        String lang = config.getString("language.default", "en");
        this.defaultLanguage = (lang == null || lang.isBlank()) ? "en" : lang.trim();
        this.perPlayerLanguage = config.getBoolean("language.per-player", true);

        this.minPasswordLength = clamp(config.getInt("security.min-password-length", 8), 4, 64);
        this.maxPasswordLength = clamp(config.getInt("security.max-password-length", 64), this.minPasswordLength, 256);
        this.maxAttemptsPerSession = clamp(config.getInt("security.max-attempts-per-session", 5), 1, 20);
        this.loginTimeoutSeconds = clamp(config.getInt("security.login-timeout-seconds", 60), 10, 600);
        this.registerTimeoutSeconds = clamp(config.getInt("security.register-timeout-seconds", 90), 15, 600);
        this.maxAccountsPerIp = clamp(config.getInt("security.max-accounts-per-ip", 3), 1, 100);
        this.maxConcurrentUnauthPerIp = clamp(config.getInt("security.max-concurrent-unauth-per-ip", 2), 1, 50);
        this.hideServerListPlayers = config.getBoolean("security.hide-server-list-players", true);
        this.lockoutDecayHours = clamp(config.getInt("security.lockout-decay-hours", 24), 1, 720);

        TreeMap<Integer, Integer> tiers = new TreeMap<>();
        ConfigurationSection tierSection = config.getConfigurationSection("security.lockout-tiers");
        if (tierSection != null) {
            for (String key : tierSection.getKeys(false)) {
                try {
                    int failures = Integer.parseInt(key);
                    int seconds = Math.max(10, tierSection.getInt(key, 300));
                    if (failures > 0) {
                        tiers.put(failures, seconds);
                    }
                } catch (NumberFormatException ignored) {
                }
            }
        }
        if (tiers.isEmpty()) {
            tiers.put(5, 300);
            tiers.put(10, 1800);
            tiers.put(15, 7200);
        }
        this.lockoutTiers = Collections.unmodifiableNavigableMap(tiers);

        this.argon2MemoryKib = clamp(config.getInt("security.argon2.memory-kib", 65536), 8192, 524288);
        this.argon2Iterations = clamp(config.getInt("security.argon2.iterations", 3), 1, 20);
        this.argon2Parallelism = clamp(config.getInt("security.argon2.parallelism", 1), 1, 8);
        this.argon2OutputLength = clamp(config.getInt("security.argon2.output-length", 32), 16, 64);
        this.argon2SaltLength = clamp(config.getInt("security.argon2.salt-length", 16), 8, 32);
        this.maxConcurrentHashes = clamp(config.getInt("security.argon2.max-concurrent-hashes", 2), 1, 16);

        this.autosaveIntervalSeconds = clamp(config.getInt("security.autosave-interval-seconds", 180), 30, 3600);

        String world = config.getString("limbo.world-name", "authenticator_limbo");
        this.limboWorldName = (world == null || world.isBlank()) ? "authenticator_limbo" : world.trim();
        this.limboSpawnX = config.getDouble("limbo.spawn-x", 10000.5);
        this.limboSpawnY = config.getDouble("limbo.spawn-y", 64.0);
        this.limboSpawnZ = config.getDouble("limbo.spawn-z", 10000.5);
        this.limboBlindness = config.getBoolean("limbo.blindness", true);
    }

    private static int clamp(int value, int min, int max) {
        return Math.max(min, Math.min(max, value));
    }

    public String defaultLanguage() {
        return defaultLanguage;
    }

    public boolean perPlayerLanguage() {
        return perPlayerLanguage;
    }

    public int minPasswordLength() {
        return minPasswordLength;
    }

    public int maxPasswordLength() {
        return maxPasswordLength;
    }

    public int maxAttemptsPerSession() {
        return maxAttemptsPerSession;
    }

    public int loginTimeoutSeconds() {
        return loginTimeoutSeconds;
    }

    public int registerTimeoutSeconds() {
        return registerTimeoutSeconds;
    }

    public int maxAccountsPerIp() {
        return maxAccountsPerIp;
    }

    public int maxConcurrentUnauthPerIp() {
        return maxConcurrentUnauthPerIp;
    }

    public boolean hideServerListPlayers() {
        return hideServerListPlayers;
    }

    public int lockoutDecayHours() {
        return lockoutDecayHours;
    }

    public NavigableMap<Integer, Integer> lockoutTiers() {
        return lockoutTiers;
    }

    public int argon2MemoryKib() {
        return argon2MemoryKib;
    }

    public int argon2Iterations() {
        return argon2Iterations;
    }

    public int argon2Parallelism() {
        return argon2Parallelism;
    }

    public int argon2OutputLength() {
        return argon2OutputLength;
    }

    public int argon2SaltLength() {
        return argon2SaltLength;
    }

    public int maxConcurrentHashes() {
        return maxConcurrentHashes;
    }

    public int autosaveIntervalSeconds() {
        return autosaveIntervalSeconds;
    }

    public String limboWorldName() {
        return limboWorldName;
    }

    public double limboSpawnX() {
        return limboSpawnX;
    }

    public double limboSpawnY() {
        return limboSpawnY;
    }

    public double limboSpawnZ() {
        return limboSpawnZ;
    }

    public boolean limboBlindness() {
        return limboBlindness;
    }
}
