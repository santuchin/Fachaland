package dev.skin;

import com.destroystokyo.paper.profile.PlayerProfile;
import com.mojang.brigadier.Command;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.suggestion.Suggestions;
import com.mojang.brigadier.suggestion.SuggestionsBuilder;
import com.mojang.brigadier.tree.LiteralCommandNode;
import io.papermc.paper.command.brigadier.CommandSourceStack;
import io.papermc.paper.command.brigadier.Commands;
import org.bukkit.Bukkit;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;

import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;

public final class SkinCommand {

    private final SkinPlugin plugin;
    private final LanguageManager lang;
    private final SkinService skinService;

    public SkinCommand(SkinPlugin plugin, LanguageManager lang, SkinService skinService) {
        this.plugin = plugin;
        this.lang = lang;
        this.skinService = skinService;
    }

    public LiteralCommandNode<CommandSourceStack> buildNode() {
        return Commands.literal("skin")
                .requires(src -> src.getSender().hasPermission("skin.use")
                        || src.getSender().hasPermission("skin.admin"))
                .then(Commands.argument("skin_or_url", StringArgumentType.greedyString())
                        .suggests(this::suggestArgs)
                        .executes(ctx -> executeSkin(
                                ctx.getSource().getSender(),
                                StringArgumentType.getString(ctx, "skin_or_url")
                        )))
                .build();
    }

    private CompletableFuture<Suggestions> suggestArgs(
            CommandContext<CommandSourceStack> ctx,
            SuggestionsBuilder builder
    ) {
        CommandSender sender = ctx.getSource().getSender();
        if (!sender.hasPermission("skin.admin")) {
            return builder.buildFuture();
        }
        String remaining = builder.getRemaining();
        int firstSpace = remaining.indexOf(' ');
        if (firstSpace < 0) {
            return builder.buildFuture();
        }
        String afterSpace = remaining.substring(firstSpace + 1).trim().toLowerCase(Locale.ROOT);
        SuggestionsBuilder offsetBuilder = builder.createOffset(builder.getStart() + firstSpace + 1);
        for (Player online : Bukkit.getOnlinePlayers()) {
            String name = online.getName();
            if (name.toLowerCase(Locale.ROOT).startsWith(afterSpace)) {
                offsetBuilder.suggest(name);
            }
        }
        return offsetBuilder.buildFuture();
    }

    private int executeSkin(CommandSender sender, String rawArgs) {
        String[] parts = rawArgs.trim().split("\\s+", 2);
        if (parts.length == 0 || parts[0].isEmpty()) {
            sender.sendMessage(lang.prefixed(sender, "usage"));
            return Command.SINGLE_SUCCESS;
        }

        String skinInput = parts[0];
        if (parts.length == 1) {
            if (!(sender instanceof Player player)) {
                sender.sendMessage(lang.prefixed(sender, "only-players"));
                return Command.SINGLE_SUCCESS;
            }
            if (!player.hasPermission("skin.use")) {
                player.sendMessage(lang.prefixed(player, "no-permission"));
                return Command.SINGLE_SUCCESS;
            }
            applySkin(player, skinInput, player);
            return Command.SINGLE_SUCCESS;
        }

        String targetName = parts[1].trim();
        boolean targetingSelf = sender instanceof Player self && self.getName().equalsIgnoreCase(targetName);
        if (!targetingSelf && !sender.hasPermission("skin.admin")) {
            sender.sendMessage(lang.prefixed(sender, "no-permission"));
            return Command.SINGLE_SUCCESS;
        }
        Player target = Bukkit.getPlayerExact(targetName);
        if (target == null || !target.isOnline()) {
            sender.sendMessage(lang.prefixed(sender, "skin-player-offline", Map.of("player", targetName)));
            return Command.SINGLE_SUCCESS;
        }
        applySkin(target, skinInput, sender);
        return Command.SINGLE_SUCCESS;
    }

    private void applySkin(Player target, String input, CommandSender feedbackTarget) {
        boolean isUrl = SkinService.isUrl(input);
        if (!isUrl && !SkinService.isValidUsername(input)) {
            feedbackTarget.sendMessage(lang.prefixed(feedbackTarget, "skin-invalid-input"));
            return;
        }

        if (isUrl) {
            feedbackTarget.sendMessage(lang.prefixed(feedbackTarget, "skin-loading-url"));
        }

        skinService.invalidateCache(input);
        UUID targetUuid = target.getUniqueId();

        skinService.resolveSkinAsync(input).thenAccept(skinOpt ->
                Bukkit.getScheduler().runTask(plugin, () -> {
                    Player online = Bukkit.getPlayer(targetUuid);
                    if (online == null || !online.isOnline()) {
                        return;
                    }
                    if (skinOpt.isEmpty()) {
                        feedbackTarget.sendMessage(lang.prefixed(
                                feedbackTarget,
                                isUrl ? "skin-url-failed" : "skin-not-found",
                                Map.of("skin", input)
                        ));
                        return;
                    }

                    SkinService.SkinData data = skinOpt.get();
                    skinService.saveStoredSkin(targetUuid, input, data);
                    PlayerProfile profile = online.getPlayerProfile();
                    profile.setProperty(data.toProfileProperty());
                    online.setPlayerProfile(profile);
                    SkinPlugin.updateTabHead(online);

                    if (feedbackTarget.equals(online)) {
                        feedbackTarget.sendMessage(lang.prefixed(feedbackTarget, "skin-applied",
                                Map.of("skin", input)));
                    } else {
                        feedbackTarget.sendMessage(lang.prefixed(feedbackTarget, "skin-admin-applied",
                                Map.of("player", online.getName(), "skin", input)));
                    }
                }));
    }
}
