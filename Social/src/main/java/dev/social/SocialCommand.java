package dev.social;

import com.mojang.brigadier.Command;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.tree.LiteralCommandNode;
import io.papermc.paper.command.brigadier.CommandSourceStack;
import io.papermc.paper.command.brigadier.Commands;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;

import java.util.Map;
import java.util.Optional;

public final class SocialCommand {

    private final LanguageManager lang;
    private final SocialStorage storage;
    private final NametagManager nametagManager;

    public SocialCommand(LanguageManager lang, SocialStorage storage, NametagManager nametagManager) {
        this.lang = lang;
        this.storage = storage;
        this.nametagManager = nametagManager;
    }

    public LiteralCommandNode<CommandSourceStack> buildNode() {
        return Commands.literal("social")
                .requires(src -> src.getSender().hasPermission("social.use"))
                .then(Commands.literal("color")
                        .then(Commands.argument("hex", StringArgumentType.word())
                                .executes(ctx -> executeColor(
                                        ctx.getSource().getSender(),
                                        StringArgumentType.getString(ctx, "hex")
                                ))))
                .then(Commands.literal("nick")
                        .then(Commands.argument("nickname", StringArgumentType.greedyString())
                                .executes(ctx -> executeNick(
                                        ctx.getSource().getSender(),
                                        StringArgumentType.getString(ctx, "nickname")
                                ))))
                .then(Commands.literal("discord")
                        .then(Commands.argument("discord", StringArgumentType.word())
                                .executes(ctx -> executeDiscord(
                                        ctx.getSource().getSender(),
                                        StringArgumentType.getString(ctx, "discord")
                                ))))
                .build();
    }

    private int executeColor(CommandSender sender, String rawColor) {
        if (!(sender instanceof Player player)) {
            sender.sendMessage(lang.prefixed(sender, "only-players"));
            return Command.SINGLE_SUCCESS;
        }
        Optional<String> parsed = SocialStorage.parseColorHex(rawColor);
        if (parsed.isEmpty()) {
            player.sendMessage(lang.prefixed(player, "color-invalid"));
            return Command.SINGLE_SUCCESS;
        }
        String hex = parsed.get();
        storage.setColor(player.getUniqueId(), hex);
        nametagManager.applyPlayerVisuals(player);
        player.sendMessage(lang.prefixed(player, "color-updated", Map.of("color", hex)));
        return Command.SINGLE_SUCCESS;
    }

    private int executeNick(CommandSender sender, String rawNick) {
        if (!(sender instanceof Player player)) {
            sender.sendMessage(lang.prefixed(sender, "only-players"));
            return Command.SINGLE_SUCCESS;
        }
        String trimmed = rawNick.trim();
        if (!SocialStorage.isValidNickname(trimmed)) {
            player.sendMessage(lang.prefixed(player, "nick-invalid"));
            return Command.SINGLE_SUCCESS;
        }
        storage.setNickname(player.getUniqueId(), trimmed);
        nametagManager.applyPlayerVisuals(player);
        player.sendMessage(lang.prefixed(player, "nick-updated", Map.of("nick", trimmed)));
        return Command.SINGLE_SUCCESS;
    }

    private int executeDiscord(CommandSender sender, String rawDiscord) {
        if (!(sender instanceof Player player)) {
            sender.sendMessage(lang.prefixed(sender, "only-players"));
            return Command.SINGLE_SUCCESS;
        }
        String trimmed = rawDiscord.trim();
        if ("clear".equalsIgnoreCase(trimmed) || "reset".equalsIgnoreCase(trimmed)) {
            storage.setDiscord(player.getUniqueId(), null);
            player.sendMessage(lang.prefixed(player, "discord-cleared"));
            return Command.SINGLE_SUCCESS;
        }
        Optional<String> normalized = SocialStorage.normalizeDiscordInput(trimmed);
        if (normalized.isEmpty()) {
            player.sendMessage(lang.prefixed(player, "discord-invalid"));
            return Command.SINGLE_SUCCESS;
        }
        String value = normalized.get();
        storage.setDiscord(player.getUniqueId(), value);
        String key = SocialStorage.isDiscordId(value) ? "discord-updated-id" : "discord-updated-username";
        player.sendMessage(lang.prefixed(player, key, Map.of("discord", value)));
        return Command.SINGLE_SUCCESS;
    }
}
