package dev.skin;

import com.destroystokyo.paper.profile.PlayerProfile;
import com.destroystokyo.paper.profile.ProfileProperty;
import io.papermc.paper.plugin.lifecycle.event.types.LifecycleEvents;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.object.ObjectContents;
import net.kyori.adventure.text.object.PlayerHeadObjectContents;
import org.bukkit.entity.Player;
import org.bukkit.plugin.java.JavaPlugin;

public final class SkinPlugin extends JavaPlugin {

    private LanguageManager languageManager;
    private SkinService skinService;

    @Override
    public void onEnable() {
        saveDefaultConfig();

        String defaultLang = getConfig().getString("language.default", "en");
        boolean perPlayerLang = getConfig().getBoolean("language.per-player", true);
        this.languageManager = new LanguageManager(this, defaultLang, perPlayerLang);
        this.languageManager.load();

        int cacheMinutes = getConfig().getInt("cache-minutes", 60);
        int negativeCacheMinutes = getConfig().getInt("negative-cache-minutes", 10);
        int requestTimeoutMs = getConfig().getInt("request-timeout-ms", 5000);
        String mineSkinApiKey = getConfig().getString("mineskin-api-key", "");
        String fallbackSkin = getConfig().getString("fallback-skin", "");

        this.skinService = new SkinService(
                getLogger(),
                getDataFolder().toPath(),
                cacheMinutes,
                negativeCacheMinutes,
                requestTimeoutMs,
                mineSkinApiKey
        );

        getServer().getPluginManager().registerEvents(
                new SkinListener(skinService, fallbackSkin),
                this
        );

        SkinCommand skinCommand = new SkinCommand(this, languageManager, skinService);
        getLifecycleManager().registerEventHandler(LifecycleEvents.COMMANDS, event ->
                event.registrar().register(
                        skinCommand.buildNode(),
                        "Set player skin from Mojang username or PNG URL"
                )
        );

        getLogger().info("Skin enabled (Paper 26.3 / Mojang + MineSkin URL + TAB heads).");
    }

    @Override
    public void onDisable() {
        if (skinService != null) {
            skinService.shutdown();
        }
    }

    public static void updateTabHead(Player player) {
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
                .append(player.displayName())
                .build();
        player.playerListName(tabName);
    }
}
