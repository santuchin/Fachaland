package dev.authenticator.listener;

import dev.authenticator.AuthenticatorPlugin;
import dev.authenticator.config.LanguageManager;
import dev.authenticator.config.PluginConfig;
import dev.authenticator.crypto.PasswordHasher;
import dev.authenticator.crypto.PasswordPolicy;
import dev.authenticator.security.LockoutManager;
import dev.authenticator.security.SessionManager;
import dev.authenticator.security.SessionManager.AuthPhase;
import dev.authenticator.security.SessionManager.AuthSession;
import dev.authenticator.storage.AccountRecord;
import dev.authenticator.storage.DatabaseManager;
import io.papermc.paper.event.player.AsyncChatEvent;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.sql.SQLException;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.logging.Level;

public final class AuthChatListener implements Listener {

    private final AuthenticatorPlugin plugin;
    private final PluginConfig config;
    private final LanguageManager lang;
    private final DatabaseManager database;
    private final PasswordHasher hasher;
    private final PasswordPolicy policy;
    private final LockoutManager lockoutManager;
    private final SessionManager sessionManager;

    public AuthChatListener(
            AuthenticatorPlugin plugin,
            PluginConfig config,
            LanguageManager lang,
            DatabaseManager database,
            PasswordHasher hasher,
            PasswordPolicy policy,
            LockoutManager lockoutManager,
            SessionManager sessionManager
    ) {
        this.plugin = plugin;
        this.config = config;
        this.lang = lang;
        this.database = database;
        this.hasher = hasher;
        this.policy = policy;
        this.lockoutManager = lockoutManager;
        this.sessionManager = sessionManager;
    }

    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = false)
    public void onAsyncChat(AsyncChatEvent event) {
        Player player = event.getPlayer();
        UUID uuid = player.getUniqueId();
        AuthSession session = sessionManager.getSession(uuid);
        if (session == null || session.phase() == AuthPhase.AUTHENTICATED) {
            return;
        }

        event.setCancelled(true);
        event.viewers().clear();

        String input = PlainTextComponentSerializer.plainText().serialize(event.message());
        if (!session.tryBeginVerification()) {
            showFeedback(player, session, lang.message(player, "verifying"), 1500L);
            return;
        }

        switch (session.phase()) {
            case REGISTER_ENTER -> handleRegisterEnter(player, session, input);
            case REGISTER_CONFIRM -> handleRegisterConfirm(player, session, input);
            case LOGIN -> handleLogin(player, session, input);
            case AUTHENTICATED -> session.endVerification();
        }
    }

    private void handleRegisterEnter(Player player, AuthSession session, String input) {
        PasswordPolicy.ValidationResult check = policy.validate(input, session.username());
        if (!check.valid()) {
            showFeedback(player, session, lang.message(player, check.reasonKey(), Map.of(
                    "min", String.valueOf(config.minPasswordLength()),
                    "max", String.valueOf(config.maxPasswordLength())
            )), 3500L);
            session.endVerification();
            return;
        }
        session.setPendingPasswordCandidate(input);
        session.setPhase(AuthPhase.REGISTER_CONFIRM);
        session.clearFeedback();
        session.endVerification();
        refreshPromptMainThread(player);
    }

    private void handleRegisterConfirm(Player player, AuthSession session, String input) {
        String candidate = session.pendingPasswordCandidate();
        session.clearPendingPasswordCandidate();

        if (candidate == null || !constantTimeEquals(candidate, input)) {
            session.setPhase(AuthPhase.REGISTER_ENTER);
            session.endVerification();
            showFeedback(player, session, lang.message(player, "register-mismatch"), 3500L);
            return;
        }

        try {
            if (database.countAccountsByIp(session.ip()) >= config.maxAccountsPerIp()) {
                session.endVerification();
                Bukkit.getScheduler().runTask(plugin, () ->
                        player.kick(lang.message(player, "kick-ip-account-limit")));
                return;
            }
        } catch (SQLException ex) {
            plugin.getLogger().log(Level.SEVERE, "DB error checking IP account limit", ex);
            session.endVerification();
            return;
        }

        hasher.hashAsync(input).whenComplete((hash, err) -> {
            if (err != null || hash == null) {
                plugin.getLogger().log(Level.SEVERE, "Argon2id hashing failed for " + session.username(), err);
                session.endVerification();
                return;
            }

            long now = System.currentTimeMillis();
            AccountRecord record = new AccountRecord(
                    session.uuid(),
                    session.username(),
                    session.usernameLower(),
                    hash,
                    session.ip(),
                    session.ip(),
                    now,
                    now,
                    now
            );

            try {
                database.createAccount(record);
                database.appendAuditLog("REGISTER_SUCCESS", session.username(), session.uuid(), session.ip(), null);
            } catch (SQLException ex) {
                plugin.getLogger().log(Level.SEVERE, "Failed to persist new account for " + session.username(), ex);
                session.endVerification();
                return;
            }

            Bukkit.getScheduler().runTask(plugin, () -> {
                if (player.isOnline()) {
                    plugin.completeAuthentication(player, session);
                } else {
                    sessionManager.removeSession(session.uuid());
                }
            });
        });
    }

    private void handleLogin(Player player, AuthSession session, String input) {
        Optional<AccountRecord> accountOpt;
        try {
            accountOpt = database.findAccountByUuid(session.uuid());
            if (accountOpt.isEmpty()) {
                accountOpt = database.findAccountByUsernameLower(session.usernameLower());
            }
        } catch (SQLException ex) {
            plugin.getLogger().log(Level.SEVERE, "DB error loading account for " + session.username(), ex);
            session.endVerification();
            return;
        }

        if (accountOpt.isEmpty()) {
            session.setPhase(AuthPhase.REGISTER_ENTER);
            session.clearFeedback();
            session.endVerification();
            refreshPromptMainThread(player);
            return;
        }

        AccountRecord account = accountOpt.get();
        hasher.verifyAsync(input, account.passwordHash()).whenComplete((matched, err) -> {
            if (err != null) {
                plugin.getLogger().log(Level.SEVERE, "Argon2id verify error for " + session.username(), err);
                session.endVerification();
                return;
            }

            long now = System.currentTimeMillis();
            if (Boolean.TRUE.equals(matched)) {
                try {
                    database.updateLastLogin(account.uuid(), session.ip(), now);
                    lockoutManager.clearUserLockout(session.usernameLower());
                    lockoutManager.clearIpLockoutIfUnlocked(session.ip(), now);
                    database.appendAuditLog("LOGIN_SUCCESS", session.username(), session.uuid(), session.ip(), null);
                } catch (SQLException ex) {
                    plugin.getLogger().log(Level.WARNING, "Failed to update login metadata", ex);
                }

                Bukkit.getScheduler().runTask(plugin, () -> {
                    if (player.isOnline()) {
                        plugin.completeAuthentication(player, session);
                    } else {
                        sessionManager.removeSession(session.uuid());
                    }
                });
                return;
            }

            int attempts = session.incrementFailedAttempts();
            int remaining = Math.max(0, config.maxAttemptsPerSession() - attempts);

            LockoutManager.LockoutResult lockoutResult = null;
            try {
                lockoutResult = lockoutManager.recordFailure(session.ip(), session.usernameLower(), now);
                database.appendAuditLog("LOGIN_FAILURE", session.username(), session.uuid(), session.ip(),
                        "Attempt " + attempts + "/" + config.maxAttemptsPerSession());
                if (lockoutResult.locked()) {
                    database.appendAuditLog("LOCKOUT_TRIGGERED", session.username(), session.uuid(), session.ip(),
                            "Failures=" + lockoutResult.failureCount());
                }
            } catch (SQLException ex) {
                plugin.getLogger().log(Level.WARNING, "Failed to record login failure", ex);
            }

            boolean shouldKick = attempts >= config.maxAttemptsPerSession()
                    || (lockoutResult != null && lockoutResult.locked());
            if (shouldKick) {
                LockoutManager.LockoutResult finalLockout = lockoutResult;
                Bukkit.getScheduler().runTask(plugin, () -> {
                    if (player.isOnline()) {
                        if (finalLockout != null && finalLockout.locked()) {
                            String timeStr = LockoutManager.formatRemainingTime(finalLockout.lockedUntil() - System.currentTimeMillis());
                            player.kick(lang.message(player, "kick-locked-out", Map.of("time", timeStr)));
                        } else {
                            player.kick(lang.message(player, "kick-too-many-attempts"));
                        }
                    }
                });
                return;
            }

            showFeedback(player, session, lang.message(player, "wrong-password", Map.of("remaining", String.valueOf(remaining))), 3500L);
            session.endVerification();
        });
    }

    private void showFeedback(Player player, AuthSession session, Component message, long durationMillis) {
        session.setFeedback(message, durationMillis);
        refreshPromptMainThread(player);
    }

    private void refreshPromptMainThread(Player player) {
        UUID uuid = player.getUniqueId();
        Runnable task = () -> {
            Player online = Bukkit.getPlayer(uuid);
            AuthSession current = sessionManager.getSession(uuid);
            if (online != null && online.isOnline() && current != null && sessionManager.isUnauthenticated(uuid)) {
                plugin.sendAuthPrompt(online, current);
            }
        };
        if (Bukkit.isPrimaryThread()) {
            task.run();
        } else {
            Bukkit.getScheduler().runTask(plugin, task);
        }
    }

    private static boolean constantTimeEquals(String a, String b) {
        return MessageDigest.isEqual(
                a.getBytes(StandardCharsets.UTF_8),
                b.getBytes(StandardCharsets.UTF_8)
        );
    }
}
