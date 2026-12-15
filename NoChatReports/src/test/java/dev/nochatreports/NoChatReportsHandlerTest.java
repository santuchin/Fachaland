package dev.nochatreports;

import com.mojang.authlib.GameProfile;
import net.minecraft.SharedConstants;
import net.minecraft.network.protocol.game.ClientboundLoginPacket;
import net.minecraft.network.protocol.game.ClientboundPlayerInfoUpdatePacket;
import net.minecraft.network.protocol.game.ClientboundPlayerInfoUpdatePacket.Action;
import net.minecraft.network.protocol.game.ClientboundPlayerInfoUpdatePacket.Entry;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.level.GameType;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.util.EnumSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class NoChatReportsHandlerTest {

    @BeforeAll
    static void bootstrapRegistries() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
    }

    @Test
    void setsEnforcesSecureChatTrueInLoginPacket() {
        ClientboundLoginPacket original = new ClientboundLoginPacket(
                42,
                false,
                Set.of(),
                20,
                10,
                8,
                false,
                true,
                false,
                null,
                false,
                false
        );

        Object result = NoChatReportsHandler.transformOutboundPacket(original);
        ClientboundLoginPacket rewritten = assertInstanceOf(ClientboundLoginPacket.class, result);
        assertEquals(42, rewritten.playerId());
        assertFalse(rewritten.onlineMode());
        assertTrue(rewritten.enforcesSecureChat());
    }

    @Test
    void dropsPlayerInfoPacketWithOnlyInitializeChat() {
        UUID uuid = UUID.randomUUID();
        Entry entry = new Entry(uuid, new GameProfile(uuid, "Steve"), true, 0, GameType.SURVIVAL, null, true, 0, null);
        ClientboundPlayerInfoUpdatePacket packet = new ClientboundPlayerInfoUpdatePacket(
                EnumSet.of(Action.INITIALIZE_CHAT),
                List.of(entry)
        );

        assertNull(NoChatReportsHandler.transformOutboundPacket(packet));
    }

    @Test
    void stripsInitializeChatWhenCombinedWithAddPlayer() {
        UUID uuid = UUID.randomUUID();
        Entry entry = new Entry(uuid, new GameProfile(uuid, "Steve"), true, 0, GameType.SURVIVAL, null, true, 0, null);
        ClientboundPlayerInfoUpdatePacket packet = new ClientboundPlayerInfoUpdatePacket(
                EnumSet.of(Action.ADD_PLAYER, Action.INITIALIZE_CHAT),
                List.of(entry)
        );

        Object result = NoChatReportsHandler.transformOutboundPacket(packet);
        ClientboundPlayerInfoUpdatePacket rewritten = assertInstanceOf(ClientboundPlayerInfoUpdatePacket.class, result);
        assertTrue(rewritten.actions().contains(Action.ADD_PLAYER));
        assertFalse(rewritten.actions().contains(Action.INITIALIZE_CHAT));
        assertEquals(1, rewritten.entries().size());
        assertNull(rewritten.entries().getFirst().chatSession());
    }
}
