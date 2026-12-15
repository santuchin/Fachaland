package dev.skin;

import com.destroystokyo.paper.profile.ProfileProperty;
import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.google.gson.reflect.TypeToken;

import java.io.IOException;
import java.lang.reflect.Type;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.logging.Level;
import java.util.logging.Logger;
import java.util.regex.Pattern;

public final class SkinService {

    private static final Pattern VALID_USERNAME = Pattern.compile("^[a-zA-Z0-9_]{3,16}$");
    private static final String MOJANG_PROFILE_URL = "https://api.mojang.com/users/profiles/minecraft/";
    private static final String SESSION_PROFILE_URL = "https://sessionserver.mojang.com/session/minecraft/profile/";
    private static final String MINESKIN_QUEUE_URL = "https://api.mineskin.org/v2/queue";
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    private static final Type STORAGE_TYPE = new TypeToken<Map<String, StoredSkin>>() {}.getType();

    public record SkinData(String value, String signature) {
        public ProfileProperty toProfileProperty() {
            return new ProfileProperty("textures", value, signature);
        }
    }

    public record StoredSkin(String source, String value, String signature) {
        public SkinData toSkinData() {
            return new SkinData(value, signature);
        }
    }

    public record MineSkinPollResult(boolean completed, boolean failed, String jobId, SkinData skin) {
    }

    private record CacheEntry(SkinData skin, long expiresAtMillis) {
        boolean isExpired(long now) {
            return now >= expiresAtMillis;
        }
    }

    private final Logger logger;
    private final Path skinsPath;
    private final long positiveTtlMillis;
    private final long negativeTtlMillis;
    private final Duration requestTimeout;
    private final String mineSkinApiKey;
    private final HttpClient httpClient;
    private final ExecutorService executor;
    private final ConcurrentHashMap<String, CacheEntry> cache = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<UUID, StoredSkin> storedSkins = new ConcurrentHashMap<>();

    public SkinService(
            Logger logger,
            Path dataFolder,
            int cacheMinutes,
            int negativeCacheMinutes,
            int requestTimeoutMs,
            String mineSkinApiKey
    ) {
        this.logger = logger;
        this.skinsPath = dataFolder.resolve("skins.json");
        this.positiveTtlMillis = Math.max(1, cacheMinutes) * 60_000L;
        this.negativeTtlMillis = Math.max(1, negativeCacheMinutes) * 60_000L;
        this.requestTimeout = Duration.ofMillis(Math.max(500, requestTimeoutMs));
        this.mineSkinApiKey = mineSkinApiKey != null ? mineSkinApiKey.trim() : "";
        this.executor = Executors.newFixedThreadPool(4, r -> {
            Thread t = new Thread(r, "Skin-HTTP");
            t.setDaemon(true);
            return t;
        });
        this.httpClient = HttpClient.newBuilder()
                .connectTimeout(this.requestTimeout)
                .executor(this.executor)
                .build();
        loadStoredSkins();
    }

    public void shutdown() {
        executor.shutdownNow();
    }

    public static boolean isUrl(String input) {
        if (input == null) {
            return false;
        }
        String lower = input.trim().toLowerCase(Locale.ROOT);
        return lower.startsWith("http://") || lower.startsWith("https://");
    }

    public static boolean isValidUsername(String input) {
        return input != null && VALID_USERNAME.matcher(input.trim()).matches();
    }

    public Optional<StoredSkin> getStoredSkin(UUID playerUuid) {
        return Optional.ofNullable(storedSkins.get(playerUuid));
    }

    public void saveStoredSkin(UUID playerUuid, String source, SkinData skin) {
        if (skin == null || skin.value() == null) {
            storedSkins.remove(playerUuid);
        } else {
            storedSkins.put(playerUuid, new StoredSkin(source, skin.value(), skin.signature()));
        }
        persistStoredSkins();
    }

    public void invalidateCache(String key) {
        if (key != null && !key.isBlank()) {
            cache.remove(key.trim().toLowerCase(Locale.ROOT));
        }
    }

    public CompletableFuture<Optional<SkinData>> resolveSkinAsync(String input) {
        return CompletableFuture.supplyAsync(() -> resolveSkinBlocking(input), executor);
    }

    public Optional<SkinData> resolveSkinBlocking(String input) {
        if (input == null || input.isBlank()) {
            return Optional.empty();
        }
        String trimmed = input.trim();
        if (isUrl(trimmed)) {
            return fetchMineSkinFromUrl(trimmed);
        }
        if (isValidUsername(trimmed)) {
            return fetchMojangSkin(trimmed);
        }
        return Optional.empty();
    }

    public Optional<SkinData> fetchMojangSkin(String username) {
        String key = username.toLowerCase(Locale.ROOT);
        long now = System.currentTimeMillis();
        CacheEntry cached = cache.get(key);
        if (cached != null && !cached.isExpired(now)) {
            return Optional.ofNullable(cached.skin());
        }

        try {
            Optional<String> uuidOpt = queryMojangUuid(username);
            if (uuidOpt.isEmpty()) {
                cache.put(key, new CacheEntry(null, now + negativeTtlMillis));
                return Optional.empty();
            }

            Optional<SkinData> skinOpt = querySessionTextures(uuidOpt.get());
            if (skinOpt.isPresent()) {
                cache.put(key, new CacheEntry(skinOpt.get(), now + positiveTtlMillis));
            } else {
                cache.put(key, new CacheEntry(null, now + negativeTtlMillis));
            }
            return skinOpt;
        } catch (Exception ex) {
            logger.log(Level.FINE, "Failed to fetch Mojang skin for " + username + ": " + ex.getMessage());
            return Optional.empty();
        }
    }

    public Optional<SkinData> fetchMineSkinFromUrl(String imageUrl) {
        String key = imageUrl.toLowerCase(Locale.ROOT);
        long now = System.currentTimeMillis();
        CacheEntry cached = cache.get(key);
        if (cached != null && !cached.isExpired(now)) {
            return Optional.ofNullable(cached.skin());
        }

        try {
            JsonObject payload = new JsonObject();
            payload.addProperty("url", imageUrl);
            payload.addProperty("visibility", "unlisted");

            HttpRequest.Builder reqBuilder = HttpRequest.newBuilder()
                    .uri(URI.create(MINESKIN_QUEUE_URL))
                    .timeout(requestTimeout)
                    .header("User-Agent", "SkinPlugin/1.0")
                    .header("Content-Type", "application/json")
                    .POST(HttpRequest.BodyPublishers.ofString(GSON.toJson(payload), StandardCharsets.UTF_8));
            if (!mineSkinApiKey.isEmpty()) {
                reqBuilder.header("Authorization", "Bearer " + mineSkinApiKey);
            }

            HttpResponse<String> resp = httpClient.send(reqBuilder.build(), HttpResponse.BodyHandlers.ofString());
            if (resp.statusCode() < 200 || resp.statusCode() >= 300) {
                logger.log(Level.FINE, "MineSkin queue HTTP " + resp.statusCode() + " for " + imageUrl);
                return Optional.empty();
            }

            MineSkinPollResult result = parseMineSkinResponse(resp.body());
            if (result.completed() && result.skin() != null) {
                cache.put(key, new CacheEntry(result.skin(), now + positiveTtlMillis));
                return Optional.of(result.skin());
            }
            if (result.failed() || result.jobId() == null) {
                return Optional.empty();
            }

            String jobId = result.jobId();
            for (int attempt = 0; attempt < 12; attempt++) {
                Thread.sleep(1000L);
                HttpRequest.Builder pollBuilder = HttpRequest.newBuilder()
                        .uri(URI.create(MINESKIN_QUEUE_URL + "/" + jobId))
                        .timeout(requestTimeout)
                        .header("User-Agent", "SkinPlugin/1.0")
                        .GET();
                if (!mineSkinApiKey.isEmpty()) {
                    pollBuilder.header("Authorization", "Bearer " + mineSkinApiKey);
                }

                HttpResponse<String> pollResp = httpClient.send(pollBuilder.build(), HttpResponse.BodyHandlers.ofString());
                if (pollResp.statusCode() < 200 || pollResp.statusCode() >= 300) {
                    continue;
                }
                MineSkinPollResult pollResult = parseMineSkinResponse(pollResp.body());
                if (pollResult.completed() && pollResult.skin() != null) {
                    cache.put(key, new CacheEntry(pollResult.skin(), System.currentTimeMillis() + positiveTtlMillis));
                    return Optional.of(pollResult.skin());
                }
                if (pollResult.failed()) {
                    return Optional.empty();
                }
            }
            return Optional.empty();
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            return Optional.empty();
        } catch (Exception ex) {
            logger.log(Level.FINE, "Failed to generate MineSkin texture for URL " + imageUrl + ": " + ex.getMessage());
            return Optional.empty();
        }
    }

    private Optional<String> queryMojangUuid(String username) throws IOException, InterruptedException {
        HttpRequest req = HttpRequest.newBuilder()
                .uri(URI.create(MOJANG_PROFILE_URL + username))
                .timeout(requestTimeout)
                .GET()
                .build();
        HttpResponse<String> resp = httpClient.send(req, HttpResponse.BodyHandlers.ofString());
        if (resp.statusCode() != 200) {
            return Optional.empty();
        }
        return parseUuidFromProfileJson(resp.body());
    }

    private Optional<SkinData> querySessionTextures(String rawUuid) throws IOException, InterruptedException {
        HttpRequest req = HttpRequest.newBuilder()
                .uri(URI.create(SESSION_PROFILE_URL + rawUuid + "?unsigned=false"))
                .timeout(requestTimeout)
                .GET()
                .build();
        HttpResponse<String> resp = httpClient.send(req, HttpResponse.BodyHandlers.ofString());
        if (resp.statusCode() != 200) {
            return Optional.empty();
        }
        return parseTextureFromSessionJson(resp.body());
    }

    public static Optional<String> parseUuidFromProfileJson(String json) {
        if (json == null || json.isBlank()) {
            return Optional.empty();
        }
        JsonElement el = JsonParser.parseString(json);
        if (!el.isJsonObject()) {
            return Optional.empty();
        }
        JsonElement idEl = el.getAsJsonObject().get("id");
        if (idEl == null || idEl.isJsonNull()) {
            return Optional.empty();
        }
        String id = idEl.getAsString().trim();
        return id.isEmpty() ? Optional.empty() : Optional.of(id);
    }

    public static Optional<SkinData> parseTextureFromSessionJson(String json) {
        if (json == null || json.isBlank()) {
            return Optional.empty();
        }
        JsonElement el = JsonParser.parseString(json);
        if (!el.isJsonObject()) {
            return Optional.empty();
        }
        JsonArray props = el.getAsJsonObject().getAsJsonArray("properties");
        if (props == null) {
            return Optional.empty();
        }
        for (JsonElement propEl : props) {
            if (!propEl.isJsonObject()) {
                continue;
            }
            JsonObject prop = propEl.getAsJsonObject();
            JsonElement nameEl = prop.get("name");
            if (nameEl != null && "textures".equals(nameEl.getAsString())) {
                JsonElement valEl = prop.get("value");
                JsonElement sigEl = prop.get("signature");
                if (valEl != null && !valEl.isJsonNull()) {
                    String sig = (sigEl != null && !sigEl.isJsonNull()) ? sigEl.getAsString() : null;
                    return Optional.of(new SkinData(valEl.getAsString(), sig));
                }
            }
        }
        return Optional.empty();
    }

    public static MineSkinPollResult parseMineSkinResponse(String json) {
        if (json == null || json.isBlank()) {
            return new MineSkinPollResult(false, true, null, null);
        }
        JsonElement el = JsonParser.parseString(json);
        if (!el.isJsonObject()) {
            return new MineSkinPollResult(false, true, null, null);
        }
        JsonObject root = el.getAsJsonObject();

        JsonObject skinObj = root.has("skin") && root.get("skin").isJsonObject()
                ? root.getAsJsonObject("skin")
                : null;
        if (skinObj != null && skinObj.has("texture") && skinObj.get("texture").isJsonObject()) {
            JsonObject texObj = skinObj.getAsJsonObject("texture");
            JsonObject dataObj = texObj.has("data") && texObj.get("data").isJsonObject()
                    ? texObj.getAsJsonObject("data")
                    : texObj;
            JsonElement valEl = dataObj.get("value");
            JsonElement sigEl = dataObj.get("signature");
            if (valEl != null && !valEl.isJsonNull()) {
                String sig = (sigEl != null && !sigEl.isJsonNull()) ? sigEl.getAsString() : null;
                return new MineSkinPollResult(true, false, null, new SkinData(valEl.getAsString(), sig));
            }
        }

        if (root.has("job") && root.get("job").isJsonObject()) {
            JsonObject job = root.getAsJsonObject("job");
            String jobId = job.has("id") && !job.get("id").isJsonNull() ? job.get("id").getAsString() : null;
            String status = job.has("status") && !job.get("status").isJsonNull()
                    ? job.get("status").getAsString().toLowerCase(Locale.ROOT)
                    : "";
            if ("failed".equals(status) || "error".equals(status)) {
                return new MineSkinPollResult(false, true, jobId, null);
            }
            return new MineSkinPollResult(false, false, jobId, null);
        }

        return new MineSkinPollResult(false, true, null, null);
    }

    private synchronized void loadStoredSkins() {
        if (!Files.exists(skinsPath)) {
            return;
        }
        try {
            String raw = Files.readString(skinsPath, StandardCharsets.UTF_8);
            Map<String, StoredSkin> loaded = GSON.fromJson(raw, STORAGE_TYPE);
            if (loaded != null) {
                for (var entry : loaded.entrySet()) {
                    try {
                        UUID uuid = UUID.fromString(entry.getKey());
                        if (entry.getValue() != null && entry.getValue().value() != null) {
                            storedSkins.put(uuid, entry.getValue());
                        }
                    } catch (IllegalArgumentException ignored) {
                    }
                }
            }
        } catch (IOException ex) {
            logger.log(Level.WARNING, "Failed to load skins.json", ex);
        }
    }

    private synchronized void persistStoredSkins() {
        try {
            if (skinsPath.getParent() != null) {
                Files.createDirectories(skinsPath.getParent());
            }
            Map<String, StoredSkin> serializable = new HashMap<>();
            for (var entry : storedSkins.entrySet()) {
                serializable.put(entry.getKey().toString(), entry.getValue());
            }
            Files.writeString(skinsPath, GSON.toJson(serializable), StandardCharsets.UTF_8);
        } catch (IOException ex) {
            logger.log(Level.WARNING, "Failed to save skins.json", ex);
        }
    }
}
