package dev.social;

import io.papermc.paper.plugin.lifecycle.event.types.LifecycleEvents;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.plugin.java.JavaPlugin;

public final class SocialPlugin extends JavaPlugin {

    private LanguageManager languageManager;
    private SocialStorage storage;
    private NametagManager nametagManager;

    @Override
    public void onEnable() {
        saveDefaultConfig();

        String defaultLang = getConfig().getString("language.default", "en");
        boolean perPlayerLang = getConfig().getBoolean("language.per-player", true);
        this.languageManager = new LanguageManager(this, defaultLang, perPlayerLang);
        this.languageManager.load();

        String limboWorldName = getConfig().getString("limbo-world-name", "authenticator_limbo");
        this.storage = new SocialStorage(getLogger(), getDataFolder().toPath());
        this.nametagManager = new NametagManager(this, storage, limboWorldName);

        getServer().getPluginManager().registerEvents(
                new SocialListener(this, languageManager, storage, nametagManager),
                this
        );

        SocialCommand socialCommand = new SocialCommand(languageManager, storage, nametagManager);
        getLifecycleManager().registerEventHandler(LifecycleEvents.COMMANDS, event ->
                event.registrar().register(
                        socialCommand.buildNode(),
                        "Social profile command (/social color, nick, discord)"
                )
        );

        for (Player online : Bukkit.getOnlinePlayers()) {
            nametagManager.applyPlayerVisuals(online);
        }

        getLogger().info("Social enabled (Paper 26.3 / custom chat, colors, nicks, Discord links).");
    }

    @Override
    public void onDisable() {
        if (nametagManager != null) {
            nametagManager.removeAllNametags();
        }
    }
}
