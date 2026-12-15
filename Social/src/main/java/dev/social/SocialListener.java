package dev.social;

import dev.social.SocialStorage.SocialProfile;
import io.papermc.paper.event.player.AsyncChatEvent;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.event.ClickEvent;
import net.kyori.adventure.text.event.HoverEvent;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.player.PlayerChangedWorldEvent;
import org.bukkit.event.player.PlayerGameModeChangeEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerRespawnEvent;
import org.bukkit.event.player.PlayerTeleportEvent;
import org.bukkit.event.player.PlayerToggleSneakEvent;

import java.util.Map;
import java.util.UUID;

public final class SocialListener implements Listener {

    private final SocialPlugin plugin;
    private final LanguageManager lang;
    private final SocialStorage storage;
    private final NametagManager nametagManager;

    public SocialListener(
            SocialPlugin plugin,
            LanguageManager lang,
            SocialStorage storage,
            NametagManager nametagManager
    ) {
        this.plugin = plugin;
        this.lang = lang;
        this.storage = storage;
        this.nametagManager = nametagManager;
    }

    @EventHandler(priority = EventPriority.NORMAL, ignoreCancelled = true)
    public void onAsyncChat(AsyncChatEvent event) {
        Player sender = event.getPlayer();
        SocialProfile profile = storage.getOrCreate(sender.getUniqueId());
        Component formattedName = nametagManager.buildChatName(sender);

        event.renderer((source, sourceDisplayName, message, viewer) -> {
            Component namePart = formattedName;
            String discord = profile.discord();
            if (discord != null && !discord.isBlank()) {
                if (SocialStorage.isDiscordId(discord)) {
                    Component hover = lang.message(viewer, "hover-discord-id", Map.of("discord", discord));
                    namePart = namePart
                            .clickEvent(ClickEvent.openUrl("https://discord.com/users/" + discord))
                            .hoverEvent(HoverEvent.showText(hover));
                } else {
                    Component hover = lang.message(viewer, "hover-discord-username", Map.of("discord", discord));
                    namePart = namePart
                            .clickEvent(ClickEvent.copyToClipboard(discord))
                            .hoverEvent(HoverEvent.showText(hover));
                }
            }
            return Component.text()
                    .append(namePart)
                    .append(Component.space())
                    .append(message)
                    .build();
        });
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onPlayerJoin(PlayerJoinEvent event) {
        Player player = event.getPlayer();
        storage.getOrCreate(player.getUniqueId());
        if (!nametagManager.isInLimbo(player)) {
            Bukkit.getScheduler().runTaskLater(plugin, () -> {
                if (player.isOnline()) {
                    nametagManager.applyPlayerVisuals(player);
                }
            }, 2L);
        }
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onWorldChange(PlayerChangedWorldEvent event) {
        Player player = event.getPlayer();
        Bukkit.getScheduler().runTaskLater(plugin, () -> {
            if (player.isOnline()) {
                nametagManager.applyPlayerVisuals(player);
            }
        }, 1L);
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onGameModeChange(PlayerGameModeChangeEvent event) {
        Player player = event.getPlayer();
        if (event.getNewGameMode() == GameMode.SPECTATOR) {
            nametagManager.removeNametag(player.getUniqueId());
            return;
        }
        Bukkit.getScheduler().runTaskLater(plugin, () -> {
            if (player.isOnline()) {
                nametagManager.applyPlayerVisuals(player);
            }
        }, 1L);
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onTeleport(PlayerTeleportEvent event) {
        Player player = event.getPlayer();
        nametagManager.removeNametag(player.getUniqueId());
        Bukkit.getScheduler().runTaskLater(plugin, () -> {
            if (player.isOnline()) {
                nametagManager.applyPlayerVisuals(player);
            }
        }, 1L);
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onToggleSneak(PlayerToggleSneakEvent event) {
        nametagManager.updateSneakOpacity(event.getPlayer(), event.isSneaking());
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onDeath(PlayerDeathEvent event) {
        nametagManager.removeNametag(event.getEntity().getUniqueId());
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onRespawn(PlayerRespawnEvent event) {
        Player player = event.getPlayer();
        Bukkit.getScheduler().runTaskLater(plugin, () -> {
            if (player.isOnline()) {
                nametagManager.applyPlayerVisuals(player);
            }
        }, 1L);
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onQuit(PlayerQuitEvent event) {
        UUID uuid = event.getPlayer().getUniqueId();
        nametagManager.removeNametag(uuid);
    }
}
