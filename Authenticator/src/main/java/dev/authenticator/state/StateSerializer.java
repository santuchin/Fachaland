package dev.authenticator.state;

import io.papermc.paper.registry.RegistryAccess;
import io.papermc.paper.registry.RegistryKey;
import org.bukkit.NamespacedKey;
import org.bukkit.Registry;
import org.bukkit.inventory.ItemStack;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;

public final class StateSerializer {

    private static final byte FORMAT_VERSION = 1;

    private StateSerializer() {
    }

    public static byte[] serializeInventory(ItemStack[] storage, ItemStack[] armor, ItemStack[] extra) throws IOException {
        byte[] storageBytes = ItemStack.serializeItemsAsBytes(storage != null ? storage : new ItemStack[0]);
        byte[] armorBytes = ItemStack.serializeItemsAsBytes(armor != null ? armor : new ItemStack[0]);
        byte[] extraBytes = ItemStack.serializeItemsAsBytes(extra != null ? extra : new ItemStack[0]);
        return packByteArrays(storageBytes, armorBytes, extraBytes);
    }

    public static DecodedInventory deserializeInventory(byte[] data) throws IOException {
        byte[][] parts = unpackByteArrays(data, 3);
        ItemStack[] storage = parts[0].length == 0 ? new ItemStack[0] : ItemStack.deserializeItemsFromBytes(parts[0]);
        ItemStack[] armor = parts[1].length == 0 ? new ItemStack[0] : ItemStack.deserializeItemsFromBytes(parts[1]);
        ItemStack[] extra = parts[2].length == 0 ? new ItemStack[0] : ItemStack.deserializeItemsFromBytes(parts[2]);
        return new DecodedInventory(storage, armor, extra);
    }

    public static byte[] packByteArrays(byte[]... arrays) throws IOException {
        ByteArrayOutputStream baos = new ByteArrayOutputStream();
        try (DataOutputStream out = new DataOutputStream(baos)) {
            out.writeByte(FORMAT_VERSION);
            out.writeInt(arrays.length);
            for (byte[] arr : arrays) {
                byte[] safe = arr != null ? arr : new byte[0];
                out.writeInt(safe.length);
                out.write(safe);
            }
        }
        return baos.toByteArray();
    }

    public static byte[][] unpackByteArrays(byte[] data, int expectedCount) throws IOException {
        if (data == null || data.length == 0) {
            throw new IOException("Empty packed array data");
        }
        try (DataInputStream in = new DataInputStream(new ByteArrayInputStream(data))) {
            byte version = in.readByte();
            if (version != FORMAT_VERSION) {
                throw new IOException("Unsupported format version: " + version);
            }
            int count = in.readInt();
            if (count != expectedCount) {
                throw new IOException("Expected " + expectedCount + " sections, got " + count);
            }
            byte[][] result = new byte[count][];
            for (int i = 0; i < count; i++) {
                int len = in.readInt();
                if (len < 0 || len > 16_777_216) {
                    throw new IOException("Invalid section length: " + len);
                }
                result[i] = in.readNBytes(len);
                if (result[i].length != len) {
                    throw new IOException("Truncated section data");
                }
            }
            return result;
        }
    }

    public static byte[] serializePotionEffects(Collection<PotionEffect> effects) throws IOException {
        List<RawPotionEffect> rawList = new ArrayList<>();
        if (effects != null) {
            for (PotionEffect effect : effects) {
                if (effect == null) {
                    continue;
                }
                rawList.add(new RawPotionEffect(
                        effect.getType().getKey().toString(),
                        effect.getDuration(),
                        effect.getAmplifier(),
                        effect.isAmbient(),
                        effect.hasParticles(),
                        effect.hasIcon()
                ));
            }
        }
        return serializeRawPotionEffects(rawList);
    }

    public static List<PotionEffect> deserializePotionEffects(byte[] data) throws IOException {
        List<RawPotionEffect> rawList = deserializeRawPotionEffects(data);
        Registry<PotionEffectType> registry = RegistryAccess.registryAccess().getRegistry(RegistryKey.MOB_EFFECT);
        List<PotionEffect> result = new ArrayList<>(rawList.size());
        for (RawPotionEffect raw : rawList) {
            NamespacedKey key = NamespacedKey.fromString(raw.key());
            if (key == null) {
                continue;
            }
            PotionEffectType type = registry.get(key);
            if (type == null) {
                continue;
            }
            result.add(new PotionEffect(
                    type,
                    raw.duration(),
                    raw.amplifier(),
                    raw.ambient(),
                    raw.particles(),
                    raw.icon()
            ));
        }
        return result;
    }

    public static byte[] serializeRawPotionEffects(Collection<RawPotionEffect> effects) throws IOException {
        ByteArrayOutputStream baos = new ByteArrayOutputStream();
        try (DataOutputStream out = new DataOutputStream(baos)) {
            out.writeByte(FORMAT_VERSION);
            out.writeInt(effects != null ? effects.size() : 0);
            if (effects != null) {
                for (RawPotionEffect effect : effects) {
                    out.writeUTF(effect.key());
                    out.writeInt(effect.duration());
                    out.writeInt(effect.amplifier());
                    out.writeBoolean(effect.ambient());
                    out.writeBoolean(effect.particles());
                    out.writeBoolean(effect.icon());
                }
            }
        }
        return baos.toByteArray();
    }

    public static List<RawPotionEffect> deserializeRawPotionEffects(byte[] data) throws IOException {
        if (data == null || data.length == 0) {
            return List.of();
        }
        try (DataInputStream in = new DataInputStream(new ByteArrayInputStream(data))) {
            byte version = in.readByte();
            if (version != FORMAT_VERSION) {
                throw new IOException("Unsupported potion effect version: " + version);
            }
            int count = in.readInt();
            if (count < 0 || count > 256) {
                throw new IOException("Invalid potion effect count: " + count);
            }
            List<RawPotionEffect> result = new ArrayList<>(count);
            for (int i = 0; i < count; i++) {
                String key = in.readUTF();
                int duration = in.readInt();
                int amplifier = in.readInt();
                boolean ambient = in.readBoolean();
                boolean particles = in.readBoolean();
                boolean icon = in.readBoolean();
                result.add(new RawPotionEffect(key, duration, amplifier, ambient, particles, icon));
            }
            return result;
        }
    }

    public record DecodedInventory(ItemStack[] storage, ItemStack[] armor, ItemStack[] extra) {
    }

    public record RawPotionEffect(
            String key,
            int duration,
            int amplifier,
            boolean ambient,
            boolean particles,
            boolean icon
    ) {
    }
}
