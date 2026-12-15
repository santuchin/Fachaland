package dev.authenticator.command;

import com.mojang.brigadier.Command;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.suggestion.Suggestions;
import com.mojang.brigadier.suggestion.SuggestionsBuilder;
import com.mojang.brigadier.tree.LiteralCommandNode;
import dev.authenticator.AuthenticatorPlugin;
import dev.authenticator.config.LanguageManager;
import dev.authenticator.config.PluginConfig;
import dev.authenticator.crypto.PasswordHasher;
import dev.authenticator.crypto.PasswordPolicy;
import dev.authenticator.security.LockoutManager;
import dev.authenticator.security.SessionManager;
import dev.authenticator.state.StateManager;
import dev.authenticator.storage.AccountRecord;
import dev.authenticator.storage.DatabaseManager;
import io.papermc.paper.command.brigadier.CommandSourceStack;
import io.papermc.paper.command.brigadier.Commands;
import org.bukkit.Bukkit;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;

import java.sql.SQLException;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.logging.Level;

public final class AuthCommand {

    private final AuthenticatorPlugin plugin;
    private final PluginConfig config;
    private final LanguageManager lang;
    private final DatabaseManager database;
    private final PasswordHasher hasher;
    private final PasswordPolicy policy;
    private final LockoutManager lockoutManager;
    private final SessionManager sessionManager;
    private final StateManager stateManager;

    public AuthCommand(
            AuthenticatorPlugin plugin,
            PluginConfig config,
            LanguageManager lang,
            DatabaseManager database,
            PasswordHasher hasher,
            PasswordPolicy policy,
            LockoutManager lockoutManager,
            SessionManager sessionManager,
            StateManager stateManager
    ) {
        this.plugin = plugin;
        this.config = config;
        this.lang = lang;
        this.database = database;
        this.hasher = hasher;
        this.policy = policy;
        this.lockoutManager = lockoutManager;
        this.sessionManager = sessionManager;
        this.stateManager = stateManager;
    }

    public LiteralCommandNode<CommandSourceStack> buildNode() {
        return Commands.literal("auth")
                .requires(src -> {
                    CommandSender sender = src.getSender();
                    if (sender instanceof Player player) {
                        return sessionManager.isAuthenticated(player.getUniqueId());
                    }
                    return sender.hasPermission("authenticator.admin");
                })
                .then(Commands.literal("change-password")
                        .requires(src -> src.getSender() instanceof Player p
                                && sessionManager.isAuthenticated(p.getUniqueId()))
                        .then(Commands.argument("current", StringArgumentType.string())
                                .then(Commands.argument("new", StringArgumentType.string())
                                        .then(Commands.argument("confirm", StringArgumentType.string())
                                                .executes(ctx -> executeChangePassword(
                                                        ctx.getSource().getSender(),
                                                        StringArgumentType.getString(ctx, "current"),
                                                        StringArgumentType.getString(ctx, "new"),
                                                        StringArgumentType.getString(ctx, "confirm")
                                                ))))))
                .then(Commands.literal("change-user-password")
                        .requires(src -> isAdminAuthorized(src.getSender()))
                        .then(Commands.argument("player", StringArgumentType.word())
                                .suggests(this::suggestPlayers)
                                .then(Commands.argument("new", StringArgumentType.string())
                                        .then(Commands.argument("confirm", StringArgumentType.string())
                                                .executes(ctx -> executeAdminChangePassword(
                                                        ctx.getSource().getSender(),
                                                        StringArgumentType.getString(ctx, "player"),
                                                        StringArgumentType.getString(ctx, "new"),
                                                        StringArgumentType.getString(ctx, "confirm")
                                                ))))))
                .then(Commands.literal("remove")
                        .requires(src -> isAdminAuthorized(src.getSender()))
                        .then(Commands.argument("player", StringArgumentType.word())
                                .suggests(this::suggestPlayers)
                                .executes(ctx -> executeAdminRemove(
                                        ctx.getSource().getSender(),
                                        StringArgumentType.getString(ctx, "player")
                                ))))
                .build();
    }

    private CompletableFuture<Suggestions> suggestPlayers(
            CommandContext<CommandSourceStack> ctx,
            SuggestionsBuilder builder
    ) {
        if (!isAdminAuthorized(ctx.getSource().getSender())) {
            return builder.buildFuture();
        }
        String prefix = builder.getRemainingLowerCase();
        for (Player online : Bukkit.getOnlinePlayers()) {
            String name = online.getName();
            if (name.toLowerCase(Locale.ROOT).startsWith(prefix)) {
                builder.suggest(name);
            }
        }
        return builder.buildFuture();
    }

    private boolean isAdminAuthorized(CommandSender sender) {
        if (!sender.hasPermission("authenticator.admin")) {
            return false;
        }
        if (sender instanceof Player player) {
            return sessionManager.isAuthenticated(player.getUniqueId());
        }
        return true;
    }

    private int executeChangePassword(CommandSender sender, String currentPass, String newPass, String confirmPass) {
        if (!(sender instanceof Player player)) {
            sender.sendMessage(lang.prefixed(sender, "cmd-only-players"));
            return Command.SINGLE_SUCCESS;
        }
        UUID uuid = player.getUniqueId();
        if (!sessionManager.isAuthenticated(uuid)) {
            player.sendMessage(lang.prefixed(player, "cmd-not-authenticated"));
            return Command.SINGLE_SUCCESS;
        }
        if (!newPass.equals(confirmPass)) {
            player.sendMessage(lang.prefixed(player, "cmd-password-mismatch"));
            return Command.SINGLE_SUCCESS;
        }

        PasswordPolicy.ValidationResult check = policy.validate(newPass, player.getName());
        if (!check.valid()) {
            player.sendMessage(lang.prefixed(player, check.reasonKey(), Map.of(
                    "min", String.valueOf(config.minPasswordLength()),
                    "max", String.valueOf(config.maxPasswordLength())
            )));
            return Command.SINGLE_SUCCESS;
        }

        Optional<AccountRecord> accountOpt;
        try {
            accountOpt = database.findAccountByUuid(uuid);
        } catch (SQLException ex) {
            plugin.getLogger().log(Level.SEVERE, "DB error loading account in change-password", ex);
            return Command.SINGLE_SUCCESS;
        }
        if (accountOpt.isEmpty()) {
            player.sendMessage(lang.prefixed(player, "cmd-account-not-found", Map.of("player", player.getName())));
            return Command.SINGLE_SUCCESS;
        }

        AccountRecord account = accountOpt.get();
        hasher.verifyAsync(currentPass, account.passwordHash()).whenComplete((matched, err) -> {
            if (err != null) {
                plugin.getLogger().log(Level.SEVERE, "Argon2 verify error in change-password", err);
                return;
            }
            if (!Boolean.TRUE.equals(matched)) {
                Bukkit.getScheduler().runTask(plugin, () -> {
                    if (player.isOnline()) {
                        player.sendMessage(lang.prefixed(player, "cmd-wrong-current-password"));
                    }
                });
                return;
            }
            hasher.hashAsync(newPass).whenComplete((newHash, hashErr) -> {
                if (hashErr != null || newHash == null) {
                    plugin.getLogger().log(Level.SEVERE, "Argon2 hash error in change-password", hashErr);
                    return;
                }
                try {
                    database.updatePassword(uuid, newHash, System.currentTimeMillis());
                    database.appendAuditLog("PASSWORD_CHANGED", player.getName(), uuid, account.lastIp(), null);
                    Bukkit.getScheduler().runTask(plugin, () -> {
                        if (player.isOnline()) {
                            player.sendMessage(lang.prefixed(player, "cmd-password-changed"));
                        }
                    });
                } catch (SQLException ex) {
                    plugin.getLogger().log(Level.SEVERE, "DB error updating password", ex);
                }
            });
        });

        return Command.SINGLE_SUCCESS;
    }

    private int executeAdminChangePassword(CommandSender sender, String targetName, String newPass, String confirmPass) {
        if (!isAdminAuthorized(sender)) {
            sender.sendMessage(lang.prefixed(sender, "cmd-no-permission"));
            return Command.SINGLE_SUCCESS;
        }
        if (!newPass.equals(confirmPass)) {
            sender.sendMessage(lang.prefixed(sender, "cmd-password-mismatch"));
            return Command.SINGLE_SUCCESS;
        }

        Optional<AccountRecord> accountOpt;
        try {
            accountOpt = database.findAccountByUsernameLower(targetName.toLowerCase(Locale.ROOT));
        } catch (SQLException ex) {
            plugin.getLogger().log(Level.SEVERE, "DB error loading account in change-user-password", ex);
            return Command.SINGLE_SUCCESS;
        }
        if (accountOpt.isEmpty()) {
            sender.sendMessage(lang.prefixed(sender, "cmd-account-not-found", Map.of("player", targetName)));
            return Command.SINGLE_SUCCESS;
        }

        AccountRecord targetAccount = accountOpt.get();
        UUID targetUuid = targetAccount.uuid();
        PasswordPolicy.ValidationResult check = policy.validate(newPass, targetAccount.username());
        if (!check.valid()) {
            sender.sendMessage(lang.prefixed(sender, check.reasonKey(), Map.of(
                    "min", String.valueOf(config.minPasswordLength()),
                    "max", String.valueOf(config.maxPasswordLength())
            )));
            return Command.SINGLE_SUCCESS;
        }

        hasher.hashAsync(newPass).whenComplete((newHash, err) -> {
            if (err != null || newHash == null) {
                plugin.getLogger().log(Level.SEVERE, "Argon2 hash error in change-user-password", err);
                return;
            }
            try {
                database.updatePassword(targetUuid, newHash, System.currentTimeMillis());
                lockoutManager.clearUserLockout(targetAccount.usernameLower());
                database.appendAuditLog(
                        "ADMIN_PASSWORD_CHANGED",
                        targetAccount.username(),
                        targetUuid,
                        null,
                        "Actor=" + sender.getName()
                );
                Bukkit.getScheduler().runTask(plugin, () -> sender.sendMessage(lang.prefixed(
                        sender,
                        "cmd-admin-password-changed",
                        Map.of("player", targetAccount.username())
                )));
            } catch (SQLException ex) {
                plugin.getLogger().log(Level.SEVERE, "DB error updating user password", ex);
            }
        });

        return Command.SINGLE_SUCCESS;
    }

    private int executeAdminRemove(CommandSender sender, String targetName) {
        if (!isAdminAuthorized(sender)) {
            sender.sendMessage(lang.prefixed(sender, "cmd-no-permission"));
            return Command.SINGLE_SUCCESS;
        }

        Optional<AccountRecord> accountOpt;
        boolean deleted;
        UUID targetUuid;
        try {
            accountOpt = database.findAccountByUsernameLower(targetName.toLowerCase(Locale.ROOT));
            if (accountOpt.isEmpty()) {
                sender.sendMessage(lang.prefixed(sender, "cmd-account-not-found", Map.of("player", targetName)));
                return Command.SINGLE_SUCCESS;
            }
            targetUuid = accountOpt.get().uuid();
            deleted = database.deleteAccount(targetUuid);
            if (!deleted) {
                sender.sendMessage(lang.prefixed(sender, "cmd-account-not-found", Map.of("player", targetName)));
                return Command.SINGLE_SUCCESS;
            }
            lockoutManager.clearUserLockout(accountOpt.get().usernameLower());
            database.appendAuditLog(
                    "ADMIN_ACCOUNT_REMOVED",
                    accountOpt.get().username(),
                    targetUuid,
                    null,
                    "Actor=" + sender.getName()
            );
        } catch (SQLException ex) {
            plugin.getLogger().log(Level.SEVERE, "DB error removing account", ex);
            return Command.SINGLE_SUCCESS;
        }

        AccountRecord removed = accountOpt.get();
        Player onlineTarget = Bukkit.getPlayer(targetUuid);
        if (onlineTarget != null && onlineTarget.isOnline()) {
            if (sessionManager.isAuthenticated(targetUuid)) {
                stateManager.captureAndPersistSnapshot(onlineTarget, null, true, true);
                stateManager.wipeLivePlayerForLimbo(onlineTarget);
            }
            sessionManager.removeSession(targetUuid);
            onlineTarget.kick(lang.message(onlineTarget, "kick-admin-removed"));
        }

        sender.sendMessage(lang.prefixed(
                sender,
                "cmd-admin-removed",
                Map.of("player", removed.username())
        ));
        return Command.SINGLE_SUCCESS;
    }
}
