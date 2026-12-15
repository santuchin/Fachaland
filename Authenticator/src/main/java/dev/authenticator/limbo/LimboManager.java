package dev.authenticator.limbo;

import dev.authenticator.config.PluginConfig;
import dev.authenticator.security.SessionManager;
import net.kyori.adventure.util.TriState;
import org.bukkit.Bukkit;
import org.bukkit.Difficulty;
import org.bukkit.GameMode;
import org.bukkit.GameRules;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.WorldCreator;
import org.bukkit.boss.DragonBattle;
import org.bukkit.entity.Player;
import org.bukkit.plugin.Plugin;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;
import org.bukkit.util.Vector;

import java.util.UUID;

public final class LimboManager {

    private final Plugin plugin;
    private final PluginConfig config;
    private final SessionManager sessionManager;

    private World limboWorld;
    private Location limboSpawn;

    public LimboManager(Plugin plugin, PluginConfig config, SessionManager sessionManager) {
        this.plugin = plugin;
        this.config = config;
        this.sessionManager = sessionManager;
    }

    public void initLimboWorld() {
        String worldName = config.limboWorldName();
        World world = Bukkit.getWorld(worldName);
        if (world == null) {
            WorldCreator creator = new WorldCreator(worldName);
            creator.environment(World.Environment.THE_END);
            creator.keepSpawnLoaded(TriState.FALSE);
            creator.generator(new EmptyVoidChunkGenerator(
                    config.limboSpawnX(),
                    config.limboSpawnY(),
                    config.limboSpawnZ()
            ));
            creator.generateStructures(false);
            world = creator.createWorld();
        }
        if (world == null) {
            throw new IllegalStateException("Could not create or load limbo world: " + worldName);
        }

        world.setAutoSave(false);
        world.setDifficulty(Difficulty.PEACEFUL);
        world.setGameRule(GameRules.SPAWN_MOBS, false);
        world.setGameRule(GameRules.SHOW_ADVANCEMENT_MESSAGES, false);
        world.setGameRule(GameRules.MOB_GRIEFING, false);
        world.setGameRule(GameRules.FALL_DAMAGE, false);
        world.setGameRule(GameRules.DROWNING_DAMAGE, false);
        world.setGameRule(GameRules.FIRE_DAMAGE, false);
        world.setGameRule(GameRules.FREEZE_DAMAGE, false);
        world.setSpawnLocation(
                (int) Math.floor(config.limboSpawnX()),
                (int) Math.floor(config.limboSpawnY()),
                (int) Math.floor(config.limboSpawnZ())
        );

        DragonBattle battle = world.getEnderDragonBattle();
        if (battle != null) {
            battle.setPreviouslyKilled(true);
            battle.getBossBar().setVisible(false);
            if (battle.getEnderDragon() != null) {
                battle.getEnderDragon().remove();
            }
        }

        this.limboWorld = world;
        this.limboSpawn = new Location(
                world,
                config.limboSpawnX(),
                config.limboSpawnY(),
                config.limboSpawnZ(),
                0.0f,
                0.0f
        );
        world.getChunkAt(limboSpawn);
    }

    public World getLimboWorld() {
        return limboWorld;
    }

    public Location getLimboSpawn() {
        return limboSpawn.clone();
    }

    public boolean isLimboWorld(World world) {
        return world != null && limboWorld != null && world.getUID().equals(limboWorld.getUID());
    }

    public void enterLimbo(Player player) {
        if (!isLimboWorld(player.getWorld())) {
            sessionManager.allowTeleport(player.getUniqueId());
            player.teleport(getLimboSpawn());
        }

        player.setGameMode(GameMode.SPECTATOR);
        player.getInventory().clear();
        player.getInventory().setArmorContents(null);
        player.getInventory().setExtraContents(null);
        for (PotionEffect effect : player.getActivePotionEffects()) {
            player.removePotionEffect(effect.getType());
        }
        player.setFireTicks(0);
        player.setFreezeTicks(0);
        player.setVelocity(new Vector(0, 0, 0));
        player.setFallDistance(0.0f);
        player.setExp(0.0f);
        player.setLevel(0);
        player.setTotalExperience(0);
        player.setGliding(false);
        player.setSwimming(false);

        if (config.limboBlindness()) {
            player.addPotionEffect(new PotionEffect(
                    PotionEffectType.BLINDNESS,
                    PotionEffect.INFINITE_DURATION,
                    0,
                    false,
                    false,
                    false
            ));
        }

        player.updateCommands();
    }

    public void hideFromAll(Player unauthPlayer) {
        UUID unauthId = unauthPlayer.getUniqueId();
        for (Player other : Bukkit.getOnlinePlayers()) {
            if (other.getUniqueId().equals(unauthId)) {
                continue;
            }
            other.hidePlayer(plugin, unauthPlayer);
            other.unlistPlayer(unauthPlayer);
            unauthPlayer.hidePlayer(plugin, other);
            unauthPlayer.unlistPlayer(other);
        }

        Bukkit.getScheduler().runTaskLater(plugin, () -> {
            Player target = Bukkit.getPlayer(unauthId);
            if (target == null || !target.isOnline() || !sessionManager.isUnauthenticated(unauthId)) {
                return;
            }
            for (Player other : Bukkit.getOnlinePlayers()) {
                if (other.getUniqueId().equals(unauthId)) {
                    continue;
                }
                other.hidePlayer(plugin, target);
                other.unlistPlayer(target);
                target.hidePlayer(plugin, other);
                target.unlistPlayer(other);
            }
        }, 1L);
    }

    public void revealToAuthenticated(Player authPlayer) {
        UUID authId = authPlayer.getUniqueId();
        for (Player other : Bukkit.getOnlinePlayers()) {
            if (other.getUniqueId().equals(authId)) {
                continue;
            }
            if (sessionManager.isAuthenticated(other.getUniqueId())) {
                other.showPlayer(plugin, authPlayer);
                other.listPlayer(authPlayer);
                authPlayer.showPlayer(plugin, other);
                authPlayer.listPlayer(other);
            } else {
                other.hidePlayer(plugin, authPlayer);
                other.unlistPlayer(authPlayer);
                authPlayer.hidePlayer(plugin, other);
                authPlayer.unlistPlayer(other);
            }
        }
        authPlayer.updateCommands();
    }
}
