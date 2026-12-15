package dev.authenticator;

import com.destroystokyo.paper.profile.PlayerProfile;
import dev.authenticator.command.AuthCommand;
import dev.authenticator.config.LanguageManager;
import dev.authenticator.config.PluginConfig;
import dev.authenticator.crypto.PasswordHasher;
import dev.authenticator.crypto.PasswordPolicy;
import dev.authenticator.limbo.LimboManager;
import dev.authenticator.listener.AuthChatListener;
import dev.authenticator.listener.ConnectionListener;
import dev.authenticator.listener.IsolationListener;
import dev.authenticator.security.LimboPacketGuard;
import dev.authenticator.security.LockoutManager;
import dev.authenticator.security.LogFilter;
import dev.authenticator.security.SessionManager;
import dev.authenticator.security.SessionManager.AuthPhase;
import dev.authenticator.security.SessionManager.AuthSession;
import dev.authenticator.state.StateManager;
import dev.authenticator.storage.DatabaseManager;
import dev.authenticator.storage.PlayerSnapshot;
import io.netty.channel.ChannelPipeline;
import io.papermc.paper.network.ChannelInitializeListenerHolder;
import io.papermc.paper.plugin.lifecycle.event.types.LifecycleEvents;
import net.kyori.adventure.bossbar.BossBar;
import net.kyori.adventure.key.Key;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.title.Title;
import net.minecraft.network.protocol.game.ClientboundChangeDifficultyPacket;
import net.minecraft.network.protocol.game.ClientboundPlayerInfoUpdatePacket;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.storage.LevelData;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.craftbukkit.entity.CraftPlayer;
import org.bukkit.entity.Player;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.scheduler.BukkitTask;

import java.nio.file.Path;
import java.sql.SQLException;
import java.time.Duration;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.logging.Level;

public final class AuthenticatorPlugin extends JavaPlugin {

    private static final Key PACKET_GUARD_KEY = Key.key("authenticator", "limbo_packet_guard");
    private static final String PACKET_GUARD_HANDLER = "authenticator_limbo_guard";

    private PluginConfig pluginConfig;
    private LanguageManager languageManager;
    private DatabaseManager databaseManager;
    private PasswordHasher passwordHasher;
    private PasswordPolicy passwordPolicy;
    private LockoutManager lockoutManager;
    private SessionManager sessionManager;
    private LimboManager limboManager;
    private StateManager stateManager;
    private LogFilter logFilter;
    private BukkitTask autosaveTask;

    @Override
    public void onEnable() {
        saveDefaultConfig();
        this.pluginConfig = new PluginConfig(getConfig());
        this.languageManager = new LanguageManager(
                this,
                pluginConfig.defaultLanguage(),
                pluginConfig.perPlayerLanguage()
        );
        this.languageManager.load();

        Path dbPath = getDataFolder().toPath().resolve("authenticator.db");
        this.databaseManager = new DatabaseManager(dbPath);
        try {
            this.databaseManager.init();
        } catch (SQLException ex) {
            getLogger().log(Level.SEVERE, "Failed to initialize SQLite database; disabling Authenticator", ex);
            getServer().getPluginManager().disablePlugin(this);
            return;
        }

        this.passwordHasher = new PasswordHasher(
                pluginConfig.argon2MemoryKib(),
                pluginConfig.argon2Iterations(),
                pluginConfig.argon2Parallelism(),
                pluginConfig.argon2OutputLength(),
                pluginConfig.argon2SaltLength(),
                pluginConfig.maxConcurrentHashes()
        );
        this.passwordPolicy = new PasswordPolicy(
                pluginConfig.minPasswordLength(),
                pluginConfig.maxPasswordLength()
        );
        this.lockoutManager = new LockoutManager(
                databaseManager,
                pluginConfig.lockoutTiers(),
                pluginConfig.lockoutDecayHours()
        );
        this.sessionManager = new SessionManager();
        this.limboManager = new LimboManager(this, pluginConfig, sessionManager);
        this.limboManager.initLimboWorld();

        this.stateManager = new StateManager(this, databaseManager, limboManager, sessionManager);

        this.logFilter = new LogFilter(sessionManager);
        this.logFilter.install();

        ChannelInitializeListenerHolder.addListener(PACKET_GUARD_KEY, channel -> {
            ChannelPipeline pipeline = channel.pipeline();
            if (pipeline.get(PACKET_GUARD_HANDLER) == null && pipeline.get("packet_handler") != null) {
                pipeline.addBefore("packet_handler", PACKET_GUARD_HANDLER, new LimboPacketGuard(sessionManager));
            }
        });

        var pm = getServer().getPluginManager();
        pm.registerEvents(new ConnectionListener(
                this,
                pluginConfig,
                languageManager,
                databaseManager,
                lockoutManager,
                sessionManager,
                limboManager,
                stateManager
        ), this);
        pm.registerEvents(new IsolationListener(sessionManager, limboManager), this);
        pm.registerEvents(new AuthChatListener(
                this,
                pluginConfig,
                languageManager,
                databaseManager,
                passwordHasher,
                passwordPolicy,
                lockoutManager,
                sessionManager
        ), this);

        AuthCommand authCommand = new AuthCommand(
                this,
                pluginConfig,
                languageManager,
                databaseManager,
                passwordHasher,
                passwordPolicy,
                lockoutManager,
                sessionManager,
                stateManager
        );
        getLifecycleManager().registerEventHandler(LifecycleEvents.COMMANDS, event ->
                event.registrar().register(
                        authCommand.buildNode(),
                        "Authentication management command"
                )
        );

        long autosaveTicks = pluginConfig.autosaveIntervalSeconds() * 20L;
        this.autosaveTask = Bukkit.getScheduler().runTaskTimer(this, () -> {
            for (Player online : Bukkit.getOnlinePlayers()) {
                if (sessionManager.isAuthenticated(online.getUniqueId())) {
                    stateManager.captureAndPersistSnapshot(online, null, false, false);
                }
            }
        }, autosaveTicks, autosaveTicks);

        getLogger().info("Authenticator enabled (Paper 26.3 / Argon2id / SQLite WAL).");
    }

    @Override
    public void onDisable() {
        if (autosaveTask != null) {
            autosaveTask.cancel();
            autosaveTask = null;
        }
        if (sessionManager != null && stateManager != null) {
            for (Player online : Bukkit.getOnlinePlayers()) {
                UUID uuid = online.getUniqueId();
                if (sessionManager.isAuthenticated(uuid)) {
                    stateManager.captureAndPersistSnapshot(online, null, true, true);
                    stateManager.wipeLivePlayerForLimbo(online);
                }
                sessionManager.removeSession(uuid);
            }
        }
        if (logFilter != null) {
            logFilter.uninstall();
        }
        ChannelInitializeListenerHolder.removeListener(PACKET_GUARD_KEY);
        if (passwordHasher != null) {
            passwordHasher.shutdown();
        }
        if (databaseManager != null) {
            databaseManager.close();
        }
    }

    public void startAuthTasks(Player player, AuthSession session) {
        UUID uuid = player.getUniqueId();
        BossBar timerBar = BossBar.bossBar(
                languageManager.message(player, "prompt-timer-bossbar",
                        Map.of("seconds", String.valueOf(session.remainingTimeoutSeconds()))),
                1.0f,
                BossBar.Color.YELLOW,
                BossBar.Overlay.PROGRESS
        );
        session.setTimerBossBar(timerBar);
        player.showBossBar(timerBar);

        sendAuthPrompt(player, session);

        BukkitTask timeoutTask = Bukkit.getScheduler().runTaskLater(this, () -> {
            Player online = Bukkit.getPlayer(uuid);
            if (online != null && online.isOnline() && sessionManager.isUnauthenticated(uuid)) {
                online.kick(languageManager.message(online, "kick-timeout"));
            }
        }, session.timeoutSeconds() * 20L);
        session.setTimeoutTask(timeoutTask);

        BukkitTask promptTask = Bukkit.getScheduler().runTaskTimer(this, () -> {
            Player online = Bukkit.getPlayer(uuid);
            if (online == null || !online.isOnline() || !sessionManager.isUnauthenticated(uuid)) {
                session.cancelTasks();
                return;
            }
            sendAuthPrompt(online, session);
        }, 20L, 20L);
        session.setPromptTask(promptTask);
    }

    public void sendAuthPrompt(Player player, AuthSession session) {
        Title.Times times = Title.Times.times(
                Duration.ZERO,
                Duration.ofSeconds(2),
                Duration.ofMillis(300)
        );
        int remainingSeconds = session.remainingTimeoutSeconds();
        String remaining = String.valueOf(remainingSeconds);
        Component title;
        Component subtitle;

        if (session.phase() == AuthPhase.LOGIN) {
            title = languageManager.message(player, "prompt-login-title");
            subtitle = languageManager.message(player, "prompt-login-subtitle");
        } else if (session.phase() == AuthPhase.REGISTER_CONFIRM) {
            title = languageManager.message(player, "prompt-register-confirm-title");
            subtitle = languageManager.message(player, "prompt-register-confirm-subtitle");
        } else {
            title = languageManager.message(player, "prompt-register-enter-title");
            subtitle = languageManager.message(player, "prompt-register-enter-subtitle");
        }

        player.showTitle(Title.title(title, subtitle, times));

        BossBar bar = session.timerBossBar();
        if (bar != null) {
            float progress = session.timeoutSeconds() > 0
                    ? Math.max(0.0f, Math.min(1.0f, (float) remainingSeconds / (float) session.timeoutSeconds()))
                    : 0.0f;
            bar.name(languageManager.message(player, "prompt-timer-bossbar", Map.of("seconds", remaining)));
            bar.progress(progress);
            bar.color(remainingSeconds <= 10 ? BossBar.Color.RED : BossBar.Color.YELLOW);
        }

        Component feedback = session.activeFeedback();
        if (feedback != null) {
            player.sendActionBar(feedback);
            session.setFeedbackDisplayed(true);
        } else if (session.consumeFeedbackDisplayed()) {
            player.sendActionBar(Component.empty());
        }
    }

    public void completeAuthentication(Player player, AuthSession session) {
        UUID uuid = player.getUniqueId();
        sessionManager.markAuthenticated(uuid);
        BossBar bar = session.timerBossBar();
        if (bar != null) {
            player.hideBossBar(bar);
            session.setTimerBossBar(null);
        }
        player.clearTitle();
        player.sendActionBar(Component.empty());

        if (session.savedTextures() != null) {
            PlayerProfile profile = player.getPlayerProfile();
            profile.setProperty(session.savedTextures());
            player.setPlayerProfile(profile);
            session.setSavedTextures(null);
        }

        ServerPlayer serverPlayer = ((CraftPlayer) player).getHandle();
        serverPlayer.level().getServer().getPlayerList().sendPlayerPermissionLevel(serverPlayer);
        serverPlayer.connection.send(ClientboundPlayerInfoUpdatePacket.updateListed(uuid, true));
        serverPlayer.getAdvancements().reload(serverPlayer.level().getServer().getAdvancements());
        serverPlayer.getAdvancements().flushDirty(serverPlayer, true);
        serverPlayer.getRecipeBook().sendInitialRecipeBook(serverPlayer);

        Optional<PlayerSnapshot> snapshotOpt = Optional.empty();
        try {
            snapshotOpt = databaseManager.findSnapshot(uuid);
        } catch (SQLException ex) {
            getLogger().log(Level.SEVERE, "Failed to load snapshot for " + player.getName(), ex);
        }

        World defaultWorld = Bukkit.getWorlds().stream()
                .filter(w -> !limboManager.isLimboWorld(w))
                .findFirst()
                .orElse(null);
        Location fallbackSpawn = defaultWorld != null ? defaultWorld.getSpawnLocation() : null;

        stateManager.restorePlayerState(player, snapshotOpt.orElse(null), fallbackSpawn);

        LevelData levelData = serverPlayer.level().getLevelData();
        serverPlayer.connection.send(new ClientboundChangeDifficultyPacket(
                levelData.getDifficulty(),
                levelData.isDifficultyLocked()
        ));

        limboManager.revealToAuthenticated(player);

        Component joinMsg = session.pendingJoinMessage();
        session.setPendingJoinMessage(null);
        if (joinMsg == null) {
            joinMsg = Component.translatable("multiplayer.player.joined", NamedTextColor.YELLOW, player.teamDisplayName());
        }
        for (Player other : Bukkit.getOnlinePlayers()) {
            if (sessionManager.isAuthenticated(other.getUniqueId())) {
                other.sendMessage(joinMsg);
            }
        }
        Bukkit.getConsoleSender().sendMessage(joinMsg);
    }
}
