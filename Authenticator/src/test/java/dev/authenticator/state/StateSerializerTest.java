package dev.authenticator.state;

import dev.authenticator.state.StateSerializer.RawPotionEffect;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class StateSerializerTest {

    @Test
    void roundTripsRawPotionEffectsIncludingInfiniteDuration() throws IOException {
        List<RawPotionEffect> input = List.of(
                new RawPotionEffect("minecraft:speed", 1200, 1, false, true, true),
                new RawPotionEffect("minecraft:night_vision", -1, 0, true, false, false)
        );
        byte[] encoded = StateSerializer.serializeRawPotionEffects(input);
        List<RawPotionEffect> decoded = StateSerializer.deserializeRawPotionEffects(encoded);

        assertEquals(input, decoded);
    }

    @Test
    void emptyPotionEffectsReturnsEmptyList() throws IOException {
        byte[] encoded = StateSerializer.serializeRawPotionEffects(List.of());
        assertTrue(StateSerializer.deserializeRawPotionEffects(encoded).isEmpty());
        assertTrue(StateSerializer.deserializeRawPotionEffects(new byte[0]).isEmpty());
    }

    @Test
    void packAndUnpackByteArraysPreservesSections() throws IOException {
        byte[] a = new byte[]{1, 2, 3};
        byte[] b = new byte[0];
        byte[] c = new byte[]{10, 20, 30, 40};

        byte[] packed = StateSerializer.packByteArrays(a, b, c);
        byte[][] unpacked = StateSerializer.unpackByteArrays(packed, 3);

        assertArrayEquals(a, unpacked[0]);
        assertArrayEquals(b, unpacked[1]);
        assertArrayEquals(c, unpacked[2]);
    }

    @Test
    void unpackRejectsCorruptedHeader() {
        assertThrows(IOException.class, () -> StateSerializer.unpackByteArrays(new byte[]{99, 0, 0, 0, 3}, 3));
        assertThrows(IOException.class, () -> StateSerializer.unpackByteArrays(new byte[0], 3));
    }
}
