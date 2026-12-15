package dev.nochatreports;

import io.netty.channel.ChannelPipeline;
import io.papermc.paper.network.ChannelInitializeListenerHolder;
import net.kyori.adventure.key.Key;
import org.bukkit.plugin.java.JavaPlugin;

public final class NoChatReportsPlugin extends JavaPlugin {

    private static final Key LISTENER_KEY = Key.key("nochatreports", "packet_filter");
    private static final String HANDLER_NAME = "nochatreports_handler";

    @Override
    public void onEnable() {
        ChannelInitializeListenerHolder.addListener(LISTENER_KEY, channel -> {
            ChannelPipeline pipeline = channel.pipeline();
            if (pipeline.get(HANDLER_NAME) == null && pipeline.get("packet_handler") != null) {
                pipeline.addBefore("packet_handler", HANDLER_NAME, new NoChatReportsHandler());
            }
        });
        getLogger().info("NoChatReports enabled (Paper 26.3 / unsigned system chat + no unverified toast).");
    }

    @Override
    public void onDisable() {
        ChannelInitializeListenerHolder.removeListener(LISTENER_KEY);
    }
}
