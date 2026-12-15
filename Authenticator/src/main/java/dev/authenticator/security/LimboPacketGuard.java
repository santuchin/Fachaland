package dev.authenticator.security;

import com.mojang.authlib.GameProfile;
import io.netty.channel.ChannelDuplexHandler;
import io.netty.channel.ChannelHandler;
import io.netty.channel.ChannelHandlerContext;
import io.netty.channel.ChannelPromise;
import net.minecraft.network.Connection;
import net.minecraft.network.PacketListener;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientGamePacketListener;
import net.minecraft.network.protocol.game.ClientboundAwardStatsPacket;
import net.minecraft.network.protocol.game.ClientboundBundlePacket;
import net.minecraft.network.protocol.game.ClientboundChangeDifficultyPacket;
import net.minecraft.network.protocol.game.ClientboundDisguisedChatPacket;
import net.minecraft.network.protocol.game.ClientboundEntityEventPacket;
import net.minecraft.network.protocol.game.ClientboundGameRuleValuesPacket;
import net.minecraft.network.protocol.game.ClientboundPlayerChatPacket;
import net.minecraft.network.protocol.game.ClientboundPlayerInfoUpdatePacket;
import net.minecraft.network.protocol.game.ClientboundPlayerInfoUpdatePacket.Action;
import net.minecraft.network.protocol.game.ClientboundPlayerInfoUpdatePacket.Entry;
import net.minecraft.network.protocol.game.ClientboundRecipeBookAddPacket;
import net.minecraft.network.protocol.game.ClientboundRecipeBookRemovePacket;
import net.minecraft.network.protocol.game.ClientboundSelectAdvancementsTabPacket;
import net.minecraft.network.protocol.game.ClientboundSystemChatPacket;
import net.minecraft.network.protocol.game.ClientboundUpdateAdvancementsPacket;
import net.minecraft.network.protocol.game.ServerboundAttackPacket;
import net.minecraft.network.protocol.game.ServerboundBlockEntityTagQueryPacket;
import net.minecraft.network.protocol.game.ServerboundChangeDifficultyPacket;
import net.minecraft.network.protocol.game.ServerboundChangeGameModePacket;
import net.minecraft.network.protocol.game.ServerboundChatCommandPacket;
import net.minecraft.network.protocol.game.ServerboundChatCommandSignedPacket;
import net.minecraft.network.protocol.game.ServerboundClientCommandPacket;
import net.minecraft.network.protocol.game.ServerboundCommandSuggestionPacket;
import net.minecraft.network.protocol.game.ServerboundContainerButtonClickPacket;
import net.minecraft.network.protocol.game.ServerboundContainerClickPacket;
import net.minecraft.network.protocol.game.ServerboundDebugSubscriptionRequestPacket;
import net.minecraft.network.protocol.game.ServerboundEditBookPacket;
import net.minecraft.network.protocol.game.ServerboundEntityTagQueryPacket;
import net.minecraft.network.protocol.game.ServerboundInteractPacket;
import net.minecraft.network.protocol.game.ServerboundLockDifficultyPacket;
import net.minecraft.network.protocol.game.ServerboundPickItemFromBlockPacket;
import net.minecraft.network.protocol.game.ServerboundPickItemFromEntityPacket;
import net.minecraft.network.protocol.game.ServerboundPlaceRecipePacket;
import net.minecraft.network.protocol.game.ServerboundPlayerActionPacket;
import net.minecraft.network.protocol.game.ServerboundPunchPacket;
import net.minecraft.network.protocol.game.ServerboundRecipeBookChangeSettingsPacket;
import net.minecraft.network.protocol.game.ServerboundRecipeBookSeenRecipePacket;
import net.minecraft.network.protocol.game.ServerboundRenameItemPacket;
import net.minecraft.network.protocol.game.ServerboundSeenAdvancementsPacket;
import net.minecraft.network.protocol.game.ServerboundSelectBundleItemPacket;
import net.minecraft.network.protocol.game.ServerboundSelectTradePacket;
import net.minecraft.network.protocol.game.ServerboundSetBeaconPacket;
import net.minecraft.network.protocol.game.ServerboundSetCommandBlockPacket;
import net.minecraft.network.protocol.game.ServerboundSetCommandMinecartPacket;
import net.minecraft.network.protocol.game.ServerboundSetCreativeModeSlotPacket;
import net.minecraft.network.protocol.game.ServerboundSetGameRulePacket;
import net.minecraft.network.protocol.game.ServerboundSetJigsawBlockPacket;
import net.minecraft.network.protocol.game.ServerboundSetStructureBlockPacket;
import net.minecraft.network.protocol.game.ServerboundSetTestBlockPacket;
import net.minecraft.network.protocol.game.ServerboundSignUpdatePacket;
import net.minecraft.network.protocol.game.ServerboundSpectatorActionPacket;
import net.minecraft.network.protocol.game.ServerboundTeleportToEntityPacket;
import net.minecraft.network.protocol.game.ServerboundTestInstanceBlockActionPacket;
import net.minecraft.network.protocol.game.ServerboundUseItemOnPacket;
import net.minecraft.network.protocol.game.ServerboundUseItemPacket;
import net.minecraft.network.protocol.login.ClientboundLoginFinishedPacket;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import net.minecraft.world.Difficulty;

import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.UUID;

public final class LimboPacketGuard extends ChannelDuplexHandler {

    private static final byte PERMISSION_LEVEL_ALL = 24;
    private static final byte PERMISSION_LEVEL_MIN = 25;
    private static final byte PERMISSION_LEVEL_MAX = 28;

    private final SessionManager sessionManager;
    private volatile UUID playerUuid;

    public LimboPacketGuard(SessionManager sessionManager) {
        this.sessionManager = sessionManager;
    }

    @Override
    public void channelRead(ChannelHandlerContext ctx, Object msg) throws Exception {
        UUID uuid = this.playerUuid;
        if (uuid != null && !sessionManager.isAuthenticated(uuid) && shouldBlockInbound(msg)) {
            return;
        }
        super.channelRead(ctx, msg);
    }

    @Override
    public void write(ChannelHandlerContext ctx, Object msg, ChannelPromise promise) throws Exception {
        if (msg instanceof ClientboundLoginFinishedPacket loginFinished) {
            UUID uuid = loginFinished.gameProfile().id();
            this.playerUuid = uuid;
            if (!sessionManager.isAuthenticated(uuid)) {
                GameProfile stripped = new GameProfile(uuid, loginFinished.gameProfile().name());
                super.write(ctx, new ClientboundLoginFinishedPacket(stripped, loginFinished.sessionId()), promise);
                return;
            }
        }

        UUID uuid = this.playerUuid;
        if (uuid != null && !sessionManager.isAuthenticated(uuid)) {
            ServerPlayer serverPlayer = resolveServerPlayer(ctx);
            Object transformed = transformOutbound(msg, serverPlayer);
            if (transformed == null) {
                promise.trySuccess();
                return;
            }
            super.write(ctx, transformed, promise);
            return;
        }

        super.write(ctx, msg, promise);
    }

    public static boolean shouldBlockInbound(Object msg) {
        return msg instanceof ServerboundSetGameRulePacket
                || msg instanceof ServerboundChangeDifficultyPacket
                || msg instanceof ServerboundLockDifficultyPacket
                || msg instanceof ServerboundChangeGameModePacket
                || msg instanceof ServerboundClientCommandPacket
                || msg instanceof ServerboundChatCommandPacket
                || msg instanceof ServerboundChatCommandSignedPacket
                || msg instanceof ServerboundCommandSuggestionPacket
                || msg instanceof ServerboundTeleportToEntityPacket
                || msg instanceof ServerboundSpectatorActionPacket
                || msg instanceof ServerboundSetCommandBlockPacket
                || msg instanceof ServerboundSetCommandMinecartPacket
                || msg instanceof ServerboundSetStructureBlockPacket
                || msg instanceof ServerboundSetJigsawBlockPacket
                || msg instanceof ServerboundSetTestBlockPacket
                || msg instanceof ServerboundTestInstanceBlockActionPacket
                || msg instanceof ServerboundSetCreativeModeSlotPacket
                || msg instanceof ServerboundBlockEntityTagQueryPacket
                || msg instanceof ServerboundEntityTagQueryPacket
                || msg instanceof ServerboundDebugSubscriptionRequestPacket
                || msg instanceof ServerboundInteractPacket
                || msg instanceof ServerboundUseItemOnPacket
                || msg instanceof ServerboundUseItemPacket
                || msg instanceof ServerboundPlayerActionPacket
                || msg instanceof ServerboundAttackPacket
                || msg instanceof ServerboundPunchPacket
                || msg instanceof ServerboundContainerClickPacket
                || msg instanceof ServerboundContainerButtonClickPacket
                || msg instanceof ServerboundPickItemFromBlockPacket
                || msg instanceof ServerboundPickItemFromEntityPacket
                || msg instanceof ServerboundEditBookPacket
                || msg instanceof ServerboundSignUpdatePacket
                || msg instanceof ServerboundRenameItemPacket
                || msg instanceof ServerboundSetBeaconPacket
                || msg instanceof ServerboundSelectTradePacket
                || msg instanceof ServerboundPlaceRecipePacket
                || msg instanceof ServerboundSelectBundleItemPacket
                || msg instanceof ServerboundSeenAdvancementsPacket
                || msg instanceof ServerboundRecipeBookSeenRecipePacket
                || msg instanceof ServerboundRecipeBookChangeSettingsPacket;
    }

    public static Object transformOutbound(Object msg, ServerPlayer serverPlayer) {
        if (msg instanceof ClientboundEntityEventPacket evt) {
            byte id = evt.getEventId();
            if (id >= PERMISSION_LEVEL_MIN && id <= PERMISSION_LEVEL_MAX) {
                return serverPlayer != null ? new ClientboundEntityEventPacket(serverPlayer, PERMISSION_LEVEL_ALL) : null;
            }
            return evt;
        }
        if (msg instanceof ClientboundChangeDifficultyPacket) {
            return new ClientboundChangeDifficultyPacket(Difficulty.PEACEFUL, true);
        }
        if (msg instanceof ClientboundGameRuleValuesPacket
                || msg instanceof ClientboundAwardStatsPacket
                || msg instanceof ClientboundPlayerChatPacket
                || msg instanceof ClientboundDisguisedChatPacket
                || msg instanceof ClientboundUpdateAdvancementsPacket
                || msg instanceof ClientboundSelectAdvancementsTabPacket
                || msg instanceof ClientboundRecipeBookAddPacket
                || msg instanceof ClientboundRecipeBookRemovePacket) {
            return null;
        }
        if (msg instanceof ClientboundSystemChatPacket sysChat && !sysChat.overlay()) {
            return null;
        }
        if (msg instanceof ClientboundPlayerInfoUpdatePacket info) {
            return transformPlayerInfo(info);
        }
        if (msg instanceof ClientboundBundlePacket bundle) {
            return transformBundle(bundle, serverPlayer);
        }
        return msg;
    }

    private static ClientboundPlayerInfoUpdatePacket transformPlayerInfo(ClientboundPlayerInfoUpdatePacket info) {
        EnumSet<Action> actions = EnumSet.copyOf(info.actions());
        if (actions.contains(Action.ADD_PLAYER) || actions.contains(Action.UPDATE_LISTED)) {
            actions.add(Action.UPDATE_LISTED);
        }
        List<Entry> originalEntries = info.entries();
        List<Entry> sanitized = new ArrayList<>(originalEntries.size());
        for (Entry e : originalEntries) {
            GameProfile strippedProfile = new GameProfile(e.profile().id(), e.profile().name());
            sanitized.add(new Entry(
                    e.profileId(),
                    strippedProfile,
                    false,
                    e.latency(),
                    e.gameMode(),
                    null,
                    false,
                    e.listOrder(),
                    null
            ));
        }
        return new ClientboundPlayerInfoUpdatePacket(actions, sanitized);
    }

    @SuppressWarnings("unchecked")
    private static ClientboundBundlePacket transformBundle(ClientboundBundlePacket bundle, ServerPlayer serverPlayer) {
        boolean modified = false;
        List<Packet<? super ClientGamePacketListener>> rebuilt = new ArrayList<>();
        for (Packet<? super ClientGamePacketListener> sub : bundle.subPackets()) {
            Object out = transformOutbound(sub, serverPlayer);
            if (out == null) {
                modified = true;
                continue;
            }
            if (out != sub) {
                modified = true;
            }
            rebuilt.add((Packet<? super ClientGamePacketListener>) out);
        }
        if (!modified) {
            return bundle;
        }
        if (rebuilt.isEmpty()) {
            return null;
        }
        return new ClientboundBundlePacket(rebuilt);
    }

    private static ServerPlayer resolveServerPlayer(ChannelHandlerContext ctx) {
        ChannelHandler handler = ctx.pipeline().get("packet_handler");
        if (handler instanceof Connection connection) {
            PacketListener listener = connection.getPacketListener();
            if (listener instanceof ServerGamePacketListenerImpl gameListener) {
                return gameListener.player;
            }
        }
        return null;
    }
}
