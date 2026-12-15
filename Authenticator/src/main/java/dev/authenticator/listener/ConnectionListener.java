package dev.authenticator.listener;

import com.destroystokyo.paper.event.server.PaperServerListPingEvent;
import com.destroystokyo.paper.profile.PlayerProfile;
import com.destroystokyo.paper.profile.ProfileProperty;
import dev.authenticator.AuthenticatorPlugin;
import dev.authenticator.config.LanguageManager;
import dev.authenticator.config.PluginConfig;
import dev.authenticator.limbo.LimboManager;
import dev.authenticator.security.LockoutManager;
import dev.authenticator.security.SessionManager;
import dev.authenticator.security.SessionManager.AuthPhase;
import dev.authenticator.security.SessionManager.AuthSession;
import dev.authenticator.security.SessionManager.PendingLoginContext;
import dev.authenticator.state.StateManager;
import dev.authenticator.storage.AccountRecord;
import dev.authenticator.storage.DatabaseManager;
import dev.authenticator.storage.PlayerSnapshot;
import io.papermc.paper.event.player.AsyncPlayerSpawnLocationEvent;
import net.kyori.adventure.bossbar.BossBar;
import net.kyori.adventure.text.Component;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.AsyncPlayerPreLoginEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerLocaleChangeEvent;
import org.bukkit.event.player.PlayerQuitEvent;

import java.sql.SQLException;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalLong;
import java.util.UUID;
import java.util.logging.Level;
import java.util.regex.Pattern;

public final class ConnectionListener implements Listener {

    private static final Pattern VALID_USERNAME = Pattern.compile("^[a-zA-Z0-9_]{3,16}$");

    private final AuthenticatorPlugin plugin;
    private final PluginConfig config;
    private final LanguageManager lang;
    private final DatabaseManager database;
    private final LockoutManager lockoutManager;
    private final SessionManager sessionManager;
    private final LimboManager limboManager;
    private final StateManager stateManager;

    public ConnectionListener(
            AuthenticatorPlugin plugin,
            PluginConfig config,
            LanguageManager lang,
            DatabaseManager database,
            LockoutManager lockoutManager,
            SessionManager sessionManager,
            LimboManager limboManager,
            StateManager stateManager
    ) {
        this.plugin = plugin;
        this.config = config;
        this.lang = lang;
        this.database = database;
        this.lockoutManager = lockoutManager;
        this.sessionManager = sessionManager;
        this.limboManager = limboManager;
        this.stateManager = stateManager;
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void onServerListPing(PaperServerListPingEvent event) {
        if (config.hideServerListPlayers()) {
            event.getListedPlayers().clear();
        }
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onAsyncPreLogin(AsyncPlayerPreLoginEvent event) {
        String username = event.getName();
        UUID uuid = event.getUniqueId();
        String ip = event.getAddress() != null ? event.getAddress().getHostAddress() : "unknown";

        if (!VALID_USERNAME.matcher(username).matches()) {
            event.disallow(
                    AsyncPlayerPreLoginEvent.Result.KICK_OTHER,
                    lang.message("kick-invalid-username")
            );
            auditQuiet("INVALID_USERNAME_BLOCKED", username, uuid, ip, "Regex mismatch");
            return;
        }

        String usernameLower = username.toLowerCase(Locale.ROOT);
        if (sessionManager.isUsernameOnline(usernameLower)) {
            event.disallow(
                    AsyncPlayerPreLoginEvent.Result.KICK_OTHER,
                    lang.message("kick-duplicate-session")
            );
            auditQuiet("DUPLICATE_SESSION_BLOCKED", username, uuid, ip, "Username already online");
            return;
        }

        try {
            long now = System.currentTimeMillis();
            OptionalLong lockedUntil = lockoutManager.getLockedUntil(ip, usernameLower, now);
            if (lockedUntil.isPresent()) {
                String formatted = LockoutManager.formatRemainingTime(lockedUntil.getAsLong() - now);
                event.disallow(
                        AsyncPlayerPreLoginEvent.Result.KICK_OTHER,
                        lang.message("kick-locked-out", Map.of("time", formatted))
                );
                auditQuiet("LOCKOUT_REJECTED", username, uuid, ip, "Remaining " + formatted);
                return;
            }

            Optional<AccountRecord> existingByLower = database.findAccountByUsernameLower(usernameLower);
            if (existingByLower.isPresent() && !existingByLower.get().username().equals(username)) {
                event.disallow(
                        AsyncPlayerPreLoginEvent.Result.KICK_OTHER,
                        lang.message("kick-case-spoof")
                );
                auditQuiet("CASE_SPOOF_BLOCKED", username, uuid, ip,
                        "Expected " + existingByLower.get().username());
                return;
            }

            if (sessionManager.getUnauthCountForIp(ip) >= config.maxConcurrentUnauthPerIp()) {
                event.disallow(
                        AsyncPlayerPreLoginEvent.Result.KICK_OTHER,
                        lang.message("kick-ip-concurrent-limit")
                );
                auditQuiet("IP_CONCURRENT_LIMIT_BLOCKED", username, uuid, ip, "Unauth limit reached");
                return;
            }

            boolean registered = existingByLower.isPresent() || database.findAccountByUuid(uuid).isPresent();
            if (!registered && database.countAccountsByIp(ip) >= config.maxAccountsPerIp()) {
                event.disallow(
                        AsyncPlayerPreLoginEvent.Result.KICK_OTHER,
                        lang.message("kick-ip-account-limit")
                );
                auditQuiet("IP_ACCOUNT_LIMIT_BLOCKED", username, uuid, ip, "Max accounts per IP reached");
                return;
            }

            Optional<PlayerSnapshot> snapshotOpt = database.findSnapshot(uuid);
            boolean hasCleanQuit = snapshotOpt.isPresent() && snapshotOpt.get().cleanQuit();
            sessionManager.putPendingContext(new PendingLoginContext(
                    uuid,
                    username,
                    ip,
                    registered,
                    hasCleanQuit
            ));
        } catch (SQLException ex) {
            plugin.getLogger().log(Level.SEVERE, "Database error during pre-login for " + username, ex);
            event.disallow(
                    AsyncPlayerPreLoginEvent.Result.KICK_OTHER,
                    lang.message("kick-timeout")
            );
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void onAsyncPreLoginStripTextures(AsyncPlayerPreLoginEvent event) {
        if (event.getLoginResult() != AsyncPlayerPreLoginEvent.Result.ALLOWED) {
            return;
        }
        PlayerProfile profile = event.getPlayerProfile();
        ProfileProperty textures = null;
        for (ProfileProperty prop : profile.getProperties()) {
            if ("textures".equals(prop.getName())) {
                textures = prop;
                break;
            }
        }
        if (textures != null) {
            PendingLoginContext ctx = sessionManager.getPendingContext(event.getUniqueId());
            if (ctx != null) {
                ctx.setSavedTextures(textures);
            }
            profile.removeProperty("textures");
            event.setPlayerProfile(profile);
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void onAsyncSpawnLocation(AsyncPlayerSpawnLocationEvent event) {
        UUID uuid = event.getConnection().getProfile().getId();
        if (uuid != null) {
            PendingLoginContext ctx = sessionManager.getPendingContext(uuid);
            if (ctx != null) {
                Location vanillaSpawn = event.getSpawnLocation();
                if (vanillaSpawn.getWorld() != null && !limboManager.isLimboWorld(vanillaSpawn.getWorld())) {
                    ctx.setFallbackVanillaSpawn(vanillaSpawn.clone());
                }
                ctx.setNewPlayer(event.isNewPlayer());
            }
        }
        event.setSpawnLocation(limboManager.getLimboSpawn());
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onPlayerJoin(PlayerJoinEvent event) {
        Component vanillaJoinMessage = event.joinMessage();
        event.joinMessage(null);
        Player player = event.getPlayer();
        UUID uuid = player.getUniqueId();

        PendingLoginContext ctx = sessionManager.removePendingContext(uuid);
        boolean registered = ctx != null && ctx.registered();
        String ip = ctx != null ? ctx.ip()
                : (player.getAddress() != null && player.getAddress().getAddress() != null
                ? player.getAddress().getAddress().getHostAddress() : "unknown");

        if (ctx != null && !ctx.isNewPlayer() && !ctx.hasCleanQuitSnapshot()) {
            // Either server crashed while player was authenticated or this is an existing player
            // migrating onto a fresh plugin install: persist their vanilla .dat state before wiping.
            stateManager.captureAndPersistSnapshot(player, ctx.fallbackVanillaSpawn(), true, true);
        }

        AuthPhase initialPhase = registered ? AuthPhase.LOGIN : AuthPhase.REGISTER_ENTER;
        int timeoutSeconds = registered ? config.loginTimeoutSeconds() : config.registerTimeoutSeconds();
        AuthSession session = sessionManager.startSession(uuid, player.getName(), ip, initialPhase, timeoutSeconds);
        session.setPendingJoinMessage(vanillaJoinMessage);
        if (ctx != null && ctx.savedTextures() != null) {
            session.setSavedTextures(ctx.savedTextures());
        }
        player.playerListName(null);

        limboManager.hideFromAll(player);
        limboManager.enterLimbo(player);
        plugin.startAuthTasks(player, session);
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void onPlayerJoinEnforceMessage(PlayerJoinEvent event) {
        Player player = event.getPlayer();
        AuthSession session = sessionManager.getSession(player.getUniqueId());
        if (session != null && session.phase() != AuthPhase.AUTHENTICATED) {
            Component customJoin = event.joinMessage();
            if (customJoin != null) {
                session.setPendingJoinMessage(customJoin);
            }
            event.joinMessage(null);
        }
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onPlayerLocaleChange(PlayerLocaleChangeEvent event) {
        Player player = event.getPlayer();
        AuthSession session = sessionManager.getSession(player.getUniqueId());
        if (session != null && session.phase() != AuthPhase.AUTHENTICATED) {
            plugin.sendAuthPrompt(player, session);
        }
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onPlayerQuit(PlayerQuitEvent event) {
        Player player = event.getPlayer();
        UUID uuid = player.getUniqueId();

        if (sessionManager.isAuthenticated(uuid)) {
            Component vanillaQuitMessage = event.quitMessage();
            event.quitMessage(null);
            stateManager.captureAndPersistSnapshot(player, null, true, true);
            stateManager.wipeLivePlayerForLimbo(player);
            if (vanillaQuitMessage != null) {
                for (Player other : Bukkit.getOnlinePlayers()) {
                    if (!other.getUniqueId().equals(uuid) && sessionManager.isAuthenticated(other.getUniqueId())) {
                        other.sendMessage(vanillaQuitMessage);
                    }
                }
                Bukkit.getConsoleSender().sendMessage(vanillaQuitMessage);
            }
        } else {
            event.quitMessage(null);
        }

        AuthSession quittingSession = sessionManager.getSession(uuid);
        if (quittingSession != null) {
            BossBar bar = quittingSession.timerBossBar();
            if (bar != null) {
                player.hideBossBar(bar);
                quittingSession.setTimerBossBar(null);
            }
        }

        sessionManager.removeSession(uuid);
    }

    private void auditQuiet(String type, String username, UUID uuid, String ip, String details) {
        try {
            database.appendAuditLog(type, username, uuid, ip, details);
        } catch (SQLException ex) {
            plugin.getLogger().log(Level.WARNING, "Failed to write audit log: " + type, ex);
        }
    }
}
