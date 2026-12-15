package dev.social;

import com.destroystokyo.paper.profile.PlayerProfile;
import com.destroystokyo.paper.profile.ProfileProperty;
import dev.social.SocialStorage.SocialProfile;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.TextColor;
import net.kyori.adventure.text.format.TextDecoration;
import net.kyori.adventure.text.object.ObjectContents;
import net.kyori.adventure.text.object.PlayerHeadObjectContents;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.NamespacedKey;
import org.bukkit.World;
import org.bukkit.entity.Display;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.entity.TextDisplay;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.Plugin;
import org.bukkit.scoreboard.Scoreboard;
import org.bukkit.scoreboard.Team;
import org.bukkit.util.Transformation;
import org.joml.AxisAngle4f;
import org.joml.Vector3f;

import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

public final class NametagManager {

    private static final String HIDE_TEAM_NAME = "social_hide";

    private final Plugin plugin;
    private final SocialStorage storage;
    private final String limboWorldName;
    private final NamespacedKey nametagKey;
    private final ConcurrentHashMap<UUID, UUID> activeDisplays = new ConcurrentHashMap<>();

    public NametagManager(Plugin plugin, SocialStorage storage, String limboWorldName) {
        this.plugin = plugin;
        this.storage = storage;
        this.limboWorldName = limboWorldName != null ? limboWorldName : "authenticator_limbo";
        this.nametagKey = new NamespacedKey(plugin, "social_nametag");
    }

    public boolean isInLimbo(Player player) {
        World world = player.getWorld();
        return world != null && world.getName().equalsIgnoreCase(limboWorldName);
    }

    public Component buildPlainColoredName(Player player) {
        SocialProfile profile = storage.getOrCreate(player.getUniqueId());
        String display = (profile.nickname() != null && !profile.nickname().isBlank())
                ? profile.nickname()
                : player.getName();
        TextColor color = TextColor.fromHexString(profile.colorHex());
        if (color == null) {
            color = TextColor.color(0xFFFFFF);
        }
        return Component.text(display, color);
    }

    public Component buildChatName(Player player) {
        return buildPlainColoredName(player).decorate(TextDecoration.BOLD);
    }

    public void applyPlayerVisuals(Player player) {
        if (isInLimbo(player)) {
            removeNametag(player.getUniqueId());
            return;
        }

        Component plainName = buildPlainColoredName(player);
        player.displayName(plainName);
        applyTabListName(player, plainName);
        ensureHiddenVanillaNametag(player);
        refreshOverheadNametag(player, plainName);
    }

    private void applyTabListName(Player player, Component formattedName) {
        PlayerProfile profile = player.getPlayerProfile();
        ProfileProperty textures = null;
        for (ProfileProperty prop : profile.getProperties()) {
            if ("textures".equals(prop.getName())) {
                textures = prop;
                break;
            }
        }

        PlayerHeadObjectContents.Builder headBuilder = ObjectContents.playerHead().hat(true);
        if (textures != null) {
            headBuilder.profileProperty(PlayerHeadObjectContents.property(
                    "textures",
                    textures.getValue(),
                    textures.getSignature()
            ));
        } else {
            headBuilder.id(player.getUniqueId());
        }

        Component tabName = Component.text()
                .append(Component.object(headBuilder.build()))
                .append(Component.space())
                .append(formattedName)
                .build();
        player.playerListName(tabName);
    }

    private void ensureHiddenVanillaNametag(Player player) {
        Scoreboard main = Bukkit.getScoreboardManager().getMainScoreboard();
        Team team = main.getTeam(HIDE_TEAM_NAME);
        if (team == null) {
            team = main.registerNewTeam(HIDE_TEAM_NAME);
        }
        team.setOption(Team.Option.NAME_TAG_VISIBILITY, Team.OptionStatus.NEVER);
        if (!team.hasEntry(player.getName())) {
            team.addEntry(player.getName());
        }
    }

    private void refreshOverheadNametag(Player player, Component formattedName) {
        UUID playerUuid = player.getUniqueId();
        if (isInLimbo(player)
                || player.getGameMode() == GameMode.SPECTATOR
                || player.isDead()
                || player.isInvisible()) {
            removeNametag(playerUuid);
            return;
        }

        TextDisplay existing = getExistingDisplay(playerUuid);
        if (existing != null && existing.isValid() && existing.getWorld().equals(player.getWorld())) {
            existing.text(formattedName);
            existing.setTextOpacity(player.isSneaking() ? (byte) 80 : (byte) -1);
            if (!player.getPassengers().contains(existing)) {
                player.addPassenger(existing);
            }
            player.hideEntity(plugin, existing);
            return;
        }

        removeNametag(playerUuid);

        TextDisplay spawned = player.getWorld().spawn(player.getLocation(), TextDisplay.class, display -> {
            display.setPersistent(false);
            display.text(formattedName);
            display.setBillboard(Display.Billboard.CENTER);
            display.setSeeThrough(false);
            display.setDefaultBackground(true);
            display.setShadowed(true);
            display.setTextOpacity(player.isSneaking() ? (byte) 80 : (byte) -1);
            display.setTransformation(new Transformation(
                    new Vector3f(0.0f, 0.25f, 0.0f),
                    new AxisAngle4f(0, 0, 0, 1),
                    new Vector3f(1.0f, 1.0f, 1.0f),
                    new AxisAngle4f(0, 0, 0, 1)
            ));
            display.getPersistentDataContainer().set(nametagKey, PersistentDataType.STRING, playerUuid.toString());
        });

        activeDisplays.put(playerUuid, spawned.getUniqueId());
        player.addPassenger(spawned);
        player.hideEntity(plugin, spawned);
    }

    public void updateSneakOpacity(Player player, boolean sneaking) {
        TextDisplay existing = getExistingDisplay(player.getUniqueId());
        if (existing != null && existing.isValid()) {
            existing.setTextOpacity(sneaking ? (byte) 80 : (byte) -1);
        }
    }

    public void removeNametag(UUID playerUuid) {
        UUID displayUuid = activeDisplays.remove(playerUuid);
        if (displayUuid != null) {
            Entity entity = Bukkit.getEntity(displayUuid);
            if (entity != null) {
                entity.remove();
            }
        }
        Player online = Bukkit.getPlayer(playerUuid);
        if (online != null) {
            for (Entity passenger : online.getPassengers()) {
                if (passenger instanceof TextDisplay td
                        && td.getPersistentDataContainer().has(nametagKey, PersistentDataType.STRING)) {
                    td.remove();
                }
            }
        }
    }

    public void removeAllNametags() {
        for (UUID playerUuid : activeDisplays.keySet()) {
            removeNametag(playerUuid);
        }
        activeDisplays.clear();
    }

    private TextDisplay getExistingDisplay(UUID playerUuid) {
        UUID displayUuid = activeDisplays.get(playerUuid);
        if (displayUuid == null) {
            return null;
        }
        Entity entity = Bukkit.getEntity(displayUuid);
        return entity instanceof TextDisplay td ? td : null;
    }
}
