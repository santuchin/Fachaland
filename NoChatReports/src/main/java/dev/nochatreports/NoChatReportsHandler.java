package dev.nochatreports;

import io.netty.channel.ChannelHandlerContext;
import io.netty.channel.ChannelOutboundHandlerAdapter;
import io.netty.channel.ChannelPromise;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientGamePacketListener;
import net.minecraft.network.protocol.game.ClientboundBundlePacket;
import net.minecraft.network.protocol.game.ClientboundLoginPacket;
import net.minecraft.network.protocol.game.ClientboundPlayerChatPacket;
import net.minecraft.network.protocol.game.ClientboundPlayerInfoUpdatePacket;
import net.minecraft.network.protocol.game.ClientboundSystemChatPacket;

import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;

public final class NoChatReportsHandler extends ChannelOutboundHandlerAdapter {

    @Override
    public void write(ChannelHandlerContext ctx, Object msg, ChannelPromise promise) throws Exception {
        Object transformed = transformOutboundPacket(msg);
        if (transformed == null) {
            promise.trySuccess();
            return;
        }
        super.write(ctx, transformed, promise);
    }

    public static Object transformOutboundPacket(Object msg) {
        if (msg instanceof ClientboundLoginPacket login) {
            return transformLoginPacket(login);
        }
        if (msg instanceof ClientboundPlayerChatPacket chat) {
            return transformPlayerChatPacket(chat);
        }
        if (msg instanceof ClientboundPlayerInfoUpdatePacket info) {
            return transformPlayerInfoPacket(info);
        }
        if (msg instanceof ClientboundBundlePacket bundle) {
            return transformBundlePacket(bundle);
        }
        return msg;
    }

    private static ClientboundLoginPacket transformLoginPacket(ClientboundLoginPacket login) {
        if (login.enforcesSecureChat()) {
            return login;
        }
        return new ClientboundLoginPacket(
                login.playerId(),
                login.hardcore(),
                login.levels(),
                login.maxPlayers(),
                login.chunkRadius(),
                login.simulationDistance(),
                login.reducedDebugInfo(),
                login.showDeathScreen(),
                login.doLimitedCrafting(),
                login.commonPlayerSpawnInfo(),
                login.onlineMode(),
                true
        );
    }

    private static ClientboundSystemChatPacket transformPlayerChatPacket(ClientboundPlayerChatPacket chat) {
        Component rawContent = chat.unsignedContent().orElseGet(() -> Component.literal(chat.body().content()));
        Component decorated = chat.chatType().decorate(rawContent);
        return new ClientboundSystemChatPacket(decorated, false);
    }

    private static ClientboundPlayerInfoUpdatePacket transformPlayerInfoPacket(ClientboundPlayerInfoUpdatePacket info) {
        if (!info.actions().contains(ClientboundPlayerInfoUpdatePacket.Action.INITIALIZE_CHAT)) {
            return info;
        }

        EnumSet<ClientboundPlayerInfoUpdatePacket.Action> filteredActions = EnumSet.copyOf(info.actions());
        filteredActions.remove(ClientboundPlayerInfoUpdatePacket.Action.INITIALIZE_CHAT);
        if (filteredActions.isEmpty()) {
            return null;
        }

        List<ClientboundPlayerInfoUpdatePacket.Entry> strippedEntries = new ArrayList<>(info.entries().size());
        for (ClientboundPlayerInfoUpdatePacket.Entry entry : info.entries()) {
            strippedEntries.add(new ClientboundPlayerInfoUpdatePacket.Entry(
                    entry.profileId(),
                    entry.profile(),
                    entry.listed(),
                    entry.latency(),
                    entry.gameMode(),
                    entry.displayName(),
                    entry.showHat(),
                    entry.listOrder(),
                    null
            ));
        }

        return new ClientboundPlayerInfoUpdatePacket(filteredActions, strippedEntries);
    }

    @SuppressWarnings("unchecked")
    private static ClientboundBundlePacket transformBundlePacket(ClientboundBundlePacket bundle) {
        boolean modified = false;
        List<Packet<? super ClientGamePacketListener>> rebuilt = new ArrayList<>();
        for (Packet<? super ClientGamePacketListener> sub : bundle.subPackets()) {
            Object transformed = transformOutboundPacket(sub);
            if (transformed == null) {
                modified = true;
                continue;
            }
            if (transformed != sub) {
                modified = true;
            }
            rebuilt.add((Packet<? super ClientGamePacketListener>) transformed);
        }
        if (!modified) {
            return bundle;
        }
        if (rebuilt.isEmpty()) {
            return null;
        }
        return new ClientboundBundlePacket(rebuilt);
    }
}
