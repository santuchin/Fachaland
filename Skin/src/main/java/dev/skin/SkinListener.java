package dev.skin;

import com.destroystokyo.paper.profile.PlayerProfile;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.AsyncPlayerPreLoginEvent;
import org.bukkit.event.player.PlayerChangedWorldEvent;
import org.bukkit.event.player.PlayerJoinEvent;

import java.util.Optional;

public final class SkinListener implements Listener {

    private final SkinService skinService;
    private final String fallbackSkin;

    public SkinListener(SkinService skinService, String fallbackSkin) {
        this.skinService = skinService;
        this.fallbackSkin = fallbackSkin != null ? fallbackSkin.trim() : "";
    }

    @EventHandler(priority = EventPriority.NORMAL)
    public void onAsyncPreLogin(AsyncPlayerPreLoginEvent event) {
        if (event.getLoginResult() != AsyncPlayerPreLoginEvent.Result.ALLOWED) {
            return;
        }

        Optional<SkinService.StoredSkin> storedOpt = skinService.getStoredSkin(event.getUniqueId());
        if (storedOpt.isPresent()) {
            SkinService.StoredSkin stored = storedOpt.get();
            SkinService.SkinData data = stored.toSkinData();
            if (SkinService.isValidUsername(stored.source())) {
                Optional<SkinService.SkinData> refreshed = skinService.fetchMojangSkin(stored.source());
                if (refreshed.isPresent()) {
                    data = refreshed.get();
                    skinService.saveStoredSkin(event.getUniqueId(), stored.source(), data);
                }
            }
            PlayerProfile profile = event.getPlayerProfile();
            profile.setProperty(data.toProfileProperty());
            event.setPlayerProfile(profile);
            return;
        }

        Optional<SkinService.SkinData> skinOpt = skinService.fetchMojangSkin(event.getName());
        if (skinOpt.isEmpty() && !fallbackSkin.isEmpty() && !fallbackSkin.equalsIgnoreCase(event.getName())) {
            skinOpt = skinService.resolveSkinBlocking(fallbackSkin);
        }

        if (skinOpt.isPresent()) {
            PlayerProfile profile = event.getPlayerProfile();
            profile.setProperty(skinOpt.get().toProfileProperty());
            event.setPlayerProfile(profile);
        }
    }

    @EventHandler(priority = EventPriority.NORMAL)
    public void onPlayerJoin(PlayerJoinEvent event) {
        Player player = event.getPlayer();
        if (player.getPlayerProfile().hasProperty("textures")) {
            SkinPlugin.updateTabHead(player);
        }
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onWorldChange(PlayerChangedWorldEvent event) {
        Player player = event.getPlayer();
        if (player.getPlayerProfile().hasProperty("textures")) {
            SkinPlugin.updateTabHead(player);
        }
    }
}
