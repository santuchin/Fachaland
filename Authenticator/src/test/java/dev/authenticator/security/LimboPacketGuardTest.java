package dev.authenticator.security;

import com.mojang.authlib.GameProfile;
import com.mojang.authlib.properties.Property;
import com.mojang.authlib.properties.PropertyMap;
import net.minecraft.SharedConstants;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.game.ClientboundChangeDifficultyPacket;
import net.minecraft.network.protocol.game.ClientboundGameRuleValuesPacket;
import net.minecraft.network.protocol.game.ClientboundPlayerInfoUpdatePacket;
import net.minecraft.network.protocol.game.ClientboundPlayerInfoUpdatePacket.Action;
import net.minecraft.network.protocol.game.ClientboundPlayerInfoUpdatePacket.Entry;
import net.minecraft.network.protocol.game.ClientboundSelectAdvancementsTabPacket;
import net.minecraft.network.protocol.game.ClientboundSystemChatPacket;
import net.minecraft.network.protocol.game.ClientboundUpdateAdvancementsPacket;
import net.minecraft.network.protocol.game.ServerboundChangeDifficultyPacket;
import net.minecraft.network.protocol.game.ServerboundChangeGameModePacket;
import net.minecraft.network.protocol.game.ServerboundChatCommandPacket;
import net.minecraft.network.protocol.game.ServerboundChatPacket;
import net.minecraft.network.protocol.game.ServerboundClientCommandPacket;
import net.minecraft.network.protocol.game.ServerboundLockDifficultyPacket;
import net.minecraft.network.protocol.game.ServerboundSeenAdvancementsPacket;
import net.minecraft.network.protocol.game.ServerboundSetGameRulePacket;
import net.minecraft.network.protocol.game.ServerboundSpectatorActionPacket;
import net.minecraft.network.protocol.game.ServerboundTeleportToEntityPacket;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.Difficulty;
import net.minecraft.world.level.GameType;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.OptionalInt;
import java.util.Set;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class LimboPacketGuardTest {

    @BeforeAll
    static void bootstrapRegistries() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
    }

    @Test
    void blocksDangerousInboundPacketsAndAllowsChat() {
        assertTrue(LimboPacketGuard.shouldBlockInbound(new ServerboundSetGameRulePacket(List.of())));
        assertTrue(LimboPacketGuard.shouldBlockInbound(new ServerboundChangeDifficultyPacket(Difficulty.HARD)));
        assertTrue(LimboPacketGuard.shouldBlockInbound(new ServerboundLockDifficultyPacket(false)));
        assertTrue(LimboPacketGuard.shouldBlockInbound(new ServerboundChangeGameModePacket(GameType.CREATIVE)));
        assertTrue(LimboPacketGuard.shouldBlockInbound(
                new ServerboundClientCommandPacket(ServerboundClientCommandPacket.Action.REQUEST_STATS)));
        assertTrue(LimboPacketGuard.shouldBlockInbound(new ServerboundChatCommandPacket("op Steve")));
        assertTrue(LimboPacketGuard.shouldBlockInbound(new ServerboundSpectatorActionPacket(OptionalInt.empty())));
        assertTrue(LimboPacketGuard.shouldBlockInbound(new ServerboundTeleportToEntityPacket(UUID.randomUUID())));

        assertFalse(LimboPacketGuard.shouldBlockInbound(
                new ServerboundChatPacket("MySecretPass", Instant.now(), 0L, null, null)));
    }

    @Test
    void rewritesDifficultyAndDropsGameRules() {
        Object diffResult = LimboPacketGuard.transformOutbound(
                new ClientboundChangeDifficultyPacket(Difficulty.HARD, false), null);
        ClientboundChangeDifficultyPacket rewritten = assertInstanceOf(ClientboundChangeDifficultyPacket.class, diffResult);
        assertEquals(Difficulty.PEACEFUL, rewritten.difficulty());
        assertTrue(rewritten.locked());

        assertNull(LimboPacketGuard.transformOutbound(new ClientboundGameRuleValuesPacket(Map.of()), null));
    }

    @Test
    void stripsSkinsAndForcesUnlistedInPlayerInfo() {
        UUID uuid = UUID.randomUUID();
        com.google.common.collect.ImmutableMultimap.Builder<String, Property> builder =
                com.google.common.collect.ImmutableMultimap.builder();
        builder.put("textures", new Property("textures", "secretVal", "secretSig"));
        GameProfile profileWithSkin = new GameProfile(uuid, "Steve", new PropertyMap(builder.build()));

        Entry entry = new Entry(uuid, profileWithSkin, true, 10, GameType.SPECTATOR, null, true, 0, null);
        ClientboundPlayerInfoUpdatePacket packet = new ClientboundPlayerInfoUpdatePacket(
                EnumSet.of(Action.ADD_PLAYER),
                List.of(entry)
        );

        Object out = LimboPacketGuard.transformOutbound(packet, null);
        ClientboundPlayerInfoUpdatePacket rewritten = assertInstanceOf(ClientboundPlayerInfoUpdatePacket.class, out);
        assertTrue(rewritten.actions().contains(Action.UPDATE_LISTED));
        assertEquals(1, rewritten.entries().size());
        Entry sanitized = rewritten.entries().getFirst();
        assertFalse(sanitized.listed());
        assertFalse(sanitized.showHat());
        assertTrue(sanitized.profile().properties().isEmpty());
    }

    @Test
    void dropsChatBoxMessagesButAllowsActionBarOverlay() {
        assertNull(LimboPacketGuard.transformOutbound(
                new ClientboundSystemChatPacket(Component.literal("Server msg"), false), null));

        ClientboundSystemChatPacket actionBar =
                new ClientboundSystemChatPacket(Component.literal("Incorrect password"), true);
        assertEquals(actionBar, LimboPacketGuard.transformOutbound(actionBar, null));
    }

    @Test
    void dropsAdvancementsInLimbo() {
        assertNull(LimboPacketGuard.transformOutbound(
                new ClientboundUpdateAdvancementsPacket(false, List.of(), Set.of(), Map.of(), false), null));
        assertNull(LimboPacketGuard.transformOutbound(
                new ClientboundSelectAdvancementsTabPacket(null), null));
        assertTrue(LimboPacketGuard.shouldBlockInbound(ServerboundSeenAdvancementsPacket.closedScreen()));
    }
}
