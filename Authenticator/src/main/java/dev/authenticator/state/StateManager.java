package dev.authenticator.state;

import dev.authenticator.limbo.LimboManager;
import dev.authenticator.security.SessionManager;
import dev.authenticator.storage.DatabaseManager;
import dev.authenticator.storage.PlayerSnapshot;
import dev.authenticator.storage.VehicleMode;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.attribute.Attribute;
import org.bukkit.attribute.AttributeInstance;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.event.entity.CreatureSpawnEvent;
import org.bukkit.inventory.PlayerInventory;
import org.bukkit.plugin.Plugin;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;
import org.bukkit.util.Vector;

import java.io.IOException;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.logging.Level;

public final class StateManager {

    private final Plugin plugin;
    private final DatabaseManager database;
    private final LimboManager limboManager;
    private final SessionManager sessionManager;

    public StateManager(
            Plugin plugin,
            DatabaseManager database,
            LimboManager limboManager,
            SessionManager sessionManager
    ) {
        this.plugin = plugin;
        this.database = database;
        this.limboManager = limboManager;
        this.sessionManager = sessionManager;
    }

    @SuppressWarnings("deprecation")
    public boolean captureAndPersistSnapshot(
            Player player,
            Location overrideLocation,
            boolean cleanQuit,
            boolean removeSoloVehicle
    ) {
        Location loc = overrideLocation != null ? overrideLocation : player.getLocation();
        World world = loc.getWorld();
        if (world == null || limboManager.isLimboWorld(world)) {
            World fallback = Bukkit.getWorlds().isEmpty() ? null : Bukkit.getWorlds().getFirst();
            if (fallback == null) {
                return false;
            }
            loc = fallback.getSpawnLocation();
            world = fallback;
        }

        VehicleMode vehicleMode = VehicleMode.NONE;
        byte[] vehicleBytes = null;
        String vehicleUuid = null;
        String vehicleWorld = null;
        Double vehicleX = null;
        Double vehicleY = null;
        Double vehicleZ = null;
        Entity soloVehicleToRemove = null;
        List<Entity> nonPlayerPassengersToRemove = List.of();

        Entity vehicle = player.getVehicle();
        if (vehicle != null && vehicle.isValid()) {
            boolean sharedOrNested = vehicle.isInsideVehicle();
            if (!sharedOrNested) {
                for (Entity passenger : vehicle.getPassengers()) {
                    if (passenger instanceof Player && !passenger.getUniqueId().equals(player.getUniqueId())) {
                        sharedOrNested = true;
                        break;
                    }
                }
            }

            Location vLoc = vehicle.getLocation();
            vehicleWorld = vLoc.getWorld() != null ? vLoc.getWorld().getName() : world.getName();
            vehicleX = vLoc.getX();
            vehicleY = vLoc.getY();
            vehicleZ = vLoc.getZ();

            if (sharedOrNested) {
                vehicleMode = VehicleMode.SHARED_UUID;
                vehicleUuid = vehicle.getUniqueId().toString();
            } else {
                List<Entity> extraPassengers = new ArrayList<>();
                for (Entity passenger : vehicle.getPassengers()) {
                    if (!passenger.getUniqueId().equals(player.getUniqueId())) {
                        extraPassengers.add(passenger);
                    }
                }
                if (removeSoloVehicle) {
                    vehicle.removePassenger(player);
                }
                try {
                    vehicleBytes = Bukkit.getUnsafe().serializeEntity(vehicle);
                    vehicleMode = VehicleMode.SERIALIZED;
                    vehicleUuid = vehicle.getUniqueId().toString();
                    if (removeSoloVehicle) {
                        soloVehicleToRemove = vehicle;
                        nonPlayerPassengersToRemove = extraPassengers;
                    }
                } catch (Exception ex) {
                    plugin.getLogger().log(Level.WARNING, "Failed to serialize vehicle for " + player.getName(), ex);
                    vehicleMode = VehicleMode.SHARED_UUID;
                    vehicleUuid = vehicle.getUniqueId().toString();
                }
            }
        }

        byte[] invBytes;
        byte[] potionBytes;
        try {
            PlayerInventory inv = player.getInventory();
            invBytes = StateSerializer.serializeInventory(
                    inv.getStorageContents(),
                    inv.getArmorContents(),
                    inv.getExtraContents()
            );
            potionBytes = StateSerializer.serializePotionEffects(player.getActivePotionEffects());
        } catch (IOException ex) {
            plugin.getLogger().log(Level.SEVERE, "Failed to serialize inventory/effects for " + player.getName(), ex);
            return false;
        }

        Vector vel = player.getVelocity();
        PlayerSnapshot snapshot = new PlayerSnapshot(
                player.getUniqueId(),
                cleanQuit,
                world.getName(),
                loc.getX(),
                loc.getY(),
                loc.getZ(),
                loc.getYaw(),
                loc.getPitch(),
                player.getGameMode().name(),
                invBytes,
                player.getInventory().getHeldItemSlot(),
                player.getHealth(),
                player.getAbsorptionAmount(),
                player.getFoodLevel(),
                player.getSaturation(),
                player.getExhaustion(),
                player.getLevel(),
                player.getExp(),
                player.getTotalExperience(),
                potionBytes,
                vel.getX(),
                vel.getY(),
                vel.getZ(),
                player.getFallDistance(),
                player.isGliding(),
                player.isSwimming(),
                player.isSprinting(),
                player.isFlying(),
                player.getAllowFlight(),
                player.getFireTicks(),
                player.getFreezeTicks(),
                player.getRemainingAir(),
                player.getMaximumAir(),
                vehicleMode,
                vehicleBytes,
                vehicleUuid,
                vehicleWorld,
                vehicleX,
                vehicleY,
                vehicleZ,
                System.currentTimeMillis()
        );

        try {
            database.saveSnapshot(snapshot);
        } catch (SQLException ex) {
            plugin.getLogger().log(Level.SEVERE, "Failed to save snapshot to SQLite for " + player.getName(), ex);
            return false;
        }

        if (soloVehicleToRemove != null) {
            for (Entity extra : nonPlayerPassengersToRemove) {
                if (extra != null && extra.isValid() && !(extra instanceof Player)) {
                    extra.remove();
                }
            }
            if (soloVehicleToRemove.isValid()) {
                soloVehicleToRemove.remove();
            }
        }
        return true;
    }

    public void wipeLivePlayerForLimbo(Player player) {
        if (player.getVehicle() != null) {
            player.leaveVehicle();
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
    }

    @SuppressWarnings("deprecation")
    public void restorePlayerState(Player player, PlayerSnapshot snapshot, Location fallbackSpawn) {
        player.setSpectatorTarget(null);
        player.removePotionEffect(PotionEffectType.BLINDNESS);
        player.removePotionEffect(PotionEffectType.DARKNESS);

        Location targetLoc = resolveTargetLocation(snapshot, fallbackSpawn);
        World targetWorld = targetLoc.getWorld();
        if (targetWorld != null) {
            targetWorld.getChunkAt(targetLoc);
        }

        sessionManager.allowTeleport(player.getUniqueId());
        player.teleport(targetLoc);

        if (snapshot == null) {
            player.setGameMode(Bukkit.getDefaultGameMode());
            player.setHealth(getMaxHealth(player));
            player.setFoodLevel(20);
            player.setSaturation(5.0f);
            player.setRemainingAir(player.getMaximumAir());
            return;
        }

        GameMode mode;
        try {
            mode = GameMode.valueOf(snapshot.gamemode());
        } catch (IllegalArgumentException ex) {
            mode = Bukkit.getDefaultGameMode();
        }
        player.setGameMode(mode);
        player.setAllowFlight(snapshot.allowFlight());

        try {
            StateSerializer.DecodedInventory inv = StateSerializer.deserializeInventory(snapshot.inventoryBytes());
            PlayerInventory playerInv = player.getInventory();
            playerInv.setStorageContents(inv.storage());
            playerInv.setArmorContents(inv.armor());
            playerInv.setExtraContents(inv.extra());
            if (snapshot.heldSlot() >= 0 && snapshot.heldSlot() <= 8) {
                playerInv.setHeldItemSlot(snapshot.heldSlot());
            }
        } catch (IOException ex) {
            plugin.getLogger().log(Level.SEVERE, "Failed to deserialize inventory for " + player.getName(), ex);
        }

        for (PotionEffect active : player.getActivePotionEffects()) {
            player.removePotionEffect(active.getType());
        }
        try {
            List<PotionEffect> effects = StateSerializer.deserializePotionEffects(snapshot.potionEffectsBytes());
            for (PotionEffect effect : effects) {
                player.addPotionEffect(effect);
            }
        } catch (IOException ex) {
            plugin.getLogger().log(Level.WARNING, "Failed to deserialize potion effects for " + player.getName(), ex);
        }

        player.setMaximumAir(Math.max(1, snapshot.maxAir()));
        player.setRemainingAir(Math.max(0, Math.min(snapshot.remainingAir(), player.getMaximumAir())));
        player.setFireTicks(snapshot.fireTicks());
        player.setFreezeTicks(snapshot.freezeTicks());
        player.setFoodLevel(Math.max(0, Math.min(20, snapshot.foodLevel())));
        player.setSaturation(snapshot.saturation());
        player.setExhaustion(snapshot.exhaustion());
        player.setLevel(Math.max(0, snapshot.expLevel()));
        player.setExp(Math.max(0.0f, Math.min(1.0f, snapshot.expProgress())));
        player.setTotalExperience(Math.max(0, snapshot.totalExp()));
        player.setAbsorptionAmount(Math.max(0.0, snapshot.absorption()));

        double maxHealth = getMaxHealth(player);
        double restoredHealth = Math.max(0.5, Math.min(maxHealth, snapshot.health()));
        player.setHealth(restoredHealth);

        boolean mounted = false;
        if (snapshot.vehicleMode() == VehicleMode.SERIALIZED && snapshot.vehicleBytes() != null) {
            mounted = restoreSerializedVehicle(player, snapshot, targetLoc);
        } else if (snapshot.vehicleMode() == VehicleMode.SHARED_UUID && snapshot.vehicleUuid() != null) {
            mounted = restoreSharedVehicle(player, snapshot.vehicleUuid(), targetLoc);
        }

        Vector restoredVel = new Vector(snapshot.velX(), snapshot.velY(), snapshot.velZ());
        player.setVelocity(restoredVel);
        player.setFallDistance(snapshot.fallDistance());
        player.setGliding(snapshot.gliding());
        player.setSwimming(snapshot.swimming());
        player.setSprinting(snapshot.sprinting());
        player.setFlying(snapshot.flying() && snapshot.allowFlight());

        if (!mounted && (snapshot.gliding() || snapshot.swimming() || snapshot.fallDistance() > 0.0f || restoredVel.lengthSquared() > 0.0001)) {
            UUID uuid = player.getUniqueId();
            Bukkit.getScheduler().runTaskLater(plugin, () -> {
                Player online = Bukkit.getPlayer(uuid);
                if (online != null && online.isOnline() && sessionManager.isAuthenticated(uuid) && online.getVehicle() == null) {
                    online.setVelocity(restoredVel);
                    online.setFallDistance(snapshot.fallDistance());
                    if (snapshot.gliding()) {
                        online.setGliding(true);
                    }
                    if (snapshot.swimming()) {
                        online.setSwimming(true);
                    }
                }
            }, 1L);
        }

        try {
            database.markSnapshotActiveAndClearVehicle(player.getUniqueId());
        } catch (SQLException ex) {
            plugin.getLogger().log(Level.SEVERE, "Failed to mark snapshot active for " + player.getName(), ex);
        }
    }

    @SuppressWarnings("deprecation")
    private boolean restoreSerializedVehicle(Player player, PlayerSnapshot snapshot, Location fallbackLoc) {
        World vWorld = snapshot.vehicleWorld() != null ? Bukkit.getWorld(snapshot.vehicleWorld()) : fallbackLoc.getWorld();
        if (vWorld == null || limboManager.isLimboWorld(vWorld)) {
            vWorld = fallbackLoc.getWorld();
        }
        if (vWorld == null) {
            return false;
        }
        Location vLoc = (snapshot.vehicleX() != null && snapshot.vehicleY() != null && snapshot.vehicleZ() != null)
                ? new Location(vWorld, snapshot.vehicleX(), snapshot.vehicleY(), snapshot.vehicleZ())
                : fallbackLoc;
        vWorld.getChunkAt(vLoc);

        Entity entity = Bukkit.getUnsafe().deserializeEntity(snapshot.vehicleBytes(), vWorld, true, true);
        if (entity == null) {
            return false;
        }
        boolean spawned = entity.spawnAt(vLoc, CreatureSpawnEvent.SpawnReason.CUSTOM);
        if (!spawned) {
            Entity existing = null;
            if (snapshot.vehicleUuid() != null) {
                try {
                    existing = Bukkit.getEntity(UUID.fromString(snapshot.vehicleUuid()));
                } catch (IllegalArgumentException ignored) {
                }
            }
            if (existing != null && existing.isValid()) {
                return existing.addPassenger(player);
            }
            Entity fresh = Bukkit.getUnsafe().deserializeEntity(snapshot.vehicleBytes(), vWorld, false, true);
            if (fresh != null && fresh.spawnAt(vLoc, CreatureSpawnEvent.SpawnReason.CUSTOM)) {
                return fresh.addPassenger(player);
            }
            return false;
        }
        return entity.addPassenger(player);
    }

    private boolean restoreSharedVehicle(Player player, String vehicleUuidStr, Location playerLoc) {
        try {
            UUID vUuid = UUID.fromString(vehicleUuidStr);
            Entity vehicle = Bukkit.getEntity(vUuid);
            if (vehicle == null || !vehicle.isValid() || vehicle.getWorld() == null || playerLoc.getWorld() == null) {
                return false;
            }
            if (!vehicle.getWorld().getUID().equals(playerLoc.getWorld().getUID())) {
                return false;
            }
            if (vehicle.getLocation().distanceSquared(playerLoc) > 32.0 * 32.0) {
                return false;
            }
            return vehicle.addPassenger(player);
        } catch (IllegalArgumentException ex) {
            return false;
        }
    }

    private Location resolveTargetLocation(PlayerSnapshot snapshot, Location fallbackSpawn) {
        if (snapshot != null) {
            World world = Bukkit.getWorld(snapshot.worldName());
            if (world != null && !limboManager.isLimboWorld(world)) {
                return new Location(world, snapshot.x(), snapshot.y(), snapshot.z(), snapshot.yaw(), snapshot.pitch());
            }
        }
        if (fallbackSpawn != null && fallbackSpawn.getWorld() != null && !limboManager.isLimboWorld(fallbackSpawn.getWorld())) {
            return fallbackSpawn.clone();
        }
        World mainWorld = Bukkit.getWorlds().stream()
                .filter(w -> !limboManager.isLimboWorld(w))
                .findFirst()
                .orElseThrow(() -> new IllegalStateException("No non-limbo world available"));
        return mainWorld.getSpawnLocation();
    }

    private static double getMaxHealth(Player player) {
        AttributeInstance attr = player.getAttribute(Attribute.MAX_HEALTH);
        return attr != null ? attr.getValue() : 20.0;
    }
}
